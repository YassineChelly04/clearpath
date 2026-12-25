package com.clearpath.blocker.engine

import com.clearpath.blocker.engine.Bar.NoSite
import com.clearpath.blocker.engine.Bar.Site
import com.clearpath.blocker.engine.Bar.Unreadable
import org.junit.Assert.assertEquals
import org.junit.Test

class AddressTest {
    private fun check(syntax: BarSyntax, vararg cases: Pair<String, Bar>) =
        cases.forEach { (text, want) -> assertEquals("<$text>", want, Address.parseBar(text, syntax)) }

    @Test fun `loaded addresses give their host`() = check(
        BarSyntax.PLAIN,
        "\u200Einstagram.com" to Site("instagram.com"),
        "instagram.com/reel/1?x=1#a" to Site("instagram.com"),
        "HTTPS://WWW.Instagram.COM/" to Site("www.instagram.com"),
        "facebook.com:443/a" to Site("facebook.com"),
        "facebook.com." to Site("facebook.com"),
        "x.com. Not secure" to Site("x.com"),
        "view-source:https://x.com/a" to Site("x.com"),
        "b\u00FCcher.example" to Site("xn--bcher-kva.example"),
    )

    @Test fun `tricks do not hide the real host`() = check(
        BarSyntax.PLAIN,
        "https://google.com@facebook.com/x" to Site("facebook.com"),
        "https://facebook.com@google.com" to Site("google.com"),
        "user:pw@x.com:8443" to Site("x.com"),
        "facebook\u3002com" to Site("facebook.com"),
        "https:\\\\facebook.com\\a" to Site("facebook.com"),
        "f\u0430cebook.com" to Site("xn--fcebook-2fg.com"),
        "google.com/search?q=facebook.com" to Site("google.com"),
        "web.archive.org/web/2020/https://facebook.com" to Site("web.archive.org"),
    )

    @Test fun `searches and internal pages are not sites`() = check(
        BarSyntax.PLAIN,
        *listOf(
            "facebook.com login", "how to quit facebook", "facebook", "", "about:blank", "chrome://newtab",
            "chrome-native://newtab/", "javascript:alert(1)", "data:text/html,facebook.com", "file:///sdcard/a.html",
            "31.13.72.36", "http://31.13.72.36:80/", "[2a03:2880::1]", "localhost:8080",
        ).map { it to NoSite }.toTypedArray(),
    )

    @Test fun `truncated address is unreadable, not a guess`() =
        check(BarSyntax.PLAIN, "\u2026cebook.com/login" to Unreadable)

    @Test fun `firefox description`() = check(
        BarSyntax.FIREFOX_DESCRIPTION,
        " instagram.com. Search or enter address" to Site("instagram.com"),
        "Search or enter address" to NoSite,
        "Log in. It is free https://m.facebook.com/login. Search or enter address" to Site("m.facebook.com"),
        " x.com. Rechercher ou saisir une adresse" to Site("x.com"),
    )
}
