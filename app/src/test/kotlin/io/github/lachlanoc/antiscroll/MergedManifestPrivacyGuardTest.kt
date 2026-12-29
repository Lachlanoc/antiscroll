package io.github.lachlanoc.antiscroll

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/** Runs against the merged manifest of the variant under test; see `app/build.gradle.kts`. */
class MergedManifestPrivacyGuardTest {
    private val mergedManifest = File(
        checkNotNull(System.getProperty("antiscroll.mergedManifest")) { "Merged manifest not provided; run through Gradle" },
    )

    @Test
    fun `merged manifest has no forbidden permissions`() {
        assertThat(mergedManifest.inputStream().use(ManifestPrivacyGuard::findForbidden)).isEmpty()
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
    fun `guard ignores harmless permissions and comments`() {
        assertThat(findIn(manifestWith("<uses-permission android:name=\"android.permission.VIBRATE\" />"))).isEmpty()
        assertThat(findIn(manifestWith("<!-- android.permission.INTERNET -->"))).isEmpty()
    }

    private fun manifestWith(body: String) =
        "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">$body</manifest>"

    private fun findIn(manifest: String) = ManifestPrivacyGuard.findForbidden(manifest.byteInputStream())
}
