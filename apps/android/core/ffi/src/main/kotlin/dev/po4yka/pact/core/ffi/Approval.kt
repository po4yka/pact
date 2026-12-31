// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import java.time.Instant
import kotlinx.collections.immutable.ImmutableList

/**
 * The identifier of a prepared operation: 32 bytes that the Rust core gave.
 *
 * The screen passes it back with the selected decision only (docs/ARCHITECTURE.md §15.5). The class
 * keeps its own copy of the bytes, and [toString] does not show them.
 */
public class OperationId(bytes: ByteArray) {
    private val value: ByteArray = bytes.copyOf()

    /** A copy of the bytes of the identifier. */
    public val bytes: ByteArray
        get() = value.copyOf()

    override fun equals(other: Any?): Boolean =
        other is OperationId && value.contentEquals(other.value)

    override fun hashCode(): Int = value.contentHashCode()

    override fun toString(): String = "OperationId(..)"
}

/** A decision of the addressee of a request. */
public enum class Decision {
    /** The addressee approves the exact terms. */
    Approve,

    /** The addressee declines the request. */
    Decline,
}

/** The freshness profile of a request (docs/ARCHITECTURE.md §9.3). */
public enum class Freshness {
    /** The users are in contact at the same time. */
    Interactive,

    /** The response can take hours. */
    Deferred,
}

/** How current the key data of a contact is. */
public enum class KeyData {
    /** The key data is current. */
    Current,

    /** The key data is not fully current: the review shows a warning. */
    NotCurrent,
}

/**
 * The trust state of a contact, as the Rust core reports it (docs/ARCHITECTURE.md §5.5). The caller
 * does not choose it.
 */
public enum class TrustState {
    /** The binding of the contact to a person is not verified. */
    Unverified,

    /** The selected pairing procedure is complete. */
    Verified,

    /** New keys or permissions are proposed. */
    ChangePending,

    /** It is not confirmed that the available state is current. */
    Stale,

    /** The local policy temporarily prohibits use. */
    Suspended,

    /** A valid revocation event is known. */
    Revoked,

    /** New keys are in verification after loss of access. */
    RecoveryPending,

    /** A linked phone introduced the contact without an in-person comparison (trial only). */
    Introduced,

    /** The devices completed the remote contact check only. */
    Remote,
}

/** The terms of a request, by intent type (docs/ARCHITECTURE.md §7.1). */
public sealed interface RequestTerms {
    /** A response of a trusted device to a fresh request. It has no terms. */
    public data object ContactCheck : RequestTerms

    /**
     * A confirmation that the addressee asked for this payment. It is not a payment.
     *
     * Each value is text that the Rust core formatted (docs/DESIGN.md §6.1). The screen shows it
     * without a change. [toString] does not show the values.
     */
    public class ClaimConfirmation(
        /** The amount with its currency code, for example `500.00 GEL`. */
        public val amount: String,
        /** The ISO 4217 code of the currency. */
        public val currencyCode: String,
        /** The name of the payee. */
        public val payeeName: String,
        /** The bank account number or the IBAN in groups of four characters. */
        public val account: String,
        /** The exact purpose of the payment. */
        public val purpose: String,
    ) : RequestTerms {
        override fun equals(other: Any?): Boolean =
            other is ClaimConfirmation &&
                amount == other.amount &&
                currencyCode == other.currencyCode &&
                payeeName == other.payeeName &&
                account == other.account &&
                purpose == other.purpose

        override fun hashCode(): Int =
            listOf(amount, currencyCode, payeeName, account, purpose).hashCode()

        override fun toString(): String = "ClaimConfirmation(..)"
    }

    /**
     * A confirmation that a number or an account is that of the addressee. An approval changes no
     * contact. [toString] does not show the value.
     */
    public data class DetailsConfirmation(public val detail: ContactDetail) : RequestTerms {
        override fun toString(): String = "DetailsConfirmation(..)"
    }

    /**
     * The opinion of the addressee on a transfer. An approval is no permission to pay. [toString]
     * does not show the values.
     */
    public class PaymentOpinion(
        /** The terms of the transfer. */
        public val payment: ClaimConfirmation,
        /** Who asks for the money, in the words of the requester. */
        public val claimedRequester: String,
    ) : RequestTerms {
        override fun equals(other: Any?): Boolean =
            other is PaymentOpinion &&
                payment == other.payment &&
                claimedRequester == other.claimedRequester

        override fun hashCode(): Int = listOf(payment, claimedRequester).hashCode()

        override fun toString(): String = "PaymentOpinion(..)"
    }
}

/** A value that the requester asks the addressee to confirm as their own. */
public sealed interface ContactDetail {
    /** The number or the account. */
    public val value: String

    /** A phone number in international form. */
    public data class PhoneNumber(override val value: String) : ContactDetail {
        override fun toString(): String = "PhoneNumber(..)"
    }

    /** A bank account number or an IBAN. */
    public data class BankAccount(override val value: String) : ContactDetail {
        override fun toString(): String = "BankAccount(..)"
    }
}

/** The exact input of a user for a request of a type with its own draft. */
public sealed interface RequestDraft {
    /** The number or the account is the input of the user. */
    public data class Details(public val detail: ContactDetail) : RequestDraft

