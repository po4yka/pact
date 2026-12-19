// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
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
        compose.onNodeWithText("Request history").assertDoesNotExist()
        assertEquals(0, prompts)
        compose.onNodeWithText("Open saved contacts").performClick()
        compose.onNodeWithText("Request history").assertIsDisplayed()
        assertEquals(1, prompts)
        compose.onRoot().captureRoboImage("src/test/screenshots/saved_contacts.png")
        compose.runOnIdle { model.lock() }
        compose.onNodeWithText("Request history").assertDoesNotExist()
        compose.onNodeWithText("Open saved contacts").assertIsDisplayed()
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
