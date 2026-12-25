package com.daymark.app.presentation.navigation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.daymark.app.core.datetime.AppClockTicker
import kotlinx.coroutines.delay
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.daymark.app.presentation.screens.addtask.AddTaskScreen
import com.daymark.app.presentation.screens.addtask.AddTaskViewModel
import com.daymark.app.presentation.screens.appearance.AppearanceSettingsScreen
import com.daymark.app.presentation.screens.archive.TaskArchiveScreen
import com.daymark.app.presentation.screens.archive.TaskArchiveViewModel
import com.daymark.app.presentation.screens.backup.DataManagementScreen
import com.daymark.app.presentation.screens.backup.DataManagementViewModel
import com.daymark.app.presentation.screens.dashboard.DashboardScreen
import com.daymark.app.presentation.screens.dashboard.DashboardViewModel
import com.daymark.app.presentation.screens.edittask.EditTaskScreen
import com.daymark.app.presentation.screens.edittask.EditTaskViewModel
import com.daymark.app.presentation.screens.notifications.NotificationSettingsScreen
import com.daymark.app.presentation.screens.notifications.NotificationSettingsViewModel
import com.daymark.app.presentation.screens.permissions.PermissionsAccessScreen
import com.daymark.app.presentation.screens.permissions.PermissionsAccessViewModel
import com.daymark.app.presentation.screens.profile.PersonalProfileScreen
import com.daymark.app.presentation.screens.profile.PersonalProfileViewModel
import com.daymark.app.presentation.screens.progress.DailyProgressScreen
import com.daymark.app.presentation.screens.progress.DailyProgressViewModel
import com.daymark.app.presentation.screens.settings.SettingsScreen
import com.daymark.app.presentation.screens.settings.SettingsViewModel
import com.daymark.app.presentation.screens.tracking.StrictTrackingScreen
import com.daymark.app.presentation.screens.tracking.StrictTrackingViewModel
import com.daymark.app.presentation.screens.upcoming.UpcomingTasksScreen
import com.daymark.app.presentation.screens.upcoming.UpcomingViewModel
import com.daymark.app.presentation.theme.AppThemeViewModel
import com.daymark.app.presentation.update.AppUpdateViewModel
import com.daymark.app.presentation.update.UpdateModalHosts

