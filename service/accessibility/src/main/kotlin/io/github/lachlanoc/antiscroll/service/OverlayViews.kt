package io.github.lachlanoc.antiscroll.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.text.LineBreaker
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.ColorRes
import kotlin.math.max
import kotlin.math.min

/** Makes the views that [OverlayController] puts on screen. Plain views: a service has no Compose host. */
internal class OverlayViews(private val context: Context) {
    fun banner(message: String): TextView = TextView(context).apply {
        text = message
        textSize = 16f
        gravity = Gravity.CENTER
        maxWidth = min(context.dp(480), context.resources.displayMetrics.widthPixels - context.dp(32))
        setTextColor(context.getColor(R.color.overlay_text))
        setPadding(context.dp(22), context.dp(14), context.dp(22), context.dp(14))
        background = GradientDrawable().apply {
            setColor(context.getColor(R.color.overlay_container))
            setStroke(context.dp(1), context.getColor(R.color.overlay_outline))
            cornerRadius = context.dp(26).toFloat()
        }
        fadeIn()
    }

    /** Sized by the feed it covers, which can be small, so the text shrinks to fit. */
    fun cover(message: String): TextView = TextView(context).apply {
        text = message
        gravity = Gravity.CENTER
        setAutoSizeTextTypeUniformWithConfiguration(12, 20, 1, TypedValue.COMPLEX_UNIT_SP)
        setTextColor(context.getColor(R.color.overlay_text))
        setPadding(context.dp(24), context.dp(16), context.dp(24), context.dp(16))
        setBackgroundColor(context.getColor(R.color.overlay_background))
        isClickable = true // Swallows touches, so the feed below cannot be used.
    }

    fun headline(message: String): TextView = TextView(context).apply {
        text = message
        // Grows less than other text, so that long words still fit.
        setTextSize(TypedValue.COMPLEX_UNIT_PX, context.scaledPx(28f, maxFontScale = 1.3f))
        typeface = resources.getFont(R.font.red_hat_display)
        fontVariationSettings = "'wght' 700"
        breakStrategy = LineBreaker.BREAK_STRATEGY_BALANCED
        isAccessibilityHeading = true
        setTextColor(context.getColor(R.color.overlay_text))
    }

    fun note(message: String): TextView = TextView(context).apply {
        text = message
        textSize = 17f
        setTextColor(context.getColor(R.color.overlay_text_muted))
    }

    fun filledButton(label: String, @ColorRes color: Int, @ColorRes textColor: Int, onClick: () -> Unit): Button =
        button(label, onClick).apply {
            setTextColor(context.getColor(textColor))
            background = ripple(GradientDrawable().apply { setColor(context.getColor(color)) }, textColor)
        }

    /** Muted until it is enabled. */
    fun quietButton(label: String, onClick: () -> Unit): Button = button(label, onClick).apply {
        setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(context.getColor(R.color.overlay_text), context.getColor(R.color.overlay_text_muted)),
            ),
        )
        background = ripple(null, R.color.overlay_text)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        textSize = 16f
        isAllCaps = false
        stateListAnimator = null
        minHeight = context.dp(56)
        minimumHeight = context.dp(56)
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
        setOnClickListener { onClick() }
    }

    private fun ripple(shape: GradientDrawable?, @ColorRes color: Int): RippleDrawable {
        val radius = context.dp(28).toFloat()
        val mask = GradientDrawable().apply { setColor(context.getColor(R.color.overlay_text)) }
        shape?.cornerRadius = radius
        mask.cornerRadius = radius
        return RippleDrawable(ColorStateList.valueOf(context.getColor(color) and 0x33FFFFFF), shape, mask)
    }
}

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

private fun Context.scaledPx(size: Float, maxFontScale: Float): Float =
    size * resources.displayMetrics.density * min(resources.configuration.fontScale, maxFontScale)

private fun View.fadeIn() {
    alpha = 0f
    animate().alpha(1f).duration = 160L
}

/**
 * A ring that empties as the seconds pass. The button beneath says how long is left, so screen
 * readers skip this.
 */
