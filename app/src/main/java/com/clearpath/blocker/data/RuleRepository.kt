package com.clearpath.blocker.data

import com.clearpath.blocker.engine.ActiveRule
import com.clearpath.blocker.engine.ClockReading
import com.clearpath.blocker.engine.DomainCheck
import com.clearpath.blocker.engine.Domains
import com.clearpath.blocker.engine.Lock
import com.clearpath.blocker.engine.LockClock
import com.clearpath.blocker.engine.Policy
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.LockLength
import com.clearpath.blocker.model.Outcome
import com.clearpath.blocker.model.Pause
import com.clearpath.blocker.model.SiteRule
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The single source of truth, shared by the UI and the accessibility service in one process.
 * Every change passes the lock check here, so no screen can bypass a strict lock.
 */
class RuleRepository(dir: File, private val clock: (withNetworkTime: Boolean) -> ClockReading) {

    private val file = SafeFile(dir, "state.json")
    private val _state: MutableStateFlow<AppState>
    private var lastLockSave = 0L

    /** True when saved data was unreadable and the defaults were restored. The UI clears it once shown. */
    var recovered = false

    init {
        val initial = when (val loaded = file.read(StateCodec::decode)) {
            is Loaded.Ok -> loaded.value
            Loaded.Missing -> AppState(CorePresets.all)
            Loaded.Corrupt -> {
                file.keepBadCopy()
                recovered = true
                AppState(CorePresets.all)
            }
        }
        _state = MutableStateFlow(initial)
        // Replace the bad file, so the same recovery does not happen at every start.
        if (recovered) persist(initial)
        tick()
    }

    val state: StateFlow<AppState> = _state.asStateFlow()

    /** What the service enforces: enabled rules, with the lock and pause already applied. */
    val policy: Flow<Policy> = _state.map(::policyOf).distinctUntilChanged()

    /** Brings the lock and pause up to date. Cheap; called on every bar read and every visible second. */
    @Synchronized
    fun tick() {
        val s = _state.value
        if (s.lock == null && s.pause == null) return
        // Asking for network time is a system call, so only when the lock can use it.
        val c = clock(s.lock?.let { it.trustedEndUtc == null || it.gapPending } == true)
            .let { if (s.lock != null && it.networkUtc == null && it.bootCount != s.lock.bootCount) clock(true) else it }
        var next = s
        s.pause?.let { if (it.bootCount != c.bootCount || c.elapsed >= it.untilElapsed) next = next.copy(pause = null) }
        val lock = s.lock
        if (lock != null) {
            val advanced = LockClock.advance(lock, c)
            next = if (advanced == null) finishLock(next, lock) else next.copy(lock = advanced)
            val rebooted = advanced != null && advanced.bootCount != lock.bootCount
            if (advanced != null && (rebooted || c.elapsed - lastLockSave !in 0 until LOCK_SAVE_MS)) {
                _state.value = next
                lastLockSave = c.elapsed
                persist(next)
                return
            }
        }
        if (next == s) return
        _state.value = next
        if (next.lock == null && s.lock != null || next.pause != s.pause) persist(next)
    }

    /** Sites open when the lock ends, so the locked rules switch off. */
    private fun finishLock(s: AppState, lock: Lock) = s.copy(
        rules = s.rules.map { if (it.id in lock.ruleIds) it.copy(enabled = false) else it },
        lock = null,
        lockFinished = true,
    )

    /** Saves the running countdown. Called on screen off and shutdown. */
    @Synchronized
    fun flush() {
        tick()
        if (_state.value.lock != null) persist(_state.value)
    }

    fun setEnabled(id: String, enabled: Boolean) = change { s ->
        if (s.isLocked(id)) return@change null to Outcome.LOCKED
        s.copy(
            rules = s.rules.map { if (it.id == id) it.copy(enabled = enabled) else it },
            lockFinished = s.lockFinished && !enabled,
        ) to Outcome.DONE
    }

    fun checkDomain(input: String, exceptId: String? = null): DomainCheck =
        Domains.check(input, _state.value.rules.filter { it.id != exceptId }.associate { it.id to it.domains })

    fun checkCovered(domain: String): Boolean = checkDomain(domain) is DomainCheck.AlreadyCovered

