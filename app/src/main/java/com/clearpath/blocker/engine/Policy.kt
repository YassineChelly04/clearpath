package com.clearpath.blocker.engine

enum class Mode { HARD_BLOCK, PAUSE_CHECK, QUIET_BANNER }

/** A rule that is switched on, after the lock has been applied to it. Built by RuleRepository. */
data class ActiveRule(
    val id: String, val name: String, val domains: Set<String>, val mode: Mode,
    val message: String = "", val pauseSeconds: Int = 5, val allowTwoMinutes: Boolean = false,
    val speak: Boolean = false, val locked: Boolean = false,
) {
    fun enforcedAsLocked() = copy(mode = Mode.HARD_BLOCK, allowTwoMinutes = false, locked = true)
}

/** pausedUntil is an elapsedRealtime value, 0 when "Pause all" is not running. It never affects locked rules. */
data class Policy(val rules: List<ActiveRule> = emptyList(), val pausedUntil: Long = 0) {
    fun match(host: String, now: Long): ActiveRule? = rules
        .filter { r -> (r.locked || now >= pausedUntil) && r.domains.any { Address.covers(it, host) } }
        .minWithOrNull(compareBy({ !it.locked }, { it.mode.ordinal }, { it.id }))   // strictest wins
}

sealed interface DomainCheck {
    data class Ok(val domain: String) : DomainCheck
    data class AlreadyCovered(val domain: String, val byRuleId: String) : DomainCheck
    data class CoversExisting(val domain: String, val ruleIds: Set<String>) : DomainCheck
    data object Invalid : DomainCheck
}

object Domains {
    private val SHARED = setOf(   // would block unrelated sites; short list on purpose, not the full Public Suffix List
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "co.nz", "co.jp", "com.br", "co.in", "co.za",
        "com.tr", "com.mx", "com.cn", "com.tn", "com.fr", "gouv.fr", "github.io", "blogspot.com", "web.app", "vercel.app",
    )
    fun check(input: String, existing: Map<String, Set<String>>): DomainCheck {
        val host = Address.hostOf(input.trim()) ?: return DomainCheck.Invalid
        val d = if (host.startsWith("www.") && host.count { it == '.' } >= 2) host.removePrefix("www.") else host
        if (d in SHARED) return DomainCheck.Invalid
        existing.entries.firstOrNull { (_, ds) -> ds.any { Address.covers(it, d) } }
            ?.let { return DomainCheck.AlreadyCovered(d, it.key) }
        val narrower = existing.filterValues { ds -> ds.any { Address.covers(d, it) } }.keys
        return if (narrower.isEmpty()) DomainCheck.Ok(d) else DomainCheck.CoversExisting(d, narrower)
    }
}
