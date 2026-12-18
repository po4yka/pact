// SPDX-License-Identifier: MPL-2.0

import PactDesign
public import SwiftUI

/// What the camera of the scan step needs.
public struct PairingScanRequest {
    /// The message that the scan reads.
    public let message: PairingMessage
    /// Gives one scanned text to the flow.
    public let onText: (String) -> Void
    /// Tells the flow whether the camera is not allowed.
    public let onCameraDenied: (Bool) -> Void
}

/// The camera of the scan step. The application gives it, because the
/// camera is a system service: VisionKit on a device, an in-process peer in
/// the UI tests. It shows the camera only, with no own overlay, blur or
/// dim (docs/DESIGN.md §5.4).
public struct PairingScanner {
    let make: (PairingScanRequest) -> AnyView

    /// Creates the slot.
    public init<Content: View>(@ViewBuilder _ make: @escaping (PairingScanRequest) -> Content) {
        self.make = { AnyView(make($0)) }
    }
}

/// The screens of the pairing flow (docs/DESIGN.md §5.4): the start, the
/// code of this phone, the scan, the two comparisons, the decision to add
/// the contact, the wait, and the stop. The texts are the same as in the
/// Android application.
struct PairingFlowView: View {
    let model: PairingModel
    let scanner: PairingScanner
    let onOpenSettings: () -> Void

    @AccessibilityFocusState private var titleFocused: Bool

    /// The trial path has no contact name.
    private var label: String { String(localized: requestsText("Paired device")) }

    var body: some View {
        NavigationStack {
            content
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { toolbar }
                .interactiveDismissDisabled()
        }
        .onChange(of: model.step) { titleFocused = true }
        .sheet(isPresented: confirming, onDismiss: { model.cancelConfirm() }) {
            ConfirmationSheet(
                title: requestsText("Add this contact?"),
                message: requestsText(
                    "You add the device \(label) as a contact. You can send it contact checks, and it can send them to you. Add it only if you compared both codes with this person in front of you."
                ),
                action: requestsText("Add contact"),
                destructive: false,
                identifier: "pairing.confirm"
            ) {
                Task { await model.add() }
            }
        }
    }

