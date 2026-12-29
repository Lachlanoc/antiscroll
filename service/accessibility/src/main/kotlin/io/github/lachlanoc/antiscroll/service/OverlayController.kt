package io.github.lachlanoc.antiscroll.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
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
    private val views = OverlayViews(context)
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
    val isBlockCardShowing: Boolean get() = isCardShowing && !isPauseCardShowing

    private val hideBanner = Runnable { removeBanner() }
    private var countdown: Runnable? = null

    fun showBanner(message: String) {
        removeBanner()
        val view = views.banner(message)
        val params = overlayParams(WRAP_CONTENT, WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = context.dp(72)
        }
        if (attach(view, params)) {
            banner = view
            handler.postDelayed(hideBanner, BANNER_MILLIS)
        }
    }

    /** Shows, moves or updates the cover. Returns true only when it newly appears for this surface. */
    @SuppressLint("RtlHardcoded") // The bounds are screen coordinates, which do not mirror.
    fun showCover(decision: RuleDecision.CoverRegion): Boolean {
        val bounds = clampToScreen(decision.bounds)
        if (bounds == null) {
            hideCover()
            return false
        }
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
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
        val view = views.cover(decision.message)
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
    fun showBlockCard(app: TargetApp, message: String, onLeave: () -> Unit): Boolean {
        val leave = views.filledButton(leaveLabel(app), R.color.overlay_blue, R.color.overlay_on_blue, onLeave)
        return showCard(CardView(context, message, words = listOf(views.headline(message)), ring = null, buttons = listOf(leave)))
    }

    fun showPauseCard(
        decision: RuleDecision.ShowAntiScrollOverlay,
        snoozeSeconds: Int,
        onLeave: () -> Unit,
        onContinue: () -> Unit,
    ): Boolean {
        val leaveButton =
            views.filledButton(leaveLabel(decision.app), R.color.overlay_amber, R.color.overlay_on_amber, onLeave)
        val continueButton = views.quietButton("", onContinue).apply { isEnabled = false }
        val ring = CountdownRingView(context, decision.countdownSeconds)
        val root = CardView(
            context,
            title = decision.message,
            words = listOfNotNull(views.headline(decision.message), decision.recallPrompt?.let(views::note)),
            ring = ring,
            buttons = listOf(leaveButton, continueButton),
        )
        if (!showCard(root)) return false
        isPauseCardShowing = true
        startCountdown(continueButton, ring, decision.countdownSeconds, snoozeSeconds)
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

    private fun leaveLabel(app: TargetApp) = context.getString(R.string.overlay_leave_app, app.displayName)

    private fun startCountdown(button: Button, ring: CountdownRingView, seconds: Int, snoozeSeconds: Int) {
        var remaining = seconds
        val tick = object : Runnable {
            override fun run() {
                ring.show(remaining)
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

    private fun showCard(root: View): Boolean {
        hideCard()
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

    /**
     * Clamps untrusted node bounds to the display and rejects empty/inverted rectangles. Clamping
     * before subtracting also prevents signed-int overflow and avoids -1/-2 (`MATCH_PARENT`/`WRAP_CONTENT`).
     */
    private fun clampToScreen(bounds: NodeBounds): NodeBounds? {
        val (screenWidth, screenHeight) = screenSize()
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val left = bounds.left.coerceIn(0, screenWidth)
        val top = bounds.top.coerceIn(0, screenHeight)
        val right = bounds.right.coerceIn(0, screenWidth)
        val bottom = bounds.bottom.coerceIn(0, screenHeight)
        if (right <= left || bottom <= top) return null
        return NodeBounds(left, top, right, bottom)
    }

    private fun screenSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) return bounds.width() to bounds.height()
        }
        val size = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay?.getRealSize(size)
        if (size.x > 0 && size.y > 0) return size.x to size.y
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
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
}
