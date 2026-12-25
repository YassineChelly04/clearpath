package com.clearpath.blocker.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.clearpath.blocker.R
import com.clearpath.blocker.engine.ActiveRule
import com.clearpath.blocker.engine.Event
import com.clearpath.blocker.engine.Mode
import com.clearpath.blocker.ui.theme.DesignTokens
import com.clearpath.blocker.ui.theme.DesignTokens.Leaf
import com.clearpath.blocker.ui.theme.DesignTokens.Motion
import com.clearpath.blocker.ui.theme.GateGeometry
import kotlin.math.ceil
import kotlin.math.min

data class BlockContent(
    val rule: ActiveRule,
    val count: String,
    val lockedUntil: String?,
    val offerCleanPage: Boolean,
    val continueAt: Long?,
)

private const val MAX_SCALE = 1.3f

private fun curve(v: FloatArray) = PathInterpolator(v[0], v[1], v[2], v[3])

private object OverlayType {
    private var archivo: Typeface? = null
    fun base(context: Context): Typeface =
        archivo ?: context.resources.getFont(R.font.archivo).also { archivo = it }
}

private fun TextView.archivo(sizeSp: Float, weight: Int, width: Int, color: Long = Leaf.ON, tabular: Boolean = true) {
    typeface = OverlayType.base(context)
    fontVariationSettings = "'wght' $weight, 'wdth' $width"
    if (tabular) fontFeatureSettings = "tnum"
    // All overlay text stops growing at 1.3, so message and buttons always fit on one screen.
    val metrics = resources.displayMetrics
    setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeSp * metrics.density * min(resources.configuration.fontScale, MAX_SCALE))
    setTextColor(color.toInt())
    includeFontPadding = false
}

private fun fill(rest: Long, pressed: Long) = StateListDrawable().apply {
    setExitFadeDuration(Motion.PRESS_OUT)
    addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(pressed.toInt()))
    addState(intArrayOf(), ColorDrawable(rest.toInt()))
}

/** One leaf of the full-screen gate. Draws itself with a rectangle and small triangles only. */
private class LeafLayout(context: Context, private val first: Boolean) : FrameLayout(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (if (first) Leaf.TOP else Leaf.BOTTOM).toInt() }
    private val path = Path()

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val g = ScreenGate(w.toFloat(), h.toFloat(), resources.displayMetrics.density)
        val shoulder = g.shoulder
        val tip = g.tip
        path.rewind()
        if (g.landscape) {
            if (first) {
                polygon(0f, 0f, shoulder, 0f, tip, h / 2f, shoulder, h.toFloat(), 0f, h.toFloat())
            } else {
                polygon(w.toFloat(), 0f, shoulder - 1, 0f, tip - 1, h / 2f, shoulder - 1, h.toFloat(), w.toFloat(), h.toFloat())
            }
        } else {
            if (first) {
                polygon(0f, 0f, w.toFloat(), 0f, w.toFloat(), shoulder, w / 2f, tip, 0f, shoulder)
            } else {
                polygon(0f, h.toFloat(), 0f, shoulder - 1, w / 2f, tip - 1, w.toFloat(), shoulder - 1, w.toFloat(), h.toFloat())
            }
        }
    }

    private fun polygon(vararg p: Float) {
        path.moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
        path.close()
    }

    override fun onDraw(canvas: Canvas) = canvas.drawPath(path, paint)
}

/** Where the two full-screen leaves meet. */
private class ScreenGate(w: Float, h: Float, density: Float) {
    val landscape = h < 480 * density && w > h
    val tip = if (landscape) 0.58f * w else 0.625f * h
    val shoulder = tip - (if (landscape) h else w) / 2f * DesignTokens.MITRE
}

