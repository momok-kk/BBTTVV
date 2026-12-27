package com.bbttvv.app.ui.home

import com.bbttvv.app.data.model.response.BangumiIndexData
import com.bbttvv.app.data.model.response.BangumiItem
import com.bbttvv.app.data.model.response.NewEpInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaCategoryPolicyTest {

    @Test
    fun `cinema catalog leads with movie and covers pgc season types`() {
        assertEquals(
            listOf(
                "电影" to 2,
                "番剧" to 1,
                "国创" to 4,
                "电视剧" to 5,
                "纪录片" to 3,
                "综艺" to 7,
            ),
            defaultCinemaCategories.map { it.label to it.seasonType },
        )
    }

    @Test
    fun `season entry maps to bangumi card with stable ss key`() {
        val item = BangumiItem(
            seasonId = 48416L,
            mediaId = 22638046L,
            title = "哪吒之魔童闹海",
            cover = "https://i0.hdslb.com/bfs/bangumi/cover.png",
            badge = "大会员",
            score = "9.8",
            seasonType = 2,
            seasonTypeName = "电影",
            subtitle = "小爷是魔，那又如何",
        )

        val video = item.toCinemaVideoItem()

        assertEquals("ss48416", video.bvid)
        assertEquals(48416L, video.id)
        assertEquals("哪吒之魔童闹海", video.title)
        assertEquals("小爷是魔，那又如何", video.owner.name)
        assertEquals("9.8分 · 大会员", video.collectionSubtitle)
        assertEquals("电影", video.tname)
        // ss 前缀卡片走番剧详情导航；不携带 UGC 播放字段。
        assertEquals(0L, video.aid)
        assertEquals(0, video.duration)
    }

    @Test
    fun `missing score and badge fall back to index show then season type`() {
        val withIndexShow = BangumiItem(
            seasonId = 1L,
            title = "大世界扭蛋机",
            newEp = NewEpInfo(indexShow = "2022年6月30日上映"),
        )
        assertEquals("2022年6月30日上映", withIndexShow.toCinemaVideoItem().collectionSubtitle)

        val bare = BangumiItem(seasonId = 2L, title = "让子弹飞", seasonTypeName = "电影")
        assertEquals("电影", bare.toCinemaVideoItem().collectionSubtitle)

        val unknown = BangumiItem(seasonId = 3L, title = "无类型")
        assertEquals("影视", unknown.toCinemaVideoItem().collectionSubtitle)
    }

    @Test
    fun `pagination ends when index reports no next page or empty page`() {
        fun data(hasNext: Int, list: List<BangumiItem>?) =
            BangumiIndexData(hasNext = hasNext, list = list)

        assertFalse(cinemaIndexEndReached(data(hasNext = 1, list = listOf(BangumiItem(seasonId = 1L)))))
        assertTrue(cinemaIndexEndReached(data(hasNext = 0, list = listOf(BangumiItem(seasonId = 1L)))))
        assertTrue(cinemaIndexEndReached(data(hasNext = 1, list = emptyList())))
        assertTrue(cinemaIndexEndReached(data(hasNext = 1, list = null)))
    }
}
