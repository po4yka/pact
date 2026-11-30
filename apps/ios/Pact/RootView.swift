// SPDX-License-Identifier: MPL-2.0

import PactAbout
import SwiftUI

/// The top-level navigation of the application. After a launch, the
/// application starts at this root: it stores no navigation path
/// (docs/PLATFORM-STACK.md §4.5).
struct RootView: View {
    var body: some View {
        AboutFlow()
    }
}
