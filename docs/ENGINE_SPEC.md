# Clearpath blocking engine: implementation spec

Audience: the engineer who implements the service, the rule store and their tests.
Package `com.clearpath.blocker`, Kotlin, minSdk 26, compileSdk/targetSdk 36. Target: mid-range Samsung phones on Android 13.

**Status words.** *Verified* = read in source code or official docs, or reported from a real device by a named public project (section 14). *UNVERIFIED* = reasonable, not confirmed. Nothing here has been run on a phone. The Kotlin marked "compiled, tested" (3.2, 3.4, 4.5, 7.2) passed 118 checks on the JVM. The Android code in section 5 and `SafeFile` in section 8 are pseudocode and were not compiled.

## 1. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | Every overlay is `FLAG_NOT_FOCUSABLE` | `GLOBAL_ACTION_BACK` is an injected Back key [S2], and keys go to the focused window. A focusable overlay would receive its own Back. Not focusable means Back reaches the browser, the system Back key works naturally, and the browser stays the active window. |
| D2 | Read windows with `getWindows()`, not `rootInActiveWindow` | Handles split screen, popups and the shade. AOSP does not count an accessibility overlay as hiding the windows below it [S3], so the browser stays readable under ours. |
| D3 | One timer. The engine returns `wakeAt`; the shell reads the screen again at that time | Solves "no event after the cooldown", pass expiry, banner end and missed events in one place. |
| D4 | After Go back the overlay stays up until the page has really changed, for at most 1.5 s | No flash of the blocked page. The 1.5 s cooldown still exists, but behind the overlay. |
| D5 | If Go back fails, the main button becomes "Open a clean page" | Breaks the back trap (section 4.3). |
| D6 | Content events are subscribed only while a browser is on screen | Other apps' content-change storms never wake our process. |
| D7 | While locked, every locked rule is enforced as HARD_BLOCK without Allow 2 min | Confirms your leaning. A pause check with Continue is a way through, so it cannot exist inside a strict lock. |
| D8 | The lock counts `elapsedRealtime`. The wall clock is never an input | Changing the date does nothing (section 7). |

Product choices made here that you may want to change: "Continue anyway" lasts until the user visits another site or is away for over 30 s, with no time cap; `threads.net/.com` are part of the Instagram rule, as given.

## 2. Manifest and service config

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <!-- No INTERNET, SYSTEM_ALERT_WINDOW, QUERY_ALL_PACKAGES or foreground service. -->
    <queries>
        <package android:name="com.sec.android.app.sbrowser" />
        <package android:name="com.sec.android.app.sbrowser.beta" />
        <package android:name="com.android.chrome" />
        <package android:name="com.brave.browser" />
        <package android:name="com.microsoft.emmx" />
        <package android:name="org.mozilla.firefox" />
        <intent><action android:name="android.intent.action.TTS_SERVICE" /></intent>
    </queries>
    <application android:allowBackup="false" ...>
        <service
            android:name=".service.BlockerService"
            android:exported="true"
            android:label="@string/app_name"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data android:name="android.accessibilityservice"
                       android:resource="@xml/accessibility_service_config" />
        </service>
    </application>
</manifest>
```

`res/xml/accessibility_service_config.xml`:

```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowsChanged|typeWindowContentChanged|typeViewTextChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows"
    android:canRetrieveWindowContent="true"
    android:isAccessibilityTool="false"
    android:notificationTimeout="100"
    android:description="@string/a11y_description"
    android:summary="@string/a11y_summary"
    android:settingsActivity="com.clearpath.blocker.MainActivity" />
```

- **Do not set `packageNames`.** `TYPE_WINDOWS_CHANGED` carries no package, and AOSP drops events whose package is not in the list [S4]. One project lost the "went Home" signal on a real S25 for this reason [S5].
- `notificationTimeout` merges repeated events of the same type **except** content changes, which are only delayed [S4]. The throttle in section 9 is therefore required.
- `flagReportViewIds` is needed for Firefox's Compose tag. `flagIncludeNotImportantViews` is not needed and makes trees larger.
- Do not declare `canPerformGestures`. It would stop Chromium hiding its toolbar on scroll [S6], but it adds a scarier permission line and changes the browser on every site.
- `isAccessibilityTool` stays false: this app is not an assistive tool for disabled users.
- The description must say plainly: reads the address bar of the listed browsers, stores no addresses, sends nothing.

## 3. Addresses

### 3.1 What browsers put in the bar

| Browser | Where | Text | Status |
|---|---|---|---|
| Samsung Internet 30 | `location_bar_edit_text` | U+200E + **host only** | Verified on a Pixel 8 and an S25 by two projects [S5][S7] |
| Samsung Internet 29 | same id | full address | Reported on a Galaxy S9 [S8] |
| Samsung custom tab | `custom_tab_toolbar_url_bar_text` | assumed host | Id used by several projects; UNVERIFIED |
| Samsung beta | the same ids, under its own or the stable package prefix | same | UNVERIFIED; both prefixes are tried |
| Chrome 153 / 158 | `url_bar` | address without scheme | Verified [S5][S8] |
| Chrome custom tab | `url_bar` | address | Id verified in Chromium source [S6] |
| Brave | `url_bar` | as Chrome | Id verified [S8] |
| Edge 158 | `url_bar` | host only | Verified [S8] |
| Firefox 160 | Compose tag `ADDRESSBAR_URL_BOX` in `contentDescription` | `<title> <url>. <hint>`; the title appears only in custom tabs | Verified in Firefox source [S9] |
| Older Firefox | `mozac_browser_toolbar_url_view` | full address | Id used by many projects |

**The U+200E prefix is the bug to avoid.** It made Samsung Internet blocking fail silently in at least one shipped app [S7]. Strip invisible characters before anything else.

Chromium may append a warning, giving `"<url>. <warning>"` [S6]. Several words that do not fit that shape are search terms.

### 3.2 Code (compiled, tested)

```kotlin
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
```

`java.net.IDN` exists on Android and the JVM. It implements IDNA 2003, which is enough because both sides of a comparison go through it.

### 3.3 Input and output

| Bar text | Result |
|---|---|
| `[U+200E]instagram.com` | `instagram.com` |
| `HTTPS://WWW.Instagram.COM/` | `www.instagram.com` |
| `instagram.com/reel/1?x=1#a` | `instagram.com` |
| `https://google.com@facebook.com/x` | `facebook.com` |
| `https://facebook.com@google.com` | `google.com` |
| `facebook.com:443/a` | `facebook.com` |
| `facebook.com.` | `facebook.com` |
| `facebook[U+3002]com` | `facebook.com` |
| `https:\\facebook.com\a` | `facebook.com` |
| `view-source:https://x.com/a` | `x.com` |
| `x.com. Not secure` | `x.com` |
| `fаcebook.com` with a Cyrillic а | `xn--fcebook-2fg.com` (no match, correct: it is another site) |
| `bücher.example` | `xn--bcher-kva.example` |
| `google.com/search?q=facebook.com` | `google.com` |
| `web.archive.org/web/2020/https://facebook.com` | `web.archive.org` |
| `www-facebook-com.translate.goog` | itself (no match) |
| `facebook.com login`, `how to quit facebook`, `facebook`, empty | NoSite |
| `about:blank`, `chrome://newtab`, `file:///a`, `javascript:…`, `data:…` | NoSite |
| `31.13.72.36`, `http://31.13.72.36:80/`, `[2a03:2880::1]`, `localhost:8080` | NoSite |
| `…cebook.com/login` | Unreadable: do nothing, read again |
| Firefox: ` x.com. Search or enter address` | `x.com` |
| Firefox: `Search or enter address` | NoSite |
| Firefox custom tab: `Log in. It is free https://m.facebook.com/login. Search or enter address` | `m.facebook.com` |

**Typed or loaded?** The focus flag decides. A focused bar is `Editing` and never triggers. An unfocused bar is treated as loaded. If a browser leaves the bare search term `facebook.com` in an unfocused bar on a results page, it will be blocked by mistake. This is accepted: the text is identical.

### 3.4 Matching and duplicates

