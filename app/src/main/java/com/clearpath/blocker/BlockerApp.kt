package com.clearpath.blocker

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.clearpath.blocker.data.AttemptStore
import com.clearpath.blocker.data.RuleRepository
import com.clearpath.blocker.engine.ClockReading
import java.util.concurrent.Executors

/** Owns the two singletons that the UI and the accessibility service share. */
class BlockerApp : Application() {
    val rules: RuleRepository by lazy { RuleRepository(noBackupFilesDir, ::readClock) }
    val attempts: AttemptStore by lazy { AttemptStore(noBackupFilesDir, Executors.newSingleThreadExecutor()) }

    private fun readClock(withNetworkTime: Boolean) = ClockReading(
        elapsed = SystemClock.elapsedRealtime(),
        bootCount = runCatching { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1),
        networkUtc = if (withNetworkTime && Build.VERSION.SDK_INT >= 33) {
            runCatching { SystemClock.currentNetworkTimeClock().millis() }.getOrNull()
        } else {
            null
        },
    )

    companion object {
        fun from(context: Context) = context.applicationContext as BlockerApp
    }
}