@SuppressLint("ViewConstructor") // Never inflated.
internal class CountdownRingView(context: Context, private val totalSeconds: Int) : View(context) {
    private var fraction = 1f
    private var label = ""
    private var animator: ValueAnimator? = null

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.overlay_text)
        textAlign = Paint.Align.CENTER
        typeface = context.resources.getFont(R.font.red_hat_display)
        fontVariationSettings = "'wght' 700"
        fontFeatureSettings = "tnum"
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Call at the start of each second. At 0 only the empty track is left. */
    fun show(remainingSeconds: Int) {
        animator?.cancel()
        if (remainingSeconds <= 0) {
            label = ""
            fraction = 0f
            invalidate()
            return
        }
        label = remainingSeconds.toString()
        val end = (remainingSeconds - 1) / totalSeconds.toFloat()
        // With animations turned off this jumps straight to the end of each second.
        animator = ValueAnimator.ofFloat(remainingSeconds / totalSeconds.toFloat(), end).apply {
            duration = 1_000L
            interpolator = LinearInterpolator()
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        stroke.strokeWidth = size * 0.07f
        val inset = stroke.strokeWidth / 2
        val left = (width - size) / 2 + inset
        val top = (height - size) / 2 + inset
        val diameter = size - stroke.strokeWidth
        stroke.color = context.getColor(R.color.overlay_track)
        canvas.drawOval(left, top, left + diameter, top + diameter, stroke)
        if (fraction > 0f) {
            stroke.color = context.getColor(R.color.overlay_amber)
            canvas.drawArc(left, top, left + diameter, top + diameter, -90f, 360 * fraction, false, stroke)
        }
        digits.textSize = size * 0.34f
        canvas.drawText(label, width / 2f, height / 2f - (digits.ascent() + digits.descent()) / 2, digits)
    }
}

/**
 * A full-screen card: words, then an optional [ring], then [buttons] within reach of a thumb. In a
 * wide, short window the words go beside the rest. It arranges itself while being measured, so it
 * also follows a rotation, and scrolls if large text or a long message does not fit.
 */
@SuppressLint("ViewConstructor") // Never inflated.
internal class CardView(
    context: Context,
    title: String,
    words: List<View>,
    private val ring: View?,
    buttons: List<View>,
) : ScrollView(context) {
    private val wordColumn = column(words, spacing = 12)
    private val ringHolder = ring?.let { FrameLayout(context).apply { addView(it) } }
    private val actionColumn = column(listOfNotNull(ringHolder) + buttons, spacing = 8)
    private val content = LinearLayout(context).apply {
        addView(wordColumn)
        addView(actionColumn)
    }
    private data class LayoutKey(
        val width: Int,
        val height: Int,
        val insetLeft: Int,
        val insetTop: Int,
        val insetRight: Int,
        val insetBottom: Int,
        val fontScale: Float,
    )

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0
    private var lastLayout: LayoutKey? = null

    init {
        setBackgroundColor(context.getColor(R.color.overlay_background))
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        isClickable = true // Swallows touches, so nothing behind the card can be tapped.
        accessibilityPaneTitle = title // Screen readers announce it when the card appears.
        addView(content)
        fadeIn()
    }

    private fun column(views: List<View>, spacing: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        views.forEachIndexed { index, view ->
            val params = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            if (index > 0) params.topMargin = context.dp(spacing)
            addView(view, params)
        }
    }

    /** The card reaches under the system bars and any cutout, but its content keeps clear of them. */
    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setSafeArea(safe.left, safe.top, safe.right, safe.bottom)
        } else {
            setSafeArea(
                insets.systemWindowInsetLeft,
                insets.systemWindowInsetTop,
                insets.systemWindowInsetRight,
                insets.systemWindowInsetBottom,
            )
        }
        return insets
    }

    private fun setSafeArea(left: Int, top: Int, right: Int, bottom: Int) {
        if (left == insetLeft && top == insetTop && right == insetRight && bottom == insetBottom) return
        insetLeft = left
        insetTop = top
        insetRight = right
        insetBottom = bottom
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        arrange(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun arrange(width: Int, height: Int) {
        val key = LayoutKey(width, height, insetLeft, insetTop, insetRight, insetBottom, resources.configuration.fontScale)
        if (key == lastLayout) return
        lastLayout = key

        val isWide = width > height && width >= context.dp(560)
        val margin = context.dp(24)
        val sideSpace = (width - context.dp(if (isWide) 880 else 480)) / 2
        val endSpace = (height - context.dp(720)) / 2
        content.setPadding(
            max(insetLeft + margin, sideSpace),
            max(insetTop + margin, endSpace),
            max(insetRight + margin, sideSpace),
            max(insetBottom + margin, endSpace),
        )

        content.orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        wordColumn.gravity = Gravity.CENTER_VERTICAL
        actionColumn.gravity = Gravity.CENTER_VERTICAL
        if (isWide) {
            wordColumn.layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)
            actionColumn.layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = context.dp(32) }
        } else {
            // The spare height goes around the ring, or else around the words.
            wordColumn.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (ring == null) 1f else 0f)
            actionColumn.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (ring == null) 0f else 1f)
                .apply { topMargin = context.dp(24) }
        }

        if (ring != null && ringHolder != null) {
            // Smaller when large text needs the room, so that the first button stays in view.
            val scale = if (isWide) 1f else resources.configuration.fontScale.coerceIn(1f, 1.8f)
            val size = min(context.dp(200), (height * 0.36f / scale).toInt())
            ring.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            ringHolder.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, if (isWide) 0f else 1f)
                .apply { bottomMargin = context.dp(16) }
        }
    }
}
