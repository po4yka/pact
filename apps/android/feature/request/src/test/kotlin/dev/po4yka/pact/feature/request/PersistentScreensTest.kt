// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PaymentField
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        var opened = 0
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
            Themed { RequestsHost(model, directory = true, openRequests = { opened++ }) }
        }
        compose
            .onNode(hasContentDescription("Request history", substring = true))
            .assertDoesNotExist()
        assertEquals(0, prompts)
        compose.onNodeWithText("Unlock contacts and requests").performClick()
        compose
            .onNode(hasContentDescription("Request history", substring = true))
            .assertIsDisplayed()
        assertEquals(1, prompts)
        compose.onNode(hasContentDescription("Request history (0)")).assertIsDisplayed()
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        compose.onAllNodes(hasText("Phone") and sensitive).assertCountEquals(2)
        compose.onNode(hasText("A") and sensitive, useUnmergedTree = true).assertExists()
        listOf("Phone · A", "Phone · B").forEach { target ->
            compose
                .onNode(
                    hasContentDescription("Contact details and history · $target") and sensitive,
                )
                .assertIsDisplayed()
        }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/saved_contacts.png")
        compose.onNodeWithText("Block this device").assertDoesNotExist()
        compose
            .onNode(hasContentDescription("Open requests · Phone · B"))
            .performScrollTo()
            .performClick()
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(directory.second, model.book.value?.selected)
        }
        compose.runOnIdle { model.lock() }
        compose
            .onNode(hasContentDescription("Request history", substring = true))
            .assertDoesNotExist()
        compose.onNodeWithText("Unlock contacts and requests").assertIsDisplayed()
    }

    @Test
    fun trialGuideOffersTheDirectoryWithoutUnlockingIt() {
        var opened = false
        compose.setContent {
            Themed { PhoneLossGuide(true) { opened = true } }
        }
        compose
            .onNodeWithText("If you lose your phone")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Prepare in advance").assertIsDisplayed()
        compose.onNodeWithText("I have a new phone").assertIsDisplayed()
        compose.onNodeWithText("My phone is lost").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/phone_loss.png")
        assertEquals(false, opened)
        compose.onNodeWithText("Open Contacts").performClick()
        assertEquals(true, opened)
    }

    @Test
    @Config(qualifiers = "w320dp-h740dp-xxhdpi")
    fun aLongAccountWrapsWithoutChangingTheInput() {
        val account = "GE29NB0000000101904917123456789012"
        compose.setContent {
            Themed {
                PaymentScreen(
                    preview = { error("The draft was not submitted") },
                    diagnose = { error("The draft was not submitted") },
                    close = {},
                )
            }
        }
        val field = compose.onNodeWithText("Account")
        field.performScrollTo()
        val height = field.fetchSemanticsNode().boundsInRoot.height
        field.performTextInput(account)
        field.performImeAction()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithText(account).assertIsDisplayed()
        assertTrue(field.fetchSemanticsNode().boundsInRoot.height > height)
        compose.onRoot().captureRoboImage("src/test/screenshots/payment_long_account.png")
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
        compose
            .onNodeWithText("Review details")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Review details").assertIsEnabled()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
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
                    diagnose = { error("Unexpected diagnosis for a valid draft") },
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
        compose.onNodeWithText("Sign payment request").assertDoesNotExist()
        compose.onRoot().captureRoboImage("src/test/screenshots/payment_preview.png")
    }

    @Test
    fun aGroupedAccountIsCheckedAndSentWithoutSpaces() {
        val accounts = mutableListOf<String>()
        val editor = PaymentEditor()
        compose.setContent {
            Themed {
                PaymentScreen(
                    editor,
                    preview = {
                        accounts += it.account
                        CLAIM
                    },
                    diagnose = { error("Unexpected diagnosis for a valid draft") },
                    close = {},
                    contact = "Dana",
                    send = { draft, _ -> accounts += draft.account },
                )
            }
        }
        compose.onNodeWithText("Account").performTextInput("DE89 3704 0044 ")
        compose.onNodeWithText("Review details").performScrollTo().performClick()
        compose.onNodeWithText("Sign payment request").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("DE8937040044", "DE8937040044"), accounts) }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RevocationDialogTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    @Test
    fun theVerifiedTargetIsShownBeforeBlockingEitherPhone() {
        val directory = Directory()
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model, directory = true) }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.previewRevocation(byteArrayOf(1)) }
        val dialog = hasAnyAncestor(isDialog())
        compose.onNode(dialog and hasText("Phone")).assertIsDisplayed()
        compose.onNode(dialog and hasText("B")).assertIsDisplayed()
        compose.onNode(dialog and hasText("A")).assertDoesNotExist()
        compose.onNode(dialog and hasText("Cancel")).performClick()
        compose.runOnIdle { assertEquals(2, model.book.value?.devices?.size) }
        compose.runOnIdle { model.previewRevocation(byteArrayOf(1)) }
        compose.onNode(dialog and hasText("Block this device")).performClick()
        compose.runOnIdle { assertEquals(listOf(directory.first), model.book.value?.devices) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun contactHistoryAndTheAccessLabelStayPrivateUntilLock() {
        val directory = Directory()
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model, directory = true) }
        }
        compose.runOnIdle { model.unlock() }
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        compose
            .onNode(hasContentDescription("Contact details and history · Phone · A") and sensitive)
            .performClick()
        compose
            .onNode(hasText("Standard requests") and sensitive, useUnmergedTree = true)
            .assertExists()
        compose.onNodeWithText("History for this device").performClick()
        compose.onNode(hasText("Phone · A") and sensitive, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Clear completed entries").assertDoesNotExist()
        compose.runOnIdle { model.lock() }
        compose.onNodeWithText("Phone · A", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aLargeDirectoryKeepsTheLockVisibleAndPausedContactsUnavailable() {
        val directory =
            object : PersistentRequests by Directory() {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun contacts() =
                    List(100) {
                            SavedContact(
                                byteArrayOf(it.toByte()),
                                "Phone",
                                it.toString(),
                                access =
                                    if (it == 0) ContactAccess.Paused else ContactAccess.Ordinary,
                                rotationPending = it == 1,
                            )
                        }
                        .toImmutableList()
            }
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model, directory = true, onEndSession = model::lock) }
        }
        compose.runOnIdle { model.unlock() }
        listOf("0", "1").forEach { paused ->
            compose
                .onNode(hasScrollToNodeAction())
                .performScrollToNode(
                    hasContentDescription("Contact details and history · Phone · $paused"),
                )
            compose
                .onNode(hasContentDescription("Open requests · Phone · $paused"))
                .assertDoesNotExist()
            compose.onAllNodesWithText("Paused on this device").onLast().assertIsDisplayed()
        }
        compose.onNode(hasContentDescription("Lock contacts")).assertIsDisplayed().performClick()
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Lock contacts")).performClick()
        compose.onNodeWithText("Unlock contacts and requests").assertIsDisplayed()
    }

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
        val tools =
            TransferSlots(
                tools = { _, _ -> },
                manage = { _, _ -> },
                recoveryKey = { _, _ -> },
                resume = { _, _ -> },
                trust = { _, _ -> },
                send = {},
                revoke = { code, modifier -> Text(code, modifier) },
            )
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model, directory = true, transfers = tools) }
        }
        compose.onNodeWithText("Unlock contacts and requests").performClick()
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
        compose.onNodeWithText(RevocationText.encode(byteArrayOf(7))).assertIsDisplayed()
    }
}
