// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule

/** The Requests destination of one contact, with a journal in memory. */
open class ContactScreenHarness {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private val directory = Directory()
    internal var contact = testContact(ContactAccess.Ordinary)
    internal var review: PreparedRequest? = null
    internal var input by mutableStateOf<IncomingTransfer?>(null)
    internal var opened = 0
    private val engine =
        object : PersistentRequests by directory {
            override suspend fun snapshot(requested: SavedContact?) = composed(requested)

            override suspend fun contacts() = persistentListOf(contact)

            override suspend fun select(contact: SavedContact): ResumedContact {
                directory.select(contact)
                return ResumedContact(contact, null, review, null)
            }
        }
    private lateinit var model: InboxModel

    internal fun show(select: Boolean = true, dark: Boolean = false) {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            Themed(dark) {
                RequestsHost(
                    model,
                    qrMatrix = ::fakeQrMatrix,
                    scanner = PLACEHOLDER_SCANNER,
                    transfers = transferSlots(model, input, { input = null }, platform, HAPTICS),
                    openContacts = { opened++ },
                )
            }
        }
        compose.runOnIdle { model.unlock() }
        if (select) compose.runOnIdle { model.select(contact) }
        compose.waitForIdle()
    }

    internal fun testContact(
        access: ContactAccess,
        rotationPending: Boolean = false,
        requestKinds: Set<RequestKind> = emptySet(),
    ) =
        SavedContact(
            byteArrayOf(1),
            "Nino Beridze Pixel",
            "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186",
            introduced = false,
            access = access,
            rotationPending = rotationPending,
            requestKinds = requestKinds,
        )

    internal companion object {
        const val CHECK = "Send a contact check"
        const val OTHER = "Other requests"
        const val LATER = "Send a 24-hour contact check"
        const val PAYMENT = "Payment request"
        const val APPROVAL = "Ask for approval"
        const val DETAILS = "Ask to confirm a number or account"
        const val OPINION = "Ask for a payment opinion"
        val HAPTICS = TransferHaptics(true) {}
    }
}
