package com.clearpath.blocker.service

import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.clearpath.blocker.engine.Bar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class FoundBy { ADDRESS_BAR, FALLBACK }

/** Kept in memory only, for the Tools sheet. */
data class Diagnostics(
    val browser: String? = null,
    val host: String? = null,
    val foundBy: FoundBy? = null,
    val viewId: String? = null,
    val checkedAt: Long = 0,
)

enum class Health { OFF, STARTING, NOT_CONNECTED, CANNOT_READ_BROWSER, OK }

fun health(enabledInSettings: Boolean, connected: Boolean, msSinceProcessStart: Long, blindBrowser: String?) = when {
    !enabledInSettings -> Health.OFF
    !connected && msSinceProcessStart < 5_000 -> Health.STARTING
    !connected -> Health.NOT_CONNECTED
    blindBrowser != null -> Health.CANNOT_READ_BROWSER
    else -> Health.OK
}

/** Live link from the service to the UI. Both run in one process. */
object ServiceHealth {
    private val processStart = SystemClock.elapsedRealtime()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _blind = MutableStateFlow<String?>(null)
    val blindBrowser: StateFlow<String?> = _blind.asStateFlow()

    private val _diagnostics = MutableStateFlow(Diagnostics())
    val diagnostics: StateFlow<Diagnostics> = _diagnostics.asStateFlow()

    private val detector = BlindnessDetector()

    fun setConnected(value: Boolean) {
        _connected.value = value
        if (value) {
            detector.reset()
            _blind.value = null
        }
    }

    /** Call after a browser update. */
    fun forget(pkg: String) {
        detector.forget(pkg)
        _blind.value = detector.blind
    }

    fun onRead(readings: List<Reading>) {
        for (r in readings) {
            val pkg = r.view.pkg
            val bar = r.view.bar
            detector.onRead(pkg, bar, r.foundBy != null)
            if (bar is Bar.Site) {
                _diagnostics.update { Diagnostics(pkg, bar.host, r.foundBy, r.viewId, SystemClock.elapsedRealtime()) }
            }
        }
        _blind.value = detector.blind
    }

    fun current(context: Context): Health = health(
        isEnabled(context), connected.value, SystemClock.elapsedRealtime() - processStart, blindBrowser.value,
    )

    fun isEnabled(context: Context): Boolean {
        val ours = ComponentName(context, BlockerService::class.java)
        val on = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        return on && Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == ours }
    }

    fun isBatteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
}
