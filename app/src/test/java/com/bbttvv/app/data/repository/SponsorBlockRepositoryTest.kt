package com.bbttvv.app.data.repository

import com.bbttvv.app.data.model.response.SponsorActionType
import com.bbttvv.app.data.model.response.SponsorCategory
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockRepositoryTest {
    @Test
    fun `community query sends only the BV and exact part CID`() {
        val url = buildSponsorBlockSegmentsUrl(" BV1fVySYpEtH ", 26453804472L)

        assertEquals(
            "https://bili-community-segments-pilot-20261205.young-heart-7bbd.workers.dev" +
                "/community/api/segments?bv=BV1fVySYpEtH&cid=26453804472",
            url.toString(),
        )
    }

    @Test
    fun `community response keeps playable rows for the requested video`() {
        val cid = 26453804472L
        val segments = decodeSponsorBlockSegments(
            body = """
                [
                  {"videoID":"BV1fVySYpEtH","startTime":90,"endTime":90,"category":"poi_highlight","actionType":"poi","UUID":"highlight"},
                  {"videoID":"BV1fVySYpEtH","startTime":51.138,"endTime":65.063,"category":"sponsor","actionType":"skip","UUID":"advert","extra":true},
                  {"videoID":"BV14741127BN","startTime":1,"endTime":2,"category":"sponsor","actionType":"skip","UUID":"other-video"},
                  {"videoID":"BV1fVySYpEtH","startTime":2,"endTime":3,"category":"sponsor","actionType":"mute","UUID":"muted"},
                  {"videoID":"BV1fVySYpEtH","startTime":3,"endTime":4,"category":"padding","actionType":"skip","UUID":"unsupported"},
                  {"videoID":"BV1fVySYpEtH","startTime":4,"endTime":3,"category":"sponsor","actionType":"skip","UUID":"reversed"}
                ]
            """.trimIndent(),
            bvid = "BV1fVySYpEtH",
            cid = cid,
        )

        assertEquals(listOf("advert", "highlight"), segments.map { it.UUID })
        assertEquals(listOf(cid, cid), segments.map { it.cid })
        assertEquals(SponsorCategory.SPONSOR, segments.first().category)
        assertEquals(SponsorActionType.SKIP, segments.first().actionType)
        assertEquals(listOf(51.138f, 65.063f), segments.first().segment)
        assertTrue(segments.last().isNavigationType)
        assertEquals(90_000L, segments.last().startTimeMs)
        assertTrue(decodeSponsorBlockSegments("[]", "BV1fVySYpEtH", cid).isEmpty())
    }

    @Test
    fun `community view reporting posts the UUID in JSON`() {
        val request = buildSponsorBlockViewRequest("community-segment-id")
        val body = requireNotNull(request.body)
        val buffer = Buffer()
        body.writeTo(buffer)

        assertEquals(buildSponsorBlockSegmentsUrl("BV1fVySYpEtH", 26453804472L).host, request.url.host)
        assertEquals("/community/api/viewedVideoSponsorTime", request.url.encodedPath)
        assertNull(request.url.query)
        assertEquals("POST", request.method)
        assertEquals("json", body.contentType()?.subtype)
        assertEquals("""{"UUID":"community-segment-id"}""", buffer.readUtf8())
    }

    @Test
    fun `community client drops account cookies and inherited interceptors`() {
        val accountCookies = object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
            override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
        }
        val accountClient = OkHttpClient.Builder()
            .cookieJar(accountCookies)
            .addInterceptor { chain -> chain.proceed(chain.request()) }
            .addNetworkInterceptor { chain -> chain.proceed(chain.request()) }
            .build()

        val client = buildSponsorBlockHttpClient(accountClient)

        assertSame(CookieJar.NO_COOKIES, client.cookieJar)
        assertTrue(client.interceptors.isEmpty())
        assertTrue(client.networkInterceptors.isEmpty())
        assertFalse(client.followRedirects)
        assertSame(accountCookies, accountClient.cookieJar)
        assertEquals(1, accountClient.interceptors.size)
    }
}
