package com.bbttvv.app.feature.video.screen

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.bbttvv.app.MainActivity
import com.bbttvv.app.data.model.response.ReplyContent
import com.bbttvv.app.data.model.response.ReplyItem
import com.bbttvv.app.data.model.response.ReplyPicture
import com.bbttvv.app.feature.video.viewmodel.PlayerCommentSortMode
import com.bbttvv.app.feature.video.viewmodel.PlayerCommentsUiState
import com.bbttvv.app.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerCommentsPanelRemoteTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun openingRepliesAndPressingBackRestoresTheOriginalComment() {
        val first = reply(1, "第一条评论")
        val selected = reply(2, "带回复的评论", replies = 1)
        val next = reply(3, "下一条评论")
        withComments(PlayerCommentsUiState(items = listOf(first, selected, next), hasMore = false)) { _, _ ->
            assertFocused("按热度")
            assertVisible("第一条评论")
            device.pressDPadDown()
            assertFocused("第一条评论")
            device.pressDPadDown()
            assertFocused("带回复的评论")
            device.pressDPadCenter()

            assertFocused("返回")
            assertVisible("带回复的评论")
            device.pressDPadDown()
            assertFocused("带回复的评论")
            device.pressDPadDown()
            assertFocused("回复正文")
            device.pressBack()

            assertFocused("带回复的评论")
            device.pressDPadDown()
            assertFocused("下一条评论")
        }
    }

    @Test
    fun retryAndSortKeepNavigationAvailableWhileTheListIsReplaced() {
        val initial = PlayerCommentsUiState(errorMessage = "测试加载失败", hasMore = false)
        withComments(initial) { scenario, setState ->
            assertFocused("按热度")
            assertVisible("重试")
            device.pressDPadDown()
            assertFocused("重试")
            device.pressDPadCenter()
            assertFocused("按热度")
            assertVisible("正在加载评论...")

            scenario.onActivity {
                setState(PlayerCommentsUiState(items = listOf(reply(4, "重试成功")), hasMore = false))
            }
            assertVisible("重试成功")
            device.pressDPadDown()
            assertFocused("重试成功")
            device.pressDPadUp()
            assertFocused("按热度")
            device.pressDPadCenter()
            assertFocused("按时间")
            assertVisible("按时间排序的评论")
            device.pressDPadDown()
            assertFocused("按时间排序的评论")
        }
    }

    @Test
    fun loadingAnotherPageKeepsFocusOnTheLastComment() {
        val first = reply(5, "当前页评论")
        withComments(PlayerCommentsUiState(items = listOf(first))) { scenario, setState ->
            assertFocused("按热度")
            assertVisible("当前页评论")
            device.pressDPadDown()
            assertFocused("当前页评论")
            device.pressDPadDown()
            assertFocused("加载更多评论")
            device.pressDPadCenter()
            assertFocused("当前页评论")
            assertVisible("正在加载更多...")

            scenario.onActivity {
                setState(PlayerCommentsUiState(items = listOf(first, reply(6, "下一页评论")), hasMore = false))
            }
            assertVisible("下一页评论")
            device.pressDPadDown()
            assertFocused("下一页评论")
        }
    }

    @Test
    fun closingCommentPictureReturnsFocusToItsRow() {
        val image = ReplyPicture(imgSrc = "https://example.invalid/comment.png", imgWidth = 400, imgHeight = 300)
        val pictureComment = reply(7, "带图片的评论").copy(
            content = ReplyContent(message = "带图片的评论", pictures = listOf(image))
        )
        withComments(
            PlayerCommentsUiState(items = listOf(pictureComment, reply(8, "图片之后的评论")), hasMore = false)
        ) { _, _ ->
            assertFocused("按热度")
            assertVisible("带图片的评论")
            device.pressDPadDown()
            assertFocused("带图片的评论")
            device.pressDPadCenter()
            assertVisible("1 / 1")
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertVisible("1 / 1")
            device.pressBack()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText("1 / 1").fetchSemanticsNodes().isEmpty()
            }
            assertFocused("带图片的评论")
            device.pressDPadDown()
            assertFocused("图片之后的评论")
        }
    }

    private fun withComments(
        initial: PlayerCommentsUiState,
        block: (ActivityScenario<MainActivity>, (PlayerCommentsUiState) -> Unit) -> Unit,
    ) {
        val state = mutableStateOf(initial)
        val closeThread = { state.value = state.value.copy(activeThreadRoot = null, threadItems = emptyList()) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    AppTheme {
                        BackHandler(enabled = state.value.isViewingThread, onBack = closeThread)
                        Box(Modifier.fillMaxSize()) {
                            PlayerCommentsPanel(
                                uiState = state.value,
                                totalCommentCount = state.value.items.size,
                                primaryFocusRequester = remember { FocusRequester() },
                                onToggleSort = {
                                    state.value = state.value.copy(
                                        sortMode = PlayerCommentSortMode.Time,
                                        items = listOf(reply(9, "按时间排序的评论")),
                                    )
                                },
                                onRetry = { state.value = state.value.copy(isLoading = true, errorMessage = null) },
                                onLoadMore = { state.value = state.value.copy(isAppending = true) },
                                onOpenThread = {
                                    state.value = state.value.copy(
                                        activeThreadRoot = it,
                                        threadItems = listOf(reply(10, "回复正文")),
                                        threadHasMore = false,
                                    )
                                },
                                onBackFromThread = closeThread,
                                onImageViewerVisibilityChanged = {},
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    }
                }
            }
            block(scenario) { state.value = it }
        }
    }

    private fun assertVisible(label: String) {
        compose.waitUntil("Waiting for $label", timeoutMillis = 5_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertFocused(label: String) {
        val text = hasText(label)
        val focused = isFocused() and (text or hasAnyDescendant(text))
        compose.waitUntil("Waiting for focus on $label", timeoutMillis = 5_000) {
            compose.onAllNodes(focused, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun reply(id: Long, text: String, replies: Int = 0): ReplyItem =
        ReplyItem(rpid = id, rcount = replies, content = ReplyContent(message = text))
}
