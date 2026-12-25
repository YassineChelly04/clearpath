package com.clearpath.blocker.engine

import com.clearpath.blocker.engine.Bar.Absent
import com.clearpath.blocker.engine.Bar.Editing
import com.clearpath.blocker.engine.Bar.NoSite
import com.clearpath.blocker.engine.Bar.Site
import com.clearpath.blocker.engine.Event.Observed
import com.clearpath.blocker.engine.Event.PolicyChanged
import com.clearpath.blocker.engine.Event.ScreenOff
import com.clearpath.blocker.engine.Event.TapAllow
import com.clearpath.blocker.engine.Event.TapBack
import com.clearpath.blocker.engine.Event.TapBanner
import com.clearpath.blocker.engine.Event.TapCleanPage
import com.clearpath.blocker.engine.Event.TapContinue
import com.clearpath.blocker.engine.Event.TapHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private const val SAMSUNG = "com.sec.android.app.sbrowser"
private val ig = ActiveRule("ig", "Instagram", setOf("instagram.com", "threads.com"), Mode.HARD_BLOCK, allowTwoMinutes = true)
private val fb = ActiveRule("fb", "Facebook", setOf("facebook.com", "fb.com"), Mode.PAUSE_CHECK)
private val x = ActiveRule("x", "X", setOf("x.com", "twitter.com"), Mode.QUIET_BANNER)

private fun on(host: String, focused: Boolean = true) = seen(Site(host), focused)
private fun seen(bar: Bar, focused: Boolean = true) = Observed(listOf(BrowserView(SAMSUNG, focused, bar)))
private val gone = Observed(emptyList())

/** Drives the engine with a fake clock and writes its effects as short text. */
private class Run(policy: Policy = Policy(listOf(ig, fb, x))) {
    private val engine = BlockEngine(policy)
    var time = 1_000L
    var wake: Long? = null

    fun send(event: Event, after: Long = 100): String {
        time += after
        val d = engine.on(event, time)
        wake = d.wakeAt
        return d.effects.joinToString(",") {
            when (it) {
                is Effect.ShowBlock -> "Block(${it.rule.id}${if (it.offerCleanPage) ",clean" else ""}${if (it.continueAt != null) ",wait" else ""})"
                is Effect.ShowLeaving -> "Leaving"
                is Effect.ShowBanner -> "Banner(${it.rule.id})"
                is Effect.CountAttempt -> "Count(${it.ruleId})"
                is Effect.OpenCleanPage -> "Open"
                is Effect.Speak -> "Speak"
                else -> it.toString()
            }
        }
    }

    fun expect(want: String, event: Event, after: Long = 100) = assertEquals("at $time after $event", want, send(event, after))
}

class BlockEngineTest {
    @Test fun `blocks once, without flicker, and keeps polling`() = with(Run()) {
        expect("Count(ig),Block(ig)", on("www.instagram.com"))
        expect("", on("instagram.com"))
        assertEquals(time + 1000, wake)
        expect("", Event.ReadFailed)
        expect("", seen(Editing))
    }

    @Test fun `typing never triggers in any mode`() = with(Run()) {
        repeat(5) { expect("", seen(Editing)) }
    }

    @Test fun `go back holds the block through the cooldown, then releases`() = with(Run()) {
        send(on("instagram.com"))
        expect("Leaving,PressBack", TapBack)
        expect("", on("instagram.com"), 500)
        expect("", TapBack)
        expect("Dismiss", on("google.com"), 200)
        expect("", on("google.com"))
    }

    @Test fun `back that fails offers a clean page and is not counted again`() = with(Run()) {
        send(on("instagram.com"))
        send(TapBack)
        expect("Block(ig,clean)", on("instagram.com"), 1500)
        expect("Leaving,Open", TapCleanPage)
        expect("Dismiss", seen(NoSite), 800)
        expect("Count(ig),Block(ig)", on("instagram.com"), 20_000)
    }

    @Test fun `back that closes the browser marks the tab as trapped`() = with(Run()) {
        send(on("instagram.com"))
        send(TapBack)
        expect("Dismiss", gone)
        assertNull(wake)
        expect("Block(ig,clean)", on("instagram.com"), 5_000)
        send(TapHome)
        expect("Dismiss", gone)
        expect("Count(ig),Block(ig,clean)", on("instagram.com"), 60_000)
    }

    @Test fun `allow two minutes ends even with the toolbar hidden`() = with(Run()) {
        send(on("instagram.com"))
        expect("Dismiss", TapAllow)
        expect("", on("instagram.com"), 60_000)
        expect("", seen(Absent), 30_000)
        expect("Block(ig)", seen(Absent), 31_000)
        expect("", seen(Absent), 5_000)
        expect("Dismiss", on("example.com"))
    }

    @Test fun `a bar that stays away releases a normal block`() = with(Run()) {
        send(on("instagram.com"))
        expect("", seen(Absent))
        expect("Dismiss", seen(Absent), 1_600)
        expect("", seen(Absent), 1_600)
    }

