package com.clearpath.blocker.service

import com.clearpath.blocker.engine.Bar

/**
 * Notices when a browser's address bar can no longer be found, for example after a browser update.
 * Only a real address bar counts as proof: an empty new tab page says nothing about the bar.
 */
class BlindnessDetector(private val limit: Int = 40) {
    private val proven = HashSet<String>()
    private val misses = HashMap<String, Int>()

    /** The browser that cannot be read, or null. */
    var blind: String? = null
        private set

    fun onRead(pkg: String, bar: Bar, foundBar: Boolean) {
        if (foundBar && bar != Bar.Unreadable) {
            proven += pkg
            misses -= pkg
            if (blind == pkg) blind = null
        } else if (pkg !in proven && (bar == Bar.Absent || bar == Bar.Unreadable)) {
            val n = (misses[pkg] ?: 0) + 1
            misses[pkg] = n
            if (n >= limit) blind = pkg
        }
    }

    fun forget(pkg: String) {
        proven -= pkg
        misses -= pkg
        if (blind == pkg) blind = null
    }

    fun reset() {
        proven.clear()
        misses.clear()
        blind = null
    }
}
