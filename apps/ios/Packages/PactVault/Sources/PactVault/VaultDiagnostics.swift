// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
public import SwiftUI

/// Only compiled profile identifiers and version numbers enter the export.
struct BuildReport {
    let trial: Bool
    let info: CoreInfo
    let version: String
    let build: String

    private func number(_ value: String) -> String {
        guard !value.isEmpty, value.utf8.count <= 32,
            value.utf8.allSatisfy({ $0 == 46 || (48...57).contains($0) })
        else { return "?" }
        return value
    }

    var text: String {
        let names = ["Pact-Sign-1", "Pact-Seal-2", "Pact-Vault-1"]
        var lines = [
            "Pact iOS \(number(version)) (\(number(build)))",
            "Core \(number(info.coreVersion))",
            trial ? "Mode: trial" : "Mode: local",
            "Public exchange: off",
            "Supported vault formats: 2, 3",
        ]
        for profile in info.profiles where names.contains(profile.id.rawValue) {
            let status = profile.status == .candidate ? "candidate" : "implemented candidate"
            lines.append("\(profile.id.rawValue): \(status)")
        }
        return lines.joined(separator: "\n")
    }
}

/// A prompt-free view. It never opens the vault or reads a contact.
public struct VaultDiagnostics: View {
    private let trial: Bool
    @Environment(\.pactCore) private var core
    @Environment(\.scenePhase) private var phase
    @State private var readiness: VaultReadiness?
    @State private var report: BuildReport?
    @State private var failed = false

    /// The app chooses the mode at launch.
    public init(trial: Bool) { self.trial = trial }

    /// Inspect the exact text before sharing it.
    public var body: some View {
        List {
            Section {
                Text(
                    vaultText(
                        "Exchange is off in the release version. The protocol profiles still need approval."
                    )
                )
                Text(
                    vaultText(
                        "To see the vault format, unlock the vault and open Local journal. Preparing the journal upgrades a vault in an earlier format."
                    )
                )
            }
            if let readiness {
                Section {
                    Text(readiness.authenticationGuidance)
                    Text(readiness.signingGuidance)
                } header: {
                    Text(vaultText("Device checks"))
                }
            }
            buildSection
        }
        .navigationTitle(Text(vaultText("Diagnostics")))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: phase) {
            readiness = nil
            guard phase == .active else { return }
            let check = await VaultReadiness.check()
            guard !Task.isCancelled else { return }
            readiness = check
            failed = false
            do {
                let info = try await core.coreInfo()
                guard !Task.isCancelled else { return }
                let bundle = Bundle.main
                report = BuildReport(
                    trial: trial,
                    info: info,
                    version: bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString")
                        as? String ?? "",
                    build: bundle.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""
                )
            } catch {
                guard !Task.isCancelled else { return }
                report = nil
                failed = true
            }
        }
    }

    private var buildSection: some View {
        Section {
            if let report {
                Text(verbatim: report.text).font(.callout.monospaced())
                ShareLink(item: report.text) {
                    Label {
                        Text(vaultText("Share build report"))
                    } icon: {
                        Image(systemName: "square.and.arrow.up")
                    }
                }
                .accessibilityIdentifier("settings.report")
            } else if failed {
                Text(vaultText("Pact could not read the core version."))
            } else {
                ProgressView()
            }
        } header: {
            Text(vaultText("Build report"))
        } footer: {
            Text(
                vaultText(
                    "Only the text in this section is shared. Device checks stay on this phone."
                )
            )
        }
    }
}
