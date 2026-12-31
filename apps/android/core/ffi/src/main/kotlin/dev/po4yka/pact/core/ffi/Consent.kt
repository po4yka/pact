// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

public enum class RequestKind {
    ContactCheck,
    ClaimConfirmation,
    ActionApproval,
    DeviceAdmission,
    DeviceRevocation,
    DetailsConfirmation,
    PaymentOpinion,
}

public enum class FamilyTask {
    CollectChild,
    HandOverKeys,
}

public enum class DeviceChange {
    Admission,
    Revocation,
}

public sealed interface Consent : RequestTerms {
    public data class Family(
        public val task: FamilyTask,
        public val subject: String,
        public val place: String,
        public val atUtc: String,
    ) : Consent {
        override fun toString(): String = "Family(..)"
    }

    public data class Device(
        public val change: DeviceChange,
        public val deviceId: String,
        public val bundleHash: String,
    ) : Consent {
        override fun toString(): String = "Device(..)"
    }
}
