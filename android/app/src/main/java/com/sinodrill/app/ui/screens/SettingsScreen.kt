package com.sinodrill.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinodrill.app.BuildConfig
import com.sinodrill.app.core.backup.BackupImportMode
import com.sinodrill.app.core.backup.CloudSyncClient
import com.sinodrill.app.core.model.ColorMode
import com.sinodrill.app.core.model.PrivacyPolicy
import com.sinodrill.app.core.model.ThemeStyle
import com.sinodrill.app.core.quiz.ExamCountdown
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.sinoDrillSliderColors
import com.sinodrill.app.core.theme.sinoDrillSwitchColors
import com.sinodrill.app.data.prefs.UserSettingsState
import com.sinodrill.app.ui.components.InAppUpdateDialog
import com.sinodrill.app.ui.components.ThemeSwitcherCard
import com.sinodrill.app.ui.viewmodel.SettingsUiState
import com.sinodrill.app.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenWordbooks: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateDialogState by viewModel.updateSession.dialogState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var overwriteSettingsOnImport by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val payload = viewModel.buildExportBackupJson()
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("无法打开导出位置")
                    stream.bufferedWriter().use { it.write(payload) }
                }
            }.onSuccess {
                viewModel.markExportSuccess()
            }.onFailure { err ->
                viewModel.markExportFailure(err)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("无法读取所选备份文件")
                    stream.bufferedReader().use { it.readText() }
                }
            }.onSuccess { text ->
                if (text.isNotBlank()) {
                    pendingImportJson = text
                } else {
                    viewModel.markImportReadFailure(IllegalArgumentException("所选备份文件为空"))
                }
            }.onFailure { err ->
                viewModel.markImportReadFailure(err)
            }
        }
    }

    SettingsScreenContent(
        settings = settings,
        uiState = uiState,
        onBack = onBack,
        onSelectStyle = viewModel::setThemeStyle,
        onSelectColorMode = viewModel::setColorMode,
        onDailyNewLimitChange = viewModel::setDailyNewLimit,
        onDailyReviewLimitChange = viewModel::setDailyReviewLimit,
        onTtsRateChange = viewModel::setTtsRate,
        onEnableFuzzChange = viewModel::setEnableFuzz,
        onShowFsrsRatingBarChange = viewModel::setShowFsrsRatingBar,
        onAutoPlayTtsChange = viewModel::setAutoPlayTts,
        onOpenWordbooks = onOpenWordbooks,
        onOpenStats = onOpenStats,
        privacyPolicy = viewModel.privacyPolicy,
        onExportBackupClick = {
            val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
            exportLauncher.launch("sinodrill-backup-v1-$stamp.json")
        },
        onImportBackupClick = { importLauncher.launch(arrayOf("application/json")) },
        onDownloadMissingPacks = viewModel::downloadMissingPacks,
        onSyncKeyChange = viewModel::saveSyncKey,
        onGenerateSyncKey = viewModel::generateSyncKey,
        onSyncBidirectional = { viewModel.syncBidirectional(false) },
        onPullOnly = { viewModel.pullOnly(false) },
        onPushOnly = viewModel::pushOnly,
        onCheckForUpdates = viewModel::checkForUpdates,
        onSaveExamGoal = viewModel::saveExamGoal
    )

    val activeUpdateState = updateDialogState
    if (activeUpdateState != null) {
        InAppUpdateDialog(
            state = activeUpdateState,
            canInstallPackages = { viewModel.appUpdateChecker.canRequestPackageInstalls() },
            onStartDownloadOrInstall = {
                viewModel.updateSession.startDownloadOrInstall { intent ->
                    context.startActivity(intent)
                }
            },
            onResumeAfterPermissionCheck = {
                viewModel.updateSession.resumeInstallIfPermitted { intent ->
                    context.startActivity(intent)
                }
            },
            onOpenReleasePage = { url ->
                viewModel.updateSession.openReleasePage(url) { intent ->
                    context.startActivity(intent)
                }
            },
            onDismiss = { viewModel.updateSession.dismiss() }
        )
    }

    if (pendingImportJson != null) {
        AlertDialog(
            onDismissRequest = { pendingImportJson = null },
            title = { Text("选择备份导入模式", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "智能合并（推荐）会按最新作答时间保留进度，并自动合并复习记录。",
                        fontSize = 13.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("同时覆盖本机主题与配额设置", fontSize = 12.sp)
                        Switch(
                            checked = overwriteSettingsOnImport,
                            onCheckedChange = { overwriteSettingsOnImport = it },
                            colors = sinoDrillSwitchColors()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val raw = pendingImportJson!!
                    pendingImportJson = null
                    viewModel.importBackupJson(raw, BackupImportMode.SMART_MERGE, overwriteSettingsOnImport)
                }) {
                    Text("智能合并 (推荐)")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val raw = pendingImportJson!!
                    pendingImportJson = null
                    viewModel.importBackupJson(raw, BackupImportMode.REPLACE_ALL, overwriteSettingsOnImport)
                }) {
                    Text("完全覆盖")
                }
            }
        )
    }
}

