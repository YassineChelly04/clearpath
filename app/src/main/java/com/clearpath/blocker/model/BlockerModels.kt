package com.clearpath.blocker.model

import com.clearpath.blocker.engine.Lock
import com.clearpath.blocker.engine.Mode

const val DEFAULT_MESSAGE = "Not right now."
const val MAX_MESSAGE = 80
val QUICK_MESSAGES = listOf(DEFAULT_MESSAGE, "Close this tab.", "Is this intentional?")
val PAUSE_CHOICES = listOf(3, 5, 8, 10)

/** One entry in the list: a core site with a fixed domain cluster, or a custom website. */
data class SiteRule(
    val id: String,
    val name: String,
    val domains: Set<String>,
    val builtIn: Boolean = false,
    val enabled: Boolean = true,
    val mode: Mode = Mode.HARD_BLOCK,
    val message: String = DEFAULT_MESSAGE,
    val pauseSeconds: Int = 5,
    val allowTwoMinutes: Boolean = false,
    val speak: Boolean = false,
)

/** "Pause all". Counts elapsedRealtime, so changing the clock has no effect and a reboot ends it. */
data class Pause(val untilElapsed: Long, val bootCount: Int)

data class AppState(
    val rules: List<SiteRule>,
    val lock: Lock? = null,
    /** Full length of the running lock, for the progress bolt. */
    val lockTotalMs: Long = 0,
    val pause: Pause? = null,
    /** True after a lock ran out, until the user acknowledges it or switches a site on. */
    val lockFinished: Boolean = false,
) {
    fun isLocked(ruleId: String) = lock != null && ruleId in lock.ruleIds
}

enum class LockLength(val millis: Long, val label: String) {
    HOUR(60 * 60_000L, "60 minutes"),
    DAY(24 * 60 * 60_000L, "1 day"),
}

/** Outcome of a change. The repository, not the UI, is what enforces the lock. */
enum class Outcome { DONE, LOCKED, INVALID, SAVE_FAILED }
