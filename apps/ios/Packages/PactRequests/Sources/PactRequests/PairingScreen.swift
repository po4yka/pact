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
    /// Hide scan instructions while the scanner shows its recovery steps.
    public var onScannerUnavailable: ((Bool) -> Void)? = nil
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
    /// True from "Add contact" until the core returns. The dismissal of the
    /// sheet in this time is not a cancel.
    @State private var adding = false
    @State private var stopping = false

    /// The device name of the other phone, from the second code.
    private var deviceName: String {
        if case .confirm(let code) = model.step { return code.deviceName }
        return ""
    }

    var body: some View {
        NavigationStack {
            content
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { toolbar }
                .interactiveDismissDisabled()
        }
        .alert(Text(requestsText("Stop this pairing?")), isPresented: $stopping) {
            Button(requestsText("Stop pairing"), role: .destructive) { model.close() }
            Button(requestsText("Continue pairing"), role: .cancel) {}
        } message: {
            Text(requestsText("You and your contact must then start again with a new code."))
        }
        .onChange(of: model.step) {
            stopping = false
            titleFocused = true
        }
        .keepsScreenOn(model.inProgress)
        .sheet(isPresented: confirming) {
            ConfirmationSheet(
                title: requestsText("Add this contact?"),
                message: requestsText(
                    "You add the device “\(deviceName)” as a contact. You can send each other contact checks, payment requests and action proposals. Each answer needs a confirmation on the phone that answers. Add it only if you compared both codes with this person in front of you."
                ),
                action: requestsText("Add contact"),
                destructive: false,
                identifier: "pairing.confirm"
            ) {
                adding = true
                Task {
                    await model.add()
                    adding = false
                }
            }
            .privacyCover()
        }
    }

    /// Shown while the step is the decision. "Cancel" and a swipe down set
    /// it to false, which returns to the second comparison.
    private var confirming: Binding<Bool> {
        Binding(
            get: {
                if case .confirm = model.step { return !adding }
                return false
            },
            set: { presented in
                if !presented, !adding { model.cancelConfirm() }
            }
        )
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        if case .scan = model.step {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    model.showCode()
                } label: {
                    Text(requestsText("Show my code"))
                }
                .disabled(model.busy)
                .accessibilityIdentifier("pairing.scan.showCode")
            }
        }
        ToolbarItem(placement: .cancellationAction) {
            if model.step != .waiting {
                Button {
                    if model.inProgress { stopping = true } else { model.close() }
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
                        "Meet in person. Each phone shows and scans a QR code. Then compare two codes. Each code has 16 rows of 8 characters. If you turn off the device passcode, even for a short time, your saved contacts and keys are lost and cannot be recovered."
                    )
                )
            } actions: {
                if let deviceName = model.deviceName {
                    PairingCard { DeviceNameField(draft: deviceName) }
                        .disabled(model.busy)
                }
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
                        "This phone saved the contact. Wait until the other phone also adds you, then tap Done. If the pairing stops on the other phone, it cannot open your requests. Tap Done, block this contact, tap “Remove from this phone” under “Blocked devices”, then pair again."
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
                paragraph(stopText(reason), identifier: "pairing.stopped.text")
            } actions: {
                if reason == .outcomeUnknown {
                    primary(requestsText("Done"), identifier: "pairing.stopped.done") {
                        model.close()
                    }
                } else {
                    primary(requestsText("Start again"), identifier: "pairing.stopped.again") {
                        model.startAgain()
                    }
                }
            }
        }
    }

    private func showStep(exchange: Int, scanned: Bool) -> some View {
        GeometryReader { proxy in
            if #available(iOS 27.1, *),
                let fold = proxy.reservedRegions(kind: .division).first?.frame,
                fold.height > fold.width, fold.minX >= 320, proxy.size.width - fold.maxX >= 280
            {
                HStack(spacing: fold.width) {
                    PairingLiveCode(model: model)
                        .padding(.horizontal, 16)
                        .frame(width: fold.minX)
                    ScrollView {
                        showInstructions(exchange: exchange, scanned: scanned)
                            .padding(20)
                    }
                    .frame(width: proxy.size.width - fold.maxX)
                }
                .frame(maxHeight: .infinity)
            } else {
                ScrollView {
                    VStack(spacing: 12) {
                        showHeading(exchange: exchange)
                        PairingLiveCode(model: model)
                        scanAction(scanned)
                    }
                    .padding(16)
                }
            }
        }
        .background(Color(uiColor: .systemGroupedBackground))
    }

    private func showInstructions(exchange: Int, scanned: Bool) -> some View {
        VStack(spacing: 20) {
            showHeading(exchange: exchange)
            scanAction(scanned)
        }
    }

    private func showHeading(exchange: Int) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                SplitDisc(stage: 0)
                    .frame(width: 36, height: 36)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    heading(requestsText("Show this code"))
                    Text(requestsText("Compare code \(exchange) of \(PairingModel.exchanges)"))
                        .font(.subheadline)
                }
            }
            paragraph(
                requestsText(
                    "Let the other phone scan this code from your screen. Do not send a photo of it."
                )
            )
        }
    }

    @ViewBuilder
    private func scanAction(_ scanned: Bool) -> some View {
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

    private func page<Header: View, Actions: View>(
        @ViewBuilder text: () -> Header,
        @ViewBuilder actions: () -> Actions
    ) -> some View {
        PairingPage {
            PairingCard { text() }
            actions()
        }
    }

    private func heading(_ text: LocalizedStringResource) -> some View {
        Text(text)
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
            .accessibilityFocused($titleFocused)
            .accessibilityIdentifier("pairing.title")
    }

    private func paragraph(
        _ text: LocalizedStringResource,
        identifier: String = "pairing.text"
    ) -> some View {
        Text(text)
            .font(.body)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(Color(uiColor: .label))
            .accessibilityIdentifier(identifier)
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
        case .outcomeUnknown: requestsText("Result unknown. Unlock and check the saved state.")
        case .mismatch:
            requestsText(
                "The codes are different. Nothing was saved on this phone. Stop on the other phone too. Start again when you are together, and scan the code directly from the other phone."
            )
        case .code:
            requestsText(
                "This code cannot be used. Nothing was saved on this phone. Start again on both phones and scan the code on the other phone."
            )
        case .failure:
            requestsText(
                "Pact could not finish the pairing. Nothing was saved on this phone. Start again on both phones."
            )
        }
    }
}

