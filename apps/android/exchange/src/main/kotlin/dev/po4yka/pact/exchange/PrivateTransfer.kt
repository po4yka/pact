// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW

internal class PrivateTransfer(val directory: Path) {
    private val inbound = directory.resolve("in")
    private val outbound = directory.resolve("out")
    private val staging = directory.resolve("out.tmp")

    fun clear() {
        Files.createDirectories(directory)
        check(Files.isDirectory(directory, NOFOLLOW_LINKS))
        listOf(
                "in",
                "in.tmp",
                "out",
                "out.tmp",
                "session.sqlite",
                "session.sqlite-journal",
                "session.sqlite-shm",
                "session.sqlite-wal",
            )
            .forEach { Files.deleteIfExists(directory.resolve(it)) }
    }

    fun receive(): ByteArray? {
        if (Files.notExists(inbound, NOFOLLOW_LINKS)) return null
        require(Files.isRegularFile(inbound, NOFOLLOW_LINKS))
        val bytes =
            Files.newInputStream(inbound, NOFOLLOW_LINKS).use {
                it.readNBytes(MAXIMUM_SIZE + 1)
            }
        Files.delete(inbound)
        require(bytes.size in 1..MAXIMUM_SIZE)
        return bytes
    }

    fun discardOutgoing() {
        Files.deleteIfExists(outbound)
    }

    fun send(bytes: ByteArray, handoff: (() -> Unit) -> Unit) {
        require(bytes.size in 1..MAXIMUM_SIZE)
        discardOutgoing()
        Files.write(staging, bytes, CREATE_NEW)
        try {
            handoff { Files.move(staging, outbound, ATOMIC_MOVE) }
        } finally {
            Files.deleteIfExists(staging)
        }
    }

    internal companion object {
        const val MAXIMUM_SIZE = 256 * 1024
    }
}
