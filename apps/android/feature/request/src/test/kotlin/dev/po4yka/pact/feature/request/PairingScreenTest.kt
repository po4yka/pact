// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.QrProgress
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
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
            scan = { taps += "scan" },
            scanned = { taps += "scanned" },
            showCode = { taps += "showCode" },
            cameraDenied = { taps += "denied" },
            cameraAllowed = { taps += "allowed" },
            otherScanned = { taps += "otherScanned" },
            codesMatch = { taps += "match" },
            codesDiffer = { taps += "differ" },
            add = { taps += "add" },
            cancelConfirm = { taps += "cancel" },
            done = { taps += "done" },
            startAgain = { taps += "again" },
            openSettings = { taps += "settings" },
            close = { taps += "close" },
        )

    private fun show(
        step: PairingStep,
        dark: Boolean = false,
        marks: ImmutableSet<Int> = persistentSetOf(),
    ) = show(PairingState(step, part = "Offer|A|0"), dark, marks)

    private fun show(
        state: PairingState,
        dark: Boolean = false,
        marks: ImmutableSet<Int> = persistentSetOf(),
    ) {
        compose.setContent {
            Themed(dark) {
                PairingScreen(
                    state,
                    actions,
                    ::fakeQrMatrix,
                    PLACEHOLDER_SCANNER,
                    initialMarks = marks,
                    qrContext = EmptyCoroutineContext,
                )
            }
        }
    }

    private fun shot(name: String) {
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/$name.png")
    }

    @Test
    fun theStartScreen() {
        show(PairingStep.Start)
        compose.onNodeWithText("Pair with a contact").assertIsDisplayed()
        compose.onNodeWithText("Start pairing").assertIsDisplayed()
        shot("pairing_start")
        compose.onNodeWithText("Start pairing").performClick()
        assertEquals(listOf("start"), taps)
    }

    @Test
    fun theFirstCodeOffersOnlyTheScan() {
        show(PairingStep.Show(1, scanned = false))
        compose.onNodeWithText("Show this code").assertIsDisplayed()
        compose.onNodeWithText("Compare code 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("The other phone has scanned it").assertDoesNotExist()
        shot("pairing_show")
        compose.onNodeWithText("Scan the other code").performClick()
        assertEquals(listOf("scan"), taps)
    }

    @Test
    fun theScannedCodeOffersOnlyTheOtherPhoneAction() {
        show(PairingStep.Show(2, scanned = true))
        compose.onNodeWithText("Compare code 2 of 2").assertIsDisplayed()
        compose.onNodeWithText("Scan the other code").assertDoesNotExist()
        shot("pairing_show_scanned")
        compose.onNodeWithText("The other phone has scanned it").performClick()
        assertEquals(listOf("otherScanned"), taps)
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
    fun theFirstComparison() {
        show(PairingStep.Compare(pairingCode(1)))
        compose.onNodeWithText("Compare code 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("Row 1").assertIsDisplayed()
        compose.onNodeWithText("Row 16").assertIsDisplayed()
        compose.onNodeWithText("Rows marked: 0 of 16").assertIsDisplayed()
        shot("pairing_compare_1")
        compose.onNodeWithText("Row 1").performClick()
        compose.onNodeWithText("Rows marked: 1 of 16").assertIsDisplayed()
        compose.onNodeWithText("Row 1").performClick()
        assertEquals(emptyList<String>(), taps)
        compose.onNodeWithText("The codes match").performClick()
        compose.onNodeWithText("The codes are different").performClick()
        assertEquals(listOf("match", "differ"), taps)
    }

    @Test
    @Config(qualifiers = TALL)
    fun theSecondComparisonWithOneRowMarked() {
        show(PairingStep.Compare(pairingCode(2)), marks = persistentSetOf(2))
        compose.onNodeWithText("Row 3").assertIsOn()
        compose.onNodeWithText("Row 4").assertIsOff()
        shot("pairing_compare_2_marked")
    }

    @Test
    @Config(qualifiers = TALL)
    fun tappingARowMarksItAndChangesNothingElse() {
        show(PairingStep.Compare(pairingCode(1)))
        compose.onNodeWithText("Row 5").performClick().assertIsOn()
        compose.onNodeWithText("Row 5").performClick().assertIsOff()
        assertEquals(emptyList<String>(), taps)
    }

    @Test
    @Config(qualifiers = TALL)
    fun theDecisionToAddTheContact() {
        show(PairingStep.Confirm(pairingCode(2)))
        compose.onNodeWithText("Add this contact?").assertIsDisplayed()
        compose
            .onNodeWithText("You add the device “$PEER_DEVICE_NAME” as a contact", substring = true)
            .assertIsDisplayed()
        compose.onNode(isDialog()).assertAccessible()
        captureDialog("$SHOTS/pairing_confirm.png")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Add contact").performClick()
        assertEquals(listOf("cancel", "add"), taps)
    }

    @Test
    fun theWaitForCompletionHasNoPairedText() {
        show(PairingStep.Waiting)
        compose.onNodeWithText("Waiting for completion").assertIsDisplayed()
        compose.onNodeWithText("Paired", substring = true).assertDoesNotExist()
        shot("pairing_waiting")
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf("done"), taps)
    }

    @Test
    fun theStoppedScreenAfterADifferentCode() {
        show(PairingStep.Stopped(StopReason.Mismatch))
        compose.onNodeWithText("Pairing stopped").assertIsDisplayed()
        compose.onNodeWithText("The codes are different.", substring = true).assertIsDisplayed()
        shot("pairing_stopped_mismatch")
        compose.onNodeWithText("Start again").performClick()
        assertEquals(listOf("again"), taps)
    }

    @Test
    fun theStoppedScreenForACodeAndForAFailure() {
        show(PairingStep.Stopped(StopReason.Code))
        compose.onNodeWithText("This code cannot be used.", substring = true).assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    fun theStoppedScreenForAFailure() {
        show(PairingStep.Stopped(StopReason.Failure))
        compose
            .onNodeWithText("Pact could not finish the pairing.", substring = true)
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianCodeInTheDarkTheme() {
        show(PairingStep.Show(1, scanned = false), dark = true)
        compose.onNodeWithText("Покажите этот код").assertIsDisplayed()
        compose.onNodeWithText("Сканировать код другого телефона").assertIsDisplayed()
        shot("pairing_show_ru_dark")
    }

    @Test
    @Config(qualifiers = RU_TALL)
    fun theRussianComparisonInTheDarkTheme() {
        show(PairingStep.Compare(pairingCode(2)), dark = true, marks = persistentSetOf(0))
        compose.onNodeWithText("Сверка кода 2 из 2").assertIsDisplayed()
        compose.onNodeWithText("Строка 1").assertIsDisplayed()
        compose.onNodeWithText("Коды совпадают").assertIsDisplayed()
        shot("pairing_compare_ru_dark")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianStoppedScreenInTheDarkTheme() {
        show(PairingStep.Stopped(StopReason.Mismatch), dark = true)
        compose.onNodeWithText("Сопряжение остановлено").assertIsDisplayed()
        compose.onNodeWithText("Начать заново").assertIsDisplayed()
        shot("pairing_stopped_ru_dark")
    }

    @Test
    @Config(qualifiers = TALL)
    fun theCodeAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(PairingStep.Show(1, scanned = true))
        shot("pairing_show_large")
    }

    @Test
    @Config(qualifiers = "w390dp-h4000dp-xxhdpi")
    fun theComparisonAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(PairingStep.Compare(pairingCode(1)), marks = persistentSetOf(15))
        shot("pairing_compare_large")
    }

    @Test
    @Config(qualifiers = TALL)
    fun theStoppedScreenAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(PairingStep.Stopped(StopReason.Mismatch))
        shot("pairing_stopped_large")
    }

    /**
     * Each step before the wait has a visible close button, so that the user can leave the pairing
     * without the back gesture. The wait has "Done" and no close button.
     */
    @Test
    fun eachStepBeforeTheWaitHasACloseButton() {
        var step: PairingStep by mutableStateOf(PairingStep.Start)
        compose.setContent {
            Themed {
                PairingScreen(
                    PairingState(step, part = "Offer|A|0"),
                    actions,
                    ::fakeQrMatrix,
                    PLACEHOLDER_SCANNER,
                    qrContext = EmptyCoroutineContext,
                )
            }
        }
        compose.onNodeWithContentDescription("Close pairing").performClick()
        assertEquals(listOf("close"), taps)
        step = PairingStep.Stopped(StopReason.Mismatch)
        compose.onNodeWithContentDescription("Close pairing").assertIsDisplayed()
        step = PairingStep.Waiting
        compose.onNodeWithText("Done").assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodes(hasContentDescription("Close pairing")).fetchSemanticsNodes().size,
        )
    }
}
