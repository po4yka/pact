// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialCircleMember
import dev.po4yka.pact.core.ffi.generated.trial.TrialCircleStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntroduction
import dev.po4yka.pact.core.ffi.generated.trial.TrialRotation
import dev.po4yka.pact.core.ffi.generated.trial.TrialRotationPhase

public enum class RotationPhase {
    Idle,
    Offer,
    Challenge,
    Proof,
    Complete,
}

public class DeviceRotation(public val phase: RotationPhase, public val packet: ByteArray) {
    public val pausesRequests: Boolean =
        phase == RotationPhase.Offer || phase == RotationPhase.Challenge
}

public class ContactIntroduction(
    public val peerName: String,
    public val peerId: String,
    public val step: Int,
    public val packet: ByteArray,
)

public enum class CircleStatus {
    Paired,
    LocalBlock,
    Revoked,
}

public class CircleMember(
    public val id: ByteArray,
    public val name: String,
    public val fingerprint: String,
    public val member: Boolean,
    status: CircleStatus,
    public val introduced: Boolean,
) {
    public val blocked: Boolean = status != CircleStatus.Paired
    public val hasEvent: Boolean = status == CircleStatus.Revoked
}

public class CircleReport(
    public val subject: CircleMember,
    public val issuedMillis: Long,
    public val revocation: Boolean,
)

internal fun TrialCircleMember.display(): CircleMember =
    CircleMember(
        id,
        name,
        fingerprint,
        member,
        when (status) {
            TrialCircleStatus.PAIRED -> CircleStatus.Paired
            TrialCircleStatus.LOCAL_BLOCK -> CircleStatus.LocalBlock
            TrialCircleStatus.REVOKED -> CircleStatus.Revoked
        },
        introduced,
    )

internal fun TrialIntroduction.display(): ContactIntroduction =
    ContactIntroduction(peerName, peerId, step.toInt(), packet)

internal fun TrialRotation.display(): DeviceRotation =
    DeviceRotation(
        when (phase) {
            TrialRotationPhase.IDLE -> RotationPhase.Idle
            TrialRotationPhase.OFFER -> RotationPhase.Offer
            TrialRotationPhase.CHALLENGE -> RotationPhase.Challenge
            TrialRotationPhase.PROOF -> RotationPhase.Proof
            TrialRotationPhase.COMPLETE -> RotationPhase.Complete
        },
        packet,
    )
