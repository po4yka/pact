// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.TrustState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"

/**
 * A payment review on a device in a right-to-left language without texts (Hebrew). The manifest of a
 * library test does not support RTL and the dialog window reads its flag, so the test sets it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RightToLeftTest {
    init {
        val info = RuntimeEnvironment.getApplication().applicationInfo
        info.flags = info.flags or ApplicationInfo.FLAG_SUPPORTS_RTL
        Settings.System.putString(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.System.TIME_12_24,
            "12",
        )
    }

    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    private val payment =
        model(
            request(
                terms =
                    RequestTerms.ClaimConfirmation(
                        amount = CLAIM.amount,
                        currencyCode = CLAIM.currencyCode,
                        payeeName = "אבי 12",
                        account = "1234 5678 9012 3456",
                        purpose = CLAIM.purpose,
                    ),
                freshness = Freshness.Deferred,
                expiresIn = Duration.ofDays(1),
            ),
            ReviewContact("אבי 12", TrustState.Verified),
        )

    private fun show(state: DecisionState) = compose.setContent {
        Themed { RequestScreen(payment, state, NO_ACTIONS) }
    }

    @Test
    @Config(qualifiers = "iw-rIL-ldrtl-w390dp-h1200dp-xhdpi")
    fun theReviewKeepsTheTermsAndTheEnglishDate() {
        show(DecisionState.Reviewing)
        compose.onNodeWithText("Answer by Dec 17, 2026", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("$SHOTS/review_payment_rtl.png")
    }

    @Test
    @Config(qualifiers = "iw-rIL-ldrtl-w390dp-h480dp-xhdpi")
    fun theConfirmationKeepsTheTermsAndTheScrollBarBesideThem() {
        show(DecisionState.Confirming)
        compose
            .onNode(hasText("1234 5678 9012 3456") and hasAnyAncestor(isDialog()))
            .performScrollTo()
            .assertIsDisplayed()
        captureDialog("$SHOTS/confirm_payment_rtl.png")
    }

    @Test
    fun onlyTheNameOfAWitnessGetsAnIsolate() {
        assertEquals("\u2068אבי\u2069 · 01234567", remoteMethod("אבי · 01234567"))
        assertEquals("Boris · 01234567", remoteMethod("Boris · 01234567"))
        assertEquals("Signal", remoteMethod("Signal"))
    }
}
