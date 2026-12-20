// SPDX-License-Identifier: MPL-2.0

import Foundation
public import PactCoreFFI
import PactDesign

/// Resolves a string in the String Catalog of this package, also in previews
/// and tests.
nonisolated func requestsText(_ value: String.LocalizationValue) -> LocalizedStringResource {
    LocalizedStringResource(value, bundle: .atURL(Bundle.module.bundleURL))
}

/// A text whose English value is also the value of another key with a
/// different translation.
nonisolated func requestsText(
    key: StaticString,
    _ value: String.LocalizationValue
) -> LocalizedStringResource {
    LocalizedStringResource(key, defaultValue: value, bundle: .atURL(Bundle.module.bundleURL))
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

    /// The unlock prompt for the authenticated contact journal.
    public static var openJournal: String {
        String(localized: requestsText("Open saved contacts and requests"))
    }

    /// The reason for signing a request to confirm a payment claim.
    public static var payment: String {
        String(localized: requestsText("Sign the payment request"))
    }

    /// The localized reason of the prompt for `step` of `decision`. With one
    /// prompt the text has no step. With two prompts it names the step.
    public static func text(for decision: ApprovalDecision, step: AuthorizationStep) -> String {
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
                label: requestsText("Remote · Contact checks only")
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
    /// The label of the approve button, also on the confirmation sheet.
    var approveLabel: LocalizedStringResource {
        switch terms {
        case .contactCheck: requestsText("Answer the contact check")
        case .claimConfirmation(let claim): requestsText("Confirm that I asked for \(claim.amount)")
        #if DEBUG
            case .family(let action):
                action.kind == .collectChild
                    ? requestsText("Approve child pickup") : requestsText("Approve key handover")
            case .device(.admission, _): requestsText("Approve the proposal to add a device")
            case .device(.revocation, _): requestsText("Approve the proposal to revoke a device")
        #endif
        }
    }
}

extension ApprovalError {
    var journalMessage: LocalizedStringResource {
        switch self {
        case .outcomeUnknown: requestsText("Result unknown. Unlock and check the saved state.")
        case .cancelled: requestsText("Authorization cancelled")
        case .timedOut: requestsText("Authorization timed out")
        case .authorizationUnavailable: requestsText("Authorization is not available")
        case .authenticationFailed: requestsText("Authorization failed")
        case .lockedOut: requestsText("Authorization is locked")
        case .expired: requestsText("The request or answer is no longer available.")
        case .internalFailure, .unavailable:
            requestsText("The operation failed. Unlock and check the saved state.")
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
        /// The journal closes on rejection. Keep the guidance after the sheet closes.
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
                    "Check the file and step. Unlock again if necessary. Ask for the original attachment."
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
