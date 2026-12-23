// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// The scan step: the camera fills the top of the screen, and the texts
/// and the progress are below it, not over it. The order of the texts is
/// the same as on Android: the title, the scan text, the keep text, then
/// the progress. "Show my code" in the navigation bar goes back to the
/// code of this phone.
struct PairingScanStep: View {
    let model: PairingModel
    let exchange: Int
    let scanner: PairingScanner
    let onOpenSettings: () -> Void
    let titleFocused: AccessibilityFocusState<Bool>.Binding

    @State private var scannerUnavailable = false

    var body: some View {
        if model.cameraDenied {
            PairingPage {
                PairingCard {
                    title
                    scanText
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Text(
                        requestsText(
                            "Pact needs the camera to scan the code. Allow camera access in Settings."
                        )
                    )
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityIdentifier("pairing.camera.denied")
                }
                PairingButton(
                    title: requestsText("Open settings"),
                    prominent: true,
                    identifier: "pairing.camera.settings",
                    action: onOpenSettings
                )
            }
            .background {
                scanner.make(request)
                    .frame(width: 0, height: 0)
                    .hidden()
            }
        } else {
            VStack(spacing: 0) {
                scanner.make(request)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .accessibilityIdentifier("pairing.camera")
                if !scannerUnavailable {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12) {
                            title
                            scanText
                            Text(requestsText("Keep the camera on the code."))
                            ScanProgress(
                                accepted: Set(0..<(model.progress?.read ?? 0)),
                                total: model.progress?.total
                            )
                            .accessibilityIdentifier("pairing.progress")
                        }
                        .font(.body)
                        .foregroundStyle(Color(uiColor: .label))
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding()
                    }
                    .frame(maxHeight: 280)
                    .fixedSize(horizontal: false, vertical: true)
                    .background(Color(uiColor: .systemBackground))
                }
            }
        }
    }

    /// The camera stays in the view also after a denial, hidden, so that it
    /// can see when the user allows the camera in Settings.
    private var request: PairingScanRequest {
        PairingScanRequest(
            message: exchange == 1 ? .offer : .introduction,
            onText: { text in Task { await model.scanned(text) } },
            onCameraDenied: { model.setCameraDenied($0) },
            onScannerUnavailable: { scannerUnavailable = $0 }
        )
    }

    /// The same text on the scan step and on the camera-denied step, as on
    /// Android.
    private var scanText: some View {
        Text(
            requestsText(
                "Scan the code directly from the screen of the other phone, not from a photo or a forwarded image. If both phones show the camera, tap “Show my code” on one of them."
            )
        )
        .accessibilityIdentifier("pairing.text")
    }

    private var title: some View {
        Text(requestsText("Scan the code on the other phone"))
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
            .accessibilityFocused(titleFocused)
            .accessibilityIdentifier("pairing.title")
    }
}

/// A comparison: the numbered rows of the code, which the two people read
/// in the same order on both phones. The user may mark a row while
/// comparing; the mark is only a memory aid and changes nothing in the
/// verification. The upper half of the seal marks the first code.
/// The lower half marks the second code.
struct PairingCompareStep: View {
    let model: PairingModel
    let code: PairingCode
    let titleFocused: AccessibilityFocusState<Bool>.Binding

    @State private var marks: Set<Int> = []
    @State private var place = ReadingPlace()

    var body: some View {
        PairingPage {
            comparisonInstructions
                .readingRow(.start, in: place)
            PairingCard {
                ForEach(Array(code.groups.enumerated()), id: \.offset) { index, group in
                    if index > 0 { Divider() }
                    row(index + 1, group: group)
                        .readingRow(.code(index + 1), in: place)
                }
            }
            Text(requestsText("Rows marked: \(marks.count) of \(code.groups.count)"))
                .accessibilityIdentifier("pairing.marked")
            Group {
                PairingButton(
                    title: requestsText("The codes match"),
                    prominent: true,
                    identifier: "pairing.compare.match"
                ) { Task { await model.codesMatch() } }
                PairingButton(
                    title: requestsText("The codes are different"),
                    prominent: false,
                    identifier: "pairing.compare.mismatch"
                ) { model.codesDiffer() }
            }
            .disabled(model.busy)
        }
        .modifier(place)
        .navigationTitle(Text(requestsText("Code \(code.position) of \(code.total)")))
        .id(code.position)
    }

    private var comparisonInstructions: some View {
        PairingCard {
            Text(requestsText("Compare code \(code.position) of \(code.total)"))
                .font(.title2.bold())
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused(titleFocused)
                .accessibilityIdentifier("pairing.title")
            Text(
                requestsText(
                    "Compare each row with the same row on the other phone. All characters must match."
                )
            )
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityIdentifier("pairing.compare.text")
            Text(requestsText("Tap a row to mark your place. A mark does not verify the row."))
                .font(.subheadline)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("pairing.compare.hint")
            SplitDisc(stage: code.position)
                .frame(width: 96, height: 96)
                .frame(maxWidth: .infinity)
        }
    }

    private func row(_ number: Int, group: String) -> some View {
        let marked = marks.contains(number)
        return Button {
            if marked { marks.remove(number) } else { marks.insert(number) }
        } label: {
            PairingRowLabel(number: number, group: group, marked: marked)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .foregroundStyle(Color(uiColor: .label))
        .accessibilityLabel(Text(requestsText("Row \(number)")))
        .accessibilityValue(Text(verbatim: group.map(String.init).joined(separator: " ")))
        .accessibilityAddTraits(marked ? .isSelected : [])
        .accessibilityIdentifier("pairing.row.\(number)")
    }
}

/// The label of one row of a comparison: the row number, the group, and the
/// mark. At an accessibility text size the number and the mark are on the
/// first line, and the group has a line of its own with the full width of
/// the card. A group never wraps: a wrap splits it and can add a hyphen that
/// is not part of the code. If a group is too wide for its line, the text
/// becomes smaller; it does not become shorter.
struct PairingRowLabel: View {
    let number: Int
    let group: String
    let marked: Bool

    /// The font of a group. All characters have the same width, so each
    /// group of the same length has the same width.
    static let groupFont = Font.title3.monospaced()

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 16) {
                    numberText
                    mark
                }
                groupText
            }
        } else {
            HStack(spacing: 16) {
                numberText
                groupText
                mark
            }
        }
    }

    private var numberText: some View {
        Text(requestsText("Row \(number)"))
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var groupText: some View {
        Text(verbatim: group.inValueOrder())
            .font(Self.groupFont)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
    }

    private var mark: some View {
        Image(systemName: marked ? "checkmark.circle.fill" : "circle")
            .accessibilityHidden(true)
    }
}
