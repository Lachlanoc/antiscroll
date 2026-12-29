package io.github.lachlanoc.antiscroll.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.time.Instant
import java.time.ZoneId

/** Everything about one app. Its on-off switch is in the bar above. */
@Composable
fun AppScreen(
    app: TargetApp,
    settings: AntiScrollSettings,
    currentTimeMillis: () -> Long,
    onChange: ((AppRuleConfig) -> AppRuleConfig) -> Unit,
    onPause: (Int) -> Unit,
    onResume: () -> Unit,
    onManageSchedules: () -> Unit,
) {
    val config = settings.configFor(app)
    val schedule = settings.scheduleFor(config)
    val pauseState = settings.pauseState
    val presets = settings.pauseConfig.normalizedPresets()
    val nowMillis = rememberNowMillis(pauseState, currentTimeMillis)
    val isPausedDirectly = pauseState.isAppPausedDirectly(app, nowMillis)
    val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
    val isBlockingNow = settings.surfacesOnSchedule(config, now).isNotEmpty()
    // With a single surface, the app's schedule is all there is to choose.
    val surfacesHaveSchedules = app.surfaces.size > 1
    var pickingSchedule by rememberSaveable { mutableStateOf(false) }
    var pickingScheduleFor by rememberSaveable { mutableStateOf<SurfaceType?>(null) }

    ScreenColumn(Modifier.testTag("app_page")) {
        when {
            !config.enabled -> SupportingText(stringResource(R.string.app_off_note, app.displayName))
            isPausedDirectly -> Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ) {
                ActivePause(
                    title = stringResource(R.string.app_paused, app.displayName),
                    untilMillis = pauseState.appPausedUntilMillis.getValue(app),
                    nowMillis = nowMillis,
                    presets = presets,
                    resumeLabel = stringResource(R.string.pause_resume),
                    onResume = onResume,
                )
            }
            pauseState.isGloballyPaused(nowMillis) -> Text(
                stringResource(
                    R.string.pause_app_global_active,
                    formatRemaining(pauseState.globalPausedUntilMillis - nowMillis),
                ),
                color = MaterialTheme.colorScheme.tertiary,
            )
            config.blockedSurfaces.isNotEmpty() && !isBlockingNow -> SupportingText(stringResource(R.string.app_off_schedule_note))
        }

        GroupHeading(stringResource(R.string.app_block_heading))
        RowGroup {
            app.surfaces.forEach { surface ->
                val isChosen = surface in config.blockedSurfaces
                Column {
                    GroupSwitchRow(
                        title = stringResource(surface.label),
                        checked = isChosen,
                        onCheckedChange = { block ->
                            onChange {
                                it.copy(
                                    blockedSurfaces =
                                        if (block) it.blockedSurfaces + surface else it.blockedSurfaces - surface,
                                )
                            }
                        },
                    )
                    if (surfacesHaveSchedules) {
                        AnimatedVisibility(isChosen) {
                            val own = settings.scheduleFor(config, surface)
                            SurfaceScheduleRow(
                                schedule = own,
                                isOnSchedule = own.isActiveAt(now),
                                canBlock = config.enabled && !pauseState.isPaused(app, nowMillis),
                                onClick = { pickingScheduleFor = surface },
                            )
                        }
                    }
                }
            }
        }

        GroupHeading(stringResource(R.string.app_rules_heading))
        RowGroup {
            if (app.supportsSingleItem) {
                GroupSwitchRow(
                    title = stringResource(
                        if (app == TargetApp.TIKTOK) R.string.app_single_item_link else R.string.app_single_item,
                    ),
                    supporting = stringResource(R.string.app_single_item_body),
                    checked = config.allowSingleItemFromDmOrLink,
                    onCheckedChange = { allow -> onChange { it.copy(allowSingleItemFromDmOrLink = allow) } },
                )
            }
            GroupSwitchRow(
                title = stringResource(R.string.app_anti_scroll),
                supporting = stringResource(R.string.app_anti_scroll_body),
                checked = config.antiScrollEnabled,
                onCheckedChange = { enabled -> onChange { it.copy(antiScrollEnabled = enabled) } },
            )
            NavigationRow(
                title = stringResource(R.string.app_schedule),
                supporting = if (surfacesHaveSchedules) {
                    stringResource(R.string.app_schedule_shared, schedule.name)
                } else {
                    schedule.name
                },
                onClick = { pickingSchedule = true },
            )
        }

        if (config.enabled && !pauseState.isPaused(app, nowMillis)) {
            GroupHeading(stringResource(R.string.pause_app_heading, app.displayName))
            PauseButtons(
                presets = presets,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                onPause = onPause,
                describe = { stringResource(R.string.pause_app_description, app.displayName, it) },
            )
            PauseStreakNote(pauseState.effectiveStreak(nowMillis))
        }
    }

    if (pickingSchedule) {
        ScheduleDialog(
            title = stringResource(R.string.app_schedule),
            selectedId = schedule.id,
            schedules = settings.schedules,
            onSelect = { id -> if (id != null) onChange { it.copy(scheduleId = id) } },
            onManage = onManageSchedules,
            onDismiss = { pickingSchedule = false },
        )
    }
    pickingScheduleFor?.let { surface ->
        ScheduleDialog(
            title = stringResource(R.string.surface_schedule_title, stringResource(surface.label)),
            selectedId = config.surfaceScheduleIds[surface]?.let { settings.scheduleFor(config, surface).id },
            schedules = settings.schedules,
            sharedOption = stringResource(R.string.surface_schedule_shared, app.displayName) to schedule.name,
            onSelect = { id -> onChange { it.withSurfaceSchedule(surface, id) } },
            onManage = onManageSchedules,
            onDismiss = { pickingScheduleFor = null },
        )
    }
}

