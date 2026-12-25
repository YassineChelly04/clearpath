package com.clearpath.blocker.data

import com.clearpath.blocker.engine.Address
import com.clearpath.blocker.engine.Lock
import com.clearpath.blocker.engine.Mode
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.DEFAULT_MESSAGE
import com.clearpath.blocker.model.LockLength
import com.clearpath.blocker.model.MAX_MESSAGE
import com.clearpath.blocker.model.PAUSE_CHOICES
import com.clearpath.blocker.model.Pause
import com.clearpath.blocker.model.SiteRule
import org.json.JSONArray
import org.json.JSONObject

object StateCodec {
    const val VERSION = 1

    fun encode(state: AppState): String = JSONObject().apply {
        put("version", VERSION)
        put("rules", encodeRules(state.rules))
        put("lockFinished", state.lockFinished)
        put("lockTotalMs", state.lockTotalMs)
        state.pause?.let {
            put("pause", JSONObject().put("untilElapsed", it.untilElapsed).put("bootCount", it.bootCount))
        }
        state.lock?.let {
            put(
                "lock",
                JSONObject()
                    .put("ruleIds", JSONArray(it.ruleIds.toList()))
                    .put("remainingMs", it.remainingMs)
                    .put("bootCount", it.bootCount)
                    .put("anchorElapsed", it.anchorElapsed)
                    .put("trustedEndUtc", it.trustedEndUtc ?: JSONObject.NULL)
                    .put("gapPending", it.gapPending),
            )
        }
    }.toString()

    fun decode(text: String): AppState {
        val o = JSONObject(text)
        val rules = decodeRules(o.getJSONArray("rules"))
        val ids = rules.mapTo(HashSet()) { it.id }
        val lock = o.optJSONObject("lock")?.let { l ->
            val locked = l.getJSONArray("ruleIds").strings().filterTo(LinkedHashSet()) { it in ids }
            Lock(
                ruleIds = locked,
                remainingMs = l.getLong("remainingMs").coerceIn(0, LockLength.DAY.millis),
                bootCount = l.optInt("bootCount", -1),
                anchorElapsed = l.getLong("anchorElapsed"),
                trustedEndUtc = if (l.isNull("trustedEndUtc")) null else l.getLong("trustedEndUtc"),
                gapPending = l.optBoolean("gapPending"),
            ).takeIf { locked.isNotEmpty() }
        }
        val pause = o.optJSONObject("pause")?.let { Pause(it.getLong("untilElapsed"), it.getInt("bootCount")) }
        return AppState(rules, lock, o.optLong("lockTotalMs"), pause, o.optBoolean("lockFinished"))
    }

    private fun encodeRules(rules: List<SiteRule>) = JSONArray().apply {
        rules.forEach { r ->
            put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("builtIn", r.builtIn)
                    .put("enabled", r.enabled)
                    .put("domains", JSONArray(r.domains.toList()))
                    .put("mode", r.mode.name)
                    .put("message", r.message)
                    .put("pauseSeconds", r.pauseSeconds)
                    .put("allowTwoMinutes", r.allowTwoMinutes)
                    .put("speak", r.speak),
            )
        }
    }

    /** Tolerant: repairs bad values, drops invalid custom rules, and always returns the three core sites first. */
    private fun decodeRules(array: JSONArray): List<SiteRule> {
        val seen = HashMap<String, SiteRule>()
        val customs = ArrayList<SiteRule>()
        val coreIds = CorePresets.all.mapTo(HashSet()) { it.id }
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty() || id in seen) continue
            val domains = o.optJSONArray("domains")?.strings().orEmpty()
                .mapNotNullTo(LinkedHashSet()) { Address.hostOf(it) }
            if (domains.isEmpty() && id !in coreIds) continue
            val rule = SiteRule(
                id = id,
                name = o.optString("name").ifBlank { domains.firstOrNull().orEmpty() }.take(253),
                domains = domains,
                enabled = o.optBoolean("enabled", true),
                mode = Mode.entries.firstOrNull { it.name == o.optString("mode") } ?: Mode.HARD_BLOCK,
                message = o.optString("message").take(MAX_MESSAGE).ifBlank { DEFAULT_MESSAGE },
                pauseSeconds = o.optInt("pauseSeconds", 5).takeIf { it in PAUSE_CHOICES } ?: 5,
                allowTwoMinutes = o.optBoolean("allowTwoMinutes"),
                speak = o.optBoolean("speak"),
            )
            seen[id] = rule
            if (id !in coreIds) customs += rule
        }
        val core = CorePresets.all.map { preset ->
            seen[preset.id]?.copy(name = preset.name, domains = preset.domains, builtIn = true) ?: preset
        }
        return core + customs
    }

    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }

    /** User-facing backup: rules only, never the lock, pause or counts. */
    object Backup {
        const val MAX_BYTES = 256 * 1024
        private const val MAX_RULES = 200
        private const val FORMAT = "clearpath-backup"

        sealed interface Result {
            data class Ok(val rules: List<SiteRule>) : Result
            data object NotABackup : Result
            data object Damaged : Result
        }

        fun encode(rules: List<SiteRule>): String = JSONObject()
            .put("format", FORMAT).put("version", VERSION).put("rules", encodeRules(rules)).toString(2)

        fun decode(text: String): Result {
            if (text.length > MAX_BYTES) return Result.NotABackup
            val o = runCatching { JSONObject(text) }.getOrNull()
                ?: return if (FORMAT in text) Result.Damaged else Result.NotABackup
            if (o.optString("format") != FORMAT) return Result.NotABackup
            return runCatching {
                val array = o.getJSONArray("rules")
                require(array.length() <= MAX_RULES)
                Result.Ok(decodeRules(array))
            }.getOrDefault(Result.Damaged)
        }
    }
}
