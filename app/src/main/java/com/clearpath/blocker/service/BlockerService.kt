package com.clearpath.blocker.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Browser
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.clearpath.blocker.BlockerApp
import com.clearpath.blocker.engine.BlockEngine
import com.clearpath.blocker.engine.Bar
import com.clearpath.blocker.engine.Effect
import com.clearpath.blocker.engine.Event
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Thin Android shell around [BlockEngine]. It reads the screen, feeds the engine, and carries out what
 * the engine decides. All decisions live in the engine, which is tested without Android.
 */
class BlockerService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val engine = BlockEngine()
    private val reader = BrowserReader(this)
    private val app by lazy { BlockerApp.from(this) }
    private val power by lazy { getSystemService(PowerManager::class.java) }

    private var scope: CoroutineScope? = null
    private var thread: HandlerThread? = null
    private var readerHandler: Handler? = null
    private var overlay: OverlayHost? = null
    private var speech: SpeechCuePlayer? = null

    private var reading = false
    private var readAgain = false
    private var lastReadAt = 0L
    private var failures = 0
    private var browserInFront = false
    private val cleanPageTried = HashSet<String>()
    private val browserVersions = HashMap<String, Long>()

    private val now get() = SystemClock.elapsedRealtime()
    private val wake = Runnable { requestRead() }
    private val settleRead = Runnable { requestRead() }

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    app.rules.flush()
                    feed(Event.ScreenOff)
                }
                Intent.ACTION_SHUTDOWN -> app.rules.flush()
                else -> requestRead()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        stopEverything()
        thread = HandlerThread("bar-reader").also {
            it.start()
            readerHandler = Handler(it.looper)
        }
        overlay = OverlayHost(this, app) { feed(it) }
        speech = SpeechCuePlayer(this)
        registerReceiver(
            screenEvents,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SHUTDOWN)
            },
        )
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { s ->
            s.launch { app.rules.policy.collect { feed(Event.PolicyChanged(it)) } }
        }
        ServiceHealth.setConnected(true)
        setBrowserInFront(false, force = true)
        requestRead()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        // A crash here would leave the phone unprotected, so nothing may escape.
        runCatching {
            when (e.eventType) {
                AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                    requestRead()
                    settle()
                }
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> if (e.packageName?.toString() !in NOISE) {
                    requestRead()
                    settle()
                }
                else -> if (e.packageName?.toString() in BrowserRegistry.browsers) requestRead()
            }
        }.onFailure { Log.w(TAG, "event", it) }
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onConfigurationChanged()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopEverything()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }

    private fun stopEverything() {
        ServiceHealth.setConnected(false)
        if (scope != null) runCatching { unregisterReceiver(screenEvents) }
        scope?.cancel()
        scope = null
        main.removeCallbacksAndMessages(null)
        reading = false
        readAgain = false
        overlay?.destroy()
        overlay = null
        speech?.release()
        speech = null
        thread?.quitSafely()
        thread = null
        readerHandler = null
    }

    /** At most one read per [READ_GAP_MS], and the last change is always read. */
    private fun requestRead() {
        if (reading) {
            readAgain = true
            return
        }
        main.removeCallbacks(startRead)
        main.postDelayed(startRead, (lastReadAt + READ_GAP_MS - now).coerceAtLeast(0))
    }

    private val startRead = object : Runnable {
        override fun run() {
            val handler = readerHandler ?: return
            if (reading) return
            reading = true
            lastReadAt = now
            handler.post {
                val result = runCatching { reader.read() }.getOrNull()
                main.post {
                    reading = false
                    if (scope != null) onRead(result)
                    if (readAgain) {
                        readAgain = false
                        requestRead()
                    }
                }
            }
        }
    }

    private fun onRead(result: ScreenReading?) {
        if (power?.isInteractive == false) return
        app.rules.tick()
        if (result == null && ++failures < MAX_FAILURES) {
            feed(Event.ReadFailed)
            return
        }
        // After many failures in a row, let go rather than trap the phone behind a block screen.
        failures = 0
        val browsers = result?.browsers.orEmpty()
        overlay?.setCovered(result?.shadeOpen == true)
        if (!browserInFront) browsers.forEach { checkForUpdate(it.view.pkg) }
        setBrowserInFront(browsers.isNotEmpty())
        ServiceHealth.onRead(browsers)
        for (b in browsers) {
            val host = (b.view.bar as? Bar.Site)?.host ?: continue
            if (engine.isIdle && host != "google.com") cleanPageTried -= b.view.pkg
        }
        feed(Event.Observed(browsers.map { it.view }))
    }

    /** A browser update can rename the address bar, so what we learned about it no longer holds. */
    private fun checkForUpdate(pkg: String) {
        val time = runCatching { packageManager.getPackageInfo(pkg, 0).lastUpdateTime }.getOrNull() ?: return
        val before = browserVersions.put(pkg, time)
        if (before != null && before != time) {
            ServiceHealth.forget(pkg)
            readerHandler?.post { reader.forget(pkg) }
        }
    }

    private fun feed(event: Event) {
        val decision = engine.on(event, now)
        decision.effects.forEach { effect ->
            runCatching { perform(effect) }.onFailure { Log.w(TAG, "effect", it) }
        }
        main.removeCallbacks(wake)
        decision.wakeAt?.let { main.postDelayed(wake, (it - now).coerceAtLeast(0)) }
    }

    private fun perform(e: Effect) {
        when (e) {
            is Effect.ShowBlock -> overlay?.showBlock(e)
            is Effect.ShowLeaving -> overlay?.showLeaving()
            is Effect.ShowBanner -> overlay?.showBanner(e.rule)
            Effect.Dismiss -> {
                overlay?.dismiss()
                speech?.stop()
            }
            Effect.PressBack -> performGlobalAction(GLOBAL_ACTION_BACK)
            Effect.PressHome -> performGlobalAction(GLOBAL_ACTION_HOME)
            is Effect.OpenCleanPage -> openCleanPage(e.pkg)
            is Effect.CountAttempt -> app.attempts.add(e.ruleId)
            is Effect.Speak -> speech?.say(e.rule.message)
        }
    }

    /**
     * Way out of a blocked tab that Back cannot leave. The browser itself opens the page; this app has no
     * internet access. The second try skips about:blank in case the browser ignored it.
     */
    private fun openCleanPage(pkg: String) {
        val neutral = if (app.rules.checkCovered("google.com")) "https://example.com/" else "https://www.google.com/"
        val urls = if (cleanPageTried.add(pkg)) listOf("about:blank", neutral) else listOf(neutral)
        for (url in urls) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(Browser.EXTRA_APPLICATION_ID, packageName)
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    /** Extra reads after a window change: a browser that has just opened has no address text yet. */
    private fun settle() {
        main.removeCallbacks(settleRead)
        for (ms in SETTLE_MS) main.postDelayed(settleRead, ms)
    }

    /** Content events are subscribed only while a browser is on screen. This is the main battery saving. */
    private fun setBrowserInFront(front: Boolean, force: Boolean = false) {
        if (front == browserInFront && !force) return
        val info = serviceInfo ?: return
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            if (front) {
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
            } else {
                0
            }
        runCatching { serviceInfo = info }.onSuccess { browserInFront = front }
    }

    private companion object {
        const val TAG = "Clearpath"
        const val READ_GAP_MS = 200L
        const val MAX_FAILURES = 10
        val SETTLE_MS = longArrayOf(300, 800, 1600)
        val NOISE = setOf("com.clearpath.blocker", "com.android.systemui", "com.samsung.android.honeyboard", null)
    }
}
