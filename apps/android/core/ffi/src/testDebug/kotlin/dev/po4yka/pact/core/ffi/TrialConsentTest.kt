// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialHistory
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntentKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialReviewTerms
import dev.po4yka.pact.core.ffi.generated.trial.TrialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrialConsentTest {
    @Test
    fun eachProposalKeepsItsKindAndExactTermsUntilRetentionExpires() {
        val admission = Consent.Device(DeviceChange.Admission, "AABBCCDD", "11223344")
        val revocation = admission.copy(change = DeviceChange.Revocation)
        assertTrue(admission.toTrial() is TrialReviewTerms.DeviceAdmission)
        assertTrue(revocation.toTrial() is TrialReviewTerms.DeviceRevocation)
        assertEquals("Device(..)", admission.toString())
        checkHistory(admission, TrialIntentKind.DEVICE_ADMISSION, RequestKind.DeviceAdmission)
        checkHistory(revocation, TrialIntentKind.DEVICE_REVOCATION, RequestKind.DeviceRevocation)
        for (task in FamilyTask.entries) {
            val family = Consent.Family(task, "Юлия", "Парк", "2027-01-31 19:30")
            assertEquals("Family(..)", family.toString())
            checkHistory(family, TrialIntentKind.ACTION_APPROVAL, RequestKind.ActionApproval)
        }
    }

    private fun checkHistory(terms: Consent, type: TrialIntentKind, expected: RequestKind) {
        val entry =
            TrialHistory(
                null,
                null,
                ByteArray(32),
                "Phone",
                true,
                1uL,
                TrialStatus.APPROVED,
                null,
                false,
                "ABCD",
                type,
                terms.toTrial(),
            )
        assertEquals(expected, entry.toModel().kind)
        assertEquals(terms, entry.toModel().terms)
        val expired = entry.copy(extra = null).toModel()
        assertEquals(expected, expired.kind)
        assertNull(expired.terms)
    }
}
