package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.PauseConfig
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@get:StringRes
val SurfaceType.label: Int
    get() = when (this) {
        SurfaceType.REELS -> R.string.surface_reels
        SurfaceType.EXPLORE -> R.string.surface_explore
        SurfaceType.SHORTS -> R.string.surface_shorts
        SurfaceType.FOR_YOU -> R.string.surface_for_you
        SurfaceType.VIDEO -> R.string.surface_video
        SurfaceType.HOME_FEED -> R.string.surface_home_feed
        SurfaceType.FULL_APP -> R.string.surface_full_app
    }

/** [selected] is the app open beside this list, or null if the list has the screen to itself. */
@Composable
fun HomeScreen(
    settings: AntiScrollSettings,
    status: DeviceStatus,
    blocksToday: Int?,
    currentTimeMillis: () -> Long,
    selected: TargetApp?,
    onOpenApp: (TargetApp) -> Unit,
    onChangeApp: (TargetApp, (AppRuleConfig) -> AppRuleConfig) -> Unit,
    onPause: (Int) -> Unit,
    onResume: () -> Unit,
    onChangePausePresets: (List<Int>) -> Unit,
    onOpenSetup: () -> Unit,
) {
    val nowMillis = rememberNowMillis(settings.pauseState, currentTimeMillis)
    val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())

    ScreenColumn {
        StatusPanel(
            status = homeStatus(settings, status.serviceRunning, now),
            pauseState = settings.pauseState,
            presets = settings.pauseConfig.normalizedPresets(),
            nowMillis = nowMillis,
            blocksToday = blocksToday,
            onPause = onPause,
            onResume = onResume,
            onChangePresets = onChangePausePresets,
            onOpenSetup = onOpenSetup,
        )
        if (status.serviceRunning && !status.batteryUnrestricted) BatteryReminder(onOpenSetup)
        RowGroup {
            TargetApp.entries.forEach { app ->
                val config = settings.configFor(app)
                AppRow(
                    config = config,
                    summary = appSummaryText(settings, config, now),
                    isPaused = config.enabled && settings.pauseState.isPaused(app, nowMillis),
                    selected = selected?.let { it == app },
                    onOpen = { onOpenApp(app) },
                    onSetEnabled = { enabled -> onChangeApp(app) { it.copy(enabled = enabled) } },
                )
            }
        }
    }
}

@Composable
private fun StatusPanel(
    status: HomeStatus,
    pauseState: PauseState,
    presets: List<Int>,
    nowMillis: Long,
    blocksToday: Int?,
    onPause: (Int) -> Unit,
    onResume: () -> Unit,
    onChangePresets: (List<Int>) -> Unit,
    onOpenSetup: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        when (status) {
            HomeStatus.NotRunning -> colors.errorContainer
            HomeStatus.Paused -> colors.tertiaryContainer
            else -> StatusPanelColor
        },
        label = "status panel",
    )
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("home_status"),
        shape = MaterialTheme.shapes.large,
        color = container,
        contentColor = when (status) {
            HomeStatus.NotRunning -> colors.onErrorContainer
            HomeStatus.Paused -> colors.onTertiaryContainer
            else -> colors.onSurface
        },
    ) {
        AnimatedContent(
            targetState = status,
            transitionSpec = { fadeIn() togetherWith fadeOut() using SizeTransform() },
            label = "status",
        ) { shown ->
            if (shown == HomeStatus.Paused) {
                ActivePause(
                    title = stringResource(R.string.home_paused),
                    untilMillis = pauseState.globalPausedUntilMillis,
                    nowMillis = nowMillis,
                    presets = presets,
                    resumeLabel = stringResource(R.string.pause_resume_now),
                    onResume = onResume,
                )
                return@AnimatedContent
            }
            Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(6.dp)) {
                Headline(headline(shown), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(supportingText(shown, blocksToday), style = MaterialTheme.typography.bodyMedium)
                when (shown) {
                    HomeStatus.NotRunning -> Button(
                        onClick = onOpenSetup,
                        modifier = Modifier.padding(top = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) { Text(stringResource(R.string.status_off_action)) }
                    HomeStatus.NothingChosen, HomeStatus.Paused -> Unit
                    else -> PauseEverything(pauseState.effectiveStreak(nowMillis), presets, onPause, onChangePresets)
                }
            }
        }
    }
}

@Composable
private fun headline(status: HomeStatus): String = when (status) {
    HomeStatus.NotRunning -> stringResource(R.string.status_off_title)
    HomeStatus.Paused -> stringResource(R.string.home_paused)
    HomeStatus.NothingChosen -> stringResource(R.string.home_nothing_chosen)
    HomeStatus.NothingActive -> stringResource(R.string.home_nothing_active)
    is HomeStatus.Blocking -> pluralStringResource(R.plurals.home_blocking, status.apps, status.apps)
    is HomeStatus.Watching -> pluralStringResource(R.plurals.home_watching, status.apps, status.apps)
}

