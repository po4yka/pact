// SPDX-License-Identifier: MPL-2.0

import SwiftUI

extension View {
    /// Stops the automatic screen lock while `active`: the lock ends the session, and the user
    /// reads or copies from this screen for longer than the lock delay without a touch.
    func keepsScreenOn(_ active: Bool) -> some View {
        onChange(of: active, initial: true) { _, active in
            UIApplication.shared.isIdleTimerDisabled = active
        }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }
}