    @Test fun `pause check waits its full time and lasts one visit`() = with(Run()) {
        expect("Count(fb),Block(fb,wait)", on("facebook.com"))
        expect("", TapContinue, 1_000)
        expect("Dismiss", TapContinue, 4_000)
        expect("", on("m.facebook.com"), 20_000)
        send(gone)
        expect("", on("facebook.com"), 20_000)
        send(gone)
        expect("Count(fb),Block(fb,wait)", on("facebook.com"), 40_000)
    }

    @Test fun `banner shows once for four seconds`() = with(Run()) {
        expect("Count(x),Banner(x)", on("x.com"))
        expect("", on("x.com"), 3_000)
        expect("Dismiss", on("x.com"), 1_000)
        expect("", on("x.com"), 9_000)
        expect("Count(ig),Block(ig)", on("instagram.com"))
    }

    @Test fun `banner can be tapped away`() = with(Run()) {
        send(on("x.com"))
        expect("Dismiss", TapBanner)
        expect("", on("x.com"))
    }

    @Test fun `starting a lock cancels passes and removes the exception`() = with(Run()) {
        send(on("instagram.com"))
        send(TapAllow)
        expect("Block(ig)", PolicyChanged(Policy(listOf(ig.enforcedAsLocked()), time + 999_999)))
        expect("", TapAllow)
        expect("Dismiss", PolicyChanged(Policy()))
    }

    @Test fun `making a site stricter or switching it back on ends a pass`() = with(Run()) {
        send(on("facebook.com")); expect("Dismiss", TapContinue, 5_000)
        expect("", PolicyChanged(Policy(listOf(ig, fb.copy(message = "New words"), x))))
        expect("Block(fb)", PolicyChanged(Policy(listOf(ig, fb.copy(mode = Mode.HARD_BLOCK), x))))
        send(gone, 40_000); send(on("instagram.com")); expect("Dismiss", TapAllow)
        expect("", PolicyChanged(Policy(listOf(fb, x))))
        expect("Block(ig)", PolicyChanged(Policy(listOf(ig, fb, x))))
    }

    @Test fun `locked pause and banner rules become hard blocks`() = with(Run(Policy(listOf(fb, x).map { it.enforcedAsLocked() }))) {
        expect("Count(fb),Block(fb)", on("facebook.com"))
        expect("", TapContinue, 60_000)
        expect("Count(x),Block(x)", on("x.com"))
    }

    @Test fun `split screen uses home when the browser is not focused`() = with(Run()) {
        send(on("instagram.com", focused = false))
        expect("Leaving,PressHome", TapBack)
    }

    @Test fun `the blocked window wins over a popup of the same browser`() = with(Run()) {
        val two = Observed(listOf(BrowserView(SAMSUNG, true, Absent), BrowserView(SAMSUNG, false, Site("instagram.com"))))
        expect("Count(ig),Block(ig)", two)
        expect("Count(fb),Block(fb,wait)", on("facebook.com"))
    }

    @Test fun `screen off dismisses and stops timers, short breaks are not recounted`() = with(Run()) {
        send(on("instagram.com"))
        expect("Dismiss", ScreenOff)
        assertNull(wake)
        expect("Block(ig)", on("instagram.com"), 5_000)
        send(ScreenOff)
        expect("Count(ig),Block(ig)", on("instagram.com"), 40_000)
    }

    @Test fun `quick redirects are one attempt`() = with(Run()) {
        send(on("instagram.com"))
        send(on("example.com"))
        expect("Block(ig)", on("instagram.com"), 2_000)
        send(on("example.com"))
        expect("Count(ig),Block(ig)", on("instagram.com"), 11_000)
    }

    @Test fun `a timer is always pending while something is shown`() = with(Run()) {
        send(on("instagram.com")); assertNotNull(wake)
        send(TapBack); assertNotNull(wake)
        send(on("x.com"), 2_000); assertNotNull(wake)
        send(gone); assertNull(wake)
    }

    @Test fun `spoken cue plays once`() = with(Run(Policy(listOf(ig.copy(speak = true))))) {
        expect("Count(ig),Block(ig),Speak", on("instagram.com"))
        send(TapBack)
        expect("Block(ig,clean)", on("instagram.com"), 1_500)
    }

    @Test fun `an unreadable bar after go back does not expose the page`() = with(Run()) {
        send(on("instagram.com"))
        send(TapBack)
        expect("", seen(Bar.Unreadable), 700)
        expect("", Event.ReadFailed)
        expect("Block(ig,clean)", on("instagram.com"), 1_000)
        send(TapBack)
        expect("Dismiss", seen(Bar.Unreadable), 4_600)
    }

    @Test fun `a slow home press is not blamed on go back`() = with(Run()) {
        send(on("instagram.com"))
        send(TapHome)
        expect("Block(ig)", on("instagram.com"), 1_600)
    }

    @Test fun `pause all ending blocks a site whose toolbar is hidden`() = with(Run(Policy(listOf(ig), 50_000))) {
        expect("", on("instagram.com"))
        expect("Block(ig)", seen(Absent), 50_000)
    }
}
