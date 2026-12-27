package com.bbttvv.app.feature.plugin

import com.bbttvv.app.core.database.entity.BlockedUp
import com.bbttvv.app.core.network.NetworkModule
import com.bbttvv.app.core.plugin.DanmakuItem
import com.bbttvv.app.core.plugin.DanmakuPlugin
import com.bbttvv.app.core.plugin.DanmakuStyle
import com.bbttvv.app.core.plugin.FeedPlugin
import com.bbttvv.app.core.plugin.Plugin
import com.bbttvv.app.core.plugin.PluginCapability
import com.bbttvv.app.core.plugin.PluginCapabilityManifest
import com.bbttvv.app.core.plugin.PluginInfo
import com.bbttvv.app.core.plugin.PluginManager
import com.bbttvv.app.core.plugin.PluginStore
import com.bbttvv.app.core.store.SettingsManager
import com.bbttvv.app.core.util.Logger
import com.bbttvv.app.data.model.response.SponsorBlockMarkerMode
import com.bbttvv.app.data.model.response.SponsorCategory
import com.bbttvv.app.data.model.response.VideoItem
import com.bbttvv.app.data.model.response.resolveSponsorBlockMarkerMode
import com.bbttvv.app.data.repository.BlockedUpRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

const val SPONSOR_BLOCK_PLUGIN_ID = "sponsor_block"
const val AD_FILTER_PLUGIN_ID = "ad_filter"
const val DANMAKU_ENHANCE_PLUGIN_ID = "danmaku_enhance"

private val pluginJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
enum class SponsorCategoryMode {
    DISABLED,
    MARKER_ONLY,
    MANUAL,
    AUTO,
}

fun SponsorCategoryMode.categoryModeLabel(): String = when (this) {
    SponsorCategoryMode.DISABLED -> "关闭"
    SponsorCategoryMode.MARKER_ONLY -> "仅标记"
    SponsorCategoryMode.MANUAL -> "手动跳过"
    SponsorCategoryMode.AUTO -> "自动跳过"
}

private fun resolveSponsorCategoryMode(rawValue: String?): SponsorCategoryMode {
    return SponsorCategoryMode.entries.firstOrNull { mode ->
        mode.name.equals(rawValue, ignoreCase = true)
    } ?: SponsorCategoryMode.DISABLED
}

@Serializable
data class SponsorBlockConfig(
    val autoSkip: Boolean = true,
    val markerModeRaw: String = SponsorBlockMarkerMode.SPONSOR_ONLY.name,
    val showSkipPrompt: Boolean = true,
    val skipSponsor: Boolean = true,
    val skipSelfPromo: Boolean = true,
    val skipIntro: Boolean = true,
    val skipOutro: Boolean = true,
    val skipInteraction: Boolean = true,
    val skipPreview: Boolean = false,
    val skipFiller: Boolean = false,
    val skipPadding: Boolean = true,
    val musicOfftopicModeRaw: String = SponsorCategoryMode.DISABLED.name,
    val muteJumpscare: Boolean = true,
) {
    val markerMode: SponsorBlockMarkerMode
        get() = resolveSponsorBlockMarkerMode(markerModeRaw)

    val musicOfftopicMode: SponsorCategoryMode
        get() = resolveSponsorCategoryMode(musicOfftopicModeRaw)

    fun normalized(): SponsorBlockConfig = copy(
        markerModeRaw = markerMode.name,
        musicOfftopicModeRaw = musicOfftopicMode.name,
    )

    fun isCategoryEnabled(category: String): Boolean = when (category) {
        SponsorCategory.SPONSOR -> skipSponsor
        SponsorCategory.SELFPROMO -> skipSelfPromo
        SponsorCategory.INTRO -> skipIntro
        SponsorCategory.OUTRO -> skipOutro
        SponsorCategory.INTERACTION -> skipInteraction
        SponsorCategory.PREVIEW -> skipPreview
        SponsorCategory.FILLER -> skipFiller
        SponsorCategory.MUSIC_OFFTOPIC -> musicOfftopicMode != SponsorCategoryMode.DISABLED
        SponsorCategory.PADDING -> skipPadding
        SponsorCategory.JUMPSCARE -> muteJumpscare
        SponsorCategory.POI_HIGHLIGHT,
        SponsorCategory.CHAPTER -> true
        else -> false
    }

    fun playbackMode(category: String): SponsorCategoryMode {
        if (category == SponsorCategory.MUSIC_OFFTOPIC) return musicOfftopicMode
        if (!isCategoryEnabled(category)) return SponsorCategoryMode.DISABLED
        return if (autoSkip) SponsorCategoryMode.AUTO else SponsorCategoryMode.MANUAL
    }
}

