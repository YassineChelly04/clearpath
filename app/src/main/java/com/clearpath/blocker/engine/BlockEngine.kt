package com.clearpath.blocker.engine

/** One visible browser window. The shell builds these from AccessibilityService.getWindows(). */
data class BrowserView(val pkg: String, val focused: Boolean, val bar: Bar)

sealed interface Event {
    /** The window list was read. Empty = positively no supported browser on screen. */
    data class Observed(val views: List<BrowserView>) : Event
    data object ReadFailed : Event                 // window list or roots not available: keep everything as it is
    data class PolicyChanged(val policy: Policy) : Event
    data object ScreenOff : Event
    data object TapBack : Event
    data object TapHome : Event
    data object TapCleanPage : Event
    data object TapAllow : Event
    data object TapContinue : Event
    data object TapBanner : Event
}

sealed interface Effect {
    data class ShowBlock(val rule: ActiveRule, val offerCleanPage: Boolean, val continueAt: Long?) : Effect
    data class ShowLeaving(val rule: ActiveRule) : Effect      // same window, buttons disabled
    data class ShowBanner(val rule: ActiveRule) : Effect
    data object Dismiss : Effect
    data object PressBack : Effect
    data object PressHome : Effect
    data class OpenCleanPage(val pkg: String) : Effect
    data class CountAttempt(val ruleId: String) : Effect
    data class Speak(val rule: ActiveRule) : Effect
}

/** wakeAt: the shell must read the windows again at this elapsedRealtime even if no event arrives. Null = sleep. */
data class Decision(val effects: List<Effect>, val wakeAt: Long?)

/** Pure state machine. Single-threaded: every call comes from the service's main thread. */
class BlockEngine(private var policy: Policy = Policy()) {

    private sealed interface State {
        data object Idle : State
        data class Blocking(
            val rule: ActiveRule, val pkg: String, val focused: Boolean, val fromMemory: Boolean,
            val continueAt: Long?, val absentSince: Long? = null,
        ) : State
        data class Leaving(val rule: ActiveRule, val pkg: String, val via: Via, val since: Long, val deadline: Long) : State
        data class Banner(val rule: ActiveRule, val pkg: String, val until: Long) : State
    }
    private enum class Via { BACK, HOME, CLEAN_PAGE }

    /** What we remember about one browser. A "visit" is a stay on one rule's sites in one browser. */
    private class Memory {
        var awaySince: Long? = null         // when this browser was last seen to be off screen
        var lastHost: String? = null
        var visitRule: String? = null
        var visitPass: String? = null       // rule id passed with "Continue anyway", or whose banner was shown
        var trapped = false                 // Go back did not help here
    }

    private var state: State = State.Idle
    private val memory = HashMap<String, Memory>()
    private val timedPass = HashMap<String, Long>()     // rule id -> until ("Allow 2 min")
    private val lastBlockedSeen = HashMap<String, Long>()
    private var views: List<BrowserView> = emptyList()

    val isIdle get() = state is State.Idle

    fun on(event: Event, now: Long): Decision {
        val out = ArrayList<Effect>()
        when (event) {
            is Event.Observed -> { views = reduce(event.views, now); observe(now, out) }
            Event.ReadFailed -> return Decision(out, now + if (state is State.Idle) RETRY_IDLE else RETRY_ACTIVE)
            is Event.PolicyChanged -> {
                val before = policy.rules.associateBy { it.id }
                policy = event.policy
                // A pass was given under the old rule. A lock, a new mode or switching the site back on ends it.
                policy.rules.filter { it.locked || before[it.id]?.mode != it.mode }.forEach { r ->
                    timedPass -= r.id
                    memory.values.forEach { if (it.visitPass == r.id) it.visitPass = null }
                }
                observe(now, out)
            }
            Event.ScreenOff -> { dismiss(out); views = emptyList(); markAway(now); return Decision(out, null) }
            Event.TapBack -> (state as? State.Blocking)?.let { s ->
                // Back is a key event that goes to the focused window. In split screen that may be the other app.
                if (s.focused) leave(s, Via.BACK, LEAVE_MS, Effect.PressBack, now, out)
                else leave(s, Via.HOME, LEAVE_MS, Effect.PressHome, now, out)
            }
            Event.TapHome -> (state as? State.Blocking)?.let { leave(it, Via.HOME, LEAVE_MS, Effect.PressHome, now, out) }
            Event.TapCleanPage -> (state as? State.Blocking)?.let {
                leave(it, Via.CLEAN_PAGE, CLEAN_PAGE_MS, Effect.OpenCleanPage(it.pkg), now, out)
            }
            Event.TapAllow -> (state as? State.Blocking)?.let { s ->
                if (s.rule.allowTwoMinutes && !s.rule.locked && s.rule.mode == Mode.HARD_BLOCK) {
                    timedPass[s.rule.id] = now + ALLOW_MS
                    dismiss(out)
                }
            }
            Event.TapContinue -> (state as? State.Blocking)?.let { s ->
                if (s.continueAt != null && now >= s.continueAt) {
                    memory[s.pkg]?.visitPass = s.rule.id
                    dismiss(out)
                }
            }
            Event.TapBanner -> if (state is State.Banner) dismiss(out)
        }
        return Decision(out, nextWake(now))
    }

