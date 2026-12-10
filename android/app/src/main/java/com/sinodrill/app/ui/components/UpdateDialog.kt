package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.data.update.AppUpdateChecker
import com.sinodrill.app.data.update.InAppUpdateDialogState

@Composable
fun InAppUpdateDialog(
    state: InAppUpdateDialogState,
    canInstallPackages: () -> Boolean,
    onStartDownloadOrInstall: () -> Unit,
    onResumeAfterPermissionCheck: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val manifest = state.update.manifest
    val isMandatory = state.update.isMandatory

    DisposableEffect(lifecycleOwner, state.awaitingUnknownSourcesPermission, state.verifiedApkFile) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                state.awaitingUnknownSourcesPermission &&
                state.verifiedApkFile != null &&
                canInstallPackages()
            ) {
                onResumeAfterPermissionCheck()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isMandatory && !state.isDownloading) {
                onDismiss()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !isMandatory && !state.isDownloading,
            dismissOnClickOutside = !isMandatory && !state.isDownloading
        ),
        icon = {
            Icon(
                imageVector = Icons.Outlined.SystemUpdate,
                contentDescription = null,
                tint = if (isMandatory) colors.error else colors.primary
            )
        },
        title = {
            Text(
                text = if (isMandatory) {
                    "需升级到 v${manifest.latestVersionName}"
                } else {
                    "发现新版本 v${manifest.latestVersionName}"
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val sizeLabel = AppUpdateChecker.formatApkSize(manifest.apkSizeBytes)
                val meta = buildString {
                    append("当前 v${BuildConfig.VERSION_NAME} → 最新 v${manifest.latestVersionName} (Build ${manifest.latestVersionCode})")
                    if (sizeLabel.isNotBlank()) append(" · $sizeLabel")
                }
                Text(meta, fontSize = 12.sp, color = colors.textMuted)

                if (isMandatory) {
                    Surface(
                        shape = RoundedCornerShape(radii.md),
                        color = colors.errorBg,
                        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = manifest.forceUpdateMessage?.takeIf { it.isNotBlank() }
                                ?: "当前版本（Build ${BuildConfig.VERSION_CODE}）已低于最低支持版本（Build ${manifest.minSupportedCode}），请完成升级后继续使用。",
                            modifier = Modifier.padding(10.dp),
                            fontSize = 12.sp,
                            color = colors.error
                        )
                    }
                }

                if (manifest.changelog.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(radii.md),
                        color = colors.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("更新内容", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            manifest.changelog.forEach { note ->
                                Text("• $note", fontSize = 12.sp, color = colors.textSecondary, lineHeight = 18.sp)
                            }
                        }
                    }
                }

                if (state.isDownloading) {
                    val prog = state.progress
                    val fraction = prog?.fraction
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (fraction != null) {
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                        }
                        val sourceLabel = if ((prog?.mirrorIndex ?: 0) == 0) {
                            "主链下载中"
                        } else {
                            "备用镜像 #${(prog?.mirrorIndex ?: 0) + 1} 下载中"
                        }
                        val pct = fraction?.let { "${(it * 100).toInt()}%" } ?: ""
                        Text("$sourceLabel $pct（下载后将校验 SHA-256）", fontSize = 11.sp, color = colors.textMuted)
                    }
                }

                if (state.awaitingUnknownSourcesPermission) {
                    Surface(
                        shape = RoundedCornerShape(radii.md),
                        color = colors.warningBg
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = colors.warning, modifier = Modifier.size(18.dp))
                            Text(
                                text = "安装包已下载并通过 SHA-256 校验，请开启『允许安装未知应用』权限后返回继续覆盖安装（将保留全部学习记录）。",
                                fontSize = 12.sp,
                                color = colors.warning
                            )
                        }
                    }
                }

                if (state.downloadError != null) {
                    Surface(
                        shape = RoundedCornerShape(radii.md),
                        color = colors.errorBg
                    ) {
                        Text(
                            text = "安装包下载或校验失败：${state.downloadError}",
                            modifier = Modifier.padding(10.dp),
                            fontSize = 12.sp,
                            color = colors.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val releasePageUrl = manifest.releasePageUrl
                if (state.downloadError != null && !releasePageUrl.isNullOrBlank()) {
                    OutlinedButton(onClick = { onOpenReleasePage(releasePageUrl) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("浏览器下载", fontSize = 12.sp)
                    }
                }
                Button(
                    onClick = onStartDownloadOrInstall,
                    enabled = !state.isDownloading
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    val label = when {
                        state.isDownloading -> "下载校验中…"
                        state.awaitingUnknownSourcesPermission -> if (canInstallPackages()) "立即安装" else "开启安装权限"
                        state.verifiedApkFile != null -> "立即覆盖安装"
                        state.downloadError != null -> "重试下载"
                        else -> "立即更新"
                    }
                    Text(label, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            if (!isMandatory && !state.isDownloading) {
                TextButton(onClick = onDismiss) {
                    Text("暂不更新")
                }
            }
        }
    )
}
