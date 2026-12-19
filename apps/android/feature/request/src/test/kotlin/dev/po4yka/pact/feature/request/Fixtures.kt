// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.FactStatus
import dev.po4yka.pact.core.ffi.FactSubject
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.KeyData
import dev.po4yka.pact.core.ffi.OperationId
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.ResultFact
import dev.po4yka.pact.core.ffi.TrustState
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/** The fixed time of the screen tests: 16 December 2026, 10:00 UTC. */
internal val NOW: Instant = Instant.parse("2026-12-16T10:00:00Z")

internal val TEST_CLOCK: Clock = Clock.fixed(NOW, ZoneId.of("UTC"))

internal val OPERATION = OperationId(ByteArray(32) { it.toByte() })

/** Payment terms as the Rust core formats them: U+202F between groups, U+00A0 before the code. */
internal val CLAIM =
    RequestTerms.ClaimConfirmation(
        amount = "25\u202F000.00\u00A0GEL",
        currencyCode = "GEL",
        payeeName = "Boris Ivanov",
        account = "GE29 NB00 0000 0101 9049 17",
        purpose = "Rent for December 2026",
    )

internal fun request(
    terms: RequestTerms = RequestTerms.ContactCheck,
    freshness: Freshness = Freshness.Interactive,
    expiresIn: Duration = Duration.ofMinutes(4).plusSeconds(30),
    keyData: KeyData = KeyData.Current,
    prompts: Int = 1,
    firstApprovalCommitted: Boolean = false,
    decisions: List<Decision> = listOf(Decision.Approve, Decision.Decline),
    requesterDevice: String = "Pixel 10",
    requesterTrust: TrustState = TrustState.Verified,
): PreparedRequest =
    PreparedRequest(
        operationId = OPERATION,
        requester = "Anna",
        requesterDevice = requesterDevice,
        requesterTrust = requesterTrust,
        terms = terms,
        freshness = freshness,
        expiresAt = NOW.plus(expiresIn),
        keyData = keyData,
        permittedDecisions = decisions.toImmutableList(),
        authorizationPrompts = prompts,
        firstApprovalCommitted = firstApprovalCommitted,
    )

internal val VERIFIED_CONTACT = ReviewContact("Pixel 10", TrustState.Verified.presentation())

/** The shared "spoofed" fixture of both apps: a request that names Anna from an unknown device. */
internal val SPOOFED_REQUEST =
    request(requesterDevice = "Unknown device", requesterTrust = TrustState.Unverified)

/** The contact of [SPOOFED_REQUEST], as the review route builds it. */
internal val SPOOFED_CONTACT =
    ReviewContact(SPOOFED_REQUEST.requesterDevice, SPOOFED_REQUEST.requesterTrust.presentation())

internal fun model(
    request: PreparedRequest = request(),
    contact: ReviewContact = VERIFIED_CONTACT,
): ReviewModel = ReviewModel(request, contact)

internal val NO_ACTIONS = DecisionActions({}, {}, {}, {}, {})

internal fun confirmedResult(claim: Boolean = false): ResponseResult =
    ResponseResult(
        facts =
            persistentListOf(
                ResultFact(FactSubject.ContactLink(verifiedInPerson = true), FactStatus.Confirmed),
                ResultFact(FactSubject.ResponseOwner, FactStatus.Confirmed),
                ResultFact(
                    FactSubject.Meaning(
                        if (claim) RequestKind.ClaimConfirmation else RequestKind.ContactCheck,
                        Decision.Approve,
                    ),
                    FactStatus.Confirmed,
                ),
                ResultFact(FactSubject.Fresh(Freshness.Interactive, null), FactStatus.Confirmed),
                ResultFact(FactSubject.Keys(KeyData.Current), FactStatus.Confirmed),
            ),
        headline = null,
        decision = Decision.Approve,
    )

/** A response that a wrong device signed: the owner check failed, so Rust checked nothing after. */
internal val REJECTED_RESULT =
    ResponseResult(
        facts =
            persistentListOf(
                ResultFact(FactSubject.ContactLink(verifiedInPerson = true), FactStatus.Confirmed),
                ResultFact(FactSubject.ResponseOwner, FactStatus.Failed),
                ResultFact(
                    FactSubject.Meaning(RequestKind.ContactCheck, null),
                    FactStatus.NotChecked,
                ),
                ResultFact(FactSubject.Fresh(Freshness.Interactive, null), FactStatus.NotChecked),
                ResultFact(FactSubject.Keys(KeyData.Current), FactStatus.NotChecked),
            ),
        headline = 1,
        decision = null,
    )

/** A deferred claim that the contact declined, with key data that is not current. */
internal val DEFERRED_DECLINED_RESULT =
    ResponseResult(
        facts =
            persistentListOf(
                ResultFact(FactSubject.ContactLink(verifiedInPerson = true), FactStatus.Confirmed),
                ResultFact(FactSubject.ResponseOwner, FactStatus.Confirmed),
                ResultFact(
                    FactSubject.Meaning(RequestKind.ClaimConfirmation, Decision.Decline),
                    FactStatus.Confirmed,
                ),
                ResultFact(
                    FactSubject.Fresh(Freshness.Deferred, 3L * 3600 + 300),
                    FactStatus.Confirmed,
                ),
                ResultFact(FactSubject.Keys(KeyData.NotCurrent), FactStatus.NeedsAttention),
            ),
        headline = 4,
        decision = Decision.Decline,
    )

/** The theme, a surface, and the fixed clock of the tests. */
@Composable
internal fun Themed(dark: Boolean = false, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalReviewClock provides TEST_CLOCK) {
        PactTheme(darkTheme = dark) { Surface(content = content) }
    }
}
