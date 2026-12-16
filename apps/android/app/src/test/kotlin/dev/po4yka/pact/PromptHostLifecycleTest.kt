// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/** The prompt host of docs/ARCHITECTURE.md §14.3: only a resumed activity starts a prompt. */
@RunWith(AndroidJUnit4::class)
class PromptHostLifecycleTest {
    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()

    @Test
    fun onlyAResumedActivityIsThePromptHost() {
        ApplicationProvider.getApplicationContext<Application>().setDeviceSecure(true)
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
