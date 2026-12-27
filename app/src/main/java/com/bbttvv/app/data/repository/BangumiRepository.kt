// 文件路径: data/repository/BangumiRepository.kt
package com.bbttvv.app.data.repository

import com.bbttvv.app.core.network.NetworkModule
import com.bbttvv.app.core.network.WbiKeyManager
import com.bbttvv.app.core.network.WbiSigner
import com.bbttvv.app.core.store.TokenManager
import com.bbttvv.app.core.util.Logger
import com.bbttvv.app.core.util.safeApiCall
import com.bbttvv.app.data.model.response.*
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class BangumiPlayUrlPayload(
    val code: Int,
    val message: String,
    val videoInfo: BangumiVideoInfo?
)

internal fun buildBangumiPlayUrlParams(
    epId: Long,
    cid: Long,
    qn: Int,
    bvid: String? = null,
    seasonId: Long? = null,
    tryLook: Boolean = true
): Map<String, String> {
    val params = linkedMapOf(
        "ep_id" to epId.toString(),
        "cid" to cid.toString(),
        "qn" to qn.toString(),
        "fnval" to "4048",
        "fnver" to "0",
        "fourk" to "1",
        "voice_balance" to "1",
        "gaia_source" to "pre-load",
        "isGaiaAvoided" to "true",
        "web_location" to "1315873"
    )
    if (seasonId != null && seasonId > 0L) {
        params["season_id"] = seasonId.toString()
    }
    if (tryLook) {
        params["try_look"] = "1"
    }
    if (!bvid.isNullOrBlank()) {
        params["bvid"] = bvid
    }
    return params
}

internal fun signBangumiPlayUrlParams(
    params: Map<String, String>,
    wbiKeys: Pair<String, String>?
): Map<String, String> {
    val (imgKey, subKey) = wbiKeys ?: return params
    if (imgKey.isBlank() || subKey.isBlank()) return params
    return WbiSigner.sign(params, imgKey, subKey)
}

internal fun decodeBangumiPlayUrlPayload(
    rawJson: String,
    json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
): BangumiPlayUrlPayload {
    val root = json.parseToJsonElement(rawJson).jsonObject
    val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
    val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val resultObject = root["result"]?.jsonObject
    val videoInfoElement = resultObject?.get("video_info") ?: root["result"]
    val videoInfo = videoInfoElement?.let {
        json.decodeFromString<BangumiVideoInfo>(it.toString())
    }
    return BangumiPlayUrlPayload(
        code = code,
        message = message,
        videoInfo = videoInfo
    )
}

/**
 * 番剧/影视 Repository
 * 处理番剧、电影、电视剧、纪录片等 PGC 内容
 */
private val bangumiDetailJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

@OptIn(ExperimentalSerializationApi::class)
internal fun parseBangumiDetail(
    input: InputStream,
    targetEpId: Long = 0,
    maxEpisodes: Int = 200,
): BangumiDetailResponse {
    require(maxEpisodes > 0)
    val response = bangumiDetailJson.decodeFromStream<BangumiDetailResponse>(input)
    val detail = response.result ?: return response
    val episodes = detail.episodes ?: return response
    if (episodes.size <= maxEpisodes) return response

    val target = targetEpId.takeIf { it > 0 } ?: detail.userStatus?.progress?.lastEpId ?: 0
    val targetIndex = if (target > 0) episodes.indexOfFirst { it.id == target } else -1
    val visibleEpisodes = if (targetIndex < maxEpisodes) {
        episodes.take(maxEpisodes)
    } else {
        val headCount = minOf(10, maxEpisodes - 1)
        val windowSize = maxEpisodes - headCount
        val start = (targetIndex - windowSize / 2).coerceIn(headCount, episodes.size - windowSize)
        episodes.take(headCount) + episodes.subList(start, start + windowSize)
    }
    return response.copy(result = detail.copy(episodes = visibleEpisodes))
}

object BangumiRepository {
    private val api = NetworkModule.bangumiApi
    
