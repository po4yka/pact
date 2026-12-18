// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.benchmark

import android.graphics.Rect
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

/** A fast drag: each step takes about 5 ms, so the release has a high velocity. */
private const val FLING_STEPS: Int = 4

/** A slow edge swipe: the predictive back animation follows the finger before it commits. */
private const val BACK_SWIPE_STEPS: Int = 60
private const val BACK_SWIPE_END: Float = 0.7f

/** Drags [element] sideways at a high speed and releases it, as a fling. */
internal fun MacrobenchmarkScope.fling(element: UiObject2, toEnd: Boolean) {
    val bounds: Rect = element.visibleBounds
    val distance = bounds.width()
    val startX = bounds.centerX()
    val endX = if (toEnd) startX + distance else startX - distance
    device.swipe(startX, bounds.centerY(), endX, bounds.centerY(), FLING_STEPS)
}

/**
 * Does a predictive back gesture: a slow swipe from the left edge. The device must use gesture
 * navigation. With three-button navigation the swipe does not go back, and the journey fails when
 * it checks the previous screen.
 */
internal fun MacrobenchmarkScope.backSwipe() {
    val y = device.displayHeight / 2
    val endX = (device.displayWidth * BACK_SWIPE_END).toInt()
    device.swipe(1, y, endX, y, BACK_SWIPE_STEPS)
}

/** Fails when the element of [selector] stays on the screen. */
internal fun MacrobenchmarkScope.expectGone(selector: BySelector, reason: String) {
    check(device.wait(Until.gone(selector), FIND_TIMEOUT_MS)) { reason }
}
