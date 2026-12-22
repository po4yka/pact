// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// The reason why the last operation of the unlocked directory failed.
struct DirectoryFailure: View {
    let text: LocalizedStringResource

    var body: some View {
        Text(text)
            .accessibilityIdentifier("directory.failure")
            .onChange(of: text, initial: true) { _, text in
                AccessibilityNotification.Announcement(String(localized: text)).post()
            }
    }
}
