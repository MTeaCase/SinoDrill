package com.sinodrill.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.AppVersionManifest
import com.sinodrill.app.data.pack.Sha256Util
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface UpdateCheckResult {
    data object UpToDate : UpdateCheckResult
    data class UpdateAvailable(
        val manifest: AppVersionManifest,
        val isMandatory: Boolean
    ) : UpdateCheckResult
}

@Singleton
class AppUpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json
) {
    suspend fun checkForUpdates(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val urls = listOf(BuildConfig.APP_VERSION_URL, BuildConfig.APP_VERSION_FALLBACK_URL)
        var lastError: Throwable? = null
        var manifest: AppVersionManifest? = null

        for (url in urls) {
            try {
                val req = Request.Builder().url(url).get().build()
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                    val raw = res.body?.string() ?: error("更新清单为空")
                    manifest = json.decodeFromString<AppVersionManifest>(raw)
                }
                if (manifest != null) break
            } catch (t: Throwable) {
                lastError = t
            }
        }

        val resolved = manifest ?: throw (lastError ?: IllegalStateException("检查更新失败"))
        if (resolved.latestVersionCode > BuildConfig.VERSION_CODE) {
            UpdateCheckResult.UpdateAvailable(
                manifest = resolved,
                isMandatory = BuildConfig.VERSION_CODE < resolved.minSupportedCode
            )
        } else {
            UpdateCheckResult.UpToDate
        }
    }

    suspend fun downloadAndVerifyApk(manifest: AppVersionManifest): File =
        withContext(Dispatchers.IO) {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "SinoDrill-v${manifest.latestVersionName}.apk")
            val candidates = (listOf(manifest.apkUrl) + manifest.fallbackUrls).distinct()
            var lastError: Throwable? = null

            for (url in candidates) {
                try {
                    val req = Request.Builder().url(url).get().build()
                    okHttpClient.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) error("APK 下载失败 (${res.code})")
                        val body = res.body ?: error("APK 响应体为空")
                        val bytes = Sha256Util.readAndVerify(body.byteStream(), null)
                        // Verify ZIP magic bytes (PK\x03\x04) to reject HTML login pages
                        if (bytes.size < 4 ||
                            bytes[0] != 0x50.toByte() ||
                            bytes[1] != 0x4B.toByte() ||
                            bytes[2] != 0x03.toByte() ||
                            bytes[3] != 0x04.toByte()
                        ) {
                            error("下载内容非有效 APK 压缩包（可能被拦截页替代）")
                        }
                        val actualSha = Sha256Util.sha256Hex(bytes)
                        if (!actualSha.equals(manifest.apkSha256, ignoreCase = true)) {
                            error("APK SHA-256 校验不匹配")
                        }
                        apkFile.writeBytes(bytes)
                    }
                    return@withContext apkFile
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            throw (lastError ?: IllegalStateException("所有更新源下载失败"))
        }

    fun buildInstallOrPermissionIntent(apkFile: File): Intent {
        if (!context.packageManager.canRequestPackageInstalls()) {
            return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBrowserFallbackIntent(releasePageUrl: String): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(releasePageUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
