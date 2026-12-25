package com.clearpath.blocker.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.clearpath.blocker.engine.Address
import com.clearpath.blocker.engine.Bar
import com.clearpath.blocker.engine.BarSyntax
import com.clearpath.blocker.engine.BrowserView

class BrowserSpec(val label: String, val viewIds: List<String>, val composeTag: String? = null)

object BrowserRegistry {
    private val samsungIds = listOf("location_bar_edit_text", "custom_tab_toolbar_url_bar_text")
    private val chromiumIds = listOf("url_bar")

    val browsers: Map<String, BrowserSpec> = mapOf(
        "com.sec.android.app.sbrowser" to BrowserSpec("Samsung Internet", samsungIds),
        "com.sec.android.app.sbrowser.beta" to BrowserSpec("Samsung Internet Beta", samsungIds),
        "com.brave.browser" to BrowserSpec("Brave", chromiumIds),
        "com.android.chrome" to BrowserSpec("Chrome", chromiumIds),
        "com.microsoft.emmx" to BrowserSpec("Edge", chromiumIds),
        "org.mozilla.firefox" to BrowserSpec(
            "Firefox", listOf("mozac_browser_toolbar_url_view", "url_bar_title"), composeTag = "ADDRESSBAR_URL_BOX",
        ),
    )

    fun label(pkg: String) = browsers[pkg]?.label ?: pkg
}

data class Reading(val view: BrowserView, val foundBy: FoundBy? = null, val viewId: String? = null)

class ScreenReading(val browsers: List<Reading>, val shadeOpen: Boolean)

private val BAR_IDS = setOf("url_bar", "location_bar_edit_text", "omnibox_url_text", "address_bar", "address_bar_text")

/** Exact names only: Samsung Internet has ids like "history_url" and "download_item_url" in its own lists. */
internal fun isBarId(viewId: String) = ":id/" in viewId && viewId.substringAfter(":id/") in BAR_IDS

/**
 * Reads the address bar of every visible browser window. Runs on a background thread, never enters
 * page content, and works wherever the bar is (Samsung Internet can place it at the bottom).
 */
class BrowserReader(private val service: AccessibilityService) {

    private class Found(val bar: Bar, val by: FoundBy? = null, val id: String? = null)

    // Touched only on the reader thread, except forget(), which the service posts there.
    private val knownIdWorks = HashSet<String>()
    private val fallbackMisses = HashMap<String, Int>()
    private val lastFallback = HashMap<String, Long>()

    /** Call after a browser update: its ids may have changed. */
    fun forget(pkg: String) {
        knownIdWorks -= pkg
        fallbackMisses -= pkg
        lastFallback -= pkg
    }

