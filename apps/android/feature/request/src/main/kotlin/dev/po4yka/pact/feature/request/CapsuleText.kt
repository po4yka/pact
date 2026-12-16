// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import java.util.Base64

/**
 * The text form of a request capsule or an answer capsule (ADR-038): the prefix `pact1:` and the
 * unpadded base64url text of the capsule bytes. The text goes through the system share sheet.
 */
object CapsuleText {
    /** The prefix of each text of a capsule. */
    const val PREFIX: String = "pact1:"

    /** The longest text that [decode] reads, in characters. A longer text is not a capsule. */
    const val MAX_LENGTH: Int = 64 * 1024

    /** The text of [capsule]. */
    fun encode(capsule: ByteArray): String =
        PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(capsule)

    /**
     * The bytes of the capsule in [text], or null when [text] is not the text of a capsule. The
     * function removes the white space at both ends, checks the length before it decodes it, and
     * accepts no other text.
     */
    fun decode(text: String): ByteArray? {
        val trimmed = text.trim()
        val body =
            trimmed
                .takeIf { it.length <= MAX_LENGTH && it.startsWith(PREFIX) }
                ?.removePrefix(PREFIX)
        return body?.takeIf { it.isNotEmpty() }?.let(::decodeBody)
    }

    private fun decodeBody(body: String): ByteArray? =
        try {
            Base64.getUrlDecoder().decode(body)
        } catch (_: IllegalArgumentException) {
            null
        }
}
