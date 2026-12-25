// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import PactRequests

@MainActor struct FingerprintClipTests {
    private let core = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"

    @Test func theClipHasAllCharactersWithoutSpacesAndStaysOnThisDevice() {
        let clip = FingerprintClip(core)
        #expect(clip.options[.localOnly] as? Bool == true)
        #expect(clip.options.count == 1)
        let pasteboard = UIPasteboard.withUniqueName()
        defer { UIPasteboard.remove(withName: pasteboard.name) }
        clip.write(to: pasteboard)
        #expect(
            pasteboard.string
                == "2abb36f176f54a939dff487d7f9d6ac152d0a354a0cad8848b696dce99ee1186"
        )
    }

    @Test(arguments: SnapshotVariant.all)
    func theFingerprintInAListAndOnAScreenOfOneContact(variant: SnapshotVariant) {
        let list = List {
            DeviceIdentity(name: "iPhone of Boris", fingerprint: core, large: false, copies: true)
            DeviceIdentity(name: "iPhone of Boris", fingerprint: core, copies: true)
            DeviceIdentity(name: "iPhone of Boris", fingerprint: core)
        }
        assertScreen(list, variant, named: "fingerprint")
    }
}
