// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

/** Both devices must already have verified their pairing on this installation. */
public interface DeviceEnrollment {
    public suspend fun deviceProof(primary: SavedContact): ByteArray

    public suspend fun admitDevice(secondary: SavedContact, proof: ByteArray): ByteArray

    public suspend fun acceptDevice(event: ByteArray)

    public suspend fun deviceLinks(): List<DeviceAssociation>
}

public class DeviceAssociation(
    public val primaryName: String,
    public val primaryId: String,
    public val secondaryName: String,
    public val secondaryId: String,
    public val event: ByteArray,
)

/** Only a possession proof needs signatures from both pairs of keys. */
internal fun SigningAction.forKey(management: Boolean): SigningAction {
    val purpose =
        if (this == SigningAction.DeviceProof && management) SigningAction.ManagementProof else this
    if (purpose.management != management) throw DecisionException(DecisionFailure.Unavailable)
    return purpose
}
