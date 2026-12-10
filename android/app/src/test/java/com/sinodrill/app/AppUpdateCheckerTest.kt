package com.sinodrill.app

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.model.AppVersionManifest
import com.sinodrill.app.data.pack.Sha256Util
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.data.update.UpdateCheckResult
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateCheckerTest {

    private lateinit var context: Context
    private lateinit var server: HttpServer
    private lateinit var checker: AppUpdateChecker

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "updates").deleteRecursively()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        checker = AppUpdateChecker(
            context = context,
            okHttpClient = OkHttpClient(),
            json = json,
            preferences = UserPreferencesRepository(context)
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
        File(context.cacheDir, "updates").deleteRecursively()
    }

    @Test
    fun buildConfigConstants_matchLockedPackageIdAndEndpoints() {
        assertEquals("com.mteacase.sinodrill", BuildConfig.APPLICATION_ID)
        assertEquals(
            "https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json",
            BuildConfig.APP_VERSION_URL
        )
        assertEquals(
            "https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json",
            BuildConfig.APP_VERSION_FALLBACK_URL
        )
    }

    @Test
    fun startupThrottle_enforces24HourWindow() {
        val now = 1_765_000_000_000L
        assertTrue(AppUpdateChecker.shouldRunStartupCheck(0L, now))
        assertFalse(AppUpdateChecker.shouldRunStartupCheck(now - (23L * 60L * 60L * 1000L), now))
        assertTrue(AppUpdateChecker.shouldRunStartupCheck(now - AppUpdateChecker.STARTUP_CHECK_INTERVAL_MS, now))
    }

    @Test
    fun checkForUpdates_fallsBackFromHtmlPrimary_andFlagsMandatoryBelowMinSupported() = runBlocking {
        val manifest = AppVersionManifest(
            schemaVersion = 1,
            latestVersionCode = 10005,
            latestVersionName = "1.0.5",
            minSupportedCode = 10002,
            apkUrl = "https://gitee.com/MTeaCase/SinoDrill/releases/download/v1.0.5/app-release.apk",
            fallbackUrls = listOf("https://sinodrill-cdn.mteacase.dpdns.org/releases/android/SinoDrill-v1.0.5.apk"),
            releasePageUrl = "https://gitee.com/MTeaCase/SinoDrill/releases",
            apkSha256 = "0".repeat(64),
            apkSizeBytes = 1024L,
            releasedAt = "2026-12-10T12:00:00Z",
            changelog = listOf("新增离线更新校验")
        )
        val encoded = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)

        server.createContext("/gitee/app-version.json") { exchange ->
            val html = "<!DOCTYPE html><html><body>Gitee Login</body></html>".toByteArray()
            exchange.sendResponseHeaders(200, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
        }
        server.createContext("/edgeone/app-version.json") { exchange ->
            exchange.sendResponseHeaders(200, encoded.size.toLong())
            exchange.responseBody.use { it.write(encoded) }
        }

        val port = server.address.port
        val urls = listOf(
            "http://127.0.0.1:$port/gitee/app-version.json",
            "http://127.0.0.1:$port/edgeone/app-version.json"
        )

        val mandatoryRes = checker.checkForUpdates(urls = urls, currentVersionCode = 10000)
        assertTrue(mandatoryRes is UpdateCheckResult.UpdateAvailable)
        assertTrue((mandatoryRes as UpdateCheckResult.UpdateAvailable).isMandatory)

        val optionalRes = checker.checkForUpdates(urls = urls, currentVersionCode = 10002)
        assertTrue(optionalRes is UpdateCheckResult.UpdateAvailable)
        assertFalse((optionalRes as UpdateCheckResult.UpdateAvailable).isMandatory)

        val upToDateRes = checker.checkForUpdates(urls = urls, currentVersionCode = 10005)
        assertEquals(UpdateCheckResult.UpToDate, upToDateRes)
    }

    @Test
    fun downloadAndVerifyApk_fallsBackToValidMirror_writesToCacheUpdates_andBuildsFileProviderUri() = runBlocking {
        val validApkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "MOCK-DEX-MANIFEST-APK".toByteArray()
        val expectedSha = Sha256Util.sha256Hex(validApkBytes)
        val wrongHashZipBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "TAMPERED-BYTES-VALUE!!".toByteArray()
        val htmlHijackBytes = "<html><body>Sign in</body></html>".toByteArray()

        server.createContext("/primary.apk") { exchange ->
            exchange.sendResponseHeaders(200, htmlHijackBytes.size.toLong())
            exchange.responseBody.use { it.write(htmlHijackBytes) }
        }
        server.createContext("/mirror-bad-hash.apk") { exchange ->
            exchange.sendResponseHeaders(200, wrongHashZipBytes.size.toLong())
            exchange.responseBody.use { it.write(wrongHashZipBytes) }
        }
        server.createContext("/mirror-good.apk") { exchange ->
            exchange.sendResponseHeaders(200, validApkBytes.size.toLong())
            exchange.responseBody.use { it.write(validApkBytes) }
        }

        val port = server.address.port
        val manifest = AppVersionManifest(
            schemaVersion = 1,
            latestVersionCode = 10001,
            latestVersionName = "1.0.1",
            minSupportedCode = 10000,
            apkUrl = "http://127.0.0.1:$port/primary.apk",
            fallbackUrls = listOf(
                "http://127.0.0.1:$port/mirror-bad-hash.apk",
                "http://127.0.0.1:$port/mirror-good.apk"
            ),
            releasePageUrl = "https://gitee.com/MTeaCase/SinoDrill/releases",
            apkSha256 = expectedSha,
            apkSizeBytes = validApkBytes.size.toLong(),
            releasedAt = "2026-12-10T12:00:00Z",
            changelog = listOf("测试镜像回退与 SHA-256 校验")
        )

        val downloaded = checker.downloadAndVerifyApk(manifest)
        val expectedDir = File(context.cacheDir, "updates").canonicalFile
        assertEquals(expectedDir, downloaded.parentFile?.canonicalFile)
        assertEquals("SinoDrill-v1.0.1.apk", downloaded.name)
        assertEquals(expectedSha, Sha256Util.sha256Hex(downloaded.readBytes()))

        val installIntent = checker.buildInstallApkIntent(downloaded)
        assertEquals(Intent.ACTION_VIEW, installIntent.action)
        assertEquals("application/vnd.android.package-archive", installIntent.type)
        assertEquals(
            "content://${context.packageName}.fileprovider/updates/SinoDrill-v1.0.1.apk",
            installIntent.data.toString()
        )
        assertTrue((installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val fallbackIntent = checker.buildBrowserFallbackIntent(manifest.releasePageUrl!!)
        assertEquals(Intent.ACTION_VIEW, fallbackIntent.action)
        assertEquals(manifest.releasePageUrl, fallbackIntent.data.toString())
    }
}
