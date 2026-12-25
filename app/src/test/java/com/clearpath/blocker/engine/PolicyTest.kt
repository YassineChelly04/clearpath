package com.clearpath.blocker.engine

import com.clearpath.blocker.data.CorePresets
import com.clearpath.blocker.data.RuleRepository
import com.clearpath.blocker.model.AppState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PolicyTest {
    private val core = RuleRepository.policyOf(AppState(CorePresets.all))
    private fun match(host: String) = core.match(host, 0)?.id

    @Test fun `every core alias and subdomain matches`() {
        listOf("instagram.com", "www.instagram.com", "m.instagram.com", "instagr.am", "ig.me", "threads.net", "www.threads.com")
            .forEach { assertEquals(it, "instagram", match(it)) }
        listOf(
            "facebook.com", "m.facebook.com", "mbasic.facebook.com", "web.facebook.com", "l.facebook.com",
            "fb.com", "fb.me", "fb.watch", "messenger.com", "www.messenger.com", "m.me",
        ).forEach { assertEquals(it, "facebook", match(it)) }
        listOf("x.com", "mobile.x.com", "twitter.com", "mobile.twitter.com").forEach { assertEquals(it, "x", match(it)) }
    }

    @Test fun `lookalikes never match`() =
        listOf("notfacebook.com", "facebook.com.evil.org", "netflix.com", "x.com.co", "myinstagram.com", "about.me", "team.m.menu")
            .forEach { assertNull(it, match(it)) }

    @Test fun `pause frees normal rules but not locked ones`() {
        val fb = core.rules.first { it.id == "facebook" }
        assertNull(Policy(listOf(fb), 500).match("fb.com", 100))
        assertEquals("facebook", Policy(listOf(fb.enforcedAsLocked()), 500).match("fb.com", 100)?.id)
    }

    @Test fun `domain input`() {
        val existing = mapOf("fb" to setOf("facebook.com"), "r" to setOf("old.reddit.com"))
        fun check(s: String) = Domains.check(s, existing)
        assertEquals(DomainCheck.Ok("mysite.com"), check("https://www.mysite.com/path?a=1"))
        assertEquals(DomainCheck.AlreadyCovered("m.facebook.com", "fb"), check("https://m.facebook.com/x"))
        assertEquals(DomainCheck.CoversExisting("reddit.com", setOf("r")), check("Reddit.com"))
        listOf("reddit", "co.uk", "", "192.168.1.1", "two words.com").forEach { assertEquals(it, DomainCheck.Invalid, check(it)) }
    }
}
