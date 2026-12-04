// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.SecretItem
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

/**
 * The files of the wrapped secrets: one file for each item in [directory].
 *
 * The application gives a directory under `Context.noBackupFilesDir`, so no file goes into a backup
 * or a transfer (docs/ARCHITECTURE.md §14.8).
 *
 * A write is durable before it returns: the content goes to a temporary file, the file is synced,
 * it is renamed over the item file, and the directory is synced. Each failure is
 * [PactErrorCategory.STORAGE_FAILURE]. A reader sees the old file or the new file, never a part of
 * one. [syncDirectory] is a parameter only so that the JVM tests can run without the Android system
 * calls.
 */
internal class SecretFileStore(
    private val directory: File,
    private val syncDirectory: (File) -> Unit = ::fsyncDirectory,
) {
    fun exists(item: SecretItem): Boolean = io {
        try {
            val attributes =
                Files.readAttributes(
                    file(item).toPath(),
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
            if (!attributes.isRegularFile) throw storageFailure()
            true
        } catch (_: NoSuchFileException) {
            false
        }
    }

    /** Returns the content of the file of [item], or `null` if it does not exist. */
    fun read(item: SecretItem): ByteArray? {
        val file = file(item)
        if (!exists(item)) return null
        return io {
            file.inputStream().use { stream ->
                val length = WrappedSecret.encodedLength(item)
                val bytes = stream.readNBytes(length)
                if (bytes.size != length || stream.read() != -1) {
                    throw storageFailure()
                }
                bytes
            }
        }
    }

    fun write(item: SecretItem, bytes: ByteArray) {
        io {
            ioCheck(directory.isDirectory || directory.mkdirs())
            // Persist the directory entry before reporting its first wrapped key as durable.
            syncDirectory(directory.parentFile ?: throw storageFailure())
            val target = file(item)
            val temporary = File(directory, "${item.fileName()}.tmp")
            try {
                FileOutputStream(temporary).use { stream ->
                    stream.write(bytes)
                    stream.fd.sync()
                }
                ioCheck(temporary.renameTo(target))
                syncDirectory(directory)
            } finally {
                temporary.delete()
            }
            ioCheck(target.length() == bytes.size.toLong())
        }
    }

    fun delete(item: SecretItem) {
        val file = file(item)
        if (exists(item)) {
            if (!file.delete() || exists(item)) throw storageFailure()
        } else if (Files.notExists(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return
        }
        // A previous unlink may have succeeded while its directory sync failed.
        io { syncDirectory(directory) }
    }

    /** Throws an [IOException], which [io] maps, if a file operation did not succeed. */
    private fun ioCheck(succeeded: Boolean) {
        if (!succeeded) throw IOException("file operation failed")
    }

    private fun file(item: SecretItem) = File(directory, "${item.fileName()}.bin")

    private inline fun <T> io(call: () -> T): T =
        try {
            call()
        } catch (_: IOException) {
            throw storageFailure()
        }

    private fun storageFailure() = PactCoreException(PactErrorCategory.STORAGE_FAILURE)
}

/** Syncs the entries of [directory], so a rename or a delete in it survives a power loss. */
internal fun fsyncDirectory(directory: File) {
    try {
        val descriptor = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(descriptor)
        } finally {
            Os.close(descriptor)
        }
    } catch (exception: ErrnoException) {
        throw IOException("directory sync failed", exception)
    }
}
