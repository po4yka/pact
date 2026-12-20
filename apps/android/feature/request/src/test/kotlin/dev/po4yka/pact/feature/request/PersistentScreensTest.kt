// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.PaymentField
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class PersistentScreensTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun directoryRequiresAnExplicitUnlockAndHidesOnLock() {
        val directory = Directory()
        var prompts = 0
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model =
                remember(scope) {
                    InboxModel(
                        directory,
                        scope,
                        authorizeDirectory = {
                            prompts++
                            true
                        },
                    )
                }
            Themed { RequestsHost(model, directory = true) }
        }
        compose.onNodeWithText("Request history", substring = true).assertDoesNotExist()
        assertEquals(0, prompts)
        compose.onNodeWithText("Open saved contacts").performClick()
        compose.onNodeWithText("Request history", substring = true).assertIsDisplayed()
        assertEquals(1, prompts)
        compose.onNodeWithText("Request history (0)").assertIsDisplayed()
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        compose.onNode(hasText("Phone") and hasText("A") and sensitive).assertExists()
        compose.onNode(hasText("A") and sensitive, useUnmergedTree = true).assertExists()
        listOf("Phone · A", "Phone · B").forEach { target ->
            compose
                .onNode(hasContentDescription("Stop trusting this device · $target") and sensitive)
                .assertIsDisplayed()
        }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/saved_contacts.png")
        compose.runOnIdle { model.lock() }
        compose.onNodeWithText("Request history", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Open saved contacts").assertIsDisplayed()
    }

    @Test
    fun rejectedPaymentMovesFocusToTheReportedFieldWithoutClearingOtherFields() {
        compose.setContent {
            Themed {
                PaymentScreen(
                    preview = { throw RequestException(RequestFailure.Rejected) },
                    diagnose = { PaymentField.Account },
                    close = {},
                )
            }
        }
        compose.onNodeWithText("Payee").performTextInput("Dana")
        compose.onNodeWithText("Account").performTextInput("GE 29")
        compose.onNodeWithText("Review details").performScrollTo().performClick()
        compose.onNodeWithText("Account").assertIsFocused()
        compose.onNodeWithText("Enter 1 to 34", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Dana").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/payment_account_error.png")
    }

    @Test
    fun localPreviewShowsCheckedTermsAndNoSigningAction() {
        compose.setContent {
            Themed {
                PaymentScreen(
                    preview = {
                        assertEquals("25000", it.amount)
                        assertEquals(CLAIM.payeeName, it.beneficiary)
                        assertEquals(CLAIM.currencyCode, it.currency)
                        assertEquals(CLAIM.account.replace(" ", ""), it.account)
                        assertEquals(CLAIM.purpose, it.purpose)
                        CLAIM
                    },
                    close = {},
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/payment_draft.png")
        compose.onNodeWithText("Amount").performTextInput("25000")
        compose
            .onNodeWithText("Currency code", substring = true)
            .performTextInput(CLAIM.currencyCode)
        compose.onNodeWithText("Payee").performTextInput(CLAIM.payeeName)
        compose.onNodeWithText("Account").performTextInput(CLAIM.account.replace(" ", ""))
        compose.onNodeWithText("Purpose").performTextInput(CLAIM.purpose)
        compose.onNodeWithText("Review details").performClick()
        compose.onNodeWithText("Edit details").assertIsDisplayed()
        compose.onNodeWithText("Sign payment question").assertDoesNotExist()
        compose.onRoot().captureRoboImage("src/test/screenshots/payment_preview.png")
    }
}

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RevocationDialogTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    @Test
    fun theDeferredPromptNamesTheSelectedDeviceAndClosesOnSelectionChange() {
        val directory = Directory()
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model) }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.select(directory.first) }
        compose.runOnIdle { model.cancel() }
        compose.onNodeWithText("Send a 24-hour contact check").performClick()
        val identity = hasAnyAncestor(isDialog()) and hasText("Phone · A", substring = true)
        compose.onNode(identity).assertIsDisplayed()
        compose.runOnIdle { model.select(directory.second) }
        compose.onNode(identity).assertDoesNotExist()
    }

    @Test
    fun theLocalIdentityCanStillBeRevokedAfterTheLastPeerIsBlocked() {
        val directory = Directory()
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model, directory = true) }
        }
        compose.onNodeWithText("Open saved contacts").performClick()
        compose.runOnIdle { model.revoke(directory.first) }
        compose.runOnIdle { model.revoke(directory.second) }
        compose.onNodeWithText("Phone").assertDoesNotExist()
        compose.onNodeWithText("Prepare a revocation code").performClick()
        compose
            .onNode(
                hasText("Prepare a revocation code") and
                    hasAnyAncestor(isDialog()) and
                    hasClickAction(),
            )
            .performClick()
        compose.onNodeWithText("Share code for safekeeping").assertIsDisplayed()
    }
}
