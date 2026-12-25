![Clearpath: Not right now. Shuts Instagram, Facebook, X and any site you choose, inside your phone's browser.](docs/images/hero.png)

# Clearpath

An Android app that blocks distracting websites inside your phone's browsers. Open instagram.com and a gate closes over the page instead.

It works offline. The app has no internet permission, no analytics and no account, so nothing you browse can leave the phone.

**[Download the latest APK](../../releases/latest)** · Android 8.0 or newer · 1.6 MB

## What it does

| Block | Lock | Pause |
|:---:|:---:|:---:|
| <img src="docs/images/block.png" width="240" alt="Full-screen block over Facebook with Go back and Home buttons"> | <img src="docs/images/lock.png" width="240" alt="Confirmation for a 60-minute strict lock, started by holding a button"> | <img src="docs/images/pause.png" width="240" alt="Pause check with Go back and Continue buttons"> |
| Covers the page until you leave | 60 minutes or 1 day, with no undo in the app | Makes you wait before you continue |

- **Three sites ready to go.** Instagram (with Threads), Facebook (with Messenger) and X are blocked from the first launch, subdomains and short links included.
- **Any other site.** Paste a link and Clearpath works out the domain.
- **Three ways to interrupt.** Choose a hard block, a 3 to 10 second pause, or a 4-second banner for each site.
- **Strict lock.** Hold to lock your sites for 60 minutes or 1 day. When the time is up, they open again.
- **Your own words.** Set the message for each site, and have it read aloud if you like.
- **No false alarms while typing.** It ignores the address bar until you open the page, and `notfacebook.com` isn't `facebook.com`.

<details>
<summary><b>More screenshots</b></summary>
<br>

| Home | Dark mode | Add a site |
|:---:|:---:|:---:|
| <img src="docs/images/home.png" width="240" alt="Home screen: 3 sites blocked"> | <img src="docs/images/dark.png" width="240" alt="Site list in dark mode"> | <img src="docs/images/editor.png" width="240" alt="Add website sheet with mode, wait and message options"> |

| Quiet banner | Tools |
|:---:|:---:|
| <img src="docs/images/banner-mode.png" width="240" alt="Green banner above a web page"> | <img src="docs/images/tools.png" width="240" alt="Tools sheet with pause, backup and diagnostics"> |

</details>

## Install

1. Download the APK from [Releases](../../releases/latest) on your phone, open it, and allow the install.
2. Open Clearpath and tap the button next to **Accessibility access**. Find Clearpath in the list (on Samsung, under **Installed apps**) and turn it on.
3. If the switch is greyed out (Android 13 or newer), open **App info → ⋮ → Allow restricted settings**, then try again.
4. Back in Clearpath, set **Unrestricted battery** so the phone doesn't close it in the background.

<details>
<summary>Noms des menus en français</summary>

- Accessibility → **Accessibilité → Applications installées**
- Allow restricted settings → **Infos sur l'application → ⋮ → Autoriser les paramètres restreints**
- Unrestricted battery → **Batterie → Non restreinte**

</details>

### Why does it need Accessibility?

Android gives ordinary apps no way to see which site is open in another app. The accessibility service lets Clearpath read the browser's address bar and draw the block screen. It looks only at Samsung Internet, Chrome, Brave, Firefox and Edge (Firefox and Edge are the least tested).

## What it can't do

- It doesn't block the Instagram, Facebook or X **apps**, only their websites.
- Other browsers aren't covered.
- The strict lock can't be ended inside Clearpath, but turning off Accessibility or uninstalling the app still gets past it.

## Build it yourself

You need JDK 17 or newer and Android SDK 36.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug   # tests, lint and debug APK
./gradlew assembleRelease                             # small, fast APK
```

`assembleRelease` signs with your local debug key. An APK you build yourself therefore can't update one from Releases: uninstall that first.

### How it's put together

| Folder | Job |
|---|---|
| `engine/` | Pure Kotlin: reads addresses, matches domains, decides when to block. Runs on the JVM, so it is easy to test. |
| `data/` | Saves your sites safely and enforces the strict lock. |
| `service/` | The accessibility service, browser reader and block screens. |
| `ui/`, `viewmodel/` | The app itself, in Jetpack Compose. |

The details are in the [engine spec](docs/ENGINE_SPEC.md) and the [design system](docs/DESIGN_SYSTEM.md).

## Licence

[MIT](LICENSE). The Archivo font keeps its own licence, below.

## Credits

Set in [Archivo](https://github.com/Omnibus-Type/Archivo), under the [SIL Open Font License](app/src/main/assets/archivo_OFL.txt). Instagram, Facebook and X are trademarks of their owners. Clearpath isn't affiliated with them.
