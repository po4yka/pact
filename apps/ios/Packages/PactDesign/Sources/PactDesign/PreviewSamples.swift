// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation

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