/**
 * Belongs to the switch right above it: when that surface is blocked. Blue only while it really is,
 * so not while the app is off or paused ([canBlock]).
 */
@Composable
private fun SurfaceScheduleRow(
    schedule: ScheduleProfile,
    isOnSchedule: Boolean,
    canBlock: Boolean,
    onClick: () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.surface_schedule_change), onClick = onClick)
        .heightIn(min = 48.dp)
        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val colors = MaterialTheme.colorScheme
    Text(
        stringResource(if (isOnSchedule) R.string.surface_when else R.string.surface_when_not_now, schedule.name),
        Modifier.weight(1f),
        color = if (isOnSchedule && canBlock) colors.primary else colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant)
}

/** [sharedOption] is a name and explanation for following the app's schedule, which is selected as null. */
@Composable
private fun ScheduleDialog(
    title: String,
    selectedId: String?,
    schedules: List<ScheduleProfile>,
    onSelect: (String?) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    sharedOption: Pair<String, String>? = null,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
            fun select(id: String?) {
                onDismiss()
                onSelect(id)
            }
            sharedOption?.let { (name, explanation) ->
                ScheduleOption(name, listOf(explanation), isSelected = selectedId == null) { select(null) }
            }
            schedules.forEach { schedule ->
                ScheduleOption(schedule.name, scheduleTimes(schedule), isSelected = schedule.id == selectedId) {
                    select(schedule.id)
                }
            }
        }
    },
    confirmButton = {
        TextButton(onClick = { onDismiss(); onManage() }) { Text(stringResource(R.string.app_manage_schedules)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

@Composable
private fun ScheduleOption(name: String, details: List<String>, isSelected: Boolean, onSelect: () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .selectable(selected = isSelected, role = Role.RadioButton, onClick = onSelect)
        .heightIn(min = 56.dp)
        .padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected = isSelected, onClick = null)
    Column {
        Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        details.forEach { SupportingText(it) }
    }
}
