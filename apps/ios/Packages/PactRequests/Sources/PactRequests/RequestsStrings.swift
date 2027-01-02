// SPDX-License-Identifier: MPL-2.0

import Foundation
public import PactCoreFFI
import PactDesign

/// Resolves a string in the String Catalog of this package, also in previews
/// and tests.
nonisolated func requestsText(_ value: String.LocalizationValue) -> LocalizedStringResource {
    inLatinDigits(LocalizedStringResource(value, bundle: .atURL(Bundle.module.bundleURL)))
}

/// A text whose English value is also the value of another key with a
/// different translation.
nonisolated func requestsText(
    key: StaticString,
    _ value: String.LocalizationValue
) -> LocalizedStringResource {
    inLatinDigits(
        LocalizedStringResource(key, defaultValue: value, bundle: .atURL(Bundle.module.bundleURL))
    )
}

/// The reason that a system prompt shows (docs/DESIGN.md §5.2.3 item 3).
public nonisolated enum ApprovalPromptReason {
    #if DEBUG
        /// Signs a proposal, with no change to device trust.
        public static var action: String { String(localized: requestsText("Sign the request")) }
    #endif

    /// The reason of the system prompts that sign a contact check of this
    /// device.
    public static var contactCheck: String {
        String(localized: requestsText("Send a contact check"))
    }

    /// The reason of the system prompts that sign the messages of a pairing.
    public static var pairing: String {
        String(localized: requestsText("Confirm the pairing"))
    }

    /// The check of an unconfirmed biometric key before a pairing offers it (ADR-054).
    public static var biometricKeyCheck: String {
        String(localized: requestsText("Check the biometric key before pairing"))
    }

    /// The unlock prompt for the authenticated contact journal.
    public static var openJournal: String {
        String(localized: requestsText("Unlock contacts and requests"))
    }

    /// The reason for signing a request to confirm a payment claim.
    public static var payment: String {
        String(localized: requestsText("Sign the payment request"))
    }

    /// The localized reason of the prompt for `step` of `decision`. With one
    /// prompt the text has no step. With two prompts it names the step.
    /// An answer to a request for a payment opinion is not an approval.
    public static func text(
        for decision: ApprovalDecision,
        step: AuthorizationStep,
        terms: ApprovalTerms? = nil
    ) -> String {
        if case .paymentOpinion = terms {
            let answer = String(
                localized: decision == .approve
                    ? requestsText("Answer that I do not object")
                    : requestsText("Advise against this transfer")
            )
            guard step.total > 1 else { return answer }
            let count = String(
                localized: requestsText("Step \(step.position) of \(step.total)")
            )
            return "\(answer). \(count)"
        }
        let resource: LocalizedStringResource
        switch (decision, step.total > 1) {
        case (.approve, false): resource = requestsText("Approve the request")
        case (.decline, false): resource = requestsText("Decline the request")
        case (.approve, true):
            resource = requestsText(
                "Approve the request, step \(step.position) of \(step.total)"
            )
        case (.decline, true):
            resource = requestsText(
                "Decline the request, step \(step.position) of \(step.total)"
            )
        }
        return String(localized: resource)
    }
}

extension RequesterTrust {
    /// A linked phone can introduce a requester without an in-person comparison.
    var presentation: StatusContent {
        switch self {
        case .verified: TrustStatePresentation.verified.content
        case .remote:
            StatusContent(
                role: .attention,
                symbolName: "exclamationmark.triangle",
                label: requestsText("Remote · Keys not checked in person")
            )
        case .introduced:
            StatusContent(
                role: .attention,
                symbolName: "exclamationmark.triangle",
                label: requestsText(
                    "A linked phone introduced this contact. The keys were not compared in person."
                )
            )
        case .unverified: TrustStatePresentation.unverified.content
        case .changePending: TrustStatePresentation.changePending.content
        case .stale: TrustStatePresentation.stale.content
        case .suspended: TrustStatePresentation.suspended.content
        case .revoked: TrustStatePresentation.revoked.content
        case .recoveryPending: TrustStatePresentation.recoveryPending.content
        }
    }
}

