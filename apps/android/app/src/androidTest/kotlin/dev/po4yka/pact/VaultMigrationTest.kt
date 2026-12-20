// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import dev.po4yka.pact.core.ffi.SecureStorage
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultFileAccess
import dev.po4yka.pact.core.ffi.VaultSession
import dev.po4yka.pact.core.ffi.rustVaultSession
import dev.po4yka.pact.core.platform.VaultDirectory
import dev.po4yka.pact.core.platform.readVaultBootTime
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultMigrationTest {
    @Test
    fun migrationSurvivesKeyRotationAndReopen() = runBlocking {
        val host = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(host.noBackupFilesDir.toPath(), "migration-").toFile()
        val isolated =
            object : ContextWrapper(host) {
                override fun getNoBackupFilesDir(): File = root
            }
        val directory = VaultDirectory(isolated)
        val files = VaultFileAccess({ directory.prepare().absolutePath }, directory::protectFiles)
        val slots = MigrationSlots()
        suspend fun session(block: suspend VaultSession.() -> Unit) {
            val vault =
                rustVaultSession(Dispatchers.IO, files, slots, { readVaultBootTime(host) }, {})
            try {
                vault.block()
            } finally {
                vault.lockVault()
            }
        }

        try {
            session {
                assertEquals(VaultEntry.CREATE, entry())
                assertNull(createVault().journal)
                assertNull(setVaultLabel("Before migration").journal)
            }
            assertEquals(2, schema(directory))
            session {
                assertEquals(VaultEntry.UNLOCK, entry())
                assertNull(unlockVault().journal)
                assertEquals(0, prepareJournal().journal?.size)
                assertEquals(0, prepareJournal().journal?.size)
                assertEquals(2uL, rotateDek().keyGeneration)
            }
            assertEquals(3, schema(directory))
            session {
                val reopened = unlockVault()
                assertEquals("Before migration", reopened.label)
                assertEquals(2uL, reopened.keyGeneration)
                assertEquals(0, reopened.journal?.size)
                assertEquals(1uL, verifyRecipientSeed().recipientGeneration)
            }
        } finally {
            SecretItem.entries.forEach(slots::delete)
            assertTrue(root.deleteRecursively())
        }
    }

    private fun schema(directory: VaultDirectory): Int {
        val path = File(directory.prepare(), "vault.sqlite3").absolutePath
        return SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use {
            it.version
        }
    }
}

/** Test-only slots for the emulator. This test checks the database and the FFI, not KeyMint. */
private class MigrationSlots : SecureStorage {
    private val items = mutableMapOf<SecretItem, ByteArray>()

    override fun contains(item: SecretItem): Boolean = item in items

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel {
        checkPolicy(item, policy)
        if (contains(item)) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        items[item] = secret.copyOf()
        return ProtectionLevel.TRUSTED_ENVIRONMENT
    }

    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? {
        checkPolicy(item, policy)
        return items[item]?.copyOf()
    }

    override fun delete(item: SecretItem) {
        items.remove(item)?.fill(0)
    }

    private fun checkPolicy(item: SecretItem, policy: AccessPolicy) {
        val required =
            when (item) {
                SecretItem.VAULT_ANCHOR_A,
                SecretItem.VAULT_ANCHOR_B -> AccessPolicy.UNLOCKED_DEVICE
                else -> AccessPolicy.USER_PRESENCE
            }
        if (policy != required) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
    }
}
