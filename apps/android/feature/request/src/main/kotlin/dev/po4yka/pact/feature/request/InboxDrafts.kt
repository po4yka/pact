// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestDraft
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A draft belongs to the displayed screen and its selected device. */
internal class InboxDrafts(
    private val book: StateFlow<ContactBook?>,
    private val route: MutableStateFlow<RequestRoute>,
    private val persistent: PersistentRequests?,
    private val canOpen: () -> Boolean,
    private val sendRequest: (Freshness, RequestKind, suspend () -> ByteArray) -> Unit,
) {
    fun propose() {
        val current = book.value ?: return
        val selected = current.selected ?: return
        if (canOpen() && route.value == RequestRoute.Inbox)
            route.value = RequestRoute.Proposal(selected, current.devices)
    }

    fun payment() {
        val selected = book.value?.selected ?: return
        if (canOpen() && route.value == RequestRoute.Inbox)
            route.value = RequestRoute.Payment(selected)
    }

    fun opinion() {
        val selected = book.value?.selected ?: return
        if (canOpen() && route.value == RequestRoute.Inbox)
            route.value = RequestRoute.Payment(selected, PaymentEditor(opinion = true))
    }

    fun details() {
        val selected = book.value?.selected ?: return
        if (canOpen() && route.value == RequestRoute.Inbox) route.value = DetailsRoute(selected)
    }

    /**
     * Opens the same draft again after a cancelled prompt. The reload of the directory makes new
     * contact objects, so the draft needs a new route.
     */
    fun reopen(screen: RequestRoute): Boolean {
        val current = book.value
        val selected = current?.selected ?: return false
        val next =
            when (screen) {
                is RequestRoute.Proposal ->
                    RequestRoute.Proposal(selected, current.devices, screen.editor).takeIf {
                        screen.contact.deviceId == selected.deviceId
                    }
                is RequestRoute.Payment ->
                    RequestRoute.Payment(selected, screen.editor).takeIf {
                        screen.contact.deviceId == selected.deviceId
                    }
                is DetailsRoute ->
                    DetailsRoute(selected, screen.editor).takeIf {
                        screen.contact.deviceId == selected.deviceId
                    }
                else -> null
            }
        if (next != null) route.value = next
        return next != null
    }

    fun sendDeferredCheck(displayed: ContactBook) {
        if (
            route.value == RequestRoute.Inbox &&
                book.value === displayed &&
                displayed.selected != null
        )
            sendRequest(Freshness.Deferred, RequestKind.ContactCheck) {
                checkNotNull(persistent).requestDeferred(null)
            }
    }

    fun sendPayment(
        screen: RequestRoute.Payment,
        draft: PaymentInput,
        deferred: Boolean = false,
    ) {
        val editor = screen.editor
        if (editor.opinion) {
            val opinion = RequestDraft.Opinion(draft, editor.claimedRequester)
            sendTerms(screen, screen.contact, opinion, deferred)
        } else if (screen === route.value && screen.contact === book.value?.selected)
            sendRequest(
                if (deferred) Freshness.Deferred else Freshness.Interactive,
                RequestKind.ClaimConfirmation,
            ) {
                val api = checkNotNull(persistent)
                if (deferred) api.requestDeferred(draft) else api.requestPayment(draft)
            }
    }

    /** Signs new details or a request for an opinion from the displayed draft. */
    fun sendTerms(
        screen: RequestRoute,
        contact: SavedContact,
        draft: RequestDraft,
        deferred: Boolean,
    ) {
        if (screen === route.value && contact === book.value?.selected)
            sendRequest(
                if (deferred) Freshness.Deferred else Freshness.Interactive,
                draft.kind,
            ) {
                checkNotNull(persistent).requestTerms(draft, deferred)
            }
    }

    fun sendConsent(screen: RequestRoute.Proposal, terms: Consent) {
        if (screen === route.value && screen.contact === book.value?.selected)
            sendRequest(Freshness.Interactive, terms.kind) {
                checkNotNull(persistent).requestConsent(terms)
            }
    }
}

internal val Consent.kind: RequestKind
    get() =
        when (this) {
            is Consent.Family -> RequestKind.ActionApproval
            is Consent.Device ->
                when (change) {
                    DeviceChange.Admission -> RequestKind.DeviceAdmission
                    DeviceChange.Revocation -> RequestKind.DeviceRevocation
                }
        }

internal val RequestDraft.kind: RequestKind
    get() =
        when (this) {
            is RequestDraft.Details -> RequestKind.DetailsConfirmation
            is RequestDraft.Opinion -> RequestKind.PaymentOpinion
        }
