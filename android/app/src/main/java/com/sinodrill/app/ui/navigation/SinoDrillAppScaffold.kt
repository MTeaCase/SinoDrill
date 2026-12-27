package com.sinodrill.app.ui.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii
import com.sinodrill.app.core.theme.LocalSinoDrillReadingFont
import com.sinodrill.app.core.theme.SinoDrillMotion
import com.sinodrill.app.core.theme.paperGrainOverlay
import com.sinodrill.app.ui.components.InAppUpdateDialog
import com.sinodrill.app.ui.components.PrivacyConsentDialog
import com.sinodrill.app.ui.components.rememberReducedMotion
import com.sinodrill.app.ui.screens.DashboardScreen
import com.sinodrill.app.ui.screens.EntryDetailScreen
import com.sinodrill.app.ui.screens.LearnScreen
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
    TopLevelTab(SinoDrillRoute.Dashboard, "练习", Icons.Outlined.EditNote),
    TopLevelTab(SinoDrillRoute.Learn, "学习", Icons.AutoMirrored.Outlined.MenuBook),
    TopLevelTab(SinoDrillRoute.Lexicon, "词典", Icons.Outlined.Search),
    TopLevelTab(SinoDrillRoute.Stats, "统计", Icons.Outlined.BarChart),
    TopLevelTab(SinoDrillRoute.Settings, "我的", Icons.Outlined.Person)
)

@Composable
fun SinoDrillAppRoot(
    bootstrapState: BootstrapState,
    mainViewModel: MainViewModel,
    pendingWidgetNav: PendingWidgetNav? = null,
    onConsumeWidgetNav: () -> Unit = {},
    onDeclinePrivacyAndExit: () -> Unit = {}
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val context = LocalContext.current
    val startupUpdateState by mainViewModel.updateSession.dialogState.collectAsStateWithLifecycle()
    val settings by mainViewModel.settings.collectAsStateWithLifecycle()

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
                                fontFamily = com.sinodrill.app.core.theme.LocalSinoDrillReadingFont.current,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.onPrimary
                            )
                        }
                    }
                    Text(
                        text = "正在准备离线词库…",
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
                            "正在装载 (${prog.completedShards}/${prog.totalShards})"
                        } else {
                            "正在装载基础考纲词库…"
                        },
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                }
            }
        }
        BootstrapState.Ready -> {
            val loadedSettings = settings
            if (loadedSettings == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.background),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = colors.primary,
                        strokeWidth = 2.5.dp
                    )
                }
            } else if (loadedSettings.privacyAcceptedVersion < mainViewModel.privacyPolicy.policyVersion) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.background)
                        .paperGrainOverlay(),
                    contentAlignment = Alignment.Center
                ) {
                    PrivacyConsentDialog(
                        policy = mainViewModel.privacyPolicy,
                        onAccept = { mainViewModel.acceptPrivacyPolicy() },
                        onDeclineAndExit = onDeclinePrivacyAndExit
                    )
                }
            } else {
                SinoDrillMainNavContent(
                    pendingWidgetNav = pendingWidgetNav,
                    onConsumeWidgetNav = onConsumeWidgetNav
                )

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
}

sealed interface PendingWidgetNav {
    data class Entry(val entryId: String) : PendingWidgetNav
    data class Study(val mode: String = "mixed") : PendingWidgetNav
}