- Match on `host == domain` or `host` ends with `"." + domain`. So `notfacebook.com`, `facebook.com.evil.org` and `netflix.com` never match.
- If several rules match, a locked rule wins, then the strictest mode, then the smallest id.
- A custom domain uses the same `hostOf`. A leading `www.` is dropped when at least two labels remain. Schemes, paths and ports are ignored, so pasting a link works.
- `AlreadyCovered`: the new domain equals or is under an existing one (`m.facebook.com`). Name the existing rule instead of adding a copy.
- `CoversExisting`: the new domain is wider than an existing one (`reddit.com` over `old.reddit.com`). Allow it after telling the user.
- `Invalid`: no dot, IP address, or a shared suffix such as `co.uk`. The suffix list is short by design. The full Public Suffix List is not worth its size here.

Compiled, tested:

```kotlin
enum class Mode { HARD_BLOCK, PAUSE_CHECK, QUIET_BANNER }

/** A rule that is switched on, after the lock has been applied to it. Built by RuleRepository. */
data class ActiveRule(
    val id: String, val name: String, val domains: Set<String>, val mode: Mode,
    val message: String = "", val pauseSeconds: Int = 5, val allowTwoMinutes: Boolean = false,
    val speak: Boolean = false, val locked: Boolean = false,
) {
    fun enforcedAsLocked() = copy(mode = Mode.HARD_BLOCK, allowTwoMinutes = false, locked = true)
}

/** pausedUntil is an elapsedRealtime value, 0 when "Pause all" is not running. It never affects locked rules. */
data class Policy(val rules: List<ActiveRule> = emptyList(), val pausedUntil: Long = 0) {
    fun match(host: String, now: Long): ActiveRule? = rules
        .filter { r -> (r.locked || now >= pausedUntil) && r.domains.any { Address.covers(it, host) } }
        .minWithOrNull(compareBy({ !it.locked }, { it.mode.ordinal }, { it.id }))   // strictest wins
}

sealed interface DomainCheck {
    data class Ok(val domain: String) : DomainCheck
    data class AlreadyCovered(val domain: String, val byRuleId: String) : DomainCheck
    data class CoversExisting(val domain: String, val ruleIds: Set<String>) : DomainCheck
    data object Invalid : DomainCheck
}

object Domains {
    private val SHARED = setOf(   // would block unrelated sites; short list on purpose, not the full Public Suffix List
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "co.nz", "co.jp", "com.br", "co.in", "co.za",
        "com.tr", "com.mx", "com.cn", "com.tn", "com.fr", "gouv.fr", "github.io", "blogspot.com", "web.app", "vercel.app",
    )
    fun check(input: String, existing: Map<String, Set<String>>): DomainCheck {
        val host = Address.hostOf(input.trim()) ?: return DomainCheck.Invalid
        val d = if (host.startsWith("www.") && host.count { it == '.' } >= 2) host.removePrefix("www.") else host
        if (d in SHARED) return DomainCheck.Invalid
        existing.entries.firstOrNull { (_, ds) -> ds.any { Address.covers(it, d) } }
            ?.let { return DomainCheck.AlreadyCovered(d, it.key) }
        val narrower = existing.filterValues { ds -> ds.any { Address.covers(d, it) } }.keys
        return if (narrower.isEmpty()) DomainCheck.Ok(d) else DomainCheck.CoversExisting(d, narrower)
    }
}
```

## 4. State machine

### 4.1 States

| State | On screen | Leaves when |
|---|---|---|
| Idle | nothing | a blocked site is read, with no valid pass |
| Blocking | full overlay | another page, NoSite, browser gone, rule no longer active, or a button |
| Leaving | same overlay, buttons disabled | the page changed, the browser is gone, or the deadline passed |
| Banner | small banner | 4 s, tap, or the site is left |

Suspended by the shade is only a view property (`GONE`), not an engine state.

### 4.2 Transitions

| From | Event | To | Effects |
|---|---|---|---|
| Idle | blocked site, HARD or PAUSE | Blocking | Count (new visit only), ShowBlock |
| Idle | blocked site, BANNER | Banner | Count (new visit only), ShowBanner |
| Blocking | same site read again | Blocking | none, so no flicker |
| Blocking | other blocked site, or the rule was edited | Blocking | ShowBlock |
| Blocking | allowed site / NoSite / browser gone | Idle | Dismiss |
| Blocking | bar absent for 1.5 s | Idle | Dismiss (the page under the overlay cannot be scrolled, so this is a new screen) |
| Blocking | bar focused / unreadable / read failed | Blocking | none |
| Blocking | Go back | Leaving, 1.5 s | ShowLeaving, PressBack |
| Blocking | Go back while the browser is not the focused split | Leaving, 1.5 s | ShowLeaving, PressHome |
| Blocking | Home | Leaving, 1.5 s | ShowLeaving, PressHome |
| Blocking | Open a clean page | Leaving, 3 s | ShowLeaving, OpenCleanPage |
| Blocking | Allow 2 min (HARD, not locked) | Idle | pass for this rule in all browsers, Dismiss |
| Blocking | Continue (PAUSE, countdown finished) | Idle | pass for this visit, Dismiss |
| Leaving | allowed site / NoSite / focused bar | Idle | Dismiss |
| Leaving | bar absent, 600 ms or more after the tap | Idle | Dismiss |
| Leaving | browser gone | Idle | Dismiss; after Back, mark this browser as trapped |
| Leaving | same rule at the deadline | Blocking | mark trapped, ShowBlock with the clean page button; not counted again |
| Banner | 4 s / tap / left the site | Idle | Dismiss |
| any | screen off | Idle | Dismiss, stop all timers |

**Hidden bar and passes.** In Idle, an absent bar means "still on the last site read". So when Allow 2 min or Pause all ends while the user is scrolling with the toolbar hidden, the site is blocked. Such a block is not released by an absent bar, only by a real reading or a button. Cost: if the pass ends while the user is on a screen with no bar (tab switcher), one wrong overlay may appear. One tap closes it.

**The countdown** is drawn by the overlay from `continueAt`. The engine checks the time again on the tap. It restarts after screen off.

### 4.3 The back trap

Your idea is valid, with two refinements: trigger it on the failure of Back, not just on speed, and open `about:blank` first.

1. Go back sends Back while the overlay stays up.
2. "Trapped" is set for that browser if the same rule still shows after 1.5 s, or if Back closed the browser (so the blocked tab will return on reopening).
3. While trapped, the main button is "Open a clean page". Home stays. Trapped clears when that browser shows any allowed page.
4. The blocked tab stays open in the background. Selecting it blocks again, which is correct.

```kotlin
private fun openCleanPage(pkg: String) {
    // Second press in the same trap goes straight to the https page, in case the browser ignored about:blank.
    val urls = if (cleanPageTried.add(pkg)) listOf("about:blank", NEUTRAL) else listOf(NEUTRAL)
    for (url in urls) {
        val ok = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(Browser.EXTRA_APPLICATION_ID, packageName))   // reuse our own tab, do not pile up tabs
        }.isSuccess
        if (ok) return
    }
    performGlobalAction(GLOBAL_ACTION_HOME)
}
// NEUTRAL = "https://www.google.com/". Remove pkg from cleanPageTried when an allowed page is read in it.
```

- *Background launch is allowed.* The system binds accessibility services with `BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS`; read in the Android 10, 13 and 16 sources [S10]. The public docs do not list this exemption, and One UI is UNVERIFIED, hence the check at 3 s.
- *Chromium accepts `about:blank`* from other apps and refuses `chrome://newtab` [S6]. `EXTRA_APPLICATION_ID` reuses the tab we opened before [S6]. One project confirms the approach in Chrome on an emulator [S11].
- Samsung Internet and Firefox with `about:blank`: UNVERIFIED. The https page is the fallback and may cost one network request **by the browser**. Our app still has no internet permission.
- From a secret or incognito tab, the clean page opens in the normal mode.
- If the user has a rule covering `NEUTRAL`, use `https://example.com/`.

### 4.4 What counts as one attempt

One attempt = one new **visit**: a stay on one rule's sites in one browser.

