// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

/**
 * The protected local state of the request engine. Only Rust interprets the bytes. The caller owns
 * the input buffers and clears them after each call.
 */
public interface RequestStore {
    /** Cancels an unfinished prompt and discards the current session key. */
    public fun lock()

    /** Returns an empty array only before the first commit. */
    public fun load(): ByteArray

    /** Atomically replaces [expected] with [next]. Rejects stale data and storage errors. */
    public fun commit(expected: ByteArray, next: ByteArray)

    /** Identifies the current boot, or this process if no boot counter is available. */
    public fun bootId(): String
}
