// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** The prompt host of docs/ARCHITECTURE.md §14.3: only a resumed activity starts a prompt. */
@RunWith(AndroidJUnit4::class)
class PromptHostLifecycleTest {
    private val application: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun grantOverlayPermission() {
        // The system grants the permission at install time. Robolectric does not.
        shadowOf(application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @Test
    fun onlyAResumedActivityIsThePromptHost() {
        // The controller does not call `visible`, so no screen calls the Rust core.
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        val activity = controller.get()
        assertNull(activity.promptHost.foregroundActivity())

        controller.resume()
        assertSame(activity, activity.promptHost.foregroundActivity())

        controller.pause()
        assertNull(activity.promptHost.foregroundActivity())

        controller.resume()
        assertSame(activity, activity.promptHost.foregroundActivity())

        controller.pause().stop()
        assertNull(activity.promptHost.foregroundActivity())
    }
}
