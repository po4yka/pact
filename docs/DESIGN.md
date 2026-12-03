<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Interface Design

- **Document version:** 0.2
- **Date:** 3 December 2026
- **Status:** draft. The values and the components in this document are candidates, except the decisions of the owner in [§10.3](#103-decisions-of-the-owner). At this time the two applications use the status colors, and the iOS application uses the privacy cover. The Android theme uses the fixed neutral scheme of [§9.3](#93-android-and-material-3).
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
7. **Nothing outside the protected window.** Notifications, widgets, shortcuts, and the app switcher show no request details ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background), [§16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)).

## 2. Visual language

### 2.1. Color

| Use | iOS | Android |
| --- | --- | --- |
| Background, surfaces, text | Semantic system colors | A fixed neutral color scheme of `MaterialTheme`, without dynamic color ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)) |
| Interactive controls | The system accent color | The neutral primary color role of the scheme |
| Trust status | Fixed status colors in `PactDesign` | Fixed status colors in `:core:designsystem` |

- Status colors MUST appear only in a status view ([§3](#3-status-presentation)). A button, an illustration, or a heading MUST NOT use a status color.
- A screen SHOULD NOT use green for an element that is not a verified fact. Green is the strongest promise in the interface. For this reason the Android scheme is fixed and neutral: wallpaper colors cannot give it a green or a red tone. Pact has no accent color of its own (decision of the owner, 3 December 2026).
- Each screen works in the light and the dark appearance. The snapshot and screenshot tests cover both.

The current status colors (sRGB) are candidates:

| Role | Light: container / content | Dark: container / content |
| --- | --- | --- |
| `verified` | `#D7F0DB` / `#0B4F1E` | `#0F3D1C` / `#B6E8C0` |
| `attention` | `#FFE9B8` / `#5C3D00` | `#4A3200` / `#FFDE9C` |
| `rejected` | `#FFDAD6` / `#7A0C0C` | `#5F1410` / `#FFB4AB` |

The content color of each role has a contrast ratio of at least 7:1 with its container (WCAG 2.2 level AAA). The unit tests of the two design modules check this ratio.

### 2.2. Typography

- Text uses the system text styles: the Dynamic Type styles on iOS, the `MaterialTheme.typography` roles on Android. Pact adds no custom font.
- An amount, an account number, a code, or a date uses tabular figures: `monospacedDigit()` in SwiftUI, the font feature `tnum` in Compose.
- An amount uses the formatting rules whose version the intent carries, for example `500.00 GEL` ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)).
- Each type of payment details has its own presentation rule, because the types are not mixed ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)). Candidate: a bank account number or an IBAN shows in groups of four characters. The grouping is presentation only.
- A control character or an ambiguous bidi character in a critical field is shown as the rules of the schema require, or the screen refuses the field ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)).
- Critical text MUST NOT be truncated. A long payment detail wraps to the next line. An ellipsis is permitted only in a list row that opens the full value.

### 2.3. Icons

