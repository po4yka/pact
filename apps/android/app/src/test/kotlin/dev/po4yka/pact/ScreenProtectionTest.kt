// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** The screen protection of docs/ARCHITECTURE.md §14.9. */
@RunWith(AndroidJUnit4::class)
class ScreenProtectionTest {
    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun theManifestRequestsThePermissionToHideOverlayWindows() {
        val info =
            application.packageManager.getPackageInfo(
                application.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
            )

        assertTrue(
            info.requestedPermissions.orEmpty().contains(Manifest.permission.HIDE_OVERLAY_WINDOWS),
        )
    }

    /** The Compose view is the host of the accessibility nodes of each screen. */
    @Test
    fun theWindowOfTheMainActivityIsSecureAndHidesOverlayWindows() {
        val window = Robolectric.buildActivity(MainActivity::class.java).create().get().window

        assertSecure(window)
        assertHidesOverlayWindows(window)
        assertPermitsOnlyAccessibilityTools(window)
        val composeView = window.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        assertTrue(composeView.isAccessibilityDataSensitive)
    }

    @Test
    fun theProtectionSetsEachFlagOnAWindow() {
        val window = Robolectric.buildActivity(Activity::class.java).create().get().window

        window.applyScreenProtection()

        assertSecure(window)
        assertHidesOverlayWindows(window)
        assertTrue(window.decorView.filterTouchesWhenObscured)
        assertPermitsOnlyAccessibilityTools(window)
        val manager = window.context.getSystemService(TextClassificationManager::class.java)
        assertSame(TextClassifier.NO_OP, manager.textClassifier)
    }

    @Test
    fun withoutTheProtectionTheDecorViewIsNotSensitive() {
        val window = Robolectric.buildActivity(Activity::class.java).create().get().window

        assertFalse(window.decorView.isAccessibilityDataSensitive)
    }

    @Test
    fun withoutThePermissionTheProtectionFailsAndDoesNotContinueSilently() {
        shadowOf(application).denyPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val window = Robolectric.buildActivity(Activity::class.java).create().get().window

        assertThrows(SecurityException::class.java) { window.applyScreenProtection() }
    }

    private fun assertSecure(window: Window) {
        assertEquals(
            WindowManager.LayoutParams.FLAG_SECURE,
            window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE,
        )
    }

    /** The content view has no value of its own: it gets the value of the decor view. */
    private fun assertPermitsOnlyAccessibilityTools(window: Window) {
        assertTrue(window.decorView.isAccessibilityDataSensitive)
        assertTrue(window.findViewById<View>(android.R.id.content).isAccessibilityDataSensitive)
    }

    /**
     * Reads the private flag that `setHideOverlayWindows(true)` sets. The SDK does not publish the
     * field and the flag, so the test reads them by reflection from the Android runtime of
     * Robolectric.
     */
    private fun assertHidesOverlayWindows(window: Window) {
        val layoutParams = WindowManager.LayoutParams::class.java
        val hideFlag =
            layoutParams.getField("SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS").getInt(null)
        val privateFlags = layoutParams.getField("privateFlags").getInt(window.attributes)

        assertNotEquals(0, hideFlag)
        assertEquals(hideFlag, privateFlags and hideFlag)
    }
}
