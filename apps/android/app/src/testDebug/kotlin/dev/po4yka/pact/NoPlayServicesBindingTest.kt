// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The context of ML Kit refuses each binding to Google Play Services (ADR-047). */
@RunWith(AndroidJUnit4::class)
class NoPlayServicesBindingTest {
    private val base = RecordingContext(ApplicationProvider.getApplicationContext())
    private val context = NoPlayServicesBinding(base)
    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }

    @Test
    fun theTelemetryServiceOfPlayServicesIsRefused() {
        val telemetry =
            Intent("com.google.android.gms.common.telemetry.service.START")
                .setPackage("com.google.android.gms")

        assertFalse(context.bindService(telemetry, connection, Context.BIND_AUTO_CREATE))
        assertFalse(
            context.bindService(
                Intent().setComponent(ComponentName("com.google.android.gms", "Service")),
                connection,
                Context.BIND_AUTO_CREATE,
            ),
        )
        assertEquals(0, base.bindings)
    }

    @Test
    fun otherServicesAreBound() {
        val other = Intent("action").setPackage("dev.po4yka.pact")

        assertTrue(context.bindService(other, connection, Context.BIND_AUTO_CREATE))
        assertEquals(1, base.bindings)
    }

    @Test
    fun theContextIsItsOwnApplicationContext() {
        assertSame(context, context.applicationContext)
    }

    private class RecordingContext(base: Context) : ContextWrapper(base) {
        var bindings = 0

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            bindings++
            return true
        }
    }
}
