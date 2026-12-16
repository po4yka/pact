// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import dev.po4yka.pact.feature.request.InboxModel
import kotlin.time.Duration

/**
 * The trial session of the process: the inbox [model] and the function [retire] that cancels the
 * open system prompt of its signer.
 */
internal class TrialSession(val model: InboxModel, val retire: () -> Unit)

/**
 * Keeps the trial session in memory for the whole process, so that a rotation or a new activity
 * does not end it. Nothing of it goes to disk or to a saved state.
 *
 * The vault locks at each background entry. The trial session survives a background stay that is
 * shorter than [limit] (ADR-038, debug and trial builds only). A [limit] of zero ends the session
 * at each background entry. All calls run on the main thread.
 *
 * [clock] gives the time in milliseconds, with the time of deep sleep. [schedule] runs a task after
 * a delay in milliseconds and returns the function that cancels the task. [open] makes the session
 * at the first use. It returns null when the build has no session.
 */
internal class TrialSessionHolder(
    private val limit: Duration,
    private val clock: () -> Long,
    private val schedule: (Long, () -> Unit) -> () -> Unit,
    private val open: () -> TrialSession?,
) {
    private var session: TrialSession? = null
    private var opened = false
    private var backgroundSince: Long? = null
    private var cancelTimer: (() -> Unit)? = null

    /**
     * The session, or null when the build has none. The call first ends a session that stayed in
     * the background for the limit or longer.
     */
    fun session(): TrialSession? {
        endWhenDue()
        if (!opened) {
            opened = true
            session = open()
        }
        return session
    }

    /**
     * Records the background entry. The call cancels an open system prompt, also when the session
     * survives. The session ends now when the limit is zero.
     */
    fun enterBackground() {
        session?.retire?.invoke()
        if (backgroundSince != null || session == null) return
        if (limit <= Duration.ZERO) {
            end()
            return
        }
        backgroundSince = clock()
        arm(limit.inWholeMilliseconds)
    }

    /**
     * Records the return to the foreground. The session ends if it stayed in the background for the
     * limit or longer. Else it stays, and the timer stops.
     */
    fun enterForeground() {
        endWhenDue()
        stopTimer()
    }

    /** Ends the session: cancels the prompt, ends the native session, and clears the inbox. */
    fun end() {
        stopTimer()
        session?.let {
            it.retire()
            it.model.lock()
        }
    }

    private fun stopTimer() {
        backgroundSince = null
        cancelTimer?.invoke()
        cancelTimer = null
    }

    private fun remaining(): Long? = backgroundSince?.let {
        limit.inWholeMilliseconds - (clock() - it)
    }

    private fun endWhenDue() {
        val left = remaining() ?: return
        if (left <= 0) end()
    }

    private fun arm(delay: Long) {
        cancelTimer =
            schedule(delay) {
                cancelTimer = null
                val left = remaining() ?: return@schedule
                if (left <= 0) end() else arm(left)
            }
    }
}
