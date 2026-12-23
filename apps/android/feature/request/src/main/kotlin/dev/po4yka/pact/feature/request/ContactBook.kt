// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SavedDevice
import java.util.Base64
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** The contact directory and the signed records for this foreground session. */
internal class ContactBook(
    val devices: ImmutableList<SavedContact>,
    val selected: SavedContact?,
    val hasIdentity: Boolean,
    val remoteStage: String = "",
    val added: NewContact? = null,
    val saved: ImmutableList<SavedDevice> = persistentListOf(),
)

/** A received capsule and the contact that its route names, or null when no route matches. */
internal class Arrival(val capsule: ByteArray, val contact: SavedContact?)

internal val SavedContact.label: String
    get() = "${isolated(name)} · $deviceId"

/**
 * The displayed form of a remote verification method. For a witness, the Rust core gives `name ·
 * fingerprint` as one text. The name then gets an isolate.
 */
internal fun remoteMethod(method: String): String {
    val name = method.substringBeforeLast(" · ", "")
    return isolated(name) + method.substring(name.length)
}

/** [remoteMethod], with the channel names that the app translates. */
@Composable
@ReadOnlyComposable
internal fun remoteMethodLabel(method: String): String =
    when (method) {
        "Other" -> stringResource(R.string.remote_other)
        "Telegram" -> stringResource(R.string.remote_telegram_name)
        else -> remoteMethod(method)
    }

internal object RevocationText {
    private const val PREFIX = "pact-revoke1:"
    private const val MAX_BYTES = 8 * 1024
    private const val MAX_BODY = (MAX_BYTES * 4 + 2) / 3

    fun encode(bytes: ByteArray): String =
        PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun decode(text: String?): ByteArray? {
        if (text == null || text.length > PREFIX.length + MAX_BODY || !text.startsWith(PREFIX)) {
            return null
        }
        return try {
            val bytes = Base64.getUrlDecoder().decode(text.substring(PREFIX.length))
            bytes.takeIf { it.size in 1..MAX_BYTES && encode(it) == text }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
