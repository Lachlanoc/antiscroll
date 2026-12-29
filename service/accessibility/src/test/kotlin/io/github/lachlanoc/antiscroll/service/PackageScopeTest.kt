package io.github.lachlanoc.antiscroll.service

import com.google.common.truth.Truth.assertThat
import io.github.lachlanoc.antiscroll.model.AntiScrollSettings
import io.github.lachlanoc.antiscroll.model.TargetApp
import org.junit.Test

class PackageScopeTest {
    private val ownPackage = "io.github.lachlanoc.antiscroll"

    @Test
    fun `falls back to our own package because empty means every app`() {
        assertThat(scopedPackageNames(AntiScrollSettings(), ownPackage)).asList().containsExactly(ownPackage)
    }

    @Test
    fun `contains only the enabled apps`() {
        val defaults = AntiScrollSettings()
        val youtube = defaults.appConfigs.getValue(TargetApp.YOUTUBE).copy(enabled = true)
        val settings = defaults.copy(appConfigs = defaults.appConfigs + (TargetApp.YOUTUBE to youtube))

        assertThat(scopedPackageNames(settings, ownPackage)).asList().containsExactly("com.google.android.youtube")
    }
}
