package com.sinodrill.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.model.AppVersionManifest
import com.sinodrill.app.data.prefs.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

sealed interface UpdateCheckResult {
    data object UpToDate : UpdateCheckResult
    data class UpdateAvailable(
        val manifest: AppVersionManifest,
        val isMandatory: Boolean
    ) : UpdateCheckResult
}

data class ApkDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val mirrorIndex: Int,
    val totalMirrors: Int
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

data class InAppUpdateDialogState(
    val update: UpdateCheckResult.UpdateAvailable,
    val isDownloading: Boolean = false,
    val progress: ApkDownloadProgress? = null,
    val verifiedApkFile: File? = null,
    val awaitingUnknownSourcesPermission: Boolean = false,
    val downloadError: String? = null
)

/**
 * Shared coordinator for the in-app update dialog lifecycle (download, SHA-256 verification,
 * Android 8+ unknown-sources permission handoff, and browser fallback).
 */
class InAppUpdateSession(
    private val checker: AppUpdateChecker,
    private val scope: CoroutineScope
) {
    private val _dialogState = MutableStateFlow<InAppUpdateDialogState?>(null)
    val dialogState: StateFlow<InAppUpdateDialogState?> = _dialogState.asStateFlow()

    fun show(update: UpdateCheckResult.UpdateAvailable) {
        _dialogState.value = InAppUpdateDialogState(update = update)
    }

    fun dismiss() {
        val current = _dialogState.value ?: return
        if (!current.update.isMandatory && !current.isDownloading) {
            _dialogState.value = null
        }
    }

    fun startDownloadOrInstall(onLaunchIntent: (Intent) -> Unit) {
        val current = _dialogState.value ?: return
        val existingApk = current.verifiedApkFile
        if (existingApk != null && existingApk.isFile) {
            launchInstallerOrPermission(existingApk, onLaunchIntent)
            return
        }
        scope.launch {
            _dialogState.value = current.copy(
                isDownloading = true,
                downloadError = null,
                awaitingUnknownSourcesPermission = false
            )
            runCatching {
                checker.downloadAndVerifyApk(current.update.manifest) { prog ->
                    _dialogState.value = _dialogState.value?.copy(progress = prog)
                }
            }.onSuccess { apkFile ->
                _dialogState.value = _dialogState.value?.copy(
                    isDownloading = false,
                    verifiedApkFile = apkFile,
                    downloadError = null
                )
                launchInstallerOrPermission(apkFile, onLaunchIntent)
            }.onFailure { err ->
                val raw = err.message.orEmpty()
                val friendly = if (raw.any { it.code in 0x4E00..0x9FFF } && !raw.contains("HTTP") && !raw.contains("SHA-256")) {
                    raw
                } else {
                    "更新包下载失败，请检查网络或改用浏览器下载"
                }
                _dialogState.value = _dialogState.value?.copy(
                    isDownloading = false,
                    downloadError = friendly
                )
            }
        }
    }

    fun resumeInstallIfPermitted(onLaunchIntent: (Intent) -> Unit) {
        val current = _dialogState.value ?: return
        val apkFile = current.verifiedApkFile ?: return
        if (apkFile.isFile && checker.canRequestPackageInstalls()) {
            _dialogState.value = current.copy(awaitingUnknownSourcesPermission = false)
            onLaunchIntent(checker.buildInstallApkIntent(apkFile))
        }
    }

    fun openReleasePage(url: String, onLaunchIntent: (Intent) -> Unit) {
        onLaunchIntent(checker.buildBrowserFallbackIntent(url))
    }

    private fun launchInstallerOrPermission(apkFile: File, onLaunchIntent: (Intent) -> Unit) {
        if (!checker.canRequestPackageInstalls()) {
            _dialogState.value = _dialogState.value?.copy(awaitingUnknownSourcesPermission = true)
            onLaunchIntent(checker.buildManageUnknownSourcesIntent())
        } else {
            _dialogState.value = _dialogState.value?.copy(awaitingUnknownSourcesPermission = false)
            onLaunchIntent(checker.buildInstallApkIntent(apkFile))
        }
    }
}

