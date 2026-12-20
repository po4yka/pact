// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.xmlpull.v1.XmlPullParser

/** The shortcuts of docs/ARCHITECTURE.md §16.3: no request or contact data. */
@RunWith(AndroidJUnit4::class)
class ShortcutsTest {
    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Before fun secureDevice() = application.setDeviceSecure(true)

    @Test
    fun eachShortcutHasOneIntentWithoutExtrasOrData() {
        val parser = application.resources.getXml(R.xml.shortcuts)
        val ids = mutableListOf<String>()
        val actions = mutableListOf<String?>()
        var intents = 0
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "shortcut" -> ids += parser.getAttributeValue(ANDROID, "shortcutId")
                "intent" -> {
                    intents++
                    actions += parser.getAttributeValue(ANDROID, "action")
                    assertNull(parser.getAttributeValue(ANDROID, "data"))
                }
                "shortcuts" -> Unit
                else -> error("Unexpected element ${parser.name}")
            }
        }
        val expected = mutableListOf("open_pact", "lock_vault")
        val commands = mutableListOf(Intent.ACTION_MAIN, ACTION_LOCK_VAULT)
        if (TRIAL_AVAILABLE) {
            expected.add("prepare_request")
            commands.add("dev.po4yka.pact.action.PREPARE_REQUEST")
        }
        assertEquals(expected, ids)
        assertEquals(expected.size, intents)
        assertEquals(commands, actions)
    }

    @Test
    fun theLockActionLocksTheVaultWhenTheActivityGetsANewIntent() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        var locks = 0
        controller.get().lockVault = { locks++ }
        controller.resume()

        controller.newIntent(Intent(Intent.ACTION_MAIN))
        assertEquals(0, locks)
        controller.newIntent(Intent(ACTION_LOCK_VAULT).putExtra("request", "approve"))
        assertEquals(1, locks)
    }

    @Test
    fun theLockActionInTheLaunchIntentLocksTheVaultOnlyAtTheFirstCreation() {
        val launch = Intent(application, MainActivity::class.java).setAction(ACTION_LOCK_VAULT)
        var locks = 0

        val first = Robolectric.buildActivity(MainActivity::class.java, launch)
        first.get().lockVault = { locks++ }
        first.create()
        assertEquals(1, locks)

        val recreated = Robolectric.buildActivity(MainActivity::class.java, launch)
        recreated.get().lockVault = { locks++ }
        recreated.create(Bundle())
        assertEquals(1, locks)
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
