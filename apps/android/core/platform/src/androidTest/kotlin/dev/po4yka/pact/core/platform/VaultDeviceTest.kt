// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.Activity
import android.app.KeyguardManager
import android.content.ContextWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultFileAccess
import dev.po4yka.pact.core.ffi.VaultSession
import dev.po4yka.pact.core.ffi.rustVaultSession
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import javax.crypto.SecretKey
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Requires a secure lock screen and a person to answer the system prompts. */
@RunWith(AndroidJUnit4::class)
class VaultDeviceTest {
    @Test
    fun theProtectedSeedAndSavedRecordSurviveKeyRotationAndANewSession() {
        val host = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(host.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        val root = Files.createTempDirectory(host.noBackupFilesDir.toPath(), "vault-test-").toFile()
        val isolated =
            object : ContextWrapper(host) {
                override fun getNoBackupFilesDir(): File = root
            }
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val keys = TestKeys(root.name)
        val files = VaultDirectory(isolated)
        try {
            ActivityScenario.launch(PromptTestActivity::class.java).use { scenario ->
                var activity: Activity? = null
                scenario.onActivity { activity = it }
                fun newSession(): VaultSession {
                    val storage =
                        KeystoreSecureStorage(
                            SecretFileStore(File(root, "secure-storage")),
                            keys,
                            BiometricPromptAuthorizer(
                                { activity },
                                "Pact vault test",
                                "Authorize the test operation",
                            ),
                        ) {
                            host.getSystemService(KeyguardManager::class.java).isDeviceSecure
                        }
                    return rustVaultSession(
                        dispatcher,
                        VaultFileAccess({ files.prepare().absolutePath }, files::protectFiles),
                        storage,
                        { readVaultBootTime(host) },
                        storage::retire,
                    )
                }
                val first = newSession()
                try {
                    runBlocking {
                        assertEquals(VaultEntry.CREATE, first.entry())
                        val created = first.createVault()
                        assertEquals(1uL, created.keyGeneration)
                        assertEquals(null, created.journal)
                        assertEquals(0, first.prepareJournal().journal?.size)
                        assertEquals("Device test", first.setVaultLabel("Device test").label)
                        assertEquals(2uL, first.rotateDek().keyGeneration)
                        val rotated = first.rotateRecipientSeed()
                        assertEquals(2uL, rotated.recipientGeneration)
                        assertEquals(1uL, rotated.retiringGeneration)
                    }
                } finally {
                    first.lockVault()
                }
                val next = newSession()
                try {
                    runBlocking {
                        assertEquals(VaultEntry.UNLOCK, next.entry())
                        val status = next.unlockVault()
                        assertEquals(0, status.journal?.size)
                        assertEquals(2uL, status.keyGeneration)
                        assertEquals(2uL, status.recipientGeneration)
                        assertEquals(1uL, status.retiringGeneration)
                        assertEquals("Device test", status.label)
                        assertEquals(status.keyGeneration, next.verifyRecipientSeed().keyGeneration)
                    }
                } finally {
                    next.lockVault()
                }
            }
        } finally {
            dispatcher.close()
            keys.removeTestKeys()
            assertTrue(root.deleteRecursively())
        }
    }

    /** Each key lives under a new test-only alias within the instrumentation UID. */
    private class TestKeys(private val namespace: String) : WrappingKeys {
        private val hardware = AndroidKeyStoreWrappingKeys()
        private val created = mutableSetOf<String>()

        override fun create(alias: String, policy: AccessPolicy): SecretKey {
            val scoped = "$namespace.$alias"
            created += scoped
            return hardware.create(scoped, policy)
        }

        override fun protectionOf(key: SecretKey): WrappingKeyProtection =
            hardware.protectionOf(key)

        override fun contains(alias: String): Boolean = hardware.contains("$namespace.$alias")

        override fun get(alias: String): SecretKey? = hardware.get("$namespace.$alias")

        override fun delete(alias: String) = hardware.delete("$namespace.$alias")

        fun removeTestKeys() = created.forEach(hardware::delete)
    }
}
