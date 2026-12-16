// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.approval_exchange.AdmissionAction
import uniffi.approval_exchange.AdmissionRole
import uniffi.approval_exchange.Exchange
import uniffi.approval_exchange.ExchangeException
import uniffi.approval_exchange.ExchangeLanguage

@RunWith(AndroidJUnit4::class)
class AdmissionDeviceTest {
    @Test
    fun restartReissuesTheSavedOfferAndBothEndpointsCompleteTheDirectContactCheck() {
        runTrial(AdmissionAction.VERIFY, "confirmed")
    }

    @Test
    fun signedDeclineIsVerifiedOnTheNewDevice() {
        runTrial(AdmissionAction.DECLINE, "declined")
    }

    private fun runTrial(decision: AdmissionAction, expected: String) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val root = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "admission-test")
        try {
            AdmissionParticipant(root, AdmissionRole.BROKER).use { d1 ->
                AdmissionParticipant(root, AdmissionRole.CONTACT).use { carol ->
                    AdmissionParticipant(root, AdmissionRole.DEVICE).use { d2 ->
                        setupLink(d1, carol)
                        setupLink(d1, d2)
                        d1.receive(d2.packet())
                        d1.submit(AdmissionAction.ADMIT)
                        carol.receive(d1.packet())
                        assertFalse(carol.hasPacket)
                        carol.submit(AdmissionAction.CONSENT)
                        d1.receive(carol.packet())
                        val contactPin = d1.packet()
                        d2.receive(contactPin)
                        val offer = d2.packet()
                        d2.reopen()
                        assertFalse(Files.exists(d2.out))
                        d2.export()
                        assertArrayEquals(offer, d2.packet())
                        d2.submit(AdmissionAction.RETRY, contactPin)
                        assertArrayEquals(offer, d2.packet())

                        d1.receive(d2.packet())
                        carol.receive(d1.packet())
                        d2.receive(carol.packet())
                        d2.submit(AdmissionAction.CHALLENGE)
                        carol.submit(AdmissionAction.CHALLENGE)
                        val deviceChallenge = d2.packet()
                        d2.receive(carol.packet())
                        val deviceAck = d2.packet()
                        carol.receive(deviceChallenge)
                        d2.receive(carol.packet())
                        carol.receive(deviceAck)
                        signAndResend(d2)
                        carol.receive(d2.packet())
                        assertTrue(AdmissionAction.VERIFY in carol.actions)
                        assertTrue(AdmissionAction.DECLINE in carol.actions)
                        assertEquals(
                            checkNotNull(d2.view.deadlineSeconds),
                            carol.view.deadlineSeconds,
                        )
                        carol.submit(decision)
                        d2.receive(carol.packet())
                        assertTrue(d2.view.step.contains(expected))
                        assertFalse(d2.hasPacket)
                        assertTrue(d2.actions.none { it != AdmissionAction.RETRY })
                        d2.cancel()
                    }
                }
            }
        } finally {
            check(root.toFile().deleteRecursively())
        }
    }

    private fun signAndResend(d2: AdmissionParticipant) {
        d2.submit(AdmissionAction.VERIFY)
        assertTrue(AdmissionAction.RESEND in d2.actions)
        assertFalse(AdmissionAction.VERIFY in d2.actions)
        val saved = d2.packet()
        d2.submit(AdmissionAction.RESEND)
        assertArrayEquals(saved, d2.packet())
    }

    private fun setupLink(a: AdmissionParticipant, b: AdmissionParticipant) {
        val card = a.packet()
        a.submit(AdmissionAction.READ_CARD, b.packet())
        b.submit(AdmissionAction.READ_CARD, card)
        assertTrue(!a.fingerprint.isNullOrBlank())
        assertEquals(a.fingerprint, b.fingerprint)
        a.submit(AdmissionAction.CONFIRM_PEER)
        b.submit(AdmissionAction.CONFIRM_PEER)
        val setup = a.packet()
        a.submit(AdmissionAction.READ_SETUP, b.packet())
        b.submit(AdmissionAction.READ_SETUP, setup)
        assertTrue(!a.fingerprint.isNullOrBlank())
        assertEquals(a.fingerprint, b.fingerprint)
        a.submit(AdmissionAction.CONFIRM_LINK)
        b.submit(AdmissionAction.CONFIRM_LINK)
    }
}

private class AdmissionParticipant(root: Path, role: AdmissionRole) : AutoCloseable {
    private val directory = Files.createDirectory(root.resolve(role.name))
    private val vault = Files.createDirectory(directory.resolve("vault")).toString()
    private val files = PrivateTransfer(Files.createDirectory(directory.resolve("transport")))
    private val slots = TestSlots()
    private val keys = TestKeys()
    private var core = controller(keys)
    private var state = screen().run(AdmissionCommand.Start(role), ScreenState())

    val out: Path = files.directory.resolve("out")
    val view
        get() = checkNotNull(state.admission)

    val fingerprint: String?
        get() = view.fingerprint

    val hasPacket: Boolean
        get() = view.hasPacket

    val actions: List<AdmissionAction>
        get() = view.actions

    private fun controller(signer: TestKeys): Exchange =
        testVault(vault, slots).use {
            Exchange(signer, files.directory.toString(), it, ExchangeLanguage.ENGLISH)
        }

    private fun screen() =
        AdmissionSession(core, files) { packet, handoff ->
            files.send(packet) {
                handoff()
                it()
            }
        }

    fun packet(): ByteArray = Files.readAllBytes(out)

    fun submit(action: AdmissionAction, input: ByteArray? = null) {
        if (input != null) Files.write(files.directory.resolve("in"), input)
        state = screen().run(AdmissionCommand.Submit(action), state)
    }

    fun receive(packet: ByteArray) = submit(AdmissionAction.RECEIVE, packet)

    fun reopen() {
        close()
        files.clear()
        controller(TestKeys()).use { mismatched ->
            assertThrows(ExchangeException::class.java) { mismatched.admissionResume() }
            assertThrows(ExchangeException::class.java) { mismatched.admissionPacket() }
            mismatched.lock()
        }
        files.clear()
        core = controller(keys)
        state = screen().run(AdmissionCommand.Resume, ScreenState())
    }

    fun export() {
        state = screen().run(AdmissionCommand.Export, state)
    }

    fun cancel() {
        state = screen().run(AdmissionCommand.Cancel, state)
        assertFalse(Files.exists(out))
        assertThrows(ExchangeException::class.java) { core.admissionPacket() }
    }

    override fun close() {
        core.lock()
        core.close()
    }
}
