// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.SemanticsNodeInteraction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesCheck
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils.matchesElements
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.uielement.ViewHierarchyElement
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.anything
import org.hamcrest.CoreMatchers.not
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.TypeSafeMatcher
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAccessibilityManager

/**
 * Runs the checks of the Accessibility Test Framework (ATF) on this node and on all the nodes in
 * it. A warning or an error fails the test. Call it before each screenshot and at each other
 * full-screen state of a screen test.
 *
 * The checks also see the nodes with sensitive data. Compose gives such a node only to an
 * accessibility tool, so [AccessibilityToolShadow] marks the requests of the checks as the requests
 * of a tool.
 *
 * Set [exemptDisabledText] only when the screen shows a disabled control. Then the checks ignore
 * the text contrast of the disabled control: WCAG 2.2 success criterion 1.4.3 sets no contrast
 * ratio for the text of an inactive control. A disabled control that shows the current operation
 * keeps a readable text (docs/DESIGN.md §2.5), so do not set it for that state.
 */
@OptIn(ExperimentalRoborazziApi::class)
internal fun SemanticsNodeInteraction.assertAccessible(exemptDisabledText: Boolean = false) {
    val suppressions: Matcher<in AccessibilityViewCheckResult> =
        if (exemptDisabledText) {
            allOf(matchesCheck(TextContrastCheck::class.java), matchesElements(InDisabledElement))
        } else {
            not(anything())
        }
    AccessibilityToolShadow.toolRequest = true
    try {
        checkRoboAccessibility(
            roborazziATFAccessibilityCheckOptions =
                RoborazziATFAccessibilityCheckOptions(
                    checker =
                        RoborazziATFAccessibilityChecker(
                            preset = AccessibilityCheckPreset.LATEST,
                            suppressions = suppressions,
                        ),
                    failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
                ),
        )
    } finally {
        AccessibilityToolShadow.toolRequest = false
    }
}

/** Matches an element that is disabled or that is in a disabled element. */
private object InDisabledElement : TypeSafeMatcher<ViewHierarchyElement>() {
    override fun matchesSafely(item: ViewHierarchyElement): Boolean =
        generateSequence(item) { it.parentView }.any { !it.isEnabled }

    override fun describeTo(description: Description) {
        description.appendText("an element that is disabled or that is in a disabled element")
    }
}

/**
 * The Robolectric shadow of [AccessibilityManager] for the tests of this module
 * (`src/test/resources/robolectric.properties`). When [toolRequest] is true, each request for the
 * accessibility nodes is the request of an accessibility tool.
 */
@Implements(AccessibilityManager::class)
class AccessibilityToolShadow : ShadowAccessibilityManager() {
    @Implementation protected fun isRequestFromAccessibilityTool(): Boolean = toolRequest

    companion object {
        /** True only while [assertAccessible] runs. */
        @JvmStatic var toolRequest: Boolean = false
    }
}
