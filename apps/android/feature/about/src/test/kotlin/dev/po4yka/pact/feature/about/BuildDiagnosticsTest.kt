// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import dev.po4yka.pact.core.ffi.CoreInfo
import dev.po4yka.pact.core.ffi.CryptoProfile
import dev.po4yka.pact.core.ffi.ProfileId
import dev.po4yka.pact.core.ffi.ProfilePurpose
import dev.po4yka.pact.core.ffi.ProfileStatus
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BuildDiagnosticsTest {
    private val sign =
        CryptoProfile(ProfileId("Pact-Sign-1"), ProfilePurpose.SIGNATURE, ProfileStatus.CANDIDATE)

    @Test
    fun localReportContainsOnlyThePublicVersionAndKnownProfiles() {
        val unknown = sign.copy(id = ProfileId("personal data"))
        val info = CoreInfo("1.2.3", persistentListOf(sign, unknown))
        assertEquals(
            """
            Pact Android 4.5 (7)
            Core 1.2.3
            Mode: local
            Public exchange: off
            Supported vault formats: 2, 3
            Pact-Sign-1: candidate
            """
                .trimIndent(),
            buildReport(info, false, "4.5", 7),
        )
    }

    @Test
    fun trialReportRejectsInjectedLinesAndOversizedVersions() {
        val info =
            CoreInfo(
                "1\nprivate",
                persistentListOf(sign.copy(status = ProfileStatus.IMPLEMENTED_CANDIDATE)),
            )
        val report = buildReport(info, true, "1".repeat(33), 7)
        assertEquals(
            """
            Pact Android ? (7)
            Core ?
            Mode: trial
            Public exchange: off
            Supported vault formats: 2, 3
            Pact-Sign-1: implemented candidate
            """
                .trimIndent(),
            report,
        )
        assertFalse(report.contains("private"))
    }
}
