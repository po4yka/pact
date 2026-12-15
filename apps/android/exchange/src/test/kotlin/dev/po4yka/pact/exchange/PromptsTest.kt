// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.Signature
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBiometricPrompt
import org.robolectric.shadows.ShadowDialog
import uniffi.approval_exchange.Authorization
import uniffi.approval_exchange.ExchangeException

@RunWith(AndroidJUnit4::class)
class PromptsTest {
    @Test
    fun cannotSignBeforeSystemConfirmationOrAfterRetirement() {
        val app: Application = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        Robolectric.buildActivity(ExchangeActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
            val native = AndroidNative(activity, true)
            assertThrows(ExchangeException.Rejected::class.java) { native.signConfirmation() }
            native.retire()
            assertThrows(ExchangeException.Cancelled::class.java) { native.signConfirmation() }
            val message = byteArrayOf(1, 2)
            assertThrows(ExchangeException.Cancelled::class.java) {
                native.signQuantum(message, Authorization(2u, 2u))
            }
            assertArrayEquals(byteArrayOf(0, 0), message)
        }
    }

    @Test
    fun retirementWinsOverAQueuedSystemSuccess() {
        val app: Application = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        Robolectric.buildActivity(ExchangeActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
            val prompts = Prompts(activity)
            val pending = CompletableFuture.runAsync {
                assertThrows(ExchangeException.Cancelled::class.java) {
                    prompts.authorize(
                        Signature.getInstance("SHA256withECDSA"),
                        R.string.authorize_classic,
                        "Authorization 1 of 2",
                    )
                }
            }
            val main = shadowOf(Looper.getMainLooper())
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (ShadowBiometricPrompt.getCurrentPrompt() == null && System.nanoTime() < end) {
                main.idle()
                Thread.yield()
            }
            assertNotNull(ShadowBiometricPrompt.getCurrentPrompt())
            ShadowBiometricPrompt.authenticateCurrentSessionSuccessfully()
            prompts.retire()
            main.idle()
            pending.get(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun separateConfirmationWindowsProtectContentAndFilterObscuredTouches() {
        val app: Application = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        Robolectric.buildActivity(ExchangeActivity::class.java).setup().use { controller ->
            val content = ComposeView(controller.get())
            content.setContent {
                DecisionDialog(
                    R.string.propose_vote,
                    "Remove test permission",
                    null,
                    true,
                    {},
                    {
                        error("Displaying the terms must never sign")
                    },
                )
            }
            controller.get().setContentView(content)
            content.createComposition()
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = checkNotNull(ShadowDialog.getLatestDialog())
            assertTrue(dialog.isShowing)
            val window = checkNotNull(dialog.window)
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            assertTrue(window.decorView.isAccessibilityDataSensitive)
            assertTrue(window.decorView.filterTouchesWhenObscured)
        }
    }

    @Test
    fun rejectsPausedAndRetiredSessionsEvenAfterResume() {
        val app: Application = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        Robolectric.buildActivity(ExchangeActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val window = activity.window
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            assertTrue(window.decorView.isAccessibilityDataSensitive)
            val prompts = Prompts(activity)
            val keyguard = shadowOf(activity.getSystemService(KeyguardManager::class.java))
            keyguard.setIsDeviceSecure(false)
            assertThrows(ExchangeException.Unavailable::class.java) { prompts.requireActive() }
            keyguard.setIsDeviceSecure(true)
            keyguard.setIsDeviceLocked(true)
            assertThrows(ExchangeException.Cancelled::class.java) { prompts.requireActive() }
            keyguard.setIsDeviceLocked(false)
            prompts.requireActive()
            controller.pause()
            assertThrows(ExchangeException.Cancelled::class.java) { prompts.requireActive() }
            prompts.retire()
            controller.resume()
            assertThrows(ExchangeException.Cancelled::class.java) { prompts.requireActive() }
        }
    }
}
