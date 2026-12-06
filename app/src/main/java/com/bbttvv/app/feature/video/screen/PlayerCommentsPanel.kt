@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.bbttvv.app.feature.video.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.bbttvv.app.data.model.response.ReplyItem
import com.bbttvv.app.feature.video.viewmodel.PlayerCommentSortMode
import com.bbttvv.app.feature.video.viewmodel.PlayerCommentsUiState
import com.bbttvv.app.ui.components.CommentImageViewer
import com.bbttvv.app.ui.components.CommentImageViewerState
import com.bbttvv.app.ui.components.CommentCardShortConfirmAction
import com.bbttvv.app.ui.components.CommentPictureCompactPreview
import com.bbttvv.app.ui.components.CommentPictureUiModel
import com.bbttvv.app.ui.components.commentPictureConfirmModifier
import com.bbttvv.app.ui.components.createCommentImageViewerState
import com.bbttvv.app.ui.components.rememberSizedImageModel
import com.bbttvv.app.ui.components.resolveCommentCardShortConfirmAction
import com.bbttvv.app.ui.components.toCommentPictureUiModels
import com.bbttvv.app.ui.theme.LocalIsLightTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Semaphore

internal const val PLAYER_COMMENTS_SIDEBAR_WIDTH_FRACTION = 0.30f
internal const val PLAYER_COMMENT_AVATAR_MAX_CONCURRENT_LOADS = 2
internal const val PLAYER_COMMENTS_CONTENT_MOUNT_DELAY_MS = 90L
private const val COMMENT_HEADER_FOCUS_KEY = "comment-header"
private const val PLAYER_COMMENT_AVATAR_INITIAL_DELAY_MS = 140L
private const val PLAYER_COMMENT_AVATAR_STAGGER_MS = 50L
private const val PLAYER_COMMENT_AVATAR_STAGGER_SLOTS = 9

internal class PlayerCommentAvatarLoadGate(
    maxConcurrentLoads: Int = PLAYER_COMMENT_AVATAR_MAX_CONCURRENT_LOADS,
) {
    private val semaphore = Semaphore(maxConcurrentLoads.coerceAtLeast(1))

    suspend fun acquire() {
        semaphore.acquire()
    }

    fun release() {
        semaphore.release()
    }
}

internal fun resolvePlayerDanmakuVisibleWidthFraction(isCommentsPanelVisible: Boolean): Float =
    if (isCommentsPanelVisible) 1f - PLAYER_COMMENTS_SIDEBAR_WIDTH_FRACTION else 1f

internal fun resolvePlayerCommentAvatarLoadDelayMs(itemIndex: Int): Long {
    val staggerSlot = itemIndex.coerceAtLeast(0) % PLAYER_COMMENT_AVATAR_STAGGER_SLOTS
    return PLAYER_COMMENT_AVATAR_INITIAL_DELAY_MS + staggerSlot * PLAYER_COMMENT_AVATAR_STAGGER_MS
}

internal fun shouldAutoLoadPlayerComments(
    hasMore: Boolean,
    isAppending: Boolean,
    hasUserScrolled: Boolean,
    lastVisibleIndex: Int,
    totalItems: Int,
    lastRequestedItemCount: Int,
): Boolean =
    hasMore &&
        !isAppending &&
        hasUserScrolled &&
        totalItems > 0 &&
        totalItems != lastRequestedItemCount &&
        lastVisibleIndex >= totalItems - 2