- Counted when a blocked site is first read, in any mode.
- Not counted: rechecks, other pages of the same rule, Go back failing, a pass expiring, returning to the browser within 30 s, screen off for under 30 s, or the same rule seen blocked in the last 10 s (redirects, double taps).
- A visit ends when an allowed page or empty page is read, or after 30 s away.
- Stored per rule and local date. The day changes with `LocalDate.now()`. A user who changes the date can distort their own counter. It protects nothing, so that is fine.

### 4.5 Code (compiled, tested)

```kotlin
/** One visible browser window. The shell builds these from AccessibilityService.getWindows(). */
data class BrowserView(val pkg: String, val focused: Boolean, val bar: Bar)

sealed interface Event {
    /** The window list was read. Empty = positively no supported browser on screen. */
    data class Observed(val views: List<BrowserView>) : Event
    data object ReadFailed : Event                 // window list or roots not available: keep everything as it is
    data class PolicyChanged(val policy: Policy) : Event
    data object ScreenOff : Event
    data object TapBack : Event
    data object TapHome : Event
    data object TapCleanPage : Event
    data object TapAllow : Event
    data object TapContinue : Event
    data object TapBanner : Event
}

sealed interface Effect {
    data class ShowBlock(val rule: ActiveRule, val offerCleanPage: Boolean, val continueAt: Long?) : Effect
    data class ShowLeaving(val rule: ActiveRule) : Effect      // same window, buttons disabled
    data class ShowBanner(val rule: ActiveRule) : Effect
    data object Dismiss : Effect
    data object PressBack : Effect
    data object PressHome : Effect
    data class OpenCleanPage(val pkg: String) : Effect
    data class CountAttempt(val ruleId: String) : Effect
    data class Speak(val rule: ActiveRule) : Effect
}

/** wakeAt: the shell must read the windows again at this elapsedRealtime even if no event arrives. Null = sleep. */
data class Decision(val effects: List<Effect>, val wakeAt: Long?)

/** Pure state machine. Single-threaded: every call comes from the service's main thread. */
class BlockEngine(private var policy: Policy = Policy()) {

    private sealed interface State {
        data object Idle : State
        data class Blocking(
            val rule: ActiveRule, val pkg: String, val focused: Boolean, val fromMemory: Boolean,
            val continueAt: Long?, val absentSince: Long? = null,
        ) : State
        data class Leaving(val rule: ActiveRule, val pkg: String, val via: Via, val since: Long, val deadline: Long) : State
        data class Banner(val rule: ActiveRule, val pkg: String, val until: Long) : State
    }
    private enum class Via { BACK, HOME, CLEAN_PAGE }

    /** What we remember about one browser. A "visit" is a stay on one rule's sites in one browser. */
    private class Memory {
        var awaySince: Long? = null         // when this browser was last seen to be off screen
        var lastHost: String? = null
        var visitRule: String? = null
        var visitPass: String? = null       // rule id passed with "Continue anyway", or whose banner was shown
        var trapped = false                 // Go back did not help here
    }

    private var state: State = State.Idle
    private val memory = HashMap<String, Memory>()
    private val timedPass = HashMap<String, Long>()     // rule id -> until ("Allow 2 min")
    private val lastBlockedSeen = HashMap<String, Long>()
    private var views: List<BrowserView> = emptyList()

    val isIdle get() = state is State.Idle

    fun on(event: Event, now: Long): Decision {
        val out = ArrayList<Effect>()
        when (event) {
            is Event.Observed -> { views = reduce(event.views, now); observe(now, out) }
            Event.ReadFailed -> return Decision(out, now + if (state is State.Idle) RETRY_IDLE else RETRY_ACTIVE)
            is Event.PolicyChanged -> {
                policy = event.policy
                policy.rules.filter { it.locked }.forEach { r ->
                    timedPass -= r.id
                    memory.values.forEach { if (it.visitPass == r.id) it.visitPass = null }
                }
                observe(now, out)
            }
            Event.ScreenOff -> { dismiss(out); views = emptyList(); markAway(now); return Decision(out, null) }
            Event.TapBack -> (state as? State.Blocking)?.let { s ->
                // Back is a key event that goes to the focused window. In split screen that may be the other app.
                if (s.focused) leave(s, Via.BACK, LEAVE_MS, Effect.PressBack, now, out)
                else leave(s, Via.HOME, LEAVE_MS, Effect.PressHome, now, out)
            }
            Event.TapHome -> (state as? State.Blocking)?.let { leave(it, Via.HOME, LEAVE_MS, Effect.PressHome, now, out) }
            Event.TapCleanPage -> (state as? State.Blocking)?.let {
                leave(it, Via.CLEAN_PAGE, CLEAN_PAGE_MS, Effect.OpenCleanPage(it.pkg), now, out)
            }
            Event.TapAllow -> (state as? State.Blocking)?.let { s ->
                if (s.rule.allowTwoMinutes && !s.rule.locked && s.rule.mode == Mode.HARD_BLOCK) {
                    timedPass[s.rule.id] = now + ALLOW_MS
                    dismiss(out)
                }
            }
            Event.TapContinue -> (state as? State.Blocking)?.let { s ->
                if (s.continueAt != null && now >= s.continueAt) {
                    memory[s.pkg]?.visitPass = s.rule.id
                    dismiss(out)
                }
            }
            Event.TapBanner -> if (state is State.Banner) dismiss(out)
        }
        return Decision(out, nextWake(now))
    }

    /** One view per browser: popups of the same app have no bar, and two windows of one app can be side by side. */
    private fun reduce(all: List<BrowserView>, now: Long): List<BrowserView> =
        all.groupBy { it.pkg }.map { (_, vs) ->
            vs.minBy { v ->
                when (val b = v.bar) {
                    is Bar.Site -> if (policy.match(b.host, now) != null) 0 else 2
                    Bar.Editing -> 1
                    Bar.NoSite -> 3
                    Bar.Unreadable -> 4
                    Bar.Absent -> 5
                }
            }
        }

    private fun observe(now: Long, out: MutableList<Effect>) {
        var hit: Triple<ActiveRule, BrowserView, Boolean>? = null
        markAway(now)
        for (v in views) {
            val m = memory.getOrPut(v.pkg) { Memory() }
            if (now - (m.awaySince ?: now) > AWAY_MS) { m.lastHost = null; m.visitRule = null; m.visitPass = null }
            m.awaySince = null
            when (val b = v.bar) {
                is Bar.Site -> {
                    m.lastHost = b.host
                    val rule = policy.match(b.host, now)
                    if (rule == null) endVisit(m) else {
                        if (m.visitRule != rule.id) {
                            m.visitRule = rule.id
                            m.visitPass = null
                            val seen = lastBlockedSeen[rule.id]
                            if (seen == null || now - seen > RECOUNT_MS) out += Effect.CountAttempt(rule.id)
                        }
                        lastBlockedSeen[rule.id] = now
                        if (!passed(rule, m, now) && hit == null) hit = Triple(rule, v, false)
                    }
                }
                Bar.NoSite -> { m.lastHost = null; endVisit(m) }
                // A hidden toolbar keeps the last known site, so an expired pass is still enforced.
                Bar.Absent -> if (state is State.Idle || state is State.Banner) {
                    m.lastHost?.let { policy.match(it, now) }?.takeIf { !passed(it, m, now) }
                        ?.let { if (hit == null) hit = Triple(it, v, true) }
                }
                Bar.Editing, Bar.Unreadable -> Unit
            }
        }
        when (val s = state) {
            State.Idle -> hit?.let { trigger(it, now, out) }
            is State.Banner -> when {
                hit != null -> trigger(hit, now, out)
                now >= s.until || stillOnSite(s.pkg) == false -> dismiss(out)
            }
            is State.Blocking -> observeBlocking(s, hit, now, out)
            is State.Leaving -> observeLeaving(s, hit, now, out)
        }
    }

    private fun observeBlocking(s: State.Blocking, hit: Triple<ActiveRule, BrowserView, Boolean>?, now: Long, out: MutableList<Effect>) {
        if (hit != null) {
            // Same rule, unchanged: do not touch the window. Otherwise redraw for the new rule or the edited one.
            if (hit.first == s.rule && hit.second.pkg == s.pkg)
                state = s.copy(focused = hit.second.focused, absentSince = null, fromMemory = false)
            else trigger(hit, now, out)
            return
        }
        val bar = views.firstOrNull { it.pkg == s.pkg }?.bar
        when (bar) {
            null -> dismiss(out)                                // the browser is gone
            is Bar.Site, Bar.NoSite -> dismiss(out)             // another page, or the rule was switched off
            Bar.Editing, Bar.Unreadable -> Unit
            Bar.Absent -> {
                if (policy.rules.none { it.id == s.rule.id }) { dismiss(out); return }
                // The page under a full overlay cannot be scrolled, so a bar that stays away means a new screen.
                val since = s.absentSince ?: now
                if (!s.fromMemory && now - since >= ABSENT_RELEASE_MS) { memory[s.pkg]?.let(::forget); dismiss(out) }
                else state = s.copy(absentSince = since)
            }
        }
    }

    private fun observeLeaving(s: State.Leaving, hit: Triple<ActiveRule, BrowserView, Boolean>?, now: Long, out: MutableList<Effect>) {
        val m = memory[s.pkg]
        val bar = views.firstOrNull { it.pkg == s.pkg }?.bar
        when {
            bar == null -> {                                    // left the browser
                if (s.via == Via.BACK) m?.trapped = true        // the blocked tab is still there next time
                if (hit != null) trigger(hit, now, out) else dismiss(out)
            }
            hit != null && hit.second.pkg == s.pkg -> if (now >= s.deadline) {
                m?.trapped = true
                trigger(hit, now, out)
            }
            hit != null -> trigger(hit, now, out)
            bar is Bar.Site || bar is Bar.NoSite || bar is Bar.Editing -> dismiss(out)
            now - s.since >= LEAVE_ABSENT_MS -> { m?.let(::forget); dismiss(out) }
        }
    }

    private fun trigger(hit: Triple<ActiveRule, BrowserView, Boolean>, now: Long, out: MutableList<Effect>) {
        val (rule, view, fromMemory) = hit
        val m = memory.getValue(view.pkg)
        val again = (state as? State.Leaving)?.rule?.id == rule.id
        if (rule.mode == Mode.QUIET_BANNER) {
            m.visitPass = rule.id
            state = State.Banner(rule, view.pkg, now + BANNER_MS)
            out += Effect.ShowBanner(rule)
        } else {
            val continueAt = if (rule.mode == Mode.PAUSE_CHECK) now + rule.pauseSeconds * 1000L else null
            state = State.Blocking(rule, view.pkg, view.focused, fromMemory, continueAt)
            out += Effect.ShowBlock(rule, m.trapped, continueAt)
        }
        if (rule.speak && !again) out += Effect.Speak(rule)
    }

    private fun leave(s: State.Blocking, via: Via, ms: Long, action: Effect, now: Long, out: MutableList<Effect>) {
        state = State.Leaving(s.rule, s.pkg, via, now, now + ms)
        out += Effect.ShowLeaving(s.rule)
        out += action
    }

    private fun stillOnSite(pkg: String): Boolean? = when (val b = views.firstOrNull { it.pkg == pkg }?.bar) {
        null, Bar.NoSite -> false
        is Bar.Site -> memory[pkg]?.visitRule != null
        else -> null
    }

    private fun passed(rule: ActiveRule, m: Memory, now: Long) =
        !rule.locked && (m.visitPass == rule.id || (timedPass[rule.id] ?: 0) > now)

    private fun endVisit(m: Memory) { m.visitRule = null; m.visitPass = null; m.trapped = false }
    private fun forget(m: Memory) { m.lastHost = null; endVisit(m) }

    private fun markAway(now: Long) = memory.forEach { (pkg, m) ->
        if (m.awaySince == null && views.none { it.pkg == pkg }) m.awaySince = now
    }

    private fun dismiss(out: MutableList<Effect>) {
        if (state !is State.Idle) out += Effect.Dismiss
        state = State.Idle
    }

    private fun nextWake(now: Long): Long? {
        val times = ArrayList<Long>()
        when (val s = state) {
            State.Idle -> Unit
            is State.Blocking -> times += now + BLOCKING_POLL_MS
            is State.Leaving -> times += now + LEAVING_POLL_MS
            is State.Banner -> times += s.until
        }
        if (views.isNotEmpty()) {
            times += now + WATCHDOG_MS
            timedPass.values.filterTo(times) { it > now }
            if (policy.pausedUntil > now) times += policy.pausedUntil
        }
        return times.minOrNull()?.coerceAtLeast(now + 1)
    }

    companion object {
        const val LEAVE_MS = 1_500L            // the cooldown after Go back
        const val CLEAN_PAGE_MS = 3_000L
        const val LEAVE_ABSENT_MS = 600L
        const val ABSENT_RELEASE_MS = 1_500L
        const val AWAY_MS = 30_000L            // longer away than this ends the visit
        const val RECOUNT_MS = 10_000L
        const val ALLOW_MS = 120_000L
        const val BANNER_MS = 4_000L
        const val WATCHDOG_MS = 3_000L
        const val BLOCKING_POLL_MS = 1_000L
        const val LEAVING_POLL_MS = 250L
        const val RETRY_ACTIVE = 300L
        const val RETRY_IDLE = 1_000L
    }
}
```

