// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.trialFile
import dev.po4yka.pact.core.ffi.generated.trial.trialReadFile

public class TransferPacket(public val packet: ByteArray, public val revocation: Boolean)

/** These functions only parse the carrier. The exchange must still verify its contents. */
public fun encodeFile(packet: ByteArray, revocation: Boolean): ByteArray = trialCall {
    trialFile(packet, revocation)
}

public fun decodeFile(file: ByteArray): TransferPacket = trialCall {
    trialReadFile(file).let { TransferPacket(it.packet, it.revocation) }
}
