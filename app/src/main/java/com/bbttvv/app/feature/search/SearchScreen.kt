package com.bbttvv.app.feature.search

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.recyclerview.widget.RecyclerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.bbttvv.app.data.model.response.SearchType
import com.bbttvv.app.data.model.response.VideoItem
import com.bbttvv.app.data.repository.SearchOrder
import com.bbttvv.app.ui.components.AppTopBarDefaults
import com.bbttvv.app.ui.components.AppTopLevelTab
import com.bbttvv.app.ui.components.TvTextInput
import com.bbttvv.app.ui.home.HomeFocusCoordinator
import com.bbttvv.app.ui.home.HomeFocusEntryHint
import com.bbttvv.app.ui.home.HomeFocusRegion
import com.bbttvv.app.ui.home.HomeFocusTarget
import com.bbttvv.app.ui.home.HomeRecommendGridFocusState
import com.bbttvv.app.ui.home.HomeCollapsingHeaderGrid
import com.bbttvv.app.ui.home.LocalHomeTabActive
import com.bbttvv.app.ui.home.VideoCardRecyclerGrid
import com.bbttvv.app.ui.home.rememberHomeCollapsingHeaderState
import com.bbttvv.app.ui.theme.LocalIsLightTheme
import com.bbttvv.app.ui.theme.LocalTvSemanticColors

