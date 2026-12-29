package io.github.lachlanoc.antiscroll.ui

import android.app.Application
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.R
import io.github.lachlanoc.antiscroll.service.R as ServiceR
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The service's overlays cannot use the Compose theme, so they have their own copy of its colors. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class OverlayColorsTest {
    @Test
    fun `colors kept outside the theme match it`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        mapOf(
            R.color.window_background to AppColors.background,
            ServiceR.color.overlay_background to AppColors.background,
            ServiceR.color.overlay_container to AppColors.surfaceContainer,
            ServiceR.color.overlay_track to AppColors.surfaceContainerHighest,
            ServiceR.color.overlay_outline to AppColors.outlineVariant,
            ServiceR.color.overlay_text to AppColors.onSurface,
            ServiceR.color.overlay_text_muted to AppColors.onSurfaceVariant,
            ServiceR.color.overlay_blue to AppColors.primary,
            ServiceR.color.overlay_on_blue to AppColors.onPrimary,
            ServiceR.color.overlay_amber to AppColors.tertiary,
            ServiceR.color.overlay_on_amber to AppColors.onTertiary,
        ).forEach { (id, themed) ->
            assertWithMessage(app.resources.getResourceEntryName(id)).that(app.getColor(id)).isEqualTo(themed.toArgb())
        }
    }
}
