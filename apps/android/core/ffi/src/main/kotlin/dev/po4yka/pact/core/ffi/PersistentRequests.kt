// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import java.time.Instant
import kotlinx.collections.immutable.ImmutableList

/** The biometric key of a contact (ADR-054). */
public enum class ContactBiometricKey {
    /** The contact reports no biometric key. */
    None,

    /** The contact reports a biometric key. */
    Reported,

    /** The user does not expect the key of this contact any more. */
    NotExpected,
}

/** The effective limits from the local history. Rust checks each operation again. */
public enum class ContactAccess {
    Ordinary,
    Checks,
    Paused,
}

/** An authenticated device and the opaque identifier that selects its trust link. */
public class SavedContact(
    id: ByteArray,
    public val name: String,
    public val deviceId: String,
    public val remote: String? = null,
    public val verifiedAt: Instant? = null,
    public val introduced: Boolean? = null,
    public val access: ContactAccess = ContactAccess.Ordinary,
    public val localAlias: String? = null,
    public val rotationPending: Boolean = false,
    /** The request types that work with this contact now. */
    public val requestKinds: Set<RequestKind> = emptySet(),
    /** For a remote contact in its wait: the time when more types open. */
    public val opensAt: Instant? = null,
    /** The biometric key that the pairing stored for this contact (ADR-054). */
    public val biometricKey: ContactBiometricKey = ContactBiometricKey.None,
) {
    private val relationship = id.copyOf()

    internal fun id(): ByteArray = relationship.copyOf()
}

/** Whether the user can remove the record of a device. Rust checks it again. */
public enum class DeviceRemoval {
    Allowed,
    /** The device signed its own revocation. */
    Revoked,
    /** A link between two phones uses the record. */
    Linked,
    /** The block comes from an earlier version and can be a signed revocation. */
    Retired,
}

/** The record of a device on this phone. A blocked device is not a contact. */
public class SavedDevice(
    id: ByteArray,
    public val name: String,
    public val deviceId: String,
    public val blocked: Boolean,
    public val removal: DeviceRemoval,
) {
    private val relationship = id.copyOf()

    internal fun id(): ByteArray = relationship.copyOf()
}

/** The signed event and the exact saved device shown before confirmation. */
public class RevocationPreview(event: ByteArray, private val contact: SavedContact) {
    private val signed = event.copyOf()
    public val name: String = contact.name
    public val deviceId: String = contact.deviceId

    internal fun event(): ByteArray = signed.copyOf()

    internal fun id(): ByteArray = contact.id()
}

/** Input before verification. Only the core converts the amount and constructs the signed terms. */
public data class PaymentInput(
    public val amount: String,
    public val currency: String,
    public val beneficiary: String,
    public val account: String,
    public val purpose: String,
) {
    override fun toString(): String = "PaymentInput(..)"
}

/** A saved operation, as reported by the core. */
public enum class RecordStatus {
    Pending,
    Reviewing,
    Approved,
    Declined,
    Cancelled,
    Expired,
    Revoked,
    Invalid,
}

/** The journal keeps the request kind after the terms expire. */
internal class RecordedIntent(val kind: RequestKind, val terms: RequestTerms?)

public class RequestRecord
internal constructor(
    public val deviceName: String,
    public val incoming: Boolean,
    public val created: Instant,
    public val status: RecordStatus,
    intent: RecordedIntent,
    public val deviceId: String,
    public val remote: String? = null,
    public val historyRef: HistoryRef? = null,
) {
    public val kind: RequestKind = intent.kind
    public val terms: RequestTerms? = intent.terms
}

/** A single active relationship, including the exact committed bytes for redelivery. */
public class ResumedContact(
    public val contact: SavedContact,
    public val outgoing: ByteArray?,
    public val review: PreparedRequest?,
    public val reply: ByteArray?,
    /** A retiring route can still receive the answer after it stops exporting the request. */
    public val pending: Boolean = outgoing != null,
)

