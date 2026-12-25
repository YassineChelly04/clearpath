# Clearpath

Native Android app (Kotlin, Compose) that blocks chosen websites inside the phone's browsers with an accessibility service. Offline: no permissions, no analytics.

Verify: `./gradlew testDebugUnitTest lintDebug assembleDebug` (JDK 17+, SDK 36). `assembleRelease` gives the fast APK for the phone; it is signed with the local debug key.

## Layout (`app/src/main/java/com/clearpath/blocker`)
- `engine/` pure Kotlin, no Android: address parsing, matching, block state machine, lock clock. Test changes here on the JVM.
- `data/` `RuleRepository` is the only place state changes, and it enforces the strict lock. `StateCodec`, `SafeFile`, `AttemptStore`, `CorePresets`.
- `service/` `BlockerService` (shell around the engine), `BrowserReader`, `OverlayHost`/`OverlayViews` (plain Views), `ServiceHealth`.
- `viewmodel/`, `ui/` Compose screens. `ui/theme/DesignTokens.kt` is shared with the overlays.

Specs: `docs/ENGINE_SPEC.md` and `docs/DESIGN_SYSTEM.md`.

## Rules that are easy to break
- Overlays must stay `FLAG_NOT_FOCUSABLE`: a focusable one receives its own Back press.
- Samsung Internet prefixes the address with U+200E. Always parse through `Address`.
- Never use the wall clock for the lock, or an animator for the hold-to-lock and pause timers.
- Never set `packageNames` in the service config.
- The UI may not claim blocking is on unless `ServiceHealth` says so.
- A lock covers the sites that are on (all, if none are). When it ends they switch off.
- Design: corner radius 0, no shadows or gradients, spacing 4/8/12/16/24/32, green for a working gate and the strict lock, status always in words. Site tiles carry the only other colours, so they are easy to recognise at a glance.
