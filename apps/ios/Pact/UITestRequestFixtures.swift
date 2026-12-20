// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI

    /// A review that the fake core gives to the UI tests. The raw value is the
    /// text after the launch argument ``UITestRequestLaunch/reviewArgument``.
    nonisolated enum UITestReviewFixture: String, CaseIterable, Sendable {
        /// A claim confirmation. No approval was committed before.
        case claim
        /// A claim confirmation after an earlier approval.
        case claimRepeat
        /// A contact check.
        case contactCheck
        /// A claim from a requester that Pact does not know.
        case spoofed
        /// A claim with two system prompts.
        case twoPrompts
        /// A claim with two prompts. The user cancels the second one.
        case cancelStep2
        /// The system locked the authentication.
        case lockedOut
        /// The deadline passed before the answer was ready.
        case expired
        /// The core cannot tell whether the answer was saved.
        case outcomeUnknown

        /// The step at which the fake service throws, and the error.
        var failure: (step: Int, error: ApprovalError)? {
            switch self {
            case .cancelStep2: (2, .cancelled)
            case .lockedOut: (1, .lockedOut)
            case .expired: (1, .expired)
            case .outcomeUnknown: (1, .outcomeUnknown)
            case .claim, .claimRepeat, .contactCheck, .spoofed, .twoPrompts: nil
            }
        }

        /// The number of system prompts of a decision.
        var prompts: Int {
            switch self {
            case .twoPrompts, .cancelStep2: 2
            case .claim, .claimRepeat, .contactCheck, .spoofed, .lockedOut, .expired,
                .outcomeUnknown:
                1
            }
        }

        /// The identifier of the prepared operation. The fake service reads
        /// the fixture back from it.
        var operationID: OperationID {
            OperationID(bytes: Data(rawValue.utf8))
        }

        /// The fixture of an identifier, or `nil`.
        init?(operationID: OperationID) {
            self.init(rawValue: String(decoding: operationID.bytes, as: UTF8.self))
        }

        /// The review of this fixture. Its deadline is `lifetime` seconds
        /// after `launch`.
        func review(launch: Date, lifetime: TimeInterval) -> ApprovalReview {
            let isRussian = Locale.current.language.languageCode == .russian
            let spoofedDevice = isRussian ? "Неизвестное устройство" : "Unknown device"
            let isSpoofed = self == .spoofed
            let fingerprint = String(repeating: "0123456789ABCDEF", count: 4)
            return ApprovalReview(
                operationID: operationID,
                requester: self == .contactCheck ? fingerprint : "Anna",
                requesterDevice: isSpoofed ? spoofedDevice : "Anna's iPhone",
                requesterTrust: isSpoofed ? .unverified : .verified,
                terms: self == .contactCheck ? .contactCheck : .claimConfirmation(Self.claimText),
                freshness: .interactive,
                expiresAt: launch.addingTimeInterval(lifetime),
                keyDataCurrent: true,
                permittedDecisions: [.approve, .decline],
                authorizationPrompts: prompts,
                firstApprovalCommitted: self == .claimRepeat,
                trustedConfirmationRequired: false,
                requesterFingerprint: self == .contactCheck ? fingerprint : nil
            )
        }

        private static let claimText = PaymentClaimText(
            amount: "120.00\u{00A0}GEL",
            currencyCode: "GEL",
            payeeName: "Nino Beridze",
            account: "GE29 NB00 0000 0101 9049 17",
            purpose: "Rent for December"
        )
    }

    /// A result that the fake core gives to the UI tests. The raw value is the
    /// text after the launch argument ``UITestRequestLaunch/resultArgument``.
    nonisolated enum UITestResultFixture: String, CaseIterable, Sendable {
        /// Each fact is confirmed.
        case resultVerified
        /// The key data needs a fresh check.
        case resultAttention
        /// A check rejected the response.
        case resultRejected
        /// A deferred response with a delay.
        case resultDeferred
        /// The device declined the request.
        case resultDeclined

        /// The outcome of this fixture.
        var outcome: ApprovalOutcome {
            switch self {
            case .resultVerified:
                ApprovalOutcome(
                    facts: [
                        ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
                        ResultFact(subject: .responseOwner, status: .confirmed),
                        ResultFact(
                            subject: .meaning(intent: .claimConfirmation, decision: .approve),
                            status: .confirmed
                        ),
                        ResultFact(
                            subject: .freshness(.interactive, delaySeconds: nil),
                            status: .confirmed
                        ),
                        ResultFact(subject: .keyData(current: true), status: .confirmed),
                    ],
                    headline: nil,
                    decision: .approve
                )
            case .resultAttention:
                ApprovalOutcome(
                    facts: [
                        ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
                        ResultFact(subject: .responseOwner, status: .confirmed),
                        ResultFact(
                            subject: .meaning(intent: .claimConfirmation, decision: .approve),
                            status: .confirmed
                        ),
                        ResultFact(subject: .keyData(current: false), status: .needsAttention),
                        ResultFact(subject: .trustedDisplay, status: .confirmed),
                    ],
                    headline: 3,
                    decision: .approve
                )
            case .resultRejected:
                ApprovalOutcome(
                    facts: [
                        ResultFact(subject: .contactLink(.notVerified), status: .confirmed),
                        ResultFact(subject: .responseOwner, status: .failed),
                        ResultFact(
                            subject: .meaning(intent: .claimConfirmation, decision: nil),
                            status: .failed
                        ),
                        ResultFact(subject: .keyData(current: true), status: .notChecked),
                    ],
                    headline: 1,
                    decision: nil
                )
            case .resultDeferred:
                ApprovalOutcome(
                    facts: [
                        ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
                        ResultFact(subject: .responseOwner, status: .confirmed),
                        ResultFact(
                            subject: .meaning(intent: .contactCheck, decision: .approve),
                            status: .confirmed
                        ),
                        ResultFact(
                            subject: .freshness(.deferred, delaySeconds: 3720),
                            status: .confirmed
                        ),
                    ],
                    headline: nil,
                    decision: .approve
                )
            case .resultDeclined:
                ApprovalOutcome(
                    facts: [
                        ResultFact(subject: .contactLink(.verifiedInPerson), status: .confirmed),
                        ResultFact(subject: .responseOwner, status: .confirmed),
                        ResultFact(
                            subject: .meaning(intent: .claimConfirmation, decision: .decline),
                            status: .confirmed
                        ),
                        ResultFact(
                            subject: .freshness(.interactive, delaySeconds: nil),
                            status: .confirmed
                        ),
                    ],
                    headline: nil,
                    decision: .decline
                )
            }
        }
    }

    /// The screen that the Requests tab shows instead of the practice.
    nonisolated enum UITestRequestScreen: Sendable {
        case review(UITestReviewFixture)
        case result(UITestResultFixture)
    }

    /// The launch arguments that select a request screen. They work only with
    /// the fake core of a debug build.
    nonisolated enum UITestRequestLaunch {
        /// `-PactUITestReview <fixture>`.
        static let reviewArgument = "-PactUITestReview"
        /// `-PactUITestResult <fixture>`.
        static let resultArgument = "-PactUITestResult"

        /// `-PactUITestInputProtection <seconds>`: a longer input protection of
        /// the approve action, so that a UI test can see the protected state.
        static let inputProtectionArgument = "-PactUITestInputProtection"

        /// `-PactUITestDeadline <seconds>`: the deadline of the review, so
        /// that a UI test can see the screen before and after the deadline.
        static let deadlineArgument = "-PactUITestDeadline"

        /// The seconds from `launchDate` to the deadline of a review. The
        /// default is 15 minutes.
        static func lifetime(arguments: [String]) -> TimeInterval {
            guard let text = value(after: deadlineArgument, in: arguments),
                let seconds = Int(text), seconds > 0
            else { return 15 * 60 }
            return TimeInterval(seconds)
        }

        /// The time of the launch. The deadlines of the fixtures count from it.
        static let launchDate: Date = .now

        /// The input protection that `arguments` ask for. The flow never makes
        /// it shorter than the protection of the release build.
        static func inputProtection(arguments: [String]) -> Duration {
            guard let text = value(after: inputProtectionArgument, in: arguments),
                let seconds = Int(text)
            else { return .zero }
            return .seconds(seconds)
        }

        /// The screen that `arguments` select, or `nil`.
        static func screen(arguments: [String]) -> UITestRequestScreen? {
            guard arguments.contains(UITestFakeCore.launchArgument) else { return nil }
            if let name = value(after: reviewArgument, in: arguments),
                let fixture = UITestReviewFixture(rawValue: name)
            {
                return .review(fixture)
            }
            if let name = value(after: resultArgument, in: arguments),
                let fixture = UITestResultFixture(rawValue: name)
            {
                return .result(fixture)
            }
            return nil
        }

        private static func value(after flag: String, in arguments: [String]) -> String? {
            guard let index = arguments.firstIndex(of: flag), arguments.indices.contains(index + 1)
            else { return nil }
            return arguments[index + 1]
        }
    }
#endif
