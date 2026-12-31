// SPDX-License-Identifier: MPL-2.0

public import PactCoreFFI
import PactDesign
public import SwiftUI

/// The haptic of a result (docs/DESIGN.md §2.5).
enum ResultFeedback: Sendable, Equatable {
    case success
    case warning
    case error
}

/// The text, the role, and the haptic of a result. The rules are in
/// docs/DESIGN.md §5.3 and docs/ARCHITECTURE.md §16.5. The application takes
/// no trust decision: each status comes from the Rust core.
enum ResultPresentation {
    /// Repeat only a confirmed decision. A problem always keeps the first position.
    static func decisionSummary(for outcome: ApprovalOutcome) -> ResultFact? {
        guard let decision = outcome.decision, outcome.headline == nil,
            !outcome.facts.contains(where: { $0.status == .failed || $0.status == .needsAttention })
        else { return nil }
        return outcome.facts.first { fact in
            guard case .meaning(_, .some(decision)) = fact.subject else { return false }
            return fact.status == .confirmed
        }
    }

    /// The haptic of `outcome`. A success needs an approval and no fact that
    /// needs attention or failed. A decline never gives a success. An opinion
    /// without an objection is no permission and gives no haptic.
    static func feedback(for outcome: ApprovalOutcome) -> ResultFeedback? {
        if outcome.facts.contains(where: { $0.status == .failed }) { return .error }
        if outcome.facts.contains(where: { $0.status == .needsAttention }) { return .warning }
        guard outcome.decision == .approve else { return .warning }
        return isOpinion(outcome) ? nil : .success
    }

    /// The verified facts say that the answer is an opinion. The terms can be gone already.
    static func isOpinion(_ outcome: ApprovalOutcome) -> Bool {
        outcome.facts.contains { fact in
            if case .meaning(.paymentOpinion, _) = fact.subject { true } else { false }
        }
    }

    /// The system feedback of `outcome`, or `nil` when the vault preference
    /// turned haptic feedback off (docs/DESIGN.md §2.5).
    static func sensoryFeedback(for outcome: ApprovalOutcome, enabled: Bool) -> SensoryFeedback? {
        guard enabled else { return nil }
        switch feedback(for: outcome) {
        case .success: return .success
        case .warning: return .warning
        case .error: return .error
        case nil: return nil
        }
    }

    /// The role of `fact`. A decline and an opinion are never verified, because
    /// they must not look like a success.
    static func role(of fact: ResultFact) -> StatusRole {
        switch fact.status {
        case .confirmed:
            switch fact.subject {
            case .meaning(_, .some(.decline)), .meaning(.paymentOpinion, _): .neutral
            default: .verified
            }
        case .needsAttention: .attention
        case .failed: .rejected
        case .notChecked, .stated: .neutral
        }
    }

    /// The status view of `fact`. `locale` formats the delay of a response.
    static func content(
        of fact: ResultFact,
        locale: Locale,
        terms: ApprovalTerms? = nil
    ) -> StatusContent {
        let role = role(of: fact)
        if fact.status == .notChecked {
            return StatusContent(
                role: role,
                symbolName: "questionmark.circle",
                label: requestsText("Pact did not check this"),
                detail: subjectName(of: fact)
            )
        }
        return StatusContent(
            role: role,
            symbolName: symbolName(of: fact, role: role),
            label: text(of: fact, locale: locale, terms: terms)
        )
    }

    private static func symbolName(of fact: ResultFact, role: StatusRole) -> String {
        switch role {
        case .verified: "checkmark.circle.fill"
        case .attention: "exclamationmark.triangle"
        case .rejected: "xmark.octagon.fill"
        case .neutral:
            switch fact.subject {
            case .meaning: "minus.circle"
            case .authorization: "key"
            default: "questionmark.circle"
            }
        }
    }