    /** One view per browser: popups of the same app have no bar, and two windows of one app can be side by side. */
    private fun reduce(all: List<BrowserView>, now: Long): List<BrowserView> =
        all.groupBy { it.pkg }.map { (_, vs) ->
            vs.minBy { v ->
                when (val b = v.bar) {
                    is Bar.Site -> if (policy.match(b.host, now) != null) 0 else 2
                    Bar.Editing -> 1
                    Bar.NoSite -> 3
                    Bar.Unreadable -> 4
                    Bar.Absent -> 5
                }
            }
        }

    private fun observe(now: Long, out: MutableList<Effect>) {
        var hit: Triple<ActiveRule, BrowserView, Boolean>? = null
        markAway(now)
        for (v in views) {
            val m = memory.getOrPut(v.pkg) { Memory() }
            if (now - (m.awaySince ?: now) > AWAY_MS) { m.lastHost = null; m.visitRule = null; m.visitPass = null }
            m.awaySince = null
            when (val b = v.bar) {
                is Bar.Site -> {
                    m.lastHost = b.host
                    val rule = policy.match(b.host, now)
                    if (rule == null) endVisit(m) else {
                        if (m.visitRule != rule.id) {
                            m.visitRule = rule.id
                            m.visitPass = null
                            val seen = lastBlockedSeen[rule.id]
                            if (seen == null || now - seen > RECOUNT_MS) out += Effect.CountAttempt(rule.id)
                        }
                        lastBlockedSeen[rule.id] = now
                        if (!passed(rule, m, now) && hit == null) hit = Triple(rule, v, false)
                    }
                }
                Bar.NoSite -> { m.lastHost = null; endVisit(m) }
                // A hidden toolbar keeps the last known site, so an expired pass is still enforced.
                Bar.Absent -> if (state is State.Idle || state is State.Banner) {
                    m.lastHost?.let { policy.match(it, now) }?.takeIf { !passed(it, m, now) }
                        ?.let { if (hit == null) hit = Triple(it, v, true) }
                }
                Bar.Editing, Bar.Unreadable -> Unit
            }
        }
        when (val s = state) {
            State.Idle -> hit?.let { trigger(it, now, out) }
            is State.Banner -> when {
                hit != null -> trigger(hit, now, out)
                now >= s.until || stillOnSite(s.pkg) == false -> dismiss(out)
            }
            is State.Blocking -> observeBlocking(s, hit, now, out)
            is State.Leaving -> observeLeaving(s, hit, now, out)
        }
    }

    private fun observeBlocking(s: State.Blocking, hit: Triple<ActiveRule, BrowserView, Boolean>?, now: Long, out: MutableList<Effect>) {
        if (hit != null) {
            // Same rule, unchanged: do not touch the window. Otherwise redraw for the new rule or the edited one.
            if (hit.first == s.rule && hit.second.pkg == s.pkg)
                state = s.copy(focused = hit.second.focused, absentSince = null, fromMemory = false)
            else trigger(hit, now, out)
            return
        }
        val bar = views.firstOrNull { it.pkg == s.pkg }?.bar
        when (bar) {
            null -> dismiss(out)                                // the browser is gone
            is Bar.Site, Bar.NoSite -> dismiss(out)             // another page, or the rule was switched off
            Bar.Editing, Bar.Unreadable -> Unit
            Bar.Absent -> {
                if (policy.rules.none { it.id == s.rule.id }) { dismiss(out); return }
                // The page under a full overlay cannot be scrolled, so a bar that stays away means a new screen.
                val since = s.absentSince ?: now
                if (!s.fromMemory && now - since >= ABSENT_RELEASE_MS) { memory[s.pkg]?.let(::forget); dismiss(out) }
                else state = s.copy(absentSince = since)
            }
        }
    }