@Singleton
class AppUpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val preferences: UserPreferencesRepository
) {
    companion object {
        const val STARTUP_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L

        fun shouldRunStartupCheck(
            lastCheckEpochMs: Long,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (lastCheckEpochMs <= 0L) return true
            return (nowEpochMs - lastCheckEpochMs) >= STARTUP_CHECK_INTERVAL_MS
        }

        fun hasZipMagicBytes(header: ByteArray, length: Int): Boolean {
            return length >= 4 &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() &&
                header[3] == 0x04.toByte()
        }

        fun formatApkSize(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB", mb)
        }
    }

    suspend fun checkStartupIfDue(
        nowEpochMs: Long = System.currentTimeMillis()
    ): UpdateCheckResult? {
        val lastCheck = preferences.getCurrentSettings().lastUpdateCheckEpochMs
        if (!shouldRunStartupCheck(lastCheck, nowEpochMs)) {
            return null
        }
        val result = checkForUpdates()
        preferences.setLastUpdateCheckEpochMs(nowEpochMs)
        return result
    }

    suspend fun checkForUpdates(
        urls: List<String> = listOf(BuildConfig.APP_VERSION_URL, BuildConfig.APP_VERSION_FALLBACK_URL),
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        var manifest: AppVersionManifest? = null

        for (url in urls.distinct()) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("更新服务暂时不可用")
                    val raw = res.body?.string()?.trim() ?: error("更新信息为空")
                    if (raw.startsWith("<")) {
                        error("更新信息解析失败，请稍后重试")
                    }
                    manifest = json.decodeFromString<AppVersionManifest>(raw)
                }
                if (manifest != null) break
            } catch (t: Throwable) {
                lastError = t
            }
        }

        val resolved = manifest ?: throw (lastError ?: IllegalStateException("检查更新失败"))
        if (resolved.latestVersionCode > currentVersionCode) {
            UpdateCheckResult.UpdateAvailable(
                manifest = resolved,
                isMandatory = currentVersionCode < resolved.minSupportedCode
            )
        } else {
            UpdateCheckResult.UpToDate
        }
    }

    suspend fun recordCheckTimestamp(nowEpochMs: Long = System.currentTimeMillis()) {
        preferences.setLastUpdateCheckEpochMs(nowEpochMs)
    }

    suspend fun downloadAndVerifyApk(
        manifest: AppVersionManifest,
        onProgress: (ApkDownloadProgress) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "SinoDrill-v${manifest.latestVersionName}.apk")

        // Reuse an already-downloaded, SHA-256-verified APK (e.g. after returning from unknown-sources settings)
        if (apkFile.isFile && isVerifiedApkFile(apkFile, manifest)) {
            onProgress(
                ApkDownloadProgress(
                    downloadedBytes = apkFile.length(),
                    totalBytes = apkFile.length(),
                    mirrorIndex = 0,
                    totalMirrors = 1
                )
            )
            return@withContext apkFile
        }

        val candidates = (listOf(manifest.apkUrl) + manifest.fallbackUrls).distinct()
        var lastError: Throwable? = null

        candidates.forEachIndexed { index, url ->
            val tmpFile = File(updatesDir, "SinoDrill-v${manifest.latestVersionName}.apk.tmp")
            try {
                tmpFile.delete()
                val req = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("安装包下载失败，请稍后重试")
                    val body = res.body ?: error("安装包内容为空")
                    val totalBytes = if (body.contentLength() > 0L) body.contentLength() else manifest.apkSizeBytes
                    val md = MessageDigest.getInstance("SHA-256")
                    var downloaded = 0L
                    var checkedMagic = false

                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                if (!checkedMagic) {
                                    if (!hasZipMagicBytes(buffer, read)) {
                                        error("下载内容非有效 APK 压缩包（可能被登录页或拦截页替代）")
                                    }
                                    checkedMagic = true
                                }
                                output.write(buffer, 0, read)
                                md.update(buffer, 0, read)
                                downloaded += read
                                onProgress(
                                    ApkDownloadProgress(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        mirrorIndex = index,
                                        totalMirrors = candidates.size
                                    )
                                )
                            }
                        }
                    }

                    if (!checkedMagic || downloaded < 4L) {
                        error("安装包文件不完整，请重新下载")
                    }
                    if (manifest.apkSizeBytes > 0L && downloaded != manifest.apkSizeBytes) {
                        error("安装包文件大小不一致，请重新下载")
                    }
                    val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                    if (!actualSha.equals(manifest.apkSha256, ignoreCase = true)) {
                        error("文件完整性校验未通过")
                    }
                }

                if (apkFile.exists()) apkFile.delete()
                if (!tmpFile.renameTo(apkFile)) {
                    tmpFile.copyTo(apkFile, overwrite = true)
                    tmpFile.delete()
                }
                cleanOldApks(updatesDir, keepName = apkFile.name)
                return@withContext apkFile
            } catch (t: Throwable) {
                tmpFile.delete()
                lastError = t
            }
        }

        throw (lastError ?: IllegalStateException("所有更新源下载失败"))
    }

    private fun isVerifiedApkFile(file: File, manifest: AppVersionManifest): Boolean {
        if (manifest.apkSizeBytes > 0L && file.length() != manifest.apkSizeBytes) {
            return false
        }
        return runCatching {
            val header = ByteArray(4)
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var first = true
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    if (first) {
                        if (read < 4) return false
                        System.arraycopy(buffer, 0, header, 0, 4)
                        if (!hasZipMagicBytes(header, 4)) return false
                        first = false
                    }
                    md.update(buffer, 0, read)
                }
            }
            val actualSha = md.digest().joinToString("") { "%02x".format(it) }
            actualSha.equals(manifest.apkSha256, ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun cleanOldApks(updatesDir: File, keepName: String) {
        updatesDir.listFiles()?.forEach { f ->
            if (f.name != keepName) {
                f.delete()
            }
        }
    }

    fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun buildManageUnknownSourcesIntent(): Intent {
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallApkIntent(apkFile: File): Intent {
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

    fun buildInstallOrPermissionIntent(apkFile: File): Intent {
        return if (!canRequestPackageInstalls()) {
            buildManageUnknownSourcesIntent()
        } else {
            buildInstallApkIntent(apkFile)
        }
    }

    fun buildBrowserFallbackIntent(releasePageUrl: String): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(releasePageUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
