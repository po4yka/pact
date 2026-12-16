// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.PromptHost
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class PromptApprovalSignerTest {
    @Test
    fun withoutAnActivityTheSignatureIsCancelledBeforeAnyKeyIsTouched() {
        val signer = PromptApprovalSigner(ApprovalKeyStore(), PromptHost { null })
        try {
            signer.sign(
                ApprovalKeyKind.Classic,
                byteArrayOf(1),
                Decision.Approve,
                AuthorizationStep(1, 2),
            )
            fail("The call must not sign.")
        } catch (failure: DecisionException) {
            assertEquals(DecisionFailure.Cancelled, failure.failure)
        }
    }
}
