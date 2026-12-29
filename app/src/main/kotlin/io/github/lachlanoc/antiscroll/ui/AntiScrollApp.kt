package io.github.lachlanoc.antiscroll.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings

/** [route] is also what the tab opens: a page, or a graph of pages. */
private enum class Tab(val route: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME("home", R.string.nav_home, R.drawable.ic_home),
    STATS("stats", R.string.nav_stats, R.drawable.ic_stats),
    SETTINGS("settings", R.string.title_settings, R.drawable.ic_settings),
}

/** The list of sections. In two panes that list is always visible, so this shows the first section. */
private const val SETTINGS_HOME = "settings/home"
private const val NEW_SCHEDULE = "settings/schedule/new"
private const val SCHEDULE_ID = "id"
private const val EDIT_SCHEDULE = "settings/schedule/edit/{$SCHEDULE_ID}"
private val DEFAULT_SECTION = SettingsSection.entries.first()

private fun tabOf(route: String): Tab = Tab.entries.first { route.substringBefore('/') == it.route }

private fun sectionOf(route: String): SettingsSection? = when (route) {
    NEW_SCHEDULE, EDIT_SCHEDULE -> SettingsSection.SCHEDULES
    else -> SettingsSection.entries.firstOrNull { it.route == route }
}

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

@Composable
private fun MainScaffold(viewModel: MainViewModel, settings: AntiScrollSettings, debugSnapshots: DebugSnapshotSource) {
    val navController = rememberNavController()
    val route = navController.currentBackStackEntryAsState().value?.destination?.route ?: Tab.HOME.route
    val tab = tabOf(route)
    val section = sectionOf(route)
    val layout = rememberWindowLayout()
    val status by rememberDeviceStatus()
    val appIcons by rememberAppIcons()

    val snackbar = remember { SnackbarHostState() }
    val saveFailed by viewModel.saveFailed.collectAsStateWithLifecycle()
    val saveFailedMessage = stringResource(R.string.save_failed)
    LaunchedEffect(saveFailed) {
        if (saveFailed) {
            snackbar.showSnackbar(saveFailedMessage)
            viewModel.saveFailureShown()
        }
    }

    // On top of its list, a page needs a way back. Beside its list, only pages opened from it do.
    val isTopLevel = route == Tab.HOME.route || route == Tab.STATS.route || route == SETTINGS_HOME
    val showBack = if (layout.hasTwoPanes) !isTopLevel && section?.route != route else !isTopLevel
    val title = when {
        route == NEW_SCHEDULE -> R.string.title_new_schedule
        route == EDIT_SCHEDULE -> R.string.title_edit_schedule
        section != null -> section.title
        route == SETTINGS_HOME && layout.hasTwoPanes -> DEFAULT_SECTION.title
        tab == Tab.HOME -> R.string.app_name
        else -> tab.label
    }

    CompositionLocalProvider(LocalAppIcons provides appIcons) {
        Row {
            if (layout.useRail) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Tab.entries.forEach { item ->
                        NavigationRailItem(
                            selected = item == tab,
                            onClick = { navController.openTab(item, reselected = item == tab) },
                            icon = { Icon(painterResource(item.icon), contentDescription = null) },
                            label = { TabLabel(item, maxFontScale = 1.3f) },
                        )
                    }
                }
            }
            Row(
                Modifier.weight(1f).then(
                    // The rail already keeps clear of the system bars and cutouts on its side.
                    if (layout.useRail) {
                        Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                    } else {
                        Modifier
                    },
                ),
            ) {
                if (layout.listPaneWidth != null && tab == Tab.SETTINGS) {
                    ListPane(stringResource(R.string.title_settings), layout, Modifier.width(layout.listPaneWidth)) {
                        SettingsScreen(
                            settings = settings,
                            status = status,
                            selected = section ?: DEFAULT_SECTION,
                            onOpen = navController::openSectionBesideList,
                        )
                    }
                    Spacer(Modifier.width(layout.paneGap))
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    topBar = {
                        PageTopBar(stringResource(title), layout, onBack = navController::goBack.takeIf { showBack })
                    },
                    bottomBar = {
                        if (!layout.useRail && isTopLevel) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                                Tab.entries.forEach { item ->
                                    NavigationBarItem(
                                        selected = item == tab,
                                        onClick = { navController.openTab(item, reselected = item == tab) },
                                        icon = { Icon(painterResource(item.icon), contentDescription = null) },
                                        label = { TabLabel(item, maxFontScale = 1.6f) },
                                    )
                                }
                            }
                        }
                    },
                    snackbarHost = { SnackbarHost(snackbar) },
                ) { padding ->
                    Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
                        Screens(navController, viewModel, settings, status, layout, debugSnapshots)
                    }
                }
            }
        }
    }
}

