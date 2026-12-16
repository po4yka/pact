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
     * The text of [clip] as a [String], or null when [clip] is null or longer than [MAX_LENGTH].
     * The function checks the length before it copies the text, so a large clip never becomes a
     * string.
     */
    fun bounded(clip: CharSequence?): String? = clip?.takeIf { it.length <= MAX_LENGTH }?.toString()

    /**
     * The bytes of the capsule in [text], or null when [text] is not the text of a capsule. The
     * function checks the length of the whole text first, with its white space, then removes the
     * white space at both ends and decodes the rest. It accepts no other text.
     */
    fun decode(text: String): ByteArray? {
        if (text.length > MAX_LENGTH) return null
        val body = text.trim().takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)
        return body?.takeIf { it.isNotEmpty() }?.let(::decodeBody)
    }

    private fun decodeBody(body: String): ByteArray? =
        try {
            Base64.getUrlDecoder().decode(body)
        } catch (_: IllegalArgumentException) {
            null
        }
}
