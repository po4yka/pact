// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.FamilyTask
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class ConsentScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private fun editor(failure: RequestFailure? = null, send: (Consent) -> Unit): InboxModel {
        val directory = Directory()
        val api =
            object : PersistentRequests by directory {
                override suspend fun target(
                    contact: SavedContact,
                    change: DeviceChange,
                ): Consent.Device {
                    if (failure != null) throw RequestException(failure)
                    return directory.target(contact, change)
                }

                override suspend fun requestConsent(terms: Consent): ByteArray {
                    send(terms)
                    return byteArrayOf(1)
                }
            }
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(api, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model) }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.select(directory.first) }
        compose.runOnIdle { model.cancel() }
        compose.runOnIdle { model.drafts.propose() }
        return model
    }

    @Test
    fun anUncertainDeviceLookupLocksTheDirectory() {
        val model = editor(RequestFailure.OutcomeUnknown) { error("Unexpected signature") }
        compose.onNodeWithText("Consent to revoke a device").performClick()
        compose.onNodeWithText("Phone · B").performClick()
        compose.onNodeWithText("Unlock contacts and requests").assertIsDisplayed()
        compose.onNodeWithText("Sign the request").assertDoesNotExist()
        assertEquals(InboxMessage.StorageFailed, model.state.value.message)
        assertNull(model.book.value)
    }

    @Test
    fun blockingTheContactDoesNotImplyThatTheProposedDeviceWasRevoked() {
        compose.setContent {
            Themed {
                Column {
                    HistoryTitle(RequestKind.ContactCheck, RecordStatus.Revoked)
                    HistoryTitle(RequestKind.DeviceRevocation, RecordStatus.Revoked)
                }
            }
        }
        compose.onNodeWithText("Device revoked").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Consent to revoke a device · Request closed because the contact’s device was revoked",
            )
            .assertIsDisplayed()
    }

    @Test
    fun theRequesterSeesTheExactActionBeforeSigning() {
        var sent: Consent? = null
        editor { sent = it }
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Pick up a child").performClick()
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Child").performTextInput("Alex")
        compose.onNodeWithText("Place").performTextInput("School")
        compose.onNodeWithText("Choose date and time").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Set time").performClick()
        compose.onNodeWithText("Review details").performClick()
        compose.onNodeWithText("Alex").assertIsDisplayed()
        compose.onNodeWithText("School").assertIsDisplayed()
        compose.onNodeWithText("Date and time on this phone").assertIsDisplayed()
        compose.onNodeWithText("2026-12-16 11:00").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/consent_family.png")
        assertNull(sent)
        compose.onNodeWithText("Sign the request").performClick()
        val terms = sent as Consent.Family
        assertEquals("Alex" to "School", terms.subject to terms.place)
        assertEquals(FamilyTask.CollectChild, terms.task)
        assertEquals("2026-12-16 11:00", terms.atUtc)
    }

    @Test
    fun theLocalTimeOfAnActionIsSignedInUtc() {
        val zone = ZoneId.of("Asia/Tbilisi")
        val text = ConsentTime.text(LocalDateTime.of(2027, 2, 1, 1, 30), zone)
        assertEquals("2027-01-31 21:30", text)
        assertEquals(
            LocalDateTime.of(2027, 2, 1, 1, 30),
            ConsentTime.local(text, zone)?.toLocalDateTime(),
        )
        assertNull(ConsentTime.local("2027-02-30 10:00", zone))
        assertNull(ConsentTime.local("tomorrow", zone))
    }

    @Test
    fun choosingADeviceOnlyProposesAChange() {
        var sent: Consent? = null
        editor { sent = it }
        compose.onNodeWithText("Consent to revoke a device").performClick()
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Phone · B").performClick()
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("ABCD").assertIsDisplayed()
        compose.onNodeWithText("B").assertIsDisplayed()
        compose.onNodeWithText("Edit details").performClick()
        assertNull(sent)
        compose.onNodeWithText("Phone · A").performClick()
        compose.onNodeWithText("Sign the request").performClick()
        assertEquals(Consent.Device(DeviceChange.Revocation, "A", "ABCD"), sent)
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1600dp-xxhdpi")
    fun reviewShowsBothFullDeviceIdentifiersAndExplainsTheLimit() {
        val id = List(8) { "abcdef01" }.joinToString(" ")
        val hash = List(16) { "12345678" }.joinToString(" ")
        val terms = Consent.Device(DeviceChange.Admission, id, hash)
        compose.setContent {
            Themed { RequestScreen(model(request(terms)), DecisionState.Reviewing, NO_ACTIONS) }
        }
        compose.onNodeWithText(id).assertIsDisplayed()
        compose.onNodeWithText(hash).assertIsDisplayed()
        compose.onNodeWithText("Согласие не добавляет", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Согласиться на добавление").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/consent_device_ru.png")
    }

    @Test
    fun theProtectedConfirmationRepeatsAllFamilyTerms() {
        val terms = Consent.Family(FamilyTask.HandOverKeys, "Jamie", "Station", "2027-02-01 08:45")
        compose.setContent {
            Themed { RequestScreen(model(request(terms)), DecisionState.Confirming, NO_ACTIONS) }
        }
        compose.onNode(isDialog()).assertAccessible(exemptDisabledText = true)
        listOf(
                "Do you agree to the requester handing over the keys to this person at the specified place and time?",
                "Hand over keys",
                terms.subject,
                terms.place,
                terms.atUtc,
                "Approve the key handover",
            )
            .forEach {
                compose.onNode(hasAnyAncestor(isDialog()) and hasText(it)).assertExists()
            }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentEditorTest {
    @Test
    fun invalidAndStaleTermsAreNeverAvailableToSign() = runTest {
        val editor = ConsentEditor()
        val draft =
            ProposalDraft.Action(
                Consent.Family(FamilyTask.HandOverKeys, "Jamie", "Home", "invalid"),
            )
        val edited = ProposalDraft.Action(draft.input.copy(place = "Station"))
        val api =
            object : PersistentRequests by Directory() {
                override suspend fun preview(action: Consent.Family): Consent.Family {
                    if (editor.error) {
                        editor.edit(edited)
                        return action
                    }
                    throw RequestException(RequestFailure.Rejected)
                }
            }
        editor.edit(draft)
        editor.check(api, draft, null)
        assertTrue(editor.error)
        assertNull(editor.checked)
        editor.check(api, draft, null)
        assertEquals(edited, editor.draft)
        assertNull(editor.checked)
    }

    @Test
    fun aLatePreviewCannotSignForAnotherRecipientOrAfterLock() = runTest {
        val directory = Directory()
        val sent = mutableListOf<String?>()
        val api =
            object : PersistentRequests by directory {
                override suspend fun requestConsent(terms: Consent): ByteArray {
                    sent.add(contact())
                    return byteArrayOf(1)
                }
            }
        val model = InboxModel(api, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(directory.first)
        runCurrent()
        model.cancel()
        runCurrent()
        model.drafts.propose()
        val original = model.route.value as RequestRoute.Proposal
        val terms = Consent.Device(DeviceChange.Admission, "A", "ABCD")
        model.back()
        model.select(directory.second)
        runCurrent()
        model.cancel()
        runCurrent()
        model.drafts.propose()
        val selected = model.route.value as RequestRoute.Proposal
        model.drafts.sendConsent(original, terms)
        runCurrent()
        assertTrue(sent.isEmpty())
        model.drafts.sendConsent(selected, terms)
        runCurrent()
        assertEquals(listOf("B"), sent)
        model.lock()
        model.drafts.sendConsent(selected, terms)
        runCurrent()
        assertEquals(listOf("B"), sent)
    }
}
