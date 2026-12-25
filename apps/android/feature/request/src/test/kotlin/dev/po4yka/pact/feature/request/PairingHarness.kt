// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PAIRING_CODES
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** One phone of a pairing test: the fake session and the model. */
internal class Phone(
    val session: PairingSession,
    val model: PairingModel,
    private val exitCount: IntArray = IntArray(1),
) {
    val exits: Int
        get() = exitCount[0]

    val step: PairingStep
        get() = model.state.value.step

    /** The number of the code on the screen, or null when the screen shows no code. */
    val shownCode: Int?
        get() = (step as? PairingStep.Show)?.progress?.shownCode
}

/** The test scope and the transfer helpers of the pairing model tests. */
@OptIn(ExperimentalCoroutinesApi::class)
internal open class PairingModelHarness {
    protected lateinit var scope: CoroutineScope

    protected fun runModelTest(body: suspend TestScope.() -> Unit) = runTest {
        scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        try {
            body()
        } finally {
            scope.cancel()
        }
    }

    protected fun phone(id: String, contacts: List<SavedContact> = emptyList()): Phone {
        val session = PairingSession(id)
        val exits = IntArray(1)
        val model = PairingModel(session, scope, exit = { exits[0]++ }, contacts = contacts)
        return Phone(session, model, exits)
    }

    /** Starts the pairing of [phone], which then shows the first code. */
    protected fun TestScope.started(phone: Phone): Phone {
        phone.model.person.select(PairingPerson.Kind.Unknown)
        phone.model.start()
        runCurrent()
        return phone
    }

    /** [to] scans the code that [from] shows, part after part, until the scan is complete. */
    protected fun TestScope.transfer(from: Phone, to: Phone) {
        if (to.step == PairingStep.Start) {
            to.model.person.select(PairingPerson.Kind.Unknown)
            to.model.join()
        } else to.model.scan()
        runCurrent()
        repeat(MAX_SCANS) {
            if (to.step is PairingStep.Scan) {
                to.model.onScanned(checkNotNull(from.model.state.value.part))
                advanceTimeBy(PART_INTERVAL_MILLIS)
                runCurrent()
            }
        }
    }

    /** The user of [phone] confirms the step on the screen. */
    protected fun TestScope.confirm(phone: Phone) {
        assertTrue(phone.step is PairingStep.Review)
        phone.model.confirm()
        runCurrent()
    }

    /** Runs the first [codes] codes. [first] starts the pairing. */
    protected fun TestScope.exchange(first: Phone, second: Phone, codes: Int) {
        if (first.step == PairingStep.Start) started(first)
        assertEquals(1, first.shownCode)
        for (code in 1 until codes) {
            val (from, to) = if (code % 2 == 1) first to second else second to first
            transfer(from, to)
            if (code > 1) confirm(to)
            assertEquals(code + 1, to.shownCode)
        }
    }

    /** Pairs both phones. [first] still shows the last code after that. */
    protected fun TestScope.pairBoth(first: Phone, second: Phone) {
        exchange(first, second, PAIRING_CODES)
        transfer(first, second)
        assertTrue(second.step is PairingStep.Added)
    }
}

private const val MAX_SCANS = 8
