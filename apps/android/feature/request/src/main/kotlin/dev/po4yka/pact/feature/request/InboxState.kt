// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.retain.RetainedValuesStoreRegistry
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.Instant
import kotlinx.collections.immutable.ImmutableList

/** The kind of capsule that the send screen sends. */
enum class SendKind {
    /** A request that waits for an answer. */
    Request,

    /** The signed answer to a request. */
    Answer,
}

/** A short message of the inbox. The next action of the user removes it. */
enum class InboxMessage {
    /** The clipboard has no text of a Pact capsule. */
    NothingUsable,

    /** The Rust core did not open the text, and the session with the contact ended. */
    CouldNotOpen,

    /** The Rust core did not make the request, and the session with the contact ended. */
    RequestFailed,
    Locked,
    StorageFailed,
    PromptCancelled,
    Revoked,
    Removed,
    /** The change after the confirmation did not finish. */
    RevocationFailed,

    /** The text or the file has no signed revocation. */
    NotRevocation,

    /** The core did not verify the revocation for a saved device. */
    RevocationUnverified,
    Cancelled,
    HistoryCleared,
    Restored,
    NotSendable,
    RotationPending,

    /** A received capsule names a contact whose requests the trust policy pauses. */
    ContactPaused,

    /** The time of the incoming request ended while the list showed it. */
    Expired,
    PairingInterrupted,
    RecoveryKeyLost,
    /** The request type of a remote contact does not open before [InboxState.opensAt]. */
    NotOpen,
}

/**
 * What the inbox shows (ADR-038): one paired device and one operation at a time. The state keeps no
 * capsule bytes: [InboxModel] keeps them in memory and gives the text of a capsule only to the send
 * screen.
 */
@Immutable
data class InboxState(
    /** True when the session has a paired contact. */
    val hasContact: Boolean = false,
    /** The request that waits for the decision of the user. */
    val incoming: PreparedRequest? = null,
    /** True when the request of this device waits for an answer. */
    val outgoing: Boolean = false,
    /** The type of that request, or null when the journal does not have it. */
    val outgoingKind: RequestKind? = null,
    val outgoingDeadline: SentDeadline? = null,
    /** True when a signed answer waits for the send, until the next review. */
    val answer: Boolean = false,
    /** The deadline of the request that the answer is for. */
    val answerDeadline: SentDeadline? = null,
    /** The message of the last action, or null. */
    val message: InboxMessage? = null,
    /** For [InboxMessage.NotOpen]. */
    val opensAt: Instant? = null,
    /** Each action adds one. The same message after a second action is thus a new message. */
    internal val action: Int = 0,
    /** A request on a retired route can only receive an answer. */
    val receiveOnly: Boolean = false,
    val historyCount: Int? = null,
    /** An uncertain decision needs a new, explicit unlock before history can open. */
    val checkHistoryAfterUnlock: Boolean = false,
    internal val historyRef: dev.po4yka.pact.core.ffi.HistoryRef? = null,
)

/** The message of a failed request. A type that is not open yet names its time. */
internal fun InboxState.failed(error: RequestException, message: InboxMessage): InboxState {
    val opensAt = error.opensAt.takeIf { error.failure == RequestFailure.NotOpen }
    val notice =
        when {
            error.failure == RequestFailure.Cancelled -> InboxMessage.PromptCancelled
            opensAt != null -> InboxMessage.NotOpen
            else -> message
        }
    return copy(message = notice, opensAt = opensAt)
}

@Immutable data class SentDeadline(val freshness: Freshness, val at: Instant)

/** The screen of the request flow that the Requests destination shows (local state only). */
sealed interface RequestRoute {
    /** The inbox. */
    data object Inbox : RequestRoute

    /** The route keeps the draft of [editor] through a new activity. No draft goes to disk. */
    class Proposal
    internal constructor(
        val contact: SavedContact,
        val devices: ImmutableList<SavedContact>,
        internal val editor: ConsentEditor = ConsentEditor(),
    ) : RequestRoute

    /** The route keeps the draft of [editor] through a new activity. No draft goes to disk. */
    class Payment
    internal constructor(
        val contact: SavedContact,
        internal val editor: PaymentEditor = PaymentEditor(),
    ) : RequestRoute

    class History(
        val records: ImmutableList<RequestRecord>,
        val contact: SavedContact? = null,
        val lookup: Boolean? = null,
    ) : RequestRoute

    /** The ways to save and to send [text], the signed revocation code of this phone. */
    class Export(val text: String) : RequestRoute

    /** The blocked devices of the current directory. */
    data object Blocked : RequestRoute

    /** The tools for the devices of the user and for recovery. */
    data object Manage : RequestRoute

    /** The ways to give the revocation code of a contact who lost a phone. */
    data object Check : RequestRoute

    /** The result of a check that blocked [device]. */
    class Revoked(val device: RevocationPreview) : RequestRoute

    /** The tools of these screens change the directory, so the model loads it again after them. */
    val hasTools: Boolean
        get() = this == Inbox || this == Manage

    /** The review of [request] and its decision [flow]. */
    class Review(val request: PreparedRequest, val flow: DecisionFlow) : RequestRoute

    /** The result of an answer. [contact] and [request] tell which request it is for. */
    class Result(
        val result: ResponseResult,
        val contact: SavedContact? = null,
        val request: RequestRecord? = null,
    ) : RequestRoute

    /** The send screen of a capsule of [kind]. */
    data class Send(val kind: SendKind, val contact: SavedContact? = null) : RequestRoute

    /** The pairing flow of [model]. */
    class Pairing(val model: PairingModel) : RequestRoute
}

/**
 * The actions of the inbox. [paste] gets the text of the primary clip, or null. [endSession] ends
 * the trial session of the process. It is null in a build that has no such action (ADR-038). [pair]
 * opens the pairing flow. It is null in a build that has no QR scanner, and then the inbox without
 * a contact shows no pairing action. [history] opens the request history from the bar of the
 * directory.
 */
@Immutable
data class InboxActions(
    val openIncoming: () -> Unit,
    val sendRequestAgain: () -> Unit,
    val sendAnswerAgain: () -> Unit,
    val sendContactCheck: () -> Unit,
    val paste: (String?) -> Unit,
    val endSession: (() -> Unit)? = null,
    val pair: (() -> Unit)? = null,
    val history: (() -> Unit)? = null,
    val contacts: (() -> Unit)? = null,
)

/**
 * The parts of the Requests destination that only a saved contact has. [header] shows who the
 * contact is, [others] the requests below the contact check, and [tools] the ways to receive an
 * item below the paste action.
 */
internal class InboxSections(
    val header: LazyListScope.() -> Unit = {},
    val others: LazyListScope.() -> Unit = {},
    val tools: (@Composable () -> Unit)? = null,
)

internal class SavedActions(
    val canPair: Boolean,
    val tools: TransferSlots?,
    val kept: RetainedValuesStoreRegistry? = null,
    val openRequests: (() -> Unit)? = null,
)