    /** Adds a new rule or replaces an existing one with the same id. */
    fun save(rule: SiteRule): Outcome = change { s ->
        if (s.isLocked(rule.id)) return@change null to Outcome.LOCKED
        val index = s.rules.indexOfFirst { it.id == rule.id }
        val preset = CorePresets.all.firstOrNull { it.id == rule.id }
        val clean = if (preset != null) rule.copy(name = preset.name, domains = preset.domains, builtIn = true)
        else {
            val domain = when (val check = checkDomain(rule.domains.firstOrNull().orEmpty(), rule.id)) {
                is DomainCheck.Ok -> check.domain
                is DomainCheck.CoversExisting -> check.domain
                else -> return@change null to Outcome.INVALID
            }
            rule.copy(name = domain, domains = setOf(domain), builtIn = false)
        }
        val rules = s.rules.toMutableList()
        if (index >= 0) rules[index] = clean else rules += clean
        s.copy(rules = rules) to Outcome.DONE
    }

    /** Returns the removed rule and its position, for Undo. Null when it is locked or cannot be deleted. */
    @Synchronized
    fun delete(id: String): Pair<Int, SiteRule>? {
        val index = _state.value.rules.indexOfFirst { it.id == id }
        val rule = _state.value.rules.getOrNull(index)?.takeIf { !it.builtIn } ?: return null
        val outcome = change { s ->
            if (s.isLocked(id)) null to Outcome.LOCKED
            else s.copy(rules = s.rules.filter { it.id != id }) to Outcome.DONE
        }
        return if (outcome == Outcome.DONE) index to rule else null
    }

    fun restore(index: Int, rule: SiteRule): Outcome = change { s ->
        if (checkDomain(rule.domains.first()) is DomainCheck.AlreadyCovered) return@change null to Outcome.INVALID
        val rules = s.rules.toMutableList()
        rules.add(index.coerceIn(0, rules.size), rule)
        s.copy(rules = rules) to Outcome.DONE
    }

    /** Rules a new lock would cover: the ones that are on, or the whole list when nothing is on. */
    fun lockTargets(): List<SiteRule> = targets(_state.value)

    private fun targets(s: AppState) = s.rules.filter { it.enabled }.ifEmpty { s.rules }

    fun startLock(length: LockLength): Outcome = change(critical = true) { s ->
        if (s.lock != null) return@change null to Outcome.LOCKED
        val ids = targets(s).mapTo(LinkedHashSet()) { it.id }
        s.copy(
            rules = s.rules.map { if (it.id in ids) it.copy(enabled = true) else it },
            lock = LockClock.start(ids, length.millis, clock(true)),
            lockTotalMs = length.millis,
            pause = null,
            lockFinished = false,
        ) to Outcome.DONE
    }

    fun dismissLockFinished() = change { it.copy(lockFinished = false) to Outcome.DONE }

    fun pauseAll(millis: Long): Outcome = change { s ->
        if (s.lock != null) return@change null to Outcome.LOCKED
        val c = clock(false)
        s.copy(pause = Pause(c.elapsed + millis, c.bootCount)) to Outcome.DONE
    }

    fun resume(): Outcome = change { it.copy(pause = null) to Outcome.DONE }

    fun replaceRules(rules: List<SiteRule>): Outcome = change { s ->
        if (s.lock != null) return@change null to Outcome.LOCKED
        s.copy(rules = rules, lockFinished = false) to Outcome.DONE
    }

    /** Disk first, then memory: if saving fails nothing changed, and the caller can say so. */
    @Synchronized
    private fun change(critical: Boolean = false, block: (AppState) -> Pair<AppState?, Outcome>): Outcome {
        tick()
        val current = _state.value
        val (next, outcome) = block(current)
        if (next == null || next == current) return outcome
        if (!persist(next)) return Outcome.SAVE_FAILED
        // Written twice for a lock, so the backup copy holds it too.
        if (critical) persist(next)
        _state.value = next
        return outcome
    }

    private fun persist(s: AppState): Boolean = runCatching { file.write(StateCodec.encode(s)) }.isSuccess

    companion object {
        private const val LOCK_SAVE_MS = 5 * 60_000L

        fun policyOf(s: AppState): Policy = Policy(
            rules = s.rules.filter { it.enabled || s.isLocked(it.id) }.map { r ->
                val active = ActiveRule(
                    r.id, r.name, r.domains, r.mode, r.message, r.pauseSeconds, r.allowTwoMinutes, r.speak,
                )
                if (s.isLocked(r.id)) active.enforcedAsLocked() else active
            },
            pausedUntil = s.pause?.untilElapsed ?: 0,
        )
    }
}
