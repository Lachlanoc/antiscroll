package io.github.lachlanoc.antiscroll.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import io.github.lachlanoc.antiscroll.DebugSnapshotSource
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.TargetApp

/** [route] is also what the tab opens: a page, or a graph of pages. */
private enum class Tab(val route: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME("home", R.string.nav_home, R.drawable.ic_home),
    STATS("stats", R.string.nav_stats, R.drawable.ic_stats),
    SETTINGS("settings", R.string.title_settings, R.drawable.ic_settings),
}

private const val APP = "app"
private const val APP_PAGE = "home/app/{$APP}"

/** The list of sections. In two panes that list is always visible, so this shows the first section. */
private const val SETTINGS_HOME = "settings/home"
private const val NEW_SCHEDULE = "settings/schedule/new"
private const val SCHEDULE_ID = "id"
private const val EDIT_SCHEDULE = "settings/schedule/edit/{$SCHEDULE_ID}"
private val DEFAULT_SECTION = SettingsSection.entries.first()

private fun appOf(entry: NavBackStackEntry?): TargetApp? =
    entry?.takeIf { it.destination.route == APP_PAGE }?.arguments?.getString(APP)?.let(TargetApp::valueOf)

private fun tabOf(route: String): Tab = Tab.entries.first { route.substringBefore('/') == it.route }

private fun isTopLevel(route: String?) = route == Tab.HOME.route || route == Tab.STATS.route || route == SETTINGS_HOME

private fun sectionOf(route: String): SettingsSection? = when (route) {
    NEW_SCHEDULE, EDIT_SCHEDULE -> SettingsSection.SCHEDULES
    else -> SettingsSection.entries.firstOrNull { it.route == route }
}

