// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import android.view.WindowManager
import java.util.function.Consumer
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The time that the trial session can stay in the background (ADR-038, debug and trial builds). At
 * this time or later, the session ends.
 */
internal val TRIAL_BACKGROUND_IDLE_LIMIT: Duration = 5.minutes

/** The debug policy: the trial session survives a short background stay. */
internal fun trialBackgroundLimit(): Duration = TRIAL_BACKGROUND_IDLE_LIMIT

/** The debug build has a trial session, so it needs a secure screen lock for the session. */
internal const val TRIAL_AVAILABLE: Boolean = true

/**
 * Starts the detection of a screenshot and of a screen recording of this activity. [onCapture] runs
 * on the main thread for each screenshot. [onRecording] runs on the main thread with the state of
 * the screen recording: at the start of the detection, and at each change. The call returns the
 * function that stops the detection. The activity calls it between `onStart` and `onStop`.
 */
internal fun Activity.watchScreenCapture(
    onCapture: () -> Unit,
    onRecording: (Boolean) -> Unit,
): () -> Unit {
    val screenshot = Activity.ScreenCaptureCallback { onCapture() }
    registerScreenCaptureCallback(mainExecutor, screenshot)
    val recording =
        Consumer<Int> { onRecording(it == WindowManager.SCREEN_RECORDING_STATE_VISIBLE) }
    val state = windowManager.addScreenRecordingCallback(mainExecutor, recording)
    onRecording(state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
    return {
        unregisterScreenCaptureCallback(screenshot)
        windowManager.removeScreenRecordingCallback(recording)
    }
}
