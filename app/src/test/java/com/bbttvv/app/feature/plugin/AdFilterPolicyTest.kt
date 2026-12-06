package com.bbttvv.app.feature.plugin

import com.bbttvv.app.data.model.response.Owner
import com.bbttvv.app.data.model.response.VideoItem
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFilterPolicyTest {
    @Test
    fun `uploader name only matches in the entered direction and MID blocks take precedence`() {
        val config = AdFilterConfig(blockedUpNames = listOf("某某科技"))
        val shorter = VideoItem(title = "视频", owner = Owner(mid = 17, name = "科技"))
        val longer = shorter.copy(owner = Owner(mid = 18, name = "某某科技频道"))

        assertNull(findAdFilterMatch(shorter, config, emptySet()))
        assertEquals(AdFilterMatch("UP 主名称", "某某科技"), findAdFilterMatch(longer, config, emptySet()))
        assertEquals(AdFilterMatch("UP 主黑名单", "MID 18"), findAdFilterMatch(longer, config, setOf(18)))
    }

    @Test
    fun `old settings still match their user keywords and start without tag queries`() {
        val config = Json.decodeFromString<AdFilterConfig>(
            """{"filterSponsored":false,"blockedKeywords":["专题"],"blockedUpMids":[19]}"""
        )

        assertTrue(config.blockedTagKeywords.isEmpty())
        assertEquals(listOf(19L), config.blockedUpMids)
        assertEquals(AdFilterMatch("标题屏蔽词", "专题"), findAdFilterMatch(VideoItem(title = "专题视频"), config, emptySet()))
        assertNull(findAdFilterMatch(VideoItem(title = "商业合作"), config, emptySet()))
    }
}