    /// The name of what a fact is about. A fact that Pact did not check shows
    /// it as its detail.
    private static func subjectName(of fact: ResultFact) -> LocalizedStringResource {
        switch fact.subject {
        case .contactLink: requestsText("Link to the contact")
        case .responseOwner: requestsText("Device of the response")
        case .meaning: requestsText("Decision")
        case .freshness: requestsText("Freshness")
        case .keyData: requestsText("Key data")
        case .trustedDisplay: requestsText("Display proof")
        case .authorization: requestsText("Authorization")
        }
    }

    private static func text(
        of fact: ResultFact,
        locale: Locale,
        terms: ApprovalTerms?
    ) -> LocalizedStringResource {
        switch fact.subject {
        case .contactLink(.verifiedInPerson):
            return requestsText("The keys were verified in person")
        case .contactLink(.introduced):
            return RequesterTrust.introduced.presentation.label
        case .contactLink(.notVerified):
            return requestsText("The keys were not verified in person")
        case .responseOwner:
            return fact.status == .confirmed || fact.status == .notChecked
                ? requestsText("The response is from the permitted device of this contact")
                : requestsText("The response is not from the permitted device")
        case .meaning(let intent, let decision):
            return meaningText(
                intent: intent,
                decision: decision,
                status: fact.status,
                terms: terms
            )
        case .freshness(let freshness, let delaySeconds):
            return freshnessText(
                freshness: freshness,
                delaySeconds: delaySeconds,
                status: fact.status,
                locale: locale
            )
        case .keyData:
            return keyDataText(status: fact.status)
        case .trustedDisplay:
            return fact.status == .confirmed
                ? requestsText("An additional display proof was verified")
                : requestsText("The display proof could not be verified")
        case .authorization(let biometric):
            return biometric
                ? requestsText("Signed with the biometric key of this phone.")
                : requestsText("The biometric key of this phone was not used.")
        }
    }

    private static func keyDataText(status: ResultFactStatus) -> LocalizedStringResource {
        switch status {
        case .confirmed, .notChecked, .stated: requestsText("The key data is current")
        case .needsAttention: requestsText("A fresh check is necessary")
        case .failed: requestsText("The key data is not current")
        }
    }

    private static func meaningText(
        intent: ApprovalIntent,
        decision: ApprovalDecision?,
        status: ResultFactStatus,
        terms: ApprovalTerms?
    ) -> LocalizedStringResource {
        guard status != .failed, let decision else {
            return requestsText("Pact could not read the decision of the response")
        }
        switch (decision, intent) {
        case (.decline, .paymentOpinion): return requestsText("Advised against")
        case (.decline, _): return requestsText("The device declined the request")
        case (.approve, .contactCheck): return requestsText("The device answered the contact check")
        case (.approve, .claimConfirmation):
            return requestsText("The device confirmed the payment request. This is not a payment.")
        case (.approve, .detailsConfirmation):
            return terms.detailsResult
        case (.approve, .paymentOpinion):
            return requestsText(
                """
                The device does not object to this transfer. This is an opinion. It does not show \
                that the request for money is real.
                """
            )
        #if DEBUG
            case (.approve, .actionApproval):
                return requestsText(
                    "The device approved the proposed family action. This does not show that it took place."
                )
            case (.approve, .deviceAdmission):
                return requestsText("The device approved the proposal. Pact did not add a device.")
            case (.approve, .deviceRevocation):
                return requestsText(
                    "The device approved the proposal. Pact did not revoke a device."
                )
        #endif
        }
    }

    private static func freshnessText(
        freshness: ApprovalFreshness,
        delaySeconds: UInt64?,
        status: ResultFactStatus,
        locale: Locale
    ) -> LocalizedStringResource {
        if status == .failed {
            return requestsText("The response is not to your current request")
        }
        guard freshness == .deferred, let delaySeconds else {
            return status == .needsAttention
                ? requestsText("A fresh check is necessary")
                : requestsText("The response is to your current request")
        }
        let delay = Duration.seconds(Int64(clamping: delaySeconds))
        let style = Duration.UnitsFormatStyle.units(
            allowed: [.days, .hours, .minutes, .seconds],
            width: .wide,
            maximumUnitCount: 2
        ).locale(locale)
        return requestsText(
            """
            The response came \(delay.formatted(style)) after the request. \
            Freshness depends on the clock of this device.
            """
        )
    }
}

