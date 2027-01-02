// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.po4yka.pact.core.designsystem.PactWindow
import dev.po4yka.pact.core.designsystem.WindowFold
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.KeyData
import dev.po4yka.pact.core.ffi.SignedAnswer
import dev.po4yka.pact.core.ffi.TrustState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private const val SHOTS = "src/test/screenshots"
/** Two frames: time for a state change and for the recomposition that reads it. */
private const val FRAMES = 32L
private const val CONFIRM_CLAIM = "I confirm I requested 25\u202F000.00\u00A0GEL"
private const val APPROVE_CLAIM = "Confirm that I asked for 25\u202F000.00\u00A0GEL"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1800dp-xxhdpi")
class ReviewScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private fun show(model: ReviewModel, state: DecisionState, dark: Boolean = false) {
        compose.setContent {
            Themed(dark) { RequestScreen(model, state, NO_ACTIONS) }
        }
    }

    @Test
    fun aContactCheckShowsItsPartsInTheOrderOfTheReview() {
        show(model(), DecisionState.Reviewing)
        compose.onNodeWithText("Anna").assertIsDisplayed()
        compose.onNodeWithText("Verified in person").assertIsDisplayed()
        compose
            .onNodeWithText("The device above asks for a contact check. Do you want to answer?")
            .assertIsDisplayed()
        compose.onNodeWithText("The request ends in 4 minutes").assertIsDisplayed()
        compose.onNodeWithText("Live request, open for up to 5 minutes").assertIsDisplayed()
        compose
            .onNodeWithText(
                isolated(request().requesterDevice) + " can show your approval to others",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Answer the contact check").assertIsEnabled()
        compose.onNodeWithText("Decline request").assertIsEnabled()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/review_contact_check.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp-xxhdpi")
    fun trialReviewKeepsTheFingerprintSeparateAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        val id = "01234567 89abcdef 01234567 89abcdef 01234567 89abcdef 01234567 89abcdef"
        show(
            model(request().copy(requester = id, requesterFingerprint = id)),
            DecisionState.Reviewing,
        )
        compose
            .onNodeWithText("The device above asks for a contact check. Do you want to answer?")
            .assertIsDisplayed()
        compose.onNodeWithText(id.filterNot(Char::isWhitespace)).assertIsDisplayed()
        compose
            .onNodeWithText(
                isolated(request().requesterDevice) + " can show your approval to others",
            )
            .assertExists()
        compose.onRoot().captureRoboImage("$SHOTS/review_fingerprint_large.png")
    }

    @Test
    fun aRemoteCheckDoesNotClaimInPersonVerification() {
        val request = request(requesterTrust = TrustState.Remote)
        show(
            model(request, ReviewContact(request.requesterDevice, request.requesterTrust)),
            DecisionState.Reviewing,
        )
        compose.onNodeWithText("Remote · Keys not checked in person").assertIsDisplayed()
        compose.onNodeWithText("Verified in person").assertDoesNotExist()
    }

    @Test
    fun anIntroducedRequesterHasNoInPersonVerificationBeforePaymentApproval() {
        val request = request(terms = CLAIM, requesterTrust = TrustState.Introduced)
        show(
            model(request, ReviewContact(request.requesterDevice, request.requesterTrust)),
            DecisionState.Reviewing,
        )
        compose
            .onNodeWithText("A linked phone introduced this contact.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Verified in person").assertDoesNotExist()
        compose.onNodeWithText(APPROVE_CLAIM).performScrollTo().assertIsEnabled()
    }

    @Test
    fun aClaimShowsTheFullTermsAsTheCoreFormattedThem() {
        show(
            model(
                request(
                    terms = CLAIM,
                    freshness = Freshness.Deferred,
                    expiresIn = Duration.ofDays(1),
                    prompts = 2,
                    firstApprovalCommitted = true,
                ),
            ),
            DecisionState.Reviewing,
        )
        compose.onNodeWithText("25\u202F000.00\u00A0GEL").assertIsDisplayed()
        compose.onNodeWithText("GE29 NB00 0000 0101 9049 17").assertIsDisplayed()
        compose.onNodeWithText("Answer by Dec 17, 2026", substring = true).assertIsDisplayed()
        compose
            .onNodeWithText(
                isolated(request().requesterDevice) + " can show your signed approval to others.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Your device asks you to confirm 2 times.").assertIsDisplayed()
        compose
            .onAllNodes(hasContentDescription("Georgian", substring = true, ignoreCase = true))
            .fetchSemanticsNodes()
            .let { assertEquals(1, it.size) }
        compose.onNodeWithText(APPROVE_CLAIM).performScrollTo().assertIsEnabled()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/review_claim.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1800dp-xxhdpi")
    fun theRussianClaimUsesTheSameCriticalValues() {
        show(model(request(terms = CLAIM, prompts = 2)), DecisionState.Reviewing)
        compose.onNodeWithText("Вы просили об этом переводе?").assertIsDisplayed()
        compose.onNodeWithText("Запрос истекает через 4 мин.").assertIsDisplayed()
        compose
            .onNodeWithText("Подтвердить свою просьбу о переводе 25\u202F000.00\u00A0GEL")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/review_claim_ru.png")
    }

    @Test
    fun theDarkClaimKeepsTheSameContent() {
        show(model(request(terms = CLAIM)), DecisionState.Reviewing, dark = true)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/review_claim_dark.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2600dp-xxhdpi")
    fun largeTextStacksTheDecisionsWithTheSameWidth() {
        RuntimeEnvironment.setFontScale(2f)
        show(model(request(terms = CLAIM)), DecisionState.Reviewing)
        val approve =
            compose
                .onNodeWithText(APPROVE_CLAIM)
                .performScrollTo()
                .fetchSemanticsNode()
                .boundsInRoot
        val decline = compose.onNodeWithText("Decline request").fetchSemanticsNode().boundsInRoot
        assertTrue(decline.top >= approve.bottom)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/review_claim_large.png")
    }

    /**
     * A spoofed request: the request names Anna, but it comes from an unknown device that is not
     * verified, and its key data is not current. The header shows the trust state, the warning
     * shows before the decisions, and the user can decline at once, with no confirmation step.
     */
    @Test
    fun aSpoofedRequestShowsTheTrustStateAndTheUserCanDeclineAtOnce() {
        val decisions = mutableListOf<Decision>()
        var state: DecisionState by mutableStateOf(DecisionState.Reviewing)
        val spoofed =
            model(
                request(terms = CLAIM, keyData = KeyData.NotCurrent),
                SPOOFED_CONTACT,
            )
        compose.setContent {
            Themed {
                RequestScreen(
                    spoofed,
                    state,
                    NO_ACTIONS.copy(
                        select = {
                            decisions += it
                            if (it == Decision.Decline) {
                                state = DecisionState.Authorizing(it, null)
                            }
                        },
                    ),
                )
            }
        }
        compose.onNodeWithText("Not verified").assertIsDisplayed()
        compose.onNodeWithText("Unknown device").assertIsDisplayed()
        compose.onNodeWithText("Key data may be out of date").performScrollTo().assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/review_spoofed.png")
        compose.onNodeWithText("Decline request").performScrollTo().assertHasClickAction()
        compose.onNodeWithText("Decline request").performClick()
        assertEquals(listOf(Decision.Decline), decisions)
        assertFalse(compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Waiting for device authorization").assertIsDisplayed()
    }

    /** The contact of the review comes from the trust state of the core, not from the caller. */
    @Test
    fun aReviewWhoseCoreTrustIsUnverifiedShowsNotVerifiedAndTheUserCanDecline() {
        val decisions = mutableListOf<Decision>()
        val review =
            ReviewModel(
                SPOOFED_REQUEST,
                ReviewContact(SPOOFED_REQUEST.requesterDevice, SPOOFED_REQUEST.requesterTrust),
            )
        compose.setContent {
            Themed {
                RequestScreen(
                    review,
                    DecisionState.Reviewing,
                    NO_ACTIONS.copy(select = { decisions += it }),
                )
            }
        }
        compose.onNodeWithText("Not verified").assertIsDisplayed()
        compose.onNodeWithText("Unknown device").assertIsDisplayed()
        compose.onNodeWithText("Decline request").performScrollTo().performClick()
        assertEquals(listOf(Decision.Decline), decisions)
    }

    @Test
    fun atTheDefaultTextSizeTheDecisionsShareOneRowWithTheSameWidth() {
        show(model(), DecisionState.Reviewing)
        val approve =
            compose
                .onNodeWithText("Answer the contact check")
                .performScrollTo()
                .fetchSemanticsNode()
                .boundsInRoot
        val decline = compose.onNodeWithText("Decline request").fetchSemanticsNode().boundsInRoot
        assertEquals(approve.top, decline.top)
    }

    @Test
    fun theReturnKeySelectsNoDecision() {
        val decisions = mutableListOf<Decision>()
        compose.setContent {
            Themed {
                RequestScreen(
                    model(),
                    DecisionState.Reviewing,
                    NO_ACTIONS.copy(select = { decisions += it }),
                )
            }
        }
        listOf("Answer the contact check", "Decline request").forEach { label ->
            compose.onNodeWithText(label).performScrollTo().requestFocus().performKeyInput {
                pressKey(Key.Enter)
                pressKey(Key.NumPadEnter)
            }
        }
        assertTrue(decisions.isEmpty())
    }

    /**
     * TalkBack starts the review at the contact header (docs/DESIGN.md §5.2): the header comes
     * before the close action of the top app bar and before each decision button.
     */
    @Test
    fun talkBackReadsTheContactHeaderFirst() {
        show(model(), DecisionState.Reviewing)
        val header = compose.onNodeWithText("Anna", useUnmergedTree = true).fetchSemanticsNode()
        val close =
            compose
                .onNodeWithContentDescription("Close the request", useUnmergedTree = true)
                .fetchSemanticsNode()
        val decline =
            compose.onNodeWithText("Decline request", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(readsBefore(header, close))
        assertTrue(readsBefore(header, decline))
    }

    /** After the decision, the screens keep the standard order: the top app bar comes first. */
    @Test
    fun theSignedAnswerKeepsTheTopAppBarFirst() {
        show(model(), DecisionState.Signed(SignedAnswer(byteArrayOf(1), Decision.Approve)))
        val close =
            compose
                .onNodeWithContentDescription("Close the request", useUnmergedTree = true)
                .fetchSemanticsNode()
        val send =
            compose.onNodeWithText("Send the answer", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(readsBefore(close, send))
    }

    @Test
    fun aPromptCountOtherThanTwoShowsNoPromptLine() {
        show(model(request(terms = CLAIM, prompts = 3)), DecisionState.Reviewing)
        compose.onNodeWithText(APPROVE_CLAIM).performScrollTo().assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText(PROMPT_LINE)).fetchSemanticsNodes().size)
        compose.onRoot().assertAccessible()
    }
}

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1800dp-xxhdpi")
class ConfirmationDialogTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private fun showConfirmation(model: ReviewModel, dark: Boolean = false) {
        compose.setContent {
            Themed(dark) { RequestScreen(model, DecisionState.Confirming, NO_ACTIONS) }
        }
    }

    /**
     * Gives the window of the dialog the focus, or takes it away, as the window manager does when
     * the step becomes visible or hidden. Robolectric gives no focus to a dialog window by itself.
     *
     * The helper sends the snapshot notification itself. Compose sends it from a dispatcher that
     * all tests in the JVM share. An earlier test can leave that dispatcher blocked, and then the
     * dialog does not see the new focus.
     */
    private fun focusDialog(focused: Boolean) {
        val root = checkNotNull(ShadowDialog.getLatestDialog().window).decorView.parent
        compose.runOnUiThread {
            root.javaClass
                .getMethod("windowFocusChanged", Boolean::class.javaPrimitiveType)
                .invoke(root, focused)
        }
        shadowOf(Looper.getMainLooper()).idle()
        compose.runOnUiThread { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(FRAMES)
    }

    @Test
    @Config(qualifiers = "w840dp-h720dp-mdpi")
    fun foldedConfirmationKeepsTheDecisionAndTermsOnTheSameSide() {
        compose.setContent {
            PactWindow(WindowFold(true, 360.dp, 400.dp)) {
                Themed { ConfirmationDialog(model(request(terms = CLAIM, prompts = 2)), {}, {}) }
            }
        }
        val title = compose.onNodeWithText("Did you request this transfer?")
        title.assertIsDisplayed()
        assertTrue(title.fetchSemanticsNode().boundsInWindow.left >= 400)
        val approve = compose.onNodeWithText(CONFIRM_CLAIM)
        approve.performScrollTo().assertIsDisplayed()
        assertTrue(approve.fetchSemanticsNode().boundsInWindow.left >= 400)
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        assertTrue(window.decorView.filterTouchesWhenObscured)
        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test
    fun theConfirmationStepIgnoresInputForOneSecondEachTimeItBecomesVisible() {
        compose.mainClock.autoAdvance = false
        var approved = 0
        compose.setContent {
            Themed {
                RequestScreen(
                    model(request(terms = CLAIM, prompts = 2)),
                    DecisionState.Confirming,
                    NO_ACTIONS.copy(confirm = { approved++ }),
                )
            }
        }
        compose.mainClock.advanceTimeBy(FRAMES)
        focusDialog(true)
        val approve = compose.onNode(hasText(CONFIRM_CLAIM) and hasAnyAncestor(isDialog()))
        approve.assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsEnabled()
        compose.onNodeWithText("Did you request this transfer?").assertIsDisplayed()
        compose.onNode(isDialog()).assertAccessible(exemptDisabledText = true)
        captureScreenRoboImage("$SHOTS/confirmation_claim_protected.png")
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS - 2 * FRAMES)
        approve.assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(2 * FRAMES)
        approve.assertIsEnabled()
        compose.onNode(isDialog()).assertAccessible()
        captureScreenRoboImage("$SHOTS/confirmation_claim.png")
        focusDialog(false)
        approve.assertIsNotEnabled()
        focusDialog(true)
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS - 2 * FRAMES)
        approve.assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(2 * FRAMES)
        approve.performClick()
        compose.mainClock.advanceTimeBy(FRAMES)
        assertEquals(1, approved)
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1800dp-xxhdpi")
    fun theRussianConfirmationStep() {
        compose.mainClock.autoAdvance = false
        showConfirmation(model())
        compose.mainClock.advanceTimeBy(FRAMES)
        focusDialog(true)
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS + FRAMES)
        compose.onNodeWithText("Вы отвечаете на проверку контакта.").assertIsDisplayed()
        compose.onNode(isDialog()).assertAccessible()
        captureScreenRoboImage("$SHOTS/confirmation_contact_check_ru.png")
    }

    @Test
    fun theWindowOfTheConfirmationStepIsSecure() {
        showConfirmation(model())
        compose.waitForIdle()
        val flags = checkNotNull(ShadowDialog.getLatestDialog().window).attributes.flags
        assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test
    fun theConfirmationStepShowsThePromptLineForTwoPrompts() {
        showConfirmation(model(request(terms = CLAIM, prompts = 2)))
        compose.waitForIdle()
        compose.onNode(hasText(PROMPT_LINE) and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun theConfirmationStepShowsNoPromptLineForThreePrompts() {
        compose.mainClock.autoAdvance = false
        showConfirmation(model(request(terms = CLAIM, prompts = 3)))
        compose.mainClock.advanceTimeBy(FRAMES)
        focusDialog(true)
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS + FRAMES)
        compose.onNode(hasText(CONFIRM_CLAIM) and hasAnyAncestor(isDialog())).assertIsEnabled()
        assertEquals(0, compose.onAllNodes(hasText(PROMPT_LINE)).fetchSemanticsNodes().size)
        compose.onNode(isDialog()).assertAccessible()
    }

    @Test
    fun theConfirmationStepReadsTheAmountWithTheNameOfItsCurrency() {
        showConfirmation(model(request(terms = CLAIM)))
        compose.waitForIdle()
        compose
            .onNode(
                hasContentDescription("Georgian lari", substring = true, ignoreCase = true) and
                    hasAnyAncestor(isDialog()),
                useUnmergedTree = true,
            )
            .assertExists()
    }

    @Test
    fun theDarkConfirmationStep() {
        compose.mainClock.autoAdvance = false
        showConfirmation(model(request(terms = CLAIM, prompts = 2)), dark = true)
        compose.mainClock.advanceTimeBy(FRAMES)
        focusDialog(true)
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS + FRAMES)
        compose.onNode(hasText(CONFIRM_CLAIM) and hasAnyAncestor(isDialog())).assertIsEnabled()
        compose.onNode(isDialog()).assertAccessible()
        captureScreenRoboImage("$SHOTS/confirmation_claim_dark.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h740dp-xxhdpi")
    fun thePayeeIsVisibleBeforeScrollingAtLargeTextOnANarrowPhone() {
        checkRussianTerms("320")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h850dp-xxhdpi")
    fun thePayeeIsVisibleBeforeScrollingAtLargeText() {
        checkRussianTerms("390")
    }

    private fun checkRussianTerms(width: String) {
        RuntimeEnvironment.setFontScale(2f)
        compose.mainClock.autoAdvance = false
        showConfirmation(model(request(terms = CLAIM, prompts = 2)))
        compose.mainClock.advanceTimeBy(FRAMES)
        focusDialog(true)
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS + FRAMES)
        val dialog = hasAnyAncestor(isDialog())
        compose.onNode(hasText("Boris Ivanov") and dialog).assertIsDisplayed()
        val approve =
            compose.onNode(
                hasText("Подтверждаю свою просьбу о переводе 25\u202F000.00\u00A0GEL") and dialog,
            )
        approve.assertIsDisplayed().assertIsEnabled()
        compose.onNode(isDialog()).assertAccessible()
        captureScreenRoboImage("$SHOTS/confirmation_ru_large_$width.png")
        compose.mainClock.autoAdvance = true
        compose
            .onNode(hasText("GE29 NB00 0000 0101 9049 17") and dialog)
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Отмена").assertIsDisplayed()
        approve.assertIsDisplayed()
    }

    /** At a font scale of 2 the terms scroll, and both actions of the step stay on the screen. */
    @Test
    fun theConfirmationStepAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        compose.mainClock.autoAdvance = false
        showConfirmation(model(request(terms = CLAIM, prompts = 2)))
        compose.mainClock.advanceTimeBy(FRAMES)
        focusDialog(true)
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS + FRAMES)
        compose.onNode(hasText(CONFIRM_CLAIM) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNode(isDialog()).assertAccessible()
        captureScreenRoboImage("$SHOTS/confirmation_claim_large.png")
    }
}

private const val PROMPT_LINE = "Your device asks you to confirm 2 times."

/**
 * True when TalkBack reads [first] before [second]. The order follows the rule of Compose: at the
 * lowest common ancestor, the child with the smaller traversal index comes first, then the child
 * that is higher on the screen. The helper does not model rows of nodes side by side. Neither node
 * can be an ancestor of the other.
 */
private fun readsBefore(first: SemanticsNode, second: SemanticsNode): Boolean {
    val firstPath = generateSequence(first) { it.parent }.toList().asReversed()
    val secondPath = generateSequence(second) { it.parent }.toList().asReversed()
    val split = firstPath.indices.firstOrNull { firstPath[it].id != secondPath.getOrNull(it)?.id }
    require(split != null && split < secondPath.size) {
        "One node is an ancestor of the other."
    }
    val a = firstPath[split]
    val b = secondPath[split]
    val indexA = a.config.getOrNull(SemanticsProperties.TraversalIndex) ?: 0f
    val indexB = b.config.getOrNull(SemanticsProperties.TraversalIndex) ?: 0f
    return if (indexA != indexB) indexA < indexB else a.boundsInRoot.top < b.boundsInRoot.top
}
