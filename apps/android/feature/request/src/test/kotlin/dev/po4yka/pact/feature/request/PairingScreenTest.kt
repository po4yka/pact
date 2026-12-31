// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.PairingStage
import dev.po4yka.pact.core.ffi.QrProgress
import dev.po4yka.pact.core.ffi.SavedContact
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val RU = "ru-rRU-w390dp-h1200dp-xxhdpi"
private const val RU_TALL = "ru-rRU-w390dp-h2400dp-xxhdpi"
private const val TALL = "w390dp-h2400dp-xxhdpi"

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class PairingScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private val taps = mutableListOf<String>()

    private val actions =
        PairingActions(
            start = { taps += "start" },
            join = { taps += "join" },
            scan = { taps += "scan" },
            scanned = { taps += "scanned" },
            showCode = { taps += "showCode" },
            cameraDenied = { taps += "denied" },
            cameraAllowed = { taps += "allowed" },
            confirm = { taps += "confirm" },
            done = { taps += "done" },
            startAgain = { taps += "again" },
            openSettings = { taps += "settings" },
            close = { taps += "close" },
        )

    private val contacts =
        listOf(
            SavedContact(byteArrayOf(1), "Pixel 9", "A", localAlias = "Anna"),
            SavedContact(byteArrayOf(2), "iPhone", "B"),
        )

    private fun show(
        step: PairingStep,
        dark: Boolean = false,
        person: PairingPerson = PairingPerson(),
    ) = show(PairingState(step, part = "Offer|A1|0"), dark, person)

    private fun show(
        state: PairingState,
        dark: Boolean = false,
        person: PairingPerson = PairingPerson(),
    ) {
        compose.setContent {
            Themed(dark) {
                PairingScreen(
                    state,
                    actions,
                    ::fakeQrMatrix,
                    PLACEHOLDER_SCANNER,
                    qrContext = EmptyCoroutineContext,
                    person = person,
                )
            }
        }
    }

    /** Selects [option] with no touch: the touch ripple does not use the test clock. */
    private fun select(option: String) {
        compose.onNodeWithText(option).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(option).assertIsSelected()
    }

    private fun shot(name: String) {
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/$name.png")
    }

    @Test
    fun theStartScreen() {
        show(PairingStep.Start)
        compose.onNodeWithText("Pair with a contact").assertIsDisplayed()
        compose.onNodeWithText("Who are you pairing with?").assertDoesNotExist()
        shot("pairing_start")
        compose.onNodeWithText("Show the first code").performClick()
        compose.onNodeWithText("Scan the first code").performClick()
        assertEquals(listOf("start", "join"), taps)
    }

    @Test
    fun theStartWithContactsNeedsAnAnswerThatNamesTheContact() {
        show(PairingStep.Start, person = PairingPerson(contacts))
        compose.onNodeWithText("Show the first code").assertIsNotEnabled()
        compose.onNodeWithText("Scan the first code").assertIsNotEnabled()
        select("A contact who has a new phone")
        compose.onNodeWithText("Show the first code").assertIsNotEnabled()
        select("Anna")
        compose
            .onNodeWithText("Pact blocks the earlier phone of “Anna”", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Show the first code").assertIsEnabled()
        shot("pairing_start_contacts")
        compose.onNodeWithText("A contact with the same phone").performClick()
        compose.onNodeWithText("Pact blocks", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Show the first code").assertIsNotEnabled()
        compose.onNodeWithText("iPhone").performClick()
        compose
            .onNodeWithText("replaces the earlier link with “iPhone”", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("A new contact").performClick()
        compose.onNodeWithText("iPhone").assertDoesNotExist()
        compose.onNodeWithText("Scan the first code").performClick()
        assertEquals(listOf("join"), taps)
    }

    @Test
    fun theFirstCodeOffersOnlyTheScan() {
        show(PairingStep.Show(pairingProgress(PairingStage.Offer)))
        compose.onNodeWithText("Show this code").assertIsDisplayed()
        compose.onNodeWithText("Code 1 of 5").assertIsDisplayed()
        compose.onNodeWithText("The other phone has scanned it").assertDoesNotExist()
        shot("pairing_show")
        compose.onNodeWithText("Scan the other code").performClick()
        assertEquals(listOf("scan"), taps)
    }

    @Test
    fun theLastCodeOffersTheOtherPhoneActionAndTheCloseButton() {
        show(PairingStep.Show(pairingProgress(PairingStage.Complete)))
        compose.onNodeWithText("Code 5 of 5").assertIsDisplayed()
        compose
            .onNodeWithText("This phone saved the contact.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Scan the other code").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close pairing").assertIsDisplayed()
        shot("pairing_show_last")
        compose.onNodeWithText("The other phone has scanned it").performClick()
        assertEquals(listOf("done"), taps)
    }

    @Test
    fun aWrongCodeIsExplainedAboveTheSameCode() {
        val step = PairingStep.Show(pairingProgress(PairingStage.Confirmation))
        show(PairingState(step, PairingNotice.Code, part = "Confirmation|A3|0"))
        compose.onNodeWithText("Code 3 of 5").assertIsDisplayed()
        compose
            .onNodeWithText("This code does not fit this step.", substring = true)
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    fun theScanStepShowsThePartsRead() {
        show(PairingState(PairingStep.Scan(1), progress = QrProgress(5, 17, false)))
        compose.onNodeWithText("Scan the code on the other phone").assertIsDisplayed()
        val preview = compose.onNodeWithTag(SCANNER_TAG).assertIsDisplayed().fetchSemanticsNode()
        val screen = compose.onRoot().fetchSemanticsNode()
        assertEquals(screen.boundsInRoot.center.x, preview.boundsInRoot.center.x, 1f)
        compose.onNodeWithText("Keep the camera on the code.").assertIsDisplayed()
        compose.onNodeWithText("Code parts read: 5 of 17").assertIsDisplayed()
        shot("pairing_scan")
    }

    @Test
    fun theScanStepBeforeTheFirstPartShowsReading() {
        show(PairingState(PairingStep.Scan(2)))
        compose.onNodeWithText("Reading code").assertIsDisplayed()
    }

    @Test
    fun aDeniedCameraShowsTheWayToTheSettings() {
        show(PairingState(PairingStep.Scan(1), cameraDenied = true))
        compose.onNodeWithTag(SCANNER_TAG).assertDoesNotExist()
        compose
            .onNodeWithText(
                "Pact needs the camera to scan the code. Allow camera access in Settings.",
            )
            .assertIsDisplayed()
        shot("pairing_scan_denied")
        compose.onNodeWithText("Open settings").performClick()
        compose.onNodeWithText("Show my code").performClick()
        assertEquals(listOf("settings", "showCode"), taps)
    }

    @Test
    fun aDeniedCameraThatIsAllowedAtTheResumeShowsTheScannerAgain() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)

        show(PairingState(PairingStep.Scan(1), cameraDenied = true))

        compose.waitForIdle()
        assertEquals(listOf("allowed"), taps)
    }

    @Test
    @Config(qualifiers = TALL)
    fun theFirstConfirmationSaysThatTheKeysAreNotChecked() {
        val progress =
            pairingProgress(PairingStage.Review, replacedName = "Anna", blocksReplaced = true)
        show(PairingStep.Review(progress))
        compose.onNodeWithText("Add this contact?").assertIsDisplayed()
        compose
            .onNodeWithText("The other phone gave the name “$PEER_DEVICE_NAME”", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Pact checked the keys", substring = true).assertDoesNotExist()
        compose
            .onNodeWithText("Is this the name of the person in front of you?", substring = true)
            .assertIsDisplayed()
        compose
            .onNodeWithText("Pact blocks the earlier phone of “Anna”", substring = true)
            .assertIsDisplayed()
        for (kind in
            listOf(
                "Contact check",
                "Payment request",
                "Family action",
                "Consent to add a device",
                "Consent to revoke a device",
                "Number or account check",
                "Opinion on a payment",
            )) {
            compose.onNodeWithText(kind).assertIsDisplayed()
        }
        val deferred = compose.onAllNodesWithText("An answer within 24 hours is possible", true)
        assertEquals(4, deferred.fetchSemanticsNodes().size)
        compose.onNodeWithText("Confirmations on this phone: 4").assertIsDisplayed()
        shot("pairing_review")
        compose.onNodeWithText("Confirm the pairing").performClick()
        assertEquals(listOf("confirm"), taps)
    }

    @Test
    @Config(qualifiers = TALL)
    fun theLastConfirmationAfterACancelledPrompt() {
        val step = PairingStep.Review(pairingProgress(PairingStage.Finish))
        show(PairingState(step, PairingNotice.Cancelled))
        compose
            .onNodeWithText("Pact checked the keys of the phone “$PEER_DEVICE_NAME”.")
            .assertIsDisplayed()
        compose.onNodeWithText("The system prompt was canceled.", true).assertIsDisplayed()
        compose.onNodeWithText("Confirmations on this phone: 2").assertIsDisplayed()
        shot("pairing_finish_cancelled")
    }

    @Test
    fun theAddedContactNamesTheVerifiedPhone() {
        show(PairingStep.Added(pairingProgress(PairingStage.Complete, initiator = false)))
        compose.onNodeWithText("Contact added").assertIsDisplayed()
        compose
            .onNodeWithText("Pact checked the keys of the phone “$PEER_DEVICE_NAME”.")
            .assertIsDisplayed()
        shot("pairing_added")
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf("done"), taps)
    }

    @Test
    fun theStoppedScreenSaysThatThePairingIsPaused() {
        show(PairingStep.Stopped)
        compose.onNodeWithText("Pairing stopped").assertIsDisplayed()
        compose.onNodeWithText("The pairing is paused.", substring = true).assertIsDisplayed()
        shot("pairing_stopped")
        compose.onNodeWithText("Continue pairing").performClick()
        assertEquals(listOf("again"), taps)
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianCodeInTheDarkTheme() {
        show(PairingStep.Show(pairingProgress(PairingStage.Offer)), dark = true)
        compose.onNodeWithText("Покажите этот код").assertIsDisplayed()
        compose.onNodeWithText("Сканировать код другого телефона").assertIsDisplayed()
        shot("pairing_show_ru_dark")
    }

    @Test
    @Config(qualifiers = RU_TALL)
    fun theRussianConfirmationInTheDarkTheme() {
        show(PairingStep.Review(pairingProgress(PairingStage.Review)), dark = true)
        shot("pairing_review_ru_dark")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianStoppedScreenInTheDarkTheme() {
        show(PairingStep.Stopped, dark = true)
        compose.onNodeWithText("Сопряжение остановлено").assertIsDisplayed()
        shot("pairing_stopped_ru_dark")
    }

    @Test
    @Config(qualifiers = TALL)
    fun theCodeAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(PairingStep.Show(pairingProgress(PairingStage.Complete)))
        shot("pairing_show_large")
    }

    @Test
    @Config(qualifiers = "w390dp-h4000dp-xxhdpi")
    fun theConfirmationAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(PairingStep.Review(pairingProgress(PairingStage.Review)))
        shot("pairing_review_large")
    }

    @Test
    @Config(qualifiers = TALL)
    fun theStoppedScreenAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(PairingStep.Stopped)
        shot("pairing_stopped_large")
    }

    /**
     * Each step before "Contact added" has a visible close button, so that the user can leave the
     * pairing without the back gesture. That last step has its own button and no close button.
     */
    @Test
    fun eachStepBeforeContactAddedHasACloseButton() {
        var step: PairingStep by mutableStateOf(PairingStep.Start)
        compose.setContent {
            Themed {
                PairingScreen(
                    PairingState(step, part = "Offer|A1|0"),
                    actions,
                    ::fakeQrMatrix,
                    PLACEHOLDER_SCANNER,
                    qrContext = EmptyCoroutineContext,
                )
            }
        }
        compose.onNodeWithContentDescription("Close pairing").performClick()
        assertEquals(listOf("close"), taps)
        step = PairingStep.Review(pairingProgress(PairingStage.Review))
        compose.onNodeWithContentDescription("Close pairing").assertIsDisplayed()
        step = PairingStep.Stopped
        compose.onNodeWithContentDescription("Close pairing").assertIsDisplayed()
        step = PairingStep.Added(pairingProgress(PairingStage.Complete, initiator = false))
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close pairing").assertDoesNotExist()
    }
}