/// The result of the response to a request of the user (docs/DESIGN.md §5.3).
///
/// When the core names a headline fact, the screen repeats it first as a
/// heading. Then it shows each fact, in the order of the core, as one status
/// view. It has no banner, no green header, and no animation. One haptic plays
/// when the screen appears, unless the vault preference turned haptic feedback
/// off. Put it in a `NavigationStack`.
public struct ResultScreen: View {
    private let outcome: ApprovalOutcome
    private let remote: String?
    private let contact: SavedContact?
    private let terms: ApprovalTerms?

    @Environment(\.locale) private var locale
    @Environment(\.hapticFeedbackEnabled) private var hapticFeedbackEnabled
    @State private var appeared = false

    /// Creates the screen of `outcome`. `contact` and `terms` tell which request the answer is for.
    public init(
        outcome: ApprovalOutcome,
        remote: String? = nil,
        contact: SavedContact? = nil,
        terms: ApprovalTerms? = nil
    ) {
        self.contact = contact
        self.terms = terms
        self.remote = remote
        self.outcome = outcome
    }

    private var headline: ResultFact? {
        guard let index = outcome.headline, outcome.facts.indices.contains(index) else {
            return nil
        }
        return outcome.facts[index]
    }

    private var factList: some View {
        Section {
            ForEach(Array(outcome.facts.enumerated()), id: \.offset) { index, fact in
                StatusView(
                    ResultPresentation.content(of: fact, locale: locale, terms: terms),
                    compactVerification: true
                )
                .statusRow()
                .listRowSeparator(.hidden)
                .accessibilityIdentifier("result.fact.\(index)")
            }
        } header: {
            Text(requestsText("Facts"))
                .foregroundStyle(Color(uiColor: .label))
        }
    }

    @ViewBuilder private var requestSection: some View {
        if let contact {
            Section {
                DeviceIdentity(
                    name: contact.name,
                    fingerprint: contact.fingerprint,
                    alias: contact.localAlias
                )
                .accessibilityIdentifier("result.contact")
                if let terms { Text(terms.intent.title).font(.headline) }
            } header: {
                Text(requestsText("Your request"))
                    .foregroundStyle(Color(uiColor: .label))
            }
        }
    }

    private var declinedAdvice: LocalizedStringResource {
        if ResultPresentation.isOpinion(outcome) {
            return requestsText(
                "The device advises against this transfer. Stop and contact the person in a way you already know."
            )
        }
        return requestsText(
            "Stop here. Do not pay or act on this request. Contact this person in a way that you already know."
        )
    }

    /// The headline and the facts.
    public var body: some View {
        List {
            if let remote {
                Section {
                    Text(requestsText("Remote · Keys not checked in person"))
                    Text(remoteMethod(remote))
                }
            }
            if let headline {
                Section {
                } header: {
                    let content = ResultPresentation.content(
                        of: headline,
                        locale: locale,
                        terms: terms
                    )
                    Label {
                        Text(content.label)
                            .font(.headline)
                    } icon: {
                        Image(systemName: content.symbolName)
                            .accessibilityHidden(true)
                    }
                    .foregroundStyle(Color(uiColor: .label))
                    .textCase(nil)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("result.headline")
                }
            }
            if let summary = ResultPresentation.decisionSummary(for: outcome) {
                Text(ResultPresentation.content(of: summary, locale: locale, terms: terms).label)
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("result.decision")
            }
            if outcome.decision == .decline {
                Text(declinedAdvice)
                    .accessibilityIdentifier("result.declinedAdvice")
            }
            requestSection
            if let terms { TermsSection(terms: terms) }
            factList
        }
        .navigationTitle(Text(requestsText("Result")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbarVisibility(.hidden, for: .tabBar)
        .onAppear { appeared = true }
        .sensoryFeedback(trigger: appeared) { _, isShown in
            guard isShown else { return nil }
            return ResultPresentation.sensoryFeedback(
                for: outcome,
                enabled: hapticFeedbackEnabled
            )
        }
    }
}
