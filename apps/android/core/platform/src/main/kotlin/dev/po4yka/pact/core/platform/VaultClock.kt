// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import dev.po4yka.pact.core.ffi.VaultBootTime

/** Rust closes receive-only access when it cannot establish boot continuity. */
public fun readVaultBootTime(context: Context): VaultBootTime? {
    val boot =
        try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (_: SecurityException) {
            -1
        } catch (_: IllegalStateException) {
            -1
        }
    val elapsed = SystemClock.elapsedRealtime()
    if (boot <= 0 || elapsed < 0) return null
    return VaultBootTime(boot.toString(), elapsed.toULong())
}
