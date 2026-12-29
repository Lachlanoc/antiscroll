package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings

private enum class Tab(
    val route: String,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @StringRes val title: Int = label,
) {
    APPS("apps", R.string.nav_apps, R.drawable.ic_apps, title = R.string.app_name),
    SCHEDULES("schedules", R.string.nav_schedules, R.drawable.ic_schedule),
    ANTI_SCROLL("anti_scroll", R.string.nav_anti_scroll, R.drawable.ic_pause),
    STRICT("strict", R.string.nav_strict, R.drawable.ic_lock, title = R.string.title_strict_mode),
    STATS("stats", R.string.nav_stats, R.drawable.ic_stats),
}

private const val SETTINGS = "settings"
private const val SETUP = "setup"
private const val NEW_SCHEDULE = "schedule/new"
private const val SCHEDULE_ID = "id"
private const val EDIT_SCHEDULE = "schedule/edit/{$SCHEDULE_ID}"

@Composable
fun AntiScrollApp(viewModel: MainViewModel, debugSnapshots: DebugSnapshotSource) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pending by viewModel.pendingChange.collectAsStateWithLifecycle()

    Surface(Modifier.fillMaxSize()) {
        val loaded = settings
        if (loaded == null) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Surface
        }
        // While the gate covers the app, hide what is underneath from screen readers too.
        Box(if (pending != null) Modifier.clearAndSetSemantics {} else Modifier) {
            MainScaffold(viewModel, loaded, debugSnapshots)
        }
        pending?.let { change ->
            val focusManager = LocalFocusManager.current
            LaunchedEffect(change.id) { focusManager.clearFocus(force = true) }
            val phrases = stringArrayResource(R.array.friction_phrases)
            FrictionGate(
                config = change.strictMode,
                phrase = change.strictMode.customPhrase?.takeIf(String::isNotBlank)
                    ?: phrases[change.phraseSeed % phrases.size],
                reason = change.reason,
                onPassed = viewModel::confirmPendingChange,
                onCancel = viewModel::cancelPendingChange,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(viewModel: MainViewModel, settings: AntiScrollSettings, debugSnapshots: DebugSnapshotSource) {
    val navController = rememberNavController()
    val route = navController.currentBackStackEntryAsState().value?.destination?.route ?: Tab.APPS.route
    val tab = Tab.entries.firstOrNull { it.route == route }

    val snackbar = remember { SnackbarHostState() }
    val saveFailed by viewModel.saveFailed.collectAsStateWithLifecycle()
    val saveFailedMessage = stringResource(R.string.save_failed)
    LaunchedEffect(saveFailed) {
        if (saveFailed) {
            snackbar.showSnackbar(saveFailedMessage)
            viewModel.saveFailureShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            tab?.title ?: when (route) {
                                SETUP -> R.string.title_setup
                                NEW_SCHEDULE -> R.string.title_new_schedule
                                EDIT_SCHEDULE -> R.string.title_edit_schedule
                                else -> R.string.title_settings
                            },
                        ),
                    )
                },
                navigationIcon = {
                    if (tab == null) {
                        IconButton(onClick = navController::goBack) {
                            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    if (tab != null) {
                        IconButton(onClick = { navController.open(SETTINGS) }) {
                            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.title_settings))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (tab != null) {
                NavigationBar {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = item == tab,
                            onClick = { navController.openTab(item) },
                            icon = { Icon(painterResource(item.icon), contentDescription = null) },
                            label = { Text(stringResource(item.label), maxLines = 1) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            Screens(navController, viewModel, settings, debugSnapshots)
        }
    }
}

@Composable
private fun Screens(
    navController: NavHostController,
    viewModel: MainViewModel,
    settings: AntiScrollSettings,
    debugSnapshots: DebugSnapshotSource,
) {
    val status by rememberDeviceStatus()
    val rejectedChanges by viewModel.rejectedChanges.collectAsStateWithLifecycle()

    @Composable
    fun ScheduleEditor(id: String?) {
        val lastAppliedId by viewModel.lastAppliedId.collectAsStateWithLifecycle()
        ScheduleEditorScreen(
            initial = settings.schedules.firstOrNull { it.id == id },
            schedules = settings.schedules,
            lastAppliedId = lastAppliedId,
            onSave = { profile -> viewModel.change { it.withSchedule(profile) } },
            onDelete = { deletedId -> viewModel.change { it.withoutSchedule(deletedId) } },
            onClose = navController::goBack,
        )
    }

    NavHost(navController, startDestination = Tab.APPS.route) {
        composable(Tab.APPS.route) {
            DashboardScreen(
                settings = settings,
                status = status,
                nowMillisProvider = viewModel::currentTimeMillis,
                onChangeApp = { app, change -> viewModel.change { it.withApp(app, change) } },
                onPauseGlobal = viewModel::pauseGlobal,
                onResumeGlobal = viewModel::resumeGlobal,
                onPauseApp = viewModel::pauseApp,
                onResumeApp = viewModel::resumeApp,
                onChangePausePresets = { presets ->
                    viewModel.change { it.copy(pauseConfig = it.pauseConfig.copy(presetMinutes = presets)) }
                },
                onOpenSetup = { navController.open(SETUP) },
                onManageSchedules = { navController.openTab(Tab.SCHEDULES) },
            )
        }
        composable(Tab.SCHEDULES.route) {
            SchedulesScreen(
                settings = settings,
                onEdit = { navController.open(EDIT_SCHEDULE.replace("{$SCHEDULE_ID}", it)) },
                onCreate = { navController.open(NEW_SCHEDULE) },
            )
        }
        composable(NEW_SCHEDULE) { ScheduleEditor(id = null) }
        composable(EDIT_SCHEDULE) { entry -> ScheduleEditor(entry.arguments?.getString(SCHEDULE_ID)) }
        composable(Tab.ANTI_SCROLL.route) {
            AntiScrollScreen(settings, rejectedChanges, onChange = { viewModel.change(it) })
        }
        composable(Tab.STRICT.route) {
            StrictModeScreen(
                config = settings.strictMode,
                rejectedChanges = rejectedChanges,
                onChange = { change -> viewModel.change { it.copy(strictMode = change(it.strictMode)) } },
            )
        }
        composable(Tab.STATS.route) {
            val range by viewModel.statsRange.collectAsStateWithLifecycle()
            val stats by viewModel.stats.collectAsStateWithLifecycle()
            StatsScreen(range, stats, viewModel::selectStatsRange, viewModel::clearStats)
        }
        composable(SETTINGS) {
            SettingsScreen(
                debugDumpEnabled = settings.debugDumpEnabled,
                debugSnapshots = debugSnapshots,
                onChangeDebugDump = { enabled -> viewModel.change { it.copy(debugDumpEnabled = enabled) } },
                onOpenSetup = { navController.open(SETUP) },
            )
        }
        composable(SETUP) { SetupScreen(status) }
    }
}

private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/** Never removes the start screen, e.g. on a double tap. */
private fun NavHostController.goBack() {
    if (previousBackStackEntry != null) popBackStack()
}
