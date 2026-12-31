// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// The identifier of a prepared operation. The core gives it, and the
/// application only passes it back.
public struct OperationID: Sendable, Hashable {
    /// The bytes of the identifier.
    public let bytes: Data

    /// Creates an identifier from its bytes.
    public init(bytes: Data) {
        self.bytes = bytes
    }
}

/// A decision of the user about a request.
public enum ApprovalDecision: Sendable, Equatable, Hashable {
    case approve
    case decline
}

/// How this device verified the link to a contact. It mirrors the link of
/// the core and is the subject of a result fact.
public enum RequesterLink: Sendable, Equatable, Hashable {
    case verifiedInPerson
    case notVerified
    case introduced
}

/// The trust state of a requester (docs/DESIGN.md §3.2).
public enum RequesterTrust: Sendable, Equatable, Hashable {
    case verified
    case introduced
    case remote
    case unverified
    case changePending
    case stale
    case suspended
    case revoked
    case recoveryPending
}

/// The terms of a payment request, as text that the Rust core formatted.
/// The application shows each string as it is.
public struct PaymentClaimText: Sendable, Equatable {
    /// The amount with its currency code.
    public let amount: String
    /// The ISO 4217 code of the currency.
    public let currencyCode: String
    /// The name of the payee.
    public let payeeName: String
    /// The account of the payee, in groups of four characters.
    public let account: String
    /// The exact purpose of the payment.
    public let purpose: String

    /// Creates the text of the terms.
    public init(
        amount: String,
        currencyCode: String,
        payeeName: String,
        account: String,
        purpose: String
    ) {
        self.amount = amount
        self.currencyCode = currencyCode
        self.payeeName = payeeName
        self.account = account
        self.purpose = purpose
    }
}

/// A value that the requester asks the addressee to confirm as their own.
public enum ContactDetailText: Sendable, Equatable {
    /// A phone number in international form.
    case phoneNumber(String)
    /// A bank account number or an IBAN.
    case bankAccount(String)

    /// The number or the account.
    public var value: String {
        switch self {
        case .phoneNumber(let value), .bankAccount(let value): value
        }
    }
}

/// The terms of a request for an opinion on a payment.
public struct PaymentOpinionText: Sendable, Equatable {
    /// The terms of the transfer.
    public let payment: PaymentClaimText
    /// Who asks for the money, in the words of the requester.
    public let claimedRequester: String

    /// Creates the text of the terms.
    public init(payment: PaymentClaimText, claimedRequester: String) {
        self.payment = payment
        self.claimedRequester = claimedRequester
    }
}

/// The terms of an intent.
public enum ApprovalTerms: Sendable, Equatable {
    /// A check that the contact is the right contact. It has no terms.
    case contactCheck
    /// A confirmation that the requester asked for this payment.
    case claimConfirmation(PaymentClaimText)
    /// A confirmation that a number or an account is that of the addressee.
    case detailsConfirmation(ContactDetailText)
    /// The opinion of the addressee on a transfer. It is no permission.
    case paymentOpinion(PaymentOpinionText)
    #if DEBUG
        case family(FamilyAction)
        case device(DeviceChange, DeviceTarget)
    #endif
}

/// The freshness profile of a request.
public enum ApprovalFreshness: Sendable, Equatable, Hashable {
    case interactive
    case deferred
}

/// The kind of intent of a request.
public enum ApprovalIntent: Sendable, Equatable, Hashable {
    case contactCheck
    case claimConfirmation
    case detailsConfirmation
    case paymentOpinion
    #if DEBUG
        case actionApproval, deviceAdmission, deviceRevocation
    #endif
}

/// A request that is ready for the review of the user.
public struct ApprovalReview: Sendable, Equatable {
    /// An opaque lookup key for the local journal only.
    public let historyRef: Data?
    /// The identifier of the prepared operation.
    public let operationID: OperationID
    /// The contact label, or the device fingerprint for a trial request.
    public let requester: String
    /// The full verified device fingerprint when the core supplies it separately.
    public let requesterFingerprint: String?
    /// The name of the device of the contact.
    public let requesterDevice: String
    /// The trust state of the contact.
    public let requesterTrust: RequesterTrust
    /// The terms of the intent.
    public let terms: ApprovalTerms
    /// The freshness profile of the request.
    public let freshness: ApprovalFreshness
    /// The deadline of the request on the wall clock.
    public let expiresAt: Date
    /// True if the key data of the requester is current.
    public let keyDataCurrent: Bool
    /// The permitted decisions, in the order of the decision bar.
    public let permittedDecisions: [ApprovalDecision]
    /// The number of system authorization prompts of a decision.
    public let authorizationPrompts: Int
    /// True if the user committed an approval before.
    public let firstApprovalCommitted: Bool
    /// True if the pinned policy requires a trusted confirmation proof.
    public let trustedConfirmationRequired: Bool
    /// Which key an approval uses (ADR-054). The user can set
    /// ``ApprovalBiometricKey/skipped`` for one approval.
    public var biometricKey: ApprovalBiometricKey

