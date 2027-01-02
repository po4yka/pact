// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The route of a capsule selects a contact, but only the user starts the check (ADR-051). */
@OptIn(ExperimentalCoroutinesApi::class)
class ArrivalTest {
    private val directory = Directory()
    private val capsule = byteArrayOf(9)
    private var sender: SavedContact? = directory.second
    private var paused = false
    private val reviewed = mutableListOf<Pair<String?, ByteArray>>()
    private val engine =
        object : PersistentRequests by directory {
            override suspend fun sender(capsule: ByteArray) = sender

            override suspend fun snapshot(requested: SavedContact?) = composed(requested)

            override suspend fun select(contact: SavedContact): ResumedContact? =
                if (paused) null else directory.select(contact)

            override suspend fun review(capsule: ByteArray): PreparedRequest {
                reviewed += directory.contact() to capsule
                return request(terms = CLAIM)
            }
        }

    private fun TestScope.opened(): InboxModel {
        val model = InboxModel(engine, this, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        return model
    }

    @Test
    fun aCapsuleSelectsItsContactAndWaitsForTheUser() = runTest {
        val model = opened()
        var taken = false
        model.openArrival(capsule) { taken = true }
        runCurrent()
        val arrival = checkNotNull(model.arrival.value)
        assertTrue(taken)
        assertEquals(directory.second, arrival.contact)
        assertEquals(directory.second, model.book.value?.selected)
        assertTrue(reviewed.isEmpty())
        model.closeArrival(arrival, check = true)
        runCurrent()
        assertNull(model.arrival.value)
        assertEquals("B", reviewed.single().first)
        assertArrayEquals(capsule, reviewed.single().second)
        model.closeArrival(arrival, check = true)
        runCurrent()
        assertEquals(1, reviewed.size)
        model.lock()
    }

    @Test
    fun anUnknownRouteKeepsTheSelectionAndCannotStartACheck() = runTest {
        val model = opened()
        model.select(directory.first)
        runCurrent()
        sender = null
        model.openArrival(capsule)
        runCurrent()
        val arrival = checkNotNull(model.arrival.value)
        assertNull(arrival.contact)
        assertEquals(directory.first, model.book.value?.selected)
        model.closeArrival(arrival, check = true)
        runCurrent()
        assertNull(model.arrival.value)
        assertTrue(reviewed.isEmpty())
    }

    @Test
    fun aPasteForAnotherContactShowsThatContactFirst() = runTest {
        val model = opened()
        model.select(directory.first)
        runCurrent()
        model.paste(CapsuleText.encode(capsule))
        runCurrent()
        assertEquals(directory.second, model.arrival.value?.contact)
        assertEquals(directory.second, model.book.value?.selected)
        assertTrue(reviewed.isEmpty())
    }

    @Test
    fun aPasteWithoutASelectionFindsTheContact() = runTest {
        val model = opened()
        model.paste("no capsule")
        runCurrent()
        assertEquals(InboxMessage.NothingUsable, model.state.value.message)
        model.paste(CapsuleText.message("Pact message", CapsuleText.encode(capsule)))
        runCurrent()
        assertEquals(directory.second, model.arrival.value?.contact)
        assertNull(model.state.value.message)
    }

    @Test
    fun aPausedContactGetsAReasonAndNoCheck() = runTest {
        val model = opened()
        paused = true
        model.openArrival(capsule)
        runCurrent()
        assertNull(model.arrival.value)
        assertNull(model.book.value?.selected)
        assertEquals(InboxMessage.RotationPending, model.state.value.message)
    }

    @Test
    fun aPolicyPauseKeepsTheSelection() = runTest {
        val model = opened()
        model.select(directory.first)
        runCurrent()
        sender = SavedContact(byteArrayOf(2), "Phone", "B", access = ContactAccess.Paused)
        model.openArrival(capsule)
        runCurrent()
        assertNull(model.arrival.value)
        assertEquals(directory.first, model.book.value?.selected)
        assertEquals(InboxMessage.ContactPaused, model.state.value.message)
    }

    @Test
    fun aBusyModelReportsThatItDidNotTakeTheCapsule() = runTest {
        val model = opened()
        var taken = false
        model.refresh()
        assertFalse(model.openArrival(capsule) { taken = true })
        runCurrent()
        assertFalse(taken)
        assertNull(model.arrival.value)
        assertTrue(model.openArrival(capsule) { taken = true })
        runCurrent()
        assertTrue(taken)
        model.lock()
        assertFalse(model.openArrival(capsule))
    }

    @Test
    fun aLockRemovesTheWaitingCapsule() = runTest {
        val model = opened()
        model.openArrival(capsule)
        runCurrent()
        assertNotNull(model.arrival.value)
        model.lock()
        assertNull(model.arrival.value)
        model.openArrival(capsule)
        runCurrent()
        assertNull(model.arrival.value)
    }
}
