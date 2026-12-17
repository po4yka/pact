// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * The scan step after a camera denial, through a real pause and resume of the activity: the user
 * allows the camera in the settings, and the return to Pact shows the scanner again.
 */
@RunWith(AndroidJUnit4::class)
class PairingCameraRecheckTest {
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val taps = mutableListOf<String>()

    private val actions =
        PairingActions(
            start = {},
            scan = {},
            scanned = {},
            showCode = {},
            cameraDenied = { taps += "denied" },
            cameraAllowed = { taps += "allowed" },
            otherScanned = {},
            codesMatch = {},
            codesDiffer = {},
            add = {},
            cancelConfirm = {},
            done = {},
            startAgain = {},
        )

    @Test
    fun aCameraAllowedWhilePactIsPausedShowsTheScannerAtTheResume() {
        compose.setContent {
            Themed {
                PairingScreen(
                    PairingState(PairingStep.Scan(1), cameraDenied = true),
                    "Paired device",
                    actions,
                    ::fakeQrMatrix,
                    PLACEHOLDER_SCANNER,
                )
            }
        }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), taps)

        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.STARTED)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)
        compose.waitForIdle()
        assertEquals(emptyList<String>(), taps)

        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(listOf("allowed"), taps)
    }
}
