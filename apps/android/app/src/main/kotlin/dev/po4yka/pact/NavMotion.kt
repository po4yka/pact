// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.po4yka.pact.core.designsystem.PactTheme

/** The share of the width that a screen moves in a transition. */
private const val SLIDE_DISTANCE_DIVISOR = 10

/**
 * The transitions between screens: a shared axis on the X axis (docs/PLATFORM-STACK.md §3.5). A new
 * screen comes from the trailing edge.
 *
 * [push] opens a screen. [pop] closes a screen, also during a predictive back gesture. When Remove
 * animations is on, both transitions are empty.
 */
internal class NavTransitions(val push: ContentTransform, val pop: ContentTransform)

/** Builds the [NavTransitions] with the specs of the motion scheme. */
@Composable
internal fun rememberNavTransitions(): NavTransitions {
    val motion = MaterialTheme.motionScheme
    val enabled = PactTheme.motionEnabled
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    return remember(motion, enabled, forward) {
        if (!enabled) {
            val none = EnterTransition.None togetherWith ExitTransition.None
            NavTransitions(none, none)
        } else {
            NavTransitions(
                push =
                    (fadeIn(motion.defaultEffectsSpec()) +
                            slideInHorizontally(motion.defaultSpatialSpec()) {
                                forward * it / SLIDE_DISTANCE_DIVISOR
                            })
                        .togetherWith(
                            fadeOut(motion.fastEffectsSpec()) +
                                slideOutHorizontally(motion.defaultSpatialSpec()) {
                                    -forward * it / SLIDE_DISTANCE_DIVISOR
                                },
                        ),
                pop =
                    (fadeIn(motion.defaultEffectsSpec()) +
                            slideInHorizontally(motion.defaultSpatialSpec()) {
                                -forward * it / SLIDE_DISTANCE_DIVISOR
                            })
                        .togetherWith(
                            fadeOut(motion.fastEffectsSpec()) +
                                slideOutHorizontally(motion.defaultSpatialSpec()) {
                                    forward * it / SLIDE_DISTANCE_DIVISOR
                                },
                        ),
            )
        }
    }
}