fun List<PluginInfo>.findSponsorBlockPluginInfo(): PluginInfo? {
    return firstOrNull { it.plugin.id == SPONSOR_BLOCK_PLUGIN_ID }
}

fun List<PluginInfo>.findSponsorBlockPlugin(): SponsorBlockPlugin? {
    return findSponsorBlockPluginInfo()?.plugin as? SponsorBlockPlugin
}

class SponsorBlockPlugin : Plugin {
    override val id: String = SPONSOR_BLOCK_PLUGIN_ID
    override val name: String = "空降助手"
    override val description: String = "基于 SponsorBlock 自动跳过片头片尾、恰饭和其他可跳过片段。"
    override val version: String = "1.0.0"
    override val author: String = "BBTTVV"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _configState = MutableStateFlow(SponsorBlockConfig())
    val configState: StateFlow<SponsorBlockConfig> = _configState.asStateFlow()

    init {
        scope.launch {
            loadConfigFromStore()
        }
    }

    override suspend fun onEnable() {
        loadConfigFromStore()
        Logger.d("SponsorBlockPlugin", "SponsorBlock plugin enabled")
    }

    override suspend fun onDisable() {
        Logger.d("SponsorBlockPlugin", "SponsorBlock plugin disabled")
    }

    fun setAutoSkip(enabled: Boolean) {
        persistConfig(_configState.value.copy(autoSkip = enabled))
    }

    fun setMarkerMode(mode: SponsorBlockMarkerMode) {
        persistConfig(_configState.value.copy(markerModeRaw = mode.name))
    }

    fun setShowSkipPrompt(enabled: Boolean) {
        persistConfig(_configState.value.copy(showSkipPrompt = enabled))
    }

    fun setSkipSponsor(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipSponsor = enabled))
    }

    fun setSkipSelfPromo(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipSelfPromo = enabled))
    }

    fun setSkipIntro(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipIntro = enabled))
    }

    fun setSkipOutro(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipOutro = enabled))
    }

    fun setSkipInteraction(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipInteraction = enabled))
    }

    fun setSkipPreview(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipPreview = enabled))
    }

    fun setSkipFiller(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipFiller = enabled))
    }

    fun setSkipPadding(enabled: Boolean) {
        persistConfig(_configState.value.copy(skipPadding = enabled))
    }

    fun setMusicOfftopicMode(mode: SponsorCategoryMode) {
        persistConfig(_configState.value.copy(musicOfftopicModeRaw = mode.name))
    }

    fun setMuteJumpscare(enabled: Boolean) {
        persistConfig(_configState.value.copy(muteJumpscare = enabled))
    }

    private suspend fun loadConfigFromStore() {
        val context = PluginManager.getContext()
        val raw = PluginStore.getConfigJson(context, id)
        val config = raw?.let {
            runCatching { pluginJson.decodeFromString<SponsorBlockConfig>(it).normalized() }
                .onFailure { error -> Logger.e("SponsorBlockPlugin", "Failed to decode config", error) }
                .getOrNull()
        } ?: SponsorBlockConfig(
            autoSkip = SettingsManager.consumeLegacySponsorBlockAutoSkip(
                context = context,
                defaultValue = false
            )
        )
        _configState.value = config
        if (raw == null) {
            persistConfig(config)
        }
    }

    private fun persistConfig(config: SponsorBlockConfig) {
        val normalizedConfig = config.normalized()
        _configState.value = normalizedConfig
        scope.launch {
            runCatching {
                PluginStore.setConfigJson(
                    context = PluginManager.getContext(),
                    pluginId = id,
                    configJson = pluginJson.encodeToString(normalizedConfig)
                )
            }.onFailure { error ->
                Logger.e("SponsorBlockPlugin", "Failed to persist config", error)
            }
        }
    }
}

