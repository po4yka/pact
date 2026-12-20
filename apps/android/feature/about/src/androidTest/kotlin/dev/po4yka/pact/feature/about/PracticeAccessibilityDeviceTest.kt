// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import org.junit.Assert.assertEquals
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

    private fun checkHighlight(dark: Boolean) {
        var highlight = Color.Unspecified
        compose.setContent {
            PactTheme(darkTheme = dark) {
                highlight = MaterialTheme.colorScheme.secondaryContainer
                ContactPractice(newExercise = { CodeExercise(DIFFERENCE) })
            }
        }
        compose.onNodeWithText("All rows match").performClick()
        compose.onNodeWithText("Correct answer: Row $DIFFERENCE").assertExists()
        compose.waitForIdle()

        val label = "Row $DIFFERENCE,"
        compose.onNodeWithContentDescription(label, substring = true).performScrollTo()
        compose.waitForIdle()

        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val screenshot = checkNotNull(automation.takeScreenshot())
        val root = checkNotNull(automation.rootInActiveWindow)
        val row = Rect().also { checkNotNull(root.find(label)).getBoundsInScreen(it) }
        assertSameColor(highlight, screenshot, row.left - EDGE, row.centerY())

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

    /** Asserts that the pixel at [x], [y] of [screenshot] is [expected], with a small tolerance. */
    private fun assertSameColor(expected: Color, screenshot: Bitmap, x: Int, y: Int) {
        val pixel = screenshot.getPixel(x, y)
        val argb = expected.toArgb()
        val message = "pixel ${Integer.toHexString(pixel)} at $x, $y"
        for (shift in listOf(RED, GREEN, BLUE)) {
            val difference = abs((pixel shr shift and BYTE) - (argb shr shift and BYTE))
            assertTrue(message, difference <= TOLERANCE)
        }
        assertEquals(message, BYTE, pixel ushr ALPHA)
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
    }
}
