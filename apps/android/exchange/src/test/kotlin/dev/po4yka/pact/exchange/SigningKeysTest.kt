// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SigningKeysTest {
    @Test
    fun acceptsOnlyUncompressedP256Points() {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val encoded = generator.generateKeyPair().public.encoded
        val offset = encoded.size - 65
        val expected = encoded.copyOfRange(offset, encoded.size)
        assertArrayEquals(expected, rawPublicKey(SigningKey.CLASSIC, encoded))
        assertArrayEquals(expected, rawPublicKey(SigningKey.CONFIRMATION, encoded))
        encoded[offset] = 2
        assertThrows(IllegalArgumentException::class.java) {
            rawPublicKey(SigningKey.CLASSIC, encoded)
        }
    }

    @Test
    fun checksTheQuantumAlgorithmIdentifierAndLengthBeforeExtractingBytes() {
        val key = ByteArray(2592) { it.toByte() }
        val spki = "30820a32300b060960864801650304031303820a2100".hexToByteArray() + key
        assertArrayEquals(key, rawPublicKey(SigningKey.QUANTUM, spki))
        assertThrows(IllegalArgumentException::class.java) {
            rawPublicKey(SigningKey.QUANTUM, spki.copyOf(spki.size - 1))
        }
        spki[16] = 18
        assertThrows(IllegalArgumentException::class.java) {
            rawPublicKey(SigningKey.QUANTUM, spki)
        }
    }
}
