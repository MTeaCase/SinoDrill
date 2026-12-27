package com.sinodrill.app.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import java.net.URI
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
        const val MIN_APK_SIZE_BYTES: Long = 1L * 1024L * 1024L // 1 MB
        const val MAX_APK_SIZE_BYTES: Long = 100L * 1024L * 1024L // 100 MB
        val ALLOWED_UPDATE_HOSTS = setOf(
            "gitee.com",
            "sinodrill-cdn.mteacase.dpdns.org",
            "github.com"
        )

        fun isAllowedUpdateHttpsUrl(url: String): Boolean = runCatching {
            val uri = URI(url)
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host?.lowercase(Locale.US) in ALLOWED_UPDATE_HOSTS
        }.getOrDefault(false)

        fun isSafeHttpsUrl(url: String): Boolean = runCatching {
            val uri = URI(url)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        }.getOrDefault(false)

        fun safeApkFileName(versionCode: Int): String {
            require(versionCode > 0) { "非法版本号" }
            return "SinoDrill-v$versionCode.apk"
        }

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
            if (!isAllowedUpdateHttpsUrl(url)) {
                lastError = SecurityException("更新源地址不在安全白名单中")
                continue
            }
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
        enforceSizeAndArchiveVerification: Boolean = true,
        onProgress: (ApkDownloadProgress) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val fileName = safeApkFileName(manifest.latestVersionCode)
        val apkFile = File(updatesDir.canonicalFile, fileName).canonicalFile
        require(apkFile.parentFile == updatesDir.canonicalFile) { "检测到非法下载路径" }

        // Reuse an already-downloaded, SHA-256-verified APK (e.g. after returning from unknown-sources settings)
        if (apkFile.isFile && isVerifiedApkFile(apkFile, manifest, enforceSizeAndArchiveVerification)) {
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

        if (enforceSizeAndArchiveVerification && manifest.apkSizeBytes > 0L) {
            require(manifest.apkSizeBytes in MIN_APK_SIZE_BYTES..MAX_APK_SIZE_BYTES) {
                "安装包大小异常，已阻止下载"
            }
        }

        val candidates = (listOf(manifest.apkUrl) + manifest.fallbackUrls)
            .distinct()
            .filter { isAllowedUpdateHttpsUrl(it) }
        if (candidates.isEmpty()) {
            throw SecurityException("没有可用的安全下载源")
        }
        var lastError: Throwable? = null

        candidates.forEachIndexed { index, url ->
            val tmpFile = File(updatesDir.canonicalFile, "$fileName.tmp").canonicalFile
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
                                        error("下载内容非有效安装包（可能被登录页或拦截页替代）")
                                    }
                                    checkedMagic = true
                                }
                                downloaded += read
                                if (downloaded > MAX_APK_SIZE_BYTES) {
                                    throw SecurityException("安装包超出最大安全大小限制")
                                }
                                output.write(buffer, 0, read)
                                md.update(buffer, 0, read)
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
                    if (enforceSizeAndArchiveVerification && downloaded !in MIN_APK_SIZE_BYTES..MAX_APK_SIZE_BYTES) {
                        throw SecurityException("安装包文件大小异常，请重新下载")
                    }
                    if (manifest.apkSizeBytes > 0L && downloaded != manifest.apkSizeBytes) {
                        error("安装包文件大小不一致，请重新下载")
                    }
                    val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                    if (!actualSha.equals(manifest.apkSha256, ignoreCase = true)) {
                        error("文件完整性校验未通过")
                    }
                }

                if (enforceSizeAndArchiveVerification) {
                    verifyApkArchiveIdentityAndSignature(tmpFile, manifest.latestVersionCode)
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

    @Suppress("DEPRECATION")
    private fun verifyApkArchiveIdentityAndSignature(apkFile: File, expectedVersionCode: Int) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw SecurityException("无法解析安装包信息，已阻止安装")
        if (archiveInfo.packageName != context.packageName) {
            throw SecurityException("安装包身份不匹配，已阻止安装")
        }
        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            archiveInfo.versionCode.toLong()
        }
        if (archiveVersionCode != expectedVersionCode.toLong()) {
            throw SecurityException("安装包版本号与更新信息不一致，已阻止安装")
        }

        val installedCerts = getSigningCertSha256Set(pm.getPackageInfo(context.packageName, flags))
        val archiveCerts = getSigningCertSha256Set(archiveInfo)
        if (installedCerts.isNotEmpty() && (archiveCerts.isEmpty() || installedCerts != archiveCerts)) {
            throw SecurityException("安装包签名校验未通过，已阻止安装")
        }
    }

    @Suppress("DEPRECATION")
    private fun getSigningCertSha256Set(pkgInfo: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
        } else {
            pkgInfo.signatures ?: emptyArray()
        }
        return sigs.map { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun isVerifiedApkFile(
        file: File,
        manifest: AppVersionManifest,
        enforceSizeAndArchiveVerification: Boolean
    ): Boolean {
        if (enforceSizeAndArchiveVerification && file.length() !in MIN_APK_SIZE_BYTES..MAX_APK_SIZE_BYTES) {
            return false
        }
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
            if (!actualSha.equals(manifest.apkSha256, ignoreCase = true)) return false
            if (enforceSizeAndArchiveVerification) {
                verifyApkArchiveIdentityAndSignature(file, manifest.latestVersionCode)
            }
            true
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
        require(isSafeHttpsUrl(releasePageUrl)) { "仅支持通过安全链接（HTTPS）打开下载页" }
        return Intent(Intent.ACTION_VIEW, Uri.parse(releasePageUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
