// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.animation.ValueAnimator
import android.app.UiModeManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

internal data class DiscEnvironment(val motion: Boolean, val highContrast: Boolean)

/** Observe changes even while the process stays alive in the background. */
@Composable
internal fun systemDiscEnvironment(): DiscEnvironment {
    val context = LocalContext.current
    val mode = remember(context) { context.getSystemService(UiModeManager::class.java) }
    var motion by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    var contrast by remember(mode) { mutableStateOf((mode?.contrast ?: 0f) > 0f) }
    DisposableEffect(mode, context) {
        val duration = ValueAnimator.DurationScaleChangeListener { motion = it > 0f }
        val appearance = UiModeManager.ContrastChangeListener { contrast = it > 0f }
        ValueAnimator.registerDurationScaleChangeListener(duration)
        mode?.addContrastChangeListener(context.mainExecutor, appearance)
        onDispose {
            ValueAnimator.unregisterDurationScaleChangeListener(duration)
            mode?.removeContrastChangeListener(appearance)
        }
    }
    return DiscEnvironment(motion, contrast)
}