@Serializable
data class AdFilterConfig(
    val filterSponsored: Boolean = true,
    val filterClickbait: Boolean = true,
    val filterLowQuality: Boolean = false,
    val minViewCount: Int = 1000,
    val blockedUpNames: List<String> = emptyList(),
    val blockedUpMids: List<Long> = emptyList(),
    val blockedKeywords: List<String> = emptyList(),
    val blockedTagKeywords: List<String> = emptyList(),
)

class AdFilterPlugin : FeedPlugin {
    override val id: String = AD_FILTER_PLUGIN_ID
    override val name: String = "去广告增强"
    override val description: String = "过滤营销推广、夸张标题、已拉黑的 UP 主和指定的视频标签。"
    override val version: String = "1.1.0"
    override val author: String = "BBTTVV"
    override val capabilityManifest = PluginCapabilityManifest(
        pluginId = id,
        displayName = name,
        version = version,
        apiVersion = 1,
        entryClassName = "com.bbttvv.app.feature.plugin.AdFilterPlugin",
        capabilities = setOf(PluginCapability.NETWORK, PluginCapability.PLUGIN_STORAGE),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val blockedUpRepository by lazy { BlockedUpRepository(PluginManager.getContext()) }

    private val _configState = MutableStateFlow(AdFilterConfig())
    val configState: StateFlow<AdFilterConfig> = _configState.asStateFlow()

    private val _blockedUps = MutableStateFlow<List<BlockedUp>>(emptyList())
    val blockedUps: StateFlow<List<BlockedUp>> = _blockedUps.asStateFlow()
    private val _recentMatches = MutableStateFlow<List<AdFilterRecord>>(emptyList())
    internal val recentMatches = _recentMatches.asStateFlow()

    @Volatile private var blockedMidSet: Set<Long> = emptySet()
    private var blockedObserverJob: Job? = null

    private val tagFilter = VideoTagFilter(loadTags = { bvid ->
        val response = NetworkModule.guestApi.getVideoTags(bvid)
        check(response.code == 0) { "Archive tag request failed" }
        response.data.orEmpty().map { it.tag_name }
    })
    private val changes = Channel<(AdFilterConfig) -> AdFilterConfig>(Channel.UNLIMITED)
    private val initialConfig = scope.async { loadConfigFromStore() }

    init {
        scope.launch {
            initialConfig.await()
            for (transform in changes) {
                val current = _configState.value
                val next = transform(current)
                if (next == current) continue
                _configState.value = next
                PluginManager.notifyFeedPluginsUpdated()
                try {
                    PluginStore.setConfigJson(PluginManager.getContext(), id, pluginJson.encodeToString(next))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Logger.e("AdFilterPlugin", "Failed to persist config", error)
                }
            }
        }
    }

    override suspend fun onEnable() {
        initialConfig.await()
        startBlockedObserver()
        Logger.d("AdFilterPlugin", "Ad filter plugin enabled")
    }

    override suspend fun onDisable() {
        stopBlockedObserver()
        Logger.d("AdFilterPlugin", "Ad filter plugin disabled")
    }

    override fun shouldShowItem(item: VideoItem): Boolean {
        val match = findAdFilterMatch(item, _configState.value, blockedMidSet) ?: return true
        recordMatch(item, match)
        return false
    }

    internal suspend fun filterVideoTags(items: List<VideoItem>): List<VideoItem> {
        val configuredWords = _configState.value.blockedTagKeywords
        val words = configuredWords.map(String::trim).filter(String::isNotEmpty).distinct()
        val matches = tagFilter.findMatches(items, words)
        if (matches.isEmpty() || configuredWords != _configState.value.blockedTagKeywords) return items
        return items.filterNot { item ->
            val term = matches[item.bvid] ?: return@filterNot false
            recordMatch(item, AdFilterMatch("视频标签", term))
            true
        }
    }

    private fun recordMatch(item: VideoItem, match: AdFilterMatch) {
        val key = item.bvid.ifBlank { "${item.owner.mid}:${item.title}" }
        val record = AdFilterRecord(key, item.title, match)
        _recentMatches.update { previous ->
            if (previous.any { it == record }) previous
            else (listOf(record) + previous.filterNot { it.videoKey == key }).take(5)
        }
    }

    fun setFilterSponsored(enabled: Boolean) = updateConfig { it.copy(filterSponsored = enabled) }

    fun setFilterClickbait(enabled: Boolean) = updateConfig { it.copy(filterClickbait = enabled) }

    fun setFilterLowQuality(enabled: Boolean) = updateConfig { it.copy(filterLowQuality = enabled) }

    fun setMinViewCount(minViewCount: Int) = updateConfig { it.copy(minViewCount = minViewCount.coerceAtLeast(1)) }

    fun addBlockedUpName(name: String) = updateConfig {
        it.copy(blockedUpNames = addRule(it.blockedUpNames, name))
    }

    fun removeBlockedUpName(name: String) = updateConfig { config ->
        config.copy(blockedUpNames = config.blockedUpNames.filterNot { it.equals(name, ignoreCase = true) })
    }

    fun addBlockedUpMid(mid: Long) = updateConfig {
        if (mid <= 0L || mid in it.blockedUpMids) it else it.copy(blockedUpMids = it.blockedUpMids + mid)
    }

    fun removeBlockedUpMid(mid: Long) = updateConfig { it.copy(blockedUpMids = it.blockedUpMids - mid) }

    fun addBlockedKeyword(keyword: String) = updateConfig {
        it.copy(blockedKeywords = addRule(it.blockedKeywords, keyword))
    }

    fun removeBlockedKeyword(keyword: String) = updateConfig { config ->
        config.copy(blockedKeywords = config.blockedKeywords.filterNot { it.equals(keyword, ignoreCase = true) })
    }

    fun setBlockedTagKeywords(value: String) = updateConfig { config ->
        config.copy(blockedTagKeywords = value.lineSequence().map(String::trim)
            .filter(String::isNotEmpty).distinctBy(String::lowercase).toList())
    }

    private fun addRule(rules: List<String>, value: String): List<String> {
        val term = value.trim()
        return if (term.isEmpty() || rules.any { it.equals(term, ignoreCase = true) }) rules else rules + term
    }

    suspend fun unblockUploader(mid: Long) {
        blockedUpRepository.unblockUp(mid)
    }

    private fun startBlockedObserver() {
        if (blockedObserverJob != null) return
        blockedObserverJob = scope.launch {
            blockedUpRepository.getAllBlockedUps().collectLatest { blockedUps ->
                _blockedUps.value = blockedUps
                blockedMidSet = blockedUps.map { it.mid }.toSet()
                PluginManager.notifyFeedPluginsUpdated()
            }
        }
    }

    private fun stopBlockedObserver() {
        blockedObserverJob?.cancel()
        blockedObserverJob = null
    }

    private suspend fun loadConfigFromStore() {
        try {
            val raw = PluginStore.getConfigJson(PluginManager.getContext(), id) ?: return
            _configState.value = pluginJson.decodeFromString<AdFilterConfig>(raw)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Logger.e("AdFilterPlugin", "Failed to read config", error)
        }
    }

    private fun updateConfig(transform: (AdFilterConfig) -> AdFilterConfig) {
        changes.trySend(transform)
    }
}

@Serializable
data class DanmakuEnhanceConfig(
    val enableFilter: Boolean = true,
    val enableHighlight: Boolean = true,
    val blockedKeywords: String = "剧透,前方高能",
    val blockedUserIds: String = "",
    val highlightKeywords: String = "同传,中文字幕,翻译"
)

class DanmakuEnhancePlugin : DanmakuPlugin {
    override val id: String = DANMAKU_ENHANCE_PLUGIN_ID
    override val name: String = "弹幕增强"
    override val description: String = "提供关键词屏蔽、用户屏蔽和同传高亮。"
    override val version: String = "1.0.0"
    override val author: String = "BBTTVV"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _configState = MutableStateFlow(DanmakuEnhanceConfig())
    val configState: StateFlow<DanmakuEnhanceConfig> = _configState.asStateFlow()

