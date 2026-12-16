// SPDX-License-Identifier: MPL-2.0

public import CoreGraphics

/// Layout limits that the screens share.
public enum PactLayout {
    /// The smallest width of a split view with a sidebar and a detail side by side. A sidebar
    /// is 300 to 360 pt wide and a detail needs about 340 pt. In a narrower window with a regular
    /// size class, `NavigationSplitView` shows the sidebar as an overlay above a dimmed detail.
    /// An example is an iPhone app in a window on iPad. A screen uses its compact stack there.
    public static let splitMinimumWidth: CGFloat = 700
}
