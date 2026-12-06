package com.bbttvv.app.feature.plugin

import com.bbttvv.app.data.model.response.VideoItem

internal data class AdFilterMatch(val rule: String, val term: String)

internal data class AdFilterRecord(
    val videoKey: String,
    val title: String,
    val match: AdFilterMatch,
)

private val adKeywords = listOf(
    "商业合作", "恰饭", "推广", "广告", "赞助", "植入",
    "品牌合作", "合作推广", "本期合作", "本视频由",
    "官方活动", "官方推荐", "种草", "优惠券", "领券"
)
private val clickbaitKeywords = listOf(
    "震惊", "太离谱", "绝了", "一定要看", "必看", "看哭了",
    "99%的人不知道", "你一定不知道", "曝光", "揭秘", "封神"
)

internal fun findAdFilterMatch(
    item: VideoItem,
    config: AdFilterConfig,
    blockedMids: Set<Long>,
): AdFilterMatch? {
    val mid = item.owner.mid
    if (mid > 0 && (mid in blockedMids || mid in config.blockedUpMids)) {
        return AdFilterMatch("UP 主黑名单", "MID $mid")
    }
    val ownerName = item.owner.name.trim()
    config.blockedUpNames.firstOrNull { name ->
        val term = name.trim()
        term.isNotEmpty() && ownerName.contains(term, ignoreCase = true)
    }?.let { return AdFilterMatch("UP 主名称", it) }

    val title = item.title.trim()
    config.blockedKeywords.firstOrNull { word ->
        val term = word.trim()
        term.isNotEmpty() && title.contains(term, ignoreCase = true)
    }?.let { return AdFilterMatch("标题屏蔽词", it) }

    if (config.filterSponsored) {
        adKeywords.firstOrNull { title.contains(it, ignoreCase = true) }
            ?.let { return AdFilterMatch("营销推广", it) }
    }
    if (config.filterClickbait) {
        clickbaitKeywords.firstOrNull { title.contains(it, ignoreCase = true) }
            ?.let { return AdFilterMatch("标题党", it) }
    }
    if (config.filterLowQuality && item.stat.view in 1 until config.minViewCount) {
        return AdFilterMatch("低播放量", "${item.stat.view} 次")
    }
    return null
}
