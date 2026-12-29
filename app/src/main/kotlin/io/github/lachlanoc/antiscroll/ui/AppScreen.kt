package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import io.github.lachlanoc.antiscroll.rules.isActiveAt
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
    val isOnSchedule = schedule.isActiveAt(now.dayOfWeek.value, now.hour * 60 + now.minute)
    var pickingSchedule by rememberSaveable { mutableStateOf(false) }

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
            !isOnSchedule -> SupportingText(stringResource(R.string.app_off_schedule_note))
        }

        GroupHeading(stringResource(R.string.app_block_heading))
        SurfaceTiles(
            surfaces = app.surfaces,
            blocked = config.blockedSurfaces,
            effect = when {
                !config.enabled || !isOnSchedule -> SurfaceEffect.CHOSEN
                pauseState.isPaused(app, nowMillis) -> SurfaceEffect.PAUSED
                else -> SurfaceEffect.BLOCKED
            },
            onChange = onChange,
        )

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
                supporting = schedule.name,
                onClick = { pickingSchedule = true },
            )
        }

        if (config.enabled && !pauseState.isPaused(app, nowMillis)) {
            GroupHeading(stringResource(R.string.pause_app_heading, app.displayName))
            PauseButtons(presets, MaterialTheme.colorScheme.surfaceContainerHighest, onPause)
            PauseStreakNote(pauseState.effectiveStreak(nowMillis))
        }
    }

    if (pickingSchedule) {
        ScheduleDialog(
            selected = schedule,
            schedules = settings.schedules,
            onSelect = { id -> onChange { it.copy(scheduleId = id) } },
            onManage = onManageSchedules,
            onDismiss = { pickingSchedule = false },
        )
    }
}

@Composable
private fun GroupHeading(text: String) = Text(
    text,
    Modifier.padding(top = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** What choosing a surface does right now, so that a tile never says "Blocked" when it is not. */
private enum class SurfaceEffect(@StringRes val label: Int) {
    BLOCKED(R.string.surface_blocked),
    PAUSED(R.string.surface_paused),
    CHOSEN(R.string.surface_chosen),
}

@Composable
private fun SurfaceTiles(
    surfaces: List<SurfaceType>,
    blocked: Set<SurfaceType>,
    effect: SurfaceEffect,
    onChange: ((AppRuleConfig) -> AppRuleConfig) -> Unit,
) {
    val perRow = if (isLargeText()) 1 else 3
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        surfaces.chunked(perRow).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { surface ->
                    SurfaceTile(
                        surface = surface,
                        isChosen = surface in blocked,
                        effect = effect,
                        onSetBlocked = { block ->
                            onChange {
                                it.copy(
                                    blockedSurfaces =
                                        if (block) it.blockedSurfaces + surface else it.blockedSurfaces - surface,
                                )
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun SurfaceTile(
    surface: SurfaceType,
    isChosen: Boolean,
    effect: SurfaceEffect,
    onSetBlocked: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        !isChosen -> colors.surfaceContainer
        effect == SurfaceEffect.BLOCKED -> colors.primaryContainer
        else -> colors.surfaceContainerHighest
    }
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(container)
            .toggleable(value = isChosen, role = Role.Switch, onValueChange = onSetBlocked)
            .heightIn(min = 88.dp)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stringResource(surface.label), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(if (isChosen) effect.label else R.string.surface_allowed),
            style = MaterialTheme.typography.bodyMedium,
            color = if (isChosen && effect == SurfaceEffect.BLOCKED) colors.onPrimaryContainer else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScheduleDialog(
    selected: ScheduleProfile,
    schedules: List<ScheduleProfile>,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.app_schedule)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
            schedules.forEach { schedule ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = schedule.id == selected.id, role = Role.RadioButton) {
                            onDismiss()
                            onSelect(schedule.id)
                        }
                        .heightIn(min = 56.dp)
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = schedule.id == selected.id, onClick = null)
                    Column {
                        Text(
                            schedule.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        scheduleTimes(schedule).forEach { SupportingText(it) }
                    }
                }
            }
        }
    },
    confirmButton = {
        TextButton(onClick = { onDismiss(); onManage() }) { Text(stringResource(R.string.app_manage_schedules)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)
