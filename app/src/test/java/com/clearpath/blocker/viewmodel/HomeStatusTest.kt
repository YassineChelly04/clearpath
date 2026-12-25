package com.clearpath.blocker.viewmodel

import com.clearpath.blocker.data.CorePresets
import com.clearpath.blocker.engine.ClockReading
import com.clearpath.blocker.engine.LockClock
import com.clearpath.blocker.engine.Mode
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.Pause
import com.clearpath.blocker.service.Health
import com.clearpath.blocker.service.health
import com.clearpath.blocker.ui.format.Phrases
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeStatusTest {
    private val state = AppState(CorePresets.all)
    private fun headline(s: AppState, h: Health = Health.OK) = homeStatus(s, h, 6, "14:20", null).headline

    @Test fun `says what is really enforced`() {
        assertEquals("3 sites blocked", headline(state))
        assertEquals("Blocking is off", headline(state, Health.OFF))
        assertEquals("Blocking is off", headline(state, Health.NOT_CONNECTED))
        assertEquals("Nothing blocked", headline(state.copy(rules = state.rules.map { it.copy(enabled = false) })))
        assertEquals("Banners only", headline(state.copy(rules = state.rules.map { it.copy(mode = Mode.QUIET_BANNER) })))
        assertEquals("Paused", headline(state.copy(pause = Pause(1, 1))))
        val lock = LockClock.start(setOf("x"), 3_600_000, ClockReading(0, 1, null))
        assertEquals("1 site locked", headline(state.copy(lock = lock)))
        assertEquals("Blocking is off", headline(state.copy(lock = lock), Health.OFF))
    }

    @Test fun `rows are off when blocking is off`() =
        state.rules.forEach { assertEquals(RowState.OFF, rowState(it, state, enforcing = false)) }

    @Test fun `health table`() {
        assertEquals(Health.OFF, health(false, true, 9_999, null))
        assertEquals(Health.STARTING, health(true, false, 100, null))
        assertEquals(Health.NOT_CONNECTED, health(true, false, 6_000, null))
        assertEquals(Health.CANNOT_READ_BROWSER, health(true, true, 6_000, "b"))
        assertEquals(Health.OK, health(true, true, 100, null))
    }

    @Test fun phrases() {
        assertEquals(
            listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "112th"),
            listOf(1, 2, 3, 4, 11, 12, 13, 21, 112).map(Phrases::ordinal),
        )
        assertEquals("1:00:00", Phrases.countdown(3_600_000))
        assertEquals("47:12", Phrases.countdown(2_832_000))
        assertEquals("00:01", Phrases.countdown(1))
        assertEquals("23 hours 14 minutes", Phrases.spokenDuration((23 * 60 + 14) * 60_000L))
        val day = LocalDate.of(2026, 12, 25)
        assertEquals("15:42", Phrases.clockAt(LocalDateTime.of(2026, 12, 25, 15, 42), day, true))
        assertEquals("tomorrow at 3:42 PM", Phrases.clockAt(LocalDateTime.of(2026, 12, 26, 15, 42), day, false))
    }
}
