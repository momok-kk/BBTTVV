package com.bbttvv.app.feature.plugin

import com.bbttvv.app.core.plugin.FeedKind
import com.bbttvv.app.core.plugin.FeedPlugin
import com.bbttvv.app.core.plugin.PluginManager
import com.bbttvv.app.core.plugin.PluginStore
import com.bbttvv.app.core.util.Logger
import com.bbttvv.app.data.model.response.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val PILINARA_FEED_FILTER_PLUGIN_ID = "pilinara_feed_filter"

/**
 * A TV-oriented port of PiliNara's recommendation filter.
 *
 * It only changes the visible projection of already-loaded feeds; source paging,
 * card keys and focus restoration remain owned by their existing controllers.
 */
class PiliNaraFeedFilterPlugin : FeedPlugin {
    override val id: String = PILINARA_FEED_FILTER_PLUGIN_ID
    override val name: String = "推荐流过滤"
    override val description: String = "按时长、播放量、点赞率、关键词和 UP 主规则筛选推荐内容。"
    override val version: String = "1.0.0"
    override val author: String = "PiliNara / BBTTVV"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val _configState = MutableStateFlow(PiliNaraFeedFilterConfig())
    val configState: StateFlow<PiliNaraFeedFilterConfig> = _configState.asStateFlow()

    private data class Rules(
        val config: PiliNaraFeedFilterConfig,
        val titlePatterns: List<Regex> = emptyList(),
        val zonePatterns: List<Regex> = emptyList(),
    )

    @Volatile private var rules = Rules(_configState.value)
    private val changes = Channel<(PiliNaraFeedFilterConfig) -> PiliNaraFeedFilterConfig>(Channel.UNLIMITED)
    private val initialConfig = scope.async { loadConfig() }

    init {
        scope.launch {
            initialConfig.await()
            for (transform in changes) {
                val next = transform(rules.config)
                if (next == rules.config) continue
                applyConfig(next)
                PluginManager.notifyFeedPluginsUpdated()
                try {
                    PluginStore.setConfigJson(PluginManager.getContext(), id, json.encodeToString(PiliNaraFeedFilterConfig.serializer(), next))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Logger.e(TAG, "Failed to save recommendation filter settings", error)
                }
            }
        }
    }

    override suspend fun onEnable() {
        initialConfig.await()
    }

    override fun shouldShowItem(item: VideoItem): Boolean =
        shouldShowItem(item, FeedKind.HOME_RECOMMEND)

    override fun shouldShowItem(item: VideoItem, feedKind: FeedKind): Boolean {
        val snapshot = rules
        return shouldShowFeedItem(snapshot.config, item, feedKind, snapshot.titlePatterns, snapshot.zonePatterns)
    }

    fun setMinDuration(seconds: Long) = updateConfig { it.copy(minDurationSeconds = seconds.coerceAtLeast(0)) }
    fun setMinPlayCount(count: Long) = updateConfig { it.copy(minPlayCount = count.coerceAtLeast(0)) }
    fun setMinLikeRatio(percent: Int) = updateConfig { it.copy(minLikeRatioPercent = percent.coerceIn(0, 100)) }
    fun setExemptFollowed(enabled: Boolean) = updateConfig { it.copy(exemptFollowed = enabled) }
    fun setApplyToPopular(enabled: Boolean) = updateConfig { it.copy(applyToPopular = enabled) }
    fun setTitleKeywords(value: String) = updateConfig { it.copy(titleKeywords = value) }
    fun setZoneKeywords(value: String) = updateConfig { it.copy(zoneKeywords = value) }
    fun setBlockedMids(value: String) = updateConfig { it.copy(blockedMids = parseMids(value)) }
    fun setWhitelistMids(value: String) = updateConfig { it.copy(whitelistMids = parseMids(value)) }

    private suspend fun loadConfig() {
        try {
            val raw = PluginStore.getConfigJson(PluginManager.getContext(), id) ?: return
            applyConfig(json.decodeFromString(PiliNaraFeedFilterConfig.serializer(), raw))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Logger.e(TAG, "Failed to read recommendation filter settings", error)
        }
    }

    private fun updateConfig(transform: (PiliNaraFeedFilterConfig) -> PiliNaraFeedFilterConfig) {
        changes.trySend(transform)
    }

    private fun applyConfig(config: PiliNaraFeedFilterConfig) {
        val previous = rules
        rules = Rules(
            config,
            if (config.titleKeywords == previous.config.titleKeywords) previous.titlePatterns else compileKeywords(config.titleKeywords),
            if (config.zoneKeywords == previous.config.zoneKeywords) previous.zonePatterns else compileKeywords(config.zoneKeywords),
        )
        _configState.value = config
    }

    companion object {
        private const val TAG = "PiliNaraFeedFilter"

        /** One regex per non-empty line. Invalid expressions are ignored, never fatal. */
        internal fun compileKeywords(value: String): List<Regex> = value.lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .mapNotNull { pattern ->
                try {
                    Regex(pattern, RegexOption.IGNORE_CASE)
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            .toList()

        fun parseMids(value: String): Set<Long> = value.lineSequence()
            .map(String::trim)
            .mapNotNull { Regex("\\d+").find(it)?.value?.toLongOrNull() }
            .filter { it > 0L }
            .toSet()

        fun midsEditorValue(mids: Set<Long>): String = mids.sorted().joinToString("\n")
    }
}

@Serializable
data class PiliNaraFeedFilterConfig(
    val minDurationSeconds: Long = 0,
    val minPlayCount: Long = 0,
    val minLikeRatioPercent: Int = 0,
    val titleKeywords: String = "",
    val zoneKeywords: String = "",
    val blockedMids: Set<Long> = emptySet(),
    val whitelistMids: Set<Long> = emptySet(),
    val exemptFollowed: Boolean = true,
    val applyToPopular: Boolean = false,
)

internal fun shouldShowFeedItem(
    config: PiliNaraFeedFilterConfig,
    item: VideoItem,
    feedKind: FeedKind,
    titlePatterns: List<Regex>,
    zonePatterns: List<Regex>,
): Boolean {
    if (feedKind == FeedKind.HOME_POPULAR && !config.applyToPopular) return true
    if (feedKind != FeedKind.HOME_RECOMMEND && feedKind != FeedKind.HOME_POPULAR) return true

    val mid = item.owner.mid
    if (mid > 0L && mid in config.whitelistMids) return true
    if (feedKind == FeedKind.HOME_RECOMMEND && config.exemptFollowed && item.isFollowed) return true
    if (item.contentType != "bangumi" && item.contentType != "picture") {
        if (item.duration > 0 && item.duration < config.minDurationSeconds) return false
        val views = item.stat.view.toLong()
        val likes = item.stat.like.toLong()
        if (views >= 0L && views < config.minPlayCount) return false
        if (views > 0L && likes >= 0L && likes * 100L < config.minLikeRatioPercent.toLong() * views) return false
    }
    if (titlePatterns.any { it.containsMatchIn(item.title) }) return false
    if (mid > 0L && mid in config.blockedMids) return false
    if (zonePatterns.any { it.containsMatchIn(item.tname) }) return false
    return true
}
