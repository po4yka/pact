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
    const val MAX_LENGTH: Int = 96 * 1024

    /** The text of [capsule]. */
    fun encode(capsule: ByteArray): String =
        PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(capsule)

    /**
     * The message for another app: [note] tells the reader what to do, and the capsule [text] is
     * the last paragraph. The note must not give the kind, the terms or the deadline (ADR-051).
     */
    fun message(note: String, text: String): String = "$note\n\n$text"

    /**
     * The text of [clip] as a [String], or null when [clip] is null or longer than [MAX_LENGTH].
     * The function checks the length before it copies the text, so a large clip never becomes a
     * string.
     */
    fun bounded(clip: CharSequence?): String? = clip?.takeIf { it.length <= MAX_LENGTH }?.toString()

    /**
     * The bytes of the capsule in [text], or null when [text] does not have exactly one capsule.
     * The function checks the length of the whole text first. White space separates the capsule
     * from the note that [message] adds and from the text that a messenger adds.
     */
    fun decode(text: String): ByteArray? {
        if (text.length > MAX_LENGTH) return null
        val body = candidates(text).singleOrNull()?.removePrefix(PREFIX)
        return body?.takeIf { it.isNotEmpty() }?.let(::decodeBody)
    }

    /** The words of [text] that look like a capsule. They can be damaged. */
    internal fun candidates(text: String): List<String> =
        text.split(SPACE).filter { it.startsWith(PREFIX) }

    private val SPACE = Regex("[\\s\\p{Z}]+")

    private fun decodeBody(body: String): ByteArray? =
        try {
            Base64.getUrlDecoder().decode(body)
        } catch (_: IllegalArgumentException) {
            null
        }
}