/// The QR code of the show step. Only this view reads the part that
/// changes four times a second, so the rest of the page does not change
/// while the code moves.
struct PairingLiveCode: View {
    let model: PairingModel

    var body: some View {
        if let part = model.part {
            PairingQrImage(part: part).changingCodeHint()
        }
    }
}

/// A page of the pairing: a scroll view on the grouped background. The
/// large buttons are not rows of a list, because the accessibility audit
/// reports partial Dynamic Type for such a button in a list row (the same
/// layout as ``DecisionFailureView``). The cards and the buttons have the
/// edges of the cards of an inset-grouped `List`, as on the inbox and in
/// the decision sheet.
struct PairingPage<Content: View>: View {
    @ViewBuilder let content: Content

    @Environment(\.horizontalSizeClass) private var sizeClass

    /// The horizontal margin of the sections of an inset-grouped `List`:
    /// the system layout margin, 16 pt in a compact width and 20 pt in a
    /// regular width.
    static func margin(_ sizeClass: UserInterfaceSizeClass?) -> CGFloat {
        sizeClass == .regular ? 20 : 16
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                content
            }
            .padding(.horizontal, Self.margin(sizeClass))
            .padding(.vertical, 24)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(Color(uiColor: .systemGroupedBackground))
    }
}

/// A card with the edges of an inset-grouped section.
struct PairingCard<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            content
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            Color(uiColor: .secondarySystemGroupedBackground),
            in: .rect(cornerRadius: 26)
        )
    }
}

/// A large button of the pairing. In a list it is a row with no background.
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
