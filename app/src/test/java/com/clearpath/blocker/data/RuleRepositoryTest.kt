package com.clearpath.blocker.data

import com.clearpath.blocker.data.StateCodec.Backup
import com.clearpath.blocker.engine.ClockReading
import com.clearpath.blocker.engine.Mode
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.LockLength
import com.clearpath.blocker.model.Outcome
import com.clearpath.blocker.model.SiteRule
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuleRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private var clock = ClockReading(10_000, 1, null)
    private lateinit var repo: RuleRepository

    private fun open() = RuleRepository(folder.root) { clock }
    private fun pass(ms: Long) { clock = clock.copy(elapsed = clock.elapsed + ms) }
    private fun site(domain: String, id: String = domain) = SiteRule(id, domain, setOf(domain))
    private fun rule(id: String) = repo.state.value.rules.first { it.id == id }
    private val stateFile get() = File(folder.root, "state.json")

    @Before fun setUp() { repo = open() }

    @Test fun `first launch blocks the three core sites`() {
        assertEquals(listOf("instagram", "facebook", "x"), repo.state.value.rules.map { it.id })
        assertTrue(repo.state.value.rules.all { it.enabled && it.mode == Mode.HARD_BLOCK && it.message == "Not right now." })
    }

    @Test fun `changes survive a restart`() {
        repo.setEnabled("x", false)
        repo.save(site("reddit.com").copy(mode = Mode.PAUSE_CHECK, pauseSeconds = 8, message = "Hey \"you\"\n\u00e9", speak = true))
        val before = repo.state.value
        assertEquals(before, open().state.value)
    }

    @Test fun `custom sites are normalised, and duplicates refused`() {
        assertEquals(Outcome.DONE, repo.save(site("https://www.mysite.com/path?a=1", "a")))
        assertEquals("mysite.com", rule("a").name)
        assertEquals(Outcome.INVALID, repo.save(site("m.mysite.com", "b")))
        assertEquals(Outcome.INVALID, repo.save(site("threads.net", "c")))
        assertEquals(Outcome.DONE, repo.save(rule("a").copy(message = "Edited")))
    }

    @Test fun `core sites keep their domains and cannot be deleted`() {
        repo.save(rule("facebook").copy(domains = setOf("example.com"), name = "Nope"))
        assertTrue("facebook.com" in rule("facebook").domains)
        assertNull(repo.delete("facebook"))
    }

    @Test fun `delete and undo keep the position`() {
        listOf("a.com", "b.com", "c.com").forEach { repo.save(site(it)) }
        val before = repo.state.value.rules
        val (index, removed) = repo.delete("b.com")!!
        assertFalse(repo.state.value.rules.any { it.id == "b.com" })
        assertEquals(Outcome.DONE, repo.restore(index, removed))
        assertEquals(before, repo.state.value.rules)
    }

    @Test fun `a lock refuses every way out`() {
        repo.save(site("reddit.com"))
        assertEquals(Outcome.DONE, repo.startLock(LockLength.HOUR))
        assertEquals(Outcome.LOCKED, repo.setEnabled("facebook", false))
        assertEquals(Outcome.LOCKED, repo.save(rule("facebook").copy(mode = Mode.QUIET_BANNER)))
        assertNull(repo.delete("reddit.com"))
        assertEquals(Outcome.LOCKED, repo.pauseAll(600_000))
        assertEquals(Outcome.LOCKED, repo.replaceRules(CorePresets.all))
        assertEquals(Outcome.LOCKED, repo.startLock(LockLength.HOUR))
        assertTrue(RuleRepository.policyOf(repo.state.value).rules.all { it.locked && it.mode == Mode.HARD_BLOCK })
        assertEquals(Outcome.DONE, repo.save(site("new.com")))
        assertFalse(repo.state.value.isLocked("new.com"))
    }

    @Test fun `sites open when the lock ends`() {
        repo.startLock(LockLength.HOUR)
        pass(LockLength.HOUR.millis - 1); repo.tick()
        assertNotNull(repo.state.value.lock)
        pass(1); repo.tick()
        assertNull(repo.state.value.lock)
        assertTrue(repo.state.value.lockFinished)
        assertTrue(repo.state.value.rules.none { it.enabled })
        assertEquals(repo.state.value, open().state.value)
    }

    @Test fun `a lock covers only sites that are on, or all when none are`() {
        repo.setEnabled("x", false)
        assertEquals(listOf("instagram", "facebook"), repo.lockTargets().map { it.id })
        repo.startLock(LockLength.HOUR)
        assertFalse(repo.state.value.isLocked("x"))
        pass(LockLength.HOUR.millis); repo.tick()
        repo.startLock(LockLength.DAY)
        assertEquals(setOf("instagram", "facebook", "x"), repo.state.value.lock!!.ruleIds)
        assertTrue(repo.state.value.rules.all { it.enabled })
    }

    @Test fun `a lock survives a killed process and a reboot`() {
        repo.startLock(LockLength.HOUR)
        pass(60_000)
        repo = open()
        assertEquals(LockLength.HOUR.millis - 60_000, repo.state.value.lock!!.remainingMs)
        repo.flush()
        clock = ClockReading(5_000, 2, null)
        repo = open()
        assertEquals(LockLength.HOUR.millis - 65_000, repo.state.value.lock!!.remainingMs)
        assertEquals(Outcome.LOCKED, repo.setEnabled("facebook", false))
    }

    @Test fun `a lock that ended while the process was dead is applied on load`() {
        repo.startLock(LockLength.HOUR)
        pass(LockLength.HOUR.millis + 5)
        assertTrue(open().state.value.rules.none { it.enabled })
    }

    @Test fun `the lock is in the backup copy too`() {
        repo.startLock(LockLength.HOUR)
        stateFile.writeText("{broken")
        assertNotNull(open().state.value.lock)
    }

    @Test fun `pause ends by itself, and at a reboot`() {
        repo.pauseAll(600_000)
        assertNotNull(repo.state.value.pause)
        pass(600_000); repo.tick()
        assertNull(repo.state.value.pause)
        repo.pauseAll(600_000)
        clock = ClockReading(1_000, 2, null)
        assertNull(open().state.value.pause)
    }

    @Test fun `corrupt data falls back to blocking`() {
        stateFile.writeText("nonsense")
        File(folder.root, "state.json.bak").writeText("{}")
        val r = open()
        assertTrue(r.recovered)
        assertTrue(r.state.value.rules.all { it.enabled })
        assertFalse(open().recovered)
    }

    @Test fun `a half-written temp file is ignored`() {
        repo.setEnabled("x", false)
        File(folder.root, "state.json.tmp").writeText("{\"ver")
        assertFalse(open().state.value.rules.first { it.id == "x" }.enabled)
    }

    @Test fun `crash between renames uses the previous copy`() {
        repo.setEnabled("x", false)
        assertTrue(stateFile.renameTo(File(folder.root, "state.json.bak").also { it.delete() }))
        assertFalse(open().state.value.rules.first { it.id == "x" }.enabled)
    }

    @Test fun `failed save changes nothing`() {
        val before = repo.state.value
        folder.root.deleteRecursively()
        assertEquals(Outcome.SAVE_FAILED, repo.setEnabled("x", false))
        assertEquals(before, repo.state.value)
    }

    @Test fun `bad values are repaired`() {
        val s = StateCodec.decode(
            """{"version":9,"rules":[{"id":"q","name":"","domains":["Q.com","bad"],"mode":"NEW","pauseSeconds":99,"message":""},
               {"id":"q","domains":["dup.com"]},{"id":"z","domains":["nope"]}]}""",
        )
        assertEquals(listOf("instagram", "facebook", "x", "q"), s.rules.map { it.id })
        val q = s.rules.last()
        assertEquals(setOf("q.com"), q.domains)
        assertEquals(Mode.HARD_BLOCK, q.mode)
        assertEquals(5, q.pauseSeconds)
        assertEquals("Not right now.", q.message)
    }

    @Test fun `backup round trip, without the lock`() {
        repo.save(site("reddit.com"))
        repo.startLock(LockLength.HOUR)
        val text = Backup.encode(repo.state.value.rules)
        assertFalse("remainingMs" in text)
        assertEquals(Backup.Result.Ok(repo.state.value.rules), Backup.decode(text))
        assertEquals(Backup.Result.Damaged, Backup.decode(text.dropLast(20)))
        assertEquals(Backup.Result.NotABackup, Backup.decode("{\"a\":1}"))
        assertEquals(Backup.Result.NotABackup, Backup.decode("x".repeat(Backup.MAX_BYTES + 1)))
    }

    @Test fun `tries count per site and restart each day`() {
        var day = LocalDate.of(2026, 12, 25)
        val store = AttemptStore(folder.root, Runnable::run) { day }
        store.add("x"); store.add("x")
        assertEquals(3, store.add("x"))
        assertEquals(3, AttemptStore(folder.root, Runnable::run) { day }.today("x"))
        day = day.plusDays(1)
        assertEquals(0, store.today("x"))
        assertEquals(1, store.add("x"))
    }

    @Test fun `state codec keeps everything`() {
        repo.startLock(LockLength.DAY)
        val s: AppState = repo.state.value
        assertEquals(s, StateCodec.decode(StateCodec.encode(s)))
    }
}
