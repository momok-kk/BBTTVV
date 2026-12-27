// 文件路径: data/repository/SponsorBlockRepository.kt
package com.bbttvv.app.data.repository

import com.bbttvv.app.BuildConfig
import com.bbttvv.app.core.network.NetworkModule
import com.bbttvv.app.core.util.Logger
import com.bbttvv.app.data.model.response.SponsorActionType
import com.bbttvv.app.data.model.response.SponsorCategory
import com.bbttvv.app.data.model.response.SponsorSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

private const val COMMUNITY_API =
    "https://bili-community-segments-pilot-20261205.young-heart-7bbd.workers.dev/community/api"
private val communityJson = Json { ignoreUnknownKeys = true }

internal fun buildSponsorBlockHttpClient(baseClient: OkHttpClient): OkHttpClient {
    val builder = baseClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(6, TimeUnit.SECONDS)
    builder.interceptors().clear()
    builder.networkInterceptors().clear()
    return builder.build()
}

/**
 * 空降助手社区版: https://github.com/yingluom/BilibiliSponsorBlock
 */
object SponsorBlockRepository {
    private const val TAG = "SponsorBlock"

    private val client = buildSponsorBlockHttpClient(NetworkModule.okHttpClient)

    /**
     * 获取视频的空降片段
     * @param bvid 视频 BV 号
     * @param cid 当前分 P 的 CID
     * @param categories 要获取的片段类别
     * @return 片段列表，失败返回空列表
     */
    suspend fun getSegments(
        bvid: String,
        cid: Long,
        categories: List<String> = SponsorCategory.PLAYBACK_CATEGORIES,
        actionTypes: List<String> = SponsorActionType.PLAYBACK_ACTION_TYPES,
    ): List<SponsorSegment> = withContext(Dispatchers.IO) {
        val normalizedBvid = bvid.trim()
        if (normalizedBvid.isEmpty() || cid <= 0L) return@withContext emptyList()

        try {
            val request = Request.Builder()
                .url(buildSponsorBlockSegmentsUrl(normalizedBvid, cid))
                .header("User-Agent", "BBTTVV/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Logger.w(TAG, "空降助手社区版返回 HTTP ${response.code}")
                    return@use emptyList()
                }
                decodeSponsorBlockSegments(
                    response.body.string(), normalizedBvid, cid, categories, actionTypes,
                ).also { segments ->
                    Logger.d(TAG) { "获取到 ${segments.size} 个空降片段 for $normalizedBvid cid=$cid" }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "获取空降片段失败: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    suspend fun reportViewedSegment(segmentUuid: String): Boolean = withContext(Dispatchers.IO) {
        if (segmentUuid.isBlank()) return@withContext false
        try {
            client.newCall(buildSponsorBlockViewRequest(segmentUuid)).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "空降片段跳过次数上报失败: ${e.javaClass.simpleName}")
            false
        }
    }
    
    /**
     * 检查当前播放位置是否在某个空降片段内
     * @param segments 片段列表
     * @param currentPositionMs 当前播放位置（毫秒）
     * @return 匹配的片段，没有则返回 null
     */
    fun findSegmentAtPosition(
        segments: List<SponsorSegment>,
        currentPositionMs: Long
    ): SponsorSegment? {
        val currentSeconds = currentPositionMs / 1000f
        return segments.find { segment ->
            currentSeconds >= segment.startTime && currentSeconds < segment.endTime - 0.5f
        }
    }
    
    /**
     * 获取下一个即将到来的空降片段
     * @param segments 片段列表
     * @param currentPositionMs 当前播放位置（毫秒）
     * @param lookAheadMs 提前多少毫秒提示
     * @return 即将到来的片段，没有则返回 null
     */
    fun findUpcomingSegment(
        segments: List<SponsorSegment>,
        currentPositionMs: Long,
        lookAheadMs: Long = 2000
    ): SponsorSegment? {
        val currentSeconds = currentPositionMs / 1000f
        val lookAheadSeconds = lookAheadMs / 1000f
        
        return segments.find { segment ->
            val timeToStart = segment.startTime - currentSeconds
            timeToStart > 0 && timeToStart <= lookAheadSeconds
        }
    }
}

internal fun buildSponsorBlockSegmentsUrl(
    bvid: String,
    cid: Long,
): HttpUrl {
    return "$COMMUNITY_API/segments".toHttpUrl().newBuilder()
        .addQueryParameter("bv", bvid.trim())
        .addQueryParameter("cid", cid.toString())
        .build()
}

internal fun decodeSponsorBlockSegments(
    body: String,
    bvid: String,
    cid: Long,
    categories: List<String> = SponsorCategory.PLAYBACK_CATEGORIES,
    actionTypes: List<String> = SponsorActionType.PLAYBACK_ACTION_TYPES,
): List<SponsorSegment> {
    return communityJson.decodeFromString<List<CommunitySegment>>(body)
        .filter { segment ->
            segment.videoID == bvid && segment.UUID.isNotBlank() &&
                segment.category in categories && segment.actionType in actionTypes &&
                SponsorActionType.supports(segment.category, segment.actionType) &&
                segment.hasValidTimes()
        }
        .sortedBy { it.startTime }
        .map { segment ->
            SponsorSegment(
                segment = listOf(segment.startTime, segment.endTime),
                UUID = segment.UUID,
                category = segment.category,
                actionType = segment.actionType,
                cid = cid,
            )
        }
}

internal fun buildSponsorBlockViewRequest(segmentUuid: String): Request {
    val body = communityJson.encodeToString(CommunityViewReport(segmentUuid))
    return Request.Builder()
        .url("$COMMUNITY_API/viewedVideoSponsorTime")
        .header("User-Agent", "BBTTVV/${BuildConfig.VERSION_NAME}")
        .post(body.toRequestBody("application/json".toMediaType()))
        .build()
}

@Serializable
private data class CommunitySegment(
    val videoID: String,
    val startTime: Float,
    val endTime: Float,
    val category: String,
    val actionType: String,
    val UUID: String,
) {
    fun hasValidTimes(): Boolean {
        if (!startTime.isFinite() || !endTime.isFinite() || startTime < 0f) return false
        return when (actionType) {
            SponsorActionType.POI, SponsorActionType.FULL -> startTime == endTime
            else -> endTime > startTime
        }
    }
}

@Serializable
private data class CommunityViewReport(val UUID: String)
