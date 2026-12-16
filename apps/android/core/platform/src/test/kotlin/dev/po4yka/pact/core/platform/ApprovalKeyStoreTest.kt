// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ApprovalKeyStoreTest {
    private val classicPrefix =
        "3059301306072a8648ce3d020106082a8648ce3d030107034200".hexToByteArray()
    private val quantumPrefix = "30820a32300b060960864801650304031303820a2100".hexToByteArray()

    private fun classicKey(tag: Byte = 4): ByteArray = ByteArray(65) { if (it == 0) tag else 7 }

    private fun quantumKey(): ByteArray = ByteArray(2592) { 9 }

    @Test
    fun stripsTheClassicHeader() {
        val key = classicKey()
        assertArrayEquals(key, rawApprovalPublicKey(false, classicPrefix + key))
    }

    @Test
    fun stripsTheQuantumHeader() {
        val key = quantumKey()
        assertArrayEquals(key, rawApprovalPublicKey(true, quantumPrefix + key))
    }

    @Test
    fun rejectsACompressedPoint() {
        assertThrows(IllegalArgumentException::class.java) {
            rawApprovalPublicKey(false, classicPrefix + classicKey(tag = 2))
        }
    }

    @Test
    fun rejectsAnotherHeaderOrLength() {
        assertThrows(IllegalArgumentException::class.java) {
            rawApprovalPublicKey(true, classicPrefix + quantumKey())
        }
        assertThrows(IllegalArgumentException::class.java) {
            rawApprovalPublicKey(false, classicPrefix + classicKey().copyOf(64))
        }
    }
}