@Composable
fun SinoDrillMainNavContent(
    pendingWidgetNav: PendingWidgetNav? = null,
    onConsumeWidgetNav: () -> Unit = {},
    dashboardSlot: @Composable (
        onStartStudy: (mode: String, wordbookId: String?, includeMixedModules: Boolean) -> Unit,
        onOpenWordbooks: () -> Unit,
        onOpenProfile: () -> Unit
    ) -> Unit = { onStartStudy, onOpenWordbooks, onOpenProfile ->
        DashboardScreen(onStartStudy, onOpenWordbooks, onOpenProfile)
    },
    learnSlot: @Composable (
        onOpenPassage: (passageId: String) -> Unit,
        onOpenWordbooks: () -> Unit,
        onStartWarmup: (mode: String, targetIds: List<String>) -> Unit
    ) -> Unit = { onOpenPassage, onOpenWordbooks, onStartWarmup ->
        LearnScreen(onOpenPassage, onOpenWordbooks, onStartWarmup)
    },
    studySlot: @Composable (
        onBack: () -> Unit,
        onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit
    ) -> Unit = { onBack, onOpenEntryDetail ->
        StudyScreen(onBack, onOpenEntryDetail)
    },
    lexiconSlot: @Composable (onOpenEntry: (entryId: String) -> Unit) -> Unit = { onOpenEntry ->
        LexiconScreen(onOpenEntry)
    },
    entryDetailSlot: @Composable (onBack: () -> Unit) -> Unit = { onBack ->
        EntryDetailScreen(onBack)
    },
    passagesSlot: @Composable (
        onOpenPassage: (passageId: String) -> Unit,
        onOpenWordbooks: () -> Unit
    ) -> Unit = { onOpenPassage, onOpenWordbooks ->
        PassagesScreen(onOpenPassage, onOpenWordbooks)
    },
    passageReaderSlot: @Composable (
        onBack: () -> Unit,
        onOpenEntryDetail: (entryId: String, senseId: String?) -> Unit
    ) -> Unit = { onBack, onOpenEntryDetail ->
        PassageReaderScreen(onBack, onOpenEntryDetail)
    },
    wordbooksSlot: @Composable (onStartStudy: (wordbookId: String) -> Unit) -> Unit = { onStartStudy ->
        WordbooksScreen(onStartStudy)
    },
    statsSlot: @Composable (
        onOpenSettings: () -> Unit,
        onOpenEntry: (entryId: String) -> Unit,
        onOpenPassage: (passageId: String) -> Unit,
        onStartRetest: (modeFilter: String) -> Unit,
        onStartBookmarkDrill: () -> Unit
    ) -> Unit = { onOpenSettings, onOpenEntry, onOpenPassage, onStartRetest, onStartBookmarkDrill ->
        StatsScreen(onOpenSettings, onOpenEntry, onOpenPassage, onStartRetest, onStartBookmarkDrill)
    },
    settingsSlot: @Composable (
        onBack: () -> Unit,
        onOpenWordbooks: () -> Unit,
        onOpenStats: () -> Unit
    ) -> Unit = { onBack, onOpenWordbooks, onOpenStats ->
        SettingsScreen(
            onBack = onBack,
            onOpenWordbooks = onOpenWordbooks,
            onOpenStats = onOpenStats
        )
    }
) {
    val colors = LocalSinoDrillColors.current
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    LaunchedEffect(pendingWidgetNav) {
        when (val nav = pendingWidgetNav) {
            is PendingWidgetNav.Entry -> {
                navController.navigate(SinoDrillRoute.EntryDetail(nav.entryId, null))
                onConsumeWidgetNav()
            }
            is PendingWidgetNav.Study -> {
                navController.navigate(SinoDrillRoute.Study(mode = nav.mode))
                onConsumeWidgetNav()
            }
            null -> Unit
        }
    }

    val showBottomBar = TOP_TABS.any { tab ->
        when (tab.route) {
            SinoDrillRoute.Dashboard -> currentDestination?.hasRoute<SinoDrillRoute.Dashboard>() == true
            SinoDrillRoute.Learn -> currentDestination?.hasRoute<SinoDrillRoute.Learn>() == true
            SinoDrillRoute.Lexicon -> currentDestination?.hasRoute<SinoDrillRoute.Lexicon>() == true
            SinoDrillRoute.Stats -> currentDestination?.hasRoute<SinoDrillRoute.Stats>() == true
            SinoDrillRoute.Settings -> currentDestination?.hasRoute<SinoDrillRoute.Settings>() == true
            else -> false
        }
    }

    Scaffold(
        modifier = Modifier.paperGrainOverlay(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = colors.divider)
                    NavigationBar(
                        containerColor = colors.surface,
                        tonalElevation = 0.dp
                    ) {
                        TOP_TABS.forEach { tab ->
                            val selected = when (tab.route) {
                                SinoDrillRoute.Dashboard -> currentDestination?.hasRoute<SinoDrillRoute.Dashboard>() == true
                                SinoDrillRoute.Learn -> currentDestination?.hasRoute<SinoDrillRoute.Learn>() == true
                                SinoDrillRoute.Lexicon -> currentDestination?.hasRoute<SinoDrillRoute.Lexicon>() == true
                                SinoDrillRoute.Stats -> currentDestination?.hasRoute<SinoDrillRoute.Stats>() == true
                                SinoDrillRoute.Settings -> currentDestination?.hasRoute<SinoDrillRoute.Settings>() == true
                                else -> false
                            }
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected && !reducedMotion) 1.08f else 1f,
                                animationSpec = if (reducedMotion) {
                                    tween(0)
                                } else {
                                    spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                },
                                label = "nav_icon_scale"
                            )
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        navigateToTopLevel(navController, tab.route)
                                    }
                                },
                                alwaysShowLabel = true,
                                modifier = Modifier.testTag("nav_tab_${tab.label}"),
                                icon = {
                                    Icon(
                                        tab.icon,
                                        contentDescription = tab.label,
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                    )
                                },
                                label = { Text(tab.label, fontSize = 11.sp, maxLines = 1) },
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
        }
    ) { innerPadding ->
        val tabEnter = if (reducedMotion) {
            fadeIn(tween(0))
        } else {
            fadeIn(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))
        }
        val tabExit = if (reducedMotion) {
            fadeOut(tween(0))
        } else {
            fadeOut(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))
        }
        val pushEnter = if (reducedMotion) {
            fadeIn(tween(0))
        } else {
            slideInHorizontally(tween(SinoDrillMotion.NORMAL_MS, easing = SinoDrillMotion.EasingStandard)) { it / 10 } +
                fadeIn(tween(SinoDrillMotion.NORMAL_MS, easing = SinoDrillMotion.EasingStandard))
        }
        val pushExit = if (reducedMotion) {
            fadeOut(tween(0))
        } else {
            fadeOut(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))
        }
        val popEnter = if (reducedMotion) {
            fadeIn(tween(0))
        } else {
            fadeIn(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))
        }
        val popExit = if (reducedMotion) {
            fadeOut(tween(0))
        } else {
            slideOutHorizontally(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard)) { it / 10 } +
                fadeOut(tween(SinoDrillMotion.FAST_MS, easing = SinoDrillMotion.EasingStandard))
        }
        NavHost(
            navController = navController,
            startDestination = SinoDrillRoute.Dashboard,
            enterTransition = { tabEnter },
            exitTransition = { tabExit },
            popEnterTransition = { tabEnter },
            popExitTransition = { tabExit },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable<SinoDrillRoute.Dashboard> {
                dashboardSlot(
                    { mode, wbId, includeMixed ->
                        if (mode == "mistakes") {
                            navController.navigate(SinoDrillRoute.Study(mode = "mixed", wordbookId = wbId, queueSource = "mistakes"))
                        } else {
                            navController.navigate(
                                SinoDrillRoute.Study(
                                    mode = mode,
                                    wordbookId = wbId,
                                    includeMixedModules = includeMixed
                                )
                            )
                        }
                    },
                    { navController.navigate(SinoDrillRoute.Wordbooks) },
                    { navigateToTopLevel(navController, SinoDrillRoute.Settings) }
                )
            }
            composable<SinoDrillRoute.Learn> {
                learnSlot(
                    { passageId -> navController.navigate(SinoDrillRoute.PassageReader(passageId)) },
                    { navController.navigate(SinoDrillRoute.Wordbooks) },
                    { mode, ids ->
                        navController.navigate(
                            SinoDrillRoute.Study(
                                mode = mode,
                                queueSource = "warmup",
                                warmupTargetIds = ids.joinToString(",")
                            )
                        )
                    }
                )
            }
            composable<SinoDrillRoute.Study>(
                enterTransition = { pushEnter },
                exitTransition = { pushExit },
                popEnterTransition = { popEnter },
                popExitTransition = { popExit }
            ) {
                studySlot(
                    { navController.popBackStack() },
                    { entryId, senseId -> navController.navigate(SinoDrillRoute.EntryDetail(entryId, senseId)) }
                )
            }
            composable<SinoDrillRoute.Lexicon> {
                lexiconSlot { entryId ->
                    navController.navigate(SinoDrillRoute.EntryDetail(entryId, null))
                }
            }
            composable<SinoDrillRoute.EntryDetail>(
                enterTransition = { pushEnter },
                exitTransition = { pushExit },
                popEnterTransition = { popEnter },
                popExitTransition = { popExit }
            ) {
                entryDetailSlot { navController.popBackStack() }
            }
            composable<SinoDrillRoute.Passages> {
                passagesSlot(
                    { passageId -> navController.navigate(SinoDrillRoute.PassageReader(passageId)) },
                    { navController.navigate(SinoDrillRoute.Wordbooks) }
                )
            }
            composable<SinoDrillRoute.PassageReader>(
                enterTransition = { pushEnter },
                exitTransition = { pushExit },
                popEnterTransition = { popEnter },
                popExitTransition = { popExit }
            ) {
                passageReaderSlot(
                    { navController.popBackStack() },
                    { entryId, senseId -> navController.navigate(SinoDrillRoute.EntryDetail(entryId, senseId)) }
                )
            }
            composable<SinoDrillRoute.Wordbooks>(
                enterTransition = { pushEnter },
                exitTransition = { pushExit },
                popEnterTransition = { popEnter },
                popExitTransition = { popExit }
            ) {
                wordbooksSlot { wbId ->
                    navController.navigate(SinoDrillRoute.Study(mode = "mixed", wordbookId = wbId))
                }
            }
            composable<SinoDrillRoute.Stats> {
                statsSlot(
                    { navigateToTopLevel(navController, SinoDrillRoute.Settings) },
                    { entryId -> navController.navigate(SinoDrillRoute.EntryDetail(entryId, null)) },
                    { passageId -> navController.navigate(SinoDrillRoute.PassageReader(passageId)) },
                    { modeFilter ->
                        navController.navigate(
                            SinoDrillRoute.Study(
                                mode = "mixed",
                                queueSource = "mistakes",
                                mistakeModeFilter = modeFilter
                            )
                        )
                    },
                    {
                        navController.navigate(
                            SinoDrillRoute.Study(
                                mode = "mixed",
                                queueSource = "bookmarks"
                            )
                        )
                    }
                )
            }
            composable<SinoDrillRoute.Settings> {
                settingsSlot(
                    { navigateToTopLevel(navController, SinoDrillRoute.Dashboard) },
                    { navController.navigate(SinoDrillRoute.Wordbooks) },
                    { navigateToTopLevel(navController, SinoDrillRoute.Stats) }
                )
            }
        }
    }
}

private fun navigateToTopLevel(
    navController: NavHostController,
    route: SinoDrillRoute
) {
    val startDestId = navController.graph.findStartDestination().id
    val builder: NavOptionsBuilder.() -> Unit = {
        popUpTo(startDestId) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
    when (route) {
        SinoDrillRoute.Dashboard -> navController.navigate(SinoDrillRoute.Dashboard, builder)
        SinoDrillRoute.Learn -> navController.navigate(SinoDrillRoute.Learn, builder)
        SinoDrillRoute.Lexicon -> navController.navigate(SinoDrillRoute.Lexicon, builder)
        SinoDrillRoute.Stats -> navController.navigate(SinoDrillRoute.Stats, builder)
        SinoDrillRoute.Settings -> navController.navigate(SinoDrillRoute.Settings, builder)
        else -> Unit
    }
}
