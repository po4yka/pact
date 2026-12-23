// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A draft belongs to the displayed screen and its selected device. */
internal class InboxDrafts(
    private val book: StateFlow<ContactBook?>,
    private val route: MutableStateFlow<RequestRoute>,
    private val persistent: PersistentRequests?,
    private val canOpen: () -> Boolean,
    private val sendRequest: (Freshness, suspend () -> ByteArray) -> Unit,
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

    fun sendDeferredCheck(displayed: ContactBook) {
        if (
            route.value == RequestRoute.Inbox &&
                book.value === displayed &&
                displayed.selected != null
        )
            sendRequest(Freshness.Deferred) { checkNotNull(persistent).requestDeferred(null) }
    }

    fun sendPayment(
        screen: RequestRoute.Payment,
        draft: PaymentInput,
        deferred: Boolean = false,
    ) {
        if (screen === route.value && screen.contact === book.value?.selected)
            sendRequest(if (deferred) Freshness.Deferred else Freshness.Interactive) {
                val api = checkNotNull(persistent)
                if (deferred) api.requestDeferred(draft) else api.requestPayment(draft)
            }
    }

    fun sendConsent(screen: RequestRoute.Proposal, terms: Consent) {
        if (screen === route.value && screen.contact === book.value?.selected)
            sendRequest(Freshness.Interactive) { checkNotNull(persistent).requestConsent(terms) }
    }
}
