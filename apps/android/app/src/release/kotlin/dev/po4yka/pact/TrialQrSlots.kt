// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import dev.po4yka.pact.feature.request.PairingScanner
import dev.po4yka.pact.feature.request.QrMatrix

/** A release build has no trial session, so it has no QR image and no pairing action. */
internal val trialQrMatrix: ((String) -> QrMatrix)? = null

/** A release build has no trial session, so it has no camera and no CAMERA permission. */
internal val trialScanner: PairingScanner? = null
