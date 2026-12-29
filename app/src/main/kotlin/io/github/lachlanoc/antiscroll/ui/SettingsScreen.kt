package io.github.lachlanoc.antiscroll.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings

/** The pages reached from Settings, in display order. */
enum class SettingsSection(val route: String, @StringRes val title: Int, @DrawableRes val icon: Int) {
    SCHEDULES("settings/schedules", R.string.title_schedules, R.drawable.ic_schedule),
    ANTI_SCROLL("settings/anti_scroll", R.string.title_anti_scroll, R.drawable.ic_pause),
    STRICT_MODE("settings/strict", R.string.title_strict_mode, R.drawable.ic_lock),
    SETUP("settings/setup", R.string.title_setup, R.drawable.ic_check),
    ABOUT("settings/about", R.string.title_about, R.drawable.ic_info),
}

/** [selected] is the section open beside this list, or null if the list has the screen to itself. */
@Composable
fun SettingsScreen(
    settings: AntiScrollSettings,
    status: DeviceStatus,
    selected: SettingsSection?,
    onOpen: (SettingsSection) -> Unit,
) {
    ScreenColumn {
        RowGroup {
            SettingsSection.entries.forEach { section ->
                NavigationRow(
                    title = stringResource(section.title),
                    supporting = section.summary(settings, status),
                    icon = section.icon,
                    selected = selected?.let { it == section },
                    needsAttention = section == SettingsSection.SETUP && !status.isReady,
                    onClick = { onOpen(section) },
                )
            }
        }
    }
}

@Composable
private fun SettingsSection.summary(settings: AntiScrollSettings, status: DeviceStatus): String = when (this) {
    SettingsSection.SCHEDULES -> {
        val own = settings.schedules.count { !it.isBuiltInAlwaysOn }
        if (own == 0) {
            stringResource(R.string.settings_schedules_none)
        } else {
            pluralStringResource(R.plurals.settings_schedules_count, own, own)
        }
    }
    SettingsSection.ANTI_SCROLL -> stringResource(R.string.settings_anti_scroll_body)
    SettingsSection.STRICT_MODE ->
        stringResource(if (settings.strictMode.enabled) R.string.settings_strict_on else R.string.settings_strict_off)
    SettingsSection.SETUP -> stringResource(
        when {
            !status.serviceRunning -> R.string.settings_setup_service
            !status.batteryUnrestricted -> R.string.settings_setup_battery
            else -> R.string.settings_setup_done
        },
    )
    SettingsSection.ABOUT -> stringResource(R.string.settings_about_body)
}
