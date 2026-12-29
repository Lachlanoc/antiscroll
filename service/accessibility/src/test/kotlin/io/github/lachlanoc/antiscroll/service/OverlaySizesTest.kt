package io.github.lachlanoc.antiscroll.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.WindowManager
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.lachlanoc.antiscroll.model.AntiScrollConfig
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp
import java.io.File
import java.time.Duration
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowWindowManagerImpl

/**
 * Lays out every overlay at a range of screen and text sizes, and checks that no text is cut off and
 * the buttons can be reached. Pictures are written to `build/reports/overlays` in this module.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], application = TestApplication::class, shadows = [ConnectedAccessibilityServiceShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverlaySizesTest(private val name: String, private val qualifiers: String, private val fontScale: Float) {
    private val longMessage = "You said you would rather finish the book on your bedside table, call your sister back, " +
        "or go outside. Is this scroll really more important than all of those things right now?"

    @Test
    fun `every overlay fits`() {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        // Otherwise each frame of the countdown ring moves the clock on, and it is over at once.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val service = Robolectric.buildService(AntiScrollAccessibilityService::class.java).create().get()
        val overlays = OverlayController(service)
        val metrics = service.resources.displayMetrics
        val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        fun shown() = Shadow.extract<ShadowWindowManagerImpl>(manager).views.single()

        fun checkCard(picture: String, mayScroll: Boolean, seconds: Long = 0) {
            passMillis(seconds * 1_000 + 300)
            val card = shown() as ScrollView
            card.layOut(metrics.widthPixels, metrics.heightPixels)
            save(card, picture)
            checkTexts(card, picture)
            card.allTexts().filterIsInstance<Button>().forEach {
                assertWithMessage("$picture: height of ${it.text}").that(it.height / metrics.density).isAtLeast(48f)
            }
            if (picture != "pause-long-message") {
                val leave = card.allTexts().filterIsInstance<Button>().first()
                val bottom = Rect().also { leave.getDrawingRect(it); card.offsetDescendantRectToMyCoords(leave, it) }.bottom
                assertWithMessage("$picture: bottom of ${leave.text}").that(bottom).isAtMost(card.height)
            }
            if (!mayScroll) {
                assertWithMessage("$picture: content height").that(card.getChildAt(0).height).isAtMost(card.height)
            }
            overlays.removeAll()
        }

        fun pause(message: String, seconds: Int) = RuleDecision.ShowAntiScrollOverlay(
            TargetApp.X_TWITTER, seconds, message, "What was the last post even about?",
        ).also { overlays.showPauseCard(it, snoozeSeconds = 120, onLeave = {}, onContinue = {}) }

        val isNormalText = fontScale == 1f
        pause(AntiScrollConfig().customMessage, seconds = 10)
        passMillis(3_100)
        assertThat(shown().allTexts().last().text.toString()).isEqualTo("Continue in 7 s")
        checkCard("pause", mayScroll = !isNormalText)
        pause(AntiScrollConfig().customMessage, seconds = 5)
        checkCard("pause-finished", mayScroll = !isNormalText, seconds = 6)
        pause(longMessage, seconds = 30)
        checkCard("pause-long-message", mayScroll = true)
        overlays.showBlockCard(TargetApp.TIKTOK, "TikTok is blocked") {}
        checkCard("block", mayScroll = !isNormalText)

        overlays.showBanner("Reels blocked by AntiScroll")
        passMillis(300)
        shown().let { banner ->
            banner.measure(
                MeasureSpec.makeMeasureSpec(metrics.widthPixels, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(metrics.heightPixels, MeasureSpec.AT_MOST),
            )
            banner.layout(0, 0, banner.measuredWidth, banner.measuredHeight)
            assertThat(banner.width).isLessThan(metrics.widthPixels)
            save(banner, "banner")
            checkTexts(banner, "banner")
        }
        overlays.removeAll()

        // A feed can be a small part of the screen, for example under a tall header.
        val coverHeight = (110 * metrics.density).toInt()
        overlays.showCover(
            RuleDecision.CoverRegion(
                TargetApp.LINKEDIN,
                SurfaceType.HOME_FEED,
                NodeBounds(0, 0, metrics.widthPixels, coverHeight),
                "Home feed blocked by AntiScroll",
            ),
        )
        shown().let { cover ->
            cover.layOut(metrics.widthPixels, coverHeight)
            save(cover, "cover")
            checkTexts(cover, "cover")
        }
        overlays.removeAll()
    }

    /** In steps of a frame: drawing holds back other work until the next one. */
    private fun passMillis(millis: Long) = repeat((millis / 16).toInt() + 1) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
    }

    private fun View.layOut(width: Int, height: Int) {
        // Twice, because text that sizes itself to its box does so after the first layout.
        repeat(2) {
            forceLayout()
            measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            layout(0, 0, width, height)
        }
    }

    private fun checkTexts(root: View, picture: String) = root.allTexts().forEach { view: TextView ->
        val layout = view.layout
        val text = view.text.toString()
        val room = view.height - view.compoundPaddingTop - view.compoundPaddingBottom
        assertWithMessage("$picture: \"$text\" height").that(layout.height).isAtMost(room + 1)
        for (line in 0 until layout.lineCount) {
            assertWithMessage("$picture: \"$text\" width").that(layout.getLineMax(line)).isAtMost(layout.width + 1f)
            val end = layout.getLineEnd(line)
            val splitsWord = end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
            assertWithMessage("$picture: \"$text\" breaks inside a word").that(splitsWord).isFalse()
        }
    }

    private fun save(view: View, picture: String) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.GRAY)
        view.draw(canvas)
        val file = File("build/reports/overlays/$name/$picture.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun sizes() = listOf(
            arrayOf<Any>("small-phone", "w320dp-h568dp-xhdpi", 1f),
            arrayOf<Any>("small-phone-text-200", "w320dp-h568dp-xhdpi", 2f),
            arrayOf<Any>("small-phone-landscape", "w568dp-h320dp-land-xhdpi", 1f),
            arrayOf<Any>("phone", "w384dp-h832dp-xhdpi", 1f),
            arrayOf<Any>("phone-landscape", "w832dp-h384dp-land-xhdpi", 1f),
            arrayOf<Any>("phone-landscape-text-200", "w832dp-h384dp-land-xhdpi", 2f),
            arrayOf<Any>("unfolded", "w673dp-h841dp-xhdpi", 1f),
            arrayOf<Any>("tablet-landscape", "w1280dp-h800dp-land-xhdpi", 1f),
        )
    }
}