    /// Creates a review.
    public init(
        historyRef: Data? = nil,
        operationID: OperationID,
        requester: String,
        requesterDevice: String,
        requesterTrust: RequesterTrust,
        terms: ApprovalTerms,
        freshness: ApprovalFreshness,
        expiresAt: Date,
        keyDataCurrent: Bool,
        permittedDecisions: [ApprovalDecision],
        authorizationPrompts: Int,
        firstApprovalCommitted: Bool,
        trustedConfirmationRequired: Bool,
        requesterFingerprint: String? = nil,
        biometricKey: ApprovalBiometricKey = .notUsed
    ) {
        self.historyRef = historyRef
        self.operationID = operationID
        self.requester = requester
        self.requesterFingerprint = requesterFingerprint
        self.requesterDevice = requesterDevice
        self.requesterTrust = requesterTrust
        self.terms = terms
        self.freshness = freshness
        self.expiresAt = expiresAt
        self.keyDataCurrent = keyDataCurrent
        self.permittedDecisions = permittedDecisions
        self.authorizationPrompts = authorizationPrompts
        self.firstApprovalCommitted = firstApprovalCommitted
        self.trustedConfirmationRequired = trustedConfirmationRequired
        self.biometricKey = biometricKey
    }
}

/// The key of an approval, when the contact stored a biometric key of this device (ADR-054).
public enum ApprovalBiometricKey: Sendable, Equatable {
    /// The contact stored no biometric key, so the ordinary key signs.
    case notUsed
    /// An approval signs with the biometric key.
    case ready
    /// The key that the contact stored cannot sign on this device.
    case unusable(BiometricKeyProblem)
    /// The user chose the ordinary key for this approval, and the contact sees that.
    case skipped

    /// Why the key cannot sign, or `nil` when nothing stops it.
    public var problem: BiometricKeyProblem? {
        if case .unusable(let problem) = self { problem } else { nil }
    }
}

/// Why the biometric key that the contact stored cannot sign on this device.
public enum BiometricKeyProblem: Sendable, Equatable {
    /// The user turned the key off, or never made it on this device.
    case off
    /// The biometrics on this device changed.
    case ended
    /// This device has another key than the contact stored.
    case replaced
    /// The key cannot be read, because Pact cannot use Face ID or Touch ID now.
    case blocked
    /// The key cannot be read, so the reason is not known.
    case unknown
}

/// The position of one system authorization prompt in a decision.
public struct AuthorizationStep: Sendable, Equatable, Hashable {
    /// The number of this prompt, from 1.
    public let position: Int
    /// The number of prompts of the decision.
    public let total: Int

    /// Creates a step.
    public init(position: Int, total: Int) {
        self.position = position
        self.total = total
    }
}

/// What a fact of a result is about.
public enum ResultFactSubject: Sendable, Equatable {
    /// The link to the contact.
    case contactLink(RequesterLink)
    /// The response is from the permitted device of the contact.
    case responseOwner
    /// The decision for the intent of the request. The decision is `nil`
    /// when the core did not accept the binding of the response.
    case meaning(intent: ApprovalIntent, decision: ApprovalDecision?)
    /// The freshness of the response. Only the deferred profile has a delay.
    case freshness(ApprovalFreshness, delaySeconds: UInt64?)
    /// How current the key data of the contact is.
    case keyData(current: Bool)
    /// A proof of a trusted display was verified.
    case trustedDisplay
    /// Which key signed an approval of a contact with a biometric key (ADR-054).
    case authorization(biometric: Bool)
}

/// The status of a fact of a result.
public enum ResultFactStatus: Sendable, Equatable, Hashable {
    case confirmed
    case needsAttention
    case failed
    case notChecked
    /// The core checked which key signed, not how the other phone protects it.
    case stated
}

/// One fact of a result and its status.
public struct ResultFact: Sendable, Equatable {
    /// What the fact is about.
    public let subject: ResultFactSubject
    /// The status of the fact.
    public let status: ResultFactStatus

    /// Creates a fact.
    public init(subject: ResultFactSubject, status: ResultFactStatus) {
        self.subject = subject
        self.status = status
    }
}

/// The result of a response.
public struct ApprovalOutcome: Sendable, Equatable {
    /// The facts, in the order that the core gives.
    public let facts: [ResultFact]
    /// The position in `facts` of the fact that the screen repeats before
    /// the list. It is `nil` when each fact is confirmed.
    public let headline: Int?
    /// The signed decision. It is `nil` when a check rejected the response.
    public let decision: ApprovalDecision?

    /// Creates a result.
    public init(facts: [ResultFact], headline: Int?, decision: ApprovalDecision?) {
        self.facts = facts
        self.headline = headline
        self.decision = decision
    }
}

/// Why a decision did not commit.
public enum ApprovalError: Error, Sendable, Equatable {
    /// The user cancelled a system prompt.
    case cancelled
    /// A system prompt timed out.
    case timedOut
    /// The user did not pass the authentication.
    case authenticationFailed
    /// The system locked the authentication after too many attempts.
    case lockedOut
    /// The device cannot authenticate now.
    case authorizationUnavailable
    /// The biometric key stopped, because the biometrics on this device changed (ADR-054).
    case biometricKeyEnded
    /// The request expired.
    case expired
    /// A remote contact cannot use this request type before the date. The core
    /// sent no answer.
    case notOpen(Date)
    /// An internal failure. The core sent no answer.
    case internalFailure
    /// The core cannot tell whether the answer was committed.
    case outcomeUnknown
    /// This build has no service for decisions.
    case unavailable
}

/// The service that commits the decision of the user.
public protocol ApprovalService: Sendable {
    /// Authorizes and commits `decision` for `review`.
    ///
    /// It returns only after the durable commit (docs/DESIGN.md §3.3).
    /// `progress` runs before each system prompt. `reason` gives the
    /// localized reason that the prompt shows.
    func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError)
}

/// The fail-closed service. Each call throws ``ApprovalError/unavailable``.
public struct UnavailableApprovalService: ApprovalService {
    /// Creates the fail-closed service.
    public init() {}

    /// Throws ``ApprovalError/unavailable``.
    public func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError) {
        throw .unavailable
    }
}