extension ApprovalReview {
    /// The first approval action. The button adds the claim amount on its own line.
    var approveLabel: LocalizedStringResource {
        switch terms {
        case .contactCheck: requestsText("Answer the contact check")
        case .claimConfirmation: requestsText("Confirm that I asked for")
        case .detailsConfirmation(let detail): detail.approveLabel
        case .paymentOpinion: requestsText("Answer that I do not object")
        #if DEBUG
            case .family(let action):
                action.kind == .collectChild
                    ? requestsText("Approve child pickup") : requestsText("Approve key handover")
            case .device(.admission, _): requestsText("Approve the proposal to add a device")
            case .device(.revocation, _): requestsText("Approve the proposal to revoke a device")
        #endif
        }
    }

    /// The decline button. For an opinion, a decline is advice against the transfer.
    var declineLabel: LocalizedStringResource {
        if case .paymentOpinion = terms { return requestsText("Advise against this transfer") }
        return requestsText("Decline request")
    }
}

/// What a person reads when the biometric key can never sign again (ADR-054).
nonisolated var biometricKeyEndedText: LocalizedStringResource {
    requestsText(
        "Your biometric key stopped, because the biometrics on this phone changed. Make a new one in Settings, or turn it off."
    )
}

/// The text for a request type that a remote contact cannot use yet
/// (ADR-053, wait rule 5).
nonisolated func notOpenText(_ date: Date) -> LocalizedStringResource {
    requestsText(
        "This request type opens on \(openingTime(date)). The contact was added remotely. Meet in person to open it now."
    )
}

extension ApprovalError {
    var journalMessage: LocalizedStringResource {
        switch self {
        case .notOpen(let date): notOpenText(date)
        case .outcomeUnknown: requestsText("Result unknown. Unlock and check the saved state.")
        case .cancelled:
            requestsText("The system prompt was canceled. Try again when you are ready.")
        case .timedOut: requestsText("The system prompt closed after its time limit. Try again.")
        case .authorizationUnavailable:
            requestsText(
                "This device cannot confirm your identity now. Check the passcode and Face ID or Touch ID in Settings, then try again."
            )
        case .authenticationFailed:
            requestsText("The device could not confirm your identity. Try again.")
        case .lockedOut:
            requestsText(
                "Too many attempts. Lock the device, unlock it with its passcode, then try again."
            )
        case .biometricKeyEnded: biometricKeyEndedText
        case .expired:
            requestsText(
                "The request or answer is no longer available. If you still need it, start a new request or ask for one."
            )
        case .internalFailure, .unavailable:
            requestsText(
                "Pact could not finish the operation. Check the saved contacts and requests, then try again."
            )
        }
    }
}

#if DEBUG
    enum DeviceFileFailure {
        case introduction, rotation, circle

        var message: LocalizedStringResource {
            switch self {
            case .introduction:
                requestsText(
                    "Could not verify this introduction. Check the selected phone, file and time limit."
                )
            case .rotation:
                requestsText(
                    "Could not complete the key change. Check the device and file, then reopen the saved step."
                )
            case .circle:
                requestsText(
                    "Could not verify the update. Check the selected phone and circle on both devices."
                )
            }
        }
    }

    extension PortableAction {
        /// The guidance for a rejected file. The text shows in the sheet and in the directory.
        func failureMessage(for error: any Error) -> LocalizedStringResource {
            guard error as? TrialFailure == .rejected else {
                return (error as? ApprovalError ?? .internalFailure).journalMessage
            }
            switch self {
            case .remote(.compare, _, _, _), .remote(.sign, _, _, _):
                return requestsText(
                    "Verification failed. Stop and contact the person independently. Do not approve the contact."
                )
            case .remote:
                return requestsText(
                    "Check the file and step. Ask for the original attachment."
                )
            case .previewIntroduction, .advanceIntroduction:
                return DeviceFileFailure.introduction.message
            case .inspectDevice, .inspectTrust, .applyTrust:
                return requestsText("Check the file and accept the signed link first.")
            case .advanceRotation: return DeviceFileFailure.rotation.message
            case .inspectReport, .applyReport: return DeviceFileFailure.circle.message
            default: return ApprovalError.internalFailure.journalMessage
            }
        }
    }
#endif
