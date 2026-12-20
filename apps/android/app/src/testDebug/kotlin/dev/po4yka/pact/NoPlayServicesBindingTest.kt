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
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
    fun eachBindingToPlayServicesIsRefused() {
        val telemetry =
            Intent("com.google.android.gms.common.telemetry.service.START")
                .setPackage("com.google.android.gms")
        val component = Intent().setComponent(ComponentName("com.google.android.gms", "Service"))

        for (intent in listOf(telemetry, component)) {
            assertEquals(listOf(false, false, false, false), bindAllWays(intent))
        }
        assertEquals(0, base.bindings)
    }

    @Test
    fun otherServicesAreBound() {
        val other = Intent("action").setPackage("dev.po4yka.pact")

        val bound = bindAllWays(other)

        assertEquals(listOf(true, true, true, true), bound)
        assertEquals(bound.size, base.bindings)
    }

    private fun bindAllWays(intent: Intent): List<Boolean> {
        val flags = Context.BindServiceFlags.of(Context.BIND_AUTO_CREATE.toLong())
        return listOf(
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE),
            context.bindService(intent, connection, flags),
            context.bindService(intent, Context.BIND_AUTO_CREATE, Runnable::run, connection),
            context.bindService(intent, flags, Runnable::run, connection),
        )
    }

    @Test
    fun theContextIsItsOwnApplicationContext() {
        assertSame(context, context.applicationContext)
    }

    private class RecordingContext(base: Context) : ContextWrapper(base) {
        var bindings = 0

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean =
            record()

        override fun bindService(
            service: Intent,
            conn: ServiceConnection,
            flags: BindServiceFlags,
        ): Boolean = record()

        override fun bindService(
            service: Intent,
            flags: Int,
            executor: Executor,
            conn: ServiceConnection,
        ): Boolean = record()

        override fun bindService(
            service: Intent,
            flags: BindServiceFlags,
            executor: Executor,
            conn: ServiceConnection,
        ): Boolean = record()

        private fun record(): Boolean {
            bindings++
            return true
        }
    }
}