@Composable
fun DaymarkNavHostApp(
    themeViewModel: AppThemeViewModel,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in DaymarkRoute.bottomBarRoutes

    val dashboardViewModel: DashboardViewModel = hiltViewModel()
    val appUpdateViewModel: AppUpdateViewModel = hiltViewModel()
    val updateState by appUpdateViewModel.uiState.collectAsStateWithLifecycle()
    val selectedTheme by themeViewModel.themeMode.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current

    // Single shared lifecycle-aware minute ticker (active strictly while RESUMED,
    // aligned to exact wall-clock minute boundaries; zero Room writes or background work).
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val delayMs = AppClockTicker.delayUntilNextMinuteMs(dashboardViewModel.currentEpochMs())
                delay(delayMs)
                dashboardViewModel.onMinuteTick()
            }
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                dashboardViewModel.refreshTimeClassification()
                appUpdateViewModel.onAppLaunchedOrResumed()
            }
        }
        val timeChangeReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                dashboardViewModel.refreshTimeClassification()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            timeChangeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(timeChangeReceiver) }
        }
    }

    UpdateModalHosts(
        state = updateState,
        onDismissPopup = appUpdateViewModel::dismissUpdateDialog,
        onViewDetails = appUpdateViewModel::openReleaseDetails,
        onCloseDetails = appUpdateViewModel::closeReleaseDetails,
        onUpdateNow = appUpdateViewModel::startUpdateNow,
        onCancelDownload = appUpdateViewModel::cancelDownload,
        onOpenPermissionSettings = appUpdateViewModel::openInstallPermissionSettings,
    )

    var isBottomBarDocked by remember { mutableStateOf(false) }
    LaunchedEffect(currentRoute) {
        isBottomBarDocked = false
    }
    val bottomBarScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    when {
                        available.y < -6f -> isBottomBarDocked = true
                        available.y > 6f -> isBottomBarDocked = false
                    }
                }
                return Offset.Zero
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(bottomBarScrollConnection),
        bottomBar = {
            if (showBottomBar) {
                DaymarkBottomBar(
                    currentRoute = currentRoute,
                    isDocked = isBottomBarDocked,
                    onNavigate = { targetRoute ->
                        navController.navigate(targetRoute) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
        var playDashboardEntrance by androidx.compose.runtime.saveable.rememberSaveable {
            androidx.compose.runtime.mutableStateOf(true)
        }
        NavHost(
            navController = navController,
            startDestination = DaymarkRoute.Dashboard.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            enterTransition = {
                val tabDir = com.daymark.app.presentation.motion.DaymarkNavigationMotion.tabDirection(
                    fromRoute = initialState.destination.route,
                    toRoute = targetState.destination.route,
                )
                if (tabDir != 0) {
                    com.daymark.app.presentation.motion.DaymarkNavigationMotion.tabEnter(tabDir, reducedMotion)
                } else {
                    com.daymark.app.presentation.motion.DaymarkNavigationMotion.detailPushEnter(reducedMotion)
                }
            },
            exitTransition = {
                val tabDir = com.daymark.app.presentation.motion.DaymarkNavigationMotion.tabDirection(
                    fromRoute = initialState.destination.route,
                    toRoute = targetState.destination.route,
                )
                if (tabDir != 0) {
                    com.daymark.app.presentation.motion.DaymarkNavigationMotion.tabExit(tabDir, reducedMotion)
                } else {
                    com.daymark.app.presentation.motion.DaymarkNavigationMotion.detailPushExit(reducedMotion)
                }
            },
            popEnterTransition = {
                com.daymark.app.presentation.motion.DaymarkNavigationMotion.detailPopEnter(reducedMotion)
            },
            popExitTransition = {
                com.daymark.app.presentation.motion.DaymarkNavigationMotion.detailPopExit(reducedMotion)
            },
        ) {
            composable(DaymarkRoute.Dashboard.route) {
                DashboardScreen(
                    viewModel = dashboardViewModel,
                    onNavigateToUpcoming = { navController.navigate(DaymarkRoute.Upcoming.route) },
                    onNavigateToProfile = { navController.navigate(DaymarkRoute.PersonalProfile.route) },
                    onNavigateToEditTask = { taskId ->
                        navController.navigate(DaymarkRoute.EditTask.createRoute(taskId))
                    },
                    playInitialEntrance = playDashboardEntrance,
                    onInitialEntrancePlayed = { playDashboardEntrance = false },
                )
            }

            composable(DaymarkRoute.AddTask.route) {
                val addTaskViewModel: AddTaskViewModel = hiltViewModel()
                AddTaskScreen(
                    viewModel = addTaskViewModel,
                    onCancel = {
                        navController.navigate(DaymarkRoute.Dashboard.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                        }
                    },
                    onTaskSaved = {
                        navController.navigate(DaymarkRoute.Dashboard.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route = DaymarkRoute.EditTask.route,
                arguments = listOf(navArgument("taskId") { type = NavType.StringType }),
            ) {
                val editViewModel: EditTaskViewModel = hiltViewModel()
                EditTaskScreen(
                    viewModel = editViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.Upcoming.route) {
                val upcomingViewModel: UpcomingViewModel = hiltViewModel()
                UpcomingTasksScreen(
                    viewModel = upcomingViewModel,
                    onBackToToday = {
                        navController.popBackStack(
                            route = DaymarkRoute.Dashboard.route,
                            inclusive = false,
                        )
                    },
                    onEditTask = { taskId ->
                        navController.navigate(DaymarkRoute.EditTask.createRoute(taskId))
                    },
                )
            }

            composable(DaymarkRoute.Settings.route) {
                val settingsViewModel: SettingsViewModel = hiltViewModel()
                SettingsScreen(
                    viewModel = settingsViewModel,
                    updateState = updateState,
                    onCheckForUpdates = { appUpdateViewModel.checkForUpdates(isManual = true) },
                    onViewUpdateDetails = appUpdateViewModel::openReleaseDetails,
                    onOpenProfile = { navController.navigate(DaymarkRoute.PersonalProfile.route) },
                    onOpenDailyProgress = { navController.navigate(DaymarkRoute.DailyProgress.route) },
                    onOpenStrictTracking = { navController.navigate(DaymarkRoute.StrictTracking.route) },
                    onOpenTaskArchive = { navController.navigate(DaymarkRoute.TaskArchive.route) },
                    onOpenAppearance = { navController.navigate(DaymarkRoute.AppearanceSettings.route) },
                    onOpenNotifications = { navController.navigate(DaymarkRoute.NotificationSettings.route) },
                    onOpenPermissionsAccess = { navController.navigate(DaymarkRoute.PermissionsAccess.route) },
                    onOpenDataManagement = { navController.navigate(DaymarkRoute.DataManagement.route) },
                )
            }

            composable(DaymarkRoute.DailyProgress.route) {
                val progressViewModel: DailyProgressViewModel = hiltViewModel()
                DailyProgressScreen(
                    viewModel = progressViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.StrictTracking.route) {
                val trackingViewModel: StrictTrackingViewModel = hiltViewModel()
                StrictTrackingScreen(
                    viewModel = trackingViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.TaskArchive.route) {
                val archiveViewModel: TaskArchiveViewModel = hiltViewModel()
                TaskArchiveScreen(
                    viewModel = archiveViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.AppearanceSettings.route) {
                AppearanceSettingsScreen(
                    selectedTheme = selectedTheme,
                    onSelectTheme = themeViewModel::setThemeMode,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.NotificationSettings.route) {
                val notificationViewModel: NotificationSettingsViewModel = hiltViewModel()
                NotificationSettingsScreen(
                    viewModel = notificationViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.PermissionsAccess.route) {
                val permissionsViewModel: PermissionsAccessViewModel = hiltViewModel()
                PermissionsAccessScreen(
                    viewModel = permissionsViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.DataManagement.route) {
                val dataManagementViewModel: DataManagementViewModel = hiltViewModel()
                DataManagementScreen(
                    viewModel = dataManagementViewModel,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(DaymarkRoute.PersonalProfile.route) {
                val profileViewModel: PersonalProfileViewModel = hiltViewModel()
                PersonalProfileScreen(
                    viewModel = profileViewModel,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
