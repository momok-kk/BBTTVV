package com.bbttvv.app.ui.home

import com.bbttvv.app.data.model.response.BangumiIndexData
import com.bbttvv.app.data.model.response.BangumiItem
import com.bbttvv.app.data.model.response.Owner
import com.bbttvv.app.data.model.response.VideoItem

/**
 * 影院 Tab 的 PGC 分类目录。
 * seasonType 与 pgc/season/index/result 的 season_type 一致：
 * 1=番剧 2=电影 3=纪录片 4=国创 5=电视剧 7=综艺。
 * 电影放在首位：该 Tab 的主要诉求是浏览正版电影，其余类型同机制扩展。
 */
data class CinemaCategory(
    val label: String,
    val seasonType: Int,
)

val defaultCinemaCategories = listOf(
    CinemaCategory(label = "电影", seasonType = 2),
    CinemaCategory(label = "番剧", seasonType = 1),
    CinemaCategory(label = "国创", seasonType = 4),
    CinemaCategory(label = "电视剧", seasonType = 5),
    CinemaCategory(label = "纪录片", seasonType = 3),
    CinemaCategory(label = "综艺", seasonType = 7),
)

/** PGC 索引是否还有下一页，供网格分页终止判断。 */
internal fun cinemaIndexEndReached(data: BangumiIndexData): Boolean =
    data.hasNext == 0 || data.list.isNullOrEmpty()

/**
 * PGC 季条目 → 首页卡片模型。
 * 伪 bvid "ss$seasonId" 复用既有的番剧详情导航（AppNavigation.openVideoDetail 的 ss 分支）
 * 与 ss/ep 卡片渲染分支；焦点详情预取对该前缀已短路，不会产生无效请求。
 */
internal fun BangumiItem.toCinemaVideoItem(): VideoItem {
    val scoreText = score.takeIf { it.isNotBlank() }?.let { "${it}分" }
    val badgeText = badge.takeIf { it.isNotBlank() }
    val metaText = listOfNotNull(scoreText, badgeText).joinToString(" · ")
    return VideoItem(
        id = seasonId,
        bvid = "ss$seasonId",
        title = title,
        pic = cover,
        owner = Owner(mid = mediaId, name = subtitle),
        tname = seasonTypeName,
        collectionSubtitle = metaText.ifBlank {
            newEp?.indexShow.orEmpty().ifBlank { seasonTypeName.ifBlank { "影视" } }
        }
    )
}