## 5. Android shell

### 5.1 Reading the bar

Order: known ids, Firefox Compose tag, Chromium's new tab search box, bounded search.

- `findAccessibilityNodeInfosByViewId` resolves the id inside the browser process and only walks real views [S4], so it is cheap and cannot match page content. It also cannot find Compose tags, which is why Firefox needs a walk.
- **Limits for any walk:** depth 20, 200 nodes, 40 children per node, 60 ms, breadth first.
- **Page content is excluded** by never entering a node whose class contains `WebView` or `GeckoView`. ActivityWatch had ANRs from walking the page in Firefox and fixed them this way [S12].
- **Bottom toolbar:** a known id works wherever the bar is. The last-resort search accepts the top quarter or the bottom quarter of the browser window, and needs a native id (`pkg:id/…`) that names an address bar. Page elements expose HTML ids without that prefix, and bookmarks or history rows do not carry such ids.
- Never accept a node only because its text looks like a domain.

```kotlin
class BrowserSpec(val viewIds: List<String>, val composeTag: String? = null)

private val CHROMIUM = BrowserSpec(listOf("url_bar"))
private val SAMSUNG = BrowserSpec(listOf("location_bar_edit_text", "custom_tab_toolbar_url_bar_text"))
val BROWSERS = mapOf(
    "com.sec.android.app.sbrowser" to SAMSUNG,
    "com.sec.android.app.sbrowser.beta" to SAMSUNG,
    "com.android.chrome" to CHROMIUM,
    "com.brave.browser" to CHROMIUM,
    "com.microsoft.emmx" to CHROMIUM,
    "org.mozilla.firefox" to BrowserSpec(
        listOf("mozac_browser_toolbar_url_view", "url_bar_title"), composeTag = "ADDRESSBAR_URL_BOX"),
)

/** Runs on the "reader" HandlerThread. One read at a time. Returns null when the screen could not be read. */
class BrowserReader(private val service: AccessibilityService) {

    fun read(): List<BrowserView>? {
        val windows = runCatching { service.windows }.getOrNull()
        if (windows.isNullOrEmpty()) return null
        val views = ArrayList<BrowserView>()
        var unreadableApp = false
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION || w.isInPictureInPictureMode) continue
            val root = runCatching { w.root }.getOrNull()
            if (root == null) { unreadableApp = true; continue }
            val pkg = root.packageName?.toString() ?: continue
            val spec = BROWSERS[pkg] ?: continue
            views += BrowserView(pkg, w.isFocused, runCatching { bar(root, w, pkg, spec) }.getOrDefault(Bar.Unreadable))
        }
        return if (views.isEmpty() && unreadableApp) null else views
    }

    private fun bar(root: AccessibilityNodeInfo, w: AccessibilityWindowInfo, pkg: String, spec: BrowserSpec): Bar {
        // The beta may report the stable package's ids, so both prefixes are tried.
        for (prefix in setOf(pkg, pkg.removeSuffix(".beta"))) for (id in spec.viewIds) {
            root.findAccessibilityNodeInfosByViewId("$prefix:id/$id").orEmpty()
                .firstOrNull { it.isVisibleToUser }?.let { return parse(it, BarSyntax.PLAIN) }
        }
        if (spec.composeTag != null) {
            val start = root.findAccessibilityNodeInfosByViewId("$pkg:id/composable_toolbar").orEmpty().firstOrNull() ?: root
            search(start) { it.viewIdResourceName == spec.composeTag }
                ?.let { return parse(it, BarSyntax.FIREFOX_DESCRIPTION) }
        }
        if (root.findAccessibilityNodeInfosByViewId("$pkg:id/search_box_text").orEmpty().any { it.isVisibleToUser })
            return Bar.NoSite                                       // Chromium's own new tab page
        return search(start = root) { looksLikeBar(it, w) }?.let { parse(it, BarSyntax.PLAIN) } ?: Bar.Absent
    }

    private fun parse(n: AccessibilityNodeInfo, syntax: BarSyntax): Bar {
        if (n.isFocused) return Bar.Editing
        val text = n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription
        return Address.parseBar(text, syntax)
    }

    /** Last resort for a renamed id. Needs a native id that names an address bar AND a place at a window edge. */
    private fun looksLikeBar(n: AccessibilityNodeInfo, w: AccessibilityWindowInfo): Boolean {
        val id = n.viewIdResourceName ?: return false
        if (":id/" !in id || BAR_WORDS.none { it in id.substringAfter(":id/") }) return false
        if (n.text.isNullOrBlank() && !n.isEditable) return false
        val win = Rect().also(w::getBoundsInScreen)
        val r = Rect().also(n::getBoundsInScreen)
        val edge = win.height() / 4
        return r.centerY() < win.top + edge || r.centerY() > win.bottom - edge      // top OR bottom toolbar
    }

    /** Breadth first: toolbars are shallow. Never enters the page. */
    private fun search(start: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val stopAt = SystemClock.elapsedRealtime() + MAX_MS
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>().apply { add(start to 0) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < MAX_NODES && SystemClock.elapsedRealtime() < stopAt) {
            val (n, depth) = queue.removeFirst()
            val cls = n.className?.toString().orEmpty()
            if ("WebView" in cls || "GeckoView" in cls) continue    // page content starts here
            if (match(n)) return n
            if (depth < MAX_DEPTH) for (i in 0 until minOf(n.childCount, MAX_CHILDREN)) n.getChild(i)?.let { queue.add(it to depth + 1) }
        }
        return null
    }

    private companion object {
        const val MAX_DEPTH = 20; const val MAX_NODES = 200; const val MAX_CHILDREN = 40; const val MAX_MS = 60L
        val BAR_WORDS = listOf("url", "location_bar", "address", "omnibox")
    }
}
```

