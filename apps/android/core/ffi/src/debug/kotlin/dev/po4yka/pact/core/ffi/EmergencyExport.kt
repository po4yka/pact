// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.trialReadEmergency

public interface EmergencyExport {
    public suspend fun emergencyCopy(event: ByteArray): ByteArray
}

public class EmergencyCopy
internal constructor(public val deviceId: String, public val event: ByteArray)

public fun readEmergencyCopy(bytes: ByteArray): EmergencyCopy = trialCall {
    val copy = trialReadEmergency(bytes)
    EmergencyCopy(copy.deviceId, copy.event)
}
