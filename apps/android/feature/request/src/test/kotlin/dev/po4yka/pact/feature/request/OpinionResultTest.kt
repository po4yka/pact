// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.StatusRole
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.FactStatus
import dev.po4yka.pact.core.ffi.FactSubject
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.ResultFact
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** An opinion without an objection is no permission (ADR-053). */
@RunWith(AndroidJUnit4::class)
class OpinionResultTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun anOpinionWithoutAnObjectionIsNotShownAsASuccess() {
        var roles = emptyList<StatusRole>()
        compose.setContent {
            Themed {
                roles =
                    listOf(RequestKind.PaymentOpinion, RequestKind.ClaimConfirmation).map {
                        val meaning = FactSubject.Meaning(it, Decision.Approve)
                        ResultFact(meaning, FactStatus.Confirmed).content().role
                    }
            }
        }
        compose.runOnIdle {
            assertEquals(listOf(StatusRole.Neutral, StatusRole.Verified), roles)
        }
    }

    @Test
    fun anAdviceAgainstIsNotShownAsARefusedRequest() {
        var label = ""
        compose.setContent {
            Themed {
                val meaning = FactSubject.Meaning(RequestKind.PaymentOpinion, Decision.Decline)
                label = ResultFact(meaning, FactStatus.Confirmed).content().label
            }
        }
        compose.runOnIdle { assertEquals("Advised against", label) }
    }
}
