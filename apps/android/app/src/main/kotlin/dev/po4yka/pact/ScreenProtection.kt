// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.view.Window
import android.view.WindowManager

/**
 * Applies the screen protection of docs/ARCHITECTURE.md §14.9 to the window.
 *
 * The application has one activity, and each of its screens shows sensitive data. For this reason
 * the protection is on the window, not on each screen.
 * - `FLAG_SECURE` keeps the window out of screenshots, screen recordings, the recent apps
 *   thumbnail, and non-secure displays.
 * - `setHideOverlayWindows(true)` hides the application overlay windows of other applications while
 *   this window is visible. System windows and the overlays of accessibility services stay visible.
 *   The call needs the `HIDE_OVERLAY_WINDOWS` permission of the manifest. Without the permission
 *   the call throws a [SecurityException], so a missing permission stops the activity and does not
 *   remove the protection without a sign.
 *
 * Accessibility services stay available: the user of assistive technologies also verifies the
 * amount and the addressee. A service that reads the node tree, such as TalkBack, works. A
 * screenshot that an accessibility service takes does not include the secure window.
 */
internal fun Window.applyScreenProtection() {
    addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    setHideOverlayWindows(true)
}
