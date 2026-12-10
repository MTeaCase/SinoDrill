package com.sinodrill.app.ui.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.ui.components.InAppUpdateDialog
import com.sinodrill.app.ui.screens.DashboardScreen
import com.sinodrill.app.ui.screens.EntryDetailScreen
import com.sinodrill.app.ui.screens.LexiconScreen
import com.sinodrill.app.ui.screens.PassageReaderScreen
import com.sinodrill.app.ui.screens.PassagesScreen
import com.sinodrill.app.ui.screens.SettingsScreen
import com.sinodrill.app.ui.screens.StatsScreen
import com.sinodrill.app.ui.screens.StudyScreen
import com.sinodrill.app.ui.screens.WordbooksScreen
import com.sinodrill.app.ui.viewmodel.BootstrapState
import com.sinodrill.app.ui.viewmodel.MainViewModel

private data class TopLevelTab(
    val route: SinoDrillRoute,
    val label: String,
    val icon: ImageVector
)

private val TOP_TABS = listOf(
    TopLevelTab(SinoDrillRoute.Dashboard, "刷题", Icons.AutoMirrored.Outlined.MenuBook),
    TopLevelTab(SinoDrillRoute.Lexicon, "字源", Icons.Outlined.AccountTree),
    TopLevelTab(SinoDrillRoute.Passages, "课文", Icons.Outlined.Description),
    TopLevelTab(SinoDrillRoute.Wordbooks, "词书", Icons.AutoMirrored.Outlined.LibraryBooks),
    TopLevelTab(SinoDrillRoute.Stats, "统计", Icons.Outlined.BarChart)
)

