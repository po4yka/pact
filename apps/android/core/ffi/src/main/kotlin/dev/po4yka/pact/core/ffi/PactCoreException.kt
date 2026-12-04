// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

/** The typed error categories of the core (docs/ARCHITECTURE.md §15.6). */
public enum class PactErrorCategory {
    UNSUPPORTED_CAPABILITY,
    LOCKED,
    CANCELLED,
    INVALID_EVIDENCE,
    STALE_STATE,
    STORAGE_FAILURE,
    MALFORMED_INPUT,
    INTERNAL_FAILURE,
    /** The commit succeeded, but a later step failed. The next open shows the current state. */
    OUTCOME_UNKNOWN,
}

/**
 * The core rejected a call.
 *
 * The exception has a category and no other data, so a log of it cannot contain request data. It is
 * always a rejection: no caller reacts to it with a weaker operation (AGENTS.md, invariant 3).
 */
public class PactCoreException(public val category: PactErrorCategory) : Exception(category.name)
