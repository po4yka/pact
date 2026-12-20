// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import dev.po4yka.pact.core.ffi.generated.trial.TrialManagement
import dev.po4yka.pact.core.ffi.generated.trial.TrialRemoteAction
import dev.po4yka.pact.core.ffi.generated.trial.TrialRemoteView
import java.util.Date

public enum class RemoteCommand {
    RESUME,
    CREATE,
    OPEN,
    COMPARE,
    PREVIEW,
    ENDORSE,
    DELEGATE,
    SIGN,
    CLOSE,
    PLAN,
    REPLY_SENT;

    internal fun trial(): TrialRemoteAction = TrialRemoteAction.valueOf(name)
}

public class RemoteProgress internal constructor(view: TrialRemoteView) {
    public val delivery: String = view.delivery
    public val verification: String = view.verification
    public val stage: String =
        if (delivery.isEmpty() && view.stage in listOf("offer", "first")) "plan" else view.stage
    private val witnesses = view.witnesses

    public fun canWitness(contact: SavedContact): Boolean = witnesses.any {
        it.contentEquals(contact.id())
    }

    public val peer: String = view.peer
    public val packet: ByteArray = view.packet
    public val reference: ByteArray = view.reference
    public val code: String = view.code
    public val method: String = view.method
    public val expires: Date = Date(view.expires.toLong())
}

public interface RemotePairing {
    public suspend fun remote(
        command: RemoteCommand,
        bytes: ByteArray = byteArrayOf(),
        text: String = "",
        witness: SavedContact? = null,
    ): RemoteProgress
}

internal fun TrialExchange.remoteProgress(
    command: RemoteCommand,
    bytes: ByteArray,
    text: String,
    witness: SavedContact?,
    signer: TrialManagement,
): RemoteProgress =
    RemoteProgress(remotePair(command.trial(), bytes, text, witness?.id() ?: byteArrayOf(), signer))
