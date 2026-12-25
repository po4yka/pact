// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.content.Context
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Marks the semantics node as sensitive data: Compose gives the node and its accessibility events
 * only to an accessibility tool (docs/ARCHITECTURE.md §14.9).
 *
 * Compose reads the mark from the node itself. A node does not get the mark from its parent, and a
 * node that merges its descendants does not give the mark to them. Thus each node that has the data
 * of a request, of a contact, or of the vault uses this modifier: each text node, and the node that
 * merges them.
 */
public fun Modifier.sensitiveData(): Modifier = semantics { isSensitiveData = true }

/** The activity window cannot protect the separate window of a Compose dialog. */
@Composable
public fun ProtectDialogWindow() {
    val window = (LocalView.current.parent as DialogWindowProvider).window
    SideEffect { window.protect() }
}

private fun Window.protect() {
    addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    setHideOverlayWindows(true)
    decorView.filterTouchesWhenObscured = true
    decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
    context.disableTextClassifier()
}

/**
 * Compose gives the full text around a selection to the text classifier, which is a service outside
 * Pact. The classifier of a context applies to each window that uses the context.
 */
public fun Context.disableTextClassifier() {
    getSystemService(TextClassificationManager::class.java).setTextClassifier(TextClassifier.NO_OP)
}
