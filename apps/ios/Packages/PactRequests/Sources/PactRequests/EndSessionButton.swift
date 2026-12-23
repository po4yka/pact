// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// The manual end of the trial session below the inbox.
struct EndSessionButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(requestsText("End session"))
                .font(.body)
                .multilineTextAlignment(.center)
                .foregroundStyle(Color(uiColor: .label))
                .frame(maxWidth: .infinity, minHeight: 48)
                .padding(.vertical, 2)
                .background(Color(uiColor: .secondarySystemGroupedBackground), in: Capsule())
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("inbox.endSession")
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 20)
        .background(Color(uiColor: .systemGroupedBackground))
    }
}
