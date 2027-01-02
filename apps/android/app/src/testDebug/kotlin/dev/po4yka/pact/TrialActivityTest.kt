// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** The end conditions of the trial session in `MainActivity` (ADR-038, debug and trial builds). */
@RunWith(AndroidJUnit4::class)
@Suppress("TooManyFunctions")
class TrialActivityTest {
    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()

    private val application: PactApplication = ApplicationProvider.getApplicationContext()
    private val fixture =
        TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT, watchScreenOff = application::watchScreenOff)
    private var capture: (() -> Unit)? = null
    private var recording: ((Boolean) -> Unit)? = null

    @Before
    fun install() {
        application.trial = fixture.holder
        application.captureWatcher =
            { _: Activity, onCapture: () -> Unit, onRecording: (Boolean) -> Unit ->
                capture = onCapture
                recording = onRecording
                val stop: () -> Unit = { capture = null }
                stop
            }
        fixture.prepare()
    }

    private fun resumed(): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java).create().start().resume()

    private fun assertEnded() {
        assertEquals(1, fixture.session.locks)
        assertFalse(fixture.model.state.value.hasContact)
    }

    @Test
    fun theLockShortcutEndsTheSession() {
        val controller = resumed()
        controller.newIntent(Intent(ACTION_LOCK_VAULT))
        assertEnded()
    }

    @Test
    fun screenOffEndsTheSession() {
        resumed()
        application.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(fixture.session.locks >= 1)
        assertFalse(fixture.model.state.value.hasContact)
    }

    @Test
    fun screenOffEndsTheSessionAfterTheActivityStopped() {
        val controller = resumed()
        controller.pause().stop()
        assertEquals(0, fixture.session.locks)
        application.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertEnded()
    }

    @Test
    fun aSecondActivityThatStartsBeforeTheFirstStopsIsNotABackgroundEntry() {
        val first = resumed()
        val second = Robolectric.buildActivity(MainActivity::class.java).create().start()
        first.pause().stop()
        assertEquals(0, fixture.pendingTimers)
        assertEquals(0, fixture.retires)
        second.resume()
        assertEquals(1, fixture.retires)
        assertEquals(0, fixture.pendingTimers)
        second.pause().stop()
        assertEquals(1, fixture.pendingTimers)
        assertEquals(2, fixture.retires)
    }

    @Test
    fun twoResumedWindowsCannotAuthorizeTheSharedSession() {
        val first = resumed()
        assertSame(first.get(), application.promptHost.foregroundActivity())
        val second = resumed()
        assertNull(application.promptHost.foregroundActivity())
        assertEquals(1, fixture.retires)
        second.pause().stop().destroy()
        assertSame(first.get(), application.promptHost.foregroundActivity())
        first.pause().stop().destroy()
        assertNull(application.promptHost.foregroundActivity())
    }

    @Test
    fun aRecordingInProgressAtTheStartEndsTheSession() {
        resumed()
        val model = fixture.model
        recording?.invoke(true)
        assertEquals(1, fixture.session.locks)
        assertFalse(model.state.value.hasContact)
    }

    @Test
    fun aLockedKeyguardAtTheReturnEndsTheSession() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        controller.resume()
        assertEnded()
    }

    @Test
    fun theDetectionOfAScreenCaptureEndsTheSession() {
        resumed()
        assertNotNull(capture)
        capture?.invoke()
        assertEnded()
    }

    @Test
    fun theDetectionStopsWhenTheActivityStops() {
        val controller = resumed()
        assertNotNull(capture)
        controller.pause().stop()
        assertNull(capture)
    }

    @Test
    fun aBackgroundStayEndsTheSessionByTheTimerAtTheLimit() {
        val controller = resumed()
        controller.pause().stop()
        fixture.advance(TRIAL_BACKGROUND_IDLE_LIMIT.inWholeMilliseconds - 1)
        assertEquals(0, fixture.session.locks)
        fixture.advance(1)
        assertEnded()
    }

    @Test
    fun aRotationKeepsTheSessionAndTheInboxState() {
        val controller = resumed()
        val before = fixture.model
        controller.recreate()
        assertEquals(0, fixture.session.locks)
        assertSame(before, fixture.model)
        assertTrue(fixture.model.state.value.hasContact)
        assertTrue(fixture.model.state.value.outgoing)
        assertEquals(1, fixture.opens)
    }

    @Test
    fun aRotationWithADarkThemeAndALargeFontKeepsTheActivity() {
        val controller = resumed()
        val activity = controller.get()
        val changed =
            Configuration(activity.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL
                fontScale = 2f
            }
        controller.configurationChange(changed)
        assertSame(activity, controller.get())
        assertEquals(0, fixture.session.locks)
    }

    @Test
    fun aDeviceWithoutASecureLockOpensNoSessionAndEndsTheOpenOne() {
        fixture.secure = false
        val controller = resumed()
        assertEquals(1, fixture.opens)
        assertEquals(1, fixture.session.locks)
        controller.pause().stop()
        assertEquals(1, fixture.opens)
    }

    @Test
    fun aLockThatTheUserSetsOpensTheSessionAtTheReturn() {
        fixture.secure = false
        val controller = resumed()
        controller.pause().stop()
        fixture.secure = true
        controller.start().resume()
        assertEquals(2, fixture.opens)
        assertEquals(1, fixture.session.locks)
    }
}
