// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowSystemClock

@RunWith(AndroidJUnit4::class)
class VaultClockTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun countsSleepAndReadsTheCurrentBootIdentity() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 12)
        val start = checkNotNull(readVaultBootTime(context))
        ShadowSystemClock.simulateDeepSleep(Duration.ofHours(24))
        val next = checkNotNull(readVaultBootTime(context))
        assertEquals("12", next.bootId)
        assertEquals(start.elapsedMillis + 86_400_000uL, next.elapsedMillis)
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 13)
        assertEquals("13", readVaultBootTime(context)?.bootId)
    }

    @Test
    fun missingOrUnusableBootCountsHaveNoIdentity() {
        for (count in listOf(null, "unknown", "0", "-1", "2147483648")) {
            Settings.Global.putString(context.contentResolver, Settings.Global.BOOT_COUNT, count)
            assertNull(readVaultBootTime(context))
        }
    }
}
