// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.approval_exchange.ExchangeException
import uniffi.approval_exchange.QuorumResult
import uniffi.approval_exchange.QuorumRole
import uniffi.approval_exchange.QuorumScope

@RunWith(AndroidJUnit4::class)
class QuorumDeviceTest {
    @Test
    fun readerVerifiesForwardedVotesOnlyOnce() =
        trial(QuorumScope.IDENTITY, true) { relay, reader ->
            relay.run(QuorumAction.FORWARD)
            reader.applyTwice(relay.out)
        }

    @Test
    fun relayCannotForwardOutsideTheCircle() =
        trial(QuorumScope.IDENTITY, false) { relay, _ -> relay.assertBlocked() }

    @Test
    fun commonCircleCannotEnableRelationshipForwarding() =
        trial(QuorumScope.RELATIONSHIP, true) { relay, _ -> relay.assertBlocked() }

    private fun trial(
        scope: QuorumScope,
        circle: Boolean,
        forward: (Participant, Participant) -> Unit,
    ) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val root = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "quorum-test")
        val participants = mutableMapOf<QuorumRole, Participant>()
        try {
            for (role in QuorumRole.entries) {
                val participant = Participant(Files.createDirectory(root.resolve(role.name)))
                participants[role] = participant
                participant.start(QuorumTrial(role, scope, circle))
            }
            val all = participants.values
            compare(all, QuorumAction.READ_CARD, QuorumStep.FIRST_MATCH)
            all.forEach { it.run(QuorumAction.INTRODUCE) }
            compare(all, QuorumAction.READ_INTRO, QuorumStep.SECOND_MATCH)
            all.forEach {
                it.run(QuorumAction.CONFIRM)
                assertTrue(it.screen.details.isNotBlank())
                assertFalse(Files.exists(it.out))
            }
            val collector = participants.getValue(QuorumRole.COLLECTOR)
            val voter = participants.getValue(QuorumRole.VOTER)
            val relay = participants.getValue(QuorumRole.RELAY)
            collector.run(QuorumAction.VOTE)
            assertEquals(QuorumStep.COLLECT, collector.screen.quorum?.step)
            assertFalse(Files.exists(collector.out))
            voter.run(QuorumAction.VOTE)
            collector.run(QuorumAction.COLLECT, voter.out)
            assertEquals(QuorumResult.APPLIED, collector.screen.quorum?.result)
            collector.run(QuorumAction.SEND_VOTER)
            val forVoter = Files.readAllBytes(collector.out)
            voter.applyTwice(collector.out)
            assertFalse(Files.exists(voter.out))
            collector.run(QuorumAction.SEND_RELAY)
            assertFalse(forVoter.contentEquals(Files.readAllBytes(collector.out)))
            relay.applyTwice(collector.out)
            collector.run(QuorumAction.SEND_VOTER)
            assertTrue(forVoter.contentEquals(Files.readAllBytes(collector.out)))
            forward(relay, participants.getValue(QuorumRole.READER))
        } finally {
            participants.values.forEach { it.close() }
            check(root.toFile().deleteRecursively())
        }
    }

    private fun compare(all: Collection<Participant>, read: QuorumAction, expected: QuorumStep) {
        for (device in all) {
            for (peer in all) {
                if (peer !== device) device.run(read, peer.out)
            }
            assertEquals(expected, device.screen.quorum?.step)
            assertTrue(device.screen.details.isNotBlank())
            // Do not print fingerprints if the comparison fails.
            assertTrue(device.screen.details == all.first().screen.details)
        }
    }
}

private class Participant(directory: Path) : AutoCloseable {
    private val files = PrivateTransfer(directory)
    private val core = testExchange(directory.toString())
    private val session =
        QuorumSession(core, files) { packet, checkHandoff ->
            files.send(packet) { publish ->
                checkHandoff()
                publish()
            }
        }
    val out: Path = directory.resolve("out")
    var screen = ScreenState()
        private set

    fun start(trial: QuorumTrial) {
        screen = session.start(trial)
    }

    fun run(action: QuorumAction, from: Path? = null) {
        if (from != null) Files.copy(from, files.directory.resolve("in"))
        screen = session.advance(action, screen)
    }

    fun applyTwice(from: Path) {
        run(QuorumAction.APPLY, from)
        assertEquals(QuorumResult.APPLIED, screen.quorum?.result)
        run(QuorumAction.APPLY, from)
        assertEquals(QuorumResult.DUPLICATE, screen.quorum?.result)
    }

    fun assertBlocked() {
        assertThrows(ExchangeException.Rejected::class.java) { run(QuorumAction.FORWARD) }
        assertFalse(Files.exists(out))
    }

    override fun close() {
        core.lock()
        core.close()
    }
}
