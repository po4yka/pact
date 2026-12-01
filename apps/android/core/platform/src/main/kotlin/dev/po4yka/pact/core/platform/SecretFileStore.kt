// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.util.AtomicFile
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.SecretItem
import java.io.File
import java.io.IOException

/**
 * The files of the wrapped secrets: one file for each item in [directory].
 *
 * The application gives a directory under `Context.noBackupFilesDir`, so no file goes into a backup
 * or a transfer (docs/ARCHITECTURE.md §14.8). A write is atomic: a reader sees the old file or the
 * new file, never a part of one.
 */
internal class SecretFileStore(private val directory: File) {
    fun exists(item: SecretItem): Boolean = file(item).baseFile.exists()

    /** Returns the content of the file of [item], or `null` if it does not exist. */
    fun read(item: SecretItem): ByteArray? {
        val file = file(item)
        if (!file.baseFile.exists()) return null
        if (file.baseFile.length() > WrappedSecret.MAX_ENCODED_LENGTH) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }
        return io { file.readFully() }
    }

    fun write(item: SecretItem, bytes: ByteArray) {
        io {
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("no directory")
            val file = file(item)
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (exception: IOException) {
                file.failWrite(stream)
                throw exception
            }
        }
    }

    fun delete(item: SecretItem) {
        val file = file(item)
        file.delete()
        if (file.baseFile.exists()) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
    }

    private fun file(item: SecretItem) = AtomicFile(File(directory, "${item.fileName()}.bin"))

    private inline fun <T> io(call: () -> T): T =
        try {
            call()
        } catch (_: IOException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }
}
