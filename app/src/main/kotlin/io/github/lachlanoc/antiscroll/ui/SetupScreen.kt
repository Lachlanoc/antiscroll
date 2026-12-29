package io.github.lachlanoc.antiscroll.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R

@Composable
fun BatteryReminder(onOpenSetup: () -> Unit) = RowGroup {
    NavigationRow(
        title = stringResource(R.string.status_battery_title),
        supporting = stringResource(R.string.status_battery_body),
        onClick = onOpenSetup,
    )
}

@Composable
fun SetupScreen(status: DeviceStatus, sdkVersion: Int = Build.VERSION.SDK_INT) {
    val context = LocalContext.current
    ScreenColumn {
        SectionCard {
            StepTitle(stringResource(R.string.setup_service_title), done = status.serviceRunning)
            ServiceInstructions(status, sdkVersion)
            if (!status.serviceRunning) {
                Button(onClick = { openAccessibilitySettings(context) }) {
                    Text(stringResource(R.string.setup_open_accessibility))
                }
            }
        }
        SectionCard {
            StepTitle(stringResource(R.string.setup_battery_title), done = status.batteryUnrestricted)
            SupportingText(stringResource(R.string.setup_battery_body))
            if (!status.batteryUnrestricted) {
                OutlinedButton(onClick = { openAppInfo(context) }) {
                    Text(stringResource(R.string.setup_open_app_info))
                }
            }
        }
    }
}

/** What the service is for and how to turn it on, shared by the setup guide and the first use. */
@Composable
fun ServiceInstructions(status: DeviceStatus, sdkVersion: Int = Build.VERSION.SDK_INT) {
    val context = LocalContext.current
    Text(stringResource(R.string.setup_service_privacy))
    if (status.serviceRunning) return
    SupportingText(stringResource(R.string.setup_service_steps))
    if (sdkVersion >= Build.VERSION_CODES.TIRAMISU) {
        var showHelp by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { showHelp = !showHelp }) { Text(stringResource(R.string.setup_restricted_title)) }
        AnimatedVisibility(showHelp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SupportingText(stringResource(R.string.setup_restricted_body))
                OutlinedButton(onClick = { openAppInfo(context) }) {
                    Text(stringResource(R.string.setup_open_app_info))
                }
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, done: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    CardTitle(title)
    if (done) DoneLabel()
}

/** Announced when it appears, because it does so while the user is away in Android's settings. */
@Composable
fun DoneLabel() = Row(
    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(
        painterResource(R.drawable.ic_check),
        contentDescription = null,
        Modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.primary,
    )
    Text(
        stringResource(R.string.setup_done),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}
