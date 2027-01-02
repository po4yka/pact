// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The state of one fingerprint sheet. The presenting view owns it: the system builds the content
/// of a sheet again when the user opens an iPhone Duo, and that drops the `@State` of the sheet.
@Observable
final class OpenFingerprint: Identifiable {
    /// Nil for the fingerprint of this phone.
    let contact: SavedContact?
    let fingerprint: String
    /// The number of the row where the user reads. It is only a memory aid.
    var marked: Int?
    /// The last code that the user pasted. It never changes the contact.
    private(set) var pasted: PastedFingerprint?
    var showsComparison = false

    init(_ contact: SavedContact) {
        self.contact = contact
        fingerprint = contact.fingerprint
    }

    init(thisPhone fingerprint: String) {
        contact = nil
        self.fingerprint = fingerprint
    }

    func mark(_ row: Int) { marked = marked == row ? nil : row }

    /// The sheet of this phone has no comparison: the user cannot get this code from a contact.
    var canCompare: Bool { contact != nil }

    func compare(_ text: String?, copiedFromPact: Bool) {
        guard canCompare else { return }
        let result = PastedFingerprint(text, saved: fingerprint, copiedFromPact: copiedFromPact)
        pasted = result
        if let problem = result.problem {
            AccessibilityNotification.Announcement(String(localized: problem)).post()
        } else if case .compared(let comparison) = result {
            showsComparison = true
            let status = comparison.status
            let message = [status.label, status.detail].compactMap(\.self)
                .map { String(localized: $0) }.joined(separator: ". ")
            Task {
                try? await Task.sleep(for: NewContact.announcementDelay)
                guard pasted == result else { return }
                AccessibilityNotification.Announcement(message).post()
            }
        }
    }
}

/// The full fingerprint of one device in numbered rows of 16 large characters. The user can copy
/// a row, all characters, or a selected part.
struct FingerprintSheet: View {
    @Bindable var open: OpenFingerprint
    @State private var place = ReadingPlace()
    let close: () -> Void
    /// The last copy: a row number, or 0 for all characters.
    @State private var copied: Int?
    @State private var copies = 0

    var body: some View {
        NavigationStack { content }.privacyCover()
    }