    private var confirming: Binding<Bool> {
        Binding(
            get: {
                if case .confirm = model.step { return true }
                return false
            },
            set: { _ in }
        )
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            if case .scan = model.step {
                Button {
                    model.showCode()
                } label: {
                    Text(requestsText("Show my code"))
                }
                .disabled(model.busy)
                .accessibilityIdentifier("pairing.scan.showCode")
            } else if model.step != .waiting {
                Button {
                    model.close()
                } label: {
                    Label {
                        Text(requestsText("Close pairing"))
                    } icon: {
                        Image(systemName: "xmark")
                    }
                    .labelStyle(.iconOnly)
                }
                .disabled(!model.canClose)
                .accessibilityIdentifier("pairing.close")
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch model.step {
        case .start:
            page {
                heading(requestsText("Pair with a contact"))
                paragraph(
                    requestsText(
                        "Meet the person. Both phones show a code and scan the code on the other phone, then you compare two codes."
                    )
                )
            } actions: {
                primary(requestsText("Start pairing"), identifier: "pairing.start") {
                    Task { await model.start() }
                }
            }
        case .show(let exchange, let scanned):
            showStep(exchange: exchange, scanned: scanned)
        case .scan(let exchange):
            PairingScanStep(
                model: model,
                exchange: exchange,
                scanner: scanner,
                onOpenSettings: onOpenSettings,
                titleFocused: $titleFocused
            )
        case .compare(let code), .confirm(let code):
            PairingCompareStep(model: model, code: code, titleFocused: $titleFocused)
        case .waiting:
            page {
                heading(requestsText("Waiting for completion"))
                paragraph(
                    requestsText(
                        "This phone saved the contact. Wait until the other phone also adds you, then tap Done."
                    )
                )
            } actions: {
                primary(requestsText("Done"), identifier: "pairing.waiting.done") {
                    model.done()
                }
            }
        case .stopped(let reason):
            page {
                heading(requestsText("Pairing stopped"))
                paragraph(stopText(reason))
                    .accessibilityIdentifier("pairing.stopped.text")
            } actions: {
                primary(requestsText("Start again"), identifier: "pairing.stopped.again") {
                    model.startAgain()
                }
            }
        }
    }

    private func showStep(exchange: Int, scanned: Bool) -> some View {
        page {
            heading(requestsText("Show this code"))
            paragraph(
                requestsText(
                    "Let the other phone scan this code from your screen. Do not send a photo of it."
                )
            )
        } actions: {
            if let part = model.part {
                PairingQrImage(part: part)
                    .frame(maxWidth: .infinity)
                    .listRowBackground(Color.clear)
                    .accessibilityIdentifier("pairing.code")
            }
            HStack(spacing: 16) {
                SplitDisc(stage: 0)
                    .frame(width: 44, height: 44)
                Text(
                    requestsText("Compare code \(exchange) of \(PairingModel.exchanges)")
                )
                .font(.headline)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .listRowBackground(Color.clear)
            .accessibilityElement(children: .combine)
            if scanned {
                primary(
                    requestsText("The other phone has scanned it"),
                    identifier: "pairing.show.done"
                ) { model.otherScanned() }
            } else {
                primary(requestsText("Scan the other code"), identifier: "pairing.show.scan") {
                    model.scan()
                }
            }
        }
    }

    private func page<Header: View, Actions: View>(
        @ViewBuilder text: () -> Header,
        @ViewBuilder actions: () -> Actions
    ) -> some View {
        List {
            Section {
                text()
            }
            Section {
                actions()
            }
        }
    }

    private func heading(_ text: LocalizedStringResource) -> some View {
        Text(text)
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
            .accessibilityFocused($titleFocused)
            .accessibilityIdentifier("pairing.title")
    }

    private func paragraph(_ text: LocalizedStringResource) -> some View {
        Text(text)
            .font(.body)
            .foregroundStyle(Color(uiColor: .label))
    }

    private func primary(
        _ title: LocalizedStringResource,
        identifier: String,
        action: @escaping () -> Void
    ) -> some View {
        PairingButton(title: title, prominent: true, identifier: identifier, action: action)
            .disabled(model.busy)
    }

    private func stopText(_ reason: PairingStopReason) -> LocalizedStringResource {
        switch reason {
        case .mismatch:
            requestsText(
                "The codes are different. Nothing was saved. Start again when you are together, and scan the code directly from the other phone."
            )
        case .code:
            requestsText(
                "This code cannot be used. Nothing was saved. Start again and scan the code on the other phone."
            )
        case .failure:
            requestsText("Pact could not finish the pairing. Nothing was saved. Start again.")
        }
    }
}

/// A large button of the pairing, as a row of a list with no background.
/// The labels use a bold 20 pt font, because white on the system blue
/// passes the contrast check only as large text.
struct PairingButton: View {
    let title: LocalizedStringResource
    let prominent: Bool
    let identifier: String
    let action: () -> Void

    var body: some View {
        Group {
            if prominent {
                Button(action: action) { label }
                    .buttonStyle(.borderedProminent)
            } else {
                Button(action: action) { label }
                    .buttonStyle(.bordered)
                    .tint(Color(uiColor: .label))
            }
        }
        .controlSize(.large)
        .listRowBackground(Color.clear)
        .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
        .listRowSeparator(.hidden)
        .accessibilityIdentifier(identifier)
    }

    private var label: some View {
        Text(title)
            .font(.title3.bold())
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
    }
}

/// The scan step: the camera fills the top of the screen, and the texts
/// and the progress are below it, not over it. "Show my code" in the
/// navigation bar goes back to the code of this phone.
struct PairingScanStep: View {
    let model: PairingModel
    let exchange: Int
    let scanner: PairingScanner
    let onOpenSettings: () -> Void
    let titleFocused: AccessibilityFocusState<Bool>.Binding

    var body: some View {
        if model.cameraDenied {
            List {
                Section {
                    title
                    Text(
                        requestsText(
                            "Pact needs the camera to scan the code. Allow camera access in Settings."
                        )
                    )
                    .accessibilityIdentifier("pairing.camera.denied")
                }
                Section {
                    PairingButton(
                        title: requestsText("Open settings"),
                        prominent: true,
                        identifier: "pairing.camera.settings",
                        action: onOpenSettings
                    )
                }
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
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        title
                        Text(
                            requestsText(
                                "Scan the code directly from the screen of the other phone, not from a photo or a forwarded image."
                            )
                        )
                        ScanProgress(
                            accepted: Set(0..<(model.progress?.read ?? 0)),
                            total: model.progress?.total
                        )
                        .accessibilityIdentifier("pairing.progress")
                        Text(requestsText("Keep the camera on the code."))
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

    /// The camera stays in the view also after a denial, hidden, so that it
    /// can see when the user allows the camera in Settings.
    private var request: PairingScanRequest {
        PairingScanRequest(
            message: exchange == 1 ? .offer : .introduction,
            onText: { text in Task { await model.scanned(text) } },
            onCameraDenied: { model.setCameraDenied($0) }
        )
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
/// verification. The left half of the disc shows the first code, the right
/// half the second.
struct PairingCompareStep: View {
    let model: PairingModel
    let code: PairingCode
    let titleFocused: AccessibilityFocusState<Bool>.Binding

    @State private var marks: Set<Int> = []

    var body: some View {
        List {
            Section {
                Text(requestsText("Compare code \(code.position) of \(code.total)"))
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityFocused(titleFocused)
                    .accessibilityIdentifier("pairing.title")
                Text(
                    requestsText(
                        "Compare each row with the same row on the other phone. All characters must match."
                    )
                )
                SplitDisc(stage: code.position)
                    .frame(width: 96, height: 96)
                    .frame(maxWidth: .infinity)
            }
            Section {
                ForEach(Array(code.groups.enumerated()), id: \.offset) { index, group in
                    row(index + 1, group: group)
                }
            }
            Section {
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
        .id(code.position)
    }

    private func row(_ number: Int, group: String) -> some View {
        let marked = marks.contains(number)
        return Button {
            if marked { marks.remove(number) } else { marks.insert(number) }
        } label: {
            HStack(spacing: 16) {
                Text(requestsText("Row \(number)"))
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(verbatim: group)
                    .font(.title3.monospaced())
                Image(systemName: marked ? "checkmark.circle.fill" : "circle")
                    .accessibilityHidden(true)
            }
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
