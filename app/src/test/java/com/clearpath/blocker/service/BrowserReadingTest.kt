package com.clearpath.blocker.service

import com.clearpath.blocker.engine.Bar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserReadingTest {
    @Test fun `only real address bars are accepted by the fallback`() {
        assertTrue(isBarId("com.brave.browser:id/url_bar"))
        listOf(
            "com.sec.android.app.sbrowser:id/history_url", "com.sec.android.app.sbrowser:id/download_item_url",
            "com.sec.android.app.sbrowser:id/saved_page_list_view_url_text_view", "url_bar",
        ).forEach { assertFalse(it, isBarId(it)) }
    }

    @Test fun `a renamed bar is noticed even when the new tab page is visited`() {
        val d = BlindnessDetector(limit = 3)
        repeat(3) {
            d.onRead("b", Bar.NoSite, foundBar = false)
            d.onRead("b", Bar.Absent, foundBar = false)
        }
        assertEquals("b", d.blind)
        d.onRead("b", Bar.Site("a.com"), foundBar = true)
        assertNull(d.blind)
    }

    @Test fun `a hidden bar is fine once it has been read, until the browser is updated`() {
        val d = BlindnessDetector(limit = 3)
        d.onRead("b", Bar.Site("a.com"), foundBar = true)
        repeat(10) { d.onRead("b", Bar.Absent, foundBar = false) }
        assertNull(d.blind)
        d.forget("b")
        repeat(3) { d.onRead("b", Bar.Absent, foundBar = false) }
        assertEquals("b", d.blind)
    }
}