@Composable
internal fun PlayerCommentsPanel(
    uiState: PlayerCommentsUiState,
    totalCommentCount: Int,
    primaryFocusRequester: FocusRequester,
    onToggleSort: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenThread: (ReplyItem) -> Unit,
    onBackFromThread: () -> Unit,
    onImageViewerVisibilityChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isViewingThread = uiState.isViewingThread
    val listItems = if (isViewingThread) uiState.threadItems else uiState.items
    val isLoading = if (isViewingThread) uiState.isThreadLoading else uiState.isLoading
    val isAppending = if (isViewingThread) uiState.isThreadAppending else uiState.isAppending
    val errorMessage = if (isViewingThread) uiState.threadErrorMessage else uiState.errorMessage
    val totalCount = if (isViewingThread) uiState.threadTotalCount else totalCommentCount
    val hasMore = if (isViewingThread) uiState.threadHasMore else uiState.hasMore
    val threadRootId = uiState.activeThreadRoot?.rpid
    val mainListState = key(uiState.sortMode) { rememberLazyListState() }
    val threadListState = key(threadRootId) { rememberLazyListState() }
    val listState = if (isViewingThread) threadListState else mainListState
    val avatarLoadGate = remember(threadRootId, uiState.sortMode) { PlayerCommentAvatarLoadGate() }
    var isContentMounted by remember(threadRootId, uiState.sortMode) { mutableStateOf(false) }
    val commentFocusCoordinator = remember { PlayerCommentFocusCoordinator() }
    var panelHasFocus by remember { mutableStateOf(false) }
    var loadMoreHasFocus by remember(threadRootId, uiState.sortMode) { mutableStateOf(false) }
    var lastFocusedCommentKey by remember(threadRootId, uiState.sortMode) { mutableStateOf<String?>(null) }
    var threadReturnKey by remember(uiState.sortMode) { mutableStateOf<String?>(null) }
    var hasUserScrolled by remember(threadRootId, uiState.sortMode) { mutableStateOf(false) }
    var lastAutoLoadItemCount by remember(threadRootId, uiState.sortMode) { mutableIntStateOf(-1) }
    var commentImageViewerState by remember(threadRootId, uiState.sortMode) {
        mutableStateOf<CommentImageViewerState?>(null)
    }
    var pendingPictureReturnKey by remember(threadRootId, uiState.sortMode) {
        mutableStateOf<String?>(null)
    }
    val isPictureOpen = commentImageViewerState != null
    val latestImageViewerVisibilityChanged = rememberUpdatedState(onImageViewerVisibilityChanged)
    val latestOnLoadMore = rememberUpdatedState(onLoadMore)

    RegisterPlayerCommentFocusTarget(commentFocusCoordinator, COMMENT_HEADER_FOCUS_KEY, primaryFocusRequester)

    fun focusCommentOrHeader(key: String?) {
        if (key == null || !commentFocusCoordinator.requestFocusKey(key)) {
            commentFocusCoordinator.requestFocusKey(COMMENT_HEADER_FOCUS_KEY)
        }
    }

    fun loadMorePreservingFocus() {
        if (loadMoreHasFocus) focusCommentOrHeader(lastFocusedCommentKey)
        latestOnLoadMore.value()
    }

    fun openPictures(
        sourceKey: String,
        pictures: List<CommentPictureUiModel>,
        suppressInitialConfirmKeyUp: Boolean,
    ) {
        commentImageViewerState = createCommentImageViewerState(
            pictures = pictures,
            sourceKey = sourceKey,
            suppressInitialConfirmKeyUp = suppressInitialConfirmKeyUp,
        )
    }
    val currentItemKeys = remember(isViewingThread, listItems) {
        listItems.mapIndexed { index, reply ->
            playerCommentItemKey(isViewingThread = isViewingThread, reply = reply, index = index)
        }
    }

    LaunchedEffect(isPictureOpen) {
        latestImageViewerVisibilityChanged.value(isPictureOpen)
    }
    DisposableEffect(Unit) {
        onDispose {
            latestImageViewerVisibilityChanged.value(false)
        }
    }

    LaunchedEffect(threadRootId, uiState.sortMode) {
        withFrameNanos { }
        delay(PLAYER_COMMENTS_CONTENT_MOUNT_DELAY_MS)
        isContentMounted = true
    }

    LaunchedEffect(panelHasFocus, isPictureOpen) {
        if (!panelHasFocus && !isPictureOpen) {
            withFrameNanos { }
            if (!panelHasFocus && commentImageViewerState == null) focusCommentOrHeader(null)
        }
    }

    LaunchedEffect(threadRootId, isContentMounted, isPictureOpen, pendingPictureReturnKey) {
        if (isPictureOpen || !isContentMounted) return@LaunchedEffect
        val returnKey = pendingPictureReturnKey ?: threadReturnKey.takeUnless { isViewingThread }
        if (returnKey == null) return@LaunchedEffect

        val index = currentItemKeys.indexOf(returnKey)
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.key == returnKey }) {
            listState.scrollToItem(index)
        }
        withFrameNanos { }
        focusCommentOrHeader(returnKey)
        if (pendingPictureReturnKey != null) {
            pendingPictureReturnKey = null
        } else {
            threadReturnKey = null
        }
    }

    LaunchedEffect(listState, isViewingThread, uiState.sortMode, hasMore, isAppending) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val firstVisibleIndex = layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            Triple(firstVisibleIndex, lastVisibleIndex, totalItems)
        }
            .distinctUntilChanged()
            .collect { (firstVisibleIndex, lastVisibleIndex, totalItems) ->
                if (firstVisibleIndex > 0) {
                    hasUserScrolled = true
                }
                if (!shouldAutoLoadPlayerComments(
                        hasMore = hasMore,
                        isAppending = isAppending,
                        hasUserScrolled = hasUserScrolled,
                        lastVisibleIndex = lastVisibleIndex,
                        totalItems = totalItems,
                        lastRequestedItemCount = lastAutoLoadItemCount,
                    )
                ) {
                    return@collect
                }
                lastAutoLoadItemCount = totalItems
                loadMorePreservingFocus()
            }
    }

    PlayerRightSidebarScaffold(
        modifier = modifier
            .fillMaxWidth(PLAYER_COMMENTS_SIDEBAR_WIDTH_FRACTION)
            .onFocusChanged { panelHasFocus = it.hasFocus }
            .focusProperties {
                onExit = { cancelFocusChange() }
            }
            .focusGroup(),
        header = { colors ->
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    text = if (isViewingThread) "评论回复" else "视频评论",
                    color = colors.primaryText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = playerCommentCountLabel(totalCount),
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
            PlayerCommentPillButton(
                label = if (isViewingThread) "返回" else playerCommentSortLabel(uiState.sortMode),
                onClick = {
                    focusCommentOrHeader(null)
                    if (isViewingThread) onBackFromThread() else onToggleSort()
                },
                focusRequester = primaryFocusRequester,
            )
        },
    ) { colors ->
        uiState.activeThreadRoot?.takeIf { isViewingThread && isContentMounted }?.let { rootReply ->
                val rootCommentKey = "thread-root:${rootReply.rpid}"
                val rootFocusRequester = remember(rootCommentKey) { FocusRequester() }
                RegisterPlayerCommentFocusTarget(commentFocusCoordinator, rootCommentKey, rootFocusRequester)
                Text(
                    text = "主评论",
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp),
                )
                PlayerCommentListItem(
                    reply = rootReply,
                    onOpenThread = {},
                    showReplyAction = false,
                    avatarLoadGate = avatarLoadGate,
                    focusRequester = rootFocusRequester,
                    onFocused = { lastFocusedCommentKey = rootCommentKey },
                    onOpenPictures = { pictures, suppressInitialKeyUp ->
                        openPictures(rootCommentKey, pictures, suppressInitialKeyUp)
                    },
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                when {
                    !isContentMounted -> {
                        item(key = "mounting") {
                            PlayerCommentMessage(text = "正在准备评论...")
                        }
                    }

                    isLoading && listItems.isEmpty() -> {
                        item(key = "loading") {
                            PlayerCommentMessage(
                                text = if (isViewingThread) "正在加载回复..." else "正在加载评论...",
                            )
                        }
                    }

                    !errorMessage.isNullOrBlank() && listItems.isEmpty() -> {
                        item(key = "error") {
                            Column(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PlayerCommentMessage(text = errorMessage, modifier = Modifier.padding(0.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    PlayerCommentPillButton(label = "重试", onClick = {
                                        focusCommentOrHeader(null)
                                        onRetry()
                                    })
                                }
                            }
                        }
                    }

                    listItems.isEmpty() -> {
                        item(key = "empty") {
                            PlayerCommentMessage(
                                text = if (isViewingThread) "暂无回复" else "暂无评论",
                            )
                        }
                    }

                    else -> {
                        itemsIndexed(
                            items = listItems,
                            key = { index, reply ->
                                playerCommentItemKey(isViewingThread = isViewingThread, reply = reply, index = index)
                            },
                        ) { index, reply ->
                            val commentKey = playerCommentItemKey(
                                isViewingThread = isViewingThread,
                                reply = reply,
                                index = index,
                            )
                            val commentFocusRequester = remember(commentKey) { FocusRequester() }
                            RegisterPlayerCommentFocusTarget(commentFocusCoordinator, commentKey, commentFocusRequester)
                            PlayerCommentListItem(
                                reply = reply,
                                onOpenThread = { selectedReply ->
                                    if (selectedReply.rpid > 0L) {
                                        threadReturnKey = commentKey
                                        focusCommentOrHeader(null)
                                        onOpenThread(selectedReply)
                                    }
                                },
                                showReplyAction = !isViewingThread,
                                avatarLoadIndex = index,
                                avatarLoadGate = avatarLoadGate,
                                focusRequester = commentFocusRequester,
                                onFocused = { lastFocusedCommentKey = commentKey },
                                onOpenPictures = { pictures, suppressInitialKeyUp ->
                                    openPictures(commentKey, pictures, suppressInitialKeyUp)
                                },
                            )
                        }
                    }
                }

                if (listItems.isNotEmpty() && hasMore && !isAppending) {
                    item(key = "load_more_button") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            PlayerCommentPillButton(
                                label = if (isViewingThread) "加载更多回复" else "加载更多评论",
                                onClick = ::loadMorePreservingFocus,
                                modifier = Modifier.onFocusChanged { loadMoreHasFocus = it.hasFocus },
                            )
                        }
                    }
                }

                if (listItems.isNotEmpty() && isAppending) {
                    item(key = "append_loading") {
                        PlayerCommentFooterHint(text = "正在加载更多...")
                    }
                } else if (listItems.isNotEmpty() && !hasMore) {
                    item(key = "end_of_list") {
                        PlayerCommentFooterHint(text = "已经到底了")
                    }
                }
            }
    }
    commentImageViewerState?.let { viewerState ->
        CommentImageViewer(
            state = viewerState,
            onStateChanged = { commentImageViewerState = it },
            onDismissRequest = {
                pendingPictureReturnKey = viewerState.sourceKey
                commentImageViewerState = null
            },
        )
    }
}

