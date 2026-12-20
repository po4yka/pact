// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.material3.adaptive.Posture
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Test

/** The navigation suite type for each window size of docs/DESIGN.md §9.1 and §9.3. */
class NavigationSuiteTypeTest {
    @Test
    fun compactWidthUsesTheNavigationBar() {
        assertEquals(NavigationSuiteType.NavigationBar, typeFor(width = 360f, height = 800f))
        assertEquals(NavigationSuiteType.NavigationBar, typeFor(width = 360f, height = 748f))
    }

    @Test
    fun mediumAndExpandedWidthsUseTheNavigationRail() {
        assertEquals(NavigationSuiteType.NavigationRail, typeFor(width = 673f, height = 841f))
        assertEquals(NavigationSuiteType.NavigationRail, typeFor(width = 841f, height = 673f))
        assertEquals(NavigationSuiteType.NavigationRail, typeFor(width = 800f, height = 1280f))
        assertEquals(NavigationSuiteType.NavigationRail, typeFor(width = 1280f, height = 800f))
    }

    @Test
    fun compactHeightUsesTheNavigationBar() {
        assertEquals(NavigationSuiteType.NavigationBar, typeFor(width = 800f, height = 360f))
        assertEquals(NavigationSuiteType.NavigationBar, typeFor(width = 891f, height = 411f))
    }

    @Test
    fun tabletopPostureUsesTheNavigationBar() {
        assertEquals(
            NavigationSuiteType.NavigationBar,
            typeFor(width = 841f, height = 673f, posture = Posture(isTabletop = true)),
        )
    }

    private fun typeFor(
        width: Float,
        height: Float,
        posture: Posture = Posture(),
    ): NavigationSuiteType =
        navigationSuiteType(
            WindowAdaptiveInfo(
                WindowSizeClass.BREAKPOINTS_V2.computeWindowSizeClass(width, height),
                posture,
            ),
        )
}
