package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.AppRuleConfig
import io.github.lachlanoc.antiscroll.model.ScheduleProfile
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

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
    onChangeApp: (TargetApp, (AppRuleConfig) -> AppRuleConfig) -> Unit,
    onOpenSetup: () -> Unit,
    onManageSchedules: () -> Unit,
) {
    ScreenColumn {
        ServiceStatusBanner(status, onOpenSetup)
        TargetApp.entries.forEach { app ->
            val config = settings.configFor(app)
            AppCard(
                config = config,
                schedule = settings.scheduleFor(config),
                schedules = settings.schedules,
                onChange = { onChangeApp(app, it) },
                onManageSchedules = onManageSchedules,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppCard(
    config: AppRuleConfig,
    schedule: ScheduleProfile,
    schedules: List<ScheduleProfile>,
    onChange: ((AppRuleConfig) -> AppRuleConfig) -> Unit,
    onManageSchedules: () -> Unit,
) {
    val app = config.app
    SectionCard(Modifier.testTag("app_${app.name}")) {
        SwitchRow(
            title = app.displayName,
            checked = config.enabled,
            onCheckedChange = { enabled -> onChange { it.copy(enabled = enabled) } },
            supporting = when {
                !config.enabled -> stringResource(R.string.app_off)
                config.blockedSurfaces.isEmpty() && !config.antiScrollEnabled ->
                    stringResource(R.string.app_nothing_blocked)
                else -> null
            },
        )
        if (!config.enabled) return@SectionCard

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

@Composable
private fun SchedulePicker(
    selected: ScheduleProfile,
    schedules: List<ScheduleProfile>,
    onSelect: (String) -> Unit,
    onManageSchedules: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.app_schedule),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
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