`recycle()` is not needed: it does nothing from API 33, and below that the garbage collector handles it.

### 5.2 Service

```kotlin
class BlockerService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var readerThread: HandlerThread
    private lateinit var readerHandler: Handler
    private val engine = BlockEngine()
    private val overlay by lazy { OverlayHost(this, onEvent = ::feed) }
    private var reading = false; private var readAgain = false
    private var lastReadAt = 0L; private var failures = 0; private var browserInFront = false

    private val now get() = SystemClock.elapsedRealtime()
    private val wake = Runnable { requestRead() }

    override fun onServiceConnected() {
        readerThread = HandlerThread("bar-reader").also { it.start() }
        readerHandler = Handler(readerThread.looper)
        registerReceiver(systemEvents, IntentFilter().apply {            // system broadcasts only
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SHUTDOWN)
        })
        // repo.policy already has locks, pause and enabled flags applied (section 7)
        scope.launch { repo.policy.collect { feed(Event.PolicyChanged(it)) } }      // Dispatchers.Main.immediate
        ServiceHealth.connected.value = true
        setBrowserInFront(false, force = true)
        requestRead()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        when (e.eventType) {
            TYPE_WINDOWS_CHANGED -> { requestRead(); settle() }                      // has no package name
            TYPE_WINDOW_STATE_CHANGED -> if (e.packageName?.toString() !in NOISE) { requestRead(); settle() }
            else -> if (e.packageName?.toString() in BROWSERS) requestRead()         // content and text changes
        }
    }

    /** Leading and trailing throttle: at most one read per READ_GAP_MS, and the last change is always read. */
    private fun requestRead() {
        if (reading) { readAgain = true; return }
        main.removeCallbacks(startRead)
        main.postDelayed(startRead, (lastReadAt + READ_GAP_MS - now).coerceAtLeast(0))
    }
    private val startRead = Runnable {
        if (reading) return@Runnable
        reading = true; lastReadAt = now
        readerHandler.post {
            val result = runCatching { reader.read() }.getOrNull()
            main.post { reading = false; onRead(result); if (readAgain) { readAgain = false; requestRead() } }
        }
    }

    private fun onRead(views: List<BrowserView>?) {
        if (!powerManager.isInteractive) return
        repo.tick()                                                                  // lock and pause expiry
        overlay.setCovered(shadeOpen)      // from the same read: a focused TYPE_SYSTEM window, see 5.3
        if (views == null && ++failures < MAX_FAILURES) return feed(Event.ReadFailed)
        failures = 0
        setBrowserInFront(!views.isNullOrEmpty())
        ServiceHealth.onRead(views.orEmpty())
        feed(Event.Observed(views.orEmpty()))      // after 10 failures in a row: let go rather than trap the phone
    }

    private fun feed(event: Event) {
        val d = engine.on(event, now)
        d.effects.forEach(::perform)
        main.removeCallbacks(wake)
        d.wakeAt?.let { main.postDelayed(wake, (it - now).coerceAtLeast(0)) }
    }

    private fun perform(e: Effect) = when (e) {
        is Effect.ShowBlock -> overlay.showBlock(e); is Effect.ShowLeaving -> overlay.showLeaving(e.rule)
        is Effect.ShowBanner -> overlay.showBanner(e.rule); Effect.Dismiss -> overlay.dismiss()
        Effect.PressBack -> { performGlobalAction(GLOBAL_ACTION_BACK); Unit }
        Effect.PressHome -> { performGlobalAction(GLOBAL_ACTION_HOME); Unit }
        is Effect.OpenCleanPage -> openCleanPage(e.pkg)
        is Effect.CountAttempt -> repo.countAttempt(e.ruleId); is Effect.Speak -> speech.say(e.rule)
    }

    /** Extra reads after a window change: a browser that has just opened has no toolbar text yet. */
    private fun settle() { for (ms in longArrayOf(300, 800, 1600)) main.postDelayed(wake2, ms) }   // remove old ones first

    /** Content events are only subscribed while a browser is on screen. This is the main battery saving. */
    private fun setBrowserInFront(front: Boolean, force: Boolean = false) {
        if (front == browserInFront && !force) return
        browserInFront = front
        val info = serviceInfo ?: return
        info.eventTypes = TYPE_WINDOW_STATE_CHANGED or TYPE_WINDOWS_CHANGED or
            if (front) TYPE_WINDOW_CONTENT_CHANGED or TYPE_VIEW_TEXT_CHANGED else 0
        runCatching { serviceInfo = info }
    }

    private companion object {
        const val READ_GAP_MS = 200L; const val MAX_FAILURES = 10
        // plus the current IME package from Settings.Secure.DEFAULT_INPUT_METHOD
        val NOISE = setOf("com.clearpath.blocker", "com.android.systemui", "com.samsung.android.honeyboard", null)
    }
}
```

Notes:
- **Reads run on their own thread.** A node call can block for seconds if the browser hangs, and the service shares its main thread with the UI. The engine and overlay stay on the main thread.
- In `onUnbind` and `onDestroy`: dismiss the overlay, unregister the receiver, cancel the scope, quit the thread, remove all callbacks, set `ServiceHealth.connected = false`. `onInterrupt` does nothing.
- `ACTION_SCREEN_OFF` feeds `ScreenOff`. `ACTION_SCREEN_ON` and `ACTION_USER_PRESENT` call `requestRead()`. Handler time stops in deep sleep, so these reads are what catch up expired timers.
- Wrap `onAccessibilityEvent` in `runCatching`. A crash here restarts the service; repeated crashes leave the user unprotected.

