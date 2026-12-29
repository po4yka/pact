// SPDX-License-Identifier: MPL-2.0

import PactHandover
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// The share extension (ADR-056). It gives one capsule to Pact and opens none:
/// this process has no key, no vault and no Rust core.
final class ShareViewController: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad()
        let host = UIHostingController(
            rootView: ShareView(save: { [weak self] in await self?.save() ?? .failed }) {
                [weak self] in self?.extensionContext?.completeRequest(returningItems: nil)
            }
        )
        addChild(host)
        host.view.frame = view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host.view)
        host.didMove(toParent: self)
    }

    private func save() async -> ShareView.Outcome {
        var texts: [String] = []
        var unread = false
        for case let item as NSExtensionItem in extensionContext?.inputItems ?? [] {
            let providers = item.attachments ?? []
            for provider in providers
            where provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
                let text = await Self.text(of: provider)
                if let text, !texts.contains(text) { texts.append(text) }
                unread = unread || text == nil
            }
        }
        guard let file = SharedCapsule.file,
            let saved = try? SharedCapsule.save(texts.joined(separator: "\n"), to: file)
        else { return .failed }
        if saved { return .saved }
        return unread ? .failed : .noMessage
    }

    /// Some apps, for example Safari, give an archived text. `loadObject` cannot read it, and
    /// `loadDataRepresentation` gives the bytes of the archive.
    @diagnose(DeprecatedDeclaration, as: ignored, reason: "The new call fails with Safari")
    private static func text(of provider: NSItemProvider) async -> String? {
        await withCheckedContinuation { continuation in
            provider.loadItem(forTypeIdentifier: UTType.plainText.identifier) { item, _ in
                let text = item as? String
                continuation.resume(
                    returning: text ?? (item as? Data).flatMap { String(data: $0, encoding: .utf8) }
                )
            }
        }
    }
}

struct ShareView: View {
    enum Outcome {
        case saved, noMessage, failed
    }

    let save: () async -> Outcome
    let close: () -> Void
    @State private var outcome: Outcome?

    var body: some View {
        NavigationStack {
            Group {
                switch outcome {
                case nil: ProgressView()
                case .saved:
                    ContentUnavailableView(
                        "Open Pact",
                        systemImage: "tray.and.arrow.down",
                        description: Text(
                            "The message is waiting in Pact. Its sender is not verified yet."
                        )
                    )
                case .noMessage:
                    ContentUnavailableView(
                        "This text has no complete Pact message.",
                        systemImage: "text.badge.xmark"
                    )
                case .failed:
                    ContentUnavailableView(
                        "Copy the message and paste it in Pact.",
                        systemImage: "doc.on.clipboard"
                    )
                }
            }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done", action: close).accessibilityIdentifier("share.done")
                }
            }
        }
        .task { outcome = await save() }
    }
}
