package com.bbttvv.app.core.update

import java.io.ByteArrayOutputStream
import java.net.UnknownHostException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdateRepositoryTest {
    @Test
    fun copyUpdateApk_reportsKnownLengthAndCompletion() {
        val payload = ByteArray(20_000) { it.toByte() }
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<AppUpdateDownloadProgress.Downloading>()

        copyUpdateApk(payload.inputStream(), output, payload.size.toLong(), progress::add)

        assertArrayEquals(payload, output.toByteArray())
        assertEquals(0, progress.first().percent)
        assertEquals(100, progress.last().percent)
        assertEquals(payload.size.toLong(), progress.last().downloadedBytes)
    }

    @Test
    fun copyUpdateApk_reportsBytesWithoutPercentageWhenLengthIsUnknown() {
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<AppUpdateDownloadProgress.Downloading>()

        copyUpdateApk(byteArrayOf(1, 2, 3).inputStream(), output, -1, progress::add)

        assertEquals(AppUpdateDownloadProgress.Downloading(0, null), progress.first())
        assertEquals(AppUpdateDownloadProgress.Downloading(3, null), progress.last())
        assertNull(progress.last().percent)
    }

    @Test
    fun selectCompatibleApk_prefersDeviceAbiOrder() {
        val arm64 = GithubReleaseAsset(
            name = "BBTTV-1.28-arm64-v8a.apk",
            downloadUrl = "https://example.test/arm64.apk",
        )
        val armv7 = GithubReleaseAsset(
            name = "BBTTV-1.28-armeabi-v7a.apk",
            downloadUrl = "https://example.test/armv7.apk",
        )

        assertEquals(
            arm64,
            selectCompatibleApk(listOf(armv7, arm64), arrayOf("arm64-v8a", "armeabi-v7a")),
        )
    }

    @Test
    fun selectCompatibleApk_returnsNullWhenNoMatchingAbiExists() {
        val asset = GithubReleaseAsset(
            name = "BBTTV-1.28-arm64-v8a.apk",
            downloadUrl = "https://example.test/arm64.apk",
        )

        assertNull(selectCompatibleApk(listOf(asset), arrayOf("x86_64")))
    }

    @Test
    fun newerVersionWithoutPublishedAssetDoesNotOfferDownload() {
        val release = GithubRelease(tag = "v1.39.0", assets = listOf(publishedArm64Asset.copy(state = "starter")))
        assertEquals(
            AppUpdateCheckResult.NoCompatibleApk,
            resolvePublishedUpdate(release, PublishedVersion(41, "1.39"), 40, arrayOf("arm64-v8a")),
        )
    }

    @Test
    fun releaseProvidesExactTaggedDownloadAndDigest() {
        val release = GithubRelease(
            tag = "v1.39.0",
            body = "CDN fix",
            assets = listOf(publishedArm64Asset),
        )
        val result = resolvePublishedUpdate(release, PublishedVersion(41, "1.39"), 40, arrayOf("arm64-v8a"))

        assertEquals(
            AppUpdateCheckResult.UpdateAvailable(
                AvailableAppUpdate("1.39", "CDN fix", publishedArm64Asset.downloadUrl, "a".repeat(64), 41)
            ),
            result,
        )
        assertEquals(
            AppUpdateCheckResult.UpToDate,
            resolvePublishedUpdate(release, PublishedVersion(41, "1.39"), 41, arrayOf("arm64-v8a")),
        )
    }

    @Test
    fun assetFromAnotherTagIsRejected() {
        val wrongTagAsset = publishedArm64Asset.copy(
            downloadUrl = publishedArm64Asset.downloadUrl.replace("/v1.39.0/", "/v1.38.0/"),
        )
        assertEquals(
            AppUpdateCheckResult.NoCompatibleApk,
            resolvePublishedUpdate(
                GithubRelease("v1.39.0", assets = listOf(wrongTagAsset)),
                PublishedVersion(41, "1.39"),
                40,
                arrayOf("arm64-v8a"),
            ),
        )
    }

    @Test
    @Suppress("DEPRECATION")
    fun apkSigningFlagsSupportAndroidOAndP() {
        assertEquals(android.content.pm.PackageManager.GET_SIGNATURES, apkSigningFlags(26))
        assertEquals(android.content.pm.PackageManager.GET_SIGNATURES, apkSigningFlags(27))
        assertEquals(android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES, apkSigningFlags(28))
        assertEquals(false, matchesApkSigners(emptySet(), emptySet()))
        assertEquals(false, matchesApkSigners(setOf("different"), setOf("release")))
        assertEquals(true, matchesApkSigners(setOf("release"), setOf("release")))
    }

    @Test
    fun rateLimitedApiUsesOnlyAnAvailableApkFromTheRedirectedReleaseTag() {
        val requests = mutableListOf<Pair<String, String>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request.method to request.url.toString()
            val response = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .message("fixture")
                .body("".toResponseBody())
            when (request.url.host) {
                "api.github.com" -> response.code(403)
                "raw.githubusercontent.com" -> {
                    assertEquals("/momok-kk/BBTTVV/v1.39.0/version.properties", request.url.encodedPath)
                    response.code(200).body("versionCode=41\nversionName=1.39\n".toResponseBody())
                }
                else -> when {
                    request.url.encodedPath.endsWith("/latest") -> response.code(200)
                        .request(request.newBuilder().url(
                            "https://github.com/momok-kk/BBTTVV/releases/tag/v1.39.0".toHttpUrl()
                        ).build())
                    request.url.toString() == publishedArm64Asset.downloadUrl && request.method == "HEAD" ->
                        response.code(200).header("Content-Length", "6651448")
                    else -> response.code(404)
                }
            }.build()
        }.build()

        val result = fetchPublishedUpdate(client, 40, arrayOf("arm64-v8a"))

        assertEquals(
            AppUpdateCheckResult.UpdateAvailable(
                AvailableAppUpdate("1.39", "", publishedArm64Asset.downloadUrl, null, 41)
            ),
            result,
        )
        assertEquals("HEAD" to publishedArm64Asset.downloadUrl, requests.last())
    }

    private val publishedArm64Asset = GithubReleaseAsset(
        name = "BBTTVV-1.39-arm64-v8a.apk",
        downloadUrl = "https://github.com/momok-kk/BBTTVV/releases/download/v1.39.0/BBTTVV-1.39-arm64-v8a.apk",
        digest = "sha256:" + "a".repeat(64),
        size = 6_651_448,
    )

    @Test
    fun parsePublishedVersionProperties_readsVersionForUpdateManifest() {
        assertEquals(
            PublishedVersion(versionCode = 35, versionName = "1.33"),
            parsePublishedVersionProperties("versionCode=35\nversionName=1.33\n"),
        )
    }

    @Test
    fun resolveUpdateNetworkError_explainsDnsFailure() {
        assertEquals(
            "无法解析 GitHub 更新服务器，请检查电视的网络或 DNS 设置",
            resolveUpdateNetworkError(UnknownHostException("api.github.com")),
        )
    }
}