@Composable
fun SettingsScreenContent(
    settings: UserSettingsState,
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onSelectStyle: (ThemeStyle) -> Unit,
    onSelectColorMode: (ColorMode) -> Unit,
    onDailyNewLimitChange: (Int) -> Unit,
    onDailyReviewLimitChange: (Int) -> Unit,
    onTtsRateChange: (Float) -> Unit,
    onEnableFuzzChange: (Boolean) -> Unit,
    onShowFsrsRatingBarChange: (Boolean) -> Unit = {},
    onAutoPlayTtsChange: (Boolean) -> Unit,
    onOpenWordbooks: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    privacyPolicy: PrivacyPolicy? = null,
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit,
    onDownloadMissingPacks: () -> Unit,
    onSyncKeyChange: (String) -> Unit,
    onGenerateSyncKey: () -> Unit,
    onSyncBidirectional: () -> Unit,
    onPullOnly: () -> Unit,
    onPushOnly: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onSaveExamGoal: (enabled: Boolean, examType: String, label: String, targetDate: String) -> Unit = { _, _, _, _ -> }
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val readingFont = LocalSinoDrillReadingFont.current
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(color = colors.background, modifier = Modifier.statusBarsPadding()) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "我的",
                            fontFamily = readingFont,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Quick Personal Center Entries
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column {
                    Surface(onClick = onOpenWordbooks, color = androidx.compose.ui.graphics.Color.Transparent) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("词书与离线包管理", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                Text("切换考纲词书、下载教材精读与扩展专项包", fontSize = 11.sp, color = colors.textMuted)
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted)
                        }
                    }
                    HorizontalDivider(color = colors.divider, modifier = Modifier.padding(horizontal = 16.dp))
                    Surface(onClick = onOpenStats, color = androidx.compose.ui.graphics.Color.Transparent) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("生词收藏与学习勋章", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                Text("查看错题本、古风印章勋章墙与易错点统计", fontSize = 11.sp, color = colors.textMuted)
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.textMuted)
                        }
                    }
                }
            }

            ThemeSwitcherCard(
                themeStyle = settings.themeStyle,
                colorMode = settings.colorMode,
                onSelectStyle = onSelectStyle,
                onSelectColorMode = onSelectColorMode
            )

            // Exam Countdown Card (UTC+8)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                var goalEnabled by remember(settings.examGoal?.enabled) {
                    mutableStateOf(settings.examGoal?.enabled ?: false)
                }
                var goalType by remember(settings.examGoal?.examType) {
                    mutableStateOf(settings.examGoal?.examType ?: "gaokao")
                }
                var goalLabel by remember(settings.examGoal?.label) {
                    mutableStateOf(settings.examGoal?.label ?: "2027 高考")
                }
                var goalDate by remember(settings.examGoal?.targetDate) {
                    mutableStateOf(settings.examGoal?.targetDate ?: "2027-06-07")
                }

                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("中高考目标倒计时", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("按北京时间计算并在首页与小组件显示", fontSize = 11.sp, color = colors.textMuted)
                        }
                        Switch(
                            checked = goalEnabled,
                            onCheckedChange = { checked ->
                                goalEnabled = checked
                                onSaveExamGoal(checked, goalType, goalLabel, goalDate)
                            },
                            colors = sinoDrillSwitchColors(colors)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple("gaokao", "2027 高考", "2027-06-07"),
                            Triple("zhongkao", "2027 中考", "2027-06-20"),
                            Triple("custom", "自定义", goalDate)
                        ).forEach { (typeKey, defaultLabel, defaultDate) ->
                            FilterChip(
                                selected = goalType == typeKey,
                                onClick = {
                                    goalType = typeKey
                                    if (typeKey != "custom") {
                                        goalLabel = defaultLabel
                                        goalDate = defaultDate
                                    }
                                },
                                label = { Text(if (typeKey == "custom") "自定义" else defaultLabel, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.primaryContainer,
                                    selectedLabelColor = colors.onPrimaryContainer
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = goalLabel,
                            onValueChange = { goalLabel = it },
                            label = { Text("考试名称", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = goalDate,
                            onValueChange = { goalDate = it },
                            label = { Text("YYYY-MM-DD", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val preview = if (ExamCountdown.isValidIsoDate(goalDate)) {
                            ExamCountdown.compute(goalDate).statusLabel
                        } else {
                            "日期格式无效"
                        }
                        Text(
                            text = if (goalEnabled) "当前预览：$preview" else "开启后将在首页与桌面小组件显示",
                            fontSize = 12.sp,
                            color = colors.secondary
                        )
                        OutlinedButton(
                            onClick = { onSaveExamGoal(goalEnabled, goalType, goalLabel, goalDate) },
                            shape = RoundedCornerShape(radii.sm)
                        ) {
                            Text("保存目标", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Study & TTS Parameters
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("学习配额与朗读参数", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)

                        val sliderColors = sinoDrillSliderColors(colors)

                    var draftDailyNew by remember(settings.dailyNewLimit) {
                        mutableFloatStateOf(settings.dailyNewLimit.toFloat())
                    }
                    var draftDailyReview by remember(settings.dailyReviewLimit) {
                        mutableFloatStateOf(settings.dailyReviewLimit.toFloat())
                    }
                    var draftTtsRate by remember(settings.ttsRate) {
                        mutableFloatStateOf(settings.ttsRate)
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("每日新学上限", fontSize = 13.sp, color = colors.textSecondary)
                            Text("${draftDailyNew.toInt()} 项", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                        }
                        Slider(
                            value = draftDailyNew,
                            onValueChange = { draftDailyNew = it },
                            onValueChangeFinished = { onDailyNewLimitChange(draftDailyNew.toInt()) },
                            valueRange = 5f..60f,
                            colors = sliderColors
                        )
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("每日复习上限", fontSize = 13.sp, color = colors.textSecondary)
                            Text("${draftDailyReview.toInt()} 项", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                        }
                        Slider(
                            value = draftDailyReview,
                            onValueChange = { draftDailyReview = it },
                            onValueChangeFinished = { onDailyReviewLimitChange(draftDailyReview.toInt()) },
                            valueRange = 20f..250f,
                            colors = sliderColors
                        )
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("朗读语速（默认 0.88x）", fontSize = 13.sp, color = colors.textSecondary)
                            Text(String.format(Locale.US, "%.2fx", draftTtsRate), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                        }
                        Slider(
                            value = draftTtsRate,
                            onValueChange = { draftTtsRate = it },
                            onValueChangeFinished = { onTtsRateChange(draftTtsRate) },
                            valueRange = 0.6f..1.3f,
                            colors = sliderColors
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("显示手动评分条", fontSize = 13.sp, color = colors.textPrimary)
                            Text("默认关闭；提交答案后自动安排复习日期并直接显示「下一题」", fontSize = 11.sp, color = colors.textMuted)
                        }
                        Switch(
                            checked = settings.showFsrsRatingBar,
                            onCheckedChange = onShowFsrsRatingBarChange,
                            colors = sinoDrillSwitchColors(colors)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("复习日期随机微调", fontSize = 13.sp, color = colors.textPrimary)
                            Text("把同天到期的复习分散到相近日期，避免单日扎堆", fontSize = 11.sp, color = colors.textMuted)
                        }
                        Switch(
                            checked = settings.enableFuzz,
                            onCheckedChange = onEnableFuzzChange,
                            colors = sinoDrillSwitchColors(colors)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("出题自动朗读原句", fontSize = 13.sp, color = colors.textPrimary)
                            Text("朗读时自动校对古今破读音", fontSize = 11.sp, color = colors.textMuted)
                        }
                        Switch(
                            checked = settings.autoPlayTts,
                            onCheckedChange = onAutoPlayTtsChange,
                            colors = sinoDrillSwitchColors(colors)
                        )
                    }
                }
            }

            // SAF Cross-Platform Backup (sinodrill-backup-v1.json)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("备份与恢复", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Text(
                        text = "导出通用备份文件，自动保留未安装教材分册的学习记录。",
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onExportBackupClick,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(radii.md)
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导出备份", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = onImportBackupClick,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(radii.md)
                        ) {
                            Icon(Icons.Outlined.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导入备份", fontSize = 13.sp)
                        }
                    }

                    if (uiState.statusMessage != null) {
                        Text(uiState.statusMessage, fontSize = 12.sp, color = colors.success)
                    }
                    if (uiState.errorMessage != null) {
                        Text(uiState.errorMessage, fontSize = 12.sp, color = colors.error)
                    }
                    if (uiState.missingPackIds.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(radii.md),
                            color = colors.warningBg
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "备份中包含本机尚未安装的教材分册：${uiState.missingPackIds.joinToString("、")}（进度已安全保存）",
                                    fontSize = 12.sp,
                                    color = colors.warning
                                )
                                Button(onClick = onDownloadMissingPacks) {
                                    Text("一键补齐下载", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Cloud Sync (EdgeOne KV/R2)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    var syncKeyDraft by remember(settings.syncKey) { mutableStateOf(settings.syncKey) }
                    var syncKeyVisible by remember { mutableStateOf(false) }
                    val validKey = CloudSyncClient.isValidSyncKey(syncKeyDraft)
                    Text("跨端同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Text(
                        text = "智能合并会按并集保留两台设备的新增内容；若另一台设备仍留有旧收藏，合并后旧收藏可能会重新出现。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = colors.textMuted
                    )
                    if (uiState.estimatedBackupBytes > 0L) {
                        val maxBytes = CloudSyncClient.SYNC_MAX_BYTES
                        val ratio = uiState.estimatedBackupBytes.toFloat() / maxBytes.toFloat()
                        val overLimit = uiState.estimatedBackupBytes > maxBytes
                        val nearLimit = ratio >= 0.75f
                        val sizeText = if (uiState.estimatedBackupBytes >= 1024L * 1024L) {
                            String.format(java.util.Locale.US, "%.2f MB", uiState.estimatedBackupBytes / (1024.0 * 1024.0))
                        } else {
                            "${maxOf(1L, uiState.estimatedBackupBytes / 1024L)} KB"
                        }
                        Surface(
                            shape = RoundedCornerShape(radii.sm),
                            color = when {
                                overLimit -> colors.errorBg
                                nearLimit -> colors.warningBg
                                else -> colors.surfaceVariant.copy(alpha = 0.65f)
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        overLimit -> "当前备份约 $sizeText，已超出云端 2 MB 上限"
                                        nearLimit -> "当前备份约 $sizeText，接近云端 2 MB 上限"
                                        else -> "当前备份约 $sizeText（云端上限 2 MB）"
                                    },
                                    fontSize = 11.sp,
                                    color = when {
                                        overLimit -> colors.error
                                        nearLimit -> colors.warning
                                        else -> colors.textSecondary
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                if (nearLimit || overLimit) {
                                    TextButton(onClick = onExportBackupClick) {
                                        Text(
                                            text = "本地备份",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (overLimit) colors.error else colors.warning
                                        )
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = syncKeyDraft,
                        onValueChange = { syncKeyDraft = it },
                        label = { Text("同步口令（网页端与手机端填写同一口令即可同步）", fontSize = 11.sp) },
                        singleLine = true,
                        visualTransformation = if (syncKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { syncKeyVisible = !syncKeyVisible }) {
                                Icon(
                                    imageVector = if (syncKeyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (syncKeyVisible) "隐藏同步口令" else "显示同步口令",
                                    tint = colors.textSecondary
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (!focusState.isFocused && syncKeyDraft != settings.syncKey) {
                                    onSyncKeyChange(syncKeyDraft.trim())
                                }
                            }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onGenerateSyncKey) {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("生成口令", fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                if (syncKeyDraft.trim() != settings.syncKey) {
                                    onSyncKeyChange(syncKeyDraft.trim())
                                }
                                onSyncBidirectional()
                            },
                            enabled = validKey && !uiState.syncBusy
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("双向同步", fontSize = 12.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (syncKeyDraft.trim() != settings.syncKey) {
                                    onSyncKeyChange(syncKeyDraft.trim())
                                }
                                onPullOnly()
                            },
                            enabled = validKey && !uiState.syncBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("仅拉取合并", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                if (syncKeyDraft.trim() != settings.syncKey) {
                                    onSyncKeyChange(syncKeyDraft.trim())
                                }
                                onPushOnly()
                            },
                            enabled = validKey && !uiState.syncBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("仅推送", fontSize = 12.sp)
                        }
                    }
                    if (uiState.syncStatus != null) {
                        Text(uiState.syncStatus, fontSize = 12.sp, color = colors.success)
                    }
                    if (uiState.syncError != null) {
                        Text(uiState.syncError, fontSize = 12.sp, color = colors.error)
                    }
                }
            }

            // App Version & Update Check
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(radii.lg),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("应用版本 v${BuildConfig.VERSION_NAME}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("版本号 ${BuildConfig.VERSION_CODE} · 离线优先 · 零广告", fontSize = 11.sp, color = colors.textMuted)
                        }
                        OutlinedButton(
                            onClick = onCheckForUpdates,
                            enabled = !uiState.updateChecking
                        ) {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (uiState.updateChecking) "检查中…" else "检查更新", fontSize = 12.sp)
                        }
                    }
                    if (uiState.updateStatus != null) {
                        Text(uiState.updateStatus, fontSize = 12.sp, color = colors.textSecondary)
                    }
                    HorizontalDivider(color = colors.divider)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showPrivacyDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("隐私协议", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { showLicenseDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("开源许可", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (showPrivacyDialog && privacyPolicy != null) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text(privacyPolicy.title, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(privacyPolicy.summary, fontSize = 13.sp, lineHeight = 19.sp)
                    privacyPolicy.sections.forEach { sec ->
                        Text(sec.heading, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        sec.paragraphs.forEach { p ->
                            Text(p, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("开源许可与致谢", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SinoDrill（文言精练）基于 GNU GPL v3.0 协议开源。", fontSize = 13.sp)
                    Text("源码地址：https://github.com/MTeaCase/SinoDrill", fontSize = 12.sp, color = colors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("关闭") }
            }
        )
    }
}