### 5.3 Overlay windows

| | HARD_BLOCK, PAUSE_CHECK | QUIET_BANNER |
|---|---|---|
| Size | MATCH_PARENT × MATCH_PARENT | MATCH_PARENT × WRAP_CONTENT, side margins 12 dp |
| Type | `TYPE_ACCESSIBILITY_OVERLAY` | same |
| Flags | `FLAG_NOT_FOCUSABLE \| FLAG_HARDWARE_ACCELERATED` | plus `FLAG_NOT_TOUCH_MODAL` |
| Format | `PixelFormat.OPAQUE` | `TRANSLUCENT` |
| Gravity | `TOP or START` | `TOP or CENTER_HORIZONTAL`; use `BOTTOM` if the address bar was read in the top quarter |
| `softInputMode` | `SOFT_INPUT_ADJUST_NOTHING` | same |
| `windowAnimations` | 0, animate the content instead | 0 |
| `title` | "Clearpath block" (seen in `dumpsys window`) | "Clearpath banner" |

- **Do not use `FLAG_LAYOUT_IN_SCREEN` or `FLAG_LAYOUT_NO_LIMITS`, and leave `fitInsetsTypes` alone.** Accessibility overlays sit *above* the status bar, shade and navigation bar (layer 31 against 15, 17 and 24) [S13]. A window over the bars would swallow the 3-button navigation and hide the shade handle. The default keeps us between the bars.
- For the designer: the browser's status bar strip stays visible above the block screen. Entry animation must start from an opaque first frame, or the page shows through.
- **Notification shade:** it opens *under* our overlay. When a `TYPE_SYSTEM` window is focused, set the overlay to `GONE`; return to `VISIBLE` when it is not. AOSP makes the open shade focusable [S13]. One UI is UNVERIFIED; fallback: a system window taller than half the screen.
- Heads-up notifications are hidden while blocked. A full-screen incoming call becomes the front window and dismisses the overlay.
- The overlay takes all touches but not keys. A hardware keyboard could still scroll the page. Accepted.
- Audio can continue under the overlay. On ShowBlock request `AUDIOFOCUS_GAIN_TRANSIENT`, and abandon it on Dismiss. Browsers normally pause; UNVERIFIED per browser.
- Reuse one attached view for Blocking and Leaving and only change its content. Guard `addView`, `updateViewLayout` and `removeViewImmediate` with `runCatching`. If `addView` fails, press Home so the site is still not usable.
- A `ComposeView` here needs its own `LifecycleOwner`, `SavedStateRegistryOwner` and `ViewModelStoreOwner`. Build it from a themed context. Move the lifecycle to RESUMED on show and DESTROYED on final removal. Dialogs, popups and text fields do not work in this window: do not use them.
- Rotation: the window resizes by itself. Do not recreate it.
- TalkBack users can reach accessibility overlays without focus. Give the title `heading()` and a live region.

### 5.4 Speech

Create `TextToSpeech` on the first cue. If init fails, stay silent. Speak "`<site>` is blocked" with `QUEUE_FLUSH`, once per visit block. Stop on Dismiss. Shut down 60 s after the last cue to free memory.

## 6. Situations

| Situation | What happens | Covered |
|---|---|---|
| Toolbar hidden by scrolling | Site was read before it could be scrolled; last site is remembered | Yes |
| Full-screen video | Same | Yes |
| Tab switcher | No bar. An existing pass or visit is untouched. Choosing a blocked tab shows the bar, then blocks | Yes |
| Reader mode | Chromium shows the original host. Samsung and Firefox UNVERIFIED | Mostly |
| Custom tab from another app | Runs in the browser's package with its own ids. Back returns to the app | Yes; Samsung id UNVERIFIED |
| WebView inside another app | Not a browser package | **No** |
| Secret / incognito | Same package and bar. Screenshot protection does not hide nodes: UNVERIFIED on a phone | Expected yes |
| Home-screen web app (PWA) without a bar | Nothing to read | **No**. Tell the user to delete those shortcuts |
| Chrome's long-press "Preview page" sheet | The main bar keeps showing the first site | **No** |
| Split screen, popup view | All visible browser windows are read. The overlay covers the full screen | Yes |
| Two windows of the same browser | The blocked one wins | Yes; attempt count may be off by one |
| Picture-in-picture | Ignored | **No** |
| Recents / Home | Browser window gone, overlay dismissed. Returning within 30 s blocks again, not counted | Yes |
| Rotation | Overlay stays; bar may vanish briefly, released only after 1.5 s without a bar | Yes |
| System Back under the overlay | Goes to the browser. The overlay leaves when the page changes | Yes |

## 7. Strict lock

### 7.1 Clocks

| Clock | Use | Reason |
|---|---|---|
| `elapsedRealtime` | the countdown | Includes sleep; the user cannot set it |
| `Settings.Global.BOOT_COUNT` | detects a reboot | `elapsedRealtime` restarts at boot. If unreadable, "elapsed went backwards" is the fallback |
| `SystemClock.currentNetworkTimeClock()` (API 33+) | credits time spent powered off | The user cannot change it; needs no internet permission; throws when unknown [S14] |
| wall clock | **never** | The user can change it |

After a reboot the lock continues from the last saved remaining time, minus the time since boot. When network time becomes available, the powered-off time is credited too. Network time is used only for that gap and may only shorten the lock. Without network time, or on API 26 to 32, powered-off time does not count, so the lock ends **late**, never early. Google says network time is not a security-grade clock. That is acceptable for self-control.

"1 day" is 24 hours, not "until midnight".

### 7.2 Code (compiled, tested)

```kotlin
/** networkUtc comes from SystemClock.currentNetworkTimeClock() on API 33+, null when it throws or below 33. */
data class ClockReading(val elapsed: Long, val bootCount: Int, val networkUtc: Long?)

data class Lock(
    val ruleIds: Set<String>,
    val remainingMs: Long,        // as of anchorElapsed in boot bootCount
    val bootCount: Int,           // Settings.Global.BOOT_COUNT, -1 when unreadable
    val anchorElapsed: Long,
    val trustedEndUtc: Long?,     // network-time end; null until network time has been seen once
    val gapPending: Boolean = false,   // a reboot happened and the powered-off time is not credited yet
)

object LockClock {
    val DURATIONS = setOf(60 * 60_000L, 24 * 60 * 60_000L)

    fun start(ruleIds: Set<String>, durationMs: Long, c: ClockReading): Lock {
        require(durationMs in DURATIONS && ruleIds.isNotEmpty())
        return Lock(ruleIds, durationMs, c.bootCount, c.elapsed, c.networkUtc?.plus(durationMs))
    }

    /** Brings the lock up to date. Returns null when it has ended. The wall clock is never an input. */
    fun advance(lock: Lock, c: ClockReading): Lock? {
        val rebooted = (lock.bootCount >= 0 && c.bootCount >= 0 && lock.bootCount != c.bootCount) ||
            c.elapsed < lock.anchorElapsed
        val ran = if (rebooted) c.elapsed else c.elapsed - lock.anchorElapsed   // after a reboot: time since boot
        var remaining = lock.remainingMs - ran
        var gap = lock.gapPending || rebooted
        var end = lock.trustedEndUtc
        if (c.networkUtc != null) {
            if (gap && end != null) remaining = minOf(remaining, end - c.networkUtc)   // may only shorten
            gap = false
            if (end == null) end = c.networkUtc + remaining
        }
        if (remaining <= 0) return null
        return lock.copy(remainingMs = remaining, bootCount = c.bootCount, anchorElapsed = c.elapsed,
            trustedEndUtc = end, gapPending = gap)
    }
}
```

### 7.3 When it runs

`repo.tick()` calls `LockClock.advance`. Call it: on load, on every bar read, on screen on, on UI resume, and every second while a countdown is visible. The in-memory anchor moves each time. Save to disk every 5 minutes, on screen off, on `ACTION_SHUTDOWN`, and at once when a reboot is detected. At worst a reboot adds up to 5 minutes, or more if our process had been dead.

If the process was dead when the lock ended, the first `tick()` after loading ends it. Nothing needs an alarm: with no process there is no blocking and no UI to correct.

