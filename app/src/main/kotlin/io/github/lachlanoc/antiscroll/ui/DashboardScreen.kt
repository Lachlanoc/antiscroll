package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.PauseConfig
import io.github.lachlanoc.antiscroll.model.PauseState
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import kotlinx.coroutines.delay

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

@Composable
fun DashboardScreen(
    settings: AntiScrollSettings,
    status: DeviceStatus,
    nowMillisProvider: () -> Long = System::currentTimeMillis,
    onChangeApp: (TargetApp, (AppRuleConfig) -> AppRuleConfig) -> Unit,
    onPauseGlobal: (Int) -> Unit = {},
    onResumeGlobal: () -> Unit = {},
    onPauseApp: (TargetApp, Int) -> Unit = { _, _ -> },
    onResumeApp: (TargetApp) -> Unit = {},
    onChangePausePresets: (List<Int>) -> Unit = {},
    onOpenSetup: () -> Unit,
    onManageSchedules: () -> Unit,
) {
    var nowMillis by remember(settings.pauseState) { mutableLongStateOf(nowMillisProvider()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, settings.pauseState) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            nowMillis = nowMillisProvider()
            while (settings.pauseState.nextExpiryAfter(nowMillis) != null) {
                delay(1_000)
                nowMillis = nowMillisProvider()
            }
        }
    }

    val presets = settings.pauseConfig.normalizedPresets()
    val hasEnabledApps = settings.appConfigs.values.any { it.enabled }

    ScreenColumn {
        ServiceStatusBanner(status, onOpenSetup)
        GlobalPauseCard(
            pauseState = settings.pauseState,
            presets = presets,
            nowMillis = nowMillis,
            hasEnabledApps = hasEnabledApps,
            onPause = onPauseGlobal,
            onResume = onResumeGlobal,
            onChangePresets = onChangePausePresets,
        )
        TargetApp.entries.forEach { app ->
            val config = settings.configFor(app)
            AppCard(
                config = config,
                schedule = settings.scheduleFor(config),
                schedules = settings.schedules,
                pauseState = settings.pauseState,
                pausePresets = presets,
                nowMillis = nowMillis,
                onChange = { onChangeApp(app, it) },
                onPause = { minutes -> onPauseApp(app, minutes) },
                onResume = { onResumeApp(app) },
                onManageSchedules = onManageSchedules,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlobalPauseCard(
    pauseState: PauseState,
    presets: List<Int>,
    nowMillis: Long,
    hasEnabledApps: Boolean,
    onPause: (Int) -> Unit,
    onResume: () -> Unit,
    onChangePresets: (List<Int>) -> Unit,
) {
    var editingPresets by rememberSaveable { mutableStateOf(false) }
    val globallyPaused = pauseState.isGloballyPaused(nowMillis)
    val streak = pauseState.effectiveStreak(nowMillis)

    SectionCard(
        modifier = Modifier.testTag("global_pause_card"),
        colors = if (globallyPaused) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        } else {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardTitle(stringResource(R.string.pause_title), Modifier.weight(1f))
            if (!editingPresets) {
                TextButton(onClick = { editingPresets = true }) {
                    Text(stringResource(R.string.pause_edit_durations))
                }
            }
        }
        when {
            editingPresets -> {
                PausePresetsEditor(
                    initial = presets,
                    onSave = { updated ->
                        editingPresets = false
                        onChangePresets(updated)
                    },
                    onCancel = { editingPresets = false },
                )
            }
            globallyPaused -> {
                val remaining = formatRemaining(pauseState.globalPausedUntilMillis - nowMillis)
                Text(stringResource(R.string.pause_global_active, remaining))
                FilledTonalButton(onClick = onResume) {
                    Text(stringResource(R.string.pause_resume_now))
                }
            }
            !hasEnabledApps -> {
                SupportingText(stringResource(R.string.pause_no_apps))
            }
            else -> {
                SupportingText(
                    stringResource(
                        when {
                            streak >= PauseConfig.FREE_CONSECUTIVE_PAUSES -> R.string.pause_streak_next_gated
                            streak == PauseConfig.FREE_CONSECUTIVE_PAUSES - 1 -> R.string.pause_streak_one_left
                            else -> R.string.pause_intro
                        },
                    ),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    presets.forEach { minutes ->
                        FilledTonalButton(onClick = { onPause(minutes) }) {
                            Text(stringResource(R.string.pause_minutes_label, minutes))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PausePresetsEditor(
    initial: List<Int>,
    onSave: (List<Int>) -> Unit,
    onCancel: () -> Unit,
) {
    val safe = if (initial.size == PauseConfig.PRESET_COUNT) initial else PauseConfig.DEFAULT_PRESETS
    var first by rememberSaveable { mutableStateOf(safe[0].toString()) }
    var second by rememberSaveable { mutableStateOf(safe[1].toString()) }
    var third by rememberSaveable { mutableStateOf(safe[2].toString()) }
    var showError by rememberSaveable { mutableStateOf(false) }

    fun parse(text: String): Int? = text.trim().toIntOrNull()?.takeIf {
        it in PauseConfig.MIN_MINUTES..PauseConfig.MAX_MINUTES
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SupportingText(stringResource(R.string.pause_edit_body))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple(1, first) { value: String -> first = value.filter(Char::isDigit).take(2) },
                Triple(2, second) { value: String -> second = value.filter(Char::isDigit).take(2) },
                Triple(3, third) { value: String -> third = value.filter(Char::isDigit).take(2) },
            ).forEach { (number, value, onValueChange) ->
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.pause_option_label, number)) },
                    singleLine = true,
                    isError = showError && parse(value) == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
        if (showError) {
            Text(
                stringResource(R.string.pause_edit_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            FilledTonalButton(
                onClick = {
                    val parsed = listOf(first, second, third).map(::parse)
                    if (parsed.all { it != null }) {
                        onSave(parsed.filterNotNull())
                    } else {
                        showError = true
                    }
                },
            ) {
                Text(stringResource(R.string.save))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppCard(
    config: AppRuleConfig,
    schedule: ScheduleProfile,
    schedules: List<ScheduleProfile>,
    pauseState: PauseState,
    pausePresets: List<Int>,
    nowMillis: Long,
    onChange: ((AppRuleConfig) -> AppRuleConfig) -> Unit,
    onPause: (Int) -> Unit,
    onResume: () -> Unit,
    onManageSchedules: () -> Unit,
) {
    val app = config.app
    val globallyPaused = pauseState.isGloballyPaused(nowMillis)
    val directlyPaused = pauseState.isAppPausedDirectly(app, nowMillis)
    var expanded by rememberSaveable(app) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")

    val summary = appSummaryText(config, schedule, globallyPaused, directlyPaused, pauseState.pausedUntil(app), nowMillis)
    val highlightSummary = config.enabled && directlyPaused

    SectionCard(Modifier.testTag("app_${app.name}")) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = stringResource(if (expanded) R.string.app_collapse else R.string.app_expand),
                    ) { expanded = !expanded }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isLargeText()) AppIcon(app)
                Column(Modifier.weight(1f)) {
                    if (isLargeText()) AppIcon(app)
                    Text(app.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (highlightSummary) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (!isLargeText()) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_down),
                        contentDescription = null,
                        modifier = Modifier.rotate(chevronRotation),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = config.enabled,
                onCheckedChange = { enabled -> onChange { it.copy(enabled = enabled) } },
                modifier = Modifier.semantics { contentDescription = app.displayName },
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (config.enabled) {
                    HorizontalDivider()
                    AppPauseRow(
                        globallyPaused = globallyPaused,
                        directlyPaused = directlyPaused,
                        pausedUntilMillis = pauseState.pausedUntil(app),
                        presets = pausePresets,
                        nowMillis = nowMillis,
                        onPause = onPause,
                        onResume = onResume,
                    )
                }
                HorizontalDivider()
                Column {
                    Text(stringResource(R.string.app_block_heading), style = MaterialTheme.typography.bodyLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        app.surfaces.forEach { surface ->
                            val selected = surface in config.blockedSurfaces
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    onChange {
                                        it.copy(
                                            blockedSurfaces =
                                                if (selected) it.blockedSurfaces - surface else it.blockedSurfaces + surface,
                                        )
                                    }
                                },
                                label = { Text(stringResource(surface.label)) },
                            )
                        }
                    }
                }
                if (app.supportsSingleItem) {
                    SwitchRow(
                        title = stringResource(
                            if (app == TargetApp.TIKTOK) R.string.app_single_item_link else R.string.app_single_item,
                        ),
                        supporting = stringResource(R.string.app_single_item_body),
                        checked = config.allowSingleItemFromDmOrLink,
                        onCheckedChange = { allow -> onChange { it.copy(allowSingleItemFromDmOrLink = allow) } },
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.app_anti_scroll),
                    supporting = stringResource(R.string.app_anti_scroll_body),
                    checked = config.antiScrollEnabled,
                    onCheckedChange = { enabled -> onChange { it.copy(antiScrollEnabled = enabled) } },
                )
                SchedulePicker(
                    selected = schedule,
                    schedules = schedules,
                    onSelect = { id -> onChange { it.copy(scheduleId = id) } },
                    onManageSchedules = onManageSchedules,
                )
            }
        }
    }
}

@Composable
private fun appSummaryText(
    config: AppRuleConfig,
    schedule: ScheduleProfile,
    globallyPaused: Boolean,
    directlyPaused: Boolean,
    pausedUntilMillis: Long,
    nowMillis: Long,
): String = when {
    !config.enabled -> {
        val icons = LocalAppIcons.current
        stringResource(if (icons != null && config.app !in icons) R.string.app_not_installed else R.string.app_off)
    }
    directlyPaused -> stringResource(R.string.pause_app_active, formatRemaining(pausedUntilMillis - nowMillis))
    globallyPaused -> stringResource(R.string.pause_app_global_active, formatRemaining(pausedUntilMillis - nowMillis))
    config.blockedSurfaces.isEmpty() && !config.antiScrollEnabled -> stringResource(R.string.app_nothing_blocked)
    else -> {
        val parts = mutableListOf<String>()
        val surfaceLabels = config.app.surfaces
            .filter { it in config.blockedSurfaces }
            .map { stringResource(it.label) }
        if (surfaceLabels.isNotEmpty()) parts += surfaceLabels.joinToString()
        if (config.antiScrollEnabled) parts += stringResource(R.string.app_anti_scroll)
        if (!schedule.isBuiltInAlwaysOn) parts += schedule.name
        parts.joinToString(" · ")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppPauseRow(
    globallyPaused: Boolean,
    directlyPaused: Boolean,
    pausedUntilMillis: Long,
    presets: List<Int>,
    nowMillis: Long,
    onPause: (Int) -> Unit,
    onResume: () -> Unit,
) {
    when {
        directlyPaused -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.pause_app_active, formatRemaining(pausedUntilMillis - nowMillis)),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
            OutlinedButton(onClick = onResume) { Text(stringResource(R.string.pause_resume)) }
        }
        globallyPaused -> SupportingText(
            stringResource(R.string.pause_app_global_active, formatRemaining(pausedUntilMillis - nowMillis)),
        )
        else -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.pause_app_label), style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { minutes ->
                    AssistChip(
                        onClick = { onPause(minutes) },
                        label = { Text(stringResource(R.string.pause_minutes_short, minutes)) },
                    )
                }
            }
        }
    }
}

private fun formatRemaining(remainingMillis: Long): String {
    val totalSeconds = ((remainingMillis + 999L) / 1_000L).coerceAtLeast(1L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SchedulePicker(
    selected: ScheduleProfile,
    schedules: List<ScheduleProfile>,
    onSelect: (String) -> Unit,
    onManageSchedules: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.app_schedule), style = MaterialTheme.typography.bodyLarge)
        Box {
            OutlinedButton(onClick = { expanded = true }) { Text(selected.name) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                schedules.forEach { schedule ->
                    DropdownMenuItem(
                        text = { Text(schedule.name) },
                        onClick = {
                            expanded = false
                            onSelect(schedule.id)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.app_manage_schedules)) },
                    onClick = {
                        expanded = false
                        onManageSchedules()
                    },
                )
            }
        }
    }
}
