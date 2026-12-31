// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialDeviceLink
import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import dev.po4yka.pact.core.ffi.generated.trial.TrialRemoval
import dev.po4yka.pact.core.ffi.generated.trial.TrialSavedDevice
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

internal fun TrialExchange.savedContacts(): ImmutableList<SavedContact> {
    val members = circleMembers()
    val links = trustHistory().map { link -> link.display() }
    val tasks = recoveryTasks()
    return contacts()
        .map { device ->
            val origin = members.firstOrNull { member ->
                member.id.contentEquals(device.relationshipId)
            }
            device.toModel(
                origin?.introduced,
                links.accessFor(device.deviceId),
                tasks,
                requestAccess(device.relationshipId),
            )
        }
        .toImmutableList()
}

internal fun TrialExchange.sender(capsule: ByteArray): SavedContact? =
    deliveryContact(capsule)?.let { id ->
        savedContacts().singleOrNull { it.id().contentEquals(id) }
    }

internal fun TrialSavedDevice.toModel(): SavedDevice =
    SavedDevice(
        relationshipId,
        deviceName,
        deviceId,
        blocked,
        when (removal) {
            TrialRemoval.ALLOWED -> DeviceRemoval.Allowed
            TrialRemoval.REVOKED -> DeviceRemoval.Revoked
            TrialRemoval.LINKED -> DeviceRemoval.Linked
            TrialRemoval.RETIRED -> DeviceRemoval.Retired
        },
    )

internal fun TrialExchange.resumeContact(
    contact: SavedContact,
    keyEnded: () -> Boolean,
): ResumedContact? {
    val id = contact.id()
    if (
        contact.access == ContactAccess.Paused ||
            deviceRotation().pending.any { peer -> peer.contentEquals(id) } ||
            currentRotation(id).display().pausesRequests
    ) {
        beginPairing()
        return null
    }
    val restored = select(id)
    return ResumedContact(
        restored.contact.toModel(
            contact.introduced,
            contact.access,
            requests = requestAccess(restored.contact.relationshipId),
        ),
        restored.outgoing,
        restored.review?.toModel(keyEnded),
        restored.reply,
        restored.pending,
    )
}

public class DeviceGeneration
internal constructor(
    public val generation: ULong,
    private val pending: List<ByteArray>,
    public val overlap: Boolean,
) {
    public val count: Int
        get() = pending.size

    public fun needsOffer(contact: SavedContact): Boolean = pending.any {
        it.contentEquals(contact.id())
    }
}

public interface DeviceRotations {
    public suspend fun deviceRotation(): DeviceGeneration

    public suspend fun startDeviceRotation(emergency: Boolean): DeviceGeneration

    public suspend fun currentRotation(contact: SavedContact): DeviceRotation

    public suspend fun startRotation(contact: SavedContact): DeviceRotation

    public suspend fun advanceRotation(contact: SavedContact, packet: ByteArray): DeviceRotation
}

public interface ContactIntroductions {
    public suspend fun introduceContact(
        secondary: SavedContact,
        contact: SavedContact,
    ): ContactIntroduction

    public suspend fun previewIntroduction(
        primary: SavedContact,
        packet: ByteArray,
    ): ContactIntroduction

    public suspend fun advanceIntroduction(
        primary: SavedContact,
        packet: ByteArray,
    ): ContactIntroduction

    public suspend fun currentIntroduction(): ContactIntroduction?

    public suspend fun cancelIntroduction()
}

public interface TrustCircle {
    public suspend fun circleMembers(): List<CircleMember>

    public suspend fun setCircleMember(id: ByteArray, enabled: Boolean)

    public suspend fun trustUpdate(peer: ByteArray, subject: ByteArray): ByteArray

    public suspend fun inspectTrustUpdate(peer: ByteArray, packet: ByteArray): CircleReport

    public suspend fun applyTrustUpdate(peer: ByteArray, subject: ByteArray, packet: ByteArray)
}

/** Both devices must already have verified their pairing on this installation. */
public interface DeviceEnrollment :
    DeviceRotations, ContactIntroductions, TrustCircle, TrustHistoryReader {
    public suspend fun deviceProof(primary: SavedContact): ByteArray

    public suspend fun admitDevice(secondary: SavedContact, proof: ByteArray): ByteArray

    public suspend fun inspectDevice(event: ByteArray): DeviceAssociation

    public suspend fun acceptDevice(event: ByteArray)

    public suspend fun deviceLinks(): List<DeviceAssociation>
}

internal fun TrialDeviceLink.display(): DeviceAssociation =
    DeviceAssociation(primaryName, primaryId, secondaryName, secondaryId, event)

public class DeviceAssociation(
    public val primaryName: String,
    public val primaryId: String,
    public val secondaryName: String,
    public val secondaryId: String,
    public val event: ByteArray,
)

/** Only a possession proof and a pairing need signatures from both pairs of keys. */
internal fun SigningAction.forKey(management: Boolean): SigningAction {
    val purpose =
        when {
            this == SigningAction.DeviceProof && management -> SigningAction.ManagementProof
            this == SigningAction.RemoteProof && management -> SigningAction.RemoteManagement
            this == SigningAction.Pairing && management -> SigningAction.PairingManagement
            else -> this
        }
    if (purpose.management != management) throw DecisionException(DecisionFailure.Unavailable)
    return purpose
}
