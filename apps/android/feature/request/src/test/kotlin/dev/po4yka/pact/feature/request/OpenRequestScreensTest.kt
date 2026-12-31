// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.ContactDetail
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.FactStatus
import dev.po4yka.pact.core.ffi.FactSubject
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.ResultFact
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private val NUMBER =
    RequestTerms.DetailsConfirmation(ContactDetail.PhoneNumber("+995\u202F555000111"))
private val OPINION = RequestTerms.PaymentOpinion(CLAIM, "A bank officer")

/** The screens of the request types of ADR-053. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1800dp-xxhdpi")
class OpenRequestScreensTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private fun capture(name: String) {
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/$name.png")
    }

    @Test
    fun aCheckedNumberShowsBeforeTheSignature() {
        val editor = DetailsEditor().apply { edit("+995 555 000 111") }
        runBlocking { editor.check { NUMBER } }
        compose.setContent {
            Themed { DetailsScreen(editor, "Boris", false, { NUMBER }, { _, _ -> }, {}) }
        }
        capture("details_checked")
    }

    @Test
    fun aCheckedOpinionShowsWhoAsks() {
        val editor = PaymentEditor(opinion = true)
        editor.editRequester("A bank officer")
        editor.edit(
            PaymentInput(
                "25000",
                "GEL",
                "Boris Ivanov",
                "GE29NB0000000101904917",
                "Rent for December 2026",
            ),
        )
        runBlocking { editor.check({ null }, { OPINION }) }
        compose.setContent {
            Themed {
                PaymentScreen(
                    editor,
                    { OPINION },
                    { null },
                    {},
                    contact = "Boris",
                    send = { _, _ -> },
                )
            }
        }
        capture("opinion_checked")
    }

    @Test
    fun theReviewOfAnOpinionAsksForAnObjection() {
        compose.setContent {
            Themed {
                RequestScreen(
                    model(request(terms = OPINION)),
                    DecisionState.Reviewing,
                    NO_ACTIONS,
                )
            }
        }
        compose.onNodeWithText("Do you object to this transfer?").assertIsDisplayed()
        capture("review_opinion")
        compose
            .onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("can show your answer to others", substring = true))
    }

    @Test
    fun theReviewOfANumberAsksWhetherItIsYours() {
        compose.setContent {
            Themed {
                RequestScreen(
                    model(request(terms = NUMBER)),
                    DecisionState.Reviewing,
                    NO_ACTIONS,
                )
            }
        }
        compose.onNodeWithText("Is this your phone number?").assertIsDisplayed()
        capture("review_details")
        compose
            .onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("can show your approval to others", substring = true))
    }

    @Test
    fun anOpinionWithoutAnObjectionKeepsItsLimit() {
        val meaning = FactSubject.Meaning(RequestKind.PaymentOpinion, Decision.Approve)
        val result =
            ResponseResult(
                facts = persistentListOf(ResultFact(meaning, FactStatus.Confirmed)),
                headline = null,
                decision = Decision.Approve,
            )
        compose.setContent { Themed { ResultScreen(result, {}, terms = OPINION) } }
        capture("result_opinion")
    }
}
