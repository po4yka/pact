// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PAIRING_CODES
import dev.po4yka.pact.core.ffi.PairingChoice
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
internal class PairingModelTest : PairingModelHarness() {
    @Test
    fun theTwoPhonesPairWithFiveCodes() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        pairBoth(a, b)
        assertEquals(PAIRING_CODES, a.shownCode)
        assertEquals(listOf("start", "receive", "confirm", "receive", "confirm"), a.session.calls)
        assertEquals(listOf("join", "receive", "confirm", "receive"), b.session.calls)
        listOf(a, b).forEach {
            assertEquals(1, it.session.paired)
            it.model.done()
            runCurrent()
            assertEquals(1, it.exits)
            assertEquals(0, it.session.locks)
            assertTrue(it.session.allPartsClosed)
            assertTrue(it.session.allReadersClosed)
        }
        assertNull(a.session.saved)
        assertFalse(b.session.calls.contains("close"))
    }

    @Test
    fun thePairingDoesNotStartWithoutAnAnswerAboutThePerson() = runModelTest {
        val anna = SavedContact(byteArrayOf(1), "Phone", "A")
        val boris = SavedContact(byteArrayOf(2), "Phone", "B")
        val a = phone("A", listOf(anna, boris))
        val stays = {
            a.model.start()
            a.model.join()
            runCurrent()
            assertEquals(PairingStep.Start, a.step)
        }
        stays()
        a.model.person.select(PairingPerson.Kind.NewPhone)
        stays()
        a.model.person.select(boris)
        a.model.start()
        runCurrent()
        val choice = a.session.choices.single() as PairingChoice.ReplaceContact
        assertSame(boris, choice.contact)
    }

    @Test
    fun oneSavedContactNeedsNoSecondAnswer() = runModelTest {
        val anna = SavedContact(byteArrayOf(1), "Phone", "A")
        val person = PairingPerson(listOf(anna))
        assertNull(person.choice)
        person.select(PairingPerson.Kind.SamePhone)
        assertSame(anna, (person.choice as PairingChoice.ChangeRelationship).contact)
        person.select(PairingPerson.Kind.Unknown)
        assertEquals(PairingChoice.NewContact, person.choice)
        assertNull(person.contact)
        assertEquals(PairingChoice.NewContact, PairingPerson(emptyList()).choice)
    }

    @Test
    fun theShownCodeCyclesOnePartEach250Milliseconds() = runModelTest {
        val a = started(phone("A"))
        val first = a.model.state.value.part
        advanceTimeBy(PART_INTERVAL_MILLIS - 1)
        runCurrent()
        assertEquals(first, a.model.state.value.part)
        advanceTimeBy(1)
        runCurrent()
        val second = a.model.state.value.part
        assertNotEquals(first, second)
        advanceTimeBy(PART_INTERVAL_MILLIS)
        runCurrent()
        assertNotEquals(second, a.model.state.value.part)
        assertEquals(listOf("start"), a.session.calls)
    }

    @Test
    fun aCancelledPromptKeepsTheStepAndSaysWhy() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 2)
        transfer(b, a)
        a.session.cancelPrompt = true
        confirm(a)
        assertTrue(a.step is PairingStep.Review)
        assertEquals(PairingNotice.Cancelled, a.model.state.value.notice)
        assertEquals(0, a.session.locks)
        confirm(a)
        assertEquals(3, a.shownCode)
        assertNull(a.model.state.value.notice)
    }

    @Test
    fun aRefusedAnswerReturnsToTheQuestion() = runModelTest {
        val a = phone("A")
        for (failure in listOf(RequestFailure.Rejected, RequestFailure.Unavailable)) {
            a.session.refusal = failure
            started(a)
            assertEquals(PairingState(notice = PairingNotice.Refused), a.model.state.value)
        }
        assertEquals(0, a.session.locks)
        assertEquals(1, started(a).shownCode)
        assertNull(a.model.state.value.notice)
    }

    @Test
    fun aRejectedConfirmationStopsBecauseNoScanCanCorrectIt() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 2)
        transfer(b, a)
        a.session.refusal = RequestFailure.Rejected
        confirm(a)
        assertEquals(PairingState(PairingStep.Stopped), a.model.state.value)
        assertEquals(1, a.session.locks)
    }

    @Test
    fun aLockPausesOnlyAPairingWithASavedStep() = runModelTest {
        val a = phone("A")
        a.model.person.select(PairingPerson.Kind.Unknown)
        a.model.join()
        assertTrue(a.step.inProgress)
        assertFalse(a.model.pauses)
        a.model.showCode()
        assertTrue(started(a).model.pauses)
    }

    @Test
    fun aNewModelContinuesTheSavedStepAfterALock() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 3)
        a.model.close()
        a.session.lock()
        val again = Phone(a.session, PairingModel(a.session, scope, exit = {}))
        again.model.resume()
        runCurrent()
        assertEquals(3, again.shownCode)
        transfer(again, b)
        confirm(b)
        transfer(b, again)
        confirm(again)
        transfer(again, b)
        assertTrue(b.step is PairingStep.Added)
        assertEquals(1, a.session.paired)
    }

    private fun TestScope.assertBackAbandons(codes: Int, prepare: TestScope.(Phone) -> Unit = {}) {
        val a = phone("A")
        exchange(a, phone("B"), codes)
        prepare(a)
        val step = a.step
        a.model.back()
        a.model.keepPairing()
        assertFalse(a.model.state.value.stopping)
        a.model.back()
        assertTrue(a.model.state.value.stopping)
        assertEquals(step, a.step)
        assertFalse(a.session.calls.contains("close"))
        a.model.back()
        runCurrent()
        assertEquals(1, a.exits)
        assertEquals(1, a.session.calls.count { it == "close" })
        assertNull(a.session.saved)
        assertEquals(0, a.session.locks)
        assertEquals(0, a.session.paired)
        assertTrue(a.session.allPartsClosed)
        assertTrue(a.session.allReadersClosed)
    }

    @Test
    fun backAbandonsTheFlowAfterAQuestionAtEachStepBeforeTheContact() = runModelTest {
        assertBackAbandons(1)
        assertBackAbandons(1) {
            it.model.scan()
            runCurrent()
        }
        assertBackAbandons(3)
    }

    @Test
    fun backWithoutASavedStepLeavesAtOnce() = runModelTest {
        val a = phone("A")
        a.model.back()
        runCurrent()
        assertEquals(1, a.exits)
        assertEquals(0, a.session.locks)
        assertEquals(emptyList<String>(), a.session.calls)
        val b = phone("B")
        b.model.join()
        b.model.back()
        runCurrent()
        assertEquals(1, b.exits)
        assertTrue(b.session.allReadersClosed)
    }

    @Test
    fun backAtTheLastCodeKeepsItForTheOtherPhone() = runModelTest {
        val a = phone("A")
        exchange(a, phone("B"), PAIRING_CODES)
        a.model.back()
        runCurrent()
        assertEquals(1, a.exits)
        assertEquals(PAIRING_CODES, a.session.saved?.shownCode)
        assertEquals("B", a.session.contact)
        assertFalse(a.session.calls.contains("close"))
    }

    @Test
    fun aFailureStopsLocksAndKeepsTheSavedStep() = runModelTest {
        val a = phone("A")
        exchange(a, phone("B"), 3)
        a.model.back()
        assertTrue(a.model.state.value.stopping)
        a.model.keepPairing()
        a.model.scan()
        a.session.failReaderProgress = true
        a.model.onScanned("noise")
        assertEquals(PairingState(PairingStep.Stopped), a.model.state.value)
        assertEquals(1, a.session.locks)
        a.model.startAgain()
        runCurrent()
        assertEquals(3, a.shownCode)
        assertEquals(1, a.session.locks)
        assertEquals(0, a.exits)
    }

    @Test
    fun theInboxShowsTheContactAfterDone() = runModelTest {
        val session = PairingSession("A")
        val inbox = InboxModel(session, scope)
        inbox.refresh()
        runCurrent()
        val pairing = openPairing(inbox)
        pairBoth(Phone(session, pairing), phone("B"))
        assertFalse(inbox.state.value.hasContact)
        pairing.done()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertTrue(inbox.state.value.hasContact)
        assertEquals(0, session.locks)
    }

    private fun TestScope.openPairing(inbox: InboxModel): PairingModel {
        inbox.startPairing()
        runCurrent()
        return (inbox.route.value as RequestRoute.Pairing).model
    }

    private fun TestScope.unlocked(session: PairingSession, unlocks: MutableList<Int>): InboxModel {
        val inbox =
            InboxModel(
                Directory(session),
                scope,
                authorizeDirectory = {
                    unlocks += session.locks
                    true
                },
            )
        inbox.unlock()
        runCurrent()
        return inbox
    }

    @Test
    fun backOfTheInboxDropsThePairingAndShowsTheContactsAgain() = runModelTest {
        val session = PairingSession("A")
        val unlocks = mutableListOf<Int>()
        val inbox = unlocked(session, unlocks)
        val pairing = started(Phone(session, openPairing(inbox)))
        assertNull(inbox.book.value)
        inbox.back()
        inbox.back()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertNull(session.saved)
        assertEquals(2, inbox.book.value?.devices?.size)
        assertNull(inbox.book.value?.added)
        assertEquals(0, session.locks)
        assertEquals(1, unlocks.size)
        assertTrue(pairing.session.allPartsClosed)
    }

    @Test
    fun aFailureNeedsANewUnlockAndThenContinuesTheSameStep() = runModelTest {
        val session = PairingSession("A")
        val unlocks = mutableListOf<Int>()
        val inbox = unlocked(session, unlocks)
        val old = started(Phone(session, openPairing(inbox))).model
        session.failReaderProgress = true
        old.scan()
        assertEquals(PairingStep.Stopped, old.state.value.step)
        assertNull(inbox.book.value)
        session.failReaderProgress = false
        old.startAgain()
        old.startAgain()
        runCurrent()
        val next = (inbox.route.value as RequestRoute.Pairing).model
        assertNotEquals(old, next)
        assertEquals(1, Phone(session, next).shownCode)
        assertEquals(listOf(0, 1), unlocks)
        assertEquals(listOf("start"), session.calls.filter { it != "current" })
        assertEquals(0, session.paired)
    }

    @Test
    fun aRefusedUnlockAfterAFailureKeepsThePairingForLater() = runModelTest {
        val session = PairingSession("A")
        var allow = true
        val inbox = InboxModel(Directory(session), scope, authorizeDirectory = { allow })
        inbox.unlock()
        runCurrent()
        val pairing = openPairing(inbox)
        session.failOn = "start"
        started(Phone(session, pairing))
        assertEquals(PairingStep.Stopped, pairing.state.value.step)
        allow = false
        pairing.startAgain()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertNull(inbox.book.value)
        assertEquals(InboxMessage.Locked, inbox.state.value.message)
    }

    @Test
    fun aLockPausesThePairingAndTheInboxSaysSo() = runModelTest {
        val session = PairingSession("A")
        val inbox = unlocked(session, mutableListOf())
        started(Phone(session, openPairing(inbox)))
        inbox.lock()
        assertEquals(InboxMessage.PairingInterrupted, inbox.state.value.message)
        assertEquals(1, session.saved?.shownCode)
        inbox.unlock()
        runCurrent()
        assertEquals(1, Phone(session, openPairing(inbox)).shownCode)
    }

    @Test
    fun aSuccessfulPersistentPairingKeepsTheJournalOpen() = runModelTest {
        val session = PairingSession("A")
        val inbox = unlocked(session, mutableListOf())
        val pairing = openPairing(inbox)
        pairBoth(Phone(session, pairing), phone("B"))
        pairing.done()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertTrue(inbox.book.value != null)
        assertEquals(0, session.locks)
    }

    @Test
    fun onlyTheContactOfThePairingIsNew() = runModelTest {
        val session = PairingSession("A")
        val directory = Directory(session)
        val inbox = InboxModel(directory, scope, authorizeDirectory = { true })
        inbox.unlock()
        runCurrent()
        assertNull(inbox.book.value?.added)
        inbox.startPairing()
        runCurrent()
        val pairing = (inbox.route.value as RequestRoute.Pairing).model
        val third = SavedContact(byteArrayOf(3), "Phone", "C")
        session.added = third
        pairBoth(Phone(session, pairing), phone("B"))
        directory.add(third)
        pairing.done()
        runCurrent()
        assertEquals(3, inbox.book.value?.devices?.size)
        val added = inbox.book.value?.added
        assertEquals(listOf(third), inbox.book.value?.devices?.filter { added?.marks(it) == true })

        inbox.refresh()
        runCurrent()
        assertSame(added, inbox.book.value?.added)

        inbox.startPairing()
        runCurrent()
        val again = (inbox.route.value as RequestRoute.Pairing).model
        session.changedName = "Phone"
        pairBoth(Phone(session, again), phone("B"))
        again.done()
        runCurrent()
        assertNull(inbox.book.value?.added)
    }

    @Test
    fun aPairingAfterARestartMarksItsContact() = runModelTest {
        val session = PairingSession("A")
        val directory = Directory(session)
        val inbox = InboxModel(directory, scope, authorizeDirectory = { true })
        inbox.unlock()
        runCurrent()
        inbox.startPairing()
        runCurrent()
        val old = (inbox.route.value as RequestRoute.Pairing).model
        session.failOn = "start"
        started(Phone(session, old))
        old.startAgain()
        runCurrent()
        val fresh = (inbox.route.value as RequestRoute.Pairing).model
        val third = SavedContact(byteArrayOf(3), "Phone", "C")
        session.added = third
        pairBoth(Phone(session, fresh), phone("B"))
        directory.add(third)
        fresh.done()
        runCurrent()
        assertTrue(inbox.book.value?.added?.marks(third) == true)
    }

    @Test
    fun theInboxDoesNotStartAPairingWithAContact() = runModelTest {
        val session = PairingSession("A").apply { contact = "device" }
        val inbox = InboxModel(session, scope)
        inbox.refresh()
        runCurrent()
        inbox.startPairing()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
    }
}
