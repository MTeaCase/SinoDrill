package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.model.RegistryPackItem
import com.sinodrill.app.core.quiz.UxParityHelpers
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.data.pack.PackDownloadStatus

@Composable
fun ExtraExamV2DownloadCard(
    pack: RegistryPackItem?,
    downloadStatus: PackDownloadStatus?,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val isDownloading = downloadStatus?.isRunning == true
    val subtitle = buildString {
        val countsLabel = UxParityHelpers.formatPackCountsSubtitle(pack?.countsPreview)
            .ifBlank { "250 道翻译 · 250 道常识" }
        append(countsLabel)
        if (pack != null && pack.totalSizeBytes > 0L) {
            append(" · ")
            append(UxParityHelpers.formatPackSizeLabel(pack.totalSizeBytes))
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(radii.lg),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(radii.sm),
                color = colors.primaryContainer
            ) {
                Text(
                    text = "按需下载",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Text(
                text = "翻译与文化常识专项包",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            if (downloadStatus?.error != null) {
                Text(
                    text = downloadStatus.error,
                    fontSize = 12.sp,
                    color = colors.error
                )
            }
            Button(
                onClick = onDownload,
                enabled = !isDownloading,
                shape = RoundedCornerShape(radii.md),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.onPrimary
                    )
                    Text(
                        text = "  下载中 ${downloadStatus?.completedShards ?: 0}/${downloadStatus?.totalShards ?: 3}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("下载专项包", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
