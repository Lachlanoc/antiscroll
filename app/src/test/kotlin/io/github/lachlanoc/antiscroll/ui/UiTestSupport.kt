package io.github.lachlanoc.antiscroll.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import io.github.lachlanoc.antiscroll.service.AntiScrollAccessibilityService
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Registers the empty activity that hosts the UI under test, and sets up the screen before it starts. */
class HostActivityRule(private val qualifiers: String? = null, private val fontScale: Float = 1f) : ExternalResource() {
    override fun before() {
        qualifiers?.let(RuntimeEnvironment::setQualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }
}

/** Makes Android report AntiScroll's accessibility service as connected. The UI notices within a second. */
fun setServiceRunning(context: Context) {
    val resolved = ResolveInfo().apply {
        serviceInfo = ServiceInfo().apply {
            packageName = context.packageName
            name = AntiScrollAccessibilityService::class.java.name
        }
    }
    val info = AccessibilityServiceInfo()
    AccessibilityServiceInfo::class.java.getDeclaredField("mResolveInfo")
        .apply { isAccessible = true }
        .set(info, resolved)
    shadowOf(context.getSystemService(AccessibilityManager::class.java)).setEnabledAccessibilityServiceList(listOf(info))
}
