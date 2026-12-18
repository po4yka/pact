// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

extension EnvironmentValues {
    /// The vault preference "Haptic feedback" (docs/DESIGN.md §2.5). When it
    /// is false, no screen plays a haptic. The root view of the application
    /// sets it from the vault. The vault keeps the preference in memory only,
    /// so the preference turns feedback off until the application restarts.
    @Entry public var hapticFeedbackEnabled = true
}
