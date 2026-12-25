package com.clearpath.blocker.engine

import java.net.IDN

/** What the address bar says. Unreadable means "looks like an address but could not be parsed": do nothing. */
sealed interface Bar {
    data class Site(val host: String) : Bar
    data object NoSite : Bar       // new tab page, search terms, about:blank, IP address, internal page
    data object Editing : Bar      // bar has focus: the user is typing
    data object Absent : Bar       // window was read, bar is not on screen
    data object Unreadable : Bar
}

enum class BarSyntax { PLAIN, FIREFOX_DESCRIPTION }

object Address {
    private val OPAQUE = setOf(
        "about", "data", "javascript", "file", "content", "chrome", "chrome-native", "chrome-extension",
        "edge", "brave", "internet-native", "intent", "mailto", "tel", "moz-extension", "resource",
    )
    private val SCHEME = Regex("^([a-z][a-z0-9+.-]*):")
    private val LABEL = Regex("^[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?$")

    /** Zero-width, bidi and BOM characters. Samsung Internet 30 prefixes U+200E. */
    fun stripInvisible(s: String): String = s.filterNot {
        val c = it.code
        c in 0x200B..0x200F || c in 0x202A..0x202E || c in 0x2060..0x2069 || c == 0xFEFF || c == 0x00AD || c == 0x061C
    }

    fun parseBar(raw: CharSequence?, syntax: BarSyntax = BarSyntax.PLAIN): Bar {
        val text = stripInvisible(raw?.toString().orEmpty().take(4096)).replace('\u00A0', ' ').trim()
        if (text.isEmpty()) return Bar.NoSite
        val token = when (syntax) {
            BarSyntax.FIREFOX_DESCRIPTION -> {
                // "<title or empty> <url>. <localised hint>"; the hint alone means an empty bar.
                val cut = text.lastIndexOf(". ")
                if (cut < 0) return Bar.NoSite
                text.substring(0, cut).trim().substringAfterLast(' ')
            }
            BarSyntax.PLAIN -> {
                val first = text.substringBefore(' ')
                when {
                    first.length == text.length -> first
                    first.endsWith(".") -> first.dropLast(1)   // Chromium: "<url>. <security warning>"
                    first.contains("://") -> first
                    else -> return Bar.NoSite                   // several words = search terms
                }
            }
        }
        val host = hostOf(token)
        return when {
            host != null -> Bar.Site(host)
            '\u2026' in token -> Bar.Unreadable                // truncated with an ellipsis
            else -> Bar.NoSite
        }
    }

    /** Canonical ASCII host, or null when [input] is not a web address with a DNS name. */
    fun hostOf(input: String): String? {
        var s = stripInvisible(input).trim().lowercase(java.util.Locale.ROOT)
        for (wrapper in listOf("view-source:", "blob:")) s = s.removePrefix(wrapper)
        val scheme = SCHEME.find(s)?.groupValues?.get(1)
        if (scheme != null) {
            when {
                scheme == "http" || scheme == "https" -> s = s.substring(scheme.length + 1).trimStart('/', '\\')
                scheme in OPAQUE || s.startsWith("$scheme://") -> return null
                // otherwise it is "host:port", handled below
            }
        }
        var authority = s.takeWhile { it != '/' && it != '?' && it != '#' && it != '\\' }
        authority = authority.substringAfterLast('@')          // userinfo trick: real host is after the last @
        if (authority.startsWith("[")) return null              // IPv6 literal
        val colon = authority.lastIndexOf(':')
        if (colon >= 0) {
            if (!authority.substring(colon + 1).all { it in '0'..'9' }) return null
            authority = authority.substring(0, colon)
        }
        val ascii = try {
            IDN.toASCII(authority.trimEnd('.', '\u3002', '\uFF0E', '\uFF61'), IDN.ALLOW_UNASSIGNED)
                .lowercase(java.util.Locale.ROOT)
        } catch (_: IllegalArgumentException) { return null }
        val labels = ascii.split('.')
        if (ascii.length > 253 || labels.size < 2 || !labels.all { LABEL.matches(it) }) return null
        if (labels.last().all { it in '0'..'9' }) return null   // IPv4 literal
        return ascii
    }

    fun covers(domain: String, host: String): Boolean = host == domain || host.endsWith(".$domain")
}
