// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.ProtectDialogWindow

/** The example from Settings has its own playback and never opens the vault. */
@Composable
fun WelcomeReplay(close: () -> Unit, practice: (WelcomePractice) -> Unit) {
    var lesson by remember { mutableStateOf(WelcomeLesson(WelcomeStep.Call)) }
    Dialog(
        onDismissRequest = close,
        properties =
            DialogProperties(
                securePolicy = SecureFlagPolicy.SecureOn,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        ProtectDialogWindow()
        Welcome(
            lesson.step,
            lesson.playback,
            select = { next ->
                if (next == null || next == WelcomeStep.Ready) close()
                else lesson = lesson.move(next)
            },
            practice = practice,
            replay = true,
        )
    }
}
