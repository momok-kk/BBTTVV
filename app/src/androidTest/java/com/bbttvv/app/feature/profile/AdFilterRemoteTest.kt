package com.bbttvv.app.feature.profile

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.bbttvv.app.feature.plugin.AD_FILTER_PLUGIN_ID
import com.bbttvv.app.feature.plugin.AdFilterPlugin
import com.bbttvv.app.ui.focus.LocalTvFocusReturn
import com.bbttvv.app.ui.focus.TvFocusReturn
import com.bbttvv.app.ui.home.DpadGridTestActivity
import com.bbttvv.app.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdFilterRemoteTest {
    @get:Rule val compose = createAndroidComposeRule<DpadGridTestActivity>()
    private val tagRules = "$AD_FILTER_PLUGIN_ID:tag_rules"
    private val recentMatches = "$AD_FILTER_PLUGIN_ID:recent_matches"

    @Test
    fun tagRulesAndMatchHistoryReturnFocusToTheirRows() {
        val focusReturn = TvFocusReturn()
        compose.runOnUiThread {
            val plugin = AdFilterPlugin()
            compose.activity.setContent {
                CompositionLocalProvider(LocalTvFocusReturn provides focusReturn) {
                    AppTheme {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            AdFilterPluginPanel(plugin, enabled = true, onToggleEnabled = {})
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag(tagRules).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.RequestFocus)

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        compose.onNodeWithTag(tagRules).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("每行一条，留空可清除规则").assertExists()
        device.pressBack()
        compose.onNodeWithTag(tagRules).assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }

        compose.onNodeWithTag(recentMatches).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("关闭").assertExists()
        device.pressBack()
        compose.onNodeWithTag(recentMatches).assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag(tagRules).assertIsFocused()
    }
}