class BlockScreenView(context: Context, private val onEvent: (Event) -> Unit) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private val fontScale = min(resources.configuration.fontScale, MAX_SCALE)
    private val motion = ValueAnimator.areAnimatorsEnabled()

    private val back = LeafLayout(context, first = false)
    private val front = LeafLayout(context, first = true)
    private val texts = column()
    private val actions = column()
    private val site = TextView(context).apply { archivo(17f, 600, 100) }
    private val message = TextView(context).apply {
        archivo(52f, 680, 112)
        letterSpacing = -0.02f
        setLineSpacing(0f, 1f)
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
    }
    private val count = TextView(context).apply { archivo(20f, 450, 100) }
    private val lockLine = TextView(context).apply { archivo(17f, 600, 100) }
    private val primary = Button(context)
    private val home = secondary("Home") { onEvent(Event.TapHome) }
    private val allow = secondary("Allow 2 min") { onEvent(Event.TapAllow) }
    private val proceed = ContinueButton(context) { tap { onEvent(Event.TapContinue) } }
    private val secondRow = LinearLayout(context)

    private var content: BlockContent? = null
    private var leaving = false
    private var shownAt = 0L
    private var isShut = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(back, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(front, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        texts.gravity = Gravity.BOTTOM
        texts.addView(message, line())
        texts.addView(count, line(12))
        texts.addView(lockLine, line(4))
        front.addView(site)
        front.addView(texts)

        primary.apply {
            archivo(17f, 600, 100, Leaf.INK_ON)
            background = fill(Leaf.ON, Leaf.ON_PRESSED)
            stateListAnimator = null
            isAllCaps = false
            minHeight = dp(64)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { tap { onEvent(if (content?.offerCleanPage == true) Event.TapCleanPage else Event.TapBack) } }
        }
        actions.gravity = Gravity.BOTTOM
        actions.addView(primary, line())
        secondRow.orientation = LinearLayout.HORIZONTAL
        secondRow.addView(home, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        secondRow.addView(allow, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(secondRow, line(8))
        actions.addView(proceed, line(8))
        back.addView(actions)
        visibility = View.VISIBLE
    }

    /** Swallow every touch, so nothing reaches the page underneath. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = true

    private fun dp(v: Int) = (v * density + 0.5f).toInt()
    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun line(top: Int = 0) =
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun secondary(label: String, action: () -> Unit) = Button(context).apply {
        text = label
        archivo(17f, 600, 100)
        background = fill(Leaf.BOTTOM, Leaf.RIGHT)
        stateListAnimator = null
        isAllCaps = false
        minHeight = dp(56)
        minWidth = 0
        setOnClickListener { tap(action) }
    }

    /** Taps in the first moments were aimed at the page, not at our buttons. */
    private fun tap(action: () -> Unit) {
        if (!leaving && SystemClock.uptimeMillis() - shownAt >= IGNORE_TAPS_MS) action()
    }

    fun bind(c: BlockContent) {
        content = c
        leaving = false
        val name = c.rule.name
        site.visibility = if (c.offerCleanPage) View.GONE else View.VISIBLE
        site.text = name
        message.text = if (c.offerCleanPage) "Still on $name" else c.rule.message
        count.text = if (c.offerCleanPage) "Go back didn\u2019t leave the page." else c.count
        lockLine.text = c.lockedUntil
        lockLine.visibility = if (c.lockedUntil != null) View.VISIBLE else View.GONE
        primary.text = if (c.offerCleanPage) "Open a clean page" else "Go back"
        val paused = c.rule.mode == Mode.PAUSE_CHECK && c.continueAt != null
        secondRow.visibility = if (paused) View.GONE else View.VISIBLE
        proceed.visibility = if (paused) View.VISIBLE else View.GONE
        if (paused) proceed.start(c.continueAt!!, c.rule.pauseSeconds * 1000L, motion)
        allow.visibility = if (c.rule.allowTwoMinutes && !c.rule.locked) View.VISIBLE else View.GONE
        setButtonsEnabled(true)
        if (Build.VERSION.SDK_INT >= 28) accessibilityPaneTitle = "$name blocked"
        if (width > 0) arrange(width, height)
    }

    fun setLeaving() {
        leaving = true
        if (content?.offerCleanPage != true) primary.text = "Going back\u2026"
        setButtonsEnabled(false)
    }

    private fun setButtonsEnabled(on: Boolean) = listOf(primary, home, allow, proceed).forEach { it.isEnabled = on }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { arrange(w, h) }
        if (!isShut) placeOpen(w, h)
    }

    /** Text lives on the first leaf, buttons on the second, in both orientations. */
    private fun arrange(w: Int, h: Int) {
        if (w == 0 || h == 0) return
        val g = ScreenGate(w.toFloat(), h.toFloat(), density)
        val margin = dp(24)
        val shoulder = g.shoulder.toInt()
        val textWidth: Int
        val textHeight: Int
        if (g.landscape) {
            textWidth = shoulder - margin * 2
            textHeight = h - margin * 2
            site.layoutParams = LayoutParams(textWidth, LayoutParams.WRAP_CONTENT).apply { setMargins(margin, margin, 0, 0) }
            texts.layoutParams = LayoutParams(textWidth, textHeight).apply { setMargins(margin, margin, 0, 0) }
            actions.layoutParams = LayoutParams(w - g.tip.toInt() - margin * 2, h - margin * 2).apply {
                gravity = Gravity.END
                setMargins(0, margin, margin, 0)
            }
        } else {
            textWidth = w - margin * 2
            textHeight = shoulder - dp(12) - dp(32)
            site.layoutParams = LayoutParams(textWidth, LayoutParams.WRAP_CONTENT).apply { setMargins(margin, dp(32), 0, 0) }
            texts.layoutParams = LayoutParams(textWidth, textHeight).apply { setMargins(margin, dp(32), 0, 0) }
            actions.layoutParams = LayoutParams(textWidth, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM
                setMargins(margin, 0, 0, margin)
            }
        }
        // Room the other lines really need at this text size.
        val spec = MeasureSpec.makeMeasureSpec(textWidth, MeasureSpec.AT_MOST)
        val used = listOf(site, count, lockLine).filter { it.visibility == View.VISIBLE }.sumOf {
            it.measure(spec, MeasureSpec.UNSPECIFIED)
            it.measuredHeight + dp(12)
        }
        fitMessage(textWidth, textHeight - used - dp(8))
    }

    /** Largest size at which no word breaks and the text stays within its lines. */
    private fun fitMessage(width: Int, height: Int) {
        val text = message.text.toString()
        val paint = TextPaint(message.paint)
        val scaled = density * fontScale
        val size = SIZES.firstOrNull { s ->
            paint.textSize = s * scaled
            val wordFits = text.split(' ').all { paint.measureText(it) <= width }
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setIncludePad(false).build()
            wordFits && layout.height <= height && layout.lineCount <= if (s <= 28f) 5 else 3
        } ?: SIZES.last()
        message.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scaled)
    }

    private fun placeOpen(w: Int, h: Int) {
        val g = ScreenGate(w.toFloat(), h.toFloat(), density)
        if (g.landscape) {
            front.translationX = -g.tip
            back.translationX = w - g.shoulder
        } else {
            front.translationY = -g.tip
            back.translationY = h - g.shoulder
        }
    }

    /** Both leaves travel in together and meet, carrying their content. */
    fun shut() {
        if (isShut) return
        shownAt = SystemClock.uptimeMillis()
        if (width == 0) {
            addOnLayoutChangeListener(object : OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    if (r - l == 0) return
                    removeOnLayoutChangeListener(this)
                    closeLeaves()
                }
            })
        } else {
            closeLeaves()
        }
    }

    private fun closeLeaves() {
        if (isShut) return
        isShut = true
        val time = if (motion) Motion.OVERLAY_IN else 0L
        if (motion) placeOpen(width, height)
        for (leaf in listOf(front, back)) {
            if (time == 0L) {
                leaf.translationX = 0f
                leaf.translationY = 0f
            } else {
                leaf.animate().translationX(0f).translationY(0f).setDuration(time)
                    .setInterpolator(curve(Motion.ENTER)).withLayer().start()
            }
        }
        postDelayed({ message.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }, time)
    }

    fun open(done: () -> Unit) {
        leaving = true
        setButtonsEnabled(false)
        if (!motion || width == 0 || visibility != View.VISIBLE) {
            done()
            return
        }
        val g = ScreenGate(width.toFloat(), height.toFloat(), density)
        val exit = curve(Motion.EXIT)
        front.animate().translationX(if (g.landscape) -g.tip else 0f).translationY(if (g.landscape) 0f else -g.tip)
            .setDuration(Motion.OVERLAY_OUT).setInterpolator(exit).withLayer().start()
        back.animate().translationX(if (g.landscape) width - g.shoulder else 0f)
            .translationY(if (g.landscape) 0f else height - g.shoulder)
            .setDuration(Motion.OVERLAY_OUT).setInterpolator(exit).withLayer().start()
        // A plain delay, not an animation callback: the window must go away even if a frame is dropped.
        postDelayed({ done() }, Motion.OVERLAY_OUT)
    }

    private companion object {
        const val IGNORE_TAPS_MS = 350L
        val SIZES = floatArrayOf(52f, 44f, 36f, 28f)
    }
}

