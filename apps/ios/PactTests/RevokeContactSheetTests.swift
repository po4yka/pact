// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import PactCoreFFI
@testable import PactRequests

/// The confirmations that block or remove a device show the name of the device, so the privacy cover must
/// hide it (docs/DESIGN.md §9.1). The tests compare the pictures of the sheet for two contacts.
/// They run inside the application, because a window needs a window scene.
@MainActor
@Suite(.serialized) struct RevokeContactSheetTests {
    @Test func theSheetShowsWhichDeviceTheActionRevokes() async throws {
        #expect(
            try await picture(of: "First phone", capture: .inactive)
                != picture(of: "Second phone", capture: .inactive)
        )
    }

    @Test func theCoverHidesTheDeviceWhileTheScreenIsCaptured() async throws {
        #expect(
            try await picture(of: "First phone", capture: .active)
                == picture(of: "Second phone", capture: .active)
        )
    }

    @Test(arguments: [UISceneCaptureState.inactive, .active])
    func theRemovalNamesTheDeviceOnlyWithoutACapture(_ capture: UISceneCaptureState) async throws {
        let first = try await picture(of: "First phone", capture: capture, removal: true)
        let second = try await picture(of: "Second phone", capture: capture, removal: true)
        #expect((first == second) == (capture == .active))
    }

    /// Returns the picture of the sheet after it stopped changing.
    private func picture(of name: String, capture: UISceneCaptureState, removal: Bool = false)
        async throws -> Data
    {
        let scene = try #require(
            UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }.first
        )
        let contact = SavedContact(id: Data([1]), name: name, fingerprint: "0000 0001")
        let device = SavedDevice(
            id: contact.id,
            name: name,
            fingerprint: contact.fingerprint,
            blocked: true,
            removal: .allowed
        )
        let window = UIWindow(windowScene: scene)
        window.traitOverrides.sceneCaptureState = capture
        window.rootViewController = UIHostingController(
            rootView: Group {
                if removal {
                    RemoveDeviceSheet(device: device) {}
                } else {
                    RevokeContactSheet(contact: contact) {}
                }
            }
            .environment(\.scenePhase, .active)
        )
        window.isHidden = false
        defer {
            window.isHidden = true
            window.rootViewController = nil
        }

        var last = Data()
        var same = 0
        for _ in 0..<100 where same < 5 {
            try await Task.sleep(for: .milliseconds(50))
            let next = try #require(render(window).pngData())
            same = next == last ? same + 1 : 0
            last = next
        }
        #expect(same == 5, "The sheet did not stop changing")
        return last
    }

    private func render(_ window: UIWindow) -> UIImage {
        UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
    }
}
