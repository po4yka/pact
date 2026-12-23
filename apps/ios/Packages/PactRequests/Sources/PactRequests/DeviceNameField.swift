// SPDX-License-Identifier: MPL-2.0

import Foundation
import Observation
import PactDesign
import SwiftUI

/// Why the core does not accept a device name.
nonisolated enum DeviceNameIssue: Sendable, Equatable {
    /// The name has only white space.
    case blank
    /// The name is longer than the core keeps.
    case tooLong
    /// The name has a character that the core does not accept, for example an invisible one.
    case character

    var text: LocalizedStringResource {
        switch self {
        case .blank: requestsText("Enter a name.")
        case .tooLong: requestsText("This name is too long. Use a shorter name.")
        case .character:
            requestsText(
                "This name has a hidden or unsupported character. Delete it and type the name again."
            )
        }
    }
}

/// The name of this device, which the user can change before the first card of the device exists.
/// The core keeps the name in that card, in the encrypted journal, and each later offer has the
/// same card. This draft is only in memory.
///
/// The draft starts empty: with a prefilled "iPhone", contacts cannot tell two phones apart. The
/// system gives the name that the user chose only to an application with a special entitlement.
@Observable
final class DeviceNameDraft {
    /// The core cuts a longer name. The draft reports it instead, so that the user sees the change.
    static let maximumBytes = 64

    var text = ""
    /// The number of refused attempts to continue. The field takes the focus after each one.
    private(set) var refusals = 0

    @ObservationIgnored private let normalize: (String) -> String?

    /// Creates a draft. `normalize` is the rule of the core.
    init(normalize: @escaping (String) -> String?) {
        self.normalize = normalize
    }

    /// The name for the core, or the reason why the core does not accept the text.
    var checked: Result<String, DeviceNameRefusal> {
        let words = text.unicodeScalars.split(whereSeparator: \.properties.isWhitespace)
        guard !words.isEmpty else { return .failure(DeviceNameRefusal(issue: .blank)) }
        let length = words.reduce(words.count - 1) { $0 + String($1).utf8.count }
        guard length <= Self.maximumBytes else {
            return .failure(DeviceNameRefusal(issue: .tooLong))
        }
        let plain = words.map(String.init).joined(separator: " ")
        guard let name = normalize(text), name == plain else {
            return .failure(DeviceNameRefusal(issue: .character))
        }
        return .success(name)
    }

    var issue: DeviceNameIssue? {
        if case .failure(let refusal) = checked { return refusal.issue }
        return nil
    }

    /// The error on the screen. An empty field is an error only after an attempt to continue.
    var shownIssue: DeviceNameIssue? { issue == .blank && refusals == 0 ? nil : issue }

    /// The name for the core. `nil` moves the focus to the field.
    func submit() -> String? {
        if case .success(let name) = checked { return name }
        refusals += 1
        return nil
    }
}

/// The error of ``DeviceNameDraft/checked``.
nonisolated struct DeviceNameRefusal: Error, Equatable {
    let issue: DeviceNameIssue
}

extension View {
    /// Scrolls a list to its ``DeviceNameField`` when the core does not accept the name, because
    /// the button that sends the name can be on a different screen of the list at large text.
    func scrollsToRefusedDeviceName(_ draft: DeviceNameDraft) -> some View {
        ScrollViewReader { proxy in
            onChange(of: draft.refusals) { proxy.scrollTo(DeviceNameField.anchor, anchor: .top) }
        }
    }
}

/// The label, the field, the error and the explanation of the name of this device. It shows in a
/// sheet or a full-screen cover with the privacy cover (docs/DESIGN.md §9.1).
struct DeviceNameField: View {
    static let anchor = "deviceName"

    @Bindable var draft: DeviceNameDraft

    @FocusState private var focused: Bool
    @AccessibilityFocusState private var errorFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(requestsText("Name of this phone"))
                .font(.headline)
            TextField(text: $draft.text, prompt: Text(verbatim: "")) {
                Text(requestsText("Name of this phone"))
            }
            .sensitiveTextEntry()
            .focused($focused)
            .submitLabel(.done)
            .padding(.horizontal, 12)
            .frame(minHeight: 44)
            .background(Color(uiColor: .systemGroupedBackground), in: .rect(cornerRadius: 10))
            .accessibilityLabel(Text(requestsText("Name of this phone")))
            .accessibilityIdentifier("deviceName.field")
            if let issue = draft.shownIssue {
                Text(issue.text)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityFocused($errorFocused)
                    .accessibilityIdentifier("deviceName.error")
            }
            Text(
                requestsText(
                    "Enter a name that your contacts recognize, for example “Anna’s iPhone”. You cannot change it later."
                )
            )
            .font(.subheadline)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityIdentifier("deviceName.note")
        }
        .foregroundStyle(Color(uiColor: .label))
        .frame(maxWidth: .infinity, alignment: .leading)
        .id(Self.anchor)
        .onChange(of: draft.refusals) {
            focused = true
            errorFocused = true
        }
    }
}
