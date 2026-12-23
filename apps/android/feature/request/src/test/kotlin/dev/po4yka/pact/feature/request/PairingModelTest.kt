// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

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
    fun bothPhonesPairWhenTheFirstPhoneScansFirst() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        pairBoth(a, b)
        assertEquals(listOf("offer", "compare", "introduce", "inspect", "pair"), a.session.calls)
        assertEquals(listOf("offer", "compare", "introduce", "inspect", "pair"), b.session.calls)
        assertEquals(1, a.session.paired)
        assertEquals(1, b.session.paired)
        listOf(a, b).forEach {
            it.model.done()
            assertEquals(1, it.exits)
            assertEquals(0, it.session.locks)
            assertTrue(it.session.allPartsClosed)
            assertTrue(it.session.allReadersClosed)
        }
    }

    @Test
    fun bothPhonesPairWhenTheSecondPhoneScansFirst() = runModelTest {
        pairBoth(phone("B"), phone("A"))
    }

    @Test
    fun theCodeStaysHiddenUntilTheUserSaysThatTheOtherPhoneScanned() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.model.otherScanned()
        assertEquals(PairingStep.Show(1, scanned = false), a.step)
        transfer(b, a)
        assertEquals(PairingStep.Show(1, scanned = true), a.step)
        assertEquals(listOf("offer", "compare"), a.session.calls)
        assertNull(a.model.state.value.progress)
        a.model.otherScanned()
        assertTrue(a.step is PairingStep.Compare)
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
        assertEquals(listOf("offer"), a.session.calls)
    }

    @Test
    fun aStepThatChangesUnderTheStopQuestionClosesTheQuestion() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        a.model.back()
        assertTrue(a.model.state.value.stopping)
        a.model.codesDiffer()
        assertEquals(PairingStep.Stopped(StopReason.Mismatch), a.step)
        assertFalse(a.model.state.value.stopping)
    }

    @Test
    fun aMismatchAtTheFirstComparisonLocksAndStops() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        a.model.codesDiffer()
        assertEquals(PairingStep.Stopped(StopReason.Mismatch), a.step)
        assertEquals(1, a.session.locks)
        assertEquals(0, a.session.paired)
        assertEquals(listOf("offer", "compare"), a.session.calls)
    }

    @Test
    fun aMismatchAtTheSecondComparisonLocksAndStops() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        listOf(a, b).forEach { it.model.codesMatch() }
        runCurrent()
        exchange(a, b, 2)
        b.model.codesDiffer()
        assertEquals(PairingStep.Stopped(StopReason.Mismatch), b.step)
        assertEquals(1, b.session.locks)
        assertEquals(0, b.session.paired)
        assertFalse(b.session.calls.contains("pair"))
        b.model.add()
        runCurrent()
        assertEquals(0, b.session.paired)
    }

    @Test
    fun cancellingTheDecisionReturnsToTheSecondComparison() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        listOf(a, b).forEach { it.model.codesMatch() }
        runCurrent()
        exchange(a, b, 2)
        a.model.codesMatch()
        val confirm = a.step as PairingStep.Confirm
        a.model.cancelConfirm()
        assertEquals(PairingStep.Compare(confirm.code), a.step)
        assertEquals(0, a.session.paired)
        assertFalse(a.session.calls.contains("pair"))
    }

    private fun TestScope.assertBackAbandons(prepare: TestScope.(Phone, Phone) -> Unit) {
        val a = phone("A")
        val b = phone("B")
        prepare(a, b)
        if (a.model.state.value.step.inProgress) {
            val step = a.model.state.value.step
            a.model.back()
            a.model.keepPairing()
            a.model.back()
            assertTrue(a.model.state.value.stopping)
            assertEquals(step, a.model.state.value.step)
            assertEquals(0, a.session.locks)
        }
        a.model.back()
        assertEquals(1, a.session.locks)
        assertEquals(1, a.exits)
        assertEquals(0, a.session.paired)
        assertTrue(a.session.allPartsClosed)
        assertTrue(a.session.allReadersClosed)
    }

    @Test
    fun backAbandonsTheFlowAndLocksAtEachStepBeforeTheWait() = runModelTest {
        assertBackAbandons { _, _ -> }
        assertBackAbandons { a, _ -> started(a) }
        assertBackAbandons { a, _ ->
            started(a)
            a.model.scan()
            runCurrent()
        }
        assertBackAbandons { a, b ->
            started(a)
            started(b)
            transfer(b, a)
        }
        assertBackAbandons { a, b ->
            started(a)
            started(b)
            exchange(a, b, 1)
        }
        assertBackAbandons { a, b ->
            started(a)
            started(b)
            exchange(a, b, 1)
            a.model.codesMatch()
            runCurrent()
        }
    }

    @Test
    fun backAtTheConfirmationAbandonsTheFlow() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        listOf(a, b).forEach { it.model.codesMatch() }
        runCurrent()
        exchange(a, b, 2)
        a.model.codesMatch()
        a.model.back()
        a.model.back()
        assertEquals(1, a.session.locks)
        assertEquals(1, a.exits)
        assertEquals(0, a.session.paired)
    }

    @Test
    fun backAtTheWaitIsDoneAndDoesNotLock() = runModelTest {
        val a = phone("A")
        pairBoth(a, phone("B"))
        a.model.back()
        assertEquals(1, a.exits)
        assertEquals(0, a.session.locks)
        assertEquals("B", a.session.contact)
    }

    @Test
    fun theStopLocksAtOnceAndStartAgainBeginsWithANewExchange() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        a.model.codesDiffer()
        assertEquals(1, a.session.locks)
        a.model.startAgain()
        assertEquals(1, a.session.locks)
        assertEquals(PairingStep.Start, a.step)
        assertNull(a.model.state.value.part)
        started(a)
        assertEquals(PairingStep.Show(1, scanned = false), a.step)
        assertEquals(listOf("offer", "compare", "offer"), a.session.calls)
        assertEquals(0, a.exits)
    }

    @Test
    fun theInboxShowsTheContactAfterDone() = runModelTest {
        val session = PairingSession("A")
        val inbox = InboxModel(session, scope)
        inbox.refresh()
        runCurrent()
        inbox.startPairing()
        val route = inbox.route.value as RequestRoute.Pairing
        pairBoth(Phone(session, route.model), phone("B"))
        assertFalse(inbox.state.value.hasContact)
        route.model.done()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertTrue(inbox.state.value.hasContact)
        assertEquals(0, session.locks)
    }

    @Test
    fun backOfTheInboxAbandonsThePairingAndLocks() = runModelTest {
        val session = PairingSession("A")
        val inbox = InboxModel(session, scope)
        inbox.refresh()
        runCurrent()
        inbox.startPairing()
        (inbox.route.value as RequestRoute.Pairing).model.start()
        runCurrent()
        inbox.back()
        inbox.back()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertEquals(1, session.locks)
        assertFalse(inbox.state.value.hasContact)
    }

    @Test
    fun aPersistentPairingNeedsAnExplicitUnlockAfterBackOrFailure() = runModelTest {
        val session = PairingSession("A")
        var unlocks = 0
        val inbox =
            InboxModel(
                Directory(session),
                scope,
                authorizeDirectory = {
                    unlocks++
                    unlocks != 3
                },
            )
        inbox.unlock()
        runCurrent()
        inbox.startPairing()
        runCurrent()
        inbox.back()
        runCurrent()
        assertNull(inbox.book.value)
        assertEquals(1, session.locks)
        assertEquals(1, unlocks)

        inbox.unlock()
        runCurrent()
        inbox.startPairing()
        runCurrent()
        val pairing = (inbox.route.value as RequestRoute.Pairing).model
        session.failOn = "offer"
        pairing.start()
        runCurrent()
        assertEquals(PairingStep.Stopped(StopReason.Failure), pairing.state.value.step)
        pairing.startAgain()
        runCurrent()
        assertEquals(RequestRoute.Inbox, inbox.route.value)
        assertNull(inbox.book.value)
        assertEquals(2, session.locks)
        assertEquals(3, unlocks)
        assertEquals(InboxMessage.Locked, inbox.state.value.message)
        inbox.unlock()
        runCurrent()
        pairing.back()
        pairing.startAgain()
        runCurrent()
        assertTrue(inbox.book.value != null)
        assertEquals(2, session.locks)
    }

    @Test
    fun aMismatchStartsAFreshPairingOnlyAfterANewUnlock() = runModelTest {
        val session = PairingSession("A")
        var unlocks = 0
        val inbox =
            InboxModel(
                Directory(session),
                scope,
                authorizeDirectory = {
                    unlocks++
                    true
                },
            )
        inbox.unlock()
        runCurrent()
        inbox.startPairing()
        runCurrent()
        val old = (inbox.route.value as RequestRoute.Pairing).model
        exchange(started(Phone(session, old)), started(phone("B")), 1)
        old.codesDiffer()
        assertEquals(1, session.locks)
        assertNull(inbox.book.value)
        old.startAgain()
        old.startAgain()
        runCurrent()
        val next = (inbox.route.value as RequestRoute.Pairing).model
        assertNotEquals(old, next)
        assertEquals(PairingStep.Start, next.state.value.step)
        assertEquals(2, unlocks)
        assertNull(inbox.book.value)
        assertEquals(0, session.paired)
        assertTrue(session.allReadersClosed)
        assertTrue(session.allPartsClosed)
    }

    @Test
    fun aSuccessfulPersistentPairingKeepsTheJournalOpen() = runModelTest {
        val session = PairingSession("A")
        val inbox = InboxModel(Directory(session), scope, authorizeDirectory = { true })
        inbox.unlock()
        runCurrent()
        inbox.startPairing()
        runCurrent()
        val pairing = (inbox.route.value as RequestRoute.Pairing).model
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
        pairBoth(Phone(session, pairing), phone("B"))
        val third = SavedContact(byteArrayOf(3), "Phone", "C")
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
        session.failOn = "offer"
        old.start()
        runCurrent()
        session.failOn = null
        old.startAgain()
        runCurrent()
        val fresh = (inbox.route.value as RequestRoute.Pairing).model
        pairBoth(Phone(session, fresh), phone("B"))
        val third = SavedContact(byteArrayOf(3), "Phone", "C")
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
