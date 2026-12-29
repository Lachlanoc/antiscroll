package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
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
