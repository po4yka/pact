// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class StatusContentTest {
    @Test
    fun eachRoleHasTheColorsOfItsOwnRole() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            assertEquals(colors.verified, colors.colorOf(StatusRole.Verified))
            assertEquals(colors.neutral, colors.colorOf(StatusRole.Neutral))
            assertEquals(colors.attention, colors.colorOf(StatusRole.Attention))
            assertEquals(colors.rejected, colors.colorOf(StatusRole.Rejected))
        }
    }

    @Test
    fun eachRoleHasItsOwnColors() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            val roleColors = StatusRole.entries.map { colors.colorOf(it) }
            assertEquals(colors.all.toSet(), roleColors.toSet())
            assertEquals(StatusRole.entries.size, roleColors.toSet().size)
        }
    }

    @Test
    fun eachSymbolHasItsOwnDrawable() {
        val drawables = StatusSymbol.entries.map { it.drawable }
        assertEquals(drawables.size, drawables.toSet().size)
    }
}
