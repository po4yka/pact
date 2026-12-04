// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.SecretItem
import dev.po4yka.pact.core.ffi.rustSecretItemLengths
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The Kotlin copy of the item lengths agrees with the Rust core, which only a device can load. */
@RunWith(AndroidJUnit4::class)
class SecretItemLengthDeviceTest {
    @Test
    fun eachItemHasTheLengthOfTheRustCore() {
        assertEquals(rustSecretItemLengths(), SecretItem.entries.associateWith { it.byteCount })
    }
}
