package com.bbttvv.app.ui.home

import com.bbttvv.app.core.plugin.FeedKind
import com.bbttvv.app.core.plugin.PluginManager
import com.bbttvv.app.core.plugin.json.JsonPluginManager
import com.bbttvv.app.core.util.Logger
import com.bbttvv.app.data.model.response.VideoItem
import com.bbttvv.app.feature.plugin.AdFilterPlugin
import kotlinx.coroutines.CancellationException

/** Projects visible home videos while the caller keeps the original page for rule changes. */
internal suspend fun filterHomeFeedVideos(
    videos: List<VideoItem>,
    feedKind: FeedKind,
    recordStats: Boolean,
): List<VideoItem> {
    val jsonFiltered = JsonPluginManager.filterVideos(videos, recordStats = recordStats)
    val visible = PluginManager.filterFeedItems(jsonFiltered, feedKind)
    if (feedKind != FeedKind.HOME_RECOMMEND && feedKind != FeedKind.HOME_POPULAR) return visible
    val adFilter = PluginManager.getEnabledPlugins(AdFilterPlugin::class).firstOrNull() ?: return visible
    return try {
        adFilter.filterVideoTags(visible)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Logger.e("HomeFeedFilters", "Video tag filter failed", error)
        visible
    }
}
