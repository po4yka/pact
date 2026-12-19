// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.QrKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
        a.model.onScanned("${QrKind.Introduction}|B|0")
        a.model.onScanned("not a part")
        assertNull(a.model.state.value.progress)
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
        a.model.onScanned(checkNotNull(c.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
        assertEquals(PairingStep.Scan(1), a.step)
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
    fun aCodeThatTheCoreRejectsStopsWithoutAComparison() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.session.rejectPeer = true
        val seen = mutableListOf<PairingStep>()
        val watcher =
            scope.launch(UnconfinedTestDispatcher(testScheduler)) {
                a.model.state.collect { seen += it.step }
            }
        transfer(b, a)
        assertEquals(PairingStep.Stopped(StopReason.Code), a.step)
        assertEquals(1, a.session.locks)
        assertTrue(seen.none { it is PairingStep.Compare || it is PairingStep.Confirm })
        a.model.codesMatch()
        a.model.add()
        runCurrent()
        assertEquals(0, a.session.paired)
        assertNull(a.session.contact)
        assertEquals(listOf("offer", "compare"), a.session.calls)
        watcher.cancel()
    }

    @Test
    fun aRejectedIntroductionStopsWithTheCodeReason() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        exchange(a, b, 1)
        listOf(a, b).forEach { it.model.codesMatch() }
        runCurrent()
        a.session.rejectPeer = true
        transfer(b, a)
        assertEquals(PairingStep.Stopped(StopReason.Code), a.step)
        assertEquals(0, a.session.paired)
    }

    @Test
    fun anotherErrorOfTheCompareIsAFailure() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.session.failOn = "compare"
        transfer(b, a)
        assertEquals(PairingStep.Stopped(StopReason.Failure), a.step)
        assertEquals(1, a.session.locks)
    }

    @Test
    fun aFailureOfTheReaderProgressStopsAndLocks() = runModelTest {
        val a = started(phone("A"))
        a.model.scan()
        runCurrent()
        a.session.failReaderProgress = true
        a.model.onScanned("noise")
        assertEquals(PairingStep.Stopped(StopReason.Failure), a.step)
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
        assertEquals(PairingStep.Scan(1), a.step)
        assertEquals(0, a.session.readerResets)
        a.model.onScanned("noise")
        assertNull(a.model.state.value.progress)
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        assertEquals(1, a.model.state.value.progress?.read)
    }

    @Test
    fun anErrorOfTheOfferTheIntroductionOrThePairIsAFailure() = runModelTest {
        val offer = phone("A")
        offer.session.failOn = "offer"
        started(offer)
        assertEquals(PairingStep.Stopped(StopReason.Failure), offer.step)

        val introduce = started(phone("A"))
        val peer = started(phone("B"))
        exchange(introduce, peer, 1)
        introduce.session.failOn = "introduce"
        introduce.model.codesMatch()
        runCurrent()
        assertEquals(PairingStep.Stopped(StopReason.Failure), introduce.step)

        val pair = started(phone("A"))
        val other = started(phone("B"))
        exchange(pair, other, 1)
        listOf(pair, other).forEach { it.model.codesMatch() }
        runCurrent()
        exchange(pair, other, 2)
        pair.model.codesMatch()
        pair.session.failOn = "pair"
        pair.model.add()
        runCurrent()
        assertEquals(PairingStep.Stopped(StopReason.Failure), pair.step)
        assertEquals(0, pair.session.paired)
    }

    @Test
    fun anUncertainCommitLeavesPairingInsteadOfOfferingARetry() = runModelTest {
        val pair = started(phone("A"))
        val other = started(phone("B"))
        exchange(pair, other, 1)
        listOf(pair, other).forEach { it.model.codesMatch() }
        runCurrent()
        exchange(pair, other, 2)
        pair.model.codesMatch()
        pair.session.uncertainCommit = true
        pair.model.add()
        runCurrent()
        assertEquals(1, pair.session.paired)
        assertEquals(1, pair.exits)
        assertTrue(pair.session.allPartsClosed)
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
        assertEquals(PairingStep.Scan(1), a.step)
    }

    @Test
    fun bothPhonesScanningAtOnceCanShowTheirCodeAgainAndPair() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.model.scan()
        b.model.scan()
        runCurrent()
        assertNull(a.model.state.value.part)
        assertNull(b.model.state.value.part)
        b.model.showCode()
        runCurrent()
        assertEquals(PairingStep.Show(1, scanned = false), b.step)
        transfer(b, a)
        assertEquals(PairingStep.Show(1, scanned = true), a.step)
        transfer(a, b)
        assertEquals(PairingStep.Show(1, scanned = true), b.step)
        assertEquals(1, a.session.readersMade)
    }

    @Test
    fun showingTheCodeAgainKeepsThePartsThatTheReaderRead() = runModelTest {
        val a = started(phone("A"))
        val b = started(phone("B"))
        a.model.scan()
        runCurrent()
        a.model.onScanned(checkNotNull(b.model.state.value.part))
        a.model.showCode()
        runCurrent()
        assertEquals(PairingStep.Show(1, scanned = false), a.step)
        a.model.scan()
        runCurrent()
        assertEquals(1, a.session.readersMade)
        assertEquals(0, a.session.readerResets)
    }
}
