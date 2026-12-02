// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation

    /// The candidate table of the trust states in docs/DESIGN.md §3.2, for
    /// the previews and the tests only.
    ///
    /// This is not a mapping of the trust states of the Rust core: no Rust
    /// model of the trust states exists yet. The labels and the symbols are
    /// candidates (docs/DESIGN.md §10.1, row "Trust state labels and
    /// symbols"). Only a debug build compiles this type.
    nonisolated enum CandidateTrustState: Sendable, CaseIterable {
        case verified
        case unverified
        case changePending
        case stale
        case suspended
        case revoked
        case recoveryPending

        /// The row of the candidate table.
        var content: StatusContent {
            switch self {
            case .verified:
                StatusContent(
                    role: .verified,
                    symbolName: "checkmark.seal.fill",
                    label: "Verified in person"
                )
            case .unverified:
                StatusContent(
                    role: .attention,
                    symbolName: "questionmark.circle",
                    label: "Not verified"
                )
            case .changePending:
                StatusContent(
                    role: .attention,
                    symbolName: "arrow.triangle.2.circlepath",
                    label: "Change of keys proposed"
                )
            case .stale:
                StatusContent(
                    role: .attention,
                    symbolName: "clock.arrow.circlepath",
                    label: "Data may be out of date"
                )
            case .suspended:
                StatusContent(
                    role: .attention,
                    symbolName: "pause.circle",
                    label: "Paused on this device"
                )
            case .revoked:
                StatusContent(role: .rejected, symbolName: "xmark.octagon.fill", label: "Revoked")
            case .recoveryPending:
                StatusContent(
                    role: .attention,
                    symbolName: "arrow.triangle.2.circlepath",
                    label: "New keys in verification"
                )
            }
        }
    }

    /// Sample facts of a result in the order of docs/ARCHITECTURE.md §16.5,
    /// for the previews and the tests only. The text is the example text of
    /// that section. The last fact is not verified, so it uses `attention`.
    nonisolated let sampleResultFacts: [StatusContent] = [
        StatusContent(
            role: .verified,
            symbolName: "person.crop.circle.badge.checkmark",
            label: "The keys were verified in person"
        ),
        StatusContent(
            role: .verified,
            symbolName: "iphone.gen3",
            label: "The response is from Boris's permitted device"
        ),
        StatusContent(
            role: .verified,
            symbolName: "doc.text",
            label: "The request with these payment details is confirmed"
        ),
        StatusContent(
            role: .verified,
            symbolName: "clock",
            label: "The response is to your current request"
        ),
        StatusContent(
            role: .attention,
            symbolName: "exclamationmark.triangle",
            label: "A fresh check is necessary",
            detail: "Pact could not get the current key data of this contact."
        ),
    ]
#endif
