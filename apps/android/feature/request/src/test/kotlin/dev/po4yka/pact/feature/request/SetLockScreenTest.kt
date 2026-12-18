// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Application
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class SetLockScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theRequestsAreaAsksForAScreenLock() {
        compose.setContent { Themed(false) { SetLockRequests() } }
        compose.onNodeWithText("Set a screen lock").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Set a PIN, pattern or password in Android settings. Pact checks again when you return.",
            )
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/requests_set_lock.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
    fun theRussianRequestsAreaAsksForAScreenLock() {
        compose.setContent { Themed(true) { SetLockRequests() } }
        compose.onNodeWithText("Настройте блокировку экрана").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Задайте PIN-код, графический ключ или пароль в настройках Android. Pact проверит снова, когда вы вернётесь.",
            )
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/requests_set_lock_ru_dark.png")
    }

    /** As on the Vault destination, one action opens the security settings of the system. */
    @Test
    fun theActionOpensTheSecuritySettings() {
        compose.setContent { Themed(false) { SetLockRequests() } }
        compose.onNodeWithText("Open security settings").performClick()
        val started =
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Settings.ACTION_SECURITY_SETTINGS, started.action)
    }
}
