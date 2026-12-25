package com.clearpath.blocker.data

import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class DayCounts(val date: LocalDate, val byRule: Map<String, Int>) {
    fun on(day: LocalDate, ruleId: String) = if (day == date) byRule[ruleId] ?: 0 else 0
    fun total(day: LocalDate) = if (day == date) byRule.values.sum() else 0
}

/** Today's tries per site, kept on the phone only. Losing this file is harmless. */
class AttemptStore(dir: File, private val io: Executor, private val today: () -> LocalDate = LocalDate::now) {
    private val file = SafeFile(dir, "stats.json")
    private val _counts = MutableStateFlow(load())
    val counts: StateFlow<DayCounts> = _counts.asStateFlow()

    /** Adds one try and returns today's number for this rule. */
    @Synchronized
    fun add(ruleId: String): Int {
        val day = today()
        val base = if (_counts.value.date == day) _counts.value.byRule else emptyMap()
        val n = (base[ruleId] ?: 0) + 1
        val next = DayCounts(day, base + (ruleId to n))
        _counts.value = next
        io.execute { runCatching { file.write(encode(next)) } }
        return n
    }

    fun today(ruleId: String): Int = _counts.value.on(today(), ruleId)

    private fun load(): DayCounts = (file.read(::decode) as? Loaded.Ok)?.value ?: DayCounts(today(), emptyMap())

    private fun encode(c: DayCounts) =
        JSONObject().put("date", c.date.toString()).put("counts", JSONObject(c.byRule)).toString()

    private fun decode(text: String): DayCounts {
        val o = JSONObject(text)
        val counts = o.getJSONObject("counts")
        return DayCounts(LocalDate.parse(o.getString("date")), counts.keys().asSequence().associateWith { counts.getInt(it) })
    }
}
