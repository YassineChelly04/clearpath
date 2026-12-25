package com.clearpath.blocker.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockClockTest {
    private val hour = 3_600_000L
    private val lock = LockClock.start(setOf("ig"), hour, ClockReading(1_000, 5, null))
    private fun left(l: Lock, elapsed: Long, boot: Int, net: Long? = null) =
        LockClock.advance(l, ClockReading(elapsed, boot, net))?.remainingMs

    @Test fun `counts down and ends exactly at zero`() {
        assertEquals(hour - 1_000, left(lock, 2_000, 5))
        assertEquals(1L, left(lock, 1_000 + hour - 1, 5))
        assertNull(left(lock, 1_000 + hour, 5))
    }

    @Test fun `reboot keeps the lock`() {
        assertEquals(hour - 300, left(lock, 300, 6))
        assertEquals(hour - 9_000, left(lock, 9_000, 6))
        assertEquals(hour - 300, left(lock.copy(bootCount = -1), 300, -1))
    }

    @Test fun `powered-off time is credited only from network time`() {
        val l = LockClock.start(setOf("ig"), hour, ClockReading(1_000, 5, 1_000_000))
        val after = LockClock.advance(l, ClockReading(300, 6, null))!!
        assertTrue(after.gapPending)
        assertEquals(hour - 500_000, left(after, 400, 6, 1_500_000))
        assertNull(left(after, 400, 6, 1_000_000 + hour))
    }

    @Test fun `network time cannot shorten a lock within one boot`() {
        val l = LockClock.start(setOf("ig"), hour, ClockReading(1_000, 5, 1_000_000))
        assertEquals(hour - 1_000, left(l, 2_000, 5, 99_000_000))
    }
}