    /**
     * 获取番剧时间表
     * @param type 1=番剧 4=国创
     */
    suspend fun getTimeline(type: Int = 1): Result<List<TimelineDay>> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "getTimeline error: type=$type" }
        ) {
            val response = api.getTimeline(types = type)
            if (response.code == 0 && response.result != null) {
                response.result
            } else {
                throw Exception("获取时间表失败: ${response.message}")
            }
        }
    }
    
    /**
     * 获取番剧索引/列表
     * @param seasonType 1=番剧 2=电影 3=纪录片 4=国创 5=电视剧 7=综艺
     */
    suspend fun getBangumiIndex(
        seasonType: Int = 1,
        page: Int = 1,
        pageSize: Int = 20
    ): Result<BangumiIndexData> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "getBangumiIndex error: seasonType=$seasonType, page=$page" }
        ) {
            val response = api.getBangumiIndex(
                seasonType = seasonType,
                st = seasonType,  //  [修复] st 必须与 seasonType 相同
                page = page,
                pageSize = pageSize
            )
            if (response.code == 0 && response.data != null) {
                response.data
            } else {
                throw Exception("获取番剧列表失败: ${response.message}")
            }
        }
    }
    
    /**
     * 获取番剧详情
     */
    /**
     * 获取番剧详情
     */
    suspend fun getSeasonDetail(seasonId: Long = 0, epId: Long = 0): Result<BangumiDetail> = withContext(Dispatchers.IO) {
        try {
            //  [修复] 使用 ResponseBody 自行解析，避免大型番剧导致 OOM
            // 优先使用 epId (因为历史记录中的 seasonId 可能是 AVID，而 epId 是准确的)，如果 epId 为 0 则使用 seasonId
            val responseBody = if (epId > 0) {
                api.getSeasonDetail(epId = epId)
            } else if (seasonId > 0) {
                api.getSeasonDetail(seasonId = seasonId)
            } else {
                return@withContext Result.failure(Exception("参数错误: seasonId 和 epId 不能同时为空"))
            }

            val response = responseBody.use { body ->
                parseBangumiDetail(body.byteStream(), targetEpId = epId)
            }

            if (response.code == 0 && response.result != null) {
                // Debug-only diagnostics; avoid release log noise on TV devices.
                val userStatus = response.result.userStatus
                Logger.d("BangumiRepo") {
                    """
                     getSeasonDetail 结果:
                    - request seasonId: $seasonId, epId: $epId
                    - result seasonId: ${response.result.seasonId}
                    - title: ${response.result.title}
                    - userStatus: $userStatus
                    - follow: ${userStatus?.follow} (1=已追番, 0=未追番)
                    - SESSDATA存在: ${com.bbttvv.app.core.store.TokenManager.sessDataCache?.isNotEmpty() == true}
                    """.trimIndent()
                }
                Result.success(response.result)
            } else {
                Result.failure(Exception("获取番剧详情失败: ${response.message}"))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (e: OutOfMemoryError) {
            Logger.e("BangumiRepo", "番剧详情内存不足", e)
            Result.failure(Exception("加载失败：番剧数据过大，请稍后重试"))
        } catch (e: Exception) {
            android.util.Log.e("BangumiRepo", "getSeasonDetail error", e)
            Result.failure(e)
        }
    }
    
    /**
     * 获取番剧播放地址
     */
    suspend fun getBangumiPlayUrl(
        epId: Long,
        qn: Int = 80,
        cid: Long = 0L,
        bvid: String? = null,
        seasonId: Long? = null
    ): Result<BangumiVideoInfo> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "getBangumiPlayUrl error: epId=$epId, cid=$cid, seasonId=$seasonId" }
        ) {
            Logger.d("BangumiRepo") {
                "getBangumiPlayUrl: epId=$epId, cid=$cid, seasonId=$seasonId, qn=$qn"
            }
            val baseParams = buildBangumiPlayUrlParams(
                epId = epId,
                cid = cid,
                qn = qn,
                bvid = bvid,
                seasonId = seasonId
            )
            val wbiKeys = WbiKeyManager.getWbiKeys().getOrNull()
                ?: WbiKeyManager.refreshKeys().getOrNull()
            val signedParams = signBangumiPlayUrlParams(
                params = baseParams,
                wbiKeys = wbiKeys
            )
            Logger.d("BangumiRepo") {
                "getBangumiPlayUrl request params: wbiSigned=${signedParams.containsKey("w_rid")}, keys=${signedParams.keys.sorted()}"
            }
            val response = decodeBangumiPlayUrlPayload(
                rawJson = api.getBangumiPlayUrl(
                    signedParams
                ).string()
            )
            Logger.d("BangumiRepo") {
                "getBangumiPlayUrl response: code=${response.code}, msg=${response.message}, hasResult=${response.videoInfo != null}"
            }
            
            if (response.code == 0 && response.videoInfo != null) {
                val result = response.videoInfo
                Logger.d("BangumiRepo") {
                    "PlayUrl: quality=${result.quality}, hasDash=${result.dash != null}, hasDurl=${!result.durl.isNullOrEmpty()}"
                }
                result
            } else {
                val errorMsg = when (response.code) {
                    -10403 -> "需要大会员才能观看"
                    -404 -> "视频不存在"
                    -101 -> "请先登录后观看"  //  新增：检测需要登录
                    -400 -> "请求参数错误"
                    -403 -> "访问权限不足"
                    else -> "获取播放地址失败: ${response.message} (code=${response.code})"
                }
                throw Exception(errorMsg)
            }
        }
    }
    
    /**
     * 追番/追剧
     */
    suspend fun followBangumi(seasonId: Long): Result<Boolean> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "followBangumi error: seasonId=$seasonId" }
        ) {
            val csrf = TokenManager.csrfCache ?: throw Exception("未登录")
            Logger.d("BangumiRepo") {
                "followBangumi request: seasonId=$seasonId, hasCsrf=${csrf.isNotBlank()}"
            }
            val response = api.followBangumi(seasonId = seasonId, csrf = csrf)
            Logger.d("BangumiRepo") {
                "followBangumi response: code=${response.code}, message=${response.message}"
            }
            if (response.code == 0) {
                true
            } else {
                throw Exception("追番失败: ${response.message}")
            }
        }
    }
    
    /**
     * 取消追番/追剧
     */
    suspend fun unfollowBangumi(seasonId: Long): Result<Boolean> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "unfollowBangumi error: seasonId=$seasonId" }
        ) {
            val csrf = TokenManager.csrfCache ?: throw Exception("未登录")
            val response = api.unfollowBangumi(seasonId = seasonId, csrf = csrf)
            if (response.code == 0) {
                true
            } else {
                throw Exception("取消追番失败: ${response.message}")
            }
        }
    }
    
    /**
     *  [新增] 获取番剧索引/列表（支持筛选）
     */
    suspend fun getBangumiIndexWithFilter(
        seasonType: Int = 1,
        page: Int = 1,
        pageSize: Int = 20,
        filter: BangumiFilter = BangumiFilter()
    ): Result<BangumiIndexData> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "getBangumiIndexWithFilter error: seasonType=$seasonType, page=$page" }
        ) {
            val year = filter.toApiYear(seasonType)
            val releaseDate = filter.toApiReleaseDate(seasonType)
            val response = api.getBangumiIndex(
                seasonType = seasonType,
                st = seasonType,
                page = page,
                pageSize = pageSize,
                order = filter.order,
                area = filter.area,
                isFinish = filter.isFinish,
                year = year,
                releaseDate = releaseDate,
                styleId = filter.styleId,
                seasonStatus = filter.seasonStatus
            )
            if (response.code == 0 && response.data != null) {
                response.data
            } else {
                throw Exception("获取番剧列表失败: ${response.message}")
            }
        }
    }
    
    /**
     *  [新增] 搜索番剧
     */
    suspend fun searchBangumi(
        keyword: String,
        page: Int = 1,
        pageSize: Int = 20
    ): Result<BangumiSearchData> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "searchBangumi error: keyword=$keyword, page=$page" }
        ) {
            val navApi = NetworkModule.api
            val searchApi = NetworkModule.searchApi
            
            // 获取 WBI 密钥
            val navResp = navApi.getNavInfo()
            val wbiImg = navResp.data?.wbi_img
            val imgKey = wbiImg?.img_url?.substringAfterLast("/")?.substringBefore(".") ?: ""
            val subKey = wbiImg?.sub_url?.substringAfterLast("/")?.substringBefore(".") ?: ""
            
            val params = mutableMapOf(
                "keyword" to keyword,
                "search_type" to "media_bangumi",
                "page" to page.toString(),
                "pagesize" to pageSize.toString()
            )
            
            // WBI 签名
            val signedParams = if (imgKey.isNotEmpty()) WbiSigner.sign(params, imgKey, subKey) else params
            val response = searchApi.searchBangumi(signedParams)
            
            if (response.code == 0 && response.data != null) {
                response.data
            } else {
                throw Exception("搜索番剧失败: ${response.message}")
            }
        }
    }
    
    /**
     *  [新增] 获取我的追番列表
     */
    suspend fun getMyFollowBangumi(
        type: Int = 1,  // 1=追番 2=追剧
        page: Int = 1,
        pageSize: Int = 30
    ): Result<MyFollowBangumiData> = withContext(Dispatchers.IO) {
        safeApiCall(
            tag = "BangumiRepo",
            errorMessage = { "getMyFollowBangumi error: type=$type, page=$page" }
        ) {
            val mid = TokenManager.midCache ?: throw Exception("未登录")
            val response = api.getMyFollowBangumi(
                vmid = mid,
                type = type,
                pn = page,
                ps = pageSize
            )
            if (response.code == 0 && response.data != null) {
                response.data
            } else {
                throw Exception("获取追番列表失败: ${response.message}")
            }
        }
    }
}
