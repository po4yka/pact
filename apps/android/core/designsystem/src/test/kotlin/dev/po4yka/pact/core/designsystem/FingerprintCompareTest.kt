// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SAVED = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"

class FingerprintCompareTest {
    @Test
    fun spacesLinesAndCaseDoNotCount() {
        for (text in
            listOf(
                SAVED,
                SAVED.uppercase(),
                "\n" + SAVED.replace(" ", "\n") + "\t",
                SAVED.toList().joinToString(" "),
            )) {
            assertEquals(emptyList<Int>(), differentRows(text))
        }
    }

    @Test
    fun eachDifferentRowIsNamed() {
        assertEquals(listOf(2), differentRows(SAVED.replace("7f9d6ac1", "7f9b6ac1")))
        assertEquals(listOf(1, 2, 3, 4), differentRows("0123456789abcdef".repeat(4)))
    }

    @Test
    fun aTextThatIsNotAFullCodeHasNoResult() {
        val short = SAVED.dropLast(1)
        for (text in
            listOf(
                "",
                "2abb36f1",
                SAVED + "0",
                short,
                short + "g",
                short + "\uFF16",
                "Code: $SAVED",
            )) {
            assertTrue(text, compareFingerprint(SAVED, text) is PastedFingerprint.NotFullCode)
        }
    }

    private fun differentRows(text: String): List<Int> =
        (compareFingerprint(SAVED, text) as PastedFingerprint.Compared).comparison.differentRows
}