**On expiry**, in one write: set `enabled = false` for all locked rules, clear the lock, clear their passes. If one of those sites is on screen, the policy change dismisses the overlay.

### 7.4 What is refused

Put this in one pure function, `LockGuard.check(op, state): Allowed | Refused(reason)`, called inside `RuleRepository.update`. The UI also disables the controls, but the repository is what enforces.

| Operation | During a lock |
|---|---|
| Turn off, delete, edit (any field) a locked rule | Refused |
| Allow 2 min / Continue on a locked rule | Not offered, and refused by the engine |
| Pause all | Refused |
| Import a backup, reset the app data from our UI | Refused |
| Cancel or shorten the lock | Refused; there is no hidden escape |
| Start another lock, or add rules to it | Refused in v1 (keeps one lock, one end time) |
| Turn on or add an unlocked rule; edit an unlocked rule | Allowed |
| Export, theme, speech on/off | Allowed |

Starting a lock: at least one enabled rule selected; ask for confirmation showing the end time; cancel Pause all and all passes for those rules; write to disk **twice** (so the backup copy also contains the lock) before the UI says it is locked.

### 7.5 Honest limits of the lock

The app cannot stop the user from turning off the accessibility service, force stopping, clearing data, uninstalling, or using another browser or the native apps. Clearing data or uninstalling deletes the lock. Say this in the lock screen's help text. Do not add tricks that close the Settings app: they are fragile and can lock a person out of their own phone.

## 8. Persistence

One file for rules and lock, one for counters, both in `noBackupFilesDir`, so a restored backup cannot bring back an old state.

`state.json`:

```json
{
  "version": 1,
  "rules": [
    { "id": "instagram", "name": "Instagram", "builtIn": true, "enabled": true,
      "domains": ["instagram.com", "instagr.am", "ig.me", "threads.net", "threads.com"],
      "mode": "HARD_BLOCK", "message": "", "pauseSeconds": 5, "allowTwoMinutes": false, "speak": false }
  ],
  "pause": { "untilElapsed": 0, "bootCount": 0 },
  "lock": { "ruleIds": ["instagram"], "remainingMs": 3600000, "bootCount": 42,
            "anchorElapsed": 123456, "trustedEndUtc": 1790000000000, "gapPending": false }
}
```

`stats.json`: `{ "version": 1, "days": { "2026-12-25": { "instagram": 4 } } }`. Keep 60 days. Write at most every 2 s and on screen off. Losing it is harmless.

Rules:
- `lock` is null when not locked. `pause` is dropped when the boot count differs, so a reboot ends a pause.
- Built-in rules cannot be deleted and their domain lists come from code, so an app update can extend them.
- Clamp on load: `pauseSeconds` to 3, 5, 8 or 10; unknown mode to HARD_BLOCK; domains through `hostOf`, dropping invalid ones; duplicate ids dropped; `remainingMs` to 24 h at most.
- A higher `version` than we know: read what we can, never overwrite until the user changes something.
- **Unit tests:** the Android stub of `org.json` throws on the JVM. Add `testImplementation("org.json:json:<version>")`.

```kotlin
/** Plain java.io, so it can be tested on the JVM. All writes go through one single-thread dispatcher. */
class SafeFile(private val dir: File, private val name: String) {
    private val main = File(dir, name); private val bak = File(dir, "$name.bak"); private val tmp = File(dir, "$name.tmp")

    fun write(text: String) {
        FileOutputStream(tmp).use { it.write(text.toByteArray()); it.flush(); it.fd.sync() }
        if (main.exists() && !main.renameTo(bak)) { bak.delete(); main.renameTo(bak) }
        if (!tmp.renameTo(main)) throw IOException("rename failed: $name")
    }

    /** First file that parses wins. tmp is never read: it may be half written. */
    fun <T> read(parse: (String) -> T): Loaded<T> {
        for (f in listOf(main, bak)) {
            if (!f.exists()) continue
            runCatching { parse(f.readText()) }.onSuccess { return Loaded.Ok(it, fromBackup = f == bak) }
        }
        return if (main.exists() || bak.exists()) Loaded.Corrupt else Loaded.Missing
    }
}
```

- Crash between the two renames: `main` is missing and `bak` is the previous good state. Covered.
- `Missing`: first run, create defaults with all three built-in rules off (the onboarding turns them on).
- `Corrupt`: defaults with all three **on** as HARD_BLOCK, no lock, and a one-time message in the UI. Keep the bad file as `state.json.bad`.
- Backup import: parse, validate, preview, then replace rules only. Never import `lock`, `pause` or counters. Limit the file to 256 KB and 200 rules.

`RuleRepository` is a singleton created in `Application`. It holds `StateFlow<AppState>`. `update(op)` is synchronized: tick, `LockGuard.check`, change memory, then queue the write. `policy: Flow<Policy>` maps enabled rules to `ActiveRule`, applies `enforcedAsLocked()` to locked ids, and uses `distinctUntilChanged()`.

## 9. Performance

| Measure | Value |
|---|---|
| Events with no browser on screen | window changes only |
| Events with a browser on screen | plus content and text changes, from any app; dropped at once if the package is not a browser |
| Read throttle | 200 ms between reads, last change always read |
| Reads after a window change | also at 300, 800 and 1600 ms |
| Safety read with a browser on screen | every 3 s; every 1 s while blocking; every 250 ms while leaving |
| No browser, or screen off | no timer at all |
| Fast path | one `findAccessibilityNodeInfosByViewId` call; no tree walk except in Firefox |

Changing `eventTypes` at runtime through `setServiceInfo` is supported [S4]. A comparable reader used about 1.3 % CPU while browsing on an S25 and almost none when idle [S5]. Expect several times that on a mid-range phone (UNVERIFIED). Goal: block visible within 500 ms of the address appearing. Measure it in the release build; debug Compose is much slower.

If the last-resort search fails 5 times in a row for a browser, run it only every 2 s until that browser's version changes.

## 10. Staying alive and telling the truth about it

What AOSP 13 does (read in source [S15]); One UI may differ:

| Case | Result |
|---|---|
| Process killed for memory | The system's binding restarts it. The setting stays on |
| App updated | Service is unbound, then bound again after the update |
| **Force stop** | The service is **removed from the enabled list**. The user must turn it on again |
| Reboot | Restarts after the first unlock |

No foreground service is needed: the system binds the service with a priority flag. Samsung's battery features may still interfere, and users report services turning off by themselves [S16]. Ask the user to do this once: Settings > Battery and device care > Battery > Background usage limits > **Never sleeping apps** > add Clearpath. Menu names vary.

**Android 13 restricted settings.** An APK opened from a file manager or browser gets the accessibility switch greyed out. Android 13 applies this only to installs marked as local or downloaded files, so `adb install` avoids it [S17]. The way through: try the switch once, then App info > three-dot menu > **Allow restricted settings**, then turn it on. Onboarding must show these steps with a button to App info. A manual update may bring the restriction back (UNVERIFIED).

**Health state** for the UI. Service and UI share one process, so this is direct:

```kotlin
enum class Health { OFF, STARTING, NOT_CONNECTED, CANNOT_READ_BROWSER, OK }

fun health(enabledInSettings: Boolean, connected: Boolean, msSinceProcessStart: Long, blindBrowser: String?) = when {
    !enabledInSettings -> Health.OFF
    !connected && msSinceProcessStart < 5_000 -> Health.STARTING       // the system is still binding us
    !connected -> Health.NOT_CONNECTED                                 // "Turn it off and on again"
    blindBrowser != null -> Health.CANNOT_READ_BROWSER
    else -> Health.OK
}
```

- `enabledInSettings`: split `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` on `:`, compare with `ComponentName.unflattenFromString` (never compare raw text: both short and long forms exist). Watch the setting with a `ContentObserver` while the UI is visible, and check on resume.
- `connected`: set in `onServiceConnected`, cleared in `onUnbind` and `onDestroy`. `AccessibilityManager.getEnabledAccessibilityServiceList` also lists only *bound* services in AOSP 13 [S15], so it can serve as a cross-check.
- `blindBrowser`: 40 reads in a row with that browser in front and only `Absent` or `Unreadable`. One good read clears it. Browser ids do change, and without this the failure is silent.
- Do not show "Protected" unless the state is OK.
- Add a "Test my browser" row per installed browser: opens `https://example.com/` there and reports whether the bar was read. This is the best substitute for having the phone.

