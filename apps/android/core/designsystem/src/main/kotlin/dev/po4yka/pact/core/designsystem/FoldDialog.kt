// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

/** The dialog has its own insets and no navigation rail. */
@Composable
public fun WindowDialog(
    close: () -> Unit,
    content: @Composable (WindowFold?) -> Unit,
) {
    Dialog(
        onDismissRequest = close,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                securePolicy = SecureFlagPolicy.SecureOn,
            ),
    ) {
        ProtectDialogWindow()
        val padding = WindowInsets.safeDrawing.asPaddingValues()
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val fold = PactTheme.windowFold
            val local = fold.inside(padding, maxWidth, maxHeight)
            content(local)
        }
    }
}

@Composable
public fun PaneAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
) {
    val heightDp =
        with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    if (PactTheme.windowFold == null && heightDp >= 360.dp * LocalDensity.current.fontScale) {
        AlertDialog(
            onDismissRequest,
            confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            title = title,
            text = text,
            properties = properties,
        )
        return
    }
    WindowDialog(onDismissRequest) { fold ->
        SinglePane(fold = fold) {
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val height = maxHeight
                Surface(
                    modifier.widthIn(max = 560.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement =
                            androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                    ) {
                        if (title != null)
                            ProvideTextStyle(MaterialTheme.typography.headlineSmall, title)
                        if (text != null)
                            androidx.compose.foundation.layout.Box(
                                Modifier.heightIn(max = height),
                            ) {
                                ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                            }
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}