    /// The content below the cover.
    var content: some View {
        List {
            Section {
                FingerprintOwner(contact: open.contact).readingRow(.start, in: place)
            }
            Section {
                ForEach(Array(rows.enumerated()), id: \.offset) { index, code in
                    row(index + 1, code: code)
                        .readingRow(.code(index), in: place)
                }
            } footer: {
                Text(
                    requestsText(
                        "Tap a row number to mark your place. A mark does not verify the row. Touch and hold the code to select a part."
                    )
                )
                .foregroundStyle(Color(uiColor: .label))
            }
            Section {
                Button {
                    copy(open.fingerprint, row: 0)
                } label: {
                    HStack {
                        copyIcon(done: copied == 0)
                        Text(requestsText("Copy all 64 characters"))
                    }
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 44)
                }
                .accessibilityIdentifier("fingerprint.sheet.copyAll")
            } footer: {
                if let copied { Text(status(of: copied)).foregroundStyle(Color(uiColor: .label)) }
            }
            if open.canCompare {
                FingerprintPasteSection(open: open, title: requestsText("Compare a copied code"))
            }
        }
        .modifier(place)
        .readingPane()
        .tint(Color(uiColor: .label))
        .navigationTitle(Text(requestsText("Device fingerprint")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button(requestsText("Close")) { close() }
            }
        }
        .navigationDestination(isPresented: $open.showsComparison) {
            FingerprintComparisonScreen(open: open, close: close)
        }
        .task(id: copies) {
            guard copies > 0 else { return }
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            copied = nil
        }
    }

    private var rows: [String] { open.fingerprint.fingerprintRows }

    /// One line, or the code below the number and the button when it does not fit.
    private func row(_ number: Int, code: String) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 8) {
                markButton(number) { RowNumber(number: number, marked: open.marked == number) }
                codeText(number, code: code, groups: 4)
                Spacer(minLength: 0)
                copyButton(number, code: code)
            }
            stacked(number, code: code, groups: 4)
            stacked(number, code: code, groups: 2)
            stacked(number, code: code, groups: 1)
        }
        .buttonStyle(.borderless)
        .listRowBackground(
            open.marked == number ? Color(uiColor: .systemGray5) : nil
        )
    }

    private func stacked(_ number: Int, code: String, groups: Int) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                markButton(number) {
                    HStack {
                        Text(requestsText("Row \(number)")).font(.headline)
                        if open.marked == number { Image(systemName: "bookmark.fill") }
                    }
                }
                Spacer()
                copyButton(number, code: code)
            }
            codeText(number, code: code, groups: groups)
        }
    }

    private func markButton(_ number: Int, @ViewBuilder label: () -> some View) -> some View {
        Button {
            open.mark(number)
        } label: {
            label().frame(minWidth: 44, minHeight: 44, alignment: .leading).contentShape(.rect)
        }
        .accessibilityLabel(Text(requestsText("Mark row \(number)")))
        .accessibilityInputLabels([
            Text(requestsText("Row \(number)")), Text(requestsText("Mark row \(number)")),
        ])
        .accessibilityAddTraits(open.marked == number ? .isSelected : [])
        .accessibilityIdentifier("fingerprint.sheet.mark.\(number)")
    }

    private func codeText(_ number: Int, code: String, groups: Int) -> some View {
        FingerprintRowText(
            code: code,
            groups: groups,
            dimmed: open.marked != nil && open.marked != number
        )
        .accessibilityElement()
        .accessibilityLabel(Text(verbatim: code).speechSpellsOutCharacters())
        .accessibilityIdentifier("fingerprint.sheet.row.\(number)")
    }

    private func copyButton(_ number: Int, code: String) -> some View {
        Button {
            copy(code, row: number)
        } label: {
            copyIcon(done: copied == number)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(.rect)
        }
        .accessibilityLabel(Text(requestsText("Copy row \(number)")))
        .accessibilityIdentifier("fingerprint.sheet.copy.\(number)")
    }

    /// The hidden symbol keeps the width, so the confirmation does not move the text.
    private func copyIcon(done: Bool) -> some View {
        ZStack {
            Image(systemName: "checkmark").opacity(done ? 1 : 0)
            Image(systemName: "doc.on.doc").opacity(done ? 0 : 1)
        }
        .accessibilityHidden(true)
    }

    private func copy(_ code: String, row: Int) {
        FingerprintClip(code).write(to: .general)
        copied = row
        copies += 1
        AccessibilityNotification.Announcement(String(localized: status(of: row))).post()
    }

    private func status(of row: Int) -> LocalizedStringResource {
        row == 0 ? requestsText("Copied") : requestsText("Row \(row) copied.")
    }
}

/// The names of the device whose fingerprint is on the screen. Nil is this phone.
struct FingerprintOwner: View {
    let contact: SavedContact?

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            if let contact {
                if let alias = contact.localAlias {
                    Text(requestsText("Local name")).font(.subheadline)
                    Text(verbatim: alias).font(.headline).padding(.bottom, 8)
                }
                Text(requestsText("Device name (self-reported)")).font(.subheadline)
                Text(verbatim: contact.name)
                    .font(contact.localAlias == nil ? .headline : .body)
            } else {
                Text(requestsText("This phone")).font(.headline)
            }
        }
        .accessibilityElement(children: .combine)
        .listRowBackground(Color.clear)
    }
}

/// The number of a row of a code. A filled badge shows the mark without color.
struct RowNumber: View {
    let number: Int
    let marked: Bool
    @ScaledMetric(relativeTo: .subheadline) private var width = 28.0

    var body: some View {
        Text(number, format: .number.locale(.current.latinDigits))
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(Color(uiColor: marked ? .systemBackground : .label))
            .frame(width: width, height: width)
            .background(Color(uiColor: marked ? .label : .clear), in: .circle)
    }
}