@Composable
fun SinoDrillAppRoot(
    bootstrapState: BootstrapState,
    mainViewModel: MainViewModel
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val context = LocalContext.current
    val startupUpdateState by mainViewModel.updateSession.dialogState.collectAsStateWithLifecycle()

    when (bootstrapState) {
        is BootstrapState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(radii.lg),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.error)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "离线数据包加载失败",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.error
                        )
                        Text(
                            text = bootstrapState.message,
                            fontSize = 14.sp,
                            color = colors.textSecondary
                        )
                        Button(onClick = { mainViewModel.retrySeed() }) {
                            Text("重试加载")
                        }
                    }
                }
            }
        }
        is BootstrapState.Loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(radii.md),
                        color = colors.primary
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "文",
                                fontFamily = FontFamily.Serif,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.onPrimary
                            )
                        }
                    }
                    Text(
                        text = "正在初始化 SinoDrill 离线词库…",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = colors.primary,
                        strokeWidth = 2.5.dp
                    )
                    val prog = bootstrapState.progress
                    Text(
                        text = if (prog != null) {
                            "加载与校验中 (${prog.completedShards}/${prog.totalShards}) ${prog.currentFile.orEmpty()}"
                        } else {
                            "正在装载 core-exam-v1 核心考纲包…"
                        },
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                }
            }
        }
        BootstrapState.Ready -> {
            val navController = rememberNavController()
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = navBackStackEntry?.destination

            val showBottomBar = TOP_TABS.any { tab ->
                when (tab.route) {
                    SinoDrillRoute.Dashboard -> currentDestination?.hasRoute<SinoDrillRoute.Dashboard>() == true
                    SinoDrillRoute.Lexicon -> currentDestination?.hasRoute<SinoDrillRoute.Lexicon>() == true
                    SinoDrillRoute.Passages -> currentDestination?.hasRoute<SinoDrillRoute.Passages>() == true
                    SinoDrillRoute.Wordbooks -> currentDestination?.hasRoute<SinoDrillRoute.Wordbooks>() == true
                    SinoDrillRoute.Stats -> currentDestination?.hasRoute<SinoDrillRoute.Stats>() == true
                    else -> false
                }
            }

            Scaffold(
                containerColor = colors.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showBottomBar) {
                        NavigationBar(
                            containerColor = colors.surface,
                            tonalElevation = 0.dp,
                            modifier = Modifier.navigationBarsPadding()
                        ) {
                            TOP_TABS.forEach { tab ->
                                val selected = when (tab.route) {
                                    SinoDrillRoute.Dashboard -> currentDestination?.hasRoute<SinoDrillRoute.Dashboard>() == true
                                    SinoDrillRoute.Lexicon -> currentDestination?.hasRoute<SinoDrillRoute.Lexicon>() == true
                                    SinoDrillRoute.Passages -> currentDestination?.hasRoute<SinoDrillRoute.Passages>() == true
                                    SinoDrillRoute.Wordbooks -> currentDestination?.hasRoute<SinoDrillRoute.Wordbooks>() == true
                                    SinoDrillRoute.Stats -> currentDestination?.hasRoute<SinoDrillRoute.Stats>() == true
                                    else -> false
                                }
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, fontSize = 11.sp) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.primary,
                                        selectedTextColor = colors.primary,
                                        indicatorColor = colors.primaryContainer,
                                        unselectedIconColor = colors.textSecondary,
                                        unselectedTextColor = colors.textSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = SinoDrillRoute.Dashboard,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable<SinoDrillRoute.Dashboard> {
                        DashboardScreen(
                            onStartStudy = { mode, wbId ->
                                navController.navigate(SinoDrillRoute.Study(mode = mode, wordbookId = wbId))
                            },
                            onOpenLexicon = { navController.navigate(SinoDrillRoute.Lexicon) },
                            onOpenPassages = { navController.navigate(SinoDrillRoute.Passages) },
                            onOpenWordbooks = { navController.navigate(SinoDrillRoute.Wordbooks) },
                            onOpenSettings = { navController.navigate(SinoDrillRoute.Settings) }
                        )
                    }
                    composable<SinoDrillRoute.Study> {
                        StudyScreen(
                            onBack = { navController.popBackStack() },
                            onOpenEntryDetail = { entryId, senseId ->
                                navController.navigate(SinoDrillRoute.EntryDetail(entryId, senseId))
                            }
                        )
                    }
                    composable<SinoDrillRoute.Lexicon> {
                        LexiconScreen(
                            onOpenEntry = { entryId ->
                                navController.navigate(SinoDrillRoute.EntryDetail(entryId, null))
                            }
                        )
                    }
                    composable<SinoDrillRoute.EntryDetail> {
                        EntryDetailScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable<SinoDrillRoute.Passages> {
                        PassagesScreen(
                            onOpenPassage = { passageId ->
                                navController.navigate(SinoDrillRoute.PassageReader(passageId))
                            },
                            onOpenWordbooks = { navController.navigate(SinoDrillRoute.Wordbooks) }
                        )
                    }
                    composable<SinoDrillRoute.PassageReader> {
                        PassageReaderScreen(
                            onBack = { navController.popBackStack() },
                            onOpenEntryDetail = { entryId, senseId ->
                                navController.navigate(SinoDrillRoute.EntryDetail(entryId, senseId))
                            }
                        )
                    }
                    composable<SinoDrillRoute.Wordbooks> {
                        WordbooksScreen(
                            onStartStudy = { wbId ->
                                navController.navigate(SinoDrillRoute.Study(mode = "mixed", wordbookId = wbId))
                            }
                        )
                    }
                    composable<SinoDrillRoute.Stats> {
                        StatsScreen(
                            onOpenSettings = { navController.navigate(SinoDrillRoute.Settings) },
                            onOpenEntry = { entryId ->
                                navController.navigate(SinoDrillRoute.EntryDetail(entryId, null))
                            },
                            onOpenPassage = { passageId ->
                                navController.navigate(SinoDrillRoute.PassageReader(passageId))
                            }
                        )
                    }
                    composable<SinoDrillRoute.Settings> {
                        SettingsScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }

            val updateState = startupUpdateState
            if (updateState != null) {
                InAppUpdateDialog(
                    state = updateState,
                    canInstallPackages = { mainViewModel.appUpdateChecker.canRequestPackageInstalls() },
                    onStartDownloadOrInstall = {
                        mainViewModel.updateSession.startDownloadOrInstall { intent ->
                            context.startActivity(intent)
                        }
                    },
                    onResumeAfterPermissionCheck = {
                        mainViewModel.updateSession.resumeInstallIfPermitted { intent ->
                            context.startActivity(intent)
                        }
                    },
                    onOpenReleasePage = { url ->
                        mainViewModel.updateSession.openReleasePage(url) { intent ->
                            context.startActivity(intent)
                        }
                    },
                    onDismiss = { mainViewModel.updateSession.dismiss() }
                )
            }
        }
    }
}
