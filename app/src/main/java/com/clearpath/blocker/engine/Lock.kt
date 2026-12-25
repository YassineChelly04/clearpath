package com.clearpath.blocker.engine

/** networkUtc comes from SystemClock.currentNetworkTimeClock() on API 33+, null when it throws or below 33. */
data class ClockReading(val elapsed: Long, val bootCount: Int, val networkUtc: Long?)

data class Lock(
    val ruleIds: Set<String>,
    val remainingMs: Long,        // as of anchorElapsed in boot bootCount
    val bootCount: Int,           // Settings.Global.BOOT_COUNT, -1 when unreadable
    val anchorElapsed: Long,
    val trustedEndUtc: Long?,     // network-time end; null until network time has been seen once
    val gapPending: Boolean = false,   // a reboot happened and the powered-off time is not credited yet
)

object LockClock {
    val DURATIONS = setOf(60 * 60_000L, 24 * 60 * 60_000L)

    fun start(ruleIds: Set<String>, durationMs: Long, c: ClockReading): Lock {
        require(durationMs in DURATIONS && ruleIds.isNotEmpty())
        return Lock(ruleIds, durationMs, c.bootCount, c.elapsed, c.networkUtc?.plus(durationMs))
    }

    /** Brings the lock up to date. Returns null when it has ended. The wall clock is never an input. */
    fun advance(lock: Lock, c: ClockReading): Lock? {
        val rebooted = (lock.bootCount >= 0 && c.bootCount >= 0 && lock.bootCount != c.bootCount) ||
            c.elapsed < lock.anchorElapsed
        val ran = if (rebooted) c.elapsed else c.elapsed - lock.anchorElapsed   // after a reboot: time since boot
        var remaining = lock.remainingMs - ran
        var gap = lock.gapPending || rebooted
        var end = lock.trustedEndUtc
        if (c.networkUtc != null) {
            if (gap && end != null) remaining = minOf(remaining, end - c.networkUtc)   // may only shorten
            gap = false
            if (end == null) end = c.networkUtc + remaining
        }
        if (remaining <= 0) return null
        return lock.copy(remainingMs = remaining, bootCount = c.bootCount, anchorElapsed = c.elapsed,
            trustedEndUtc = end, gapPending = gap)
    }
}