## 11. Known limits, in plain words

- Works only in the six listed browser packages. Another browser is not blocked.
- Does not affect the Facebook, Instagram or X apps, or pages shown inside other apps.
- Home-screen web apps and Chrome's preview sheet have no address to read.
- Copies of a site on another address are not blocked: web.archive.org, Google Translate, proxies, search-result caches, raw IP addresses.
- Embedded posts, like buttons and "Log in with Facebook" buttons still appear on other sites. The login page itself is blocked.
- The page may show for a moment, and its sound may start, before the block appears.
- A browser update can rename the address bar. The app will say it cannot read that browser, but will not block there until updated.
- The strict lock is a commitment aid, not a security barrier (7.5).

## 12. Unit tests, by priority

**P0, must pass before any release**
1. Every row of table 3.3, including U+200E, userinfo, trailing dot, several words, Firefox title.
2. Matching: `notfacebook.com`, `facebook.com.evil.org`, `netflix.com` do not match; deep subdomains do.
3. A focused bar never triggers, in any mode.
4. Go back: no re-trigger inside 1.5 s; still blocked at 1.5 s gives the clean page button; Back closing the browser marks it trapped; trapped clears on an allowed page.
5. `wakeAt` is never null while Blocking, Leaving or Banner, and is null with no browser on screen.
6. Lock: normal countdown; wall clock is not an input; reboot; reboot without boot count; powered-off credit; network time ignored within one boot; expiry exactly at zero.
7. `LockGuard`: every row of 7.4.
8. Locked PAUSE and BANNER rules are enforced as HARD_BLOCK without Allow; Pause all does not affect them; starting a lock kills existing passes.
9. Lock expiry turns the locked rules off, including on load after the process was dead.

**P1**

10. Attempts: rechecks, same-rule pages, Go back failure, pass expiry and a return within 30 s add nothing; a new visit adds one.
11. Same reading twice produces no effects (no flicker).
12. Hidden bar: pass expiry still blocks; absent bar releases a normal block after 1.5 s and never releases a from-memory block.
13. Continue refused before the countdown ends; pass ends on another site or after 30 s away.
14. `SafeFile`: truncated main, missing main with a backup, both corrupt, crash between renames, `tmp` ignored.
15. State JSON round trip; clamping of bad values; unknown mode; newer version.
16. Domain input: pasted links, `www.`, duplicates, wider domain, `co.uk`, IP address.

**P2**

17. Split screen: unfocused browser uses Home; blocked window wins over an allowed one of the same browser.
18. ReadFailed never dismisses. Ten in a row do (shell test with a fake reader).
19. `health()` table.
20. Import refuses oversized files and ignores the lock section.

Items 1 to 6, 8, 10 to 13, 16 and 17 already exist as checks in `Test.kt` (session scratch folder, path in the hand-over report). Port them before that folder is cleared.

## 13. Manual checklist on a phone

Use a release build. Note One UI and browser versions first. Do not run `uiautomator dump` during behaviour tests: it disconnects the service and brings it back [S5].

**Setup**
- [ ] Install from the APK file. Restricted-settings steps work as shown in onboarding.
- [ ] Turn the service on. The app shows OK within 5 s.
- [ ] "Test my browser" passes for Samsung Internet, Brave and Chrome.

**In Samsung Internet, then Brave, then Chrome**
- [ ] Type `instagram.com`: nothing appears while typing; the block appears after Enter.
- [ ] Open a blocked site from search results, a bookmark, and a link in a message.
- [ ] Search for "facebook login": results are not blocked.
- [ ] Go back after a search returns to the results, with no flash of the blocked page.
- [ ] Open a blocked link in a new tab with no history: Go back, then the clean page button works. Note whether `about:blank` opened.
- [ ] Home, reopen the browser: blocked at once, clean page button offered if Back had failed.
- [ ] System Back (gesture and 3 buttons) while blocked goes to the previous page.
- [ ] Navigation bar buttons work while blocked.
- [ ] Secret / incognito tab is blocked.
- [ ] Allow 2 min, scroll until the toolbar hides, wait: it blocks again.
- [ ] Pause check: Continue is disabled until zero. Banner: 4 s, page usable, tap closes it.
- [ ] Desktop site, reader mode, full-screen video, landscape.
- [ ] Samsung Internet only: address bar at the bottom, then at the top.

**System**
- [ ] Pull down the shade while blocked: it is usable and the block returns after.
- [ ] Recents, app switch, screen off and on, split screen, popup view: no overlay left over another app.
- [ ] Receive a call while blocked.
- [ ] Open a link in a custom tab from another app: blocked; Back returns to that app.
- [ ] Scroll a heavy page for a minute in an unblocked site: no stutter compared with the service off.

**Lock**
- [ ] 60 minutes: turn off, edit, delete, pause all and import are all refused.
- [ ] Move the clock forward a day: still locked, same time left.
- [ ] Reboot: still locked; time left is right within a few minutes.
- [ ] Swipe the app from Recents: still blocking.
- [ ] After the end: sites open, rules off.

**Survival**
- [ ] Update the APK over the old one: service still connected.
- [ ] Force stop: the app says OFF when reopened, not Protected.
- [ ] Leave the phone idle overnight: still blocking in the morning.

## 14. Sources

- [S2] AOSP 13 `SystemActionPerformer.sendDownAndUpKeyEvents`
- [S3] AOSP 13 `AccessibilityController.updateUnaccountedSpace`, `AccessibilityWindowManager.computePartialInteractiveRegionForWindowLocked`
- [S4] AOSP 13 `AbstractAccessibilityServiceConnection` (`wantsEventLocked`, event dispatch), `AccessibilityInteractionController`, `AccessibilityServiceInfo.updateDynamicallyConfigurableProperties`
- [S5] HandLive device report (Galaxy S25 Ultra, Android 16): https://github.com/HandLive/handlive , `plans/20260925-implementation/reports/phase-06-spike-g6.md`
- [S6] Chromium main: `UrlBar.java`, `CustomTabToolbarUnitTest.java`, `IntentHandler.java`, `ExternalIntentUrlChecker.java`, `TabStateBrowserControlsVisibilityDelegate.java`, `AccessibilityState.java`
- [S7] https://github.com/digitalhabits/dh-blocker/pull/75 (Pixel 8, Samsung Internet 30.0.0.67)
- [S8] https://github.com/naimhasan2711/reelsblocker , `docs/DETECTION_RULES.md`
- [S9] mozilla-firefox/firefox: `compose/browser-toolbar/.../ui/Origin.kt`, `BrowserToolbarTestTags.kt`
- [S10] AOSP 10, 13 and 16 `AccessibilityServiceConnection.bindLocked`; public rules: https://developer.android.com/guide/components/activities/background-starts
- [S11] https://github.com/Fbada006/Focal , `docs/android-blocking-engine.md`
- [S12] https://github.com/ActivityWatch/aw-android , `WebWatcher.kt`, issue 421
- [S13] AOSP 13 `WindowManagerPolicy.getWindowLayerFromTypeLw`, `WindowManager.LayoutParams`, `NotificationShadeWindowControllerImpl.applyFocusableFlag`
- [S14] https://developer.android.com/reference/android/os/SystemClock
- [S15] AOSP 13 `AccessibilityManagerService` (`onPackageUpdateFinished`, `onHandleForceStop`, `getEnabledAccessibilityServiceList`)
- [S16] https://dontkillmyapp.com/samsung , https://www.samsung.com/us/support/answer/ANS00088422/ , https://community.norton.com/t/accessibility-service-automatically-toggles-off-on-samsung-devices-s23-ultra-tab-s5e-device/494122
- [S17] AOSP 13 `InstallPackageHelper.enableRestrictedSettings`; steps: https://support.eset.com/en/kb8366-accessibility-restriction-on-android-13-for-apps-installed-from-apk-file

AOSP files: https://android.googlesource.com/platform/frameworks/base/ . Bottom address bar in Samsung Internet: https://developer.samsung.com/browser/release-note.html (16.0.2.19).
