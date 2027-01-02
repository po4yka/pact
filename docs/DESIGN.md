<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Interface Design

- **Document version:** 0.6
- **Date:** 5 December 2026 for this version. Later decisions have their own dates in [§10.3](#103-decisions-of-the-owner).
- **Status:** draft. The rules of this document are the decisions in [§10.3](#103-decisions-of-the-owner): the decisions of the owner and the decisions that were made on the delegation of the owner, from research. The status color values of [§2.1](#21-color), the Android haptic mapping of [§2.5](#25-motion-and-haptics), the formatting rules of [§6.1](#61-languages-and-formats), and the items of [§10.1](#101-open-items) stay candidates. At this time the two applications use the status colors, and the iOS application uses the privacy cover. The Android theme uses the fixed neutral scheme of [§9.3](#93-android-and-material-3).
- **Platforms:** iOS 27+ and Android 17 / API 37+

This document defines how the Pact applications look, behave, and speak to the user. [ARCHITECTURE.md](ARCHITECTURE.md) defines what the interface shows ([§15.5](ARCHITECTURE.md#155-ui-model), [§16.5](ARCHITECTURE.md#165-clear-results), [§16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). [PLATFORM-STACK.md](PLATFORM-STACK.md) selects the frameworks and the design systems ([§3.4](PLATFORM-STACK.md#34-ui-and-design), [§4.4](PLATFORM-STACK.md#44-ui-and-design)). When this document and those two documents disagree, those documents lead, and this document gets a correction.

The words **MUST**, **MUST NOT**, and **SHOULD** state requirements for the applications. A rule that this document adds, and that ARCHITECTURE.md or PLATFORM-STACK.md does not state, is a candidate until the project owner approves it. [§10.2](#102-candidate-rules) lists these rules. [§10.3](#103-decisions-of-the-owner) lists the rules that the owner approved. The [review of minimalist applications](research/2026-12-02-minimalist-app-design-review.md) gives the research behind the principles.

## Contents

1. [Principles](#1-principles)
2. [Visual language](#2-visual-language)
3. [Status presentation](#3-status-presentation)
4. [Components](#4-components)
5. [Screen patterns](#5-screen-patterns)
6. [Writing](#6-writing)
7. [Accessibility](#7-accessibility)
8. [Excluded patterns](#8-excluded-patterns)
9. [Platforms](#9-platforms)
10. [Open items](#10-open-items)
11. [Sources](#11-sources)

## 1. Principles

1. **A decision tool, not a feed.** A user opens Pact for one task: to verify a contact, to ask, or to answer. Pact does not try to bring the user back. It has no feed, no score, and no reminder to open the application.
2. **One screen, one task.** Each screen has one purpose and at most one primary action. The review screen has only the permitted decisions of the request ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)).
3. **Facts stay separate.** A result is a list of separate facts: who answered, what was confirmed, how fresh the answer is, and how current the key data is ([ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results)). The interface SHOULD NOT reduce them to one mark.
4. **Friction only at a decision.** An approval has one confirmation step that repeats the terms, then the system authorization prompt. A decline has only the system authorization prompt. Pact adds no other confirmation step ([§5.2](#52-review), [ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).
5. **Calm.** The interface has no urgency, no celebration, and no decoration on a critical screen. Color marks status. It does not decorate.
6. **Native.** Each application uses the standard components of its platform: the HIG and Liquid Glass on iOS, Material 3 on Android. Pact has no custom design system that hides the platform. A user knows the standard controls, and the system controls get the accessibility functions of the platform.
7. **Nothing outside the protected window.** Notifications, widgets, shortcuts, the system search, the interfaces for other software, and the app switcher show no request details and no contact data ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background), [§16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)).

## 2. Visual language

### 2.1. Color

| Use | iOS | Android |
| --- | --- | --- |
| Background, surfaces, text | Semantic system colors | A fixed neutral color scheme of `MaterialTheme`, without dynamic color ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)) |
| Interactive controls | The system accent color on a filled primary action, the label color on a text button in a list ([§9.2](#92-ios-27-and-liquid-glass)) | The neutral primary color role of the scheme |
| Trust status | Fixed status colors in `PactDesign` | Fixed status colors in `:core:designsystem` |

- Status colors MUST appear only in a status view ([§3](#3-status-presentation)). A button, an illustration, or a heading MUST NOT use a status color.
- A screen SHOULD NOT use green for an element that is not a verified fact. Green is the strongest promise in the interface. For this reason the Android scheme is fixed and neutral: wallpaper colors cannot give it a green or a red tone. Pact has no accent color of its own (decision of the owner, 3 December 2026).
- Each screen works in the light and the dark appearance. The snapshot and screenshot tests cover both.

Pact has four status roles. The current status colors (sRGB) are candidates:

| Role | Use | Light: container / content | Dark: container / content |
| --- | --- | --- | --- |
| `verified` | A fact that Pact verified | `#D7F0DB` / `#0B4F1E` | `#0F3D1C` / `#B6E8C0` |
| `neutral` | A state that is not a verified fact and needs no action now | `#D0D0D0` / `#242424` | `#404040` / `#D6D6D6` |
| `attention` | A fact that needs the attention of the user before a decision | `#FFE9B8` / `#5C3D00` | `#4A3200` / `#FFDE9C` |
| `rejected` | A check that failed, or an object that Pact rejected | `#FFDAD6` / `#7A0C0C` | `#5F1410` / `#FFB4AB` |

The content color of each role has a contrast ratio of at least 7:1 with its container (WCAG 2.2 level AAA). The `neutral` colors are gray: they have no green or red tone, so they cannot look like `verified` or `rejected`. On Android, the lightness (CIE L\*) of the `neutral` container differs by at least 3 from each gray of the color scheme, so that a status view stays visible on each surface. The unit tests of the two design modules check the ratio and the gray values, and the Android tests check the lightness distance.

### 2.2. Typography

- Text uses the system text styles: the Dynamic Type styles on iOS, the `MaterialTheme.typography` roles on Android. Pact adds no custom font.
- An amount, an account number, a code, or a date uses tabular figures: `monospacedDigit()` in SwiftUI, the font feature `tnum` in Compose.
- An amount uses the formatting rules whose version the intent carries, for example `500.00 GEL` ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)). [§6.1](#61-languages-and-formats) gives the rules of version 1.
- Each type of payment details has its own presentation rule, because the types are not mixed ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)). A bank account number or an IBAN shows in groups of four characters. The grouping is presentation only: it is not part of the signed bytes. The Rust core gives the grouped text with the other critical values ([§6.1](#61-languages-and-formats)).
- A control character or an ambiguous bidi character in a critical field is shown as the rules of the schema require, or the screen refuses the field ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)).
- Critical text MUST NOT be truncated. A long payment detail wraps to the next line. An ellipsis is permitted only in a list row that opens the full value.

### 2.3. Icons

Controls use SF Symbols on iOS and Material Symbols on Android ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design), [§4.4](PLATFORM-STACK.md#44-ui-and-design)). An icon next to a status always has a text label. An icon-only button has an accessibility label.

The welcome guide uses the Pact mark from [§2.6](#26-application-icon). The other illustrations use the primary text color.

### 2.4. Layout

- Each screen uses the standard margins and the safe areas or insets of its platform. On Android, each screen works edge to edge and in each window size class ([PLATFORM-STACK.md §3.1](PLATFORM-STACK.md#31-platform-levels)).
- A touch target is at least 44 × 44 points on iOS and 48 × 48 dp on Android.
- On the review screen, the terms of a request come before the facts and the decisions ([§5.2](#52-review)).

### 2.5. Motion and haptics

- Use the platform transitions for navigation and dialogs ([§2.5.1](#251-motion-tokens)). When a tab changes, replace the text in one frame. Keep the mark in a fixed drawing area. The small mark in a practice heading stays still.
- When the vault first offers access, the two halves settle into position. Use 34% of the full travel. During access the mark scales down slightly. The overview keeps the same symbol. Locking the vault removes private content immediately.
- Open **Settings** to check the build mode, change haptic feedback, repeat an exercise or open **About Pact**. The start screen is **Vault**. The local vault and the directory have separate locks.
- In About, tap the mark or drag it horizontally to separate the halves. Release it to let them return. With motion off, a tap switches between the two positions immediately. The vertical gesture still scrolls the page. Clip only the touch feedback to a circle. Keep all four corners of the paper visible.
- Keep the heading and the action area in place during vault access. Show an indicator and the current operation. A disclosure can reverse direction. Replace codes and amounts immediately. Hide private content immediately on lock.
- A result appears without an animation that suggests success, for example a check mark that draws itself or confetti.
- When the system setting Reduce Motion (iOS) or Remove animations (Android) is on, Pact uses no custom motion.
- A result can play a system notification feedback pattern. The pattern follows the status role of the result: `success` only for an approval in a `Completed` operation whose facts have no `attention` or `rejected` role, `warning` for a decline, `Uncertain`, `Expired`, `Cancelled`, and a result with an `attention` fact, and `error` for a result with a `rejected` fact and for an error ([§5.6](#56-errors)). An `Uncertain` result never plays `success` ([ARCHITECTURE.md §9.2](ARCHITECTURE.md#92-local-invariants), local invariant 8). On iOS, the pattern is `sensoryFeedback(_:trigger:)` with `.success`, `.warning`, or `.error`. On Android, use `HapticFeedbackConstants.CONFIRM` for `success` and `REJECT` for `warning` and `error`.
- The haptic preference in **Settings** can turn feedback off until the application restarts. Pact adds no custom haptic pattern (Core Haptics or a custom vibration waveform). The system setting for haptics controls each pattern.
- Custom motion uses only the motion tokens below. A screen does not define a duration, a curve, or a spring of its own. A review, a confirmation, or a result screen uses only the standard tokens, or no motion.
- A code, an amount, an account number, or another critical value changes in one frame. It never uses `numericText` or another animated replacement. Only a count, for example "Example 2 of 3" or a key generation, can use the numeric transition of the system, through the `countTransition` modifier of `PactDesign`. The test `tools/test_mobile_motion.py` enforces the two rules above. It also permits `countTransition` only in a list of reviewed files.
- A drag that the user releases continues with the speed of the finger. The spring of the release is a spatial token.
- A control that the user presses shows a press response. A system control has the response of its platform. On Android, a custom control shows the ripple, in a color that is visible on the control. On iOS, a custom control scales down slightly while the user presses it. With Reduce Motion on, it dims instead.

#### 2.5.1. Motion tokens

Each token is a spring. The values are those of the standard motion scheme of Material 3 (`MotionScheme.standard()`). The two applications use the same values, so they move with the same speed. From rest, no token overshoots by more than 0.2 %. A release with a high speed can overshoot, and the view clamps the value. The expressive motion scheme of Material 3 is not used, because its springs overshoot.

| Token | Use | Stiffness | Damping ratio | Android (`MaterialTheme.motionScheme`) | iOS (`PactMotion`) |
| --- | --- | --- | --- | --- | --- |
| Fast spatial | Position, size, or scale of a small element; a press response | 1400 | 0.9 | `fastSpatialSpec()` | `.fastSpatial` |
| Spatial | Position, size, or scale of screen content; a screen transition; a release | 700 | 0.9 | `defaultSpatialSpec()` | `.spatial` |
| Slow spatial | Only the entrance of the vault mark | 300 | 0.9 | `slowSpatialSpec()` | `.slowSpatial` |
| Fast effects | Opacity or color of a small element | 3800 | 1 | `fastEffectsSpec()` | `.fastEffects` |
| Effects | Opacity or color of screen content; a count | 1600 | 1 | `defaultEffectsSpec()` | `.effects` |
| Slow effects | Opacity of a large area | 800 | 1 | `slowEffectsSpec()` | `.slowEffects` |

With Reduce Motion (iOS) or Remove animations (Android) on, Pact uses no custom motion. On iOS, `PactMotion.animation(reduceMotion:)` returns `nil`. On Android, `PactTheme.motionEnabled` is `false`, and each caller snaps to the end value.

Screen transitions use the platform pattern. On iOS, `NavigationStack` uses the system push, and the selected row in About opens the profile with the zoom transition. In a two-pane layout, only the detail pane changes. On Android, `NavDisplay` uses a shared axis on the X axis with the specs of the motion scheme. The predictive back gesture shows the previous screen, or shrinks the pane that it closes. A decision or pairing screen adds no transition of its own. [PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design) and [§4.4](PLATFORM-STACK.md#44-ui-and-design) give the use in code.

### 2.6. Application icon

The B4 mark (“Взмах”) shows a sheet of paper with a split seal. The seal has two open pen strokes. Rotate the upper stroke by 180 degrees to get the lower stroke. The paper refers to an agreement that two people can check by matching its edges. The seal does not indicate trust, a signature, or a successful check.

- Use muted blue only in the artwork. Keep the system controls and status colors of [§2.1](#21-color).
- On iOS, use the Icon Composer document `apps/ios/Pact/AppIcon.icon`. The paper and ink have separate layers. The upper and lower pieces in `PactDesign/Mark.xcassets` have light and dark variants. The paper tilts 8 degrees. In the tinted appearance, use white for the paper and black for the ink and background before the system applies the tint. Check both strokes at 20 pt at 2× and 3×.
- On iOS, the debug, beta and release candidate builds show the outlines of the mark on graph paper: blue for debug, orange with the badge BETA, and violet with the badge RC. The App Store build uses only `AppIcon.icon`. When the artwork changes, draw these icons again with `apps/ios/build-icons.sh`.
- On Android, the paper tilts 5 degrees. The adaptive icon has a white background, two paper colors (`#C0D4EB` and `#A6C2E0`), and a blue seal (`#476F9E`). Keep the artwork inside the 66 dp circle on the 108 dp grid. Use the monochrome cut for themed icons, the open shortcut, and the request notification.
- During code comparison, show the active half at full opacity and the other half at 52% opacity. At rest, show both halves at full opacity.
- Keep the cut open at rest and in motion. Use a narrower gap on dark screens. Move the paper and its ink together. On Android, start the horizontal movement more slowly than the vertical movement.
- On the first screen of the guide, show the mark with the last word of the heading. At the end of the guide, use the small mark for the vault. Keep the code and reply illustrations in the example.

## 3. Status presentation

### 3.1. Status view

A status view has three parts in one row: a symbol, a short label, and an optional detail line. The container color of the role is the background. Color is never the only signal ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). A screen reader reads the label and the detail line as one element.

A status view is a container. In a list it has the same leading and trailing edges as the cards of the list, and it is not inside a card. A text near it, such as the contact name in a section header, aligns with the text inside the cards. On iOS the status view is a row of its own section with no row background and no horizontal row inset.

### 3.2. Trust states

In the [main trial](IMPLEMENTATION-STATUS.md), two devices can also meet through an [introduction](adr/0045-device-continuity.md#introduce-one-linked-phone). The review and result identify that path. Do not use **Verified in person** for this pair. The primary phone checked each endpoint in person. The endpoints did not compare codes with each other.

The table maps the trust states of [ARCHITECTURE.md §5.5](ARCHITECTURE.md#55-trust-states) to the status roles, the English labels, and the symbols ([§10.3](#103-decisions-of-the-owner)). The Rust core decides the state. `TrustStatePresentation` in `PactDesign` and in `:core:designsystem` maps a state to this row and takes no decision ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 1). The labels are string resources ([§6.1](#61-languages-and-formats)).

| Trust state | Role | Label | SF Symbol | Material Symbol |
| --- | --- | --- | --- | --- |
| `Verified` | `verified` | Verified in person | `checkmark.seal.fill` | `verified` |
| `Unverified` | `neutral` | Not verified | `questionmark.circle` | `help` |
| `ChangePending` | `attention` | Change proposed | `arrow.triangle.2.circlepath` | `sync` |
| `Stale` | `attention` | Key data may be out of date | `clock.arrow.circlepath` | `history` |
| `Suspended` | `neutral` | Paused on this device | `pause.circle` | `pause_circle` |
| `Revoked` | `rejected` | Revoked | `xmark.octagon.fill` | `block` |
| `RecoveryPending` | `attention` | New keys waiting for verification | `arrow.triangle.2.circlepath` | `sync` |

Rules of the table:

- Only `Verified` uses the `verified` role.
- `Unverified` and `Suspended` use `neutral`. A contact that is not verified is the normal state before pairing, and a pause is a choice of the user or of the local policy. A warning color for each such contact makes the warning color common, and the user learns to ignore it ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). The label states the fact. A review screen still shows the facts that the user needs before a decision ([§5.2](#52-review)).
- `ChangePending`, `Stale`, and `RecoveryPending` use `attention`, because each needs a check before the user trusts an answer.
- `ChangePending` and `RecoveryPending` have the same symbol, because each shows new keys that wait for a check. The label tells the two states apart.
- A label is at most seven words, so that it fits one line at the default text size on a phone. A detail line can give more, for example which change the contact proposed.

An unknown contact and a revoked contact are different cases. A missing network is not a failed check: the interface says that fresh data is not available ([ARCHITECTURE.md §5.5](ARCHITECTURE.md#55-trust-states)).

### 3.3. Operation states

The interface shows the operation states of [ARCHITECTURE.md §9.1](ARCHITECTURE.md#91-operation-state) as follows:

| State | What the user sees |
| --- | --- |
| `Pending` | The request and its deadline: the remaining time for the interactive profile, a date and time for the deferred profile ([ARCHITECTURE.md §9.3](ARCHITECTURE.md#93-time-and-freshness)) |
| `Expired` | That the deadline passed and no answer arrived. An action to create a new request |
| `Cancelled` | The reason: a user cancelled the request, Pact invalidated the operation, or Pact could not confirm the result |
| `Completed` | The result facts ([§5.3](#53-result)) |
| `Uncertain` | That Pact cannot confirm the result. The interface MUST NOT show this state as a success ([ARCHITECTURE.md §9.2](ARCHITECTURE.md#92-local-invariants), local invariant 8) |

`Authorizing` and `Committing` show a system progress indicator. The interface shows a result only after Rust reports the durable commit ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 7).

## 4. Components

`PactDesign` (iOS) and `:core:designsystem` (Android) own the shared components ([PLATFORM-STACK.md §3.7](PLATFORM-STACK.md#37-module-structure), [§4.2](PLATFORM-STACK.md#42-project-structure)). A component shows an immutable model from Rust. It takes no protocol or trust decision ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 1).

| Component | Content | Rules |
| --- | --- | --- |
| Status view | Symbol, label, detail line | [§3.1](#31-status-view) |
| Fact list | One status view for each fact of the result | The order of [ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results). A fact that Pact did not verify does not use the `verified` role, for example "A fresh check is necessary" uses `attention`. The trusted display fact shows only when Pact verified the proof |
| Terms block | The fields of the intent, for example the amount, the currency, the payee, the account, and the purpose | The full values, never truncated ([§2.2](#22-typography)). The currency shows as its ISO 4217 code, not only as a symbol |
| Contact header | The private alias of the contact if there is one, the reported device name, and the trust state | The user gives the alias on this device. The device reports its own name during pairing. A name inside a request does not replace them |
| Decision bar | One button for each permitted decision | [§5.2](#52-review) |
| Privacy cover (iOS) | An opaque view above the content | [ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background). Android has no cover: `FLAG_SECURE` on the window protects the screen ([§14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)) |
| Empty or locked state | A title, one sentence, at most one primary action, and an optional symbol or illustration | The primary action is a filled button. Other actions can stay in the rows below it. An illustration is calm and uses no status color ([§2.1](#21-color)). A failure of an unlock or the reason of a lock replaces the sentence and keeps the title. At an accessibility text size, the button is above the sentence and there is no illustration. For the views on iOS, see [§9.2](#92-ios-27-and-liquid-glass) |

## 5. Screen patterns

### 5.1. Lock and start

After a launch, the application shows the lock screen or the root screen. It does not restore a review screen ([PLATFORM-STACK.md §3.5](PLATFORM-STACK.md#35-navigation), [§4.5](PLATFORM-STACK.md#45-navigation)). The Vault tab opens first. A check without a prompt selects one action. An empty store permits creation. A setup file permits continuation. An existing vault requires an unlock. On iOS, vault keys without a vault database permit only their deletion: the user confirms it, then Pact checks the store again. If the check fails, the user can repeat it. The lock screen has one action to unlock the vault. It shows no count of pending requests.

Only an empty store starts the full-screen guide automatically. Keep navigation hidden during the initial check. After 350 ms, show a progress indicator if the check is still in progress. **How Pact works** opens the guide with both actions available immediately. The opening plays only on automatic entry. It emphasizes **Meet**, **Compare** and **Decide** in turn. The two people become phones. Underline the same digits on both phones, then bring the two halves of the paper together. Keep space for the mode text and both actions from the first frame. After the last word, **See an example** and **Go to vault** appear. The guide keeps its position in memory only. When the user closes it, it stays closed for that session.

The example follows one call about a money transfer. Five scenes explain the call, the previous meeting, the exact request, the signed refusal and the deadline. A scene gives eight seconds of reading time. The user can pause, resume, move in either direction or go to the vault. A screen reader or the system setting that removes motion makes the opening immediate and the story manual. The last screen waits for a choice. **Try sample codes** opens the code exercise. **Read a sample reply** opens the reply exercise, including in a build with a trial inbox. The guide does not create a vault, link devices or send a request.

The guide keeps one drawing area. The outlines change shape between scenes. The question bubble becomes the second phone. An underline moves below the same digit on both phones. The sample digits stay fixed. The phones then keep their positions. The check mark folds into the flap of the envelope. A lock closes on the request before it leaves the first phone. The envelope opens into a reply. The signed refusal travels back. For the approval example, the phones become a document and a clock. The document and clock become the sample code and reply. Show the small Pact mark beside **Go to vault**.

The icon and text use the same animation progress. The opening moves the emphasis between words. In the example, the first line, the emphasized line and the description move in sequence. Each line clears before its replacement appears. The text area changes height with the outlines. Only the new text is available to a screen reader during the change.

The controls use the same progress as the text and the icon. The primary action appears first. At the end, the two actions appear with the code and the reply. When actions change, the old controls stop accepting input before they fade out. The progress bar, playback button and arrows enter in sequence. They stay in place across the five scenes. Back replaces the app name on the exercise screen. A screen reader or the setting that removes motion makes each change immediate.

Each sequence runs once and ends in a still image. Back reverses the direction of the text and returns to the last frame of the previous scene. A new tap continues from the current position of the outlines. With motion off, each scene shows the last frame immediately.

On the last screen, a press keeps the symbol for the selected exercise at full contrast and dims the other symbols. A cancelled press restores the symbols. Open the selected destination when the user activates the action. Do not wait for an exit animation. The sample reply opens the exercise even in a build with a trial inbox.

Keep device details in a disclosure below the entry action. Show a required change to device settings above the action. Keep the draft name in the open session only. Show a conflict if the saved name changes. Show the name and the two key generations on the overview. Use a separate detail screen for the name, the data key, and the recipient key. After an uncertain change, check the committed values before another write. Do not repeat the change. A cancelled sign-in leaves the vault locked. Keep the lock action in the top bar. Start a recipient key change in a separate protected dialog at the first line of its warning.

The guide identifies the build mode. In the local build, **Examples** opens a sample reply and **Codes** opens a practice comparison. In the trial, the same positions hold **Requests** and **Contacts**. Each screen identifies the exercise before the first choice. The exercises do not use vault data, accept real codes, sign a reply, or create trust. The reply exercise separates the decision from signature validity and the deadline. The code exercise generates fresh examples and explains when to stop. Select **Finish practice** to return to the screen that opened the exercise. Keep the same return destination when you switch exercises. Only **Open contacts** or **Open requests** continues to the corresponding trial area. Keep all access checks when you open that area. Leaving **Vault** for any other tab locks the local vault. The saved directory has its own lock.

Keep the question and the four code rows in place. In practice, tap a row to mark your place. A mark does not verify a row or select a decision. Show the number of marked rows. Only the exercise asks which row differs after the user selects **The codes are different**. After a choice, remove the actions from the rows. Show the explanation below them. Explain that each phone shows one column during pairing. Compare the rows with the same number. Stop if any character differs. Apply a neutral background to the row that differs, even if the user chose another row. If all rows match, leave all backgrounds unchanged. In the reply exercise, keep the example and the question in place. Replace the choices with the explanation. A short line marks the explanation.

At accessibility text sizes on iOS, put the instruction to compare pairs and the notice that no devices are linked above the first pair. Put the explanation of marks next to the count. Keep both codes in the first row visible without scrolling on the outer display of iPhone Duo.

Show the answer and its text immediately. Use the fast effects token only for the row background, the line, or the background of a vault completion message. Reveal the answer if it lies outside the visible area. Only an explicit action starts the next example. Do not replay the emphasis when the screen restores an answer.

The trial offers a count of incoming requests that need a decision. The user enables it for the unlocked session. The option is off by default. The application updates the count only while it runs, also when the CloudKit push on iOS is on, so the count can be out of date ([ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)). A tab or a navigation destination never shows a badge.

In the main trial, opening **Contacts** or **Requests** gives access to the saved directory. The user authenticates and selects **Open requests** for a phone to resume its request. Keep revocation in the device details with a separate confirmation. A notification opens the app without a decision or any request details. See the [user guide](USER-GUIDE.md) for the exercises and the separate Release path.

### 5.2. Review

The review screen shows a `PreparedApproval` ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). Its order is:

1. The contact header identifies the requester. Show the private alias first, if there is one. Then show the reported device name and the full device fingerprint separately. Keep both out of the question.
2. One sentence that states the question in plain words.
3. The terms block.
4. The facts that the user needs before the decision: the freshness profile, the deadline, and a warning if the key data is not current.
5. The explanation that a signed approval is transferable ([ARCHITECTURE.md §16.4](ARCHITECTURE.md#164-history-and-transferability-of-proofs)): the full text before the first approval of the user, then one short line ([§5.2.1](#521-transferability-explanation)).
6. The decision bar has one button for each permitted decision of `PreparedApproval`. When the deadline passes, close any open confirmation and replace the controls with the expiry message. The core checks the deadline again before it commits the decision.

Rules of the decision bar:

- Each button states the consequence of its decision for the intent type ([ARCHITECTURE.md §7.1](ARCHITECTURE.md#71-roles-and-semantics)). For a `claim_confirmation`, a label such as "Confirm that I asked for 500.00 GEL" is correct. "Approve transfer" is not, because a confirmation of a payment request is not a payment. "OK" and "Yes" are not permitted labels.
- The final press passes only the operation ID and the selected permitted decision ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). For an approval, the final press is the approve action of the confirmation step. The confirmation step shows the same immutable `PreparedApproval` model as the review screen, and it does not parse the request a second time.
- A timer never selects a decision ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).
- The approve button has the prominent style. The other decisions have the standard style and the same size. The owner decided this on 3 December 2026.
- No decision button has the initial focus. The initial accessibility focus is on the contact header. The Return key does not select a decision. When decline is a permitted decision, its button is always enabled.
- Pact adds no deliberate waiting time before an approval. The approve action of the confirmation step has a short input protection only ([§5.2.2](#522-input-protection-of-the-approve-action)).

Confirmation of a decision (decision of the owner, 3 December 2026):

1. **Approve.** A press of the approve button opens one confirmation step. For a payment request, ask “Did you request this transfer?” and show the amount from the verified terms on the final button. The step repeats the decision, the intent type, and the critical terms, for example the amount, the currency, and the payee. It has two actions: the approve action, with the same label as the button, and "Cancel". After the approve action, the system authorization prompt follows.
2. **Decline and the other decisions.** The system authorization prompt follows the press directly. Pact shows no confirmation step, so that a decline stays fast when a caller puts pressure on the user.
3. **No other step.** Pact adds no further confirmation step to a decision ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).

In the inbox, use **Send this request** for an outgoing request and **Send this answer** for a saved reply. Name the same object in the accessibility label. Reuse the saved packet. A new request is a separate action.

Keep all digits and the currency inside the button background at each text size. On iOS, use a separate line for the amount. In the Android transfer dialog, show the payee first and indicate the scroll position when the terms do not fit.

The confirmation step is a sheet on iOS and an `AlertDialog` on Android ([§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3)). It shows the terms, so it MUST have the same screen protection as the review screen.

#### 5.2.1. Transferability explanation

The text below states the property of [ARCHITECTURE.md §16.4](ARCHITECTURE.md#164-history-and-transferability-of-proofs). It was decided on the delegation of the owner, from research ([§10.3](#103-decisions-of-the-owner)).

Full text, at item 5 of the review screen, until the user commits the first approval:

> **`<device name>` can show your approval to others**
>
> When you approve, this device signs your answer. `<device name>` keeps the signed answer and can show it to other people. Those people can check that this device signed it. Pact cannot take back a signed answer. Pact does not decide whether a signed answer has a legal effect.

Short line, at item 5 of each later review that has an approve decision:

> `<device name>` can show your signed approval to others.

Rules:

- `<device name>` is the name in the signed card of the requester, in a bidirectional isolate.
- The text is part of the review screen. It is not a separate step and has no button of its own ([§5.2](#52-review), rule 3 of the confirmation).
- The Rust core reports in `PreparedApproval` whether the user committed an approval before ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). The vault keeps this fact; its record is open ([§10.1](#101-open-items)). The UI keeps no flag of its own, and Pact stores no state in `UserDefaults` or `SharedPreferences` ([PLATFORM-STACK.md §5](PLATFORM-STACK.md#5-excluded-technologies)).
- The same pattern as the carrier warning applies: the full text once, then a short line, so that the fact stays visible without habituation to a long text ([§5.5](#55-sending-a-capsule)).

#### 5.2.2. Input protection of the approve action

Decided on the delegation of the owner, from research ([§10.3](#103-decisions-of-the-owner)):

- When the confirmation step appears, its approve action ignores input for 1 second. The protection starts again each time the step becomes visible again, for example after the user returns to the application.
- During the protection, the approve action shows the disabled appearance of the platform. Pact shows no countdown and no progress indicator ([§6](#6-writing), item 4).
- "Cancel" and the decisions on the review screen have no protection. A decline stays fast ([§5.2](#52-review), item 2 of the confirmation).
- The protection is not a timer that selects a decision. When it ends, nothing happens until the user presses the approve action ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).

In the first second after the step appears, the protection stops a second press of a double tap and a tap that an overlay window directs to the step. It does not stop a user whom a caller coaches: such a caller tells the user to wait. A longer pause adds a wait to each approval and can add habituation. The confirmation step, which repeats the terms, is the deliberate step of an approval.

#### 5.2.3. System authorization prompts

A decision can need two system prompts in a row, for example one for each key of the hybrid signature ([ARCHITECTURE.md §13.3](ARCHITECTURE.md#133-keychain-and-biometrics), [§14.3](ARCHITECTURE.md#143-authorization-of-each-operation)). The rules below apply to each decision. They were decided on the delegation of the owner, from research ([§10.3](#103-decisions-of-the-owner)). The device spike measures the number of prompts on each platform and the time that they take ([§10.1](#101-open-items)).

1. **Count from Rust.** The authorization methods of `PreparedApproval` give the number of prompts ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). The UI does not guess it.
2. **Before the first prompt.** When a decision needs two prompts, the review screen states this in one line above the decision bar, for example "Your device asks you to confirm 2 times". The confirmation step of an approval repeats the line.
3. **Text of a prompt.** The reason text of each prompt names the decision and the step, for example "Approve the request, step 1 of 2". It names no amount, payee, contact, or device, because the screen protection does not cover a system prompt ([§9.1](#91-rules-for-both-platforms)). On Android the text is the title and the subtitle of `BiometricPrompt`. On iOS the system shows the reason only for Touch ID and the device passcode, not during a Face ID scan.
4. **Between the prompts.** The Pact screen under the prompts shows a system progress indicator and the step that comes next, for example "Step 2 of 2". Pact shows no other screen between the prompts.
5. **Failure of a prompt.** When the user cancels a prompt, or a prompt fails, times out, or is locked out, Pact sends no answer. The Rust core discards each signature that it already has, because an answer needs both signatures ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 2), and it ends the operation. The screen states which kind of failure happened, each with its own text ([§5.6](#56-errors)), and that Pact sent no answer. The request stays in the inbox, and the user can review it again while the deadline is valid ([ARCHITECTURE.md §9.3](ARCHITECTURE.md#93-time-and-freshness)). Pact does not repeat only the second prompt.
6. **Deadline.** When the deadline passes during the prompts, Rust rejects the late result. The screen states that the deadline passed and that Pact sent no answer. The addressee has no action to create a new request: the action of `Expired` in [§3.3](#33-operation-states) is for the initiator.
7. **Per-use ACL.** A reuse of an authorization context or window MUST NOT weaken the per-use ACL of a key ([ARCHITECTURE.md §13.3](ARCHITECTURE.md#133-keychain-and-biometrics)). The device spike decides how many prompts that leaves on each platform.

### 5.3. Result

Before the list, repeat the first rejected check. If no check failed, repeat the first fact that needs attention, if any. Use the specific reason and the symbol of that fact. When no check failed or needs attention, repeat the confirmed meaning for the same decision above the list. State the intent. For a verified fact, use the verified tone behind the symbol and the normal text color for the label. Keep the full status treatment for a warning or failure. Keep all facts in their original order. A fact with the status `Stated` has the `neutral` role: it is not verified, and it needs no action.

Before the fact list, show the contact and the terms of the request that the answer is for. An old answer must not look like the answer to a different request.

An approved opinion on a payment (`payment_opinion`) uses the `neutral` role and plays no success haptic. The screen does not show it as a success or as a permission to pay. The decline button of this type is "Advise against this transfer", and the result of a decline tells the sender to stop and contact the person in a known way. The question, button and result texts of a confirmation of new details and of an opinion are in [ADR-053](adr/0053-new-request-types.md#text-on-the-screens). No text claims who holds the phone or that the person acts freely.

The result screen shows the fact list in the order of [ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results). For the deferred profile, it also shows the delay between the request and the response, and that freshness depends on the clock of the device ([ARCHITECTURE.md §9.3](ARCHITECTURE.md#93-time-and-freshness)).

### 5.4. Pairing

In the USB test, put the device decision before the device identifier. A valid signature can cover a refusal. Keep the verification facts separate from the decision.

In the USB test, label the offer as comparison 1 of 2 and the introduction as comparison 2 of 2. Show the mismatch action with each code. Number each full group in the same order on both platforms. Users can mark a row while they compare it. This action has no effect on verification. The split seal is a visual aid. The text gives the same information.

Use equal tones for the two halves during transfer and while an operation runs. Highlight the upper half only for the first code and the lower half only for the second code. Keep the step label with the code. The seal cannot indicate success.

Keep the QR code and its quiet zone on one side of a fold. On a wide, partially open iPhone, put the instructions and the action on the other side. On Android use the position of the fold in the window. Subtract the navigation rail and the insets of the content. For a separate dialog, use its own insets. Put the camera or code before the fold and the controls after it when both regions have room. Otherwise, use the larger continuous region. Keep each comparison, the terms and the decision controls clear of the hinge. Restart input protection if the confirmation moves to another region.

For multipart QR input, count unique accepted parts for the current code only. Show an indeterminate indicator if the total is unknown. A complete scan does not establish trust.

Keep the device name, its source and the full fingerprint readable at large text sizes. The contact list, the blocked devices, and the review, send and result screens show the fingerprint of the contact in groups of four characters. The inbox and the payment form on iOS do the same. On Android, **Requests**, the contact details and the dialogs for an incoming message, a decision and a verified revocation do the same. A fingerprint in a sentence or in the terms of a request keeps its groups of eight characters. A list and a screen of one contact use different sizes: eight groups on a line in a list, and four larger groups on a line on a screen of one contact. Use fewer groups on a line when they do not fit, and do not break a group. In the contact list on iOS, each contact has a card with its names and its fingerprint. The trust status is a container of its own below the card, and the actions are in a card below the status. In the contact list, the inbox and the payment form, **Copy** on iOS puts the full fingerprint without spaces on the clipboard of this device only. In the contact list on iOS and Android, and in the blocked devices on Android, a button opens a sheet with the fingerprint in four numbered rows of 16 larger characters. The user can mark a row, copy a row or all characters, or select a part of a row. A mark is only a memory aid and does not verify the row. The sheet of a contact on iOS and Android compares the saved fingerprint with a full code that the user pastes. A text without exactly 64 hexadecimal characters gives an error. The result lists each row that is different and shows both versions of it. A match has the `neutral` role and does not change the status of the contact. Pact does not compare a clip that it made itself. On iOS, Pact knows such a clip only until its next start. The sheet for the fingerprint of this phone on iOS and the sheet of a blocked device on Android have no comparison. The sheet closes when the journal locks. On Android, the contact list, the contact in **Requests** and the blocked devices have **Copy**. On Android, **Requests** shows only the selected contact. The choice of a contact, the pairing, the history and the revocation are in **Contacts**. Each clip on Android, also of a row or of a selected part, is marked as sensitive. In the contact list on iOS, **Open requests** is a row of its own below the identity block, because a button cannot contain the **Copy** button. The **New contact** mark identifies the entry added by pairing. It does not state how the user verified that device.

The user enters the name of the phone on the first step of the first pairing. On iOS, the field starts empty, because the system gives only the name `iPhone`, and contacts cannot tell two such phones apart. On Android, the field starts with the device name of the system settings, or empty when that name is only the model. The user sees the name before the first offer sends it. Remote pairing and the restore of an archive show the same field until the device has a name. The error is a text below the field, and it states what to change. After the first offer the name is fixed, and the field does not show.

The pairing screen shows the QR code, or the animated series of QR codes, and one sentence of instruction. It tells the user to scan the code directly from the screen of the contact, not from a photo or a forwarded image ([ARCHITECTURE.md §6.1](ARCHITECTURE.md#61-primary-path-verification-in-person)). Before the confirmation, each user sees whom they add and with which permissions, and confirms this. The screen asks if the name of the other phone is the name of the person in front of the user, and tells the user to close the pairing if it is not ([check of the name](../protocol/schemas/pairing.md#check-of-the-name)). This confirmation is the decision of pairing (step 8 of §6.1). The screen shows success only after Rust stores the trusted link. The phone that shows the last code already has the contact, but the other phone adds the contact only after it scans that code. Thus the screen with the last code states what each phone saved, and it does not say that the pairing is complete on both phones ([ARCHITECTURE.md §6.2](ARCHITECTURE.md#62-transcript-binding)).

After a successful pairing with a saved journal, the application returns to the list of contacts and scrolls to the new contact. Its entry has the text "New contact" and, for approximately two seconds, a neutral highlight. The highlight has no color with a meaning (§2.1), and the text stays after it until the next operation. With reduced motion the highlight ends without a fade. The screen reader announces the text one time. If the pairing adds no device, or the list does not have the entry, nothing is marked. The names in the list follow the rule for a root screen ([§9.1](#91-rules-for-both-platforms)).

### 5.5. Sending a capsule

The carrier can see that the user sends Pact data, and to whom ([ARCHITECTURE.md §16.2](ARCHITECTURE.md#162-metadata)). Pact states this as follows (decision of the owner, 3 December 2026):

- Before the first use of the share sheet to send a capsule, the application shows the full explanation. Then the share sheet opens. Pact does not try to detect the carrier before the send.
- At each later send, the send screen shows one short line with the same fact.
- On iOS, the payment form shows the amount and the currency on one line. The currency moves below when the amount does not fit, so the full amount stays visible. The payee and the account are together, and the purpose is separate. An error is below its field, with a symbol and no red color.
- The send screen shows the deadline of the request when Pact knows it. Before the user signs a payment request, the form states the time limit of the selected profile.
- Pact does not record which third-party applications the user selected. The share sheet tells the application only after the send, and such a list is metadata about the contacts of the user.

A full explanation before each send can cause habituation ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). The short line keeps the fact visible without a new step.

### 5.6. Errors

If Pact cannot confirm that it saved an answer, do not offer another decision or state that no answer was sent. In a saved session, return to Requests with the directory locked. Offer **Unlock and check history**. Read the saved history only after authorization. Show the single incoming record with the local lookup key. If the key is missing or ambiguous, show a warning and the available history. Do not infer the result from similar names, amounts or dates. A temporary session must not offer history.

Each typed error of [ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries) has its own text. Network loss, expiry, a biometric failure, and missing permissions have different explanations ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). An error text states what happened and what the user can do. It does not show internal codes or request data.

### Local recipient key rotation

In the [main trial](adr/0045-device-continuity.md#change-a-receive-key), show which contact the offer, challenge or proof is for. If a route needs confirmation, show how to resume that change. Other contacts remain available. The receive key is separate from the key that protects local data.

The separate Stage B quorum trial shows the role, scope, two fingerprint checks and the permission change before signing. Distinguish a single vote, a committed change, a duplicate, a conflict and an export.

In Stage B, warn that a new session replaces the previous test key and routes. Describe an export as a local handoff. The app cannot confirm delivery or recall a copy.

Show the recipient generation separately from the vault encryption key generation. Ask for confirmation before each rotation. Explain that the previous recipient key can only receive for up to 24 hours. A reboot, uncertain clock or another rotation can end this period early. Show a retained generation only as stored state. It is no guarantee of remaining time.

## 6. Writing

1. **State facts, not reassurance.** Use the wording of [ARCHITECTURE.md §1.3](ARCHITECTURE.md#13-what-a-successful-verification-means). Text such as "This is definitely Boris", "safe", "unbreakable", "fraud is impossible", or "quantum-proof" is a defect ([INVARIANTS.md](INVARIANTS.md#claims)).
2. **Name the device.** Write "The device whose keys you earlier linked to Boris approved this request", not "Boris approved".
3. **Name the action.** A button label is a verb and its object: "Decline request", "Confirm that I asked for 500.00 GEL".
4. **No urgency.** No exclamation marks, no countdown in red, no words such as "now" or "hurry". A deadline is a fact: "The request ends in 4 minutes" for the interactive profile, "Answer by 14:05" for the deferred profile.
5. **No blame.** An error text describes the condition, not the user: "The request expired", not "You were too late".
6. **Short sentences.** One fact in each sentence. Use the words of the glossary of [ARCHITECTURE.md §21](ARCHITECTURE.md#21-glossary) consistently, and do not show a technical term where a plain word is sufficient.
7. **Candidate text is marked.** A text that describes a candidate property says so.

### 6.1. Languages and formats

These rules were decided on the delegation of the owner, from research. The owner decided the languages of the first version ([§10.3](#103-decisions-of-the-owner)).

Languages:

- The keys of [languages.json](../tools/languages.json) are the languages of the applications: English and 30 translations. This file is the only list. English is the development language of the two applications.
- A new language comes only as a complete translation of each text, reviewed against [§6](#6-writing) and the Claims rules of [INVARIANTS.md](INVARIANTS.md#claims). A partial translation is not permitted, because the text that Pact supplies on one screen MUST NOT mix two languages. A system component, for example a system authorization prompt or the share sheet, shows its own text in the language of the system.
- The main and the Exchange applications include each of these languages. Use String Catalogs in each iOS bundle and one resource folder for each language on Android. The system lists the languages in its per-app language settings: from the localizations of the bundle on iOS, and from the generated locale configuration on Android. Translate labels, accessibility hints, and prompt reasons. Keep identifiers and the critical values from Rust unchanged.
- A layout SHOULD use the leading and trailing edges, not left and right, so that a right-to-left language needs no layout change.
- On a device in a right-to-left language without a translation, the layout mirrors and the text stays in English. The text gives its own direction, not the layout, so that the parts of a critical value and the punctuation of a sentence keep their order. Numbers and dates use the language of the text. A name with right-to-left letters is in a bidirectional isolate when other text is on the same line.
- A right-to-left translation keeps its direction in the text itself. A text that starts with a Latin word or with a value starts with a right-to-left mark (U+200F). Each inserted string is in a first-strong isolate (U+2068, U+2069). On iOS, a code, a fingerprint, an identifier or a value of a request that is a text of its own is in the same isolate (`inValueOrder`).
- Numbers and dates use the digits 0 to 9 in every language, because a person compares them on two phones.

The text that a system confirmation prompt signs stays in English ([confirmation.rs](../crates/pact-protocol/src/confirmation.rs)), because the signature covers it.

Add a language. One pull request adds the complete translation and these lines, with `fr` as the example:

1. [languages.json](../tools/languages.json): `"fr": [...]`, with the banned claim words of the language as Python regular expressions. Give the equivalents of the English patterns. `\b` finds no word boundary inside Japanese or Chinese text, or before a Korean particle.
2. `apps/android/app/build.gradle.kts` and `apps/android/exchange/build.gradle.kts`, in `localeFilters`: `"fr",`. Use the resource qualifier: `b+es+419`, `pt-rBR`, `iw` for `he`, `in` for `id`, `zh-rCN` for `zh-Hans`, `zh-rTW` for `zh-Hant`. The Compose libraries have their Chinese texts in these regions, and a filter with a script drops them.
3. `apps/ios/Pact.xcodeproj/project.pbxproj` and `apps/ios/Exchange/Exchange.xcodeproj/project.pbxproj`, in `knownRegions`: `fr,` before `Base`. Quote a tag with a hyphen: `"zh-Hans",`.
4. Android: a `values-<qualifier>` folder beside each `values` folder that has texts. The `text_locale` string of `:core:designsystem` holds the tag of the language, for example `fr` or `zh-Hans`. A plural has each category that CLDR requires for the language.
5. iOS: the language in each entry of each `.xcstrings` file, in the state `translated`.

`python3 -m unittest discover -s tools` fails while a part is missing. To bring the branch up to date, use `git rebase origin/main`. When it stops on string catalogs, run `python3 tools/merge_xcstrings.py`, then `git rebase --continue`. If the tool exits with 1, it names the texts that need a decision and does not stage their file: correct them in the file and stage it. In the lists of lines 2 and 3, keep the lines of both sides. In `languages.json`, keep both entries, close each list with `]`, and put a comma between the entries.

Amounts ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)):

- The Rust core gives the text of each critical value of an intent: the amount, the currency, and the payment details. It formats the value with the formatting rules whose version the intent carries. The UI shows this text without a change and does not format a signed value with the locale of the device ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). The two devices thus show the same text, a decimal separator of a locale cannot change the meaning (in German, `1.000` is one thousand), and an update of the locale data in the operating system cannot change the text.
- Formatting rules, version 1 (candidate until Stage A freezes the identifier of the rules, [ARCHITECTURE.md §18.1](ARCHITECTURE.md#181-stage-a-freeze-the-protocol)):
  1. The digits are ASCII digits.
  2. The number of digits after the decimal sign is the minor unit of the currency in ISO 4217. The rules version pins the table. A currency whose minor unit is not applicable, for example `XAU`, is not permitted in version 1, and Rust rejects the intent ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)).
  3. The decimal sign is a full stop. A currency with the minor unit 0 has no decimal sign.
  4. When the integer part has five or more digits, a narrow no-break space (U+202F) separates groups of three digits. A comma or a full stop never separates groups.
  5. A no-break space (U+00A0) and the ISO 4217 code follow the number. A currency symbol is not used.

  Examples: `500.00 GEL`, `1000.00 GEL`, `25 000.00 GEL`, `1500 JPY`, `12.500 KWD`. In the examples, the space between the groups of digits is U+202F, and the space before the code is U+00A0. A test vector uses the escapes, for example `25\u{202F}000.00\u{00A0}GEL`.
- The screen reader reads an amount with its currency ([§7](#7-accessibility)).

Dates and times:

- A date uses the formatter of the platform with the language of the application and the region, the time zone, and the hour setting of the device. Thus an English screen does not show a month name of another language. The month is a word, never a number only: the medium or the long date style of CLDR. A numeric date such as `03/12/26` has a different order of the day and the month in different locales.
- A date uses the Gregorian calendar, also when the device uses another calendar, for example the Buddhist calendar. Two people who compare a date on two phones thus read the same year, and Android and iOS agree.
- A time uses the 12-hour or the 24-hour setting of the device.
- The deadline of the deferred profile shows the date when the deadline is not today, for example "Answer by 4 Dec 2026, 14:05" ([§3.3](#33-operation-states)).
- The remaining time of the interactive profile is in whole minutes, for example "The request ends in 4 minutes". It changes once in each minute. Under one minute, the text is "The request ends in less than 1 minute". Pact shows no countdown in seconds ([§6](#6-writing), item 4).

## 7. Accessibility

- Each screen works at each Dynamic Type size on iOS and at each font scale on Android. The tests cover the accessibility text size AX2 on iOS and a font scale of 2 on Android ([PLATFORM-STACK.md §3.10](PLATFORM-STACK.md#310-tests), [§4.9](PLATFORM-STACK.md#49-tests)).
- VoiceOver and TalkBack read the terms block in the same order as the screen, and read an amount with its currency.
- The screen protection does not disable accessibility tools, such as VoiceOver and TalkBack. On Android, the application restricts an accessibility service that is not an accessibility tool. The restriction has limits ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)).
- A user who uses assistive technologies can verify the amount and the addressee before a decision.

## 8. Excluded patterns

| Pattern | Reason |
| --- | --- |
| Scores, streaks, rewards, leaderboards | They reward use, not correct decisions. A leaderboard needs a server ([ARCHITECTURE.md §1.4](ARCHITECTURE.md#14-autonomy-no-backend-of-its-own)) |
| A single "safe" mark or a trust percentage | It hides the separate facts ([ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results)) |
| A badge with a count of pending requests on the application icon that the user did not turn on, or a badge on a tab or a destination | It pushes the user to open Pact; the count is not current ([§5.1](#51-lock-and-start), [ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)) |
| Request details or contact data in a notification, a widget, a Live Activity, Spotlight, an App Intent, or an AppFunction | [ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background), [§16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts) |
| Approval of a critical action on the Lock Screen, or from a widget, a shortcut, or a deep link without the review screen | [ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts) |
| Text that shames the user into a decision, for example "No, I do not care about my family" | It pushes a decision |
| A pre-selected decision or a decision on a timer | [ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention) |
| Custom glass effects in the content layer | [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design) |
| Analytics of the interface | [PLATFORM-STACK.md §1](PLATFORM-STACK.md#1-rules-for-dependencies), rule 4 |

## 9. Platforms

This section maps the design to iOS 27 with Liquid Glass and to Android with Material 3. The frameworks and versions are in [PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design) and [§4.4](PLATFORM-STACK.md#44-ui-and-design).

### 9.1. Rules for both platforms

- The two applications have the same screens, the same order of content, the same states, and the same text. The components, the bars, and the motion follow each platform. A platform can thus put an action in a bar or on a pushed screen: on iOS, the history of the contact list is a button in the navigation bar without a count, and the exchanges to continue, the details of a contact and the rows that receive a file are pushed screens.
- The status colors are a static color set on each platform. Material 3 permits static custom colors next to the scheme. Each such color has four roles: the color, the color on it, the container, and the content on the container. Pact uses the container and content pair of each status role ([§2.1](#21-color)). The status colors change only with the light or the dark appearance. They do not change with the wallpaper or the accent color ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)).
- The terms block and the fact list are always in the content layer. They are never on Liquid Glass and never in an app bar. A compact status view of the trust state of the contact can show in the navigation bar or the top app bar of a screen.
- Request terms and payment details show only on a pushed destination, or on iOS in a sheet or a full-screen cover that has the privacy cover on its root, or on Android in a sheet or a dialog whose window inherits `FLAG_SECURE` ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)).
- Contact names and device names show in the same places. After the user unlocks the saved contacts, they also show on the root screen of a tab. This root screen must have the privacy cover on iOS, or `FLAG_SECURE` on its window on Android. While the contacts are locked, no name shows.
- The text of an alert, a confirmation dialog, or a menu on iOS shows no terms, names, or payment details, because the privacy cover does not hide these views ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)).
- A back gesture on the review screen ends the review without a decision. The request stays in the inbox, and the user can review it again while the deadline is valid ([ARCHITECTURE.md §9.3](ARCHITECTURE.md#93-time-and-freshness)).

### 9.2. iOS 27 and Liquid Glass

Platform facts:

- Liquid Glass is the functional layer of controls and navigation above the content layer. The HIG says not to use it in the content layer, and to apply it sparingly to custom controls. It has a regular and a clear variant. The clear variant is for components over visually rich backgrounds. [HIG: Materials][s-hig-materials]
- By default, Liquid Glass has no color of its own: it takes its color from the content behind it. [HIG: Color][s-hig-color]
- In iOS 27, the standard components get the updated Liquid Glass appearance without a code change. A new system Liquid Glass slider lets the user adjust its tint. iPhone applications become resizable. [WWDC26: What's new in SwiftUI][s-wwdc26-swiftui]
- A button role is normal, primary, cancel, or destructive. A primary button is the default button. The HIG recommends, in general, a prominent style for the most likely action. [HIG: Buttons][s-hig-buttons]
- The minimum hit target is 44 × 44 pt. [HIG: Accessibility][s-hig-accessibility]

Pact rules:

- Liquid Glass comes only from the standard components: the navigation bar, the toolbar, the tab bar, sheets, and the `.glass` and `.glassProminent` button styles in a bar ([PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design)).
- The content layer uses `List` and `Form` with the grouped system backgrounds, and no glass effect ([PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design)). Only a custom control in a bar can use `glassEffect(_:in:)`, with the regular variant. Pact has no visually rich background for the clear variant.
- A status color can tint glass only on an element that also shows the text label of the status. Such an element is a status view ([§3.1](#31-status-view)) whose container is tinted glass. The rendered color of glass depends on the content behind it and on the tint slider of the user. Thus the 7:1 contrast of [§2.1](#21-color) is not proven on glass, the unit tests do not cover it, and the label carries the status there.
- The decision buttons are in the content, after the facts, so that the user reaches them after the terms. They use `.controlSize(.large)` and the same width.
- The approve button uses `.buttonStyle(.borderedProminent)`. The other decision buttons use `.buttonStyle(.bordered)` ([§5.2](#52-review)).
- A `.bordered` button uses the label color as its tint. The accent color is only on the filled primary action. The accent text on the gray fill of `.bordered` has a contrast of 2.6:1 in light mode, less than [§2.1](#21-color) permits.
- A text button in a row of a `List` also uses the label color as its tint. The accent text on the row has a contrast of 3.5:1 in light mode, less than the 4.5:1 of normal text (WCAG 2.2 level AA). A filled control in the list, and a screen that a row opens, keep the system accent.
- No decision button has `keyboardShortcut(.defaultAction)`. Decline has no role: it does not cancel the screen and it does not destroy data.
- The confirmation step of an approval ([§5.2](#52-review)) is a sheet, not `confirmationDialog`: the privacy cover covers the root of a sheet, but not a system dialog. The sheet has the privacy cover on its root, the terms, the approve action, and "Cancel". This is an exception to the dialog rule of [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design).
- Each text field uses the `sensitiveTextEntry()` modifier of `PactDesign`. Under the conditions of the privacy cover, the field loses its focus and the keyboard closes. The field does not get the focus again by itself. Autocorrection and Writing Tools are off. Pact uses no `searchable` field and no text field in an alert. An amount or a payment detail is in a `TextField`, not in a `SecureField`, because the user must read it ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)).
- The review screen does not minimize its bars on scroll, so that its title and its close action stay visible.
- An irreversible management action, for example the deletion of the history, uses `confirmationDialog(_:item:…)` with a destructive button ([PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design)). On the vault screens, an alert with a "Cancel" button is also permitted (decision of the owner, 24 December 2026). The text does not name the device, the contact, or other sensitive data ([§9.1](#91-rules-for-both-platforms)). The block of a contact, the application of a signed revocation and the removal of a saved device must name the device, so each confirmation is a sheet with the privacy cover on its root.
- The root uses a `TabView`, and no tab shows a badge. On iPad and in large windows, the root is a `NavigationSplitView` ([PLATFORM-STACK.md §4.5](PLATFORM-STACK.md#45-navigation)). Each screen works at each width, because iPhone applications are resizable in iOS 27.
- An empty state or an error state uses `ContentUnavailableView`. The locked contacts and the empty contact list use `StatePrompt` from `PactDesign` in a view that scrolls, because the system view cuts long texts and its button at large text sizes. A wait uses `ProgressView`.
- Toolbar symbols use the monochrome rendering of the system. A status symbol uses the content color of its role.
- The system components follow Reduce Transparency and Increase Contrast. Pact adds no custom material that ignores them. Custom motion reads `accessibilityReduceMotion` from the environment.

### 9.3. Android and Material 3

Platform facts:

- The release notes of `androidx.compose.material3` 1.5.0 list these Expressive components as stable: `ButtonGroup`, `SplitButton`, the toggle buttons, the FAB menu, and the flexible top app bars. `LoadingIndicator` and `MaterialShapes` stay experimental. [Compose Material 3 releases][s-m3-releases]
- Material 3 recommends touch targets of at least 48 × 48 dp. [Material 3: Structure][s-m3-structure]
- Material 3 defines static custom colors with four derived roles. They stay the same when the dynamic colors change. [Material 3: Define new colors][s-m3-custom-colors]

Pact rules:

- The theme is `MaterialExpressiveTheme` with a fixed neutral light scheme and a fixed neutral dark scheme. It does not use dynamic color. The values are in `PactColorScheme.kt` of `:core:designsystem`. The owner approved them ([§10.3](#103-decisions-of-the-owner)). `PactTheme.statusColors` gives the status colors ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)). Its motion scheme is `MotionScheme.standard()` ([§2.5.1](#251-motion-tokens)). The window theme `Theme.Pact` and the system splash screen use the same fixed neutral background, so the window does not take colors from the wallpaper before Compose draws.
- Each role of the scheme, except the four error roles, is a gray without chroma. Each role uses the Material 3 tone of that role. The primary, secondary, and tertiary roles are the same gray, so Pact has no accent color. The error roles are the Material 3 baseline red of the Compose library. They are not status colors, and a status view does not use them. The unit tests check the error roles against the baseline. They also check that each text role has a contrast ratio of at least 4.5:1 with each background that the tests list for it (WCAG 2.2 level AA).
- Content uses the `surface` and `surfaceContainer` roles. A status view is a `Surface` with the container color of its role and the content color of its role.
- Type roles: `headlineMedium` for a screen title, `titleMedium` for a section title, `bodyLarge` for body text, `bodyMedium` for supporting text, and the default `labelLarge` of the buttons. An amount uses `headlineSmall` with the font feature `tnum`.
- The decision buttons are in the content, after the facts. They have equal width in a `Row`. At a large font scale or in a narrow window, they stack vertically with the same width.
- The approve button is a filled `Button`. The other decision buttons are `OutlinedButton` components ([§5.2](#52-review)).
- The confirmation step of an approval ([§5.2](#52-review)) is an `AlertDialog` with the terms, the approve action, and "Cancel". Its window inherits `FLAG_SECURE`.
- The review screen uses a `TopAppBar` that does not collapse. The other screens can use the flexible app bars.
- An irreversible management action uses an `AlertDialog`. The confirm button names the action, and the dismiss button is "Cancel". The dialog window inherits `FLAG_SECURE` ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)).
- The root uses the navigation suite of Material 3 Adaptive: a navigation bar or a navigation rail. No destination shows a badge. The selected pattern for list and detail screens is the list-detail scene. No screen uses it yet ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)).
- A wait uses `CircularProgressIndicator` or `LinearProgressIndicator`, not `LoadingIndicator`. A review screen or a result screen has no FAB.
- Each screen draws edge to edge with the `safeDrawing` insets. A predictive back gesture on the review screen shows the previous screen and ends the review without a decision ([§9.1](#91-rules-for-both-platforms)).
- A status view merges its symbol and its text into one semantics node. Each section title has the `heading()` semantics.

### 9.4. Component mapping

The mapping names the standard component that each shared component uses.

| Component ([§4](#4-components)) | SwiftUI, iOS 27 | Compose, Material 3 |
| --- | --- | --- |
| Status view | `Label` in the content color, on a rounded rectangle in the container color | `Surface` with a `Row` of an `Icon` and a `Text` |
| Fact list | A `Section` of a `List` | `ListItem` rows in a `LazyColumn` |
| Terms block | `LabeledContent` rows in a `Section` | `ListItem` rows with the value in the headline |
| Contact header | A `Section` header with the name, the device, and a status view | A `ListItem` with a leading icon, then a status view below it at the content edges |
| Decision bar | Approve: `.borderedProminent`; others: `.bordered` with the label tint; all `.controlSize(.large)` | Approve: filled `Button`; others: `OutlinedButton`; equal width |
| Confirmation of an approval | A sheet with the privacy cover on its root | `AlertDialog` |
| Irreversible management action | `confirmationDialog(_:item:…)` with a destructive button, or an alert on the vault screens. For the block of a contact, the application of a signed revocation and the removal of a saved device, a sheet with the privacy cover on its root | `AlertDialog` |
| Empty state, locked state, error state | `ContentUnavailableView` or `StatePrompt` | A `Column` with an `Icon` or an illustration, a `Text`, and a `Button`. The locked contacts and the empty contact list use `StatePrompt` of `:feature:request`, which has no illustration in a window lower than 480 dp |
| Wait | `ProgressView` | `CircularProgressIndicator` |
| Root navigation | `TabView`; `NavigationSplitView` in large windows | Navigation suite; list-detail scene (selected, not used yet) |
| Screen protection | Privacy cover in `PactDesign` | `FLAG_SECURE` on the window |

## 10. Open items

### 10.1. Open items

| Item | What must be decided or checked |
| --- | --- |
| Two system prompts: measurement | The device spike measures the number of authorization prompts of each decision on each platform, the time that they take, and whether users understand the step text of [§5.2.3](#523-system-authorization-prompts) ([ARCHITECTURE.md §13.3](ARCHITECTURE.md#133-keychain-and-biometrics), [§14.3](ARCHITECTURE.md#143-authorization-of-each-operation)) |
| Formatting rules in the protocol | The identifier of the formatting rules of version 1 ([§6.1](#61-languages-and-formats)) and their test vectors. The Rust core has a candidate formatter and the ISO 4217 table of 2026-09-17 ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). Stage A freezes the identifier, the table, and the vectors |
| Record of the first approval | The [trial journal](adr/0039-persistent-requests.md#candidate-snapshot) retains the first approval flag after history deletion. The production record for the [transferability text](#521-transferability-explanation) still needs schema review under [ADR-038](adr/0038-candidate-decisions-and-trial-path.md). |
| Badge of pending requests | Verify the [optional count](#51-lock-and-start) on hardware. Check iOS badge permission and Android launcher support. Confirm that lock clears the count and that a dismissed Android alert does not return on a refresh. |
| A test with users | The [moderated test protocol](research/2026-12-16-user-test-protocol.md) is a draft. Verify the tasks on the selected builds before recruiting. Record results separately for the trust labels, transferability text and input protection. |

### 10.2. Candidate rules

A rule that this document adds later, and that ARCHITECTURE.md and PLATFORM-STACK.md do not state, stays a candidate until the project owner approves it. This section lists such rules. The owner decided each earlier candidate rule on 3 December 2026 ([§10.3](#103-decisions-of-the-owner)).

| Candidate rule | Added | Sections |
| --- | --- | --- |
| The shared motion tokens; no duration, curve, or spring of a screen; only the standard tokens on a review, a confirmation, or a result screen; a release that continues the speed of the finger; a visible press response on a custom control | 16 December 2026 | [§2.5](#25-motion-and-haptics), [§2.5.1](#251-motion-tokens) |

### 10.3. Decisions of the owner

The questions below were decided on 3 December 2026, unless the column "Basis" gives a different date. The column "Basis" gives who decided:

- **Owner:** a decision of the project owner.
- **Owner, from research:** decided from research on the delegation of the owner, then confirmed by the owner, without a test with users.
- **Delegated:** decided on the delegation of the owner, from research, without a test with users. The [research note of 3 December 2026](research/2026-12-03-design-open-items.md) gives the sources and the rejected options.

The named sections state the rules.

| Question | Decision | Basis | Sections |
| --- | --- | --- | --- |
| Confirmation of a review decision | An approval has one confirmation step that repeats the terms, then the system authorization prompt. Decline and the other decisions have only the system authorization prompt | Owner | [§5.2](#52-review); [ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention); [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design) |
| Presentation of the confirmation step on iOS | A sheet with the privacy cover on its root, not a system dialog | Owner | [§9.2](#92-ios-27-and-liquid-glass); [PLATFORM-STACK.md §6](PLATFORM-STACK.md#6-open-items) |
| Decision buttons | The approve button has the prominent style; the other decisions have the standard style | Owner | [§5.2](#52-review), [§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3) |
| Color scheme and accent | A fixed neutral scheme on Android, without dynamic color; the system accent on iOS; no accent color of Pact | Owner | [§2.1](#21-color), [§9.3](#93-android-and-material-3); [PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design) |
| Neutral scheme values | The gray values of `PactColorScheme.kt`; the error roles are the Material 3 baseline red of the Compose library | Owner | [§9.3](#93-android-and-material-3) |
| Carrier warning | The full explanation before the first use of the share sheet to send a capsule, then one short line on the send screen; no list of the selected applications | Owner | [§5.5](#55-sending-a-capsule) |
| Pause before approval | No deliberate pause. The approve action of the confirmation step ignores input for 1 second after the step appears | Owner, from research | [§5.2.2](#522-input-protection-of-the-approve-action) |
| Trust state labels and symbols | The labels and the symbols of the table; the labels are string resources | Owner, from research | [§3.2](#32-trust-states) |
| Neutral status role | A fourth role `neutral` in gray; `Unverified` and `Suspended` use it | Owner, from research | [§2.1](#21-color), [§3.2](#32-trust-states) |
| Transferability explanation | The full text before the first approval, then one short line | Owner, from research | [§5.2.1](#521-transferability-explanation); [ARCHITECTURE.md §16.4](ARCHITECTURE.md#164-history-and-transferability-of-proofs) |
| Localization | The languages of `tools/languages.json`, no partial translation (owner); the Rust core formats the critical values by the rules version of the intent; dates with the month as a word (delegated) | Owner and delegated | [§6.1](#61-languages-and-formats); [CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money) |
| Two system prompts | The count from Rust, a step text before and between the prompts, no terms in a prompt, and a failure that sends nothing | Delegated | [§5.2.3](#523-system-authorization-prompts) |
| Candidate rules approved without a change | No feed, no score, and no reminder; at most one primary action on each screen; status colors only in a status view; no animation that suggests success; no words of urgency; groups of four for an account number or an IBAN; the ISO 4217 currency code; the local name of a contact; one action on the lock screen; the same screens and text on the two platforms; a back gesture ends the review; no sensitive data in an iOS alert, dialog, popover, or menu; decision buttons in the content with the same width; review bars that do not minimize or collapse; `ContentUnavailableView` and monochrome toolbar symbols; no FAB on a review or a result screen; the Android type roles; the component mapping | Owner | [§1](#1-principles), [§2](#2-visual-language), [§4](#4-components), [§5.1](#51-lock-and-start), [§6](#6-writing), [§9](#9-platforms) |
| Haptics | System notification feedback patterns by status role: `success` only for a `Completed` result, `warning` for a decline (24 December 2026), `Uncertain`, `Expired`, and `Cancelled`, `error` for a rejection and an error; no custom pattern | Owner | [§2.5](#25-motion-and-haptics) |
| Focus on the review screen | No decision button has the initial focus; the initial accessibility focus is on the contact header; the Return key selects no decision; decline is always enabled | Owner | [§5.2](#52-review) |
| Badges | A badge with the count of pending requests on the application icon only when the user turns it on; off by default. No badge on a tab or a destination. No limit on the number of root tabs | Owner | [§5.1](#51-lock-and-start), [§8](#8-excluded-patterns), [§9.2](#92-ios-27-and-liquid-glass) |
| Status in a bar | The terms and the facts stay in the content layer; a compact status view of the contact can show in the navigation bar or the top app bar | Owner | [§9.1](#91-rules-for-both-platforms) |
| Names on a root screen | Contact names and device names can show on the root screen of a tab after unlock, if the screen has the privacy cover or `FLAG_SECURE` | Owner, 21 December 2026 | [§9.1](#91-rules-for-both-platforms) |
| Text buttons in a list on iOS | A text button in a row of a `List` uses the label color as its tint; a filled control in the list, and a screen that a row opens, keep the system accent | Owner, 22 December 2026 | [§2.1](#21-color), [§9.2](#92-ios-27-and-liquid-glass) |
| Status color on glass | A status color can tint glass only on an element that also shows the text label of the status | Owner | [§9.2](#92-ios-27-and-liquid-glass) |
| Empty state | A calm illustration without status colors is permitted | Owner | [§4](#4-components), [§9.4](#94-component-mapping) |
| Flexible app bars | Permitted on each Android screen except the review screen | Owner | [§9.3](#93-android-and-material-3) |
| Application icon | A split agreement with a blue seal. Use Mist K on iOS and Denim B on Android. | Owner, 20 December 2026 | [§2.6](#26-application-icon) |

## 11. Sources

- [Apple Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines/)
- [SF Symbols](https://developer.apple.com/sf-symbols/)
- [Material Design 3](https://m3.material.io/)
- [Material Symbols](https://fonts.google.com/icons)
- [WCAG 2.2, success criterion 1.4.6: contrast (enhanced)](https://www.w3.org/TR/WCAG22/#contrast-enhanced)
- [Review of minimalist applications, 2 December 2026](research/2026-12-02-minimalist-app-design-review.md)
- [Research of the open design items, 3 December 2026](research/2026-12-03-design-open-items.md)
- [HIG: Materials][s-hig-materials], [HIG: Color][s-hig-color], [HIG: Buttons][s-hig-buttons], [HIG: Accessibility][s-hig-accessibility] (read on 2 December 2026)
- [WWDC26: What's new in SwiftUI][s-wwdc26-swiftui]
- [Compose Material 3 releases][s-m3-releases], [Material 3: Structure][s-m3-structure], [Material 3: Define new colors][s-m3-custom-colors] (read on 2 December 2026)

[s-hig-materials]: https://developer.apple.com/design/human-interface-guidelines/materials
[s-hig-color]: https://developer.apple.com/design/human-interface-guidelines/color
[s-hig-buttons]: https://developer.apple.com/design/human-interface-guidelines/buttons
[s-hig-accessibility]: https://developer.apple.com/design/human-interface-guidelines/accessibility
[s-wwdc26-swiftui]: https://developer.apple.com/videos/play/wwdc2026/269/
[s-m3-releases]: https://developer.android.com/jetpack/androidx/releases/compose-material3
[s-m3-structure]: https://m3.material.io/foundations/designing/structure
[s-m3-custom-colors]: https://m3.material.io/styles/color/advanced/define-new-colors
