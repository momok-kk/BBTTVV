package com.bbttvv.app.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.recyclerview.widget.RecyclerView
import com.bbttvv.app.data.model.response.VideoItem
import com.bbttvv.app.ui.components.AppTopLevelTab

/**
 * 影院 Tab：PGC 索引网格（番剧/电影/国创/电视剧/纪录片/综艺）。
 * 分类条始终在页面内（两种主题下都与直播一致），不做顶栏展开；
 * 卡片点击复用统一的 openVideoDetail（ss 前缀 → 番剧详情页 → 既有 PGC 播放链路）。
 */
@Composable
internal fun CinemaScreen(
    onVideoClick: (VideoItem) -> Unit,
    onContentRowFocused: (Int) -> Unit = {},
    focusCoordinator: HomeFocusCoordinator,
    videoCardRecycledViewPool: RecyclerView.RecycledViewPool? = null,
    gridColumnCount: Int = 4,
    focusState: HomeRecommendGridFocusState = remember { HomeRecommendGridFocusState() },
    topBarHeightPx: Int = 0,
    collapseHeaderEnabled: Boolean = true,
    collapsingHeaderState: HomeCollapsingHeaderState = rememberHomeCollapsingHeaderState()
) {
    val viewModel: CinemaViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isHomeTabActive = LocalHomeTabActive.current

    LaunchedEffect(isHomeTabActive) {
        if (isHomeTabActive) {
            viewModel.onEnter()
        }
    }

    HomeCategoryVideoGrid(
        tab = AppTopLevelTab.CINEMA,
        categories = uiState.categories.map { it.label },
        selectedCategoryIndex = uiState.selectedCategoryIndex,
        onCategorySelected = viewModel::selectCategory,
        videos = uiState.videos,
        isLoading = uiState.isLoading,
        isError = uiState.isError,
        errorMessage = uiState.errorMsg,
        loadingMessage = "正在加载影院内容...",
        hasMore = uiState.hasMore,
        onLoadMore = viewModel::loadMore,
        onRefresh = viewModel::refresh,
        onVideoClick = { video, _ -> onVideoClick(video) },
        onContentRowFocused = onContentRowFocused,
        focusCoordinator = focusCoordinator,
        focusState = focusState,
        topBarHeightPx = topBarHeightPx,
        collapseHeaderEnabled = collapseHeaderEnabled,
        collapsingHeaderState = collapsingHeaderState,
        gridColumnCount = gridColumnCount,
        videoCardRecycledViewPool = videoCardRecycledViewPool,
    )
}
