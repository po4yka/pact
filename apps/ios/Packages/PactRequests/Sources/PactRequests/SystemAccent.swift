// SPDX-License-Identifier: MPL-2.0

import SwiftUI

extension View {
    /// The system accent on a filled control in a list with the label tint, and on a screen that a
    /// row of such a list opens. That screen gets the tint of the list from its environment, and
    /// white text on a button in the label color is not legible in the dark appearance.
    func systemAccent() -> some View { tint(Color(uiColor: .systemBlue)) }
}
