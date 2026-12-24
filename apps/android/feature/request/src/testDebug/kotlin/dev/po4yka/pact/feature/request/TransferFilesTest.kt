// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

private const val CAPSULE_LIMIT_BYTES = 69_632
private const val DEVICE_LIMIT_BYTES = 65_536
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
        val message = CapsuleText.message("Pact message", "pact1:AQ")
        assertEquals(
            message,
            readSharedTransfer(text.putExtra(Intent.EXTRA_TEXT, message))?.text,
        )
        assertEquals(
            "pact1:AQ",
            readSharedTransfer(text.putExtra(Intent.EXTRA_TEXT, "pact1:AQ"))?.text,
        )
        val ambiguous = "pact1:AQ pact1:AQ"
        assertEquals(
            ambiguous,
            readSharedTransfer(text.putExtra(Intent.EXTRA_TEXT, ambiguous))?.text,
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

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cancellationAfterOpeningTheDocumentDoesNotWriteOrReportFailure() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val uri = Uri.parse("content://example/document")
        val output = ByteArrayOutputStream()
        var opened = false
        shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) {
            opened = true
            output
        }
        val io = StandardTestDispatcher(testScheduler)
        var requested = false
        val write = launch {
            attemptTransfer({ error("Cancellation reported as a failed transfer") }) {
                context.writeDocument(uri, Document.Packet, io) {
                    assertTrue(opened)
                    requested = true
                    awaitCancellation()
                }
            }
        }
        runCurrent()
        assertTrue(requested)
        write.cancel()
        runCurrent()
        assertTrue(write.isCancelled)
        assertEquals(0, output.size())
    }

    @Test
    fun cancellationDuringOpenDoesNotRequestBytesOrReportFailure() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val uri = Uri.parse("content://example/open")
        val output = ByteArrayOutputStream()
        val io = StandardTestDispatcher(testScheduler)
        var requested = false
        val write = launch {
            val job = coroutineContext.job
            shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) {
                job.cancel()
                output
            }
            attemptTransfer({ error("Cancelled open reported as a failure") }) {
                context.writeDocument(uri, Document.Packet, io) {
                    requested = true
                    byteArrayOf(1)
                }
            }
        }
        write.join()
        assertFalse(requested)
        assertTrue(write.isCancelled)
        assertEquals(0, output.size())
    }

    @Test
    fun cancellationAsBytesReturnDoesNotWriteOrReportFailure() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val uri = Uri.parse("content://example/bytes")
        val output = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) { output }
        val io = StandardTestDispatcher(testScheduler)
        val write = launch {
            val job = coroutineContext.job
            attemptTransfer({ error("Cancelled source reported as a failure") }) {
                context.writeDocument(uri, Document.Packet, io) {
                    job.cancel()
                    byteArrayOf(1)
                }
            }
        }
        write.join()
        assertTrue(write.isCancelled)
        assertEquals(0, output.size())
    }

    @Test
    fun providerErrorsOnlyReportFailureForAnActiveTransfer() = runTest {
        var failures = 0
        val write = launch {
            attemptTransfer({ failures++ }) {
                coroutineContext.job.cancel()
                throw IOException()
            }
        }
        write.join()
        assertTrue(write.isCancelled)
        assertEquals(0, failures)
        attemptTransfer({ failures++ }) { throw IOException() }
        assertEquals(1, failures)
    }

    @Test
    fun fileLimitsApplyToTheStreamEvenWithoutMetadata() {
        assertEquals(DEVICE_LIMIT_BYTES, Document.Device.limit)
        assertEquals(CAPSULE_LIMIT_BYTES, Document.Packet.limit)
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
