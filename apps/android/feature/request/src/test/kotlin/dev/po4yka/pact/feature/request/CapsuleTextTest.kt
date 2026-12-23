// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapsuleTextTest {
    private val bytes = ByteArray(300) { (it * 7).toByte() }

    @Test
    fun theTextIsThePrefixAndUnpaddedBase64Url() {
        val text = CapsuleText.encode(byteArrayOf(-5, -1, -2, 1))
        assertEquals("pact1:-__-AQ", text)
    }

    @Test
    fun aCapsuleSurvivesARoundTrip() {
        assertArrayEquals(bytes, CapsuleText.decode(CapsuleText.encode(bytes)))
    }

    @Test
    fun whiteSpaceAtBothEndsIsRemoved() {
        assertArrayEquals(bytes, CapsuleText.decode("\n  ${CapsuleText.encode(bytes)} \r\n"))
    }

    @Test
    fun textWithoutThePrefixIsRejected() {
        assertNull(CapsuleText.decode("hello"))
        assertNull(CapsuleText.decode("pact2:AQID"))
        assertNull(CapsuleText.decode(CapsuleText.encode(bytes).removePrefix("pact1:")))
        assertNull(CapsuleText.decode("see:pact1:AQID"))
    }

    @Test
    fun theNoteOfAMessageDoesNotChangeTheCapsule() {
        val text = CapsuleText.message("Pact message. Copy it all.", CapsuleText.encode(bytes))
        assertArrayEquals(bytes, CapsuleText.decode(text))
        assertArrayEquals(bytes, CapsuleText.decode("$text\n\nSent from my phone"))
        assertArrayEquals(byteArrayOf(1, 2, 3), CapsuleText.decode("see\u00A0pact1:AQID\u2003now"))
    }

    @Test
    fun aMessageWithTwoCapsulesIsAmbiguous() {
        assertNull(CapsuleText.decode("pact1:AQID pact1:AQID"))
        assertNull(CapsuleText.decode("pact1:AQID\npact1:"))
    }

    @Test
    fun emptyAndBrokenPayloadsAreRejected() {
        assertNull(CapsuleText.decode("pact1:"))
        assertNull(CapsuleText.decode("pact1: AQID"))
        assertNull(CapsuleText.decode("pact1:AQ+/"))
    }

    @Test
    fun anOversizeTextIsRejectedBeforeItIsDecoded() {
        val big = CapsuleText.PREFIX + "A".repeat(CapsuleText.MAX_LENGTH)
        assertNull(CapsuleText.decode(big))
        val fits =
            CapsuleText.PREFIX + "A".repeat(CapsuleText.MAX_LENGTH - CapsuleText.PREFIX.length)
        assertEquals(true, CapsuleText.decode(fits) != null)
    }

    @Test
    fun theLimitIncludesTheWhiteSpaceAroundTheText() {
        val fits =
            CapsuleText.PREFIX + "A".repeat(CapsuleText.MAX_LENGTH - CapsuleText.PREFIX.length)
        assertNull(CapsuleText.decode(" $fits"))
        assertNull(CapsuleText.decode("$fits\n"))
        assertNull(CapsuleText.decode(" ".repeat(CapsuleText.MAX_LENGTH + 1)))
    }

    @Test
    fun aClipThatIsNullOrTooLongGivesNoText() {
        assertNull(CapsuleText.bounded(null))
        assertNull(CapsuleText.bounded(LongClip(CapsuleText.MAX_LENGTH + 1)))
        assertEquals("pact1:AQID", CapsuleText.bounded("pact1:AQID"))
        assertEquals(
            CapsuleText.MAX_LENGTH,
            CapsuleText.bounded(" ".repeat(CapsuleText.MAX_LENGTH))?.length,
        )
    }

    private class LongClip(override val length: Int) : CharSequence {
        override fun get(index: Int): Char = error("The text must not be read.")

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            error("The text must not be read.")

        override fun toString(): String = error("The text must not be copied.")
    }
}