@Composable
private fun supportingText(status: HomeStatus, blocksToday: Int?): String = when (status) {
    HomeStatus.NotRunning -> stringResource(R.string.status_off_body)
    HomeStatus.NothingChosen -> stringResource(R.string.home_nothing_chosen_body)
    HomeStatus.NothingActive -> stringResource(R.string.home_nothing_active_body)
    else -> when (blocksToday) {
        null -> "" // Still loading. Keeps the line's height.
        0 -> stringResource(R.string.home_no_blocks_today)
        else -> pluralStringResource(R.plurals.home_blocks_today, blocksToday, blocksToday)
    }
}

@Composable
private fun PauseEverything(streak: Int, presets: List<Int>, onPause: (Int) -> Unit, onChangePresets: (List<Int>) -> Unit) {
    var editingPresets by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.pause_everything),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        val editDescription = stringResource(R.string.pause_edit_description)
        TextButton(
            onClick = { editingPresets = true },
            modifier = Modifier.semantics { contentDescription = editDescription },
        ) { Text(stringResource(R.string.pause_edit_durations)) }
    }
    PauseButtons(
        presets = presets,
        containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f),
        onPause = onPause,
        describe = { stringResource(R.string.pause_everything_description, it) },
    )
    PauseStreakNote(streak)
    if (editingPresets) {
        PausePresetsDialog(presets, onSave = onChangePresets, onDismiss = { editingPresets = false })
    }
}

/** Warns before the pause that opens the friction gate, on Home and on an app's page. */
@Composable
fun PauseStreakNote(streak: Int) {
    val note = when {
        streak >= PauseConfig.FREE_CONSECUTIVE_PAUSES -> R.string.pause_streak_next_gated
        streak == PauseConfig.FREE_CONSECUTIVE_PAUSES - 1 -> R.string.pause_streak_one_left
        else -> return
    }
    Text(
        stringResource(note),
        Modifier.padding(top = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** Two targets: the row opens the app's page, and the switch turns it on or off. */
@Composable
private fun AppRow(
    config: AppRuleConfig,
    summary: String,
    isPaused: Boolean,
    selected: Boolean?,
    onOpen: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
) {
    val app = config.app
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected == true) colors.secondaryContainer else colors.surfaceContainer)
            .testTag("app_${app.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val isLargeText = isLargeText()
        Row(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (selected == null) {
                        Modifier.clickable(role = Role.Button, onClick = onOpen)
                    } else {
                        Modifier.selectable(selected = selected, role = Role.Tab, onClick = onOpen)
                    },
                )
                .heightIn(min = 72.dp)
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!isLargeText) AppIcon(app)
            Column(Modifier.weight(1f)) {
                if (isLargeText) AppIcon(app)
                Text(app.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        isPaused -> colors.tertiary
                        selected == true -> colors.onSecondaryContainer
                        else -> colors.onSurfaceVariant
                    },
                )
            }
        }
        Switch(
            checked = config.enabled,
            onCheckedChange = onSetEnabled,
            modifier = Modifier.padding(horizontal = 14.dp).semantics { contentDescription = app.displayName },
        )
    }
}

/** What is blocked right now, then what else is chosen and the schedule it waits for. */
@Composable
private fun appSummaryText(settings: AntiScrollSettings, config: AppRuleConfig, now: ZonedDateTime): String {
    val pauseState = settings.pauseState
    val nowMillis = now.toInstant().toEpochMilli()
    if (!config.enabled) {
        val icons = LocalAppIcons.current
        return stringResource(if (icons != null && config.app !in icons) R.string.app_not_installed else R.string.app_off)
    }
    if (pauseState.isPaused(config.app, nowMillis)) {
        return stringResource(R.string.pause_app_active, formatRemaining(pauseState.pausedUntil(config.app) - nowMillis))
    }
    val chosen = config.app.surfaces.filter { it in config.blockedSurfaces }
    if (chosen.isEmpty() && !config.antiScrollEnabled) return stringResource(R.string.app_nothing_blocked)

    val (active, waiting) = chosen.partition { settings.scheduleFor(config, it).isActiveAt(now) }
    val parts = mutableListOf<String>()
    if (active.isNotEmpty()) parts += active.map { stringResource(it.label) }.joinToString()
    if (settings.isAntiScrollOnSchedule(config, now)) parts += stringResource(R.string.app_anti_scroll)
    waiting.groupBy { settings.scheduleFor(config, it).name }.forEach { (schedule, surfaces) ->
        parts += stringResource(R.string.app_waiting, surfaces.map { stringResource(it.label) }.joinToString(), schedule)
    }
    if (config.antiScrollEnabled && !settings.isAntiScrollOnSchedule(config, now)) {
        val schedule = settings.scheduleFor(config).name
        parts += stringResource(R.string.app_waiting, stringResource(R.string.app_anti_scroll), schedule)
    }
    return parts.joinToString(" · ")
}
