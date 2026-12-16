// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.AccessDisc
import dev.po4yka.pact.core.designsystem.PactTheme

/** Kept by the activity's model, without retaining a screen, a session or vault data. */
internal class DiscEntrance {
    var presented: Boolean = false
}

@Composable
internal fun VaultAccessDisc(entrance: DiscEntrance, compression: State<Float>?) {
    val settle = remember(entrance) { !entrance.presented }
    SideEffect { entrance.presented = true }
    AccessDisc(settle, Modifier.size(100.dp).vaultCompression(compression))
}

@Composable
internal fun rememberVaultCompression(operation: VaultOperation?): State<Float>? {
    if (!PactTheme.motionEnabled) return null
    val opening = operation == VaultOperation.UNLOCK || operation == VaultOperation.CREATE
    return animateFloatAsState(
        targetValue = if (opening) 0.965f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "Opening vault",
    )
}

internal fun Modifier.vaultCompression(factor: State<Float>?): Modifier {
    if (factor == null) return this
    return graphicsLayer {
        val scale = factor.value.coerceIn(0.965f, 1f)
        scaleX = scale
        scaleY = scale
    }
}
