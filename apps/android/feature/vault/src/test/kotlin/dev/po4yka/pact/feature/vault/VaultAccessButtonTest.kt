// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.platform.AuthenticationSupport
import dev.po4yka.pact.core.platform.DeviceSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

private val credential =
    DeviceSupport(AuthenticationSupport.DEVICE_CREDENTIAL, true, false, false, false)

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultAccessButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyAnAvailableActionHasAFilledContainerInTheDarkScheme() {
        val state = mutableStateOf(VaultUiState(entry = VaultEntry.UNLOCK))
        compose.setContent {
            PactTheme(darkTheme = true) {
                VaultContent(state.value, SupportCheck(credential), {}, {}) {}
            }
        }
        val (enabled, background) = buttonColors("Unlock vault")
        assertNotEquals(background, enabled)
        compose.onRoot().assertAccessible()
        state.value = VaultUiState(operation = VaultOperation.UNLOCK)
        val (busy, busyBackground) = buttonColors("Unlocking vault…")
        assertEquals(busyBackground, busy)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_unlocking_dark.png")
    }

    /** Returns the color inside the leading edge of the button and the screen background. */
    private fun buttonColors(label: String): Pair<Color, Color> {
        val bounds = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val y = bounds.center.y.toInt()
        val inside = pixels[(bounds.left + 4f).toInt().coerceAtLeast(0), y]
        val outside = pixels[1, y]
        return inside to outside
    }

    @Test
    fun securitySettingsOpenFirst() {
        val context = activity()
        assertTrue(openSecuritySettings(context))
        val started = shadowOf(context).nextStartedActivity
        assertEquals(Settings.ACTION_SECURITY_SETTINGS, started.action)
    }

    @Test
    fun theMainSettingsOpenWhenTheSecurityScreenIsMissing() {
        val context = activity()
        shadowOf(context.application).checkActivities(true)
        val settings = ComponentName("com.android.settings", "com.android.settings.Settings")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(settings)
        packages.addIntentFilterForActivity(
            settings,
            IntentFilter(Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
        assertTrue(openSecuritySettings(context))
        assertEquals(Settings.ACTION_SETTINGS, shadowOf(context).nextStartedActivity.action)
    }

    @Test
    fun noSettingsScreenStartsNothing() {
        val context = activity()
        shadowOf(context.application).checkActivities(true)
        assertFalse(openSecuritySettings(context))
        assertNull(shadowOf(context).nextStartedActivity)
    }

    private fun activity(): ComponentActivity =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
}