    /** [toString] does not show the values. */
    public class Opinion(
        public val payment: PaymentInput,
        public val claimedRequester: String,
    ) : RequestDraft {
        override fun toString(): String = "Opinion(..)"
    }
}

/**
 * A request that is ready for the review of the user: the `PreparedApproval` of
 * docs/ARCHITECTURE.md §15.5.
 *
 * The Rust core makes each decision in this model. The review screen and the confirmation step show
 * the same instance, and they do not parse the request again (docs/DESIGN.md §5.2). [toString] does
 * not show the terms, the names, or the trust state.
 */
public data class PreparedRequest(
    /** The identifier of the prepared operation. */
    public val operationId: OperationId,
    /** The contact label, or the device fingerprint for a trial request. */
    public val requester: String,
    /** The name of the device of the requester, as the core gives it. */
    public val requesterDevice: String,
    /** The trust state of the requester, as the core reports it. */
    public val requesterTrust: TrustState,
    /** The terms of the intent. */
    public val terms: RequestTerms,
    /** The freshness profile. */
    public val freshness: Freshness,
    /** The deadline on the wall clock. */
    public val expiresAt: Instant,
    /** How current the key data of the requester is. */
    public val keyData: KeyData,
    /** The permitted decisions, in the order of the decision bar. Not empty. */
    public val permittedDecisions: ImmutableList<Decision>,
    /** The number of system authorization prompts of a decision: 1 or 2. */
    public val authorizationPrompts: Int,
    /** True if the user committed an approval before (docs/DESIGN.md §5.2.1). */
    public val firstApprovalCommitted: Boolean,
    /** The full verified device fingerprint when the core supplies it separately. */
    public val requesterFingerprint: String? = null,
    /** An opaque lookup key for local history only. */
    public val historyRef: HistoryRef? = null,
    /** Which key an approval uses (ADR-054). */
    public val biometricKey: BiometricUse = BiometricUse.NotUsed,
) {
    override fun toString(): String = "PreparedRequest(..)"
}

/** The key of an approval, when the contact stored a biometric key of this phone (ADR-054). */
public sealed interface BiometricUse {
    /** The contact stored no biometric key, so the ordinary key signs. */
    public data object NotUsed : BiometricUse

    /** An approval signs with the biometric key. */
    public data object Ready : BiometricUse

    /** The key that the contact stored cannot sign on this phone, because of [problem]. */
    public data class Unusable(val problem: BiometricKeyProblem) : BiometricUse
}

/** Why the biometric key that the contact stored cannot sign on this phone. */
public enum class BiometricKeyProblem {
    /** The user turned the key off, or never made it on this phone. */
    Off,

    /** The biometrics on this phone changed. */
    Ended,

    /** This phone has another key than the contact stored. */
    Replaced,

    /** The key cannot be read, so the reason is not known. */
    Unknown,
}

/** The result of a response as separate facts (docs/ARCHITECTURE.md §16.5, DESIGN.md §5.3). */
public data class ResponseResult(
    /** The facts in the order of docs/ARCHITECTURE.md §16.5. */
    public val facts: ImmutableList<ResultFact>,
    /**
     * The position in [facts] of the fact that the screen repeats before the list, or null when
     * each fact is confirmed.
     */
    public val headline: Int?,
    /** The signed decision if Rust accepted the response. */
    public val decision: Decision?,
)

/** One fact of a result and its status. */
public data class ResultFact(public val subject: FactSubject, public val status: FactStatus)

/** What a fact of a result is about. */
public sealed interface FactSubject {
    /**
     * The link to the contact. [verifiedInPerson] is true when the keys were verified in person.
     */
    public data class ContactLink(public val origin: Origin) : FactSubject {
        public enum class Origin {
            InPerson,
            Introduced,
            Unverified,
        }

        public constructor(
            verifiedInPerson: Boolean,
        ) : this(
            if (verifiedInPerson) Origin.InPerson else Origin.Unverified,
        )

        public val verifiedInPerson: Boolean
            get() = origin == Origin.InPerson
    }

    /** The response is from the permitted device of the contact. */
    public data object ResponseOwner : FactSubject

    /** The decision for the intent. [decision] is null when Rust did not accept the binding. */
    public data class Meaning(public val kind: RequestKind, public val decision: Decision?) :
        FactSubject

    /** The freshness. Only the deferred profile has [delaySeconds]. */
    public data class Fresh(public val profile: Freshness, public val delaySeconds: Long?) :
        FactSubject

    /** How current the key data of the contact is. */
    public data class Keys(public val status: KeyData) : FactSubject

    /** An additional proof of a trusted display was verified. */
    public data object TrustedDisplay : FactSubject

    /** Which key signed an approval of a contact with a biometric key (ADR-054). */
    public data class Authorization(public val biometric: Boolean) : FactSubject
}

/** The status of one fact of a result. */
public enum class FactStatus {
    /** Rust checked the fact, and the check passed. */
    Confirmed,

    /** The fact is true, and the user must know it before the user trusts the result. */
    NeedsAttention,

    /** Rust checked the fact, and the check rejected the response. */
    Failed,

    /** Rust did not check the fact, because an earlier check failed. */
    NotChecked,

    /** Rust checked which key signed, not how the other phone protects it. */
    Stated,
}