    @Volatile
    private var blockedKeywordsCache: List<String> = splitKeywords(_configState.value.blockedKeywords)
    @Volatile
    private var blockedUsersCache: List<String> = splitKeywords(_configState.value.blockedUserIds)
    @Volatile
    private var highlightKeywordsCache: List<String> = splitKeywords(_configState.value.highlightKeywords)

    init {
        scope.launch {
            loadConfigFromStore()
        }
    }

    override suspend fun onEnable() {
        loadConfigFromStore()
        PluginManager.notifyDanmakuPluginsUpdated()
        Logger.d("DanmakuEnhancePlugin", "Danmaku enhance plugin enabled")
    }

    override suspend fun onDisable() {
        PluginManager.notifyDanmakuPluginsUpdated()
        Logger.d("DanmakuEnhancePlugin", "Danmaku enhance plugin disabled")
    }

    override fun filterDanmaku(danmaku: DanmakuItem): DanmakuItem? {
        val config = _configState.value
        if (!config.enableFilter) return danmaku
        if (blockedKeywordsCache.any { keyword -> danmaku.content.contains(keyword, ignoreCase = true) }) {
            return null
        }
        if (blockedUsersCache.any { userId ->
                val normalized = userId.trim().lowercase()
                normalized.isNotEmpty() && danmaku.userId.lowercase().contains(normalized)
            }
        ) {
            return null
        }
        return danmaku
    }

