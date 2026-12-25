package com.clearpath.blocker.service

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import com.clearpath.blocker.BlockerApp
import com.clearpath.blocker.engine.ActiveRule
import com.clearpath.blocker.engine.Effect
import com.clearpath.blocker.engine.Event
import com.clearpath.blocker.ui.format.Phrases

/**
 * Shows the block screen and the banner. Windows are never focusable: a focusable overlay would receive
 * the Back key we send to the browser. They stay between the system bars, so navigation keeps working.
 */
class OverlayHost(
    private val service: AccessibilityService,
    private val app: BlockerApp,
    private val onEvent: (Event) -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val audio = service.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).build())
        .build()

    private var block: BlockScreenView? = null
    private var banner: BannerView? = null
    private var covered = false

    fun showBlock(e: Effect.ShowBlock) {
        removeNow(banner)
        banner = null
        val existing = block?.takeIf { it.isAttachedToWindow }
        val view = existing ?: BlockScreenView(service, onEvent)
        val lock = app.rules.state.value.lock?.takeIf { e.rule.locked }
        view.bind(
            BlockContent(
                rule = e.rule,
                count = Phrases.nthToday(app.attempts.today(e.rule.id)),
                lockedUntil = lock?.let { "Locked until ${Phrases.clockIn(service, it.remainingMs)}" },
                offerCleanPage = e.offerCleanPage,
                continueAt = e.continueAt,
            ),
        )
        if (existing == null) {
            block = view
            val params = params(LayoutParams.MATCH_PARENT, "Clearpath block")
            if (!add(view, params)) {
                block = null
                // Without an overlay the site would be usable, so leave the browser instead.
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                return
            }
            runCatching { audio?.requestAudioFocus(focus) }
        }
        view.visibility = if (covered) View.GONE else View.VISIBLE
        view.shut()
    }

    fun showLeaving() {
        block?.setLeaving()
    }

    fun showBanner(rule: ActiveRule) {
        dismissBlock()
        removeNow(banner)
        val view = BannerView(service, rule, Phrases.nthToday(app.attempts.today(rule.id))) { onEvent(Event.TapBanner) }
        val params = params(LayoutParams.WRAP_CONTENT, "Clearpath banner")
        params.flags = params.flags or LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (add(view, params)) {
            banner = view
            view.enter()
        }
    }

    fun dismiss() {
        dismissBlock()
        banner?.let { v ->
            banner = null
            v.leave { removeNow(v) }
        }
    }

    private fun dismissBlock() {
        val v = block ?: return
        block = null
        runCatching { audio?.abandonAudioFocusRequest(focus) }
        v.open { removeNow(v) }
    }

    /** The notification shade opens under our window, so step aside while it is in use. */
    fun setCovered(value: Boolean) {
        if (covered == value) return
        covered = value
        block?.visibility = if (value) View.GONE else View.VISIBLE
    }

    fun destroy() {
        runCatching { audio?.abandonAudioFocusRequest(focus) }
        removeNow(block)
        removeNow(banner)
        block = null
        banner = null
    }

    /**
     * Accessibility overlays sit above the system bars, so Android does not keep them clear of the bars
     * (seen on Android 13). The free area is set by hand: status bar and navigation stay usable.
     */
    private fun place(p: LayoutParams) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val metrics = wm.maximumWindowMetrics
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            p.fitInsetsTypes = 0
            p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            p.x = bars.left
            p.y = bars.top
            p.width = metrics.bounds.width() - bars.left - bars.right
            if (p.height != LayoutParams.WRAP_CONTENT) p.height = metrics.bounds.height() - bars.top - bars.bottom
        }
    }

    /** After a rotation the free area is different. */
    fun onConfigurationChanged() {
        for (view in listOfNotNull<View>(block, banner)) {
            val p = view.layoutParams as? LayoutParams ?: continue
            place(p)
            runCatching { wm.updateViewLayout(view, p) }
        }
    }

    @android.annotation.SuppressLint("RtlHardcoded")
    private fun params(height: Int, name: String) = LayoutParams(
        LayoutParams.MATCH_PARENT, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        softInputMode = LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        windowAnimations = 0
        title = name
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        place(this)
    }

    private fun add(view: View, params: LayoutParams): Boolean =
        runCatching { wm.addView(view, params) }.onFailure { Log.w("Clearpath", "addView", it) }.isSuccess

    private fun removeNow(view: View?) {
        if (view != null) runCatching { wm.removeViewImmediate(view) }
    }
}
