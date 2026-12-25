# Clearpath design system

Build from this file. Every value here is a decision. Sizes are dp, text is sp, and layouts are drawn at 384dp (one common width for a 1080px Galaxy); they must also hold at 360 and 411.

Contents: 1 Brief · 2 The gate · 3 Mark, icon, glyphs · 4 Colour · 5 Type · 6 Shape, space, metrics · 7 Components · 8 Screens · 9 Overlays · 10 Motion and haptics · 11 Copy · 12 Acceptance checklist

---

## 1. Visual brief

**The one true claim.** Start a strict lock and nothing in Clearpath can open a site until the clock runs out. (True inside the app. Android still lets the user switch off accessibility access in Settings, so the copy never says "impossible" or "unbreakable".)

**Adjectives.** Solid, plain, exact. *Not* cute, not clinical, not techy, not scolding.

**Where the look comes from.** Canal lock gates. A mitre gate is two leaves that meet at a shallow angle of about 18°, so the water behind them presses them shut. They open when the levels are equal, not when someone pushes. That is how strict lock behaves, and it gives us our shapes, our one colour (painted-gate green) and our one motion.

**References and exactly what is taken**

| Reference | Taken | Left behind |
|---|---|---|
| Mitre lock gate ([Wikipedia](https://en.wikipedia.org/wiki/Mitre_gate)) | The 18° meeting edge, two-leaf structure, "held until time is up" | Any nautical illustration, water, texture |
| Samsung One UI ([layout](https://developer.samsung.com/one-ui/layout/basic.html), [motion](https://developer.samsung.com/one-ui/motion/basic.html)) | Top of screen is for looking, lower part for touching; its default curve (0.22, 0.25, 0, 1); 100 to 500 ms range | Rounded focus blocks, centred titles |
| one sec ([PNAS 2023](https://www.pnas.org/doi/10.1073/pnas.2213114120), [CHI 2024](https://www.medien.ifi.lmu.de/pubdb/publications/pub/haliburton2024chi/haliburton2024chi.pdf)) | A prominent way out. In its feature test the option to dismiss had the strongest effect, the delay helped, the message alone did not | Breathing animation, making people wait before they may leave |
| Opal ([analysis](https://screensdesign.com/articles/opal-onboarding-paywall-analysis/)) | Setup, saved, running and applied are separate visible states; never imply protection that is not active | Gems, scores, glow |
| ScreenZen | Per-site control over the wait | Long setup, settings-first structure |

**What the research means for hierarchy.** "Go back" is always the largest target and available immediately, including during a pause check. The attempt count is shown plainly beneath the message. Evidence for the count is thinner than for the dismiss option (a [Radboud study](https://repository.ubn.ru.nl/bitstream/handle/2066/289645/289645.pdf) says it *may* reduce habitual opening, and we found no head-to-head test), so it supports the screen and does not lead it. CHI 2024 reports people getting used to waits, so a longer wait is not presented as "stronger".

---

## 2. The signature: a mitred gate

The starting idea was two flat rectangles that meet and part. Kept, with one correction: **two separated rectangles are the pause icon**, in an app that has a Pause function. The meeting edge is therefore mitred at 18°. The left leaf ends in a point, the right leaf has the matching notch. Shut, the pair is a solid block with a chevron seam. Apart, the gap itself is a chevron: the clear path.

**Geometry (one function draws every gate).** Box `w × h`, `f` = 1 shut, 0 open.

```
m    = (h / 2) * 0.3249            // tan 18°
shut = w / 2 - m / 2
a    = lerp(keep,          shut - gap/2, f)    // left leaf, shoulder x
b    = lerp(w - keep - m,  shut + gap/2, f)    // right leaf, shoulder x
left  = (0,0) (a,0) (a+m, h/2) (a,h) (0,h)
right = (w,0) (b,0) (b+m, h/2) (b,h) (w,h)
```

**Where it appears, and nowhere else**

| Place | Size | gap | keep | What moves it |
|---|---|---|---|---|
| Site gate switch | 56×28 | 2 | 6 | Tap |
| Strict lock choices | full × 64 | 3 | n/a | Static; two leaves are the two choices |
| Hold to lock | full × 64 | 0 | 28 | Finger held down |
| Running lock panel | full × 144 | 0 | n/a | Parts when the lock ends |
| Continue button (pause check) | full × 56 | 0 | 0 | The countdown |
| Block overlay | full screen, rotated 90° | 0 | 0 | Site detected / left |
| Mark and launcher icon | see §3 | | | Static |

Never use the mitre as decoration, a divider, a list bullet or a button corner. Ordinary settings use a checkbox, so a gate always means "a site is shut or open".

**The bolt.** A bar across the seam means strict lock. On the panel the bolt is also the remaining time: it withdraws to the left as time passes, and when it is gone the gate opens.

---

## 3. Mark, launcher icon, glyphs

### 3.1 In-app mark (26×20 viewport, tint `text`)
```
M0,0H8.9L12.1,10L8.9,20H0Z M26,0H13.9L17.1,10L13.9,20H26Z
```
Wordmark: "Clearpath", Archivo wght 650 wdth 112, 16sp, 10dp to the right of the mark, optically centred. Never all caps.

### 3.2 Adaptive launcher icon (108×108 viewport)
The mark is 52×40, so its corners sit 32.8dp from centre, inside the 33dp safe radius. Android asks for at least 48 and at most 66.

`ic_launcher_background`: solid `#1F5C41`.

`ic_launcher_foreground`, fill `#F5F6F3`:
```
M28,34H45.75L52.25,54L45.75,74H28Z M80,34H55.75L62.25,54L55.75,74H80Z
```
`ic_launcher_monochrome`: the same path, fill `#FFFFFF` (the launcher tints it). No gradient, shadow or outline in any layer. This is the only place wallpaper colour may touch the brand.

### 3.3 Small icon for notifications (24×24, white)
```
M1,3.6H8.5L11.2,12L8.5,20.4H1Z M23,3.6H12.8L15.5,12L12.8,20.4H23Z
```

### 3.4 Site glyphs (24×24, tint `text`, no container, no brand colours)
Simplified identifiers drawn for this app, not the official logo files. Always beside the site's name.

**Instagram**, two paths:
```
stroke 2, no fill:  M8,3H16A5,5 0 0 1 21,8V16A5,5 0 0 1 16,21H8A5,5 0 0 1 3,16V8A5,5 0 0 1 8,3ZM12,8A4,4 0 1 1 12,16A4,4 0 1 1 12,8Z
fill:               M16.9,5.9A1.2,1.2 0 1 1 16.9,8.3A1.2,1.2 0 1 1 16.9,5.9Z
```
**Facebook**, fill:
```
M9.5,22V13.5H6.5V10H9.5V7.4C9.5,4.2 11.4,2.5 14.3,2.5C15.6,2.5 17,2.7 17,2.7V5.8H15.4C13.8,5.8 13.3,6.8 13.3,7.8V10H16.8L16.2,13.5H13.3V22Z
```
**X**, two filled paths (first uses `fillType="evenOdd"`):
```
M3,3H8.6L21,21H15.4ZM5.9,4.5L16.2,19.5H18.1L7.8,4.5Z
M18.2,3H20.6L13.9,10.7L12.7,9ZM3.2,21H5.6L11.3,14.4L10.1,12.7Z
```
**Custom site**: first letter of the registrable domain, upper case, `heading` style at 20sp, centred in the same 24dp slot. No circle or tile behind it. Do not fetch favicons.

Glyphs are decorative to TalkBack (`contentDescription = null`); the row label carries the name.

**No other icons.** Tools, Close, Delete, Undo and Turn on are words. The only additional drawing is the checkbox tick: `M6,12.5L10.5,17L18.5,8`, stroke 2.5, square caps.

---

## 4. Colour

**Rule: green is a gate that is doing its job. Ink is something you press. Everything else is neutral.** Red appears only on errors and Delete. No amber and no blue.

Changes from the starting palette:
- Active `#1B7F4B` becomes `#1F5C41`, a deeper painted green that can carry a full screen and white text (7.1:1). In dark, neon `#4ADE80` becomes `#7CC4A0`.
- Primary `#1F2937` was a blue slate against a warm grey. It is now `#17211D`, tinted toward the gate, and neutrals share that tint.
- Destructive light stays. Dark is softened to `#F2877C`.

**No dynamic colour.** Colour carries state here, and wallpaper tint would change what green means. The overlays run in a service and must match the app exactly.

### 4.1 App tokens

| Token | Light | Dark | Use |
|---|---|---|---|
| `bg` | `#F5F6F3` | `#121513` | Home |
| `surface` | `#FFFFFF` | `#1A1E1C` | Bottom bar, sheets |
| `surfaceHigh` | `#E8EAE5` | `#262B28` | Unselected options, fields, gate track, quiet buttons |
| `text` | `#161A18` | `#F1F4F1` | Primary text, glyphs |
| `textSecondary` | `#57605B` | `#A0A9A3` | Supporting text |
| `primary` | `#17211D` | `#E4E9E5` | Primary button, selected option, checked box |
| `primaryPressed` | `#2B3833` | `#C9D1CB` | Pressed primary |
| `onPrimary` | `#FFFFFF` | `#17211D` | Text on primary |
| `gate` | `#1F5C41` | `#7CC4A0` | Shut or ajar leaves, "Done" |
| `onGate` | `#F5F6F3` | `#121513` | Seam and bolt on a gate switch; "Locked" on the hold control |
| `control` | `#737D77` | `#7D8781` | Open leaves, field underline, checkbox outline |
| `divider` | `#D5D9D2` | `#2C322F` | 1dp list dividers, decorative only |
| `destructive` | `#C62828` | `#F2877C` | Errors, Delete |
| `scrim` | `#0A0E0C` at 60% | same | Behind sheets |

Pressed neutral: draw `text` at 8% over the surface. Disabled: `textSecondary` text on `surfaceHigh`, plus a written reason. Never lower opacity.

### 4.2 Lock panel and overlay tokens (identical in light and dark)

| Token | Value | Use |
|---|---|---|
| `leafTop` | `#1F5C41` | Top overlay leaf, left lock leaf, banner |
| `leafBottom` | `#123A29` | Bottom overlay leaf |
| `leafRight` | `#17492F` | Right lock leaf |
| `leafDeep` | `#0E2E20` | Leaves over the Continue button |
| `onLeaf` | `#F1F4F1` | All text on leaves, bolt, Go back button fill |
| `onLeafPressed` | `#D8DED9` | Pressed Go back |
| `inkOnLeaf` | `#161A18` | Text on Go back |

### 4.3 Computed contrast (WCAG 2.x)

| Pair | Light bg / surface / high | Dark bg / surface / high |
|---|---|---|
| `text` | 16.2 / 17.6 / 14.5 | 16.6 / 15.2 / 13.0 |
| `textSecondary` | 6.0 / 6.5 / 5.4 | 7.6 / 7.0 / 6.0 |
| `gate` | 7.3 / 7.9 / 6.5 | 9.0 / 8.2 / 7.0 |
| `destructive` | 5.2 / 5.6 / 4.6 | 7.5 / 6.9 / 5.9 |
| `control` (needs 3.0) | 3.9 / 4.3 / 3.5 | 5.0 / 4.5 / 3.9 |

| Pair | Ratio |
|---|---|
| `onPrimary` on `primary`, light / dark | 16.5 / 13.4 |
| `onPrimary` on `primaryPressed`, light / dark | 12.2 / 10.6 |
| `onGate` on `gate`, light / dark | 7.3 / 9.0 |
| `onLeaf` on `leafTop` / `leafRight` / `leafBottom` / `leafDeep` | 7.1 / 9.3 / 11.4 / 13.3 |
| `inkOnLeaf` on Go back, resting / pressed | 15.9 / 12.9 |

`leafTop` against `leafBottom` is 1.6 and `divider` is about 1.3. Both are decorative; no information depends on them. Do not set secondary-coloured text on leaves; use `onLeaf` and make it smaller.

---

## 5. Type

**One family: Archivo**, bundled as `res/font/archivo.ttf` (Archivo[wdth,wght], SIL OFL 1.1, version 2.001, about 660 KB). Include the licence text in the app assets. The width axis provides the pairing: slightly wide and heavy for statements, normal width for everything read or pressed. A second family would add bytes and no meaning.

Checked in the file:
- Axes: `wght` 100 to 900, `wdth` 62 to 125.
- **The default instance is wght 600.** Forgetting variation settings makes all text semibold. Set both axes on every style.
- `tnum` is present. With it, all ten digits have identical advance at each weight used here (675/1000 em at 700/112).
- Curly quotes, ellipsis, minus and accented Latin are present. The tick glyph is not, so it is drawn as a path.

| Style | Size / line | wght | wdth | Tracking | Use |
|---|---|---|---|---|---|
| `status` | 36 / 40 | 680 | 112 | −0.02em | Home status sentence |
| `timer` | 56 / 60 | 680 | 112 | −0.02em, `tnum` | Lock clock |
| `overlay` | 52 / 54 (steps in §9) | 680 | 112 | −0.02em | Block message |
| `sheetTitle` | 24 / 32 | 680 | 112 | −0.02em | Sheet titles |
| `heading` | 20 / 26 | 650 | 112 | −0.01em | Section headings |
| `count` | 20 / 28 | 450 | 100 | 0 | Overlay count |
| `title` | 17 / 22 | 600 | 100 | 0 | Row titles, buttons, field text at wght 450 |
| `body` | 15 / 22 | 450 | 100 | 0 | Explanations, field labels at wght 600 |
| `meta` | 14 / 20 | 450 | 100 | +0.005em | Row second line; state words at wght 600 |

14sp is the floor. Times, countdowns and counts always use `tnum`. Sentence case everywhere. No monospace, no italics, no all caps, no labels above headings.

Compose: build one `FontFamily` entry per wght/wdth pair with `FontVariation.Settings(FontVariation.weight(680), FontVariation.width(112f))`, and set `fontFeatureSettings = "tnum"` in the style. Android Views: `typeface = archivo`, then `fontVariationSettings = "'wght' 680, 'wdth' 112"`, then `fontFeatureSettings = "tnum"`. Create overlay typefaces once in `onServiceConnected`.

**Font scale.** Support 200%. Row height becomes a minimum. At 1.3 and above: option selectors stack vertically, the state word moves above its gate, and `timer` and `overlay` are capped at 1.3 because they are already large.

---

## 6. Shape, space, metrics

**Corner radius is 0. One number, no exceptions.** The gate's straight cuts are the shape language. To keep square corners from looking like a newspaper: no outlined boxes, flat tonal fills, and few dividers. Only the system rounds things (launcher mask, screen corners).

**Elevation is 0.** No shadows, blur or gradients. Sheets separate by scrim and tone.

**Spacing:** 4, 8, 12, 16, 24, 32. Screen margin 16; overlay margin 24. Within a group 4 to 12; between sections 32.

| Metric | Value |
|---|---|
| Top bar | 56 + status bar inset |
| Site row | 72 min; glyph at x 16, text at x 56, gate ends 16 from the right |
| Toggle hit area | 136 wide × full row height |
| Gate switch | 56×28 drawn |
| Primary button | 56 high, full width |
| Overlay Go back | 64 high |
| Quiet button | 48 high |
| Text button | 48 high hit area, 16 horizontal padding |
| Option selector | 48 high, 2dp gaps |
| Text field | 56 high |
| Checkbox | 24, inside a 64-high row that is the target |
| Bottom bar | 8 + 56 + 8 + navigation inset |
| Divider | 1dp, from x 56 to the screen edge, between rows only |

Rows sit directly on `bg`. No cards around lists.

---

## 7. Components

### 7.1 Site row
`[glyph] [title / meta] [state word] [gate]`. The left part opens the rule editor. The right 136dp toggles the gate. Pressed: 8% overlay on the pressed zone only.

Meta is the mode, then today's count if above zero: "Hard block, 4 today" / "Pause check 5 s". Domains too long for one line are cut at the **start** ("…ery-long-name.com") so the registrable domain stays visible.

| State | Word (14sp, 600) | Gate | Meta |
|---|---|---|---|
| Blocked (hard block, pause check) | Blocked, `text` | Shut, f 1, `gate` | Mode and count |
| Banner (quiet banner) | Banner, `text` | Ajar, f 0.5, `gate` | Mode and count |
| Open | Open, `textSecondary` | f 0, `control` | Mode |
| Paused (Pause all) | Paused, `text` | Ajar, f 0.5, `gate` | Until 14:20 |
| Allowed (Allow 2 min) | Allowed, `text` | Ajar, f 0.5, `gate` | Until 14:22 |
| Locked | Locked, `text` | Shut with bolt | Hard block, 4 today |
| Blocking is off (access missing) | Off, `textSecondary` | f 0, `control` | Mode |

**Ajar means the page is reachable for now.** That is why Banner uses it: calling a banner "Blocked" would be untrue.

### 7.2 Gate switch
- 56×28 over a `surfaceHigh` track, §2 geometry. Bolt when locked: 24×4 bar centred, `onGate`.
- Semantics on the 136dp zone: `Role.Switch`, label "Block Instagram", `stateDescription` = the visible word. The drawing itself is hidden from TalkBack.
- Pressed: leaves move 2dp toward the coming state on touch down.
- Tapping a Paused or Allowed row blocks that site again at once.
- Tapping Banner opens it; tapping again returns it to Banner.
- Locked: not toggleable. A tap shows the message bar "Locked until 15:42".
- Focus (keyboard or switch access): 2dp `text` outline, 2dp outside the zone. This focus style applies to every control.

### 7.3 Buttons

| Kind | Rest | Pressed | Disabled |
|---|---|---|---|
| Primary | `primary` fill, `onPrimary` 17/600 | `primaryPressed` | `surfaceHigh` fill, `textSecondary` text |
| Quiet | `surfaceHigh` fill, `text` 17/600 | 8% overlay | `textSecondary` text |
| Text | No fill, `text` 600 | 8% overlay | `textSecondary` |
| Destructive text | No fill, `destructive` 600 | 8% `destructive` | not shown |

One primary per surface. Working state keeps the label and changes the verb ("Saving…") with the button locked; no spinner. Pressing never scales the button.

### 7.4 Option selector (mode, wait)
Equal segments, 2dp gaps, 48 high, 15sp/600. Unselected `surfaceHigh`/`text`; selected `primary`/`onPrimary`. `selectableGroup` with `Role.RadioButton`. Under the mode selector, one line in `body` `textSecondary` explains the selected mode.

### 7.5 Checkbox row (Allow 2 min, Spoken cue)
Title and meta at left; "On"/"Off" 14/600 and a 24dp square at right. Off: 2dp `control` outline. On: `primary` fill with tick in `onPrimary`. Whole row is `toggleable`, `Role.Checkbox`.

### 7.6 Text field
Label above (15/600, 8dp gap). Fill `surfaceHigh`, 12dp padding, underline 2dp.

| State | Underline | Line below (14sp, 8dp gap) |
|---|---|---|
| Rest | `control` | Help text |
| Focused | `text` | Help text |
| Valid domain | `text` | "Blocks **reddit.com** and everything under it" in `text` |
| Error | `destructive` | Error in `destructive` |
| Read-only (core sites) | none, no fill | The domains as `body` text |

Domain field: `KeyboardType.Uri`, no autocorrect, no capitals, placeholder "reddit.com", IME action Done. The preview updates on each keystroke. Errors appear 600 ms after typing stops or on Save, and clear on the next keystroke. Reserve the helper line's height so nothing jumps.

Message field: 80 characters at most; at 60 the helper reads "18 left". Below it the three quick choices are text buttons in a wrapping row with 20dp gaps; the one matching the field has a 2dp `text` underline.

### 7.7 Setup row
72 high. Title and reason at left. Right: "Turn on" as a text button, underlined 2dp, 4dp offset; or "Done" in `gate` when complete. The whole row is the target. When both are done, "Done" shows for 1200 ms, then the block collapses. If either permission is lost, it returns.

### 7.8 Strict lock control

| State | Layout |
|---|---|
| Idle | Heading, two-line explanation, two 64-high leaves "60 minutes" and "1 day" in `surfaceHigh`. Each leaf is a button; hit areas split at the seam's centre |
| Pressed | That leaf fills `primary`, label `onPrimary` |
| Confirm | Replaces idle in place. "Lock for 60 minutes?", consequence, "Hold to lock", text button "Cancel" |
| Holding | Leaves in `gate` close from keep 28 to shut over 800 ms while pressed. They pass over the label and cover it. Release early: they reopen and helper text reads "Keep holding to lock" |
| Shut | Label "Locked" in `onGate`; becomes the running panel |
| Running | 144-high panel, §2 geometry f 1, `leafTop` + `leafRight`. "Strict lock is on" 15/600; `timer`; "Opens at 15:42" 15/450. Bolt 6dp high on the bottom edge, width = remaining fraction, `onLeaf` |
| Finished | Leaves part and leave "Lock finished. Your sites are open." with quiet button "Lock again". Stays until tapped, a site is switched on, or the next app launch |
| Unavailable | No sites, or access missing: leaves disabled, explanation replaced by the reason |

**Behaviour the design assumes.** The lock shuts every site on the list as a hard block, whatever its mode or gate, so it works in one move when everything is open. When it ends, every site is open. During the lock: adding a site is allowed and it joins the lock; editing, deleting, opening, pausing, importing and Allow 2 min are not. The end time is an absolute clock time that survives restart.

**Accessible hold.** Provide an `onClick` semantics action, so a TalkBack double tap or a switch press locks directly. The control's label states the full consequence. The hold is measured with `SystemClock.uptimeMillis`, **never** an animator: with animations disabled an animator finishes instantly and would start an irreversible lock on a single touch.

### 7.9 Sheets
`surface`, square, full width, from 64dp below the top of the screen (or content height if smaller). Header 64 high: `sheetTitle` left, "Close" text button right. No drag handle; swipe down and system Back also close. Editor has a pinned footer with a 1dp `divider`, containing Save. It rises with the keyboard. Closing with edits shows the message bar "Changes discarded" with Undo, which reopens the draft.

### 7.10 Message bar
Full width, 56 min, `primary` fill, attached to the top edge of the bottom bar. Text 15/450 left, action 15/650 right. 6 s, extended by `getRecommendedTimeoutMillis`. One at a time; a new one replaces the old. Polite live region.

Delete acts immediately, without a dialog. Undo restores the rule, its gate and its position.

### 7.11 Empty and error
Custom websites empty: two lines on `bg` at x 16, "No custom sites yet" in `title`, the second line in `body` `textSecondary`. No illustration and no second Add button.
Errors appear where the problem is, name it and say what to do. No dialogs for errors.

---

## 8. Screens

### 8.1 Home structure
1. **Top bar** (pinned): mark and wordmark left, "Tools" right. When the status sentence scrolls away, the wordmark is replaced by it at 17/600 ("3 sites blocked", "Locked, 47:12").
2. **Status** (viewing area): 12 above, `status` line, 4, one 16/24 line in `textSecondary`, 24 below. Two lines are allowed at large font scales.
3. **Setup** (only while incomplete).
4. **Strict lock.**
5. **Core sites.**
6. **Custom websites.** List bottom padding = bottom bar + 24.
7. **Bottom bar** (pinned, `surface`, 1dp `divider` on top): "Add website".

Status priority, first match wins:

| Condition | Status | Line below |
|---|---|---|
| Accessibility off | Blocking is off | Turn on accessibility access to start. |
| Strict lock running | 4 sites locked | 6 tries today |
| Pause all running | Paused | Blocking starts again at 14:20. |
| At least one Blocked | 3 sites blocked | 6 tries today |
| Only banners | Banners only | 1 site shows a banner. |
| None | Nothing blocked | Block a site below, or start a strict lock. |

If blocked and banner sites coexist the line reads "1 more shows a banner. 6 tries today". With no tries: "No tries today". If access is lost during a lock, "Blocking is off" wins, setup returns, and the lock panel keeps its clock. Never show green when nothing is being enforced: in that case the panel uses `surfaceHigh` with `text`.

### 8.2 Active (384dp)
```
┌──────────────────────────────────────┐
│ status bar                           │ inset
│ ▐▌▐▌ Clearpath                 Tools │ 56
│                                      │ 12
│ 3 sites blocked                      │ 40  status
│ 1 more shows a banner. 6 tries today │ 24  after 4
│                                      │ 24
│ Strict lock                          │ 26  heading
│ Shuts every site until time runs out.│ 22  after 4
│ You can’t undo it.                   │ 22
│                                      │ 12
│ ███ 60 minutes ███❯████ 1 day ██████ │ 64
│                                      │ 32
│ Core sites                           │ 26
│                                      │ 4
│ ◎  Instagram         Blocked  [███❯█]│ 72
│    Hard block, 4 today               │
│    ──────────────────────────────────│ 1
│ f  Facebook          Blocked  [███❯█]│ 72
│    Hard block, 2 today               │
│    ──────────────────────────────────│
│ X  X                 Blocked  [███❯█]│ 72
│    Pause check 5 s                   │
│                                      │ 32
│ Custom websites                      │ 26
│ R  reddit.com         Banner  [█❯ ❯█]│ 72
├──────────────────────────────────────┤ 1
│ ████████████ Add website ███████████ │ 8+56+8
│ navigation                           │ inset
└──────────────────────────────────────┘
```
At 360 the content is 328 wide. "12 sites blocked" measures 299dp and still fits on one line.

### 8.3 Setup needed
```
│ Blocking is off                      │
│ Turn on accessibility access to start│
│                                      │ 24
│ Finish setup                         │ 26
│ Accessibility access        Turn on  │ 72
│ Lets Clearpath see the address bar   │
│ ──────────────────────────────────── │
│ Unrestricted battery        Turn on  │ 72
│ Keeps your phone from closing it     │
│                                      │ 32
│ Strict lock                          │
│ Turn on accessibility access first.  │
│ [ 60 minutes   disabled   1 day ]    │ 64
```
Rows below show Off. "Add website" still works. "Turn on" for accessibility opens an explanation sheet before the system page: title "Turn on accessibility access"; body "Clearpath reads the address bar in your browser to see which site is open. It stays on this phone. Nothing is sent."; steps "1. Open Installed apps", "2. Choose Clearpath", "3. Turn it on"; primary "Open settings". Those numerals are a real sequence. On return with access granted, close the sheet and scroll home to the top. If Android blocks the switch for a sideloaded app, add: "Switch greyed out? Open app info, tap the menu at top right, then Allow restricted settings."

### 8.4 Nothing blocked
```
│ Nothing blocked                      │
│ Block a site below, or start a       │
│ strict lock.                         │
│ Strict lock … (enabled)              │
│ ◎  Instagram            Open  [▌   ▐]│
│ Custom websites                      │
│ No custom sites yet                  │ 22
│ Add any website to block or pause in │ 22
│ Samsung Internet.                    │ 22
```

### 8.5 Confirm lock
```
│ Lock for 60 minutes?                 │ 26
│ All 4 sites stay shut until 15:42.   │ 22
│ Nothing in Clearpath can open them   │ 22
│ early.                               │ 22
│                                      │ 12
│ ██❯         Hold to lock          ❯██│ 64
│               Cancel                 │ 48
```
Back also cancels. Everything below shifts down once, in 200 ms.

### 8.6 Locked
```
│ 4 sites locked                       │
│ 6 tries today                        │
│                                      │ 24
│ ▓Strict lock is on▓▓▓╲░░░░░░░░░░░░░░ │ ┐
│ ▓47:12▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓❯░░░░░░░░░░░░░ │ │ 144, padding 16
│ ▓Opens at 15:42▓▓▓▓▓▓╱░░░░░░░░░░░░░░ │ │
│ ▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬          │ ┘ bolt 6
│                                      │ 32
│ ◎  Instagram          Locked  [██▬██]│ 72
```
Under one hour the clock is mm:ss; otherwise h:mm:ss ("23:14:08" measures 253dp and fits at 360). For a day: "Opens tomorrow at 15:42".

### 8.7 Paused
```
│ Paused                               │
│ Blocking starts again at 14:20.      │
│                                      │ 16
│ [            Resume now             ]│ 48 quiet
│                                      │ 24
│ ◎  Instagram          Paused  [█❯ ❯█]│
│    Until 14:20                       │
```
Starting a strict lock ends the pause.

### 8.8 Rule editor sheet
```
│ Add website                    Close │ 64
│ Website                              │ 20 + 8
│ [https://www.reddit.com/r/all       ]│ 56
│ Blocks reddit.com and everything     │ 8 + 20
│ under it                             │ 24
│ When you open it                     │ 20 + 8
│ [Hard block][Pause check][Quiet ban.]│ 48
│ Waits a moment, then lets you go on. │ 8 + 22
│                                      │ 24
│ Wait                                 │ pause check only
│ [3 s][5 s][8 s][10 s]                │ 48
│                                      │ 24
│ Message                              │ 20 + 8
│ [Is this intentional?               ]│ 56
│ Not right now.   Close this tab.     │ 48
│ Is this intentional?                 │ 48
│ Allow 2 min                   Off [ ]│ 64 hard block only
│ Spoken cue                    Off [ ]│ 64
│ Delete website                       │ 48 custom, existing only
├──────────────────────────────────────┤
│ ██████████████ Save ████████████████ │ 8+56+8+inset
```
"Quiet banner" is written in full; it measures 89dp in a 108dp segment at 360. The title is "Add website", the domain, or the core site's name. For a core site the field is replaced by text: "Covers instagram.com and threads.com", generated from the rule's actual domain list. Defaults: Hard block, 5 s, "Not right now.", both checkboxes off. Adding a website focuses the field and opens the keyboard; editing does not. Hidden fields keep their values. During a lock the existing-rule editor is read-only: no footer, with "Locked until 15:42" under the title.

### 8.9 Tools sheet
```
│ Tools                          Close │ 64
│ Pause all sites                      │ heading
│ [    10 minutes    ][   30 minutes  ]│ 48 quiet, 2 gap
│                                      │ 32
│ Backup                               │ heading
│ Export a file                        │ 56 row
│ Import a file                        │ 56 row
│                                      │ 32
│ Diagnostics                          │ heading
│ Last browser       Samsung Internet  │ 40 rows
│ Last site               facebook.com │
│ Found by                 Address bar │
│ Checked                   2 s ago    │
```
Diagnostic labels `textSecondary`, values `text`, right-aligned, `tnum`. "Found by" is "Address bar" (view id matched, with the id on a second `meta` line) or "Fallback search". Update at most twice a second, by replacing text, without animation. Before any data: "Open a website in your browser, then come back." During a lock, Pause and Import are disabled with "Not available until 15:42."; Export works.

---

## 9. Overlays

Same colours in light and dark. Edge to edge behind the system bars, with light system icons. `W`, `H` are the window size.

### 9.1 Geometry (portrait)
```
tip      = 0.625 * H
shoulder = tip - (W / 2) * 0.3249       // 62dp deep at 384
```
Top leaf: rectangle to `shoulder` plus a triangle to (`W/2`, `tip`). Bottom leaf: the rest. This puts the message in the viewing area and the buttons within thumb reach.

Landscape (`H` < 480dp): rotate the gate. Left leaf holds the message, right leaf the buttons; seam tip at 0.58 W, depth `(H / 2) * 0.3249`.

### 9.2 Hard block
```
┌──────────────────────────────┐
│ facebook.com                 │ 64 from top, 17/600
│                              │
│ Not right                    │ overlay style,
│ now.                         │ bottom-aligned
│ 4th time today               │ 12 gap, count style,
│╲                            ╱│ ends 12 above shoulder
│   ╲                      ╱   │
│ ░░░░░░ ╲            ╱ ░░░░░░ │
│ ░░░░░░░░░░░ ╲  ╱ ░░░░░░░░░░░ │ tip at 0.625 H
│ ████████ Go back ███████████ │ 64, onLeaf fill
│     Home      Allow 2 min    │ 8 gap, 56 text buttons
└──────────────────────────────┘ 32 + nav inset
```
**Message size:** use the largest of 52, 44, 36, 28 at which the longest word fits the width (W − 48) and the text takes at most 3 lines (5 at 28). Line height is size × 1.04. At 360, "intentional?" is 313dp wide at 52 in 312 available, so it correctly steps to 44.

**Count:** "First time today", "2nd time today", "3rd", "4th", "11th", "12th", "13th", "21st". Resets at local midnight. One attempt per arrival at a site, not per page or redraw.

Without Allow 2 min, Home takes the full row. Android Back does the same as Go back. Touching elsewhere does nothing. During a strict lock Allow 2 min is absent and a line "Locked until 15:42" follows the count.

**After Go back:** the label becomes "Going back…". When the browser's address is no longer blocked, the leaves part. If it still matches after 1200 ms, the screen changes in place:
```
Still on facebook.com
Go back didn’t leave the page.
[ Open a clean page ]   64, primary
        Home
```

### 9.3 Pause check
Same screen. Go back is live from the first frame. The second row is the gated button:
- 56 high, `leafTop` track, `leafDeep` leaves, f from 1 to 0 linearly over the wait. Label above them, always readable: "Continue in 5".
- Not tappable until zero, then the label becomes "Continue". Go back stays dominant.
- Home is omitted; the phone's own Home gesture works.
- The countdown uses clock time, and restarts if the user leaves and returns.

### 9.4 Quiet banner
Top edge, below the status bar inset (Samsung Internet's address bar can sit at the bottom). Full width, 76 high, `leafTop`; extend the colour up behind the status bar.
```
│ Not right now.                 Go back │ 17/600, text button 48
│ reddit.com, 4th time today             │ 14/450
```
4 seconds, then leaves. The page beneath stays usable (`FLAG_NOT_TOUCH_MODAL`, window only as tall as the banner). Swipe up dismisses. With TalkBack, extend by the recommended timeout. Once per arrival at the site.

### 9.5 Building it with plain Views
- Two child `ViewGroup`s, one per leaf, each containing its own text and buttons. Animate only `translationY` (landscape: `translationX`), using `ViewPropertyAnimator.withLayer()`.
- Draw each leaf as `drawRect` plus small triangle paths built once in `onSizeChanged`. Do not use one screen-sized path, `clipPath`, alpha over the full screen, or blur.
- Overlap the leaves by 1px at the seam.
- Pre-inflate and measure the hierarchy when the service connects. On a match, set text and show.
- The Continue button is one custom view with two `Path`s reset per frame; invalidate only that view.
- Ignore taps for the first 350 ms, so a tap aimed at the page cannot hit a button.
- Set the pane title to "facebook.com blocked" and move accessibility focus to the message, then Go back.

---

## 10. Motion and haptics

**Principle.** Things slide on one axis, as gates do. No fades up, bounce, scale-in, shimmer, counting numbers or looping motion.

### Curves
| Name | cubic-bezier | Use |
|---|---|---|
| `move` | 0.22, 0.25, 0, 1 | Anything that starts and ends on screen (One UI default) |
| `enter` | 0.05, 0.7, 0.1, 1 | Coming onto the screen (Material emphasised decelerate) |
| `exit` | 0.3, 0, 0.8, 0.15 | Leaving (Material emphasised accelerate) |
| `linear` | 0, 0, 1, 1 | Hold, countdown, bolt, text crossfades |

### Moments
| Moment | Motion | Duration, curve |
|---|---|---|
| Press | Tone change; gate leaves nudge 2dp | Next frame in, 100 out |
| Gate toggles | `f` to target; colour changes with it; word swaps at the midpoint, no overlap | 200 `move` |
| Sheet in / out | Slides from the bottom; scrim fades | 300 `enter` / 200 `exit` |
| Selector, checkbox | Colour only | 100 linear |
| Pause length or Allow row appears | Height, then content fades in | 200 `move` |
| Message bar in / out | Slides up from behind the bottom bar | 200 `enter` / 150 `exit` |
| Row added / deleted | Height opens or closes | 200 `move` |
| Setup block completes | Hold 1200, then height closes | 250 `move` |
| Overlay shuts | Both leaves travel in together and meet at the seam, carrying their content | 280 `enter` |
| Overlay opens | Both leaves leave the way they came | 220 `exit` |
| Banner in / out | From the top | 200 `enter` / 150 `exit` |
| Timer digits, count | Hard cut | 0 |

App launch has no intro animation. The first frame shows the true state.

### The one orchestrated moment: locking
| Time | What happens |
|---|---|
| 0 to 800 | Finger held. Leaves close linearly over the label |
| 800 | Leaves meet. `CONFIRM` haptic. "Locked" appears. This is the commit point |
| 800 to 1050 | Panel grows 64 to 144, `move`; the clock is present when it finishes |
| 950 to 1150 | Bolt slides across from the left to full width, `move` |
| 1000 to 1360 | Site gates shut top to bottom, 40 apart, 200 each, at most 5 staggered; the rest change together. Status text swaps at 1000 |

It explains cause and effect: one gate shuts, then all of them do. The lock is saved at 800, not at the end of the animation, and leaving the app cannot interrupt it.

**When the lock ends** with the app open: the bolt is gone, panel leaves part over 450 `move`, the finished text is already behind them, then site gates open together over 200.

### Reduced motion
Applies when `ValueAnimator.areAnimatorsEnabled()` is false, which is what the system setting to remove or reduce animations does. Read it when each surface opens.

| Normal | Reduced |
|---|---|
| Gates, sheets, bars, panel | Jump to the end state |
| Overlay | Appears complete, in one frame |
| Hold to lock | Still 800 ms of real time. Leaves advance in 4 steps, and the label area reads "Keep holding" |
| Continue countdown | Label counts down; leaves step once a second |
| Lock sequence | All end states at once, with the haptic |

### Haptics
| Event | Constant | Older fallback |
|---|---|---|
| Gate shuts / opens | `TOGGLE_ON` / `TOGGLE_OFF` (API 34) | `CLOCK_TICK` |
| Save succeeds, lock commits | `CONFIRM` (API 30) | `VIRTUAL_KEY` |
| Save rejected, locked gate tapped | `REJECT` (API 30) | none |

Use `performHapticFeedback` only; no custom vibration, which feels buzzy on modest motors. No haptic when a site is blocked: it happens often and would feel like punishment.

### Performance
- Drive gates from a value read inside the draw lambda (`Canvas`, `drawWithCache`), and slides from `graphicsLayer { translationY }`, so a frame skips recomposition and layout.
- The clock ticks once a second in its own small composable and stops when not visible.
- Budget 11 ms a frame at 90 Hz. Check with a release build on the phone; debug Compose is not representative.

---

## 11. Copy

Direct and calm. Say what is happening and until when. Never praise, blame, count "time saved" or use exclamation marks. Clock times follow the phone's 12 or 24 hour setting. "Site" for an item, "website" where the user adds one.

### Home
| Place | Text |
|---|---|
| Status | 3 sites blocked / 1 site blocked / 4 sites locked / Paused / Nothing blocked / Banners only / Blocking is off |
| Supporting line | 6 tries today / 1 try today / No tries today |
| Setup | Finish setup; Accessibility access, "Lets Clearpath see the address bar"; Unrestricted battery, "Keeps your phone from closing it"; Turn on; Done |
| Lock idle | Strict lock; "Shuts every site until time runs out. You can’t undo it." (break after the first sentence); 60 minutes; 1 day |
| Lock confirm | Lock for 60 minutes? / Lock for 1 day?; "All 4 sites stay shut until 15:42. Nothing in Clearpath can open them early."; Hold to lock; Keep holding to lock; Cancel |
| Lock running | Strict lock is on; Opens at 15:42; Opens tomorrow at 15:42 |
| Lock finished | Lock finished. Your sites are open.; Lock again |
| Lock unavailable | Turn on accessibility access first. / Add a website first. |
| Sections | Core sites; Custom websites |
| Empty | No custom sites yet; Add any website to block or pause in Samsung Internet. |
| Bottom | Add website |

### Editor
| Place | Text |
|---|---|
| Labels | Website; When you open it; Wait; Message |
| Modes | Hard block: "Covers the page until you leave." Pause check: "Waits a moment, then lets you go on." Quiet banner: "Shows a 4-second note. The page stays usable." |
| Quick messages | Not right now. / Close this tab. / Is this intentional? |
| Checkboxes | Allow 2 min, "Adds a short exception to the block screen"; Spoken cue, "Reads the message aloud" |
| Actions | Save; Saving…; Delete website; Close |

### Errors
| Case | Text |
|---|---|
| Empty | Enter a website, like reddit.com |
| Not a domain | That isn’t a full address. Try reddit.com |
| Already listed | reddit.com is already on your list |
| Covered by a core site | Instagram already covers threads.com |
| Internal or IP address | Clearpath can only block public websites |
| Message empty | Write a message or choose one below |
| Save failed | Couldn’t save. Check free space and try again |
| Import, wrong file | This isn’t a Clearpath backup |
| Import, damaged | This backup is damaged. Nothing was changed |
| Export failed | Couldn’t write the file. Choose another folder |

### Message bar
reddit.com added · reddit.com deleted (Undo) · Changes saved · Changes discarded (Undo) · Locked until 15:42 · Paused until 14:20 (Resume) · Backup exported · 5 sites imported (Undo)

### Overlay
Go back; Going back…; Home; Allow 2 min; Continue in 5; Continue; 4th time today; Locked until 15:42; Still on facebook.com; Go back didn’t leave the page.; Open a clean page

### Accessibility labels
| Element | TalkBack |
|---|---|
| Site row | "Instagram, Hard block, 4 today. Button. Double tap to edit" |
| Gate | "Block Instagram, switch, Blocked" (Banner, Open, Paused until 14:20, Locked until 15:42) |
| Duration | "Strict lock for 60 minutes, button" |
| Hold | "Lock all 4 sites until 15:42. This can’t be undone. Double tap to lock" |
| Running panel | One element: "Strict lock is on. 47 minutes left. Opens at 15:42". Not a live region |
| Lock started / ended | Announce once: "All sites locked until 15:42" / "Lock finished. Your sites are open" |
| Mode option | "Pause check, radio button, selected, 2 of 3" |
| Overlay pane | "facebook.com blocked" |
| Continue | "Continue, available in 5 seconds", then announce once "You can continue" |
| Banner | Polite: "Not right now. reddit.com, 4th time today" |
| Mark, glyphs, gate drawing, bolt | Hidden |

---

## 12. Acceptance checklist

Judge screenshots at 360, 384 and 411dp, light and dark, font scale 1.0 and 1.3.

**First look**
- [ ] In two seconds you can say whether blocking is on, and for how many sites.
- [ ] Blurred, home has one dominant element: the status sentence, or the lock panel when running.
- [ ] In greyscale every gate state is still clear from its shape and word.
- [ ] Shut gates show an 18° chevron seam. Open gates do not look like a pause icon.

**Craft**
- [ ] No rounded corner anywhere the app draws, including ripples, sheets, fields and focus rings. Material defaults leak most often in ripple, text field and bottom sheet.
- [ ] No shadow, gradient, blur, outline box, pill, chip, or card around a list.
- [ ] Green appears only on working gates, lock, overlays, banner and "Done".
- [ ] Row titles visibly lighter than headings. If all text looks semibold, the font axes are not set.
- [ ] Clock digits do not shift sideways between seconds.
- [ ] Left edges: headings, status and buttons at 16; all row text at 56.
- [ ] Space between sections clearly exceeds space inside them.
- [ ] No orphan word in the lock explanation at 360.

**States**
- [ ] Setup needed, active, nothing blocked, confirm, locked, finished, paused, allowed, empty, field error, long domain and 12+ sites each captured.
- [ ] With accessibility off, nothing on screen suggests protection.
- [ ] Every disabled control has its reason in words nearby.

**Overlay**
- [ ] Go back is the brightest and largest control in every variant.
- [ ] "Is this intentional?" fits at 360 without clipping or breaking a word.
- [ ] An 80-character message fits without touching the seam.
- [ ] No light line at the seam and no page visible once shut.
- [ ] Buttons clear the navigation bar in gesture and three-button modes.

**Motion, on the phone**
- [ ] Holding to lock can be abandoned at 700 ms with no effect.
- [ ] With animations off, one tap does **not** start the lock, and a pause check still waits its full time.
- [ ] No visible stutter when the overlay shuts over a playing video.

**The anti-slop test**
- [ ] Cover the name. The app is still recognisable from a gate, a lock panel or a block screen.
- [ ] Nothing on screen exists only to look designed.