/** "Continue" behind its own small gate, which opens as the wait runs out. Uses real time, not an animator. */
private class ContinueButton(context: Context, onTap: () -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val leaf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Leaf.DEEP.toInt() }
    private val path = Path()
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = OverlayType.base(context)
        fontVariationSettings = "'wght' 600, 'wdth' 100"
        fontFeatureSettings = "tnum"
        textSize = 17f * this@ContinueButton.resources.displayMetrics.density * min(resources.configuration.fontScale, MAX_SCALE)
        color = Leaf.ON.toInt()
        textAlign = Paint.Align.CENTER
    }
    private var endsAt = 0L
    private var total = 1L
    private var smooth = true
    private var settledAt = 0L
    private var ready = false

    init {
        setBackgroundColor(Leaf.TOP.toInt())
        isClickable = true
        isFocusable = true
        setOnClickListener { if (remaining() == 0L) onTap() }
    }

    fun start(continueAt: Long, totalMs: Long, smooth: Boolean) {
        endsAt = continueAt
        total = totalMs.coerceAtLeast(1)
        this.smooth = smooth
        // The leaf travels as a cached layer; redrawing inside it would repaint the whole layer.
        settledAt = SystemClock.elapsedRealtime() + Motion.OVERLAY_IN
        val seconds = ceil(remaining() / 1000.0).toInt()
        contentDescription = "Continue, available in $seconds seconds"
        ready = false
        invalidate()
    }

    @Suppress("DEPRECATION")
    private fun announceReady() = announceForAccessibility("You can continue")

    private fun remaining() = (endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
        maxOf((56 * density).toInt(), (label.textSize * 2).toInt()),
    )

    override fun onDraw(canvas: Canvas) {
        val left = remaining()
        val seconds = ceil(left / 1000.0).toLong()
        val f = if (smooth) left.toFloat() / total else seconds * 1000f / total
        val w = width.toFloat()
        val h = height.toFloat()
        if (left > 0) {
            val g = GateGeometry(w, h, 0f, 0f, f)
            path.rewind()
            path.moveTo(0f, 0f)
            path.lineTo(g.left, 0f)
            path.lineTo(g.left + g.mitre, h / 2)
            path.lineTo(g.left, h)
            path.lineTo(0f, h)
            path.close()
            path.moveTo(w, 0f)
            path.lineTo(g.right, 0f)
            path.lineTo(g.right + g.mitre, h / 2)
            path.lineTo(g.right, h)
            path.lineTo(w, h)
            path.close()
            canvas.drawPath(path, leaf)
        }
        if (left == 0L && !ready) {
            ready = true
            contentDescription = "Continue"
            announceReady()
        }
        val text = if (seconds > 0) "Continue in $seconds" else "Continue"
        canvas.drawText(text, w / 2, h / 2 - (label.ascent() + label.descent()) / 2, label)
        if (left > 0) {
            val settling = settledAt - SystemClock.elapsedRealtime()
            if (smooth && settling > 0) postInvalidateDelayed(settling)
            else if (smooth) postInvalidateOnAnimation() else postInvalidateDelayed(left % 1000 + 1)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isEnabled = isEnabled && remaining() == 0L
    }
}

