// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.QrKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scan step: the reader, its restart, the errors of a scanned code, and the camera. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class PairingScanTest : PairingModelHarness() {
    @Test
    fun aPartOfAnotherKindOrAnotherTransferIsIgnored() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        val c = started(phone("C"))
        a.model.scan()
        runCurrent()
        a.model.onScanned("${QrKind.Confirmation}|B2|0")
        a.model.onScanned("not a part")
        assertNull(a.model.state.value.progress)
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
        a.model.onScanned(checkNotNull(c.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
        assertEquals(PairingStep.Scan(2), a.step)
        assertEquals(1, a.session.readersMade)
    }

    @Test
    fun aReaderThatIgnores20TextsInARowStartsAgain() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.model.scan()
        runCurrent()
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        repeat(IGNORED_SCAN_LIMIT - 1) { a.model.onScanned("noise") }
        assertEquals(1, a.session.readersMade)
        assertEquals(1, a.model.state.value.progress?.read)
        assertEquals(0, a.session.readerResets)
        a.model.onScanned("noise")
        assertEquals(1, a.session.readersMade)
        assertEquals(1, a.session.readerResets)
        assertNull(a.model.state.value.progress)
    }

    @Test
    fun aProgressOfTheReaderResetsTheCountOfIgnoredTexts() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.model.scan()
        runCurrent()
        repeat(IGNORED_SCAN_LIMIT - 1) { a.model.onScanned("noise") }
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        repeat(IGNORED_SCAN_LIMIT - 1) { a.model.onScanned("noise") }
        assertEquals(1, a.session.readersMade)
    }

    @Test
    fun aRejectedCodeReturnsToTheSameStepWithTheReason() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 2)
        a.session.rejectPeer = true
        transfer(b, a)
        assertEquals(1, a.shownCode)
        assertEquals(PairingNotice.Offer, a.model.state.value.notice)
        assertEquals(0, a.session.locks)
        a.session.rejectPeer = false
        transfer(b, a)
        assertTrue(a.step is PairingStep.Review)
        assertNull(a.model.state.value.notice)
        assertTrue(a.session.allReadersClosed)
    }

    @Test
    fun aRejectedFirstCodeAsksAboutThePersonAgain() = runModelTest {
        val a = started(phone("A"))
        val b = phone("B")
        b.session.rejectPeer = true
        transfer(a, b)
        assertEquals(PairingState(notice = PairingNotice.Person), b.model.state.value)
        assertNull(b.session.saved)
        b.session.rejectPeer = false
        transfer(a, b)
        assertEquals(2, b.shownCode)
    }

    @Test
    fun aCodeOfAThirdPhoneDoesNotContinueThePairing() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 3)
        val c = phone("C")
        exchange(c, phone("D"), 3)
        transfer(c, b)
        assertEquals(2, b.shownCode)
        assertEquals(PairingNotice.Code, b.model.state.value.notice)
        assertEquals(0, b.session.paired)
    }

    @Test
    fun anotherErrorOfAScannedCodeIsAFailure() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 2)
        a.session.failOn = "receive"
        transfer(b, a)
        assertEquals(PairingStep.Stopped, a.step)
        assertEquals(1, a.session.locks)
    }

    @Test
    fun aFailureOfTheReaderProgressStopsAndLocks() = runModelTest {
        val a = started(phone("A"))
        a.model.scan()
        runCurrent()
        a.session.failReaderProgress = true
        a.model.onScanned("noise")
        assertEquals(PairingStep.Stopped, a.step)
        assertEquals(1, a.session.locks)
    }

    @Test
    fun aWrongMessageClearsTheProgressLine() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.model.scan()
        runCurrent()
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
        a.model.onScanned(CORRUPT_PART)
        assertNull(a.model.state.value.progress)
        assertEquals(PairingStep.Scan(2), a.step)
        assertEquals(0, a.session.readerResets)
        a.model.onScanned("noise")
        assertNull(a.model.state.value.progress)
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
    }

    @Test
    fun anErrorOfTheStartOrOfTheConfirmationIsAFailure() = runModelTest {
        val start = phone("A")
        start.session.failOn = "start"
        started(start)
        assertEquals(PairingStep.Stopped, start.step)

        val sign = phone("A")
        val peer = phone("B")
        exchange(sign, peer, 2)
        transfer(peer, sign)
        sign.session.failOn = "confirm"
        confirm(sign)
        assertEquals(PairingStep.Stopped, sign.step)
        assertEquals(0, sign.session.paired)
    }

    @Test
    fun anUncertainCommitLeavesPairingInsteadOfOfferingARetry() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 4)
        transfer(b, a)
        a.session.uncertainCommit = true
        confirm(a)
        assertEquals(1, a.session.paired)
        assertEquals(1, a.exits)
        assertTrue(a.session.allPartsClosed)
    }

    @Test
    fun theCameraDeniedFlagBelongsToTheScanStepOnly() = runModelTest {
        val a = started(phone("A"))
        a.model.cameraDenied()
        assertFalse(a.model.state.value.cameraDenied)
        a.model.scan()
        runCurrent()
        a.model.cameraDenied()
        assertTrue(a.model.state.value.cameraDenied)
    }

    @Test
    fun anAllowedCameraClearsTheDeniedFlagOfTheScanStep() = runModelTest {
        val a = started(phone("A"))
        a.model.scan()
        runCurrent()
        a.model.cameraDenied()
        a.model.cameraAllowed()
        assertFalse(a.model.state.value.cameraDenied)
        assertEquals(PairingStep.Scan(2), a.step)
    }

    @Test
    fun aPhoneThatScansCanShowItsCodeAgain() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 2)
        a.model.scan()
        b.model.scan()
        runCurrent()
        assertNull(a.model.state.value.part)
        assertNull(b.model.state.value.part)
        b.model.showCode()
        runCurrent()
        assertEquals(2, b.shownCode)
        repeat(3) {
            a.model.onScanned(checkNotNull(b.model.state.value.part))
            advanceTimeBy(PART_INTERVAL_MILLIS)
            runCurrent()
        }
        assertTrue(a.step is PairingStep.Review)
        assertEquals(1, a.session.readersMade)
    }

    @Test
    fun showingTheCodeAgainKeepsThePartsThatTheReaderRead() = runModelTest {
        val a = phone("A")
        val b = phone("B")
        exchange(a, b, 2)
        a.model.scan()
        runCurrent()
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        a.model.showCode()
        runCurrent()
        assertEquals(1, a.shownCode)
        a.model.scan()
        runCurrent()
        assertEquals(1, a.model.state.value.progress?.read)
        assertEquals(1, a.session.readersMade)
        assertEquals(0, a.session.readerResets)
    }

    @Test
    fun theFirstScanCanReturnToTheStart() = runModelTest {
        val b = phone("B")
        b.model.join()
        assertEquals(PairingStep.Scan(1), b.step)
        b.model.showCode()
        assertEquals(PairingStep.Start, b.step)
    }
}
