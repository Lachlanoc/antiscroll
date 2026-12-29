package io.github.lachlanoc.antiscroll

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.io.File
import org.junit.Test

/** Runs against the merged manifest of the variant under test; see `app/build.gradle.kts`. */
class MergedManifestPrivacyGuardTest {
    private val mergedManifest = File(
        checkNotNull(System.getProperty("antiscroll.mergedManifest")) { "Merged manifest not provided; run through Gradle" },
    )

    @Test
    fun `merged manifest has no unexpected permissions`() {
        assertThat(mergedManifest.inputStream().use(ManifestPrivacyGuard::findViolations)).isEmpty()
    }

    @Test
    fun `only the supported apps can be looked up`() {
        assertThat(mergedManifest.inputStream().use(ManifestPrivacyGuard::findQueries))
            .containsExactlyElementsIn(TargetApp.entries.flatMap { it.packageNames })
    }

    @Test
    fun `guard sees broader queries too`() {
        val manifest = manifestWith(
            "<queries><package android:name=\"com.example\" />" +
                "<intent><action android:name=\"android.intent.action.MAIN\" /></intent></queries>",
        )
        assertThat(ManifestPrivacyGuard.findQueries(manifest.byteInputStream())).containsExactly("com.example", "<intent>")
    }

    @Test
    fun `the file checked really is the merged manifest`() {
        val content = mergedManifest.readText()

        assertThat(content).contains("package=\"io.github.lachlanoc.antiscroll\"")
        // Declared only in :service:accessibility, so its presence proves library manifests were merged.
        assertThat(content).contains("io.github.lachlanoc.antiscroll.service.AntiScrollAccessibilityService")
    }

    @Test
    fun `guard catches each forbidden permission wherever it is declared`() {
        val declarations = listOf<(String) -> String>(
            { "<uses-permission android:name=\"$it\" />" },
            { "<uses-permission-sdk-23 android:name=\"$it\" />" },
            { "<application><receiver android:name=\".R\" android:permission=\"$it\" /></application>" },
        )
        for (permission in ManifestPrivacyGuard.FORBIDDEN_PERMISSIONS) {
            for (declaration in declarations) {
                val manifest = manifestWith(declaration(permission))
                assertWithMessage(manifest).that(findIn(manifest)).containsExactly(permission)
            }
        }
    }

    @Test
    fun `guard catches any request that is not allowlisted`() {
        for (name in listOf("READ_SMS", "QUERY_ALL_PACKAGES", "ACCESS_COARSE_LOCATION", "VIBRATE")) {
            val permission = "android.permission.$name"
            assertThat(findIn(manifestWith("<uses-permission android:name=\"$permission\" />"))).containsExactly(permission)
        }
    }

    @Test
    fun `guard ignores component protection and comments`() {
        val service = "<service android:name=\".S\" android:permission=\"android.permission.BIND_ACCESSIBILITY_SERVICE\" />"
        assertThat(findIn(manifestWith("<application>$service</application>"))).isEmpty()
        assertThat(findIn(manifestWith("<!-- android.permission.INTERNET -->"))).isEmpty()
    }

    private fun manifestWith(body: String) =
        "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">$body</manifest>"

    private fun findIn(manifest: String) = ManifestPrivacyGuard.findViolations(manifest.byteInputStream())
}
