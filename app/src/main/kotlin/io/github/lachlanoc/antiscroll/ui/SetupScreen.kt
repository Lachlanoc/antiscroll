package io.github.lachlanoc.antiscroll.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lachlanoc.antiscroll.R

@Composable
fun ServiceStatusBanner(status: DeviceStatus, onOpenSetup: () -> Unit) {
    when {
        !status.serviceRunning -> SectionCard(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
        ) {
            CardTitle(stringResource(R.string.status_off_title))
            Text(stringResource(R.string.status_off_body))
            Button(onClick = onOpenSetup) { Text(stringResource(R.string.status_off_action)) }
        }

        !status.batteryUnrestricted -> SectionCard {
            CardTitle(stringResource(R.string.status_battery_title))
            SupportingText(stringResource(R.string.status_battery_body))
            FilledTonalButton(onClick = onOpenSetup) { Text(stringResource(R.string.status_battery_action)) }
        }

        else -> Text(
            stringResource(R.string.status_on),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
fun SetupScreen(status: DeviceStatus, sdkVersion: Int = Build.VERSION.SDK_INT) {
    val context = LocalContext.current
    ScreenColumn {
        SectionCard {
            StepTitle(stringResource(R.string.setup_service_title), done = status.serviceRunning)
            Text(stringResource(R.string.setup_service_privacy))
            if (!status.serviceRunning) {
                SupportingText(stringResource(R.string.setup_service_steps))
                Button(onClick = { openAccessibilitySettings(context) }) {
                    Text(stringResource(R.string.setup_open_accessibility))
                }
            }
        }
        if (sdkVersion >= Build.VERSION_CODES.TIRAMISU && !status.serviceRunning) {
            SectionCard {
                CardTitle(stringResource(R.string.setup_restricted_title))
                SupportingText(stringResource(R.string.setup_restricted_body))
                OutlinedButton(onClick = { openAppInfo(context) }) {
                    Text(stringResource(R.string.setup_open_app_info))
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

@Composable
private fun StepTitle(title: String, done: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CardTitle(title, Modifier.weight(1f))
        if (done) {
            Text(
                stringResource(R.string.setup_done),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
