package com.clearpath.blocker.viewmodel

import com.clearpath.blocker.engine.Mode
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.SiteRule
import com.clearpath.blocker.service.Health
import com.clearpath.blocker.ui.format.Phrases

enum class RowState(val word: String, val closed: Float, val working: Boolean) {
    BLOCKED("Blocked", 1f, true),
    BANNER("Banner", 0.5f, true),
    OPEN("Open", 0f, false),
    PAUSED("Paused", 0.5f, true),
    LOCKED("Locked", 1f, true),
    OFF("Off", 0f, false),
}

/** Never claims more than what is really enforced right now. */
fun rowState(rule: SiteRule, state: AppState, enforcing: Boolean): RowState = when {
    !enforcing -> RowState.OFF
    state.isLocked(rule.id) -> RowState.LOCKED
    !rule.enabled -> RowState.OPEN
    state.pause != null -> RowState.PAUSED
    rule.mode == Mode.QUIET_BANNER -> RowState.BANNER
    else -> RowState.BLOCKED
}

fun Health.enforcing() = this == Health.OK || this == Health.CANNOT_READ_BROWSER

data class StatusText(val headline: String, val detail: String)

fun homeStatus(
    state: AppState,
    health: Health,
    tries: Int,
    pausedUntil: String?,
    blindBrowser: String?,
): StatusText {
    val triesLine = Phrases.tries(tries)
    when (health) {
        Health.OFF -> return StatusText("Blocking is off", "Turn on accessibility access to start.")
        Health.STARTING -> return StatusText("Starting", "Waiting for Android to connect Clearpath.")
        Health.NOT_CONNECTED ->
            return StatusText("Blocking is off", "Android stopped Clearpath. Turn accessibility access off, then on again.")
        else -> Unit
    }
    val rows = state.rules.map { rowState(it, state, true) }
    val locked = rows.count { it == RowState.LOCKED }
    val blocked = rows.count { it == RowState.BLOCKED }
    val banners = rows.count { it == RowState.BANNER }
    val base = when {
        locked > 0 -> StatusText("${Phrases.sites(locked)} locked", triesLine)
        state.pause != null -> StatusText("Paused", "Blocking starts again ${Phrases.at(pausedUntil.orEmpty())}.")
        blocked > 0 -> StatusText(
            "${Phrases.sites(blocked)} blocked",
            when (banners) {
                0 -> triesLine
                1 -> "1 more shows a banner. $triesLine"
                else -> "$banners more show a banner. $triesLine"
            },
        )
        banners > 0 -> StatusText(
            "Banners only", if (banners == 1) "1 site shows a banner." else "$banners sites show a banner.",
        )
        else -> StatusText("Nothing blocked", "Block a site below, or start a strict lock.")
    }
    return if (blindBrowser == null) base
    else base.copy(detail = "Can\u2019t read the address bar in $blindBrowser. Sites stay open there.")
}

fun modeLabel(rule: SiteRule) = when (rule.mode) {
    Mode.HARD_BLOCK -> "Hard block"
    Mode.PAUSE_CHECK -> "Pause check ${rule.pauseSeconds} s"
    Mode.QUIET_BANNER -> "Quiet banner"
}
