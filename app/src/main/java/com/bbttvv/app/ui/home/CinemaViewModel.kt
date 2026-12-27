package com.bbttvv.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bbttvv.app.core.paging.PagedFeedGridState
import com.bbttvv.app.core.paging.appliedOrNull
import com.bbttvv.app.core.util.Logger
import com.bbttvv.app.data.model.response.VideoItem
import com.bbttvv.app.data.repository.BangumiRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CinemaUiState(
    val categories: List<CinemaCategory> = defaultCinemaCategories,
    val selectedCategoryIndex: Int = 0,
    val videos: List<VideoItem> = emptyList(),
    val isLoading: Boolean = false,
    val isError: Boolean = false,
    val errorMsg: String? = null,
    val hasMore: Boolean = true
)

/**
 * 影院 Tab 数据源：PGC 索引（番剧/电影/国创/电视剧/纪录片/综艺）。
 * 分页与竞态语义与 [PopularViewModel] 一致（generation 守卫、分类缓存、loadPending 去重），
 * 但内容为 PGC 季卡片，不经过 UGC feed 插件（广告/JSON 规则）过滤。
 */
class CinemaViewModel : ViewModel() {
    private class CategoryFeed {
        val grid = PagedFeedGridState<Int, VideoItem, VideoItem>(initialKey = 1)
        val operations = Mutex()
        var loadPending = false
    }

    private val _uiState = MutableStateFlow(CinemaUiState())
    val uiState: StateFlow<CinemaUiState> = _uiState.asStateFlow()

    private val categoryFeeds = mutableMapOf<Int, CategoryFeed>()
    private var initialLoadStarted = false

    fun onEnter() {
        if (initialLoadStarted) return
        initialLoadStarted = true
        loadCategory(index = _uiState.value.selectedCategoryIndex, refresh = true)
    }

    fun selectCategory(index: Int) {
        // The unified header can select a category before this page is first composed.
        initialLoadStarted = true
        val safeIndex = index.coerceIn(0, defaultCinemaCategories.lastIndex)
        if (safeIndex == _uiState.value.selectedCategoryIndex) {
            loadCategory(index = safeIndex, refresh = true)
            return
        }

        val target = feedForCategory(safeIndex)
        val cachedVideos = target.grid.visibleSnapshot()
        _uiState.update {
            it.copy(
                selectedCategoryIndex = safeIndex,
                videos = cachedVideos,
                isLoading = target.loadPending,
                isError = false,
                errorMsg = null,
                hasMore = !target.grid.snapshot().endReached
            )
        }
        if (cachedVideos.isEmpty()) {
            loadCategory(index = safeIndex, refresh = true)
        }
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.isLoading || !state.hasMore) return
        loadCategory(index = state.selectedCategoryIndex, refresh = false)
    }

    fun refresh() {
        loadCategory(index = _uiState.value.selectedCategoryIndex, refresh = true)
    }

    private fun loadCategory(index: Int, refresh: Boolean) {
        val category = defaultCinemaCategories.getOrNull(index) ?: return
        val categoryFeed = feedForCategory(index)
        val feed = categoryFeed.grid
        val snapshot = feed.snapshot()
        if (categoryFeed.loadPending || (!refresh && snapshot.endReached)) return
        categoryFeed.loadPending = true

        val expectedGeneration = if (refresh) snapshot.generation + 1 else snapshot.generation
        val page = if (refresh) 1 else snapshot.nextKey
        _uiState.update {
            if (it.selectedCategoryIndex == index) {
                it.copy(
                    isLoading = true,
                    isError = false,
                    errorMsg = null
                )
            } else {
                it
            }
        }

        viewModelScope.launch {
            try {
                Logger.d("CinemaViewModel", "Loading category=${category.label}, seasonType=${category.seasonType}, page=$page")
                val fetchPage: suspend (Int) -> PagedFeedGridState.Page<Int, VideoItem, VideoItem> = { pageKey ->
                    val data = BangumiRepository.getBangumiIndex(
                        seasonType = category.seasonType,
                        page = pageKey,
                        pageSize = 30
                    ).getOrElse { error ->
                        throw Exception("影院内容加载失败：${error.message ?: "未知错误"}")
                    }
                    val items = data.list.orEmpty().map { it.toCinemaVideoItem() }
                    val endReached = cinemaIndexEndReached(data)
                    PagedFeedGridState.Page(
                        sourceItems = items,
                        visibleItems = items,
                        nextKey = if (!endReached && items.isNotEmpty()) pageKey + 1 else pageKey,
                        endReached = endReached || items.isEmpty()
                    )
                }
                val loadResult = categoryFeed.operations.withLock {
                    if (refresh) {
                        feed.refresh(fetch = fetchPage, reduce = { _, page -> page })
                    } else {
                        feed.loadNextPage(isRefresh = false, fetch = fetchPage, reduce = { _, page -> page })
                    }
                }

                loadResult.appliedOrNull() ?: return@launch
                val visibleVideos = feed.visibleSnapshot()

                _uiState.update { state ->
                    if (state.selectedCategoryIndex == index) {
                        state.copy(
                            videos = visibleVideos,
                            isLoading = false,
                            isError = false,
                            errorMsg = null,
                            hasMore = !feed.snapshot().endReached
                        )
                    } else {
                        state
                    }
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (feed.snapshot().generation != expectedGeneration) return@launch
                Logger.e("CinemaViewModel", "Failed to load category=${category.label}", error)
                _uiState.update { state ->
                    if (state.selectedCategoryIndex == index) {
                        state.copy(
                            isLoading = false,
                            isError = true,
                            errorMsg = error.message ?: "未知错误"
                        )
                    } else {
                        state
                    }
                }
            } finally {
                categoryFeed.loadPending = false
            }
        }
    }

    private fun feedForCategory(index: Int): CategoryFeed {
        return categoryFeeds.getOrPut(index) { CategoryFeed() }
    }
}
