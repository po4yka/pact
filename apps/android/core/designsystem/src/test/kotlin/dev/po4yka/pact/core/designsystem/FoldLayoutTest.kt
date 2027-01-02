// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoldLayoutTest {
    @Test
    fun railAndInsetsAreSubtractedOnlyInsideTheContent() {
        val hinge = WindowFold(true, 420.dp, 444.dp)
        val local = hinge.within(96.dp, 744.dp)
        assertEquals(PaneWidths(324.dp, 24.dp), paneWidths(744.dp, local))
        assertNull(hinge.within(444.dp, 396.dp))
        assertNull(hinge.within(0.dp, 420.dp))
        assertNull(paneWidths(620.dp, hinge))
    }

    @Test
    fun bothPanesMustFitAtTheSplitThreshold() {
        assertNull(paneWidths(719.dp, null))
        assertEquals(PaneWidths(331.2.dp, 1.dp), paneWidths(720.dp, null))
        val fold = WindowFold(true, 280.dp, 296.dp)
        assertEquals(PaneWidths(280.dp, 16.dp), paneWidths(576.dp, fold))
        assertNull(paneWidths(575.dp, fold))
        assertNull(paneWidths(576.dp, fold.copy(before = 279.dp)))
    }

    @Test
    fun tabletopNeverGetsSideBySidePanesAndAZeroWidthCreaseStillSplits() {
        assertNull(paneWidths(900.dp, WindowFold(false, 360.dp, 360.dp)))
        assertEquals(PaneWidths(302.dp, 1.dp), paneWidths(634.dp, WindowFold(true, 302.dp, 302.dp)))
        assertEquals(440.dp, paneWidths(1200.dp, null)?.list)
    }
}
