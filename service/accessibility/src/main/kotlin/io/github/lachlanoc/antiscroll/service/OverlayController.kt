package io.github.lachlanoc.antiscroll.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.lachlanoc.antiscroll.model.NodeBounds
import io.github.lachlanoc.antiscroll.model.RuleDecision
import io.github.lachlanoc.antiscroll.model.SurfaceType
import io.github.lachlanoc.antiscroll.model.TargetApp

internal const val BANNER_MILLIS = 1_800L
private const val SECOND_MILLIS = 1_000L

/**
 * Owns every window the service draws: at most one banner, one region cover and one full-screen card.
 *
 * None of them takes focus. Android leaves fully covered, unfocused windows out of `getWindows()`,
 * so a focused card would hide the app behind it from the foreground check. Main thread only.
 */
internal class OverlayController(service: AccessibilityService) {
    // Must come from the service itself: its window token is what allows accessibility overlays.
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val context = ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault)
    private val handler = Handler(Looper.getMainLooper())

    private class Cover(val app: TargetApp, val surface: SurfaceType, val view: TextView, var bounds: NodeBounds) {
        var isAttached = true
    }

    private var banner: View? = null
    private var cover: Cover? = null
    private var card: View? = null

    val isCardShowing: Boolean get() = card != null
    var isPauseCardShowing = false
        private set

    private val hideBanner = Runnable { removeBanner() }
    private var countdown: Runnable? = null

    fun showBanner(message: String) {
        removeBanner()
        val view = text(message, sizeSp = 16f).apply {
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable().apply {
                setColor(CARD_COLOR)
                cornerRadius = dp(24).toFloat()
            }
        }
        val params = overlayParams(WRAP_CONTENT, WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(72)
        }
        if (attach(view, params)) {
            banner = view
            handler.postDelayed(hideBanner, BANNER_MILLIS)
        }
    }

    /** Shows, moves or updates the cover. Returns true only when it newly appears for this surface. */
    @SuppressLint("RtlHardcoded") // The bounds are screen coordinates, which do not mirror.
    fun showCover(decision: RuleDecision.CoverRegion): Boolean {
        val bounds = decision.bounds
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        // Not only pointless: WindowManager reads -1 and -2 as "match parent" and "wrap content".
        if (width <= 0 || height <= 0) {
            hideCover()
            return false
        }
        val params = overlayParams(width, height).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = bounds.left
            y = bounds.top
        }

        val current = cover
        if (current != null && current.app == decision.app && current.surface == decision.surface) {
            if (current.view.text.toString() != decision.message) current.view.text = decision.message
            if (!current.isAttached) {
                current.isAttached = attach(current.view, params)
            } else if (current.bounds != bounds && !tryWindowCall { windowManager.updateViewLayout(current.view, params) }) {
                hideCover() // The window is gone. The next decision makes a new one.
            }
            current.bounds = bounds
            return false
        }

        hideCover()
        val view = text(decision.message, sizeSp = 18f).apply {
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(CARD_COLOR)
            isClickable = true // Swallows touches, so the feed below cannot be used.
        }
        if (!attach(view, params)) return false
        cover = Cover(decision.app, decision.surface, view, bounds)
        return true
    }

    fun hideCover() {
        suspendCover()
        cover = null
    }

    /** Hides the cover until the next [showCover], which does not count as newly appearing. */
    fun suspendCover() {
        val current = cover ?: return
        if (current.isAttached) detach(current.view)
        current.isAttached = false
    }

    /** Returns whether the card is now showing. */
    fun showBlockCard(message: String, onLeave: () -> Unit): Boolean =
        showCard(listOf(text(message, sizeSp = 24f), leaveButton(onLeave)))

    fun showPauseCard(
        decision: RuleDecision.ShowAntiScrollOverlay,
        snoozeSeconds: Int,
        onLeave: () -> Unit,
        onContinue: () -> Unit,
    ): Boolean {
        val continueButton = button("", onContinue).apply { isEnabled = false }
        val views = listOfNotNull(
            text(decision.message, sizeSp = 24f),
            decision.recallPrompt?.let { text(it, sizeSp = 18f) },
            leaveButton(onLeave),
            continueButton,
        )
        if (!showCard(views)) return false
        isPauseCardShowing = true
        startCountdown(continueButton, decision.countdownSeconds, snoozeSeconds)
        return true
    }

    fun hideCard() {
        countdown?.let(handler::removeCallbacks)
        countdown = null
        isPauseCardShowing = false
        card?.let(::detach)
        card = null
    }

    fun removeAll() {
        removeBanner()
        hideCover()
        hideCard()
    }

    private fun startCountdown(button: Button, seconds: Int, snoozeSeconds: Int) {
        var remaining = seconds
        val tick = object : Runnable {
            override fun run() {
                if (remaining > 0) {
                    button.text = context.getString(R.string.overlay_continue_locked, remaining)
                    remaining--
                    handler.postDelayed(this, SECOND_MILLIS)
                } else {
                    button.text = if (snoozeSeconds % 60 == 0) {
                        context.getString(R.string.overlay_continue_minutes, snoozeSeconds / 60)
                    } else {
                        context.getString(R.string.overlay_continue_seconds, snoozeSeconds)
                    }
                    button.isEnabled = true
                }
            }
        }
        countdown = tick
        tick.run()
    }

    private fun showCard(views: List<View>): Boolean {
        hideCard()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(48), dp(32), dp(48))
            views.forEach { view ->
                addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(16) })
            }
        }
        // Scrolls, so the buttons stay reachable in landscape or with large text.
        val root = ScrollView(context).apply {
            setBackgroundColor(CARD_COLOR)
            isFillViewport = true
            isClickable = true // Swallows touches, so nothing behind the card can be tapped.
            addView(column)
        }
        val params = overlayParams(MATCH_PARENT, MATCH_PARENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Leave the three-button navigation bar uncovered. This is empty with gesture navigation.
            params.fitInsetsTypes = WindowInsets.Type.tappableElement()
            params.fitInsetsSides =
                WindowInsets.Side.LEFT or WindowInsets.Side.RIGHT or WindowInsets.Side.BOTTOM
        }
        if (!attach(root, params)) return false
        card = root
        return true
    }

    private fun overlayParams(width: Int, height: Int, extraFlags: Int = 0) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            extraFlags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        // Positions are screen coordinates, so system bars and cutouts must not shift the window.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun attach(view: View, params: WindowManager.LayoutParams): Boolean =
        tryWindowCall { windowManager.addView(view, params) }

    private fun detach(view: View) {
        tryWindowCall { windowManager.removeViewImmediate(view) }
    }

    /** False if the system has already taken the window, or the service's window token, away. */
    private inline fun tryWindowCall(call: () -> Unit): Boolean = try {
        call()
        true
    } catch (_: WindowManager.BadTokenException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun removeBanner() {
        handler.removeCallbacks(hideBanner)
        banner?.let(::detach)
        banner = null
    }

    private fun leaveButton(onLeave: () -> Unit) = button(context.getString(R.string.overlay_leave_app), onLeave)

    private fun button(label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun text(message: String, sizeSp: Float) = TextView(context).apply {
        text = message
        textSize = sizeSp
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        val CARD_COLOR = Color.rgb(0x14, 0x16, 0x1C)
    }
}
