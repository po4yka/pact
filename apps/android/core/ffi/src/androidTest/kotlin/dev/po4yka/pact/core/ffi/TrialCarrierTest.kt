// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrialCarrierTest {
    @Test
    fun checkFileFraming() {
        assertThrows(RequestException::class.java) { decodeFile(byteArrayOf()) }
        if (InstrumentationRegistry.getArguments().getString("pactRelay") == "1") {
            val folder = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            val input = File(folder, "transfer.pact").readBytes()
            val transfer = decodeFile(input)
            assertFalse(transfer.revocation)
            assertThrows(RequestException::class.java) { decodeFile(input.copyOf(input.size - 1)) }
            val encoded = encodeFile(transfer.packet, transfer.revocation)
            assertArrayEquals(input, encoded)
            File(folder, "returned.pact").writeBytes(encoded)
        }
    }
}
