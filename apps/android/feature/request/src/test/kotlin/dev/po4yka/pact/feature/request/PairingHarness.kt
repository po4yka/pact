// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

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
import org.junit.Assert.assertNotEquals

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

    protected fun phone(id: String): Phone {
        val session = PairingSession(id)
        val exits = IntArray(1)
        return Phone(session, PairingModel(session, scope, exit = { exits[0]++ }), exits)
    }

    /** Starts the pairing of [phone] and runs it up to the first code. */
    protected fun TestScope.started(phone: Phone): Phone {
        phone.model.start()
        runCurrent()
        return phone
    }

    /** [to] scans the code that [from] shows, part after part, until the scan is complete. */
    protected fun TestScope.transfer(from: Phone, to: Phone) {
        to.model.scan()
        runCurrent()
        repeat(MAX_SCANS) {
            if (to.step is PairingStep.Scan) {
                to.model.onScanned(checkNotNull(from.model.state.value.part))
                advanceTimeBy(PART_INTERVAL_MILLIS)
                runCurrent()
            }
        }
    }

    protected fun TestScope.exchange(first: Phone, second: Phone, number: Int) {
        transfer(first, second)
        assertEquals(PairingStep.Show(number, scanned = true), second.step)
        transfer(second, first)
        assertEquals(PairingStep.Show(number, scanned = true), first.step)
        listOf(first, second).forEach { it.model.otherScanned() }
    }

    protected fun TestScope.pairBoth(first: Phone, second: Phone) {
        started(first)
        started(second)
        exchange(first, second, 1)
        val one = (first.step as PairingStep.Compare).code
        assertEquals(1, one.position)
        assertEquals(one, (second.step as PairingStep.Compare).code)
        listOf(first, second).forEach { it.model.codesMatch() }
        runCurrent()
        assertEquals(PairingStep.Show(2, scanned = false), first.step)
        assertEquals(PairingStep.Show(2, scanned = false), second.step)
        exchange(second, first, 2)
        val two = (first.step as PairingStep.Compare).code
        assertEquals(2, two.position)
        assertEquals(two, (second.step as PairingStep.Compare).code)
        assertNotEquals(one.groups, two.groups)
        listOf(first, second).forEach { it.model.codesMatch() }
        assertEquals(PairingStep.Confirm(two), first.step)
        listOf(first, second).forEach { it.model.add() }
        runCurrent()
        assertEquals(PairingStep.Waiting, first.step)
        assertEquals(PairingStep.Waiting, second.step)
    }
}

private const val MAX_SCANS = 8
