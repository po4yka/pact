// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Calls the device name rule of the packaged Rust library through UniFFI (ADR-038). A name that
 * shows as empty space is blank, as a name of white space is.
 *
 * Run the tests in `apps/android` with `./gradlew :core:ffi:connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class TrialDeviceNameDeviceTest {
    @Test
    fun theCoreGivesTheNormalFormOfAName() {
        assertEquals("Anna's Pixel 9", offerDeviceName(listOf("  Anna's \t Pixel 9 ")))
    }

    @Test
    fun aNameThatShowsAsEmptySpaceGivesTheNextName() {
        val blank = listOf("\u2800", " \u2800\u2800 ", "\u3164", "\u200C\u200D", "\u200B", " \t ")
        assertEquals("Pixel 9", offerDeviceName(blank + "Pixel 9"))
        assertEquals(FALLBACK_DEVICE_NAME, offerDeviceName(blank))
    }
}
