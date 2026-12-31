// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Immutable
import dev.po4yka.pact.core.ffi.PairingProgress
import dev.po4yka.pact.core.ffi.PairingStage
import dev.po4yka.pact.core.ffi.QrProgress

/** Why the screen shows the same step again. Nothing is lost. */
enum class PairingNotice {
    /** The core did not accept the code for this step. */
    Code,

    /** The first code does not agree with the answer about the person. */
    Person,

    /** The second code does not agree with this step or with the answer about the person. */
    Offer,

    /** The core cannot start a pairing with the answer about the person. */
    Refused,

    /** The user cancelled a system prompt. */
    Cancelled,

    /** The biometric key of this phone ended (ADR-054). */
    BiometricKeyEnded,

    /** This phone cannot read its biometric key now. */
    BiometricKeyUnreadable,
}

/** The step of the pairing flow that the screen shows (ADR-049, docs/DESIGN.md §5.4). */
sealed interface PairingStep {
    /** True while both people work on the pairing: the screen stays on. */
    val inProgress: Boolean
        get() = this is Show || this is Scan || this is Review

    /** True when this phone saved the contact, so there is nothing to abandon. */
    val saved: Boolean
        get() = this is Added || (this is Show && progress.stage == PairingStage.Complete)

    /** The question about the person, and the two ways to start. */
    data object Start : PairingStep

    /** This phone shows its own code. */
    data class Show(val progress: PairingProgress) : PairingStep

    /** This phone scans the code with the number [code], from 1. */
    data class Scan(val code: Int) : PairingStep

    /** The confirmation before this phone signs. */
    data class Review(val progress: PairingProgress) : PairingStep

    /** Both phones saved the contact. */
    data class Added(val progress: PairingProgress) : PairingStep

    /** A call failed. The journal keeps the last step. */
    data object Stopped : PairingStep
}

/**
 * What the pairing screens show. The state keeps no key material: [part] is one text of a QR part.
 */
@Immutable
data class PairingState(
    val step: PairingStep = PairingStep.Start,
    /** Why the step is on the screen again. The next action removes it. */
    val notice: PairingNotice? = null,
    /** The QR part that the [PairingStep.Show] step shows now, or null. */
    val part: String? = null,
    /** The progress of the scan of the [PairingStep.Scan] step. Null before the first part. */
    val progress: QrProgress? = null,
    /** True when the camera of the [PairingStep.Scan] step is not allowed. */
    val cameraDenied: Boolean = false,
    val stopping: Boolean = false,
)