    override fun styleDanmaku(danmaku: DanmakuItem): DanmakuStyle? {
        val config = _configState.value
        if (!config.enableHighlight) return null
        if (highlightKeywordsCache.any { keyword -> danmaku.content.contains(keyword, ignoreCase = true) }) {
            return DanmakuStyle(
                textColor = androidx.compose.ui.graphics.Color(0xFFFFD54F),
                backgroundColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.4f),
                bold = true,
                scale = 1.08f
            )
        }
        return null
    }

    fun setEnableFilter(enabled: Boolean) {
        persistConfig(_configState.value.copy(enableFilter = enabled))
    }

    fun setEnableHighlight(enabled: Boolean) {
        persistConfig(_configState.value.copy(enableHighlight = enabled))
    }

    fun setBlockedKeywords(rawValue: String) {
        persistConfig(_configState.value.copy(blockedKeywords = rawValue))
    }

    fun setBlockedUserIds(rawValue: String) {
        persistConfig(_configState.value.copy(blockedUserIds = rawValue))
    }

    fun setHighlightKeywords(rawValue: String) {
        persistConfig(_configState.value.copy(highlightKeywords = rawValue))
    }

    private suspend fun loadConfigFromStore() {
        val context = PluginManager.getContext()
        val raw = PluginStore.getConfigJson(context, id)
        val config = raw?.let {
            runCatching { pluginJson.decodeFromString<DanmakuEnhanceConfig>(it) }
                .onFailure { error -> Logger.e("DanmakuEnhancePlugin", "Failed to decode config", error) }
                .getOrNull()
        } ?: DanmakuEnhanceConfig()
        _configState.value = config
        refreshCaches(config)
    }

    private fun persistConfig(config: DanmakuEnhanceConfig) {
        _configState.value = config
        refreshCaches(config)
        scope.launch {
            runCatching {
                PluginStore.setConfigJson(
                    context = PluginManager.getContext(),
                    pluginId = id,
                    configJson = pluginJson.encodeToString(config)
                )
            }.onFailure { error ->
                Logger.e("DanmakuEnhancePlugin", "Failed to persist config", error)
            }
            PluginManager.notifyDanmakuPluginsUpdated()
        }
    }

    private fun refreshCaches(config: DanmakuEnhanceConfig) {
        blockedKeywordsCache = splitKeywords(config.blockedKeywords)
        blockedUsersCache = splitKeywords(config.blockedUserIds)
        highlightKeywordsCache = splitKeywords(config.highlightKeywords)
    }

    private fun splitKeywords(value: String): List<String> {
        return value.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
}
