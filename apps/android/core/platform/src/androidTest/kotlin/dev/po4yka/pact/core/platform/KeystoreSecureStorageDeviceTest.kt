// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.Activity
import android.app.KeyguardManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import dev.po4yka.pact.core.ffi.rustPactCore
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The activity of the system prompt. */
class PromptTestActivity : Activity()

/**
 * The adapter with the real Android Keystore and the real system prompt.
 *
 * The device needs a secure lock screen (for example `adb shell locksettings set-pin 1111`), and a
 * person or a script answers each prompt (for example `adb shell input text 1111` and `adb shell
 * input keyevent 66`). These tests are not in the CI test jobs.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreSecureStorageDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var scenario: ActivityScenario<PromptTestActivity>
    private lateinit var storage: KeystoreSecureStorage
    private val secret = ByteArray(32) { (it * 7).toByte() }
    private val policy = AccessPolicy.USER_PRESENCE

    @Before
    fun setUp() {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        assumeTrue("The device needs a secure lock screen", keyguard.isDeviceSecure)
        scenario = ActivityScenario.launch(PromptTestActivity::class.java)
        var activity: Activity? = null
        scenario.onActivity { activity = it }
        storage =
            KeystoreSecureStorage(context, { activity }, "Pact test", "Confirm the test operation")
        storage.delete(SecretItem.STORAGE_PROBE)
    }

    @After
    fun tearDown() {
        if (::storage.isInitialized) storage.delete(SecretItem.STORAGE_PROBE)
        if (::scenario.isInitialized) scenario.close()
    }

    private fun rejection(call: () -> Unit): PactErrorCategory =
        try {
            call()
            throw AssertionError("the call did not throw")
        } catch (exception: PactCoreException) {
            exception.category
        }

    @Test
    fun protectOpenAndDeleteWithThePrompt() {
        val level = storage.protect(SecretItem.STORAGE_PROBE, policy, secret)
        assertNotEquals(ProtectionLevel.KEYCHAIN, level)
        assertArrayEquals(secret, storage.open(SecretItem.STORAGE_PROBE, policy))
        storage.delete(SecretItem.STORAGE_PROBE)
        assertNull(storage.open(SecretItem.STORAGE_PROBE, policy))
    }

    @Test
    fun theFileIsInTheNoBackupDirectory() {
        storage.protect(SecretItem.STORAGE_PROBE, policy, secret)
        val file = File(context.noBackupFilesDir, "secure-storage/storage-probe.bin")
        assertEquals(true, file.isFile)
    }

    @Test
    fun aMissingItemAndAnUnsupportedPolicyNeedNoPrompt() {
        assertNull(storage.open(SecretItem.STORAGE_PROBE, policy))
        assertEquals(
            PactErrorCategory.UNSUPPORTED_CAPABILITY,
            rejection { storage.open(SecretItem.STORAGE_PROBE, AccessPolicy.CURRENT_BIOMETRY) },
        )
    }

    @Test
    fun aStoredPolicyThatDiffersIsRejected() {
        storage.protect(SecretItem.STORAGE_PROBE, policy, secret)
        val file = File(context.noBackupFilesDir, "secure-storage/storage-probe.bin")
        val bytes = file.readBytes()
        bytes[1] = AccessPolicy.CURRENT_BIOMETRY.code()
        file.writeBytes(bytes)
        assertEquals(
            PactErrorCategory.STORAGE_FAILURE,
            rejection { storage.open(SecretItem.STORAGE_PROBE, policy) },
        )
    }

    @Test
    fun theRustProbePassesThroughTheKeystore() {
        val executor = Executors.newSingleThreadExecutor()
        val level =
            try {
                runBlocking {
                    rustPactCore(executor.asCoroutineDispatcher())
                        .probeSecureStorage(storage, policy)
                }
            } finally {
                executor.shutdown()
            }
        assertNotEquals(ProtectionLevel.SOFTWARE, level)
    }
}
