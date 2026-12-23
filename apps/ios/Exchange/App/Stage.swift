// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import Observation
import SwiftUI
import UIKit

#if !DEBUG
    #error("The exchange test must only run in a development build.")
#endif

@main
struct StageApp: App {
    @UIApplicationDelegateAdaptor(Delegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            StageView(model: delegate.model)
                .privacyCover()
                .environment(\.locale, Locale.autoupdatingCurrent.latinDigits)
        }
    }
}

final class Delegate: NSObject, UIApplicationDelegate {
    let model = StageModel()

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(endTest),
            name: UIScene.didEnterBackgroundNotification,
            object: nil
        )
        return true
    }

    @objc private func endTest() {
        model.end()
    }

    func applicationProtectedDataWillBecomeUnavailable(_ application: UIApplication) {
        model.end()
    }
}

@Observable
final class StageModel {
    private(set) var step = Step.idle
    private(set) var problem: String?
    private(set) var busy = false
    private(set) var progress: String?
    private(set) var generation = UUID()
    @ObservationIgnored private var session = Session()
    @ObservationIgnored private var task: Task<Void, Never>?

    func end() {
        session.invalidate()
        task?.cancel()
        task = nil
        session = Session()
        generation = UUID()
        busy = false
        progress = nil
        problem = nil
        step = .idle
    }

    var comparisonPhase: ComparisonPhase? {
        step.comparisonPhase(busy: busy, hasProblem: problem != nil)
    }

    func showCurrentCode(generation expected: UUID) {
        guard generation == expected, comparisonPhase == .paused else { return }
        problem = nil
        generation = UUID()
    }

    func didCopyProof(generation expected: UUID) {
        guard !busy, generation == expected, case .proof(let expiry) = step else { return }
        step = expiry.map { .waiting($0, updated: true) } ?? .paired
        generation = UUID()
    }

    func run(_ action: Action, generation expected: UUID) {
        guard !busy, expected == generation else { return }
        problem = nil
        progress = nil
        busy = true
        task = Task { [self, session] in
            do {
                let next = try await session.run(action) { [weak self] text in
                    Task { @MainActor in
                        guard let self, self.generation == expected, self.busy else { return }
                        self.progress = text
                    }
                }
                guard !Task.isCancelled, generation == expected else { return }
                progress = nil
                if case .admissionCancel = action {
                    end()
                    return
                }
                step = next
                generation = UUID()
                busy = false
                task = nil
            } catch is MissingInput {
                guard generation == expected else { return }
                generation = UUID()
                progress = nil
                problem = String(
                    localized: "Copy the required file to this device by USB, then try again."
                )
                busy = false
                task = nil
            } catch {
                guard generation == expected else { return }
                let expired = step.expired && (error as? ExchangeError) == .Stale
                end()
                if expired {
                    problem = String(localized: "The deadline has passed.")
                } else if action.isAdmission {
                    problem = Session.admissionExplanation(for: error)
                } else {
                    problem = Session.explanation(for: error)
                }
            }
        }
    }
}
