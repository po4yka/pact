// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf

/**
 * Grants `HIDE_OVERLAY_WINDOWS` before each test. On a device, the system grants this install-time
 * permission of the manifest. Robolectric does not, and without it the protection of the
 * confirmation dialog throws a `SecurityException`. A test can deny the permission again.
 */
class GrantHideOverlayWindowsRule : ExternalResource() {
    override fun before() {
        val application: Application = ApplicationProvider.getApplicationContext()
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }
}
