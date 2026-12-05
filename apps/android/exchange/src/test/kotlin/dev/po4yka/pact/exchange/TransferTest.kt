// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun carriesTheExactMaximumPacketAndConsumesItOnce() {
        val root = folder.root.toPath()
        val files = PrivateTransfer(root)
        val bytes = ByteArray(PrivateTransfer.MAXIMUM_SIZE) { it.toByte() }
        files.send(bytes) { publish ->
            assertFalse(Files.exists(root.resolve("out")))
            publish()
        }
        Files.move(root.resolve("out"), root.resolve("in"))
        assertArrayEquals(bytes, files.receive())
        assertNull(files.receive())
    }

    @Test
    fun linksAndOversizedPacketsAreRejected() {
        val root = folder.root.toPath()
        val files = PrivateTransfer(root)
        val input = root.resolve("in")
        Files.write(input, ByteArray(PrivateTransfer.MAXIMUM_SIZE + 1))
        assertThrows(IllegalArgumentException::class.java) { files.receive() }
        Files.createSymbolicLink(input, folder.newFile().toPath())
        assertThrows(IllegalArgumentException::class.java) { files.receive() }
    }

    @Test
    fun cancellationPreventsPublicationAndANewSessionRemovesOldPacketsAndJournal() {
        val root = folder.root.toPath()
        val files = PrivateTransfer(root)
        files.send(byteArrayOf(1)) { it() }
        assertThrows(IllegalStateException::class.java) {
            files.send(byteArrayOf(2)) { error("Session ended") }
        }
        assertFalse(Files.exists(root.resolve("out")))
        assertFalse(Files.exists(root.resolve("out.tmp")))
        folder.newFile("session.sqlite")
        folder.newFile("session.sqlite-wal")
        folder.newFile("in")
        files.clear()
        assertFalse(Files.exists(root.resolve("session.sqlite")))
        assertFalse(Files.exists(root.resolve("session.sqlite-wal")))
        assertNull(files.receive())
    }
}
