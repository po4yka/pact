<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Apple Trust Insights as local advice

- **Date:** 26 December 2026
- **Status:** research note with a trial. The owner accepted the trial on 26 December 2026; [section 8](#8-trial) gives its state. This document does not change the specification. No device test was run.
- **Access date:** all web sources of this note were read on 26 December 2026.

## Recommendation

**Prepare a trial. Do not use Trust Insights in a release now.** The framework looks for a problem that Pact records and cannot solve: a signature does not prove that a person acted freely ([ARCHITECTURE.md §3.2](../ARCHITECTURE.md#32-adversaries-and-protection-limits)). But the sources read give no error rate and no measured effect, Apple names the production models only for App Store builds, and a Pact approval during a call can possibly look like coaching. [Section 8](#8-trial) gives the trial.

## How to read this note

A statement with an Apple or a Google link is what that company says. "Xcode 27.3" marks a fact read from the files of that Xcode on 26 December 2026. "Developer report" and "press" mark other sources. "Not confirmed" means that the sources read do not state the fact. "Inference" marks a conclusion of this note.

## 1. What the framework detects and returns

- Trust Insights is a framework of iOS 27.0, iPadOS 27.0 and Mac Catalyst 27.0. It helps an app to find social engineering: a person is pressured or deceived into an action that is legitimate in itself, and the app cannot see the difference ([framework][d-root]). The SDK of Xcode 27.3 marks it as not available on Mac Catalyst, unlike the documentation.
- Apple names tech support scams, a caller who pretends to be a bank or an authority, family emergency fraud, and coaching in real time by call, chat or message ([session 379][a-session]).
- The framework has one insight, `IsLikelyBeingCoachedInsight` ([framework][d-root]). Apple states that coaching is not necessarily malicious ([insight][d-insight]).
- The result is `unknown`, `medium` or `high` ([values][d-value]). `unknown` means that there is no evidence. It does not mean that the risk is low ([session 379][a-session]) or that the action is safe ([Apple Support][a-support]).
- The app gets the level, not the information that made it ([Apple Support][a-support]). The evaluation object also has an `eventID` for a later fraud report to Apple ([eventID][d-eventid]), and a signed payload with times (Xcode 27.3).
- The app states the type of the operation: `payment`, `account`, `resourceUse`, `communication` or `other` ([framework][d-root]). The type appears in a usage log and can change the result ([OperationCategory][d-category]).
- Apple describes `communication` in two ways. The session includes "sending messages, submitting forms, or signing documents" ([session 379][a-session]). The documentation gives bulk messages and new connections to other people ([communication][d-communication]).
- An evaluation can fail, for example with `denied`, `notAvailable`, `serverError` or `rateLimitExceeded` ([EvaluationError][d-error]).

## 2. What runs on the phone and what goes to Apple

- On the phone, the framework analyzes interaction patterns, timing, context and basic sensor data. It does not analyze the content of Photos, Messages or Mail ([Apple Support][a-support]). Apple gives these examples of device information: whether the screen is shared now, and the approximate number of recent emails and calls ([privacy notice][a-privacy]).
- To Apple go the assessment that the phone made (not the information behind it), the type of the operation, and a report on how the app used the result ([privacy notice][a-privacy]).
- Apple combines the assessment with Apple Account activity, for example recent App Store downloads and purchases ([privacy notice][a-privacy]). The session also names velocity checks ([session 379][a-session]).
- Apple states that it does not learn which app asked or the content of the activity, unless the user or the developer reports suspicious activity ([privacy notice][a-privacy]).
- The evaluation needs the internet ([session 379][a-session]) and can take several seconds ([requestEvaluation][d-request]).
- The app must send the usage report (`reportConsumption`) for each evaluation, or Apple can limit its request rate. A later report of confirmed fraud goes through a server API and is not required ([session 379][a-session]). Pact has no server, so it would not send that report.
- An app can add its own `requestID` to a request ([InsightContext][d-context]). Whether this value leaves the phone: not confirmed. Pact must not put its own identifiers in it.

## 3. Limits

| Subject | Fact |
| --- | --- |
| OS | iOS 27.0 or later ([framework][d-root]). The Pact iOS project already has this target (`apps/ios/Pact.xcodeproj`). |
| Entitlement | `com.apple.developer.trustinsights.base`, an array with `InsightSuiteStandard` (Xcode 27.3). Xcode adds it with the Trust Insights capability ([entitlement][d-entitlement]). Developer report: an app without it stops with a fatal error ([Gubarenko][g-gubarenko]). |
| Membership type and approval | Only teams of the Apple Developer Program. No approval for distribution. Development, ad hoc and App Store Connect distribution (Xcode 27.3, capability list). Apple's web table of [iOS capabilities][a-capabilities] did not contain the name "Trust Insights". |
| License | The [Developer Program License Agreement][a-license], "Trust Insights Framework": use the data only to judge whether the activity in the app is legitimate, for the transaction that the data was received for; not as the sole source; no profiles of users and no targeted communications; feedback to Apple is mandatory; no processing that the documentation does not permit; no disclosure to third parties, except to a service provider or as law requires. |
| Permission | A system switch (Settings, Privacy & Security, Impersonation Risk Detection, Share with App Developers) and a request by each app. The settings show which apps asked and why. A change can take up to 24 hours ([Apple Support][a-support]). |
| Default of the switch | Off (press: [9to5Mac][p-9to5mac], [Notebookcheck][p-notebookcheck]). Apple's page tells the user how to turn it on. |
| States of the permission | `notDetermined`, `authorized`, `denied`, `deniedRequestable`, `unavailable` ([AuthorizationStatus][d-status]). |
| Region | The state is `unavailable` if the framework is not available in a region ([unavailable][d-unavailable]). The error text of the framework also names an App Store account that is signed out and an app that is not in the foreground (Xcode 27.3). The list of regions: not confirmed. Developer report: on a device in China mainland the state is `unavailable` and the switch is missing ([forum thread][f-china]; only the title and an excerpt in the [forum list][f-list] were read). |
| Age | Not confirmed. No Apple page read states an age limit. |
| Device | The simulator gives `unavailable` ([unavailable][d-unavailable]). In a local test on 26 December 2026, `authorizationStatus(for:)` in the iOS 27.3 simulator threw `notAvailable` and did not return a state. The trial then shows no advice. A hardware limit in addition to iOS 27: not confirmed. |
| Rate | There are limits for the app on one device and for the app on all devices ([EvaluationError][d-error]). The numbers: not confirmed. |

## 4. Development builds and TestFlight

- A build in development uses a sandbox. A build from the App Store uses the production models and servers ([session 379][a-session]).
- TestFlight: not confirmed. The session and the 86 documentation pages read do not name it.
- Developer report: the capability in Xcode was enough to run the full flow on a device ([excerpt in the forum list][f-list]).
- A developer can force results and errors with launch arguments in the Xcode scheme ([session 379][a-session]). Their names: not confirmed. The session refers to the documentation, but the 86 pages read do not contain them, and a search of Xcode 27.3 and of the framework in the simulator found none. A developer's sample project says the same ([TrustInsightsSample][g-sample]).
- Pact can pair phones and sign replies only in the trial build ([PRIVACY-POLICY.md](../PRIVACY-POLICY.md)). Inference: that build is a development build, so a trial now would get sandbox answers only.

## 5. False positives and false negatives

The sources read give no error rates. The result is about the person who holds this phone. It says nothing about the contact, the request or the signature.

- **False positive** (`medium` or `high` without a scam). In the interactive profile the two users are in contact, for example on a call ([ARCHITECTURE.md §9.3](../ARCHITECTURE.md#93-time-and-freshness)). Apple names calls among the device information. Inference: an honest approval during a call with the real contact can possibly get a warning. The person can then refuse a real request, or learn to ignore the warning. How often this occurs: not confirmed.
- **False negative** (`unknown` or no result while a caller coaches the person). The level is absent if the switch is off, the app has no permission, the region has no support, the network is down or an error occurs. Inference: a call on a different telephone is possibly not visible to the framework. A person who sees no warning must not think that the action is safe.

## 6. Android

No Android API that gives a third-party app a signal about coaching was found. That no such API exists: not confirmed.

- Play Integrity has an [app access risk verdict][g-integrity] about apps that can capture or control the screen. It does not measure coaching. It needs Google Play, and its documented flow sends the token to the developer's server, which asks Google to decrypt it ([standard requests][g-standard]). Pact has no server ([ARCHITECTURE.md §1.4](../ARCHITECTURE.md#14-autonomy-no-backend-of-its-own)).
- The Fraud Protect library is for partner banks that confirm their own calls ([release notes][g-releases], [announcement][g-may]).
- Android itself blocks some settings during a call with an unknown contact ([December 2026][g-december]) and warns when a participating financial app opens during a screen share on a call from a number that is not in the contacts ([pilot][g-pilot]). These are system functions. Pact gets no signal from them.
- Android 15 can tell an app that its screen is recorded ([screen recording detection][g-recording]). This is one raw fact, not a judgment about coaching.

## 7. Where Pact could use the signal, and where not

Pact could use it on iOS only, as optional local advice:

1. **Before a person approves a request about a payment.** Start the evaluation when the review screen opens. If `medium` or `high` arrives before the approval, show advice such as "End this call. Call the contact on a number that you already have." Do not wait for the result.
2. **Possibly later, before a person adds a contact from files, admits a device or gives more permissions.** Apple names the authorization of a new device as a useful moment ([session 379][a-session]). Inference: a caller can coach a person to trust the caller's device.

Do not use it when a person sends a request. Inference: the request is the protective step, and a warning or a delay there works against the person.

Pact must not:

- Put the level, an error or the fact of an evaluation into a signed message, a capsule, a QR code, a file, an alert record, the history, the journal, an archive, an export, a build report, a log or a notification.
- Send it to the contact, or keep it after the operation ends.
- Show "safe", a green state or any positive sign for `unknown`, or treat `unknown`, an error or a missing permission as low risk.
- Change a verification result, a permission or a deadline.
- Block an approval (Apple does not recommend a block on this signal alone, [session 379][a-session]), or delay or hide "Decline" and "Cancel".
- Need it for any protocol step ([ARCHITECTURE.md §1.4](../ARCHITECTURE.md#14-autonomy-no-backend-of-its-own)).
- Use it as a duress signal ([ARCHITECTURE.md §2.2](../ARCHITECTURE.md#22-functions-that-need-a-separate-specification)).
- Use it on practice screens or in the payment preview. Inference: they have no real transaction, and the license ties the data to a transaction.

## 8. Trial

Why not "use it now": no release build of Pact can sign a reply; a build in development gets sandbox answers; there is no measured effect and no error rate; no Android equivalent was found. Why not "do not use it": it aims at a gap that Pact cannot close itself, the iOS target is already 27.0, the change is small, and the signal stays optional.

The trial is in the iOS Debug build with the trial XCFramework, at point 1 of section 7 only. `apps/ios/Pact/TrialCallerAdvice.swift` calls the framework. It runs only in a build that names `apps/ios/Trial-Insights.entitlements`. The [iOS README](../../apps/ios/README.md#optional-caller-advice-trial) gives the steps. A release build does not ask the framework: on 26 December 2026 the Release app for a device did not link it (`otool -L`). The advice texts are in that app, but it never shows them.

| Question | State |
| --- | --- |
| Can the team add the capability? | Yes. On 28 December 2026 Xcode added it to `dev.po4yka.pact`, and the signed trial build started on an iPhone 17 Pro Max with iOS 27.2.1. The authorization status was `notDetermined`, so no evaluation ran. |
| What state do real devices give in the regions of the users? | Open. Needs physical devices. |
| How long does an evaluation take, and does approval work as before? | Latency: open, needs a device. In the code, the evaluation is a separate task that no decision waits for, and each failure gives no advice. |
| Which environment answers a TestFlight build? | Open. The trial code is in Debug builds only, and a usual TestFlight build is a Release build. |
| Which launch arguments force `medium` and `high`? | Not confirmed. See section 4. |
| Is `payment` or `communication` the correct type? | The trial uses `payment`: Apple describes it as an action that indicates some form of payment ([framework][d-root]). Open to a change. |

Limits of the trial: each new review asks again, because Pact does not keep a level. Advice that is on screen stays until the review closes. No snapshot test is committed, because reference images need the CI simulator. A local render showed the advice on the confirmation in English and Russian. Stop if the team cannot add the capability, or if the users' regions give `unavailable`. The trial cannot measure false results. A release needs a separate decision of the owner and a new check of the App Privacy answers ([PRIVACY-POLICY.md](../PRIVACY-POLICY.md)).

## 9. Text that other documents need

The trial added its privacy text to `PRIVACY-POLICY.md`. The documents below are not changed.

- `docs/README.md`, research table: `| 26 December 2026 | [Trust Insights as local advice](research/2026-12-26-trust-insights.md) |`.
- `ROADMAP.md`: "Trust Insights trial: iOS trial build, one approval step, no release. Answer the open questions of the research note of 26 December 2026."
- `ARCHITECTURE.md` §3.2, row "Coercion": "An iOS trial can show local advice from Apple Trust Insights. The advice does not change a verification result, is not stored and is not sent. No warning does not mean that no one coaches the person."
- `ARCHITECTURE.md` §1.4: state that this platform service tells Apple the type of the operation.
- `DESIGN.md` §5.2: the trial advice on the review and on the confirmation, and the rule "no positive state".
- `README.md`, `CRYPTOGRAPHY.md`, `USER-GUIDE.md`: no change.

## Sources

All sources were read on 26 December 2026. Apple and Google pages have the date that the page shows where it shows one.

[a-session]: https://developer.apple.com/videos/play/wwdc2026/379/ "Apple, WWDC26 session 379, Meet Trust Insights"
[a-support]: https://support.apple.com/en-us/127906 "Apple Support, About Impersonation Risk Detection, 14 September 2026"
[a-privacy]: https://www.apple.com/legal/privacy/data/en/trust-insights/ "Apple, Impersonation Risk Detection and Privacy, 26 October 2026"
[a-license]: https://developer.apple.com/support/terms/apple-developer-program-license-agreement/ "Apple Developer Program License Agreement"
[a-capabilities]: https://developer.apple.com/help/account/reference/supported-capabilities-ios/ "Apple, supported capabilities (iOS)"
[d-root]: https://developer.apple.com/documentation/trustinsights "Apple documentation, Trust Insights"
[d-insight]: https://developer.apple.com/documentation/trustinsights/islikelybeingcoachedinsight "Apple documentation"
[d-value]: https://developer.apple.com/documentation/trustinsights/islikelybeingcoachedinsight/value "Apple documentation"
[d-eventid]: https://developer.apple.com/documentation/trustinsights/insightevaluation/eventid "Apple documentation"
[d-category]: https://developer.apple.com/documentation/trustinsights/insightevaluator/operationcategory "Apple documentation"
[d-communication]: https://developer.apple.com/documentation/trustinsights/insightevaluator/operationcategory/communication "Apple documentation"
[d-error]: https://developer.apple.com/documentation/trustinsights/insightevaluator/evaluationerror "Apple documentation"
[d-request]: https://developer.apple.com/documentation/trustinsights/insightevaluator/requestevaluation(context:) "Apple documentation"
[d-context]: https://developer.apple.com/documentation/trustinsights/insightevaluator/insightcontext "Apple documentation"
[d-status]: https://developer.apple.com/documentation/trustinsights/insightevaluator/authorizationstatus "Apple documentation"
[d-unavailable]: https://developer.apple.com/documentation/trustinsights/insightevaluator/authorizationstatus/unavailable "Apple documentation"
[d-entitlement]: https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.trustinsights.base "Apple documentation"
[f-china]: https://developer.apple.com/forums/thread/854916 "Developer report on the Apple forum"
[f-list]: https://developer.apple.com/forums/tags/app-attest "Apple forum, list of threads with excerpts"
[g-sample]: https://github.com/atekant/TrustInsightsSample "Developer report, sample project"
[g-gubarenko]: https://antongubarenko.substack.com/p/ios-27-trust-insights-framework "Developer report, 6 October 2026"
[g-integrity]: https://developer.android.com/google/play/integrity/verdicts "Google, Play Integrity verdicts, updated 23 October 2026"
[g-standard]: https://developer.android.com/google/play/integrity/standard "Google, standard requests, updated 28 November 2026"
[g-recording]: https://developer.android.com/about/versions/15/features "Google, Android 15 features"
[g-releases]: https://developers.google.com/android/guides/releases "Google Play services release notes, 29 April and 15 June 2026"
[g-may]: https://blog.google/security/whats-new-in-android-security-privacy-2026/ "Google, 12 May 2026"
[g-december]: https://blog.google/security/new-android-security-features-dec-2026/ "Google, 1 December 2026"
[g-pilot]: https://blog.google/security/android-expands-pilot-in-call-scam-protection-financial-apps/ "Google, 3 December 2025"
[p-9to5mac]: https://9to5mac.com/2026/09/16/ios-27-adds-scam-prevention-feature-to-iphone-heres-how-to-enable-it/ "Press, 9to5Mac, 16 September 2026"
[p-notebookcheck]: https://www.notebookcheck.net/Apple-iOS-27-the-new-bank-scam-defense-ships-switched-off.1403377.0.html "Press, Notebookcheck, 19 September 2026"