/** [welcomeNewUsers] is only turned off by tests that start with nothing set up. */
@Composable
fun AntiScrollApp(viewModel: MainViewModel, debugSnapshots: DebugSnapshotSource, welcomeNewUsers: Boolean = true) {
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
            val status by rememberDeviceStatus()
            val appIcons by rememberAppIcons()
            // Decided once: turning on an app is part of the welcome, not the end of it.
            var isWelcoming by rememberSaveable { mutableStateOf(welcomeNewUsers && needsWelcome(loaded, status)) }
            CompositionLocalProvider(LocalAppIcons provides appIcons) {
                if (isWelcoming) {
                    WelcomeFlow(
                        settings = loaded,
                        status = status,
                        onSetEnabled = { app, on -> viewModel.change { it.withApp(app) { config -> config.copy(enabled = on) } } },
                        onDone = { isWelcoming = false },
                    )
                } else {
                    MainScaffold(viewModel, loaded, status, debugSnapshots)
                }
            }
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
private fun MainScaffold(
    viewModel: MainViewModel,
    settings: AntiScrollSettings,
    status: DeviceStatus,
    debugSnapshots: DebugSnapshotSource,
) {
    val navController = rememberNavController()
    val entry = navController.currentBackStackEntryAsState().value
    val route = entry?.destination?.route ?: Tab.HOME.route
    val tab = tabOf(route)
    val section = sectionOf(route)
    val layout = rememberWindowLayout()
    // The app shown beside the list until one is chosen. Fixed, so that switching apps on or off
    // does not change what is open.
    val defaultApp = rememberSaveable {
        TargetApp.entries.firstOrNull { settings.configFor(it).enabled } ?: TargetApp.entries.first()
    }
    val app = appOf(entry) ?: defaultApp.takeIf { layout.hasTwoPanes && tab == Tab.HOME }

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
    val isTopLevel = isTopLevel(route)
    val showBack = !isTopLevel && (!layout.hasTwoPanes || route == NEW_SCHEDULE || route == EDIT_SCHEDULE)
    val title = if (app != null) app.displayName else stringResource(titleOf(route, layout))

    Row {
        if (layout.useRail) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { item ->
                    NavigationRailItem(
                        selected = item == tab,
                        onClick = { navController.openTab(item, current = tab) },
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
            if (layout.listPaneWidth != null && tab == Tab.HOME) {
                ListPane(stringResource(R.string.app_name), layout, Modifier.width(layout.listPaneWidth)) {
                    Home(navController, viewModel, settings, status, selected = app)
                }
                Spacer(Modifier.width(layout.paneGap))
            }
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
                    PageTopBar(
                        title,
                        layout,
                        onBack = navController::goBack.takeIf { showBack },
                        icon = app?.let { { AppIcon(it, size = 32.dp) } },
                        actions = { if (app != null) AppSwitch(app, settings, viewModel) },
                    )
                },
                bottomBar = {
                    if (!layout.useRail && isTopLevel) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            Tab.entries.forEach { item ->
                                NavigationBarItem(
                                    selected = item == tab,
                                    onClick = { navController.openTab(item, current = tab) },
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
                    Screens(navController, viewModel, settings, status, layout, defaultApp, debugSnapshots)
                }
            }
        }
    }
}

@StringRes
private fun titleOf(route: String, layout: WindowLayout): Int {
    val section = sectionOf(route)
    return when {
        route == NEW_SCHEDULE -> R.string.title_new_schedule
        route == EDIT_SCHEDULE -> R.string.title_edit_schedule
        section != null -> section.title
        route == SETTINGS_HOME && layout.hasTwoPanes -> DEFAULT_SECTION.title
        route == Tab.HOME.route -> R.string.app_name
        else -> tabOf(route).label
    }
}

@Composable
private fun AppSwitch(app: TargetApp, settings: AntiScrollSettings, viewModel: MainViewModel) = Switch(
    checked = settings.configFor(app).enabled,
    onCheckedChange = { enabled -> viewModel.change { it.withApp(app) { config -> config.copy(enabled = enabled) } } },
    modifier = Modifier.padding(end = 12.dp).testTag("app_switch").semantics { contentDescription = app.displayName },
)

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
    icon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) = TopAppBar(
    title = {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null && !isLargeText()) icon()
            LimitedFontScale(1.3f) {
                Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    },
    actions = actions,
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

/** The list of apps: a page of its own, or the pane beside [selected]. */
@Composable
private fun Home(
    navController: NavHostController,
    viewModel: MainViewModel,
    settings: AntiScrollSettings,
    status: DeviceStatus,
    selected: TargetApp?,
) {
    val blocksToday by viewModel.blocksToday.collectAsStateWithLifecycle()
    HomeScreen(
        settings = settings,
        status = status,
        blocksToday = blocksToday,
        currentTimeMillis = viewModel::currentTimeMillis,
        selected = selected,
        onOpenApp = navController::openApp,
        onChangeApp = { app, change -> viewModel.change { it.withApp(app, change) } },
        onPause = viewModel::pauseGlobal,
        onResume = viewModel::resumeGlobal,
        onChangePausePresets = { presets ->
            viewModel.change { it.copy(pauseConfig = it.pauseConfig.copy(presetMinutes = presets)) }
        },
        onOpenSetup = { navController.open(SettingsSection.SETUP.route) },
    )
}

@Composable
private fun Screens(
    navController: NavHostController,
    viewModel: MainViewModel,
    settings: AntiScrollSettings,
    status: DeviceStatus,
    layout: WindowLayout,
    defaultApp: TargetApp,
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
            currentTimeMillis = viewModel::currentTimeMillis,
            onSave = { profile -> viewModel.change { it.withSchedule(profile) } },
            onDelete = { deletedId -> viewModel.change { it.withoutSchedule(deletedId) } },
            onClose = navController::goBack,
        )
    }

    @Composable
    fun AppPage(app: TargetApp) = AppScreen(
        app = app,
        settings = settings,
        currentTimeMillis = viewModel::currentTimeMillis,
        onChange = { change -> viewModel.change { it.withApp(app, change) } },
        onPause = { minutes -> viewModel.pauseApp(app, minutes) },
        onResume = { viewModel.resumeApp(app) },
        onManageSchedules = { navController.open(SettingsSection.SCHEDULES.route) },
    )

    @Composable
    fun Section(section: SettingsSection) = when (section) {
        SettingsSection.SCHEDULES -> SchedulesScreen(
            settings = settings,
            currentTimeMillis = viewModel::currentTimeMillis,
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
        // A page that covers its list slides in a little from the side that Back returns to.
        enterTransition = {
            val fade = fadeIn(tween(durationMillis = 180, delayMillis = 60))
            if (layout.hasTwoPanes || isTopLevel(targetState.destination.route)) {
                fade
            } else {
                fade + slideIntoContainer(SlideDirection.Start, tween(durationMillis = 240)) { it / 10 }
            }
        },
        exitTransition = { fadeOut(tween(durationMillis = 60)) },
        popEnterTransition = { fadeIn(tween(durationMillis = 180, delayMillis = 60)) },
        popExitTransition = { fadeOut(tween(durationMillis = 60)) },
    ) {
        composable(Tab.HOME.route) {
            if (layout.hasTwoPanes) {
                AppPage(defaultApp)
            } else {
                Home(navController, viewModel, settings, status, selected = null)
            }
        }
        composable(APP_PAGE) { entry -> appOf(entry)?.let { AppPage(it) } }
        composable(Tab.STATS.route) {
            val week by viewModel.week.collectAsStateWithLifecycle()
            StatsScreen(week, viewModel::clearStats)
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

/** Replaces the open app, if another is open beside the list. */
private fun NavHostController.openApp(app: TargetApp) = navigate(APP_PAGE.replace("{$APP}", app.name)) {
    popUpTo(Tab.HOME.route)
    launchSingleTop = true
}

/** Restores the page last open in that tab. Tapping the current tab returns to its first page. */
private fun NavHostController.openTab(tab: Tab, current: Tab) {
    if (tab == current) {
        navigate(tab.route) {
            popUpTo(Tab.HOME.route)
            launchSingleTop = true
        }
        return
    }
    // Close the current tab first. A link on Home opens Settings on top of Home's own pages, which
    // would otherwise be saved together with them and come back when Home is tapped.
    if (current != Tab.HOME) popBackStack(current.route, inclusive = true, saveState = true)
    if (tab == Tab.HOME && currentDestination?.route != Tab.HOME.route) return
    navigate(tab.route) {
        popUpTo(Tab.HOME.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Never removes the start screen, e.g. on a double tap. */
private fun NavHostController.goBack() {
    if (previousBackStackEntry != null) popBackStack()
}
