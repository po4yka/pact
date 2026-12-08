<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: research of the open design items

- **Date:** 3 December 2026
- **Subject:** the six open items of [DESIGN.md §10.1](../DESIGN.md#101-open-items) of 2 December 2026
- **Status:** research notes. This document informs [DESIGN.md](../DESIGN.md). The project owner delegated the six decisions, and asked for decisions from industry practice and published research, without a study with users. The decisions are in [DESIGN.md §10.3](../DESIGN.md#103-decisions-of-the-owner) with the basis "Delegated".

## Method

The review read primary sources: platform documentation, standards, browser source code, regulations, and peer-reviewed papers. Each source was read on 3 December 2026. A statement that a source supports but does not state is marked as an inference. No test with users was made. [DESIGN.md §10.1](../DESIGN.md#101-open-items) keeps a row for such a test.

## 1. Pause before approval

**Decision.** No deliberate pause. The approve action of the confirmation step ignores input for 1 second after the step appears, and again each time the step becomes visible ([DESIGN.md §5.2.2](../DESIGN.md#522-input-protection-of-the-approve-action)).

**Findings.**

| Source | Finding |
| --- | --- |
| Firefox, `modules/libpref/init/all.js` [F1] | The preference `security.dialog_enable_delay` is 1000 ms. The add-on install prompt, the downloads panel, the common prompts, and the certificate error page use it. A comment in the error page calls the delay a clickjacking protection |
| Chromium, `ui/views/input_event_activation_protector.cc` [F2] | Chromium ignores an input event on a dialog that arrives within the double-click interval after the dialog appears. The interval is the system value on Windows and 500 ms on the other Aura platforms. The protection starts again when the view becomes visible |
| Android, tapjacking [F3] | An overlay window can direct a tap to a control of another application. Android 12 and later block touches from untrusted overlays by default. A partial overlay has no default protection |
| Bravo-Lillo et al., SOUPS 2013 [F4] | "Inhibitive attractors" stop the risky choice for a time or until an action. A 5-second delay of the install button decreased installs from a suspicious publisher in the first experiment. A 10-second delay was not better than 5 seconds. Each attractor made each decision slower |
| Vance et al., MIS Quarterly 2018 [F5] | Users become habituated to repeated security warnings quickly, and their attention recovers only in part between days. Warnings that change their appearance decreased habituation |
| UK Payment Services (Amendment) Regulations 2024 [F6] | A bank can hold a suspicious outbound payment until the end of the fourth business day, and it must tell the payer. This is a hold in days by the bank, not a delay in the user interface |
| UK Payment Systems Regulator, 2025 [F7] | Interventions that make the user stop and think can help. Too many prompts cause fatigue and "muscle memory". The report gives no data on delays of a few seconds |

No source shows that a delay of a few seconds stops a victim whom a caller coaches in real time.

**Reasons.**

- A double tap can pass the review button and the approve action of the confirmation step. A one-second protection stops the second tap. It also stops an overlay tap in the first second after the step appears, not a later one. Firefox uses the same value for its security prompts.
- An overlay can direct a tap to the approve action. The protection starts again each time the step becomes visible, as in Chromium.
- A caller who coaches the user tells the user to wait. A pause of 5 seconds or more adds a wait to each approval, and [F4] and [F5] show the cost in time and in habituation.
- The owner already decided one confirmation step that repeats the terms ([DESIGN.md §5.2](../DESIGN.md#52-review)). That step is the deliberate step of an approval.

**Rejected options.** A pause of 3 to 10 seconds with a countdown: a countdown is urgency ([DESIGN.md §6](../DESIGN.md#6-writing), item 4), and the evidence does not show a benefit against coaching. A typed confirmation of the amount: it adds a second step, which the owner excluded.

## 2. Trust state labels and symbols

**Decision.** The table of [DESIGN.md §3.2](../DESIGN.md#32-trust-states). Three labels changed:

| State | Earlier candidate | Decision | Reason |
| --- | --- | --- | --- |
| `ChangePending` | Change of keys proposed | Change proposed | [ARCHITECTURE.md §5.5](../ARCHITECTURE.md#55-trust-states) defines the state as new keys **or** permissions. A detail line can say which |
| `Stale` | Data may be out of date | Key data may be out of date | The same words as the fact "how current the key data is" ([ARCHITECTURE.md §16.5](../ARCHITECTURE.md#165-clear-results)) |
| `RecoveryPending` | New keys in verification | New keys waiting for verification | "In verification" is not plain English and is hard to translate |

The other labels and all symbols stay. `ChangePending` and `RecoveryPending` keep one symbol, because each shows new keys that wait for a check, and the label tells them apart. Color and symbol are never the only signal ([ARCHITECTURE.md §16.7](../ARCHITECTURE.md#167-accessibility-and-error-prevention)).

**Implementation.** `TrustStatePresentation` in `PactDesign` and in `:core:designsystem` maps each state to its role, symbol, and label. The labels are in the String Catalog of `PactDesign` and in `strings.xml` of `:core:designsystem`, with a comment for the translator. The Rust core decides the state; the type takes no decision, and no Rust model was added ([INVARIANTS.md](../INVARIANTS.md#invariants), invariant 1).

## 3. Neutral status role

**Decision.** A fourth role, `neutral`, in gray. `Unverified` and `Suspended` use it ([DESIGN.md §2.1](../DESIGN.md#21-color)).

**Findings.**

| Source | Finding |
| --- | --- |
| Shopify Polaris, Badge [N1] | The tones include `neutral` for general information without a specific intent, next to `success`, `warning`, and `critical` |
| Atlassian Design System, Lozenge [N2] | The appearances include `neutral` for a status without a specific meaning, for example "inactive" or "draft" |
| GitHub Primer, Label [N3] | The default variant is gray. The other variants include `success`, `attention`, and `danger` |
| Signal, safety numbers [N4] | A verified contact shows a check mark. The article describes no mark for a contact that is not verified. A change of the safety number shows an alert |
| Vance et al. [F5] | A warning that the user sees often loses its effect |

**Reasons.**

- A contact that is not verified is the normal state before pairing. A pause is a choice of the user or of the local policy. Neither needs an action now.
- When the warning color marks such common states, the user sees it often and learns to ignore it. The warning color then has less effect for `ChangePending`, `Stale`, and `RecoveryPending`, which need a check.
- Inference: Signal uses the same model: a mark for verified, no mark for not verified, and an alert for a change.

**Colors.** Light: container `#D0D0D0`, content `#242424` (contrast 10.1:1). Dark: container `#404040`, content `#D6D6D6` (contrast 7.1:1). Each value has equal red, green, and blue components, so the role has no green or red tone. The Android scheme is gray too, so the lightness (CIE L\*) of each container differs by at least 3 from each gray of the scheme. Without this distance, a neutral status view on a surface of the same gray is not visible as a status view. No value is a role of the scheme. The unit tests of the two design modules check the contrast and the gray values. The Android tests also check that no scheme role is a status color, and the lightness distance.

## 4. Transferability explanation

**Decision.** The full text at item 5 of the review screen until the first approval, then one short line ([DESIGN.md §5.2.1](../DESIGN.md#521-transferability-explanation)).

**Findings.** Schaub et al. [T1] give six times for a notice: at setup, just in time, context-dependent, periodic, persistent, and on demand. A notice at setup is often ignored, as with license agreements. A delay between the notice and the decision can change or cancel the effect of the notice.

**Reasons.**

- The text appears just in time: on the review screen of the first approval, before the user decides.
- The same pattern as the carrier warning of the owner applies: the full text once, then a short line ([DESIGN.md §5.5](../DESIGN.md#55-sending-a-capsule)).
- The text states the facts of [ARCHITECTURE.md §16.4](../ARCHITECTURE.md#164-history-and-transferability-of-proofs): the person who asked keeps the signed answer, can show it, and others can check it; Pact cannot take it back; Pact does not decide whether it has a legal effect. It does not say "safe" or "secure" ([INVARIANTS.md](../INVARIANTS.md#claims)).
- The Rust vault keeps the fact that the user committed an approval, because Pact stores no state in `UserDefaults` or `SharedPreferences`.

**Rejected options.** A separate screen before the first approval: it is a confirmation step without a decision. The full text before each approval: habituation [F5].

## 5. Localization

**Decision.** English only in the first version, without a partial translation. The Rust core formats the critical values of an intent by the rules version that the intent carries. Dates show the month as a word ([DESIGN.md §6.1](../DESIGN.md#61-languages-and-formats)).

**Findings.**

| Source | Finding |
| --- | --- |
| UTS #35 Part 3, CLDR 49 [L1], [L2] | Each locale has its own decimal and group separators. In CLDR 49, `en` uses `.` and `,`, `de` uses `,` and `.`, and `fr` groups with U+202F. CLDR has releases several times in each year, and each release can change values |
| BIPM SI Brochure, 9th edition, §5.4.4 [L3] | The decimal marker is a point or a comma. Digits can be grouped in threes with a space, and a dot or a comma is never put between the groups. A group of four digits is customarily not split. Grouping is a choice |
| ISO 4217, List One [L4] | The minor unit is 0 for `JPY`, 2 for `USD` and `EUR`, 3 for `BHD` and `KWD`, 4 for `CLF`, and "N.A." for `XAU` |
| UTS #35 Part 4 [L5] | Four date lengths: full, long, medium, short. In CLDR 49 the short date is `M/d/yy` in `en`, `dd/MM/y` in `en-GB`, `dd.MM.yy` in `de` |
| Apple, package localization [L6] | A package sets `defaultLocalization` and declares its localized resources. `LocalizedStringResource.BundleDescription.atURL(_:)` names the bundle of a package |
| Android, localization and pseudolocales [L7] | The default text is in `res/values/strings.xml`. The pseudolocales `en-XA` and `ar-XB` test long text and right-to-left layout |

**Reasons.**

- A translation of security text needs a review of each claim. A partial translation mixes languages on one screen. The Android build therefore keeps only the English resources of its libraries. Inference: iOS uses the localizations that the application declares for its system components, so the iOS project declares English only.
- When each device formats an amount with its own locale, two devices can show different text for one signed value, and `1.000` can mean one or one thousand. The Rust core formats the value, so the text depends only on the signed bytes and the rules version ([CRYPTOGRAPHY.md §5.2](../CRYPTOGRAPHY.md#52-text-and-money)).
- Version 1 uses the full stop and groups only five or more digits with U+202F, as [L3] permits. It shows the ISO 4217 code, not a symbol ([DESIGN.md §4](../DESIGN.md#4-components)). It rejects a currency without a minor unit, so that Rust never guesses the number of decimals ([INVARIANTS.md](../INVARIANTS.md#invariants), invariant 3).
- A numeric date has a different order of the day and the month in different locales [L5]. A date with the month as a word has no such ambiguity.

**Open.** The identifier of the rules, the pinned ISO 4217 table, the Rust formatter, and its vectors come with Stage A ([DESIGN.md §10.1](../DESIGN.md#101-open-items)).

## 6. Two system prompts in a row

**Decision.** The interface rules of [DESIGN.md §5.2.3](../DESIGN.md#523-system-authorization-prompts). The measurement on devices stays open.

**Findings.**

| Source | Finding |
| --- | --- |
| Apple, Face ID and Touch ID [P1], [P2] | The system shows the reason text of `evaluatePolicy` for Touch ID and for the passcode. A Face ID scan starts at once. `kSecUseOperationPrompt` gives the text of a Keychain prompt |
| androidx.biometric [P3], [P4] | `PromptInfo` has a title, a subtitle, and a description. The errors include `ERROR_USER_CANCELED`, `ERROR_NEGATIVE_BUTTON`, `ERROR_LOCKOUT`, `ERROR_LOCKOUT_PERMANENT`, and `ERROR_TIMEOUT`. A `CryptoObject` wraps one `Signature`, `Cipher`, or `Mac`. Inference: two keys with authorization for each use need two prompts |
| Nielsen Norman Group [P5] | The interface keeps the user informed about the system status. A wait can show the number of steps |

**Reasons.**

- A second prompt that comes without an explanation looks like an error, or it teaches the user to accept each prompt. The line before the first prompt and the step text remove the surprise.
- On iOS with Face ID, the reason text does not appear, so the Pact screen under the prompt shows the step.
- A system prompt is outside the screen protection, so its text names no terms.
- A failure of either prompt sends nothing, because an answer needs both signatures. A repeat of only the second prompt would keep a signature after a cancel; the operation ends instead, and the user starts a new review ([ARCHITECTURE.md §9.3](../ARCHITECTURE.md#93-time-and-freshness)).

**Open.** The number of prompts on each platform and device, the time that they take, and whether users understand the text. The Stage B spike measures them.

## Sources

Read on 3 December 2026.

- [F1] Mozilla, `modules/libpref/init/all.js`, preference `security.dialog_enable_delay`: <https://searchfox.org/mozilla-central/source/modules/libpref/init/all.js>
- [F2] Chromium, `input_event_activation_protector.cc`: <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/ui/views/input_event_activation_protector.cc>; `metrics_aura.cc`: <https://chromium.googlesource.com/chromium/src/+/refs/heads/main/ui/views/metrics_aura.cc>
- [F3] Android Developers, Tapjacking: <https://developer.android.com/privacy-and-security/risks/tapjacking>
- [F4] Bravo-Lillo, Cranor, Downs, Komanduri, Reeder, Schechter, Sleeper, "Your Attention Please: Designing security-decision UIs to make genuine risks harder to ignore", SOUPS 2013: <https://www.microsoft.com/en-us/research/wp-content/uploads/2016/02/a6_Bravo-Lillo.pdf>
- [F5] Vance, Jenkins, Anderson, Bjornn, Kirwan, "Tuning Out Security Warnings: A Longitudinal Examination of Habituation Through fMRI, Eye Tracking, and Field Experiments", MIS Quarterly 42(2), 2018: <https://aisel.aisnet.org/misq/vol42/iss2/3>
- [F6] The Payment Services (Amendment) Regulations 2024, SI 2024/1013: <https://www.legislation.gov.uk/uksi/2024/1013/made>
- [F7] Payment Systems Regulator, "Using Behavioural Economics to Understand and Prevent Authorised Push Payments Fraud", 2025: <https://www.psr.org.uk/media/efpdiwpk/using-behavioural-economics-to-understand-and-prevent-app-fraud.pdf>
- [N1] Shopify, Badge: <https://shopify.dev/docs/api/app-home/latest/web-components/feedback-and-status-indicators/badge>
- [N2] Atlassian Design System, Lozenge: <https://atlassian.design/components/lozenge/examples>
- [N3] GitHub Primer, Label: <https://primer.style/product/components/label/>
- [N4] Signal Support, "What is a safety number and why do I see that it changed?": <https://support.signal.org/hc/en-us/articles/360007060632-What-is-a-safety-number-and-why-do-I-see-that-it-changed>
- [T1] Schaub, Balebako, Durity, Cranor, "A Design Space for Effective Privacy Notices", SOUPS 2015: <https://www.usenix.org/conference/soups2015/proceedings/presentation/schaub>
- [L1] Unicode, UTS #35 Part 3, Numbers: <https://www.unicode.org/reports/tr35/tr35-numbers.html>
- [L2] Unicode CLDR, releases: <https://cldr.unicode.org/index/downloads>
- [L3] BIPM, The International System of Units, 9th edition, §5.4.4: <https://www.bipm.org/documents/20126/41483022/SI-Brochure-9-EN.pdf>
- [L4] SIX, ISO 4217 List One: <https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html>
- [L5] Unicode, UTS #35 Part 4, Dates: <https://www.unicode.org/reports/tr35/tr35-dates.html>
- [L6] Apple, Localizing package resources: <https://developer.apple.com/documentation/xcode/localizing-package-resources>; `LocalizedStringResource.BundleDescription`: <https://developer.apple.com/documentation/foundation/localizedstringresource/bundledescription>
- [L7] Android Developers, Localize your app: <https://developer.android.com/guide/topics/resources/localization>; Pseudolocales: <https://developer.android.com/guide/topics/resources/pseudolocales>
- [P1] Apple, Logging a user into your app with Face ID or Touch ID: <https://developer.apple.com/documentation/localauthentication/logging-a-user-into-your-app-with-face-id-or-touch-id>
- [P2] Apple, `kSecUseOperationPrompt`: <https://developer.apple.com/documentation/security/ksecuseoperationprompt>
- [P3] Android Developers, `BiometricPrompt`: <https://developer.android.com/reference/androidx/biometric/BiometricPrompt>
- [P4] Android Developers, `BiometricPrompt.CryptoObject`: <https://developer.android.com/reference/androidx/biometric/BiometricPrompt.CryptoObject>
- [P5] Nielsen Norman Group, 10 Usability Heuristics: <https://www.nngroup.com/articles/ten-usability-heuristics/>; Progress Indicators: <https://www.nngroup.com/articles/progress-indicators/>
