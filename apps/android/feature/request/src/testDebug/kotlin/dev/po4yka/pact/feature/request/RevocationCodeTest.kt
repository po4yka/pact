// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.CAMERA
import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.EmergencyExport
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FINGERPRINT = "2abb36f176f54a939dff487d7f9d6ac152daa354a0cad8848b696dce99ee1186"
private const val WARNING = "Anyone with this code can revoke this device"
private const val PRINT = "Save printable emergency copy"
private const val SAVE = "Save a .pact file"
private const val SHARE_CODE = "Share code for safekeeping"
private const val SHARE_FILE = "Share a .pact file"
private const val SHOW = "Send via Bluetooth · Show code"
private const val SCAN = "Send to Android · Scan code"
private const val ERROR = "Could not read the fingerprint of this phone."

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1400dp-xxhdpi")
class RevocationCodeTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private val launched = mutableListOf<Any?>()
    private val registry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                launched += if (input is Array<*>) input.toList() else input
            }
        }
    private val owner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry = registry
        }
    private val copied = mutableListOf<List<Byte>>()
    private val engine =
        object : PersistentRequests by Directory(), EmergencyExport {
            override suspend fun emergencyCopy(event: ByteArray): ByteArray {
                copied += event.toList()
                throw RequestException(RequestFailure.Stale)
            }
        }
    private lateinit var model: InboxModel

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) = compose.setContent {
        val scope = rememberCoroutineScope()
        model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
        CompositionLocalProvider(
            LocalActivityResultRegistryOwner provides owner,
            LocalLayoutDirection provides direction,
        ) {
            Themed {
                RevocationCodeScreen(
                    model,
                    RadioUi(::fakeQrMatrix, PLACEHOLDER_SCANNER),
                    RevocationText.encode(byteArrayOf(1)),
                    identify = { FINGERPRINT },
                )
            }
        }
    }

    private fun choose(row: String) {
        compose.onNodeWithText(row).performClick()
        compose.waitForIdle()
    }

    @Test
    fun theScreenHasEachWayAndNoComparison() {
        show()
        compose.assertOrder(
            WARNING,
            "Save the code",
            PRINT,
            SAVE,
            SHARE_CODE,
            "Send the file",
            SHARE_FILE,
            SHOW,
            SCAN,
            "This phone",
            "Device fingerprint",
            "After you print the copy, open Contacts → Manage devices and recovery → " +
                "Scan emergency copy. Scan all codes and check this fingerprint.",
            "If you lose your phone",
        )
        compose.onNodeWithText("compare", substring = true, ignoreCase = true).assertDoesNotExist()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_code.png")
    }

    @Test
    fun theLargeFingerprintNamesThisPhone() {
        show()
        compose
            .onNodeWithContentDescription("Show device fingerprint in large text · This phone")
            .performClick()
        compose.onNode(hasText("This phone") and hasAnyAncestor(isDialog())).assertIsDisplayed()
    }

    /** The rows of the file explain the carrier before the first transfer. */
    @Test
    fun theFirstTransferExplainsTheCarrier() {
        show()
        for (row in listOf(SAVE, SHARE_FILE, SHOW, SCAN)) {
            choose(row)
            compose.onNode(isDialog()).assertIsDisplayed()
            compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        }
        compose.runOnIdle { assertTrue(launched.isEmpty()) }
    }

    @Test
    fun eachRowStartsItsOwnTransfer() {
        show()
        compose.runOnIdle { model.markCarrierExplained() }
        choose(SAVE)
        assertEquals("Pact.pact", launched.last())
        choose(SHOW)
        assertTrue(CAMERA !in launched.last() as List<*>)
        choose(SCAN)
        assertTrue(CAMERA in launched.last() as List<*>)
        assertEquals(3, launched.size)
    }

    /** The save starts only after the user reads the warning about the pages. */
    @Test
    fun thePrintedCopyAsksBeforeTheSave() {
        show()
        choose(PRINT)
        assertTrue(launched.isEmpty())
        val inDialog = hasAnyAncestor(isDialog())
        compose.onNode(hasText("trusted printer", substring = true) and inDialog).assertExists()
        compose.onNode(hasText(PRINT) and hasClickAction() and inDialog).performClick()
        compose.runOnIdle { assertEquals(listOf<Any?>("Pact.pdf"), launched) }
    }

    @Test
    fun theCodeGoesOutAsFullText() {
        show()
        choose(SHARE_CODE)
        val chooser =
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(
            RevocationText.encode(byteArrayOf(1)),
            send?.getStringExtra(Intent.EXTRA_TEXT),
        )
    }

    /** The host opens the screen after the signature. The core gets the signed event. */
    @Test
    fun aFingerprintThatDoesNotLoadShowsAnError() {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            val transfers = transferSlots(model, null, {}, platform, TransferHaptics(true) {})
            Themed { RequestsHost(model, directory = true, transfers = transfers) }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.exportRevocation() }
        compose.onNodeWithText("Revocation code").assertIsDisplayed()
        compose.onNodeWithText(ERROR).assertIsDisplayed()
        compose.onNodeWithText("Device fingerprint").assertDoesNotExist()
        compose.onNodeWithText("After you print", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(listOf<Byte>(7)), copied) }
        compose.runOnIdle { model.back() }
        compose.onNodeWithText("Revocation code").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w390dp-h1400dp-xxhdpi")
    fun theScreenFromRightToLeft() {
        show(LayoutDirection.Rtl)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_code_rtl.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h2800dp-xxhdpi", fontScale = 2f)
    fun theScreenWithLargeRussianText() {
        show()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_code_ru_large.png")
    }
}
