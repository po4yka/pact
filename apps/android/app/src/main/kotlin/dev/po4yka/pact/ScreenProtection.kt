// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.view.View
import android.view.Window
import android.view.WindowManager
import dev.po4yka.pact.core.designsystem.disableTextClassifier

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
 * - `filterTouchesWhenObscured` on the decor view drops a touch that arrives while a window of a
 *   different application covers this window, also a window that the call above does not hide.
 * - `ACCESSIBILITY_DATA_SENSITIVE_YES` on the decor view makes each view of the window sensitive,
 *   unless the view sets a value of its own. The system then permits interactions with these views
 *   only from an accessibility service that declares `isAccessibilityTool`.
 *
 * Accessibility tools stay available: the user of assistive technologies also verifies the amount
 * and the addressee. A tool that reads the node tree, such as TalkBack, works. A screenshot that an
 * accessibility service takes does not include the secure window.
 *
 * Compose decides the sensitivity of an accessibility event and of a node from the semantics
 * property `isSensitiveData` of the node, not from the view. For this reason each node that shows
 * the data of a request, of a contact, or of the vault also sets that property, with the modifier
 * `sensitiveData` of the design system.
 */
internal fun Window.applyScreenProtection() {
    addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    setHideOverlayWindows(true)
    decorView.filterTouchesWhenObscured = true
    decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
    context.disableTextClassifier()
}
