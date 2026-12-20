// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val TRANSFER_LIMIT_BYTES = 65_536
private const val INVITE_LIMIT_BYTES = 32_768
private const val ARCHIVE_LIMIT_BYTES = 16_777_216

@RunWith(AndroidJUnit4::class)
class TransferFilesTest {
    @Test
    fun onlySingleContentUrisAndBoundedPactTextEnterTheInbox() {
        val file = Uri.parse("content://example/1")
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(file, Document.Packet.mime)
        assertEquals(file, readSharedTransfer(view)?.uri)
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(Document.Packet.mime)
                .putExtra(Intent.EXTRA_STREAM, file)
        assertEquals(file, readSharedTransfer(send)?.uri)
        assertNull(readSharedTransfer(send.setAction(Intent.ACTION_SEND_MULTIPLE)))
        assertNull(
            readSharedTransfer(
                view.setDataAndType(Uri.parse("file:///private"), Document.Packet.mime),
            ),
        )
        assertNull(readSharedTransfer(view.setDataAndType(file, Document.Archive.mime)))
        val text = Intent(Intent.ACTION_SEND).setType("text/plain")
        assertNull(readSharedTransfer(text.putExtra(Intent.EXTRA_TEXT, "hello")))
        assertNull(
            readSharedTransfer(
                text.putExtra(Intent.EXTRA_TEXT, "pact1:" + "a".repeat(CapsuleText.MAX_LENGTH)),
            ),
        )
        assertEquals(
            "pact1:AQ",
            readSharedTransfer(text.putExtra(Intent.EXTRA_TEXT, "pact1:AQ"))?.text,
        )
    }

    @Test
    fun separateInvitationsFromCapsulesAndNeverReadFilePaths() {
        val file = Uri.parse("content://example/invitation")
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(Document.Invite.mime)
                .putExtra(Intent.EXTRA_STREAM, file)
        assertTrue(readSharedTransfer(send)?.invitation == true)
        assertFalse(readSharedTransfer(send.setType(Document.Packet.mime))?.invitation == true)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(file, Document.Invite.mime)
        assertTrue(readSharedTransfer(view)?.invitation == true)
        assertNull(
            readSharedTransfer(
                view.setDataAndType(Uri.parse("file:///private"), Document.Invite.mime),
            ),
        )
        assertEquals(INVITE_LIMIT_BYTES, Document.Invite.limit)
        assertEquals("pactinvite", Document.Invite.extension)
        assertEquals(R.string.remote_failed, remoteInstruction("unsupported"))
        assertEquals(R.string.remote_receipt, remoteInstruction("receipt"))
        assertEquals(R.string.remote_preview, remoteInstruction("preview"))
    }

    @Test
    fun recoveryKeyMustBeCanonicalAndComplete() {
        val text = "0123456789abcdef".repeat(4)
        assertTrue(validRecoveryKey(text))
        assertFalse(validRecoveryKey(text.uppercase()))
        assertFalse(validRecoveryKey(text.dropLast(1)))
        assertFalse(validRecoveryKey(text + "0"))
        assertFalse(validRecoveryKey(text.replace("0", " ")))
        assertFalse(validRecoveryKey(text.replace("0", "０")))
    }

    @Test
    fun fileLimitsApplyToTheStreamEvenWithoutMetadata() {
        assertEquals(TRANSFER_LIMIT_BYTES, Document.Device.limit)
        assertEquals(TRANSFER_LIMIT_BYTES, Document.Packet.limit)
        assertEquals(ARCHIVE_LIMIT_BYTES, Document.Archive.limit)
        for (kind in Document.entries) {
            val full = ByteArray(kind.limit) { 1 }
            assertArrayEquals(full, full.inputStream().readDocument(kind))
            assertThrows(IllegalArgumentException::class.java) {
                byteArrayOf().inputStream().readDocument(kind)
            }
            assertThrows(IllegalArgumentException::class.java) {
                (full + 1.toByte()).inputStream().readDocument(kind)
            }
        }
    }
}
