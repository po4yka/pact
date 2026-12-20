// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ContactIntroduction
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IntroductionActionsTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    @Test
    fun twoSameNamePhonesRemainDistinctAndCancelDoesNotGiveConsent() {
        var confirmed = false
        var cancelled = false
        compose.setContent {
            Themed {
                IntroductionConfirmation(
                    R.string.intro_consent,
                    "Phone · A",
                    "Phone · B",
                    { cancelled = true },
                    { confirmed = true },
                )
            }
        }
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        compose.onNode(hasText("Phone · A") and sensitive).assertIsDisplayed()
        compose.onNode(hasText("Phone · B") and sensitive).assertIsDisplayed()
        compose.onNodeWithText("Allow card sharing").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(cancelled)
        assertFalse(confirmed)
    }

    @Test
    fun pairedEndpointsExchangeTheLastThreePacketsDirectly() {
        val recipients =
            listOf(
                R.string.intro_to_contact,
                R.string.intro_to_primary,
                R.string.intro_to_link,
                R.string.intro_to_primary,
                R.string.intro_to_contact,
                R.string.intro_to_link,
                R.string.intro_to_contact,
                R.string.intro_last,
            )
        val steps = 1..recipients.size
        assertEquals(recipients, steps.map(::introductionDestination))
        for (step in steps) {
            val packet = byteArrayOf(step.toByte())
            val saved = ContactIntroduction("Phone", "ID-$step", step, packet)
            val document = checkNotNull(saved.document())
            assertEquals("Phone · ID-$step", document.recipient)
            assertArrayEquals(packet, document.bytes)
            assertNull(ContactIntroduction("Phone", "ID-$step", step, byteArrayOf()).document())
        }
        val actions = steps.map { introductionAction(requireNotNull(introductionQuestion(it))) }
        assertEquals(R.string.intro_action_consent, actions.first())
        assertEquals(R.string.intro_action_finish, actions.last())
        assertEquals(R.string.intro_consent, introductionQuestion(steps.first))
        assertEquals(R.string.intro_finish, introductionQuestion(steps.last))
        for (step in listOf(0, steps.last + 1, Int.MAX_VALUE)) {
            assertNull(introductionDestination(step))
            assertNull(introductionQuestion(step))
        }
    }
}