@Composable
internal fun SearchScreen(
    onBack: () -> Unit,
    onRequestTopBarFocus: () -> Unit = {},
    onOpenVideo: (String, VideoItem) -> Unit,
    onOpenUp: (Long) -> Unit = {},
    focusCoordinator: HomeFocusCoordinator? = null,
    focusTab: AppTopLevelTab? = null,
    videoCardRecycledViewPool: RecyclerView.RecycledViewPool? = null,
    viewModel: SearchViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isLightTheme = LocalIsLightTheme.current
    val isHomeTabActive = LocalHomeTabActive.current
    val searchBarFocusRequester = remember { FocusRequester() }
    val visibleSearchTypes = remember { listOf(SearchType.VIDEO, SearchType.UP) }
    val categoryFocusRequesters = remember {
        List(visibleSearchTypes.size) { FocusRequester() }
    }
    val orderFocusRequesters = remember { SearchOrder.entries.associateWith { FocusRequester() } }
    val videoGridFocusState = remember { HomeRecommendGridFocusState() }
    val firstHotSearchFocusRequester = remember { FocusRequester() }
    val historyKeywords = uiState.historyList.map { it.keyword }
    val historyFocusRequesters = remember(historyKeywords) {
        List(historyKeywords.size) { FocusRequester() }
    }
    val searchResultsMode = uiState.hasSubmittedQuery
    val showVideoOrder = !searchResultsMode || uiState.searchType == SearchType.VIDEO
    var searchInputHasFocus by remember { mutableStateOf(false) }
    var searchCategoryHasFocus by remember { mutableStateOf(false) }
    var searchOrderHasFocus by remember { mutableStateOf(false) }
    var videoGridHasFocus by remember { mutableStateOf(false) }
    var pendingSearchHomeFocus by remember { mutableStateOf(false) }
    var pendingSubmittedResultFocus by remember { mutableStateOf(false) }
    val latestSearchInputHasFocus by rememberUpdatedState(searchInputHasFocus)
    val latestSearchCategoryHasFocus by rememberUpdatedState(searchCategoryHasFocus)
    val latestSearchOrderHasFocus by rememberUpdatedState(searchOrderHasFocus)
    val latestVideoOrder by rememberUpdatedState(uiState.videoOrder)
    val searchResultHeaderState = rememberHomeCollapsingHeaderState()
    val hotColumnCount = 2

    LaunchedEffect(isHomeTabActive) {
        if (isHomeTabActive) {
            viewModel.onEnter()
        }
    }

    fun noteSearchRegionFocused(region: HomeFocusRegion) {
        if (!isHomeTabActive) return
        val tab = focusTab ?: return
        focusCoordinator?.onContentRegionFocused(tab, region)
        focusCoordinator?.onContentRowFocused(0)
    }

    fun returnToSearchHomeFromResultGrid(): Boolean {
        if (!isHomeTabActive || !searchResultsMode) return false
        viewModel.returnToSearchHome()
        videoGridHasFocus = false
        pendingSearchHomeFocus = true
        return true
    }

    fun requestSearchInputFocus(): Boolean {
        if (!isHomeTabActive) return false
        searchResultHeaderState.reset()
        return runCatching {
            val focused = searchBarFocusRequester.requestFocus()
            if (focused) {
                noteSearchRegionFocused(HomeFocusRegion.SearchInput)
            }
            focused
        }.getOrDefault(false)
    }

    fun requestSearchCategoryFocus(): Boolean {
        if (!isHomeTabActive) return false
        if (!searchResultsMode) return false
        searchResultHeaderState.reset()
        val selectedIndex = visibleSearchTypes.indexOf(uiState.searchType)
            .takeIf { index -> index >= 0 }
            ?: 0
        val requester = categoryFocusRequesters.getOrNull(selectedIndex) ?: return false
        return runCatching {
            val focused = requester.requestFocus()
            if (focused) {
                noteSearchRegionFocused(HomeFocusRegion.SearchCategory)
            }
            focused
        }.getOrDefault(false)
    }

    fun requestSearchOrderFocus(): Boolean {
        if (!isHomeTabActive || !showVideoOrder) return false
        searchResultHeaderState.reset()
        return runCatching { orderFocusRequesters.getValue(latestVideoOrder).requestFocus() }.getOrDefault(false)
    }

    fun requestHistoryOrHotSearchFocus(): Boolean {
        val requester = historyFocusRequesters.firstOrNull()
            ?: firstHotSearchFocusRequester.takeIf { uiState.hotList.isNotEmpty() }
            ?: return false
        return runCatching { requester.requestFocus() }.getOrDefault(false)
    }

    fun requestSearchResultGridFocus(index: Int): Boolean {
        val hasResults = when (uiState.searchType) {
            SearchType.VIDEO -> uiState.videoResults.isNotEmpty()
            SearchType.UP -> uiState.upResults.isNotEmpty()
            else -> false
        }
        val tab = focusTab ?: return false
        val coordinator = focusCoordinator ?: return false
        if (!isHomeTabActive || !hasResults) return false
        coordinator.requestRegionFocus(
            tab = tab,
            region = HomeFocusRegion.Grid,
            entryHint = HomeFocusEntryHint(preferredIndex = index),
        )
        return true
    }

    fun submitSearch() {
        pendingSubmittedResultFocus = true
        viewModel.search()
    }

    LaunchedEffect(pendingSearchHomeFocus, searchResultsMode, isHomeTabActive) {
        if (pendingSearchHomeFocus && isHomeTabActive && !searchResultsMode) {
            withFrameNanos { }
            requestSearchInputFocus()
            pendingSearchHomeFocus = false
        }
    }

    LaunchedEffect(searchResultsMode) {
        if (!searchResultsMode) {
            videoGridHasFocus = false
        }
        searchResultHeaderState.reset()
    }

    LaunchedEffect(uiState.query, uiState.searchType, uiState.videoOrder) {
        searchResultHeaderState.reset()
    }

    LaunchedEffect(
        pendingSubmittedResultFocus,
        uiState.isSearching,
        searchResultsMode,
        uiState.searchType,
        uiState.videoResults,
        uiState.upResults,
    ) {
        if (!pendingSubmittedResultFocus || uiState.isSearching || !searchResultsMode) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (!requestSearchResultGridFocus(0)) {
            requestSearchCategoryFocus()
        }
        pendingSubmittedResultFocus = false
    }

    BackHandler(enabled = isHomeTabActive && searchResultsMode && videoGridHasFocus) {
        returnToSearchHomeFromResultGrid()
    }

    BackHandler(enabled = isHomeTabActive && showVideoOrder && searchOrderHasFocus) {
        if (searchResultsMode) requestSearchCategoryFocus() else requestSearchInputFocus()
    }

    DisposableEffect(focusCoordinator, focusTab, searchBarFocusRequester, isHomeTabActive) {
        val tab = focusTab
        val registration = if (isHomeTabActive && focusCoordinator != null && tab != null) {
            focusCoordinator.registerContentTarget(
                tab = tab,
                region = HomeFocusRegion.SearchInput,
                target = object : HomeFocusTarget {
                    override fun tryRequestFocus(): Boolean {
                        return requestSearchInputFocus()
                    }

                    override fun hasFocus(): Boolean {
                        return latestSearchInputHasFocus
                    }
                }
            )
        } else {
            null
        }
        onDispose {
            registration?.unregister()
        }
    }

    DisposableEffect(focusCoordinator, focusTab, searchResultsMode, uiState.searchType, isHomeTabActive) {
        val tab = focusTab
        val registration = if (isHomeTabActive && focusCoordinator != null && tab != null && searchResultsMode) {
            focusCoordinator.registerContentTarget(
                tab = tab,
                region = HomeFocusRegion.SearchCategory,
                target = object : HomeFocusTarget {
                    override fun tryRequestFocus(): Boolean {
                        return requestSearchCategoryFocus()
                    }

                    override fun hasFocus(): Boolean {
                        return latestSearchCategoryHasFocus
                    }
                }
            )
        } else {
            null
        }
        onDispose {
            registration?.unregister()
        }
    }

    DisposableEffect(focusCoordinator, focusTab, showVideoOrder, isHomeTabActive) {
        val registration = if (isHomeTabActive && showVideoOrder && focusCoordinator != null && focusTab != null) {
            focusCoordinator.registerContentTarget(
                tab = focusTab,
                region = HomeFocusRegion.SearchOrder,
                target = object : HomeFocusTarget {
                    override fun tryRequestFocus(): Boolean = requestSearchOrderFocus()
                    override fun hasFocus(): Boolean = latestSearchOrderHasFocus
                },
            )
        } else {
            null
        }
        onDispose { registration?.unregister() }
    }

    val searchBarModifier = Modifier.focusRequester(searchBarFocusRequester)
        .onFocusChanged { focusState ->
            searchInputHasFocus = focusState.isFocused || focusState.hasFocus
            if (focusState.isFocused || focusState.hasFocus) {
                videoGridHasFocus = false
                searchResultHeaderState.reset()
                noteSearchRegionFocused(HomeFocusRegion.SearchInput)
            }
        }
        .width(400.dp)

    val orderRow: @Composable () -> Unit = {
        SearchOrderRow(
            selected = uiState.videoOrder,
            focusRequesters = orderFocusRequesters,
            onSelect = { order ->
                pendingSubmittedResultFocus = false
                viewModel.setVideoOrder(order)
            },
            onFocusUp = {
                if (searchResultsMode) requestSearchCategoryFocus() else requestSearchInputFocus()
            },
            onFocusDown = {
                if (searchResultsMode) requestSearchResultGridFocus(0) else requestHistoryOrHotSearchFocus()
            },
            onFocusChanged = { focused ->
                searchOrderHasFocus = focused
                if (focused) {
                    videoGridHasFocus = false
                    searchResultHeaderState.reset()
                    noteSearchRegionFocused(HomeFocusRegion.SearchOrder)
                }
            },
        )
    }

    if (!searchResultsMode) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            SearchBarRow(
                value = uiState.query,
                placeholder = uiState.defaultSearchHint,
                onValueChange = viewModel::onQueryChange,
                onSubmit = ::submitSearch,
                onRequestTopBarFocus = onRequestTopBarFocus,
                onMoveFocusDown = ::requestSearchOrderFocus,
                modifier = searchBarModifier
            )
            orderRow()
            if (uiState.historyList.isNotEmpty() || uiState.hotList.isNotEmpty()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(hotColumnCount),
                    contentPadding = PaddingValues(
                        start = AppTopBarDefaults.HeaderContentHorizontalPadding,
                        end = AppTopBarDefaults.HeaderContentHorizontalPadding,
                        bottom = AppTopBarDefaults.HeaderContentBottomPadding
                    ),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (uiState.historyList.isNotEmpty()) {
                        item(span = { GridItemSpan(hotColumnCount) }) {
                            SearchSectionTitle(text = "搜索历史")
                        }
                        itemsIndexed(uiState.historyList, key = { _, history -> "history:${history.keyword}" }) { index, history ->
                            HistorySearchKeywordPill(
                                keyword = history.keyword,
                                onClick = { viewModel.applyKeyword(history.keyword) },
                                onFocusUp = {
                                    if (index < hotColumnCount) {
                                        requestSearchOrderFocus()
                                    } else {
                                        false
                                    }
                                },
                                modifier = historyFocusRequesters
                                    .getOrNull(index)
                                    ?.let { requester -> Modifier.focusRequester(requester) }
                                    ?: Modifier
                            )
                        }
                    }
                    if (uiState.hotList.isNotEmpty()) {
                        item(span = { GridItemSpan(hotColumnCount) }) {
                            SearchSectionTitle(text = "当前热搜")
                        }
                    }
                    itemsIndexed(uiState.hotList, key = { _, hot -> hot.keyword }) { index, hot ->
                        HotSearchKeywordPill(
                            keyword = hot.show_name.ifBlank { hot.keyword },
                            rank = index + 1,
                            onClick = { viewModel.applyKeyword(hot.show_name.ifBlank { hot.keyword }) },
                            onFocusUp = {
                                if (index < hotColumnCount) {
                                    if (historyFocusRequesters.isNotEmpty()) {
                                        runCatching { historyFocusRequesters.last().requestFocus() }.getOrDefault(false)
                                    } else {
                                        requestSearchOrderFocus()
                                    }
                                } else {
                                    false
                                }
                            },
                            modifier = if (historyFocusRequesters.isEmpty() && index == 0) {
                                Modifier.focusRequester(firstHotSearchFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }
        }
    } else {
        HomeCollapsingHeaderGrid(
            topBarHeightPx = 0,
            state = searchResultHeaderState,
            modifier = Modifier.fillMaxSize(),
            localHeader = {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SearchBarRow(
                        value = uiState.query,
                        placeholder = uiState.defaultSearchHint,
                        onValueChange = viewModel::onQueryChange,
                        onSubmit = ::submitSearch,
                        onRequestTopBarFocus = onRequestTopBarFocus,
                        onMoveFocusDown = ::requestSearchCategoryFocus,
                        modifier = searchBarModifier
                    )
                    SearchCategoryRow(
                        selected = uiState.searchType,
                        onSelect = viewModel::setSearchType,
                        visibleTypes = visibleSearchTypes,
                        focusRequesters = categoryFocusRequesters,
                        onFocusUp = ::requestSearchInputFocus,
                        onFocusDown = { index ->
                            if (showVideoOrder) {
                                requestSearchOrderFocus()
                            } else {
                                requestSearchResultGridFocus(index)
                            }
                        },
                        onFocusChanged = { focused ->
                            searchCategoryHasFocus = focused
                            if (focused) {
                                videoGridHasFocus = false
                                searchResultHeaderState.reset()
                                noteSearchRegionFocused(HomeFocusRegion.SearchCategory)
                            }
                        }
                    )
                    if (showVideoOrder) orderRow()
                }
            }
        ) { topPadding, onScrollOffset ->
            if (uiState.isSearching && uiState.currentPage == 1) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "搜索中...", color = if (isLightTheme) Color(0xFF61666D) else Color.White)
                }
            } else if (!uiState.errorMessage.isNullOrBlank() && (!showVideoOrder || uiState.videoResults.isEmpty())) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topPadding),
                    contentAlignment = Alignment.Center
                ) {
                    val message = uiState.errorMessage.orEmpty()
                    Text(
                        text = if (showVideoOrder) "$message\n选择当前排序可重试" else message,
                        textAlign = TextAlign.Center,
                        color = Color(0xFFFB7299),
                    )
                }
            } else if (uiState.searchType == SearchType.VIDEO && uiState.videoResults.isEmpty() && !uiState.hasMoreResults) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(top = topPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "没有找到相关视频", color = LocalTvSemanticColors.current.secondaryText)
                }
            } else if (uiState.searchType == SearchType.VIDEO) {
                Box(modifier = Modifier.fillMaxSize()) {
                    VideoCardRecyclerGrid(
                        videos = uiState.videoResults,
                        contentPadding = PaddingValues(
                            start = AppTopBarDefaults.HeaderContentHorizontalPadding,
                            end = AppTopBarDefaults.HeaderContentHorizontalPadding,
                            top = topPadding,
                            bottom = AppTopBarDefaults.HeaderContentBottomPadding
                        ),
                        modifier = Modifier.fillMaxSize(),
                        gridColumnCount = 4,
                        scrollResetKey = uiState.query to uiState.videoOrder,
                        scrollResetOnFirstComposition = false,
                        allowChildDrawingOutsideBounds = false,
                        focusState = videoGridFocusState,
                        focusCoordinator = focusCoordinator,
                        focusTab = focusTab,
                        videoCardRecycledViewPool = videoCardRecycledViewPool,
                        onVerticalScrollOffsetChanged = onScrollOffset,
                        canLoadMore = {
                            uiState.hasMoreResults &&
                                !uiState.isSearching &&
                                !uiState.isLoadingMore
                        },
                        loadMoreInProgress = uiState.isSearching || uiState.isLoadingMore,
                        onLoadMore = viewModel::loadMore,
                        onTopRowDpadUp = ::requestSearchOrderFocus,
                        onBackToTopBar = {
                            returnToSearchHomeFromResultGrid()
                        },
                        onVideoFocused = { _, _ ->
                            videoGridHasFocus = true
                        },
                        onVideoClick = { video, key ->
                            viewModel.primeVideoDetail(video)
                            onOpenVideo(key, video)
                        }
                    )
                    uiState.errorMessage?.let { message ->
                        Text(
                            text = "$message · 到底部按方向下键重试",
                            color = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                                .background(Color(0xDC222733), RoundedCornerShape(999.dp))
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            } else if (uiState.searchType == SearchType.UP) {
                Box(modifier = Modifier.fillMaxSize()) {
                    UpSearchRecyclerGrid(
                        items = uiState.upResults,
                        contentPadding = PaddingValues(
                            start = AppTopBarDefaults.HeaderContentHorizontalPadding,
                            end = AppTopBarDefaults.HeaderContentHorizontalPadding,
                            top = topPadding,
                            bottom = AppTopBarDefaults.HeaderContentBottomPadding
                        ),
                        modifier = Modifier.fillMaxSize(),
                        columns = 4,
                        focusCoordinator = focusCoordinator,
                        focusTab = focusTab,
                        onVerticalScrollOffsetChanged = onScrollOffset,
                        canLoadMore = {
                            uiState.hasMoreResults &&
                                !uiState.isSearching &&
                                !uiState.isLoadingMore
                        },
                        loadMoreInProgress = uiState.isSearching || uiState.isLoadingMore,
                        onLoadMore = viewModel::loadMore,
                        onTopRowDpadUp = {
                            requestSearchCategoryFocus()
                        },
                        onOpenUp = onOpenUp
                    )
                    if (uiState.isLoadingMore) {
                        Text(
                            text = "加载中...",
                            color = Color.Gray,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 24.dp)
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    contentPadding = PaddingValues(
                        start = AppTopBarDefaults.HeaderContentHorizontalPadding,
                        end = AppTopBarDefaults.HeaderContentHorizontalPadding,
                        top = topPadding,
                        bottom = AppTopBarDefaults.HeaderContentBottomPadding
                    ),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Fallback for non-video/non-UP types, typically would have specific UI designs.
                    // Currently placing a simple fallback generic item here.
                    item {
                        Text(text = "目前仅支持视频卡片呈现", color = Color.Gray, modifier = Modifier.padding(32.dp))
                    }

                    if (uiState.isLoadingMore) {
                        item {
                            Text(
                                text = "加载中...",
                                color = Color.Gray,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(vertical = 16.dp)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionTitle(
    text: String,
    modifier: Modifier = Modifier
) {
    val isLightTheme = LocalIsLightTheme.current
    Text(
        text = text,
        color = if (isLightTheme) Color(0xFF18191C) else Color.White,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    )
}

@Composable
private fun SearchBarRow(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onRequestTopBarFocus: () -> Unit,
    onMoveFocusDown: (() -> Boolean)? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        CapsuleSearchBar(
            value = value,
            placeholder = placeholder,
            onValueChange = onValueChange,
            onSubmit = onSubmit,
            onRequestTopBarFocus = onRequestTopBarFocus,
            onMoveFocusDown = onMoveFocusDown,
            modifier = modifier
        )
    }
}

@Composable
private fun SearchCategoryRow(
    selected: SearchType,
    onSelect: (SearchType) -> Unit,
    visibleTypes: List<SearchType>,
    focusRequesters: List<FocusRequester>,
    onFocusUp: () -> Boolean,
    onFocusDown: (Int) -> Boolean,
    onFocusChanged: (Boolean) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        contentAlignment = Alignment.Center
    ) {
                SearchCategoryTabs(
            selected = selected,
            onSelect = onSelect,
            visibleTypes = visibleTypes,
            focusRequesters = focusRequesters,
            onFocusUp = onFocusUp,
            onFocusDown = onFocusDown,
            onFocusChanged = onFocusChanged
                )
            }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CapsuleSearchBar(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onRequestTopBarFocus: () -> Unit,
    onMoveFocusDown: (() -> Boolean)? = null,
    modifier: Modifier = Modifier
) {
    val isLightTheme = LocalIsLightTheme.current
    val containerColor = if (isLightTheme) Color(0xFFF1F2F3) else Color(0xFF222733)
    val focusedContainerColor = if (isLightTheme) Color(0xFFFB7299) else Color.White
    val contentColor = if (isLightTheme) Color(0xFF18191C) else Color.White
    val focusedContentColor = if (isLightTheme) Color.White else Color.Black

    TvTextInput(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        singleLine = true,
        onSubmit = onSubmit,
        onMoveFocusUp = {
            onRequestTopBarFocus()
            true
        },
        onMoveFocusDown = onMoveFocusDown,
        shape = RoundedCornerShape(999.dp),
        containerColor = containerColor,
        focusedContainerColor = focusedContainerColor,
        contentColor = contentColor,
        focusedContentColor = focusedContentColor,
        focusedScale = 1.05f,
        horizontalPadding = 24.dp,
        verticalPadding = 12.dp,
        moveCursorToEndOnEdit = true,
        modifier = modifier
    ) { contentColorVal ->
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = "Search",
            tint = contentColorVal.copy(alpha = 0.7f),
            modifier = Modifier.padding(end = 4.dp)
        )
    }
}

@Composable
private fun SearchCategoryTabs(
    selected: SearchType,
    onSelect: (SearchType) -> Unit,
    visibleTypes: List<SearchType>,
    focusRequesters: List<FocusRequester>,
    onFocusUp: () -> Boolean,
    onFocusDown: (Int) -> Boolean,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        visibleTypes.forEachIndexed { index, type ->
            CategoryPill(
                label = type.displayName,
                selected = type == selected,
                onClick = { onSelect(type) },
                onFocusUp = onFocusUp,
                onFocusDown = { onFocusDown(index) },
                onFocusChanged = onFocusChanged,
                modifier = focusRequesters
                    .getOrNull(index)
                    ?.let { requester -> Modifier.focusRequester(requester) }
                    ?: Modifier
            )
            if (index < visibleTypes.lastIndex) {
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun SearchOrderRow(
    selected: SearchOrder,
    focusRequesters: Map<SearchOrder, FocusRequester>,
    onSelect: (SearchOrder) -> Unit,
    onFocusUp: () -> Boolean,
    onFocusDown: () -> Boolean,
    onFocusChanged: (Boolean) -> Unit,
) {
    val orders = SearchOrder.entries
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        orders.forEachIndexed { index, order ->
            CategoryPill(
                label = order.displayName,
                selected = order == selected,
                onClick = { onSelect(order) },
                onFocusUp = onFocusUp,
                onFocusDown = onFocusDown,
                onFocusChanged = onFocusChanged,
                emphasizeSelection = true,
                modifier = Modifier.focusRequester(focusRequesters.getValue(order))
                    .focusProperties {
                        left = orders.getOrNull(index - 1)?.let(focusRequesters::getValue) ?: FocusRequester.Cancel
                        right = orders.getOrNull(index + 1)?.let(focusRequesters::getValue) ?: FocusRequester.Cancel
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    },
            )
        }
    }
}

@Composable
private fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocusUp: () -> Boolean,
    onFocusDown: () -> Boolean,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    emphasizeSelection: Boolean = false,
) {
    var isFocused by remember { mutableStateOf(false) }
    val semanticColors = LocalTvSemanticColors.current
    val backgroundColor = when {
        isFocused -> semanticColors.focusContainer
        selected && emphasizeSelection -> semanticColors.accent.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    val textColor = when {
        isFocused -> semanticColors.focusContent
        selected -> if (semanticColors.focusContainer == semanticColors.accent) semanticColors.accent else semanticColors.primaryText
        else -> semanticColors.secondaryText
    }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else if (selected) 1.03f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "scale"
    )

    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(backgroundColor, RoundedCornerShape(999.dp))
            .onFocusChanged {
                isFocused = it.isFocused
                onFocusChanged(it.isFocused)
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_UP -> return@onPreviewKeyEvent onFocusUp()
                        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> return@onPreviewKeyEvent onFocusDown()
                    }
                }
                false
            }
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(
                horizontal = AppTopBarDefaults.PillHorizontalPadding,
                vertical = AppTopBarDefaults.PillVerticalPadding
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 16.sp,
            fontWeight = if (selected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun HistorySearchKeywordPill(
    keyword: String,
    onClick: () -> Unit,
    onFocusUp: () -> Boolean,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val semanticColors = LocalTvSemanticColors.current
    val backgroundColor = if (isFocused) semanticColors.focusContainer else semanticColors.surfaceSubtle
    val contentColor = if (isFocused) semanticColors.focusContent else semanticColors.primaryText
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1f,
        animationSpec = tween(150),
        label = "historyScale"
    )

    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(backgroundColor, RoundedCornerShape(12.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP
                ) {
                    return@onPreviewKeyEvent onFocusUp()
                }
                false
            }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = keyword,
            color = contentColor,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HotSearchKeywordPill(
    keyword: String,
    rank: Int,
    onClick: () -> Unit,
    onFocusUp: () -> Boolean,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val semanticColors = LocalTvSemanticColors.current
    val backgroundColor = if (isFocused) semanticColors.focusContainer else semanticColors.surfaceSubtle
    val contentColor = if (isFocused) semanticColors.focusContent else semanticColors.primaryText
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1f,
        animationSpec = tween(150),
        label = "scale"
    )

    val rankColor = when (rank) {
        1 -> Color(0xFFFB7299)
        2 -> Color(0xFFFF9800)
        3 -> Color(0xFFFFC107)
        else -> contentColor.copy(alpha = 0.5f)
    }
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(backgroundColor, RoundedCornerShape(12.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP
                ) {
                    return@onPreviewKeyEvent onFocusUp()
                }
                false
            }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = rank.toString(),
                color = rankColor,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Text(
                text = keyword,
                color = contentColor,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