@Composable
private fun TabLabel(tab: Tab, maxFontScale: Float) =
    LimitedFontScale(maxFontScale) { Text(stringResource(tab.label), maxLines = 1) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageTopBar(
    title: String,
    layout: WindowLayout,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    onBack: (() -> Unit)? = null,
) = TopAppBar(
    title = { LimitedFontScale(1.3f) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    navigationIcon = {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
            }
        }
    },
    expandedHeight = if (layout.isShort) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
    windowInsets = windowInsets,
)

/** The list half of two panes. */
@Composable
private fun ListPane(title: String, layout: WindowLayout, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxHeight()) {
        PageTopBar(title, layout, windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))) { content() }
    }
}

@Composable
private fun Screens(
    navController: NavHostController,
    viewModel: MainViewModel,
    settings: AntiScrollSettings,
    status: DeviceStatus,
    layout: WindowLayout,
    debugSnapshots: DebugSnapshotSource,
) {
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

    @Composable
    fun Section(section: SettingsSection) = when (section) {
        SettingsSection.SCHEDULES -> SchedulesScreen(
            settings = settings,
            onEdit = { navController.open(EDIT_SCHEDULE.replace("{$SCHEDULE_ID}", it)) },
            onCreate = { navController.open(NEW_SCHEDULE) },
        )
        SettingsSection.ANTI_SCROLL -> AntiScrollScreen(settings, rejectedChanges, onChange = { viewModel.change(it) })
        SettingsSection.STRICT_MODE -> StrictModeScreen(
            config = settings.strictMode,
            rejectedChanges = rejectedChanges,
            onChange = { change -> viewModel.change { it.copy(strictMode = change(it.strictMode)) } },
        )
        SettingsSection.SETUP -> SetupScreen(status)
        SettingsSection.ABOUT -> AboutScreen(
            debugDumpEnabled = settings.debugDumpEnabled,
            debugSnapshots = debugSnapshots,
            onChangeDebugDump = { enabled -> viewModel.change { it.copy(debugDumpEnabled = enabled) } },
        )
    }

    NavHost(
        navController,
        startDestination = Tab.HOME.route,
        enterTransition = { fadeIn(tween(durationMillis = 180, delayMillis = 60)) },
        exitTransition = { fadeOut(tween(durationMillis = 60)) },
    ) {
        composable(Tab.HOME.route) {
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
                onOpenSetup = { navController.open(SettingsSection.SETUP.route) },
                onManageSchedules = { navController.open(SettingsSection.SCHEDULES.route) },
            )
        }
        composable(Tab.STATS.route) {
            val range by viewModel.statsRange.collectAsStateWithLifecycle()
            val stats by viewModel.stats.collectAsStateWithLifecycle()
            StatsScreen(range, stats, viewModel::selectStatsRange, viewModel::clearStats)
        }
        navigation(startDestination = SETTINGS_HOME, route = Tab.SETTINGS.route) {
            composable(SETTINGS_HOME) {
                if (layout.hasTwoPanes) {
                    Section(DEFAULT_SECTION)
                } else {
                    SettingsScreen(settings, status, selected = null, onOpen = { navController.open(it.route) })
                }
            }
            SettingsSection.entries.forEach { section ->
                composable(section.route) {
                    // Beside its list a section is not a step further in, so Back leaves Settings.
                    BackHandler(enabled = layout.hasTwoPanes) {
                        navController.popBackStack(Tab.SETTINGS.route, inclusive = true)
                    }
                    Section(section)
                }
            }
            composable(NEW_SCHEDULE) { ScheduleEditor(id = null) }
            composable(EDIT_SCHEDULE) { entry -> ScheduleEditor(entry.arguments?.getString(SCHEDULE_ID)) }
        }
    }
}

private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

/** Replaces the open section, so that sections do not pile up on the back stack. */
private fun NavHostController.openSectionBesideList(section: SettingsSection) {
    // Keep the list underneath, for when the window becomes too narrow for both. It is missing if
    // Settings was entered through a link on Home.
    val listIsOpen = try {
        getBackStackEntry(SETTINGS_HOME)
        true
    } catch (_: IllegalArgumentException) {
        false
    }
    navigate(section.route) {
        popUpTo(if (listIsOpen) SETTINGS_HOME else Tab.SETTINGS.route)
        launchSingleTop = true
    }
}

/** Restores the page last open in that tab. Tapping the current tab returns to its first page. */
private fun NavHostController.openTab(tab: Tab, reselected: Boolean) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = !reselected }
    launchSingleTop = true
    restoreState = !reselected
}

/** Never removes the start screen, e.g. on a double tap. */
private fun NavHostController.goBack() {
    if (previousBackStackEntry != null) popBackStack()
}