@Composable
private fun RegisterPlayerCommentFocusTarget(
    coordinator: PlayerCommentFocusCoordinator,
    key: String,
    requester: FocusRequester,
) {
    DisposableEffect(coordinator, key, requester) {
        val target = object : PlayerFocusTarget {
            override fun tryRequestFocus(): Boolean =
                runCatching { requester.requestFocus() }.getOrDefault(false)
        }
        val registration = coordinator.registerCommentTarget(key, target)
        onDispose { registration.unregister() }
    }
}

private fun playerCommentItemKey(
    isViewingThread: Boolean,
    reply: ReplyItem,
    index: Int,
): String {
    val scope = if (isViewingThread) "thread" else "main"
    if (reply.rpid > 0L) return "$scope:${reply.rpid}"
    return "$scope:fallback:$index:${reply.ctime}:${reply.member.mid}:${reply.content.message.hashCode()}"
}

internal fun playerCommentCountLabel(count: Int): String = "${formatCount(count)} 条"

internal fun playerCommentSortLabel(sortMode: PlayerCommentSortMode): String = "按${sortMode.label}"

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlayerCommentPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    val isLightTheme = LocalIsLightTheme.current
    var isFocused by remember { mutableStateOf(false) }
    val composedModifier = if (focusRequester != null) {
        modifier.focusRequester(focusRequester)
    } else {
        modifier
    }
    
    val containerColor = when {
        isFocused -> if (isLightTheme) Color(0xFFFB7299) else Color.White.copy(alpha = 0.95f)
        selected -> if (isLightTheme) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.24f)
        else -> if (isLightTheme) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.12f)
    }
    
    val borderStrokeColor = when {
        isFocused -> if (isLightTheme) Color(0xFFFB7299) else Color.White
        selected -> if (isLightTheme) Color.Black.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.62f)
        else -> if (isLightTheme) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.24f)
    }

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = containerColor,
            focusedContainerColor = if (isLightTheme) Color(0xFFFB7299) else Color.White.copy(alpha = 0.95f),
            pressedContainerColor = if (isLightTheme) Color(0xFFE25E83) else Color.White.copy(alpha = 0.82f),
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = androidx.compose.foundation.BorderStroke(
                    if (isFocused) 2.dp else 1.dp,
                    borderStrokeColor,
                ),
                shape = RoundedCornerShape(999.dp),
            ),
            focusedBorder = Border(
                border = androidx.compose.foundation.BorderStroke(2.dp, if (isLightTheme) Color(0xFFFB7299) else Color.White),
                shape = RoundedCornerShape(999.dp),
            ),
        ),
        modifier = composedModifier
            .onFocusChanged { focusState -> isFocused = focusState.hasFocus },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            val textColor = when {
                isFocused -> if (isLightTheme) Color.White else Color(0xFF111111)
                selected -> if (isLightTheme) Color(0xFFFB7299) else Color.White
                else -> if (isLightTheme) Color(0xFF18191C) else Color.White
            }
            Text(
                text = label,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlayerCommentListItem(
    reply: ReplyItem,
    onOpenThread: (ReplyItem) -> Unit,
    showReplyAction: Boolean,
    avatarLoadIndex: Int = 0,
    avatarLoadGate: PlayerCommentAvatarLoadGate,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onOpenPictures: (List<CommentPictureUiModel>, Boolean) -> Unit = { _, _ -> },
) {
    val isLightTheme = LocalIsLightTheme.current
    val hasReplies = reply.rcount > 0 || reply.replies.orEmpty().isNotEmpty()
    val pictures = remember(reply.content.pictures) {
        reply.content.pictures.toCommentPictureUiModels()
    }
    val dateText = remember(reply.ctime) { formatCommentDate(reply.ctime) }
    val locationText = reply.replyControl?.location.orEmpty()
    val contextText = remember(dateText, locationText) {
        listOf(dateText, locationText).filter(String::isNotBlank).joinToString(" · ")
    }
    var isFocused by remember { mutableStateOf(false) }
    val focusModifier = if (focusRequester != null) {
        Modifier.focusRequester(focusRequester)
    } else {
        Modifier
    }
    val accentColor = Color(0xFFFB7299)
    val dividerColor = if (isLightTheme) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
    val flatBorder = Border(
        border = androidx.compose.foundation.BorderStroke(0.dp, Color.Transparent),
        shape = RectangleShape,
    )

    Box(
        modifier = modifier.fillMaxWidth(),
    ) {
        Surface(
            onClick = {
                when (resolveCommentCardShortConfirmAction(
                    hasReplies = hasReplies,
                    hasPictures = pictures.isNotEmpty(),
                    replyNavigationEnabled = showReplyAction,
                )) {
                    CommentCardShortConfirmAction.OpenReplies -> onOpenThread(reply)
                    CommentCardShortConfirmAction.OpenPictures -> onOpenPictures(pictures, false)
                    CommentCardShortConfirmAction.None -> Unit
                }
            },
            shape = ClickableSurfaceDefaults.shape(RectangleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = if (isLightTheme) {
                    Color.Black.copy(alpha = 0.045f)
                } else {
                    Color.White.copy(alpha = 0.09f)
                },
            ),
            border = ClickableSurfaceDefaults.border(
                border = flatBorder,
                focusedBorder = flatBorder,
            ),
            modifier = focusModifier
                .fillMaxWidth()
                .then(
                    commentPictureConfirmModifier(
                        hasPictures = pictures.isNotEmpty(),
                        onOpenPicturesFromLongPress = {
                            onOpenPictures(pictures, true)
                        },
                    )
                )
                .onFocusChanged { focusState ->
                    isFocused = focusState.hasFocus
                    if (focusState.hasFocus) {
                        onFocused()
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.Top,
            ) {
                PlayerCommentAvatar(
                    avatarUrl = reply.member.avatar,
                    username = reply.member.uname,
                    loadIndex = avatarLoadIndex,
                    loadGate = avatarLoadGate,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = reply.member.uname.ifBlank { "评论用户" },
                            color = if (isLightTheme) {
                                if (isFocused) accentColor else Color(0xFF18191C)
                            } else Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        reply.member.levelInfo.currentLevel.takeIf { it > 0 }?.let { level ->
                            Text(
                                text = "LV$level",
                                color = if (isLightTheme) Color(0xFF8A5A22) else Color(0xFFF0C98A),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (contextText.isNotEmpty()) {
                        Text(
                            text = contextText,
                            color = if (isLightTheme) Color(0xFF7A7F87) else Color.White.copy(alpha = 0.56f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = reply.content.message.ifBlank { "此条评论暂时没有正文内容" },
                        color = if (isLightTheme) Color(0xFF24262A) else Color.White.copy(alpha = 0.90f),
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        maxLines = if (showReplyAction) 6 else 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CommentPictureCompactPreview(pictures = pictures)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "赞 ${formatCount(reply.like)}",
                                color = if (isLightTheme) Color(0xFF686D75) else Color.White.copy(alpha = 0.60f),
                                fontSize = 13.sp,
                            )
                            if (showReplyAction) {
                                Text(
                                    text = "回复 ${formatCount(reply.rcount)}",
                                    color = if (isLightTheme) Color(0xFF686D75) else Color.White.copy(alpha = 0.60f),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        if (showReplyAction && hasReplies) {
                            Text(
                                text = "查看回复 ›",
                                color = if (isFocused) accentColor else if (isLightTheme) Color(0xFF3467A8) else Color(0xFFDDEBFF),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(start = if (isFocused) 0.dp else 18.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(dividerColor),
            )
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(accentColor),
                )
            }
        }
    }
}

@Composable
private fun PlayerCommentAvatar(
    avatarUrl: String,
    username: String,
    loadIndex: Int,
    loadGate: PlayerCommentAvatarLoadGate,
) {
    val isLightTheme = LocalIsLightTheme.current
    var isImageLoadAllowed by remember(avatarUrl, loadIndex) {
        mutableStateOf(avatarUrl.isBlank())
    }
    var isLoadPermitHeld by remember(avatarUrl, loadIndex, loadGate) { mutableStateOf(false) }
    fun releaseLoadPermit() {
        if (!isLoadPermitHeld) return
        isLoadPermitHeld = false
        loadGate.release()
    }
    LaunchedEffect(avatarUrl, loadIndex, loadGate) {
        if (avatarUrl.isBlank()) return@LaunchedEffect
        withFrameNanos { }
        delay(resolvePlayerCommentAvatarLoadDelayMs(loadIndex))
        loadGate.acquire()
        isLoadPermitHeld = true
        isImageLoadAllowed = true
    }
    DisposableEffect(avatarUrl, loadIndex, loadGate) {
        onDispose {
            releaseLoadPermit()
        }
    }
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (isLightTheme) Color(0xFFE7E9EE) else Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarUrl.isNotBlank() && isImageLoadAllowed) {
            AsyncImage(
                model = rememberSizedImageModel(
                    url = avatarUrl,
                    widthPx = 72,
                    heightPx = 72,
                ),
                contentDescription = username.ifBlank { "评论用户头像" },
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { releaseLoadPermit() },
                onError = { releaseLoadPermit() },
            )
        } else {
            Text(
                text = username.trim().firstOrNull()?.toString().orEmpty().ifBlank { "评" },
                color = if (isLightTheme) Color(0xFF61666D) else Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PlayerCommentMessage(
    text: String,
    modifier: Modifier = Modifier,
) {
    val isLightTheme = LocalIsLightTheme.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Text(
            text = text,
            color = if (isLightTheme) Color(0xFF61666D) else Color.White.copy(alpha = 0.72f),
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
    }
}

@Composable
private fun PlayerCommentFooterHint(text: String) {
    val isLightTheme = LocalIsLightTheme.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (isLightTheme) Color(0xFF61666D) else Color.White.copy(alpha = 0.72f),
            fontSize = 13.sp,
        )
    }
}

private fun formatCommentDate(timestampSec: Long): String {
    if (timestampSec <= 0L) return ""
    return SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.CHINA).format(Date(timestampSec * 1000L))
}
