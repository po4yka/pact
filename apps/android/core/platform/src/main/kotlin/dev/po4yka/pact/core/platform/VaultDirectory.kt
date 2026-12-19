// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.content.Context
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/** Separate files and wrapping keys for each storage domain. */
internal enum class VaultDomain(val prefix: String) {
    DEFAULT(""),
    ADMISSION("admission-"),
    REQUESTS("trial-requests-"),
}

/** All SQLite files for this vault must stay in credential-encrypted, non-backup storage. */
public class VaultDirectory
internal constructor(private val context: Context, private val domain: VaultDomain) {
    public constructor(context: Context) : this(context, VaultDomain.DEFAULT)

    /** Creates the directory before Rust opens its database. */
    public fun prepare(): File = checked {
        val directory = directory()
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }
        verifyDirectory(directory)
        fsyncDirectory(
            directory.parentFile ?: throw PactCoreException(PactErrorCategory.STORAGE_FAILURE),
        )
        directory
    }

    /** Checks the directory and its live sidecars under the Rust vault lease. */
    public fun protectFiles(): Unit = checked {
        val directory = directory()
        verifyDirectory(directory)
        Files.newDirectoryStream(directory.toPath()).use { files ->
            if (files.any { !Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
        }
    }

    private fun directory(): File =
        File(credentialProtectedNoBackupDirectory(context).canonicalFile, "${domain.prefix}vault")

    private fun verifyDirectory(directory: File) {
        if (!Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }
    }

    private inline fun <T> checked(action: () -> T): T =
        try {
            action()
        } catch (_: IOException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        } catch (_: java.nio.file.DirectoryIteratorException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        } catch (_: SecurityException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }
}

internal fun credentialProtectedNoBackupDirectory(context: Context): File {
    if (context.isDeviceProtectedStorage) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
    return context.noBackupFilesDir
}
