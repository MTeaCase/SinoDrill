package com.sinodrill.app

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import com.sinodrill.app.core.model.AppVersionManifest
import com.sinodrill.app.core.tts.TtsController
import com.sinodrill.app.core.tts.TtsSelectionResult
import com.sinodrill.app.data.pack.Sha256Util
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.data.update.UpdateCheckResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateCheckerTest {

    private lateinit var context: Context

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "updates").deleteRecursively()
    }

    @After
    fun tearDown() {
        File(context.cacheDir, "updates").deleteRecursively()
    }

    private fun buildCheckerWithStubs(routes: Map<String, Pair<Int, ByteArray>>): AppUpdateChecker {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val (code, body) = routes[url] ?: (404 to "Not Found".toByteArray())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()
        return AppUpdateChecker(
            context = context,
            okHttpClient = client,
            json = json,
            preferences = UserPreferencesRepository(context)
        )
    }

    @Test
    fun buildConfigConstants_matchLockedPackageIdAndEndpoints() {
        assertEquals("com.mteacase.sinodrill", BuildConfig.APPLICATION_ID)
        assertEquals(10308, BuildConfig.VERSION_CODE)
        assertEquals("1.3.8", BuildConfig.VERSION_NAME)
        assertEquals(
            "https://sinodrill-cdn.mteacase.dpdns.org/packs",
            BuildConfig.PACK_CDN_BASE_URL
        )
        assertEquals(
            "https://sinodrill-edge.mteacase.dpdns.org/packs",
            BuildConfig.PACK_BASE_URL
        )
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
        val primaryUrl = BuildConfig.APP_VERSION_URL
        val fallbackUrl = BuildConfig.APP_VERSION_FALLBACK_URL

        val checker = buildCheckerWithStubs(
            mapOf(
                primaryUrl to (200 to "<!DOCTYPE html><html><body>Gitee Login</body></html>".toByteArray()),
                fallbackUrl to (200 to encoded)
            )
        )

        val mandatoryRes = checker.checkForUpdates(
            urls = listOf(primaryUrl, fallbackUrl),
            currentVersionCode = 10000
        )
        assertTrue(mandatoryRes is UpdateCheckResult.UpdateAvailable)
        assertTrue((mandatoryRes as UpdateCheckResult.UpdateAvailable).isMandatory)

        val optionalRes = checker.checkForUpdates(
            urls = listOf(primaryUrl, fallbackUrl),
            currentVersionCode = 10002
        )
        assertTrue(optionalRes is UpdateCheckResult.UpdateAvailable)
        assertFalse((optionalRes as UpdateCheckResult.UpdateAvailable).isMandatory)

        val upToDateRes = checker.checkForUpdates(
            urls = listOf(primaryUrl, fallbackUrl),
            currentVersionCode = 10005
        )
        assertEquals(UpdateCheckResult.UpToDate, upToDateRes)
    }

    @Test
    fun downloadAndVerifyApk_fallsBackToValidMirror_writesToCacheUpdates_andBuildsFileProviderUri() = runBlocking {
        val validApkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "MOCK-DEX-MANIFEST-APK".toByteArray()
        val expectedSha = Sha256Util.sha256Hex(validApkBytes)
        val wrongHashZipBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "TAMPERED-BYTES-VALUE!!".toByteArray()
        val htmlHijackBytes = "<html><body>Sign in</body></html>".toByteArray()

        val apkPrimary = "https://gitee.com/MTeaCase/SinoDrill/releases/download/v1.0.1/app-release.apk"
        val apkMirrorBad = "https://mirror-1.example.com/bad-hash.apk"
        val apkMirrorGood = "https://sinodrill-cdn.mteacase.dpdns.org/releases/android/SinoDrill-v1.0.1.apk"

        val checker = buildCheckerWithStubs(
            mapOf(
                apkPrimary to (200 to htmlHijackBytes),
                apkMirrorBad to (200 to wrongHashZipBytes),
                apkMirrorGood to (200 to validApkBytes)
            )
        )

        val manifest = AppVersionManifest(
            schemaVersion = 1,
            latestVersionCode = 10001,
            latestVersionName = "1.0.1",
            minSupportedCode = 10000,
            apkUrl = apkPrimary,
            fallbackUrls = listOf(apkMirrorBad, apkMirrorGood),
            releasePageUrl = "https://gitee.com/MTeaCase/SinoDrill/releases",
            apkSha256 = expectedSha,
            apkSizeBytes = validApkBytes.size.toLong(),
            releasedAt = "2026-12-10T12:00:00Z",
            changelog = listOf("测试镜像回退与 SHA-256 校验")
        )

        val downloaded = checker.downloadAndVerifyApk(
            manifest = manifest,
            enforceSizeAndArchiveVerification = false
        )
        val expectedDir = File(context.cacheDir, "updates").canonicalFile
        assertEquals(expectedDir, downloaded.parentFile?.canonicalFile)
        assertEquals("SinoDrill-v10001.apk", downloaded.name)
        assertEquals(expectedSha, Sha256Util.sha256Hex(downloaded.readBytes()))

        val installIntent = checker.buildInstallApkIntent(downloaded)
        assertEquals(Intent.ACTION_VIEW, installIntent.action)
        assertEquals("application/vnd.android.package-archive", installIntent.type)
        assertEquals(
            "content://${context.packageName}.fileprovider/updates/SinoDrill-v10001.apk",
            installIntent.data.toString()
        )
        assertTrue((installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val fallbackIntent = checker.buildBrowserFallbackIntent(manifest.releasePageUrl!!)
        assertEquals(Intent.ACTION_VIEW, fallbackIntent.action)
        assertEquals(manifest.releasePageUrl, fallbackIntent.data.toString())
    }

    @Test
    fun ttsController_speaksAtConfiguredRate_andRecoversFromInitError() {
        val resolved = context.packageManager.queryIntentServices(
            Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),
            0
        )
        assertTrue(resolved.size >= 0)

        val controller = TtsController(context)
        controller.warmUp()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        val result = controller.speak(
            text = "君子学不可以已",
            ttsText = "君子学不可以已",
            audioKey = "missing_audio_key",
            rate = 0.88f
        )
        assertEquals(
            TtsSelectionResult.SystemTts(spokenText = "君子学不可以已", rate = 0.88f),
            result
        )

        // Error callback clears engine instead of permanently poisoning state; next speak retries cleanly
        controller.onInit(TextToSpeech.ERROR)
        val retryResult = controller.speak(
            text = "学而时习之",
            ttsText = "学而时习之",
            audioKey = "missing_audio_key",
            rate = 0.88f
        )
        assertEquals(
            TtsSelectionResult.SystemTts(spokenText = "学而时习之", rate = 0.88f),
            retryResult
        )
        controller.stop()
    }

    @Test
    fun securityHardening_v135_enforcesAllowlists_sizeBounds_pathSafety_andStreamingSha() = runBlocking {
        // P0-02: Updater URL allowlist & integer filename
        assertTrue(AppUpdateChecker.isAllowedUpdateHttpsUrl("https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json"))
        assertTrue(AppUpdateChecker.isAllowedUpdateHttpsUrl("https://sinodrill-cdn.mteacase.dpdns.org/releases/android/SinoDrill-v10305.apk"))
        assertTrue(AppUpdateChecker.isAllowedUpdateHttpsUrl("https://github.com/MTeaCase/SinoDrill/releases/download/v1.3.5/app-release.apk"))
        assertFalse(AppUpdateChecker.isAllowedUpdateHttpsUrl("http://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json"))
        assertFalse(AppUpdateChecker.isAllowedUpdateHttpsUrl("https://evil.example.com/app.apk"))
        assertEquals("SinoDrill-v10305.apk", AppUpdateChecker.safeApkFileName(10305))

        // Browser fallback rejects non-HTTPS
        val checker = buildCheckerWithStubs(emptyMap())
        val rejectedHttp = runCatching { checker.buildBrowserFallbackIntent("http://gitee.com/releases") }.isFailure
        val rejectedJs = runCatching { checker.buildBrowserFallbackIntent("javascript:alert(1)") }.isFailure
        assertTrue(rejectedHttp)
        assertTrue(rejectedJs)

        // Default strict mode rejects sub-1MB APKs
        val tinyApk = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "TINY".toByteArray()
        val strictManifest = AppVersionManifest(
            schemaVersion = 1,
            latestVersionCode = 10305,
            latestVersionName = "1.3.5",
            minSupportedCode = 10300,
            apkUrl = "https://gitee.com/MTeaCase/SinoDrill/releases/download/v1.3.5/app.apk",
            apkSha256 = Sha256Util.sha256Hex(tinyApk),
            apkSizeBytes = tinyApk.size.toLong()
        )
        val rejectedTiny = runCatching { checker.downloadAndVerifyApk(strictManifest) }.isFailure
        assertTrue(rejectedTiny)

        // P1-20 & P1-22: Pack path & URL safety + streaming SHA-256 cap
        assertEquals("extra-exam-v1", com.sinodrill.app.data.pack.PackRepository.validatePackId("extra-exam-v1"))
        assertTrue(runCatching { com.sinodrill.app.data.pack.PackRepository.validatePackId("../evil") }.isFailure)
        assertTrue(runCatching { com.sinodrill.app.data.pack.PackRepository.validateRelativePath("a/../b.json") }.isFailure)
        assertTrue(runCatching { com.sinodrill.app.data.pack.PackRepository.validateRelativePath("a\\b.json") }.isFailure)
        assertFalse(com.sinodrill.app.data.pack.PackRepository.isAllowedHttpsUrl("http://sinodrill-cdn.mteacase.dpdns.org/packs/registry.json"))
        assertFalse(com.sinodrill.app.data.pack.PackRepository.isAllowedHttpsUrl("https://evil.example.com/packs/registry.json"))

        val payload = "streaming-pack-shard-test".repeat(500).toByteArray()
        val outFile = File(context.cacheDir, "updates/shard_test.json").apply { parentFile?.mkdirs() }
        val written = Sha256Util.streamAndVerifyToFile(
            inputStream = payload.inputStream(),
            targetFile = outFile,
            expectedSha256Hex = Sha256Util.sha256Hex(payload),
            maxBytes = payload.size.toLong() + 10L
        )
        assertEquals(payload.size.toLong(), written)
        assertTrue(outFile.exists())

        val capped = runCatching {
            Sha256Util.streamAndVerifyToFile(
                inputStream = payload.inputStream(),
                targetFile = outFile,
                expectedSha256Hex = Sha256Util.sha256Hex(payload),
                maxBytes = 100L
            )
        }.isFailure
        assertTrue(capped)
        assertFalse("Partial file must be deleted on limit error", outFile.exists())
    }
}