/** Four-second strip under the status bar. The page stays usable. */
class BannerView(context: Context, rule: ActiveRule, count: String, onTap: () -> Unit) : LinearLayout(context) {
    private val motion = ValueAnimator.areAnimatorsEnabled()
    private val panel = LinearLayout(context)

    init {
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()
        orientation = VERTICAL
        panel.orientation = VERTICAL
        panel.setBackgroundColor(Leaf.TOP.toInt())
        panel.setPadding(dp(16), dp(12), dp(16), dp(12))
        panel.gravity = Gravity.CENTER_VERTICAL
        panel.minimumHeight = dp(76)
        panel.addView(TextView(context).apply {
            archivo(17f, 600, 100)
            text = rule.message
        })
        panel.addView(TextView(context).apply {
            archivo(14f, 450, 100)
            text = context.getString(R.string.banner_line, rule.name, count.replaceFirstChar { it.lowercase() })
            setPadding(0, dp(4), 0, 0)
        })
        addView(panel, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        panel.setOnClickListener { onTap() }
    }

    fun enter() {
        if (!motion) return
        panel.translationY = -76 * resources.displayMetrics.density
        panel.animate().translationY(0f).setDuration(Motion.BANNER_IN).setInterpolator(curve(Motion.ENTER)).start()
    }

    fun leave(done: () -> Unit) {
        if (!motion) {
            done()
            return
        }
        panel.animate().translationY(-panel.height.toFloat()).setDuration(Motion.BANNER_OUT)
            .setInterpolator(curve(Motion.EXIT)).start()
        postDelayed({ done() }, Motion.BANNER_OUT)
    }
}