    /** Null when the screen could not be read at all: the caller keeps things as they are. */
    fun read(): ScreenReading? {
        val windows = runCatching { service.windows }.getOrNull()
        if (windows.isNullOrEmpty()) return null
        val out = ArrayList<Reading>()
        var unreadableApp = false
        var shade = false
        for (w in windows) {
            if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && w.isFocused) shade = true
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION || w.isInPictureInPictureMode) continue
            val root = runCatching { w.root }.getOrNull()
            if (root == null) {
                unreadableApp = true
                continue
            }
            val pkg = root.packageName?.toString() ?: continue
            val spec = BrowserRegistry.browsers[pkg] ?: continue
            val found = runCatching { bar(root, w, pkg, spec) }.getOrDefault(Found(Bar.Unreadable))
            out += Reading(BrowserView(pkg, w.isFocused, found.bar), found.by, found.id)
        }
        return if (out.isEmpty() && unreadableApp) null else ScreenReading(out, shade)
    }

    private fun bar(root: AccessibilityNodeInfo, w: AccessibilityWindowInfo, pkg: String, spec: BrowserSpec): Found {
        // The beta may report the stable package's ids, so both prefixes are tried.
        for (prefix in setOf(pkg, pkg.removeSuffix(".beta"))) {
            for (id in spec.viewIds) {
                root.findAccessibilityNodeInfosByViewId("$prefix:id/$id").orEmpty()
                    .firstOrNull { it.isVisibleToUser }
                    ?.let {
                        knownIdWorks += pkg
                        return Found(parse(it, BarSyntax.PLAIN), FoundBy.ADDRESS_BAR, id)
                    }
            }
        }
        if (spec.composeTag != null) {
            val start = root.findAccessibilityNodeInfosByViewId("$pkg:id/composable_toolbar").orEmpty()
                .firstOrNull() ?: root
            search(start) { it.viewIdResourceName == spec.composeTag }
                ?.let {
                    knownIdWorks += pkg
                    return Found(parse(it, BarSyntax.FIREFOX_DESCRIPTION), FoundBy.ADDRESS_BAR, spec.composeTag)
                }
        }
        // Chromium's own new tab page has a search box and no address.
        if (root.findAccessibilityNodeInfosByViewId("$pkg:id/search_box_text").orEmpty().any { it.isVisibleToUser }) {
            return Found(Bar.NoSite)
        }
        // A known id that worked before is only hidden now (scrolled away), so there is nothing to search for.
        val now = SystemClock.elapsedRealtime()
        val misses = fallbackMisses[pkg] ?: 0
        val tooSoon = misses >= MISSES_BEFORE_SLOW && now - (lastFallback[pkg] ?: 0) < SLOW_MS
        if (pkg in knownIdWorks || tooSoon) return Found(Bar.Absent)
        lastFallback[pkg] = now
        val fallback = search(root) { looksLikeBar(it, w) }
        if (fallback == null) {
            fallbackMisses[pkg] = misses + 1
            return Found(Bar.Absent)
        }
        fallbackMisses -= pkg
        return Found(
            parse(fallback, BarSyntax.PLAIN), FoundBy.FALLBACK,
            fallback.viewIdResourceName?.substringAfter(":id/"),
        )
    }

    private fun parse(n: AccessibilityNodeInfo, syntax: BarSyntax): Bar {
        if (n.isFocused) return Bar.Editing
        val text = if (syntax == BarSyntax.FIREFOX_DESCRIPTION) n.contentDescription ?: n.text
        else n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription
        return Address.parseBar(text, syntax)
    }

    /** Last resort for a renamed id: a native id that names an address bar AND a place at a window edge. */
    private fun looksLikeBar(n: AccessibilityNodeInfo, w: AccessibilityWindowInfo): Boolean {
        val id = n.viewIdResourceName ?: return false
        if (!isBarId(id)) return false
        if (n.text.isNullOrBlank() || !n.isVisibleToUser) return false
        val win = Rect().also(w::getBoundsInScreen)
        val r = Rect().also(n::getBoundsInScreen)
        val edge = win.height() / 4
        return r.centerY() < win.top + edge || r.centerY() > win.bottom - edge
    }

    /** Breadth first, because toolbars are shallow. Bounded in depth, nodes, children and time. */
    private fun search(start: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val stopAt = SystemClock.elapsedRealtime() + MAX_MS
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(start to 0)
        var seen = 0
        while (queue.isNotEmpty() && seen++ < MAX_NODES && SystemClock.elapsedRealtime() < stopAt) {
            val (n, depth) = queue.removeFirst()
            val cls = n.className?.toString().orEmpty()
            if (NEVER_ENTER.any { it in cls }) continue
            if (match(n)) return n
            if (depth < MAX_DEPTH) {
                for (i in 0 until minOf(n.childCount, MAX_CHILDREN)) n.getChild(i)?.let { queue.add(it to depth + 1) }
            }
        }
        return null
    }

    private companion object {
        const val MAX_DEPTH = 20
        const val MAX_NODES = 200
        const val MAX_CHILDREN = 40
        const val MAX_MS = 60L
        const val MISSES_BEFORE_SLOW = 5
        const val SLOW_MS = 2_000L

        /** Page content, and lists such as history or bookmarks, whose rows also show addresses. */
        val NEVER_ENTER = listOf("WebView", "GeckoView", "RecyclerView", "ListView")
    }
}
