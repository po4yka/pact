// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.Parameters
import com.google.android.apps.common.testing.accessibility.framework.uielement.AccessibilityHierarchyAndroid
import com.google.android.apps.common.testing.accessibility.framework.utils.contrast.BitmapImage
import dev.po4yka.pact.core.designsystem.PactTheme
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the checks of the Accessibility Test Framework (ATF) on a device or an emulator for the code
 * exercise with the highlighted row, in the light and the dark scheme. The checks read the nodes
 * that an accessibility service gets and a screenshot of the device, so the contrast check measures
 * the real pixels of the opaque fill.
 *
 * Run the tests in `apps/android` with `./gradlew :feature:about:connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class PracticeAccessibilityDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theHighlightedRowPassesTheChecksInTheLightScheme() = checkHighlight(dark = false)

    @Test fun theHighlightedRowPassesTheChecksInTheDarkScheme() = checkHighlight(dark = true)

    @Test
    fun markingTheLastRowDoesNotSubmitAnAnswer() {
        compose.setContent { PactTheme { ContactPractice(newExercise = { CodeExercise(4) }) } }
        val row = compose.onNodeWithContentDescription("Row 4,", substring = true)
        row.performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Rows marked: 1 of 4").performScrollTo().assertExists()
        compose.onNodeWithText("Correct").assertDoesNotExist()
        compose.onNodeWithText("The codes are different").performScrollTo().performClick()
        compose.onNodeWithText("Row 4").performScrollTo().performClick()
        compose.onNodeWithText("Correct").performScrollTo().assertExists()
    }

    private fun checkHighlight(dark: Boolean) {
        var highlight = Color.Unspecified
        compose.setContent {
            PactTheme(darkTheme = dark) {
                highlight = MaterialTheme.colorScheme.secondaryContainer
                ContactPractice(newExercise = { CodeExercise(DIFFERENCE) })
            }
        }
        compose.onNodeWithText("All rows match").performScrollTo().performClick()
        compose.onNodeWithText("Correct answer: Row $DIFFERENCE").assertExists()
        compose.waitForIdle()

        val label = "Row $DIFFERENCE,"
        compose.onNodeWithContentDescription(label, substring = true).performScrollTo()
        compose.waitForIdle()

        val (root, node) = waitForNode(label)
        val row = Rect().also { node.getBoundsInScreen(it) }
        val x = row.left - EDGE
        val y = row.centerY()
        val screenshot = screenshotWhere(x, y) { sameColor(highlight, it) }
        assertTrue(
            "pixel ${Integer.toHexString(screenshot.getPixel(x, y))} at $x, $y",
            sameColor(highlight, screenshot.getPixel(x, y)),
        )
        val contrast = textContrast(screenshot, row)
        assertTrue("text contrast $contrast", contrast >= MINIMUM_TEXT_CONTRAST)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val hierarchy = AccessibilityHierarchyAndroid.newBuilder(root, context).build()
        val parameters = Parameters().apply { putScreenCapture(BitmapImage(screenshot)) }
        val failures =
            AccessibilityCheckPreset.getAccessibilityHierarchyChecksForPreset(
                    AccessibilityCheckPreset.LATEST,
                )
                .flatMap { it.runCheckOnHierarchy(hierarchy, null, parameters) }
                .filter {
                    it.type == AccessibilityCheckResultType.ERROR ||
                        it.type == AccessibilityCheckResultType.WARNING
                }
        assertTrue(
            failures.joinToString("\n") {
                "${it.sourceCheckClass.simpleName}: ${it.getMessage(Locale.ENGLISH)}"
            },
            failures.isEmpty(),
        )
    }

    /**
     * Takes screenshots until the pixel at [x], [y] satisfies [ready], for at most 5 seconds. The
     * last frame can arrive on the display after Compose is idle.
     */
    private fun screenshotWhere(x: Int, y: Int, ready: (Int) -> Boolean): Bitmap {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val end = SystemClock.uptimeMillis() + SCREENSHOT_TIMEOUT_MS
        while (true) {
            val screenshot =
                checkNotNull(automation.takeScreenshot()).copy(Bitmap.Config.ARGB_8888, false)
            if (ready(screenshot.getPixel(x, y)) || SystemClock.uptimeMillis() > end) {
                return screenshot
            }
            SystemClock.sleep(SCREENSHOT_INTERVAL_MS)
        }
    }

    /**
     * Returns the root of the active window and the first node in it with a content description
     * that starts with [prefix]. The node tree of the window can arrive after Compose is idle, so
     * the function tries again for at most 5 seconds.
     */
    private fun waitForNode(prefix: String): Pair<AccessibilityNodeInfo, AccessibilityNodeInfo> {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val end = SystemClock.uptimeMillis() + SCREENSHOT_TIMEOUT_MS
        while (true) {
            val root = automation.rootInActiveWindow
            val node = root?.find(prefix)
            if (root != null && node != null) return root to node
            check(SystemClock.uptimeMillis() < end) { "No node with the description $prefix" }
            SystemClock.sleep(SCREENSHOT_INTERVAL_MS)
        }
    }

    /** Returns true when [pixel] is opaque and [expected], with a small tolerance. */
    private fun sameColor(expected: Color, pixel: Int): Boolean {
        val argb = expected.toArgb()
        return pixel ushr ALPHA == BYTE &&
            listOf(RED, GREEN, BLUE).all {
                abs((pixel shr it and BYTE) - (argb shr it and BYTE)) <= TOLERANCE
            }
    }

    /**
     * The text contrast in [rect] of [screenshot], as the text contrast check of ATF measures it:
     * the most frequent color is the background, and the color with the largest luminance
     * difference is the text. ATF does not check the code row, because the row has a content
     * description and no text.
     */
    private fun textContrast(screenshot: Bitmap, rect: Rect): Float {
        val pixels = IntArray(rect.width() * rect.height())
        screenshot.getPixels(
            pixels,
            0,
            rect.width(),
            rect.left,
            rect.top,
            rect.width(),
            rect.height(),
        )
        val background = Color(pixels.groupBy { it }.maxBy { it.value.size }.key).luminance()
        val text = pixels.map { Color(it).luminance() }.maxBy { abs(it - background) }
        return (maxOf(text, background) + CONTRAST_OFFSET) /
            (minOf(text, background) + CONTRAST_OFFSET)
    }

    /** Returns the first node in this tree with a content description that starts with [prefix]. */
    private fun AccessibilityNodeInfo.find(prefix: String): AccessibilityNodeInfo? {
        if (contentDescription?.startsWith(prefix) == true) return this
        return (0 until childCount).firstNotNullOfOrNull { getChild(it)?.find(prefix) }
    }

    private companion object {
        const val DIFFERENCE = 2
        /** A distance in pixels into the start padding of the row, where no text is. */
        const val EDGE = 8
        const val RED = 16
        const val GREEN = 8
        const val BLUE = 0
        const val ALPHA = 24
        const val BYTE = 0xFF
        const val TOLERANCE = 2
        const val SCREENSHOT_TIMEOUT_MS = 5000L
        const val SCREENSHOT_INTERVAL_MS = 100L
        const val CONTRAST_OFFSET = 0.05f
        const val MINIMUM_TEXT_CONTRAST = 4.5f
    }
}
