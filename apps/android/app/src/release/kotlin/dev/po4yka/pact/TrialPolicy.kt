// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import kotlin.time.Duration

/**
 * The release policy: the trial session ends at each background entry. The rule is unreachable in a
 * release build, because the build has no trial session. It stays here so that the rule is
 * explicit.
 */
internal fun trialBackgroundLimit(): Duration = Duration.ZERO

/** A release build has no trial session, so it has no Requests destination and needs no lock. */
internal const val TRIAL_AVAILABLE: Boolean = false

/** A release build has no trial session, so it detects no capture for it. */
@Suppress("UnusedReceiverParameter", "UnusedParameter")
internal fun Activity.watchScreenCapture(
    onCapture: () -> Unit,
    onRecording: (Boolean) -> Unit,
): () -> Unit = {}