    private fun observeLeaving(s: State.Leaving, hit: Triple<ActiveRule, BrowserView, Boolean>?, now: Long, out: MutableList<Effect>) {
        val m = memory[s.pkg]
        val bar = views.firstOrNull { it.pkg == s.pkg }?.bar
        when {
            bar == null -> {                                    // left the browser
                if (s.via == Via.BACK) m?.trapped = true        // the blocked tab is still there next time
                if (hit != null) trigger(hit, now, out) else dismiss(out)
            }
            hit != null && hit.second.pkg == s.pkg -> if (now >= s.deadline) {
                if (s.via != Via.HOME) m?.trapped = true
                trigger(hit, now, out)
            }
            hit != null -> trigger(hit, now, out)
            bar is Bar.Site || bar is Bar.NoSite || bar is Bar.Editing -> dismiss(out)
            bar is Bar.Absent && now - s.since >= LEAVE_ABSENT_MS -> { m?.let(::forget); dismiss(out) }
            // An unreadable bar may still be the blocked page: wait longer, but never hold the screen forever.
            bar is Bar.Unreadable && now >= s.deadline + UNREADABLE_MS -> dismiss(out)
        }
    }

    private fun trigger(hit: Triple<ActiveRule, BrowserView, Boolean>, now: Long, out: MutableList<Effect>) {
        val (rule, view, fromMemory) = hit
        val m = memory.getValue(view.pkg)
        val again = (state as? State.Leaving)?.rule?.id == rule.id
        if (rule.mode == Mode.QUIET_BANNER) {
            m.visitPass = rule.id
            state = State.Banner(rule, view.pkg, now + BANNER_MS)
            out += Effect.ShowBanner(rule)
        } else {
            val continueAt = if (rule.mode == Mode.PAUSE_CHECK) now + rule.pauseSeconds * 1000L else null
            state = State.Blocking(rule, view.pkg, view.focused, fromMemory, continueAt)
            out += Effect.ShowBlock(rule, m.trapped, continueAt)
        }
        if (rule.speak && !again) out += Effect.Speak(rule)
    }

    private fun leave(s: State.Blocking, via: Via, ms: Long, action: Effect, now: Long, out: MutableList<Effect>) {
        state = State.Leaving(s.rule, s.pkg, via, now, now + ms)
        out += Effect.ShowLeaving(s.rule)
        out += action
    }

    private fun stillOnSite(pkg: String): Boolean? = when (val b = views.firstOrNull { it.pkg == pkg }?.bar) {
        null, Bar.NoSite -> false
        is Bar.Site -> memory[pkg]?.visitRule != null
        else -> null
    }

    private fun passed(rule: ActiveRule, m: Memory, now: Long) =
        !rule.locked && (m.visitPass == rule.id || (timedPass[rule.id] ?: 0) > now)

    private fun endVisit(m: Memory) { m.visitRule = null; m.visitPass = null; m.trapped = false }
    private fun forget(m: Memory) { m.lastHost = null; endVisit(m) }

    private fun markAway(now: Long) = memory.forEach { (pkg, m) ->
        if (m.awaySince == null && views.none { it.pkg == pkg }) m.awaySince = now
    }

    private fun dismiss(out: MutableList<Effect>) {
        if (state !is State.Idle) out += Effect.Dismiss
        state = State.Idle
    }

    private fun nextWake(now: Long): Long? {
        val times = ArrayList<Long>()
        when (val s = state) {
            State.Idle -> Unit
            is State.Blocking -> times += now + BLOCKING_POLL_MS
            is State.Leaving -> times += now + LEAVING_POLL_MS
            is State.Banner -> times += s.until
        }
        if (views.isNotEmpty()) {
            times += now + WATCHDOG_MS
            timedPass.values.filterTo(times) { it > now }
            if (policy.pausedUntil > now) times += policy.pausedUntil
        }
        return times.minOrNull()?.coerceAtLeast(now + 1)
    }

    companion object {
        const val LEAVE_MS = 1_500L            // the cooldown after Go back
        const val CLEAN_PAGE_MS = 3_000L
        const val LEAVE_ABSENT_MS = 600L
        const val UNREADABLE_MS = 3_000L
        const val ABSENT_RELEASE_MS = 1_500L
        const val AWAY_MS = 30_000L            // longer away than this ends the visit
        const val RECOUNT_MS = 10_000L
        const val ALLOW_MS = 120_000L
        const val BANNER_MS = 4_000L
        const val WATCHDOG_MS = 3_000L
        const val BLOCKING_POLL_MS = 1_000L
        const val LEAVING_POLL_MS = 250L
        const val RETRY_ACTIVE = 300L
        const val RETRY_IDLE = 1_000L
    }
}
