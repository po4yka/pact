// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Application
import android.app.KeyguardManager
import org.robolectric.Shadows.shadowOf

/**
 * Sets whether the Robolectric device has a secure screen lock. Robolectric reports no lock by
 * default, and `MainActivity` then shows no inbox and opens no trial session.
 */
internal fun Application.setDeviceSecure(secure: Boolean) {
    shadowOf(getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(secure)
}
