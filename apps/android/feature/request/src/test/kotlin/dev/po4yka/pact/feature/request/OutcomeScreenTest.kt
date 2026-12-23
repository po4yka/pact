// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.FactStatus
import dev.po4yka.pact.core.ffi.FactSubject
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.KeyData
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.ResultFact
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SignedAnswer
import java.time.Duration
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class OutcomeScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        state: DecisionState,
        dark: Boolean = false,
        model: ReviewModel = model(),
        actions: DecisionActions = NO_ACTIONS,
    ) {
        compose.setContent { Themed(dark) { RequestScreen(model, state, actions) } }
    }

    @Test
    fun theScreenUnderTheSecondPromptNamesTheStep() {
        show(DecisionState.Authorizing(Decision.Approve, AuthorizationStep(2, 2)))
        compose.onNodeWithText("Step 2 of 2").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/authorizing_step.png")
    }

    @Test
    fun aStepCountOtherThanTwoShowsNoStep() {
        show(DecisionState.Authorizing(Decision.Approve, AuthorizationStep(2, 3)))
        compose.onNodeWithText("Waiting for device authorization").assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodes(hasText("Step ", substring = true)).fetchSemanticsNodes().size,
        )
        compose.onRoot().assertAccessible()
    }

    @Test
    fun theNoteAboutTheDeadlineIsBetweenReviewAgainAndDone() {
        show(DecisionState.Failed(DecisionFailure.Cancelled))
        fun top(text: String): Float =
            compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        val review = top("Review again")
        val note = top("You can review the request again while it is open.")
        val done = top("Done")
        assertTrue("The note is under Review again", review < note)
        assertTrue("The note is above Done", note < done)
        compose.onRoot().assertAccessible()
    }

    @Test
    fun aCancelledPromptSaysThatPactSentNoAnswerAndOffersTheReviewAgain() {
        show(DecisionState.Failed(DecisionFailure.Cancelled))
        compose.onNodeWithText("Authorization canceled").assertIsDisplayed()
        compose.onNodeWithText("Pact sent no answer.").assertIsDisplayed()
        compose.onNodeWithText("Review again").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_cancelled.png")
    }

    @Test
    fun doneOfAFailureRunsTheCloseAction() {
        var closed = 0
        show(
            DecisionState.Failed(DecisionFailure.Cancelled),
            actions = NO_ACTIONS.copy(close = { closed += 1 }),
        )
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, closed)
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun aFailureAtLargeTextKeepsBothActions() {
        RuntimeEnvironment.setFontScale(2f)
        show(DecisionState.Failed(DecisionFailure.Cancelled))
        compose.onNodeWithText("Review again").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_cancelled_large.png")
    }

    @Test
    fun aFailureWithoutARequestToPrepareHidesTheReviewAgain() {
        show(
            DecisionState.Failed(DecisionFailure.Cancelled),
            actions = NO_ACTIONS.copy(reviewable = false),
        )
        compose.onNodeWithText("Authorization canceled").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodes(hasTextExactly("Review again")).fetchSemanticsNodes().size,
        )
        compose.onRoot().assertAccessible()
    }

    @Test
    fun anExpiredRequestOffersOnlyDone() {
        show(
            DecisionState.Failed(DecisionFailure.Expired),
            model = model(request(expiresIn = Duration.ofMinutes(-1))),
        )
        compose
            .onNodeWithText(
                "The deadline passed before the answer was ready. Ask the requester for a new request.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodes(hasTextExactly("Review again")).fetchSemanticsNodes().size,
        )
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_expired.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianLockoutFailure() {
        show(DecisionState.Failed(DecisionFailure.Lockout), dark = true)
        compose.onNodeWithText("Подтверждение заблокировано").assertIsDisplayed()
        compose.onNodeWithText("Pact не отправил ответ.").assertIsDisplayed()
        compose.onNodeWithText("Готово").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_lockout_ru_dark.png")
    }

    @Test
    fun aSignedDeclineIsNeutralAndAsksToSendTheAnswer() {
        show(DecisionState.Signed(SignedAnswer(byteArrayOf(1), Decision.Decline)))
        compose.onNodeWithText("You declined this request").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Answer signed. Send it to the requester.",
            )
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/signed_decline.png")
    }

    /**
     * The `Uncertain` operation state (docs/DESIGN.md §3.3): the screen says that Pact cannot
     * confirm the result. It shows no success and no "Review again".
     */
    @Test
    fun anUnknownOutcomeWithoutStorageDoesNotOfferHistory() {
        show(DecisionState.Failed(DecisionFailure.OutcomeUnknown))
        compose.onNodeWithText("Check the request history", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Review again").assertDoesNotExist()
    }

    @Test
    fun anUnknownOutcomeIsNotShownAsSuccess() {
        show(
            DecisionState.Failed(DecisionFailure.OutcomeUnknown),
            actions = NO_ACTIONS.copy(hasHistory = true),
        )
        compose.onNodeWithText("Result unknown").assertIsDisplayed()
        compose
            .onNodeWithText("Pact cannot confirm whether the answer was saved.", substring = true)
            .assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodes(hasTextExactly("Review again")).fetchSemanticsNodes().size,
        )
        assertEquals(
            0,
            compose.onAllNodes(hasTextExactly("Pact sent no answer.")).fetchSemanticsNodes().size,
        )
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_unknown.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianUnknownOutcomeInTheDark() {
        show(
            DecisionState.Failed(DecisionFailure.OutcomeUnknown),
            dark = true,
            actions = NO_ACTIONS.copy(hasHistory = true),
        )
        compose.onNodeWithText("Результат неизвестен").assertIsDisplayed()
        compose.onNodeWithText("К запросам").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_unknown_ru_dark.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun anUnknownOutcomeAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(
            DecisionState.Failed(DecisionFailure.OutcomeUnknown),
            actions = NO_ACTIONS.copy(hasHistory = true),
        )
        compose.onNodeWithText("Back to requests").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_unknown_large.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianExpiredRequestInTheDark() {
        show(
            DecisionState.Failed(DecisionFailure.Expired),
            dark = true,
            model = model(request(expiresIn = Duration.ofMinutes(-1))),
        )
        compose.onNodeWithText("Срок запроса истёк").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/failure_expired_ru_dark.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianStepUnderThePromptsInTheDark() {
        show(DecisionState.Authorizing(Decision.Approve, AuthorizationStep(2, 2)), dark = true)
        compose.onNodeWithText("Шаг 2 из 2").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/authorizing_step_ru_dark.png")
    }

    @Test
    fun theWaitForOnePromptHasNoStep() {
        show(DecisionState.Authorizing(Decision.Decline, null))
        compose.onNodeWithText("Waiting for device authorization").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/authorizing_waiting.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun theWaitAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(DecisionState.Authorizing(Decision.Decline, null))
        compose.onNodeWithText("Waiting for device authorization").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/authorizing_waiting_large.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun aSignedAnswerAtLargeTextKeepsBothActions() {
        RuntimeEnvironment.setFontScale(2f)
        show(DecisionState.Signed(SignedAnswer(byteArrayOf(1), Decision.Approve)))
        compose.onNodeWithText("Send the answer").assertIsDisplayed()
        compose.onNodeWithText("Back to requests").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/signed_send_large.png")
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class ResultScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun showResult(result: ResponseResult, dark: Boolean = false) {
        compose.setContent { Themed(dark) { ResultScreen(result, {}) } }
    }

    @Test
    fun theResultNamesTheContactAndTheRequest() {
        val contact = SavedContact(byteArrayOf(1), "Pixel 10", "1234 5678", localAlias = "Boris")
        compose.setContent {
            Themed {
                ResultScreen(
                    confirmedResult(claim = true),
                    {},
                    contact = contact,
                    kind = RequestKind.ClaimConfirmation,
                    terms = CLAIM,
                )
            }
        }
        listOf("Your request", "Boris", "Pixel 10", "1234 5678", CLAIM.amount, CLAIM.account)
            .forEach { compose.onNodeWithText(it).assertExists() }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_request.png")
    }

    @Test
    fun aConfirmedResultNamesTheAnswerAndKeepsTheFactOrder() {
        showResult(confirmedResult())
        assertEquals(
            2,
            compose
                .onAllNodes(hasTextExactly("The device answered the contact check"))
                .fetchSemanticsNodes()
                .size,
        )
        compose.onNodeWithText("The keys were verified in person").assertIsDisplayed()
        compose.onNodeWithText("The key data is current").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_confirmed.png")
    }

    @Test
    fun onlyTheConfirmedMeaningOfTheSameDecisionCanLead() {
        for (kind in RequestKind.entries) {
            for (answer in Decision.entries) {
                val meaning = ResultFact(FactSubject.Meaning(kind, answer), FactStatus.Confirmed)
                val response = ResponseResult(persistentListOf(meaning), null, answer)
                assertEquals(meaning, response.verifiedAnswer())
                assertEquals(null, response.copy(headline = 0).verifiedAnswer())
                assertEquals(null, response.copy(decision = null).verifiedAnswer())
                for (status in
                    listOf(FactStatus.Failed, FactStatus.NeedsAttention, FactStatus.NotChecked)) {
                    assertEquals(
                        null,
                        response
                            .copy(facts = persistentListOf(meaning.copy(status = status)))
                            .verifiedAnswer(),
                    )
                }
            }
        }
    }

    @Test
    fun aRejectedResultRepeatsTheFailedCheckFirst() {
        showResult(REJECTED_RESULT)
        assertEquals(null, REJECTED_RESULT.verifiedAnswer())
        val headline =
            compose.onAllNodes(hasTextExactly("The response is not from the permitted device"))
        assertEquals(2, headline.fetchSemanticsNodes().size)
        compose.onAllNodes(hasText("Pact did not check this")).fetchSemanticsNodes().let {
            assertEquals(3, it.size)
        }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_rejected.png")
    }

    @Test
    fun aDeferredApprovalShowsTheDelayAndClockWarningInTheHeadlineAndFact() {
        val fresh = FactSubject.Fresh(Freshness.Deferred, 10_800L)
        showResult(
            ResponseResult(
                facts =
                    persistentListOf(
                        ResultFact(fresh, FactStatus.NeedsAttention),
                        ResultFact(
                            FactSubject.Meaning(RequestKind.ContactCheck, Decision.Approve),
                            FactStatus.Confirmed,
                        ),
                    ),
                headline = 0,
                decision = Decision.Approve,
            ),
        )
        val warning =
            "The response came 3 hours after the request. Freshness depends on the clock of this device."
        assertEquals(2, compose.onAllNodes(hasText(warning)).fetchSemanticsNodes().size)
        compose.onNodeWithText("A fresh check is necessary").assertDoesNotExist()
        assertEquals(
            1,
            compose
                .onAllNodes(hasTextExactly("The device answered the contact check"))
                .fetchSemanticsNodes()
                .size,
        )
    }

    @Test
    fun failedKeyDataAndDisplayChecksHaveTheirOwnTexts() {
        showResult(
            ResponseResult(
                facts =
                    persistentListOf(
                        ResultFact(FactSubject.Keys(KeyData.Current), FactStatus.Failed),
                        ResultFact(FactSubject.TrustedDisplay, FactStatus.Failed),
                    ),
                headline = 0,
                decision = null,
            ),
        )
        compose.onAllNodes(hasText("The key data is not current")).fetchSemanticsNodes().let {
            assertEquals(2, it.size)
        }
        compose
            .onNodeWithText("The proof of what was shown could not be verified")
            .assertIsDisplayed()
    }

    @Test
    fun onlyAConfirmedDisplayProofIsShownAsVerified() {
        showResult(
            ResponseResult(
                facts =
                    persistentListOf(
                        ResultFact(FactSubject.TrustedDisplay, FactStatus.NeedsAttention),
                    ),
                headline = 0,
                decision = null,
            ),
        )
        compose
            .onAllNodes(hasText("The proof of what was shown could not be verified"))
            .onFirst()
            .assertIsDisplayed()
        assertEquals(
            0,
            compose
                .onAllNodes(hasText("Pact verified an additional proof of what the device showed"))
                .fetchSemanticsNodes()
                .size,
        )
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianDeferredDeclinedResult() {
        showResult(DEFERRED_DECLINED_RESULT, dark = true)
        compose.onNodeWithText("Ответ — отказ").assertDoesNotExist()
        compose.onNodeWithText("Устройство отклонило запрос").assertIsDisplayed()
        compose
            .onNodeWithText("Остановитесь.", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        compose
            .onNodeWithText(
                "Время от запроса до ответа: 3 часа 5 минут. Актуальность зависит от часов этого устройства.",
                substring = true,
            )
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_deferred_ru_dark.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun theResultAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        showResult(DEFERRED_DECLINED_RESULT)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_deferred_large.png")
    }

    @Test
    fun theDarkConfirmedResult() {
        showResult(confirmedResult(), dark = true)
        compose.onNodeWithText("The keys were verified in person").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_confirmed_dark.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianRejectedResult() {
        showResult(REJECTED_RESULT)
        compose.onNodeWithText("Ответ — согласие").assertDoesNotExist()
        compose.onNodeWithText("Ответ — отказ").assertDoesNotExist()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/result_rejected_ru.png")
    }
}
