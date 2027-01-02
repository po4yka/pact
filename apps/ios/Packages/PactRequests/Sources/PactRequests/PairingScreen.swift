// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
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
/// code of this phone, the scan, the confirmation, the added contact, and
/// the stop. The texts are the same as in the Android application.
struct PairingFlowView: View {
    let model: PairingModel
    let scanner: PairingScanner
    let onOpenSettings: () -> Void

    @AccessibilityFocusState private var titleFocused: Bool
    @State private var stopping = false

    var body: some View {
        NavigationStack {
            content
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { toolbar }
                .interactiveDismissDisabled()
        }
        .alert(Text(requestsText("Stop this pairing?")), isPresented: $stopping) {
            Button(requestsText("Stop pairing"), role: .destructive) {
                Task { await model.close() }
            }
            Button(requestsText("Continue pairing"), role: .cancel) {}
        } message: {
            Text(requestsText("You and your contact must then start again with a new code."))
        }
        .onChange(of: model.step) {
            stopping = false
            titleFocused = true
        }
        .keepsScreenOn(model.inProgress)
        .task { await model.resume() }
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
            if model.hasClose {
                Button {
                    if model.losesPairing {
                        stopping = true
                    } else {
                        Task { await model.close() }
                    }
                } label: {
                    Label {
                        Text(requestsText("Close pairing"))
                    } icon: {
                        Image(systemName: "xmark")
                    }
                    .labelStyle(.iconOnly)
                }
                .disabled(model.busy)
                .accessibilityIdentifier("pairing.close")
            }
        }
    }

    @ViewBuilder private var content: some View {
        switch model.step {
        case .start:
            startStep
        case .show(let progress):
            showStep(progress)
        case .scan(let code):
            PairingScanStep(
                model: model,
                code: code,
                scanner: scanner,
                onOpenSettings: onOpenSettings,
                titleFocused: $titleFocused
            )
        case .review(let progress):
            PairingReviewStep(model: model, progress: progress, titleFocused: $titleFocused)
        case .added(let progress):
            page {
                heading(requestsText("Contact added"))
                PairingPeerName(progress: progress)
            } actions: {
                primary(requestsText("Done"), identifier: "pairing.added.done") {
                    Task { await model.finish() }
                }
            }
        case .stopped(let reason):
            stoppedStep(reason)
        }
    }

    private var startStep: some View {
        page {
            heading(requestsText("Pair with a contact"))
            paragraph(
                requestsText(
                    "Meet in person. Your phones show five QR codes in turn. One of you shows the first code, and the other one scans it. If you turn off the device passcode, even for a short time, your saved contacts and keys are lost and cannot be recovered."
                )
            )
            paragraph(
                requestsText(
                    "Do not pair over a video call. Pact cannot tell if the code is on a phone near you or in a video call."
                )
            )
        } actions: {
            PairingNoticeText(notice: model.notice)
            if !model.person.contacts.isEmpty {
                PairingCard { PairingPersonField(person: model.person) }
                    .disabled(model.busy)
            }
            if let deviceName = model.deviceName {
                PairingCard { DeviceNameField(draft: deviceName) }
                    .disabled(model.busy)
            }
            Group {
                primary(requestsText("Show the first code"), identifier: "pairing.start") {
                    Task { await model.start() }
                }
                PairingButton(
                    title: requestsText("Scan the first code"),
                    prominent: false,
                    identifier: "pairing.join"
                ) { model.join() }
                .disabled(model.busy)
            }
            .disabled(model.person.choice == nil)
        }
    }

    private func stoppedStep(_ reason: PairingStopReason) -> some View {
        page {
            heading(requestsText("Pairing stopped"))
            paragraph(stopText(reason), identifier: "pairing.stopped.text")
        } actions: {
            if reason == .outcomeUnknown {
                primary(requestsText("Done"), identifier: "pairing.stopped.done") {
                    Task { await model.close() }
                }
            } else {
                primary(requestsText("Continue pairing"), identifier: "pairing.stopped.again") {
                    Task { await model.startAgain() }
                }
            }
        }
    }

    private func showStep(_ progress: PairingProgress) -> some View {
        GeometryReader { proxy in
            if let panels = PairingPanels(proxy) {
                panels.layout {
                    PairingLiveCode(model: model)
                        .padding(16)
                        .frame(width: panels.firstWidth, height: panels.firstHeight)
                    ScrollView {
                        VStack(spacing: 20) {
                            showHeading(progress)
                            showAction(progress)
                        }
                        .padding(20)
                    }
                    .frame(width: panels.secondWidth, height: panels.secondHeight)
                }
                .frame(maxHeight: .infinity)
            } else {
                ScrollView {
                    VStack(spacing: 12) {
                        showHeading(progress)
                        PairingLiveCode(model: model)
                        showAction(progress)
                    }
                    .padding(16)
                }
                .readingPane()
            }
        }
        .background(Color(uiColor: .systemGroupedBackground))
    }

    private func showHeading(_ progress: PairingProgress) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                SplitDisc(stage: 0)
                    .frame(width: 36, height: 36)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    heading(requestsText("Show this code"))
                    Text(
                        requestsText(
                            "Code \(progress.shownCode ?? 1) of \(PairingProgress.codes)"
                        )
                    )
                    .font(.subheadline)
                    .accessibilityIdentifier("pairing.show.count")
                }
            }
            PairingNoticeText(notice: model.notice)
            paragraph(
                requestsText(
                    "Let the other phone scan this code from your screen. Do not send a photo of it."
                )
            )
            if progress.stage == .complete {
                paragraph(
                    requestsText(
                        "This phone saved the contact. The other phone adds you only when it scans this last code. Tap the button only when the other phone shows that it added you."
                    ),
                    identifier: "pairing.last.text"
                )
            }
        }
    }

    @ViewBuilder
    private func showAction(_ progress: PairingProgress) -> some View {
        if progress.stage == .complete {
            primary(
                requestsText("The other phone has scanned it"),
                identifier: "pairing.show.done"
            ) { Task { await model.finish() } }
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
        case .failure:
            requestsText(
                "The pairing is paused. Unlock Pact and open the pairing again to continue from the same step."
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
        .readingPane()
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
