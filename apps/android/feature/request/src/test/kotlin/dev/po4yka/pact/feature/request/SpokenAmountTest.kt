// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenAmountTest {
    @Test
    fun aTrailingCodeBecomesTheCurrencyName() {
        val spoken = spokenAmount("120.00 GEL", "GEL", Locale.ENGLISH)
        assertEquals("120.00 Georgian lari", spoken.replace("Lari", "lari"))
    }

    @Test
    fun aNoBreakSpaceBeforeTheCodeIsKept() {
        val spoken = spokenAmount("25 000.00 GEL", "GEL", Locale.ENGLISH)
        assertEquals("25 000.00 ", spoken.substringBefore("Georgian"))
    }

    @Test
    fun aCodeThatIsNotAtTheEndIsReadUnchanged() {
        assertEquals("GEL 120.00", spokenAmount("GEL 120.00", "GEL", Locale.ENGLISH))
    }

    @Test
    fun anUnknownCodeIsReadUnchanged() {
        assertEquals("120.00 XQZ", spokenAmount("120.00 XQZ", "XQZ", Locale.ENGLISH))
    }

    @Test
    fun aCodeWithoutASeparatorIsReadUnchanged() {
        assertEquals("120.00GEL", spokenAmount("120.00GEL", "GEL", Locale.ENGLISH))
    }
}
