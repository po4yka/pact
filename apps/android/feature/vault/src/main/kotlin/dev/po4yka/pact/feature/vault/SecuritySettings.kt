// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Opens the system security settings, where the user sets a screen lock. If the device has no such
 * screen, opens the main settings. Returns false if neither screen opens.
 */
internal fun openSecuritySettings(context: Context): Boolean =
    listOf(Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS).any { action ->
        try {
            context.startActivity(Intent(action))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
