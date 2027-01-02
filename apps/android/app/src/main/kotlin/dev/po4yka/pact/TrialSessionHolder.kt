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
 * does not end it. The request engine saves its own encrypted snapshot. No UI state goes to disk.
 *
 * The vault locks at each background entry. The trial session survives a background stay that is
 * shorter than [limit] (ADR-038, debug and trial builds only). A [limit] of zero ends the session
 * at each background entry. All calls run on the main thread.
 *
 * The holder counts the started activities. The process goes to the background only when the count
 * goes to zero, so a second activity that starts before the first one stops is not a background
 * entry.
 *
 * [watchScreenOff] starts a watch of the screen-off event of the process and returns the function
 * that stops it. The watch runs while the session lives, also in the background, and a screen-off
 * event ends the session. While the screen recording is on, the holder opens no session and ends a
 * session that lives.
 *
 * [clock] gives the time in milliseconds, with the time of deep sleep. [schedule] runs a task after
 * a delay in milliseconds and returns the function that cancels the task. [open] makes the session
 * at the first use. It returns null when the build has no session. [deviceSecure] tells whether the
 * device has a secure screen lock. The approval keys need one, so the holder opens no session and
 * ends a session that lives while the device is not secure.
 */
@Suppress("TooManyFunctions")
internal class TrialSessionHolder(
    private val limit: Duration,
    private val clock: () -> Long,
    private val schedule: (Long, () -> Unit) -> () -> Unit,
    private val open: () -> TrialSession?,
    private val watchScreenOff: (() -> Unit) -> () -> Unit = { {} },
    private val deviceSecure: () -> Boolean = { true },
) {
    private var session: TrialSession? = null
    private var opened = false
    private var backgroundSince: Long? = null
    private var cancelTimer: (() -> Unit)? = null
    private var stopScreenOffWatch: (() -> Unit)? = null
    private var started = 0
    private var recording = false

    /**
     * The session, or null when the build has none or the screen recording is on. The call first
     * ends a session that stayed in the background for the limit or longer. While the screen
     * recording is on, the call ends the session and does not open one.
     */
    fun session(): TrialSession? = sessionFor(isDeviceSecure())

    /**
     * Reads the lock state once and gives it with the session that goes with it: the session is
     * null when the device is not secure, when the build has none, or while the screen recording is
     * on.
     */
    fun secureSession(): Pair<Boolean, TrialSession?> {
        val secure = isDeviceSecure()
        return secure to sessionFor(secure)
    }

    private fun sessionFor(secure: Boolean): TrialSession? {
        endWhenDue()
        if (recording || !secure) return null
        if (!opened) {
            opened = true
            session = open()
        }
        watchScreenOffWhileOpen()
        return session
    }

    /**
     * Tells whether the device has a secure screen lock. When it has none, the call ends and drops
     * the session, because it cannot sign. The next call of [session] after a lock is set opens a
     * new session.
     */
    fun isDeviceSecure(): Boolean {
        val secure = deviceSecure()
        if (!secure && opened) {
            end()
            session = null
            opened = false
        }
        return secure
    }

    /**
     * Records the state of the screen recording from the system callback. The session ends when the
     * recording is on, and no session opens until the state changes. Returns true when the state
     * changed.
     */
    fun setRecording(on: Boolean): Boolean {
        if (recording == on) return false
        recording = on
        if (on) end()
        return true
    }

    /**
     * Records the start of an activity. The first started activity is the return to the foreground.
     */
    fun activityStarted() {
        started++
        if (started == 1) enterForeground()
    }

    fun cancelPrompt() {
        session?.retire?.invoke()
    }

    /** Records the stop of an activity. The last stopped activity is the background entry. */
    fun activityStopped() {
        if (started > 0) started--
        if (started == 0) enterBackground()
    }

    /**
     * Records the background entry. The call cancels an open system prompt, also when the session
     * survives. The session ends now when the limit is zero.
     */
    fun enterBackground() {
        cancelPrompt()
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
        watchScreenOffWhileOpen()
    }

    /** Ends the session: cancels the prompt, ends the native session, and clears the inbox. */
    fun end() {
        stopTimer()
        stopScreenOffWatch?.invoke()
        stopScreenOffWatch = null
        session?.let {
            it.retire()
            it.model.lock()
        }
    }

    private fun watchScreenOffWhileOpen() {
        if (session == null || stopScreenOffWatch != null) return
        stopScreenOffWatch = watchScreenOff { end() }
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