Icons are SF Symbols on iOS and Material Symbols on Android ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design), [§4.4](PLATFORM-STACK.md#44-ui-and-design)). An icon next to a status always has a text label. An icon-only button has an accessibility label.

### 2.4. Layout

- Each screen uses the standard margins and the safe areas or insets of its platform. On Android, each screen works edge to edge and in each window size class ([PLATFORM-STACK.md §3.1](PLATFORM-STACK.md#31-platform-levels)).
- A touch target is at least 44 × 44 points on iOS and 48 × 48 dp on Android.
- On the review screen, the terms of a request come before the facts and the decisions ([§5.2](#52-review)).

### 2.5. Motion and haptics

- Transitions are the platform defaults. Pact adds no decorative animation.
- A result appears without an animation that suggests success, for example a check mark that draws itself or confetti.
- When the system setting Reduce Motion (iOS) or Remove animations (Android) is on, Pact uses no custom motion.
- Pact uses the system feedback of the standard controls only. It adds no custom haptic pattern for a result, because a haptic pattern can suggest that a result is safe.

## 3. Status presentation

### 3.1. Status view

A status view has three parts in one row: a symbol, a short label, and an optional detail line. The container color of the role is the background. Color is never the only signal ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). A screen reader reads the label and the detail line as one element.

### 3.2. Trust states

The table maps the trust states of [ARCHITECTURE.md §5.5](ARCHITECTURE.md#55-trust-states) to the status roles. The labels and the symbols are candidates.

| Trust state | Role | Label | SF Symbol | Material Symbol |
| --- | --- | --- | --- | --- |
| `Verified` | `verified` | Verified in person | `checkmark.seal.fill` | `verified` |
| `Unverified` | `attention` | Not verified | `questionmark.circle` | `help` |
| `ChangePending` | `attention` | Change of keys proposed | `arrow.triangle.2.circlepath` | `sync` |
| `Stale` | `attention` | Data may be out of date | `clock.arrow.circlepath` | `history` |
| `Suspended` | `attention` | Paused on this device | `pause.circle` | `pause_circle` |
| `Revoked` | `rejected` | Revoked | `xmark.octagon.fill` | `block` |
| `RecoveryPending` | `attention` | New keys in verification | `arrow.triangle.2.circlepath` | `sync` |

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

`Authorizing` and `Committing` show a system progress indicator. The interface shows a result only after Rust reports the durable commit ([AGENTS.md](../AGENTS.md#invariants), invariant 7).

## 4. Components

`PactDesign` (iOS) and `:core:designsystem` (Android) own the shared components ([PLATFORM-STACK.md §3.7](PLATFORM-STACK.md#37-module-structure), [§4.2](PLATFORM-STACK.md#42-project-structure)). A component shows an immutable model from Rust. It takes no protocol or trust decision ([AGENTS.md](../AGENTS.md#invariants), invariant 1).

| Component | Content | Rules |
| --- | --- | --- |
| Status view | Symbol, label, detail line | [§3.1](#31-status-view) |
| Fact list | One status view for each fact of the result | The order of [ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results). A fact that Pact did not verify does not use the `verified` role, for example "A fresh check is necessary" uses `attention`. The trusted display fact shows only when Pact verified the proof |
| Terms block | The fields of the intent, for example the amount, the currency, the payee, the account, and the purpose | The full values, never truncated ([§2.2](#22-typography)). The currency shows as its ISO 4217 code, not only as a symbol |
| Contact header | The local name of the contact, the device, and the trust state | The name is the name that the user gave during pairing. A name inside a request does not replace it |
| Decision bar | One button for each permitted decision | [§5.2](#52-review) |
| Privacy cover (iOS) | An opaque view above the content | [ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background). Android has no cover: `FLAG_SECURE` on the window protects the screen ([§14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)) |
| Empty state | One sentence and at most one action | `ContentUnavailableView` on iOS. No illustration |

## 5. Screen patterns

### 5.1. Lock and start

After a launch, the application shows the lock screen or the root screen. It does not restore a review screen ([PLATFORM-STACK.md §3.5](PLATFORM-STACK.md#35-navigation), [§4.5](PLATFORM-STACK.md#45-navigation)). The lock screen has one action: unlock. It shows no count of pending requests.

### 5.2. Review

The review screen shows a `PreparedApproval` ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). Its order is:

1. The contact header: who asks.
2. One sentence that states the question in plain words.
3. The terms block.
4. The facts that the user needs before the decision: the freshness profile, the deadline, and a warning if the key data is not current.
5. Before the first approval of the user, a short explanation that a signed approval is transferable ([ARCHITECTURE.md §16.4](ARCHITECTURE.md#164-history-and-transferability-of-proofs)).
6. The decision bar: one button for each permitted decision of `PreparedApproval`.

Rules of the decision bar:

- Each button states the consequence of its decision for the intent type ([ARCHITECTURE.md §7.1](ARCHITECTURE.md#71-roles-and-semantics)). For a `claim_confirmation`, a label such as "Confirm that I asked for 500.00 GEL" is correct. "Approve transfer" is not, because a confirmation of a payment request is not a payment. "OK" and "Yes" are not permitted labels.
- The final press passes only the operation ID and the selected permitted decision ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)). For an approval, the final press is the approve action of the confirmation step. The confirmation step shows the same immutable `PreparedApproval` model as the review screen, and it does not parse the request a second time.
- A timer never selects a decision ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).
- The approve button has the prominent style. The other decisions have the standard style and the same size. The owner decided this on 3 December 2026.
- Candidate: no button has the initial focus, and the Return key does not select a decision. When decline is a permitted decision, its button is always enabled.

Confirmation of a decision (decision of the owner, 3 December 2026):

1. **Approve.** A press of the approve button opens one confirmation step. The step repeats the decision, the intent type, and the critical terms, for example the amount, the currency, and the payee. It has two actions: the approve action, with the same label as the button, and "Cancel". After the approve action, the system authorization prompt follows.
2. **Decline and the other decisions.** The system authorization prompt follows the press directly. Pact shows no confirmation step, so that a decline stays fast when a caller puts pressure on the user.
3. **No other step.** Pact adds no further confirmation step to a decision ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).

The confirmation step is a sheet on iOS and an `AlertDialog` on Android ([§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3)). It shows the terms, so it MUST have the same screen protection as the review screen.

### 5.3. Result

The result screen shows the fact list in the order of [ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results). For the deferred profile, it also shows the delay between the request and the response, and that freshness depends on the clock of the device ([ARCHITECTURE.md §9.3](ARCHITECTURE.md#93-time-and-freshness)).

### 5.4. Pairing

The pairing screen shows the QR code, or the animated series of QR codes, and one sentence of instruction. It tells the user to scan the code directly from the screen of the contact, not from a photo or a forwarded image ([ARCHITECTURE.md §6.1](ARCHITECTURE.md#61-primary-path-verification-in-person)). Before the confirmation, each user sees whom they add and with which permissions, and confirms this. This confirmation is the decision of pairing (step 8 of §6.1). The screen shows success only after Rust stores the trusted link. While one party waits for the last confirmation, the screen says "Waiting for completion", not "Paired" ([ARCHITECTURE.md §6.2](ARCHITECTURE.md#62-transcript-binding)).

### 5.5. Sending a capsule

The carrier can see that the user sends Pact data, and to whom ([ARCHITECTURE.md §16.2](ARCHITECTURE.md#162-metadata)). Pact states this as follows (decision of the owner, 3 December 2026):

- Before the first use of the share sheet to send a capsule, the application shows the full explanation. Then the share sheet opens. Pact does not try to detect the carrier before the send.
- At each later send, the send screen shows one short line with the same fact.
- Pact does not record which third-party applications the user selected. The share sheet tells the application only after the send, and such a list is metadata about the contacts of the user.

A full explanation before each send can cause habituation ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). The short line keeps the fact visible without a new step.

### 5.6. Errors

Each typed error of [ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries) has its own text. Network loss, expiry, a biometric failure, and missing permissions have different explanations ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). An error text states what happened and what the user can do. It does not show internal codes or request data.

## 6. Writing

1. **State facts, not reassurance.** Use the wording of [ARCHITECTURE.md §1.3](ARCHITECTURE.md#13-what-a-successful-verification-means). Text such as "This is definitely Boris", "safe", "unbreakable", "fraud is impossible", or "quantum-proof" is a defect ([AGENTS.md](../AGENTS.md#claims)).
2. **Name the device.** Write "The device whose keys you earlier linked to Boris approved this request", not "Boris approved".
3. **Name the action.** A button label is a verb and its object: "Decline request", "Confirm that I asked for 500.00 GEL".
4. **No urgency.** No exclamation marks, no countdown in red, no words such as "now" or "hurry". A deadline is a fact: "The request ends in 4 minutes" for the interactive profile, "Answer by 14:05" for the deferred profile.
5. **No blame.** An error text describes the condition, not the user: "The request expired", not "You were too late".
6. **Short sentences.** One fact in each sentence. Use the words of the glossary of [ARCHITECTURE.md §21](ARCHITECTURE.md#21-glossary) consistently, and do not show a technical term where a plain word is sufficient.
7. **Candidate text is marked.** A text that describes a candidate property says so.

## 7. Accessibility

- Each screen works at each Dynamic Type size on iOS and at each font scale on Android. The tests cover the accessibility text size AX2 on iOS and a font scale of 2 on Android ([PLATFORM-STACK.md §3.10](PLATFORM-STACK.md#310-tests), [§4.9](PLATFORM-STACK.md#49-tests)).
- VoiceOver and TalkBack read the terms block in the same order as the screen, and read an amount with its currency.
- The screen protection does not disable accessibility services ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)).
- A user who uses assistive technologies can verify the amount and the addressee before a decision.

## 8. Excluded patterns

| Pattern | Reason |
| --- | --- |
| Scores, streaks, rewards, leaderboards | They reward use, not correct decisions. A leaderboard needs a server ([ARCHITECTURE.md §1.4](ARCHITECTURE.md#14-autonomy-no-backend-of-its-own)) |
| A single "safe" mark or a trust percentage | It hides the separate facts ([ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results)) |
| A badge with a count of pending requests on the application icon | It pushes the user to open Pact; Pact has no push service ([ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)) |
| Request details in a notification, a widget, a Live Activity, or Spotlight | [ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background) |
| Approval of a critical action on the Lock Screen, or from a widget, a shortcut, or a deep link without the review screen | [ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts) |
| Text that shames the user into a decision, for example "No, I do not care about my family" | It pushes a decision |
| A pre-selected decision or a decision on a timer | [ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention) |
| Custom glass effects in the content layer | [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design) |
| Analytics of the interface | [PLATFORM-STACK.md §1](PLATFORM-STACK.md#1-rules-for-dependencies), rule 4 |

## 9. Platforms

This section maps the design to iOS 27 with Liquid Glass and to Android with Material 3. The frameworks and versions are in [PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design) and [§4.4](PLATFORM-STACK.md#44-ui-and-design).

### 9.1. Rules for both platforms

- Candidate: the two applications have the same screens, the same order of content, the same states, and the same text. The components, the bars, and the motion follow each platform.
- The status colors are a static color set on each platform. Material 3 permits static custom colors next to the scheme. Each such color has four roles: the color, the color on it, the container, and the content on the container. Pact uses the container and content pair of each status role ([§2.1](#21-color)). The status colors change only with the light or the dark appearance. They do not change with the wallpaper or the accent color ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)).
- Candidate: a status view, the terms block, and the fact list are always in the content layer. They are never on Liquid Glass and never in an app bar.
- Request terms, contact names, device names, and payment details show only on a pushed destination, or on iOS in a sheet or a full-screen cover that has the privacy cover on its root, or on Android in a sheet or a dialog whose window inherits `FLAG_SECURE` ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)). The text of an alert, a confirmation dialog, or a menu on iOS does not show them, because the privacy cover does not hide these views ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)).
- Candidate: a back gesture on the review screen ends the review without a decision. The request stays in the inbox, and the user can review it again while the deadline is valid ([ARCHITECTURE.md §9.3](ARCHITECTURE.md#93-time-and-freshness)).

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
- Candidate: a status color MUST NOT tint glass. The rendered color of glass depends on the content behind it and on the tint slider of the user. Thus the 7:1 contrast of [§2.1](#21-color) is not proven on glass.
- Candidate: the decision buttons are in the content, after the facts, so that the user reaches them after the terms. They use `.controlSize(.large)` and the same width.
- The approve button uses `.buttonStyle(.borderedProminent)`. The other decision buttons use `.buttonStyle(.bordered)` ([§5.2](#52-review)).
- Candidate: no decision button has `keyboardShortcut(.defaultAction)`. Decline has no role: it does not cancel the screen and it does not destroy data.
- The confirmation step of an approval ([§5.2](#52-review)) is a sheet, not `confirmationDialog`: the privacy cover covers the root of a sheet, but not a system dialog. The sheet has the privacy cover on its root, the terms, the approve action, and "Cancel". This is an exception to the dialog rule of [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design).
- Each text field uses the `sensitiveTextEntry()` modifier of `PactDesign`. Under the conditions of the privacy cover, the field loses its focus and the keyboard closes. The field does not get the focus again by itself. Autocorrection and Writing Tools are off. Pact uses no `searchable` field and no text field in an alert. An amount or a payment detail is in a `TextField`, not in a `SecureField`, because the user must read it ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)).
- The review screen does not minimize its bars on scroll, so that its title and its close action stay visible.
- An irreversible management action, for example the revocation of a device or the deletion of the history, uses `confirmationDialog(_:item:…)` with a destructive button ([PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design)). Its text does not name the device, the contact, or other sensitive data ([§9.1](#91-rules-for-both-platforms)).
- The root uses a `TabView` with at most three tabs, and no tab shows a badge. On iPad and in large windows, the root is a `NavigationSplitView` ([PLATFORM-STACK.md §4.5](PLATFORM-STACK.md#45-navigation)). Each screen works at each width, because iPhone applications are resizable in iOS 27.
- Candidate: an empty state or an error state uses `ContentUnavailableView`. A wait uses `ProgressView`.
- Candidate: toolbar symbols use the monochrome rendering of the system. A status symbol uses the content color of its role.
- The system components follow Reduce Transparency and Increase Contrast. Pact adds no custom material that ignores them. Custom motion reads `accessibilityReduceMotion` from the environment.

### 9.3. Android and Material 3

Platform facts:

- The release notes of `androidx.compose.material3` 1.5.0 list these Expressive components as stable: `ButtonGroup`, `SplitButton`, the toggle buttons, the FAB menu, and the flexible top app bars. `LoadingIndicator` and `MaterialShapes` stay experimental. [Compose Material 3 releases][s-m3-releases]
- Material 3 recommends touch targets of at least 48 × 48 dp. [Material 3: Structure][s-m3-structure]
- Material 3 defines static custom colors with four derived roles. They stay the same when the dynamic colors change. [Material 3: Define new colors][s-m3-custom-colors]

Pact rules:

- The theme is `MaterialTheme` with a fixed neutral light scheme and a fixed neutral dark scheme. It does not use dynamic color. The values are in `PactColorScheme.kt` of `:core:designsystem`. The owner approved them ([§10.3](#103-decisions-of-the-owner)). `PactTheme.statusColors` gives the status colors ([PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design)). `MaterialExpressiveTheme` waits for a stable release ([PLATFORM-STACK.md §6](PLATFORM-STACK.md#6-open-items)). The window theme `Theme.Pact` and the system splash screen use the same fixed neutral background, so the window does not take colors from the wallpaper before Compose draws.
- Each role of the scheme, except the four error roles, is a gray without chroma. Each role uses the Material 3 tone of that role. The primary, secondary, and tertiary roles are the same gray, so Pact has no accent color. The error roles are the Material 3 baseline red of the Compose library. They are not status colors, and a status view does not use them. The unit tests check the error roles against the baseline. They also check that each text role has a contrast ratio of at least 4.5:1 with each background that the tests list for it (WCAG 2.2 level AA).
- Content uses the `surface` and `surfaceContainer` roles. A status view is a `Surface` with the container color of its role and the content color of its role.
- Candidate type roles: `headlineMedium` for a screen title, `titleMedium` for a section title, `bodyLarge` for body text, `bodyMedium` for supporting text, and the default `labelLarge` of the buttons. An amount uses `headlineSmall` with the font feature `tnum`.
- Candidate: the decision buttons are in the content, after the facts. They have equal width in a `Row`. At a large font scale or in a narrow window, they stack vertically with the same width.
- The approve button is a filled `Button`. The other decision buttons are `OutlinedButton` components ([§5.2](#52-review)).
- The confirmation step of an approval ([§5.2](#52-review)) is an `AlertDialog` with the terms, the approve action, and "Cancel". Its window inherits `FLAG_SECURE`.
- Candidate: the review screen uses a `TopAppBar` that does not collapse. The flexible app bars are permitted on list screens only.
- An irreversible management action uses an `AlertDialog`. The confirm button names the action, and the dismiss button is "Cancel". The dialog window inherits `FLAG_SECURE` ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)).
- The root uses the navigation suite of Material 3 Adaptive: a navigation bar or a navigation rail. No destination shows a badge. List and detail screens use the list-detail scene ([PLATFORM-STACK.md §3.5](PLATFORM-STACK.md#35-navigation)).
- A wait uses `CircularProgressIndicator` or `LinearProgressIndicator`, not `LoadingIndicator`. A review screen or a result screen has no FAB.
- Each screen draws edge to edge with the `safeDrawing` insets. A predictive back gesture on the review screen shows the previous screen and ends the review without a decision ([§9.1](#91-rules-for-both-platforms)).
- A status view merges its symbol and its text into one semantics node. Each section title has the `heading()` semantics.

### 9.4. Component mapping

The mapping is a candidate. It names the standard component that each shared component uses.

| Component ([§4](#4-components)) | SwiftUI, iOS 27 | Compose, Material 3 |
| --- | --- | --- |
| Status view | `Label` in the content color, on a rounded rectangle in the container color | `Surface` with a `Row` of an `Icon` and a `Text` |
| Fact list | A `Section` of a `List` | `ListItem` rows in a `LazyColumn` |
| Terms block | `LabeledContent` rows in a `Section` | `ListItem` rows with the value in the headline |
| Contact header | A `Section` header with the name, the device, and a status view | A `ListItem` with a leading icon and a status view |
| Decision bar | Approve: `.borderedProminent`; others: `.bordered`; all `.controlSize(.large)` | Approve: filled `Button`; others: `OutlinedButton`; equal width |
| Confirmation of an approval | A sheet with the privacy cover on its root | `AlertDialog` |
| Irreversible management action | `confirmationDialog(_:item:…)` with a destructive button | `AlertDialog` |
| Empty state, error state | `ContentUnavailableView` | A `Column` with an `Icon`, a `Text`, and a `Button` |
| Wait | `ProgressView` | `CircularProgressIndicator` |
| Root navigation | `TabView`; `NavigationSplitView` in large windows | Navigation suite; list-detail scene |
| Screen protection | Privacy cover in `PactDesign` | `FLAG_SECURE` on the window |

## 10. Open items

### 10.1. Open items

| Item | What must be decided or checked |
| --- | --- |
| Pause before approval | A short pause before the approve button becomes active can decrease approvals without attention when a caller puts pressure on the user. It also adds a wait to each approval and can add habituation ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)). A study with users decides |
| Trust state labels and symbols | The table of [§3.2](#32-trust-states); the text needs a review with users and translators |
| Neutral status role | `Unverified` and `Suspended` use `attention`. A fourth neutral role is possible |
| Transferability explanation | The text of item 5 of [§5.2](#52-review); [ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production), row "History" |
| Localization | The languages of the first version, and the formatting rules of amounts and dates in each language ([CRYPTOGRAPHY.md §5.2](CRYPTOGRAPHY.md#52-text-and-money)) |
| Two system prompts | The device spike measures the UX of two authorization prompts in a row ([ARCHITECTURE.md §14.3](ARCHITECTURE.md#143-authorization-of-each-operation)) |

### 10.2. Candidate rules

This document adds the rules below. ARCHITECTURE.md and PLATFORM-STACK.md do not state them. Each rule stays a candidate until the project owner approves it.

| Rule | Section |
| --- | --- |
| No feed, no score, and no reminder to open the application | [§1](#1-principles), item 1 |
| At most one primary action on each screen | [§1](#1-principles), item 2 |
| Status colors only in a status view; no green for an element that is not a verified fact | [§2.1](#21-color) |
| No animation that suggests success | [§2.5](#25-motion-and-haptics) |
| No exclamation marks, no red countdown, no words of urgency | [§6](#6-writing), item 4 |
| No custom haptic pattern for a result | [§2.5](#25-motion-and-haptics) |
| Groups of four characters for a bank account number or an IBAN | [§2.2](#22-typography) |
| The currency shows as its ISO 4217 code | [§4](#4-components), terms block |
| The local name of a contact wins over a name inside a request | [§4](#4-components), contact header |
| The lock screen has one action and shows no count of pending requests | [§5.1](#51-lock-and-start) |
| No initial focus, no decision on the Return key, and an enabled decline button on the review screen | [§5.2](#52-review) |
| No illustration in an empty state | [§4](#4-components), empty state |
| No badge with a count of pending requests on the application icon | [§8](#8-excluded-patterns) |
| The same screens, order, states, and text on the two platforms | [§9.1](#91-rules-for-both-platforms) |
| Status views, terms, and facts only in the content layer, never on glass or in an app bar | [§9.1](#91-rules-for-both-platforms) |
| A back gesture ends the review without a decision; the request stays in the inbox | [§9.1](#91-rules-for-both-platforms) |
| On iOS, an alert, a confirmation dialog, a popover, or a menu shows no sensitive data, because the privacy cover cannot hide it | [§9.1](#91-rules-for-both-platforms); [ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background) |
| A status color does not tint glass | [§9.2](#92-ios-27-and-liquid-glass) |
| `ContentUnavailableView` for an empty or an error state; monochrome toolbar symbols | [§9.2](#92-ios-27-and-liquid-glass) |
| Flexible app bars on list screens only | [§9.3](#93-android-and-material-3) |
| Decision buttons in the content, after the facts, with the same width; no `keyboardShortcut(.defaultAction)` | [§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3) |
| The bars of the review screen do not minimize or collapse | [§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3) |
| At most three root tabs, and no badge on a tab or a destination | [§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3) |
| No FAB on a review screen or a result screen | [§9.3](#93-android-and-material-3) |
| The type roles of the Android screens | [§9.3](#93-android-and-material-3) |
| The component mapping | [§9.4](#94-component-mapping) |

### 10.3. Decisions of the owner

The project owner decided the questions below on 3 December 2026. The named sections state the rules.

| Question | Decision | Sections |
| --- | --- | --- |
| Confirmation of a review decision | An approval has one confirmation step that repeats the terms, then the system authorization prompt. Decline and the other decisions have only the system authorization prompt | [§5.2](#52-review); [ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention); [PLATFORM-STACK.md §4.4](PLATFORM-STACK.md#44-ui-and-design) |
| Presentation of the confirmation step on iOS | A sheet with the privacy cover on its root, not a system dialog | [§9.2](#92-ios-27-and-liquid-glass); [PLATFORM-STACK.md §6](PLATFORM-STACK.md#6-open-items) |
| Decision buttons | The approve button has the prominent style; the other decisions have the standard style | [§5.2](#52-review), [§9.2](#92-ios-27-and-liquid-glass), [§9.3](#93-android-and-material-3) |
| Color scheme and accent | A fixed neutral scheme on Android, without dynamic color; the system accent on iOS; no accent color of Pact | [§2.1](#21-color), [§9.3](#93-android-and-material-3); [PLATFORM-STACK.md §3.4](PLATFORM-STACK.md#34-ui-and-design) |
| Neutral scheme values | The gray values of `PactColorScheme.kt`; the error roles are the Material 3 baseline red of the Compose library | [§9.3](#93-android-and-material-3) |
| Carrier warning | The full explanation before the first use of the share sheet to send a capsule, then one short line on the send screen; no list of the selected applications | [§5.5](#55-sending-a-capsule) |

## 11. Sources

- [Apple Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines/)
- [SF Symbols](https://developer.apple.com/sf-symbols/)
- [Material Design 3](https://m3.material.io/)
- [Material Symbols](https://fonts.google.com/icons)
- [WCAG 2.2, success criterion 1.4.6: contrast (enhanced)](https://www.w3.org/TR/WCAG22/#contrast-enhanced)
- [Review of minimalist applications, 2 December 2026](research/2026-12-02-minimalist-app-design-review.md)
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
