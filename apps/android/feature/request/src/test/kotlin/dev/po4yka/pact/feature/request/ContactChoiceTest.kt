// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.SavedContact
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContactChoiceTest {
    @get:Rule val compose = createComposeRule()

    private var selections = 0

    @Test
    fun copyDoesNotSelectTheContact() {
        copy(ContactAccess.Ordinary)
        assertEquals(0, selections)
        compose.onNode(hasText("Phone") and hasText("Open requests")).performClick()
        compose.runOnIdle { assertEquals(1, selections) }
    }

    @Test
    fun copyWorksForAPausedContact() {
        copy(ContactAccess.Paused)
        assertEquals(0, selections)
    }

    private fun copy(access: ContactAccess) {
        val contact = SavedContact(byteArrayOf(1), "Phone", "2abb36f1 76f54a93", access = access)
        compose.setContent {
            Themed { ContactChoice(contact, false, opensRequests = true) { selections++ } }
        }
        compose
            .onNode(hasContentDescription("Copy device fingerprint", substring = true))
            .performClick()
        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("2abb36f176f54a93", clip?.getItemAt(0)?.text?.toString())
    }
}