/** The committed journal as the inbox shows it. */
public data class JournalSnapshot(
    public val contacts: ImmutableList<SavedContact>,
    public val hasIdentity: Boolean,
    public val remoteStage: String,
    /** Every saved device, including blocked devices. */
    public val devices: ImmutableList<SavedDevice>,
    public val history: ImmutableList<RequestRecord>,
    public val selected: ResumedContact?,
    /** A receive key change stopped the selection. */
    public val paused: Boolean,
)

/** The local identity, verified contacts and revocations of one journal. */
public interface SavedDevices {
    public suspend fun hasIdentity(): Boolean

    public suspend fun contacts(): ImmutableList<SavedContact>

    /** Reads the inbox and selects [requested], or the current contact without one. */
    public suspend fun snapshot(requested: SavedContact? = null): JournalSnapshot

    /**
     * The exact bytes that the selected contact can still receive. A transfer in parts calls this
     * between the parts, because it does not read the inbox.
     */
    public suspend fun handoff(): ByteArray?

    /** Returns null and clears the selection while a receive key change pauses requests. */
    public suspend fun select(contact: SavedContact): ResumedContact?

    /** The active contact whose route the capsule names. This hint proves nothing. */
    public suspend fun sender(capsule: ByteArray): SavedContact? = null

    public suspend fun setAlias(contact: SavedContact, alias: String?)

    /**
     * Stops the expectation of the biometric key of [contact] (ADR-054). This sends nothing, and
     * the next pairing sets it again.
     */
    public suspend fun stopExpectingBiometricKey(contact: SavedContact)

    public suspend fun beginPairing()

    public suspend fun revoke(contact: SavedContact)

    /** Deletes the record with its requests and history. Only a new pairing can add it again. */
    public suspend fun remove(device: SavedDevice)

    public suspend fun selfRevocation(): ByteArray

    public suspend fun previewRevocation(event: ByteArray): RevocationPreview

    public suspend fun applyRevocation(preview: RevocationPreview)
}

/** The requests of the types that have their own draft (ADR-053). */
public interface DraftRequests {
    /** Checks a draft of a new request type and returns the terms that the screen shows. */
    public suspend fun preview(draft: RequestDraft): RequestTerms

    /** Signs a request of a type with its own draft. */
    public suspend fun requestTerms(draft: RequestDraft, deferred: Boolean): ByteArray
}

/** Capability of a request engine with durable storage. The UI cannot change trust itself. */
public interface PersistentRequests : RequestSession, SavedDevices, DraftRequests {
    public suspend fun cancelPending()

    public suspend fun history(): ImmutableList<RequestRecord>

    public suspend fun clearHistory()

    /** Checks a draft locally without opening a journal transaction. */
    public suspend fun diagnosePayment(payment: PaymentInput): PaymentField?

    public suspend fun preview(payment: PaymentInput): RequestTerms.ClaimConfirmation

    public suspend fun preview(action: Consent.Family): Consent.Family

    public suspend fun target(contact: SavedContact, change: DeviceChange): Consent.Device

    public suspend fun requestConsent(terms: Consent): ByteArray

    public suspend fun requestPayment(payment: PaymentInput): ByteArray

    /** With no payment, the 24-hour request checks the selected contact. */
    public suspend fun requestDeferred(payment: PaymentInput?): ByteArray
}

/** A local journal key. It cannot authorize a request. */
public class HistoryRef internal constructor(bytes: ByteArray) {
    private val value = bytes.copyOf()

    /** Ambiguous and missing keys must leave the full history available. */
    public fun match(records: List<RequestRecord>): RequestRecord? = records.singleOrNull {
        it.incoming && it.historyRef == this
    }

    override fun equals(other: Any?): Boolean =
        other is HistoryRef && value.contentEquals(other.value)

    override fun hashCode(): Int = value.contentHashCode()

    override fun toString(): String = "HistoryRef(..)"
}
