// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** The number of codes that the two phones show in turn. */
public const val PAIRING_CODES: Int = 5

private const val LAST_OFFER_CODE = 2

/** The answer of the user to the question who the other person is. */
public sealed interface PairingChoice {
    /** The person is not in the contact list. */
    public data object NewContact : PairingChoice

    /** The person has a new phone. The core blocks the phone of [contact]. */
    public class ReplaceContact(public val contact: SavedContact) : PairingChoice

    /** The person has the same phone. The new link replaces the link with [contact]. */
    public class ChangeRelationship(public val contact: SavedContact) : PairingChoice
}

/** The step of a pairing that the core saved. */
public enum class PairingStage {
    /** Show the code of this phone, then scan the code of the other phone. */
    Offer,

    /** Show the permissions and wait for the confirmation of the user. */
    Review,

    /** Show the signed messages, then scan the answer of the other phone. */
    Confirmation,

    /** The other phone is verified. The user must confirm one more time. */
    Finish,

    /** The contact is saved. The phone that started shows the last code. */
    Complete,
}

/** What a pairing says about the biometric key of the other phone (ADR-054). */
public enum class PairingKeyNote {
    /** A new contact reports a biometric key. */
    Reported,

    /** A stored contact has a new biometric key. */
    New,

    /** A stored contact reports no biometric key any more. */
    Removed,
}

/** One type of request that the pairing permits. [deferred] is true if the answer can wait. */
public data class PairingPermission(val kind: RequestKind, val deferred: Boolean)

/**
 * An unfinished pairing in person as the core saved it (ADR-049). [peerName] is the name in the
 * offer of the other phone, and signatures cover it only when [peerVerified] is true.
 * [replacedName] is the contact whose earlier relationship ends, and [blocksReplaced] is true when
 * the core blocks the phone of that contact. [permissions] stays empty until this phone knows them.
 * [prompts] is the number of system prompts of the next confirmation. [contact] is the saved
 * contact in the last step. [keyNote] is what this pairing changes for the biometric key of the
 * other phone.
 */
public class PairingProgress(
    public val initiator: Boolean,
    public val stage: PairingStage,
    packet: ByteArray = ByteArray(0),
    public val peerName: String? = null,
    public val peerVerified: Boolean = false,
    public val replacedName: String? = null,
    public val blocksReplaced: Boolean = false,
    public val permissions: ImmutableList<PairingPermission> = persistentListOf(),
    public val prompts: Int = 0,
    public val contact: SavedContact? = null,
    public val keyNote: PairingKeyNote? = null,
) {
    private val code: ByteArray = packet.copyOf()

    /** A copy of the bytes of the code to show. Empty in a step without a code. */
    public val packet: ByteArray
        get() = code.copyOf()

    /** The number of the code that this phone shows now, from 1. Null in a step without a code. */
    public val shownCode: Int?
        get() =
            when (stage) {
                PairingStage.Offer -> if (initiator) FIRST else SECOND
                PairingStage.Confirmation -> if (initiator) THIRD else FOURTH
                PairingStage.Complete -> if (initiator) PAIRING_CODES else null
                PairingStage.Review,
                PairingStage.Finish -> null
            }

    /** True when [other] shows the same code in the same step. */
    public fun repeats(other: PairingProgress): Boolean =
        stage == other.stage && initiator == other.initiator && code.contentEquals(other.code)

    private companion object {
        const val FIRST = 1
        const val SECOND = 2
        const val THIRD = 3
        const val FOURTH = 4
    }
}

/** The kind of message in the pairing code with the number [code], from 1. */
public fun pairingQrKind(code: Int): QrKind =
    if (code <= LAST_OFFER_CODE) QrKind.Offer else QrKind.Confirmation

/**
 * The pairing in person of the trial path (ADR-049). The core saves each step, so a lock, an error
 * or a restart loses nothing: [currentPairing] gives the saved step again. A call that fails with
 * [RequestFailure.Rejected] or [RequestFailure.Cancelled] keeps the saved step.
 */
public interface InPersonPairing {
    /** The saved step, or null when no pairing is open. */
    public suspend fun currentPairing(): PairingProgress?

    /** Starts a pairing: this phone shows the first code. */
    public suspend fun startPairing(choice: PairingChoice): PairingProgress

    /** Reads the first code of the other phone from [packet] and makes the answer to it. */
    public suspend fun joinPairing(choice: PairingChoice, packet: ByteArray): PairingProgress

    /** Verifies the next code of the other phone. The same code again changes nothing. */
    public suspend fun receivePairing(packet: ByteArray): PairingProgress

    /** Signs the messages of this phone, after the user confirmed the shown step. */
    public suspend fun confirmPairing(): PairingProgress

    /** Ends the saved pairing. A saved contact stays. */
    public suspend fun closePairing()
}
