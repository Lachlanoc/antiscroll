package io.github.lachlanoc.antiscroll.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.service.AntiScrollAccessibilityService
import kotlinx.coroutines.delay

data class DeviceStatus(val serviceRunning: Boolean, val batteryUnrestricted: Boolean) {
    val isReady: Boolean get() = serviceRunning && batteryUnrestricted
}

/**
 * Android lists only the services it has connected to, so this is also false when the switch is
 * on in Settings but the service was killed.
 */
fun isServiceRunning(context: Context): Boolean {
    val own = ComponentName(context, AntiScrollAccessibilityService::class.java)
    return context.getSystemService(AccessibilityManager::class.java)
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { info ->
            info.resolveInfo?.serviceInfo?.let { ComponentName(it.packageName, it.name) } == own
        }
}

private fun readDeviceStatus(context: Context) = DeviceStatus(
    serviceRunning = isServiceRunning(context),
    batteryUnrestricted = context.getSystemService(PowerManager::class.java)
        .isIgnoringBatteryOptimizations(context.packageName),
)

/** Rechecked while the app is in front: Android connects the service a moment after it is enabled. */
@Composable
fun rememberDeviceStatus(): State<DeviceStatus> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(readDeviceStatus(context), context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = readDeviceStatus(context)
                delay(1_000)
            }
        }
    }
}

fun openAccessibilitySettings(context: Context) =
    openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

fun openAppInfo(context: Context) = openSettings(
    context,
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
)

private fun openSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.cannot_open_settings, Toast.LENGTH_LONG).show()
    }
}
