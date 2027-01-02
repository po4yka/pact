// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The lengths of the raw public keys at the end of their X.509 encoding. */
private const val CLASSIC_KEY_LENGTH = 65
private const val QUANTUM_KEY_LENGTH = 2592

/**
 * Pairs two trial sessions through the packaged Rust library (ADR-049). The five codes go through
 * the QR parts and the QR reader. The keys are temporary JCA keys, and the journals are in memory,
 * so the test does not check the Android Keystore, the system prompts or the camera.
 *
 * Run the tests in `apps/android` with `./gradlew :core:ffi:connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class TrialPairingDeviceTest {
    @Test
    fun bothPhonesTrustOnlyAfterTheLastCheckAlsoWithARestartAfterEachStep() = runBlocking {
        val anna = TestPhone("Anna")
        val boris = TestPhone("Boris")
        val first = anna.restarted { startPairing(PairingChoice.NewContact) }
        val second = boris.restarted {
            joinPairing(PairingChoice.NewContact, anna.transfer(first, boris))
        }
        val offer = anna.restarted { receivePairing(boris.transfer(second, anna)) }
        assertEquals(PairingStage.Review, offer.stage)
        assertEquals("Boris", offer.peerName)
        assertFalse(offer.peerVerified)

        val third = anna.restarted { confirmPairing() }
        val review = boris.restarted { receivePairing(anna.transfer(third, boris)) }
        assertEquals("Anna", review.peerName)
        assertTrue(review.peerVerified)
        val fourth = boris.restarted { confirmPairing() }
        val finish = anna.restarted { receivePairing(boris.transfer(fourth, anna)) }
        assertEquals(PairingStage.Finish, finish.stage)
        assertTrue(anna.session.contacts().isEmpty() && boris.session.contacts().isEmpty())

        val fifth = anna.restarted { confirmPairing() }
        assertEquals("Boris", anna.session.contacts().single().name)
        assertTrue(boris.session.contacts().isEmpty())
        val end = boris.restarted { receivePairing(anna.transfer(fifth, boris)) }
        assertEquals(PairingStage.Complete, end.stage)
        assertEquals("Anna", boris.session.contacts().single().name)
        anna.session.closePairing()
        assertNull(anna.session.currentPairing())
        checkContact(anna, boris)
    }

    @Test
    fun aCodeOfAnotherPhoneKeepsTheStep() = runBlocking {
        val anna = TestPhone("Anna")
        val boris = TestPhone("Boris")
        val clara = TestPhone("Clara")
        val first = anna.session.startPairing(PairingChoice.NewContact)
        val packet = anna.transfer(first, boris)
        boris.session.joinPairing(PairingChoice.NewContact, packet)
        val other = clara.session.joinPairing(PairingChoice.NewContact, packet)
        anna.session.receivePairing(clara.transfer(other, anna))
        val third = anna.session.confirmPairing()

        val code = anna.transfer(third, boris)
        val failure = runCatching { boris.session.receivePairing(code) }.exceptionOrNull()
        assertEquals(RequestFailure.Rejected, (failure as? RequestException)?.failure)
        val saved = checkNotNull(boris.session.currentPairing())
        assertEquals(PairingStage.Offer, saved.stage)
        assertTrue(boris.session.contacts().isEmpty())
    }

    /** A contact check from [from] to [to] and back, with the keys of the new relationship. */
    private suspend fun checkContact(from: TestPhone, to: TestPhone) {
        from.session.select(from.session.contacts().single())
        to.session.select(to.session.contacts().single())
        val request = from.session.request()
        val inbox = from.session.snapshot()
        assertEquals(from.session.contacts().map { it.name }, inbox.contacts.map { it.name })
        assertArrayEquals(request, inbox.selected?.outgoing)
        assertArrayEquals(request, from.session.handoff())
        assertEquals(1, inbox.history.size)
        val review = to.session.review(request)
        val answer = to.session.decide(review.operationId, Decision.Approve) {}
        assertEquals(Decision.Approve, from.session.accept(answer.bytes).decision)
        val number = ContactDetail.PhoneNumber("+995555123456")
        ask(from, to, RequestDraft.Details(number), Decision.Approve)
        val payment = PaymentInput("500", "GEL", "Dana", "Ab010012", "Rent")
        ask(from, to, RequestDraft.Opinion(payment, "A bank officer"), Decision.Decline)
    }

    /** A request of ADR-053 from its draft to the result on the phone of the sender. */
    private suspend fun ask(from: TestPhone, to: TestPhone, draft: RequestDraft, answer: Decision) {
        val preview = from.session.preview(draft)
        val review = to.session.review(from.session.requestTerms(draft, deferred = false))
        assertEquals(preview::class, review.terms::class)
        val signed = to.session.decide(review.operationId, answer) {}
        assertEquals(answer, from.session.accept(signed.bytes).decision)
    }
}

/** One phone with a journal that a restart of the session keeps. */
private class TestPhone(
    private val name: String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val store = MemoryStore()
    private val signer = TemporaryKeys()

    var session: PersistentRequests = open()
        private set

    private fun open(): PersistentRequests =
        requestSession({ signer }, dispatcher, { listOf(name) }, store) as PersistentRequests

    /** Runs [step], then starts the session again. The saved step must be the result of [step]. */
    suspend fun restarted(step: suspend PersistentRequests.() -> PairingProgress): PairingProgress {
        val result = session.step()
        session.lock()
        session = open()
        val saved = session.currentPairing()
        if (saved != null) {
            assertEquals(result.stage, saved.stage)
            assertArrayEquals(result.packet, saved.packet)
        } else assertEquals(PairingStage.Complete, result.stage)
        return result
    }

    /** Shows the code of [progress] as QR parts, and reads all the parts on [reader]. */
    fun transfer(progress: PairingProgress, reader: TestPhone): ByteArray {
        val kind = pairingQrKind(checkNotNull(progress.shownCode))
        val parts = session.qrParts(kind, progress.packet)
        val scanner = reader.session.qrReader(kind)
        try {
            repeat(parts.total) { scanner.receive(parts.next()) }
            return checkNotNull(scanner.message())
        } finally {
            parts.close()
            scanner.close()
        }
    }
}

private class MemoryStore : RequestStore {
    private var value = ByteArray(0)

    override fun lock() = Unit

    override fun load(): ByteArray = value.copyOf()

    override fun commit(expected: ByteArray, next: ByteArray) {
        check(value.contentEquals(expected))
        value = next.copyOf()
    }

    override fun bootId(): String = "test"
}

private class TemporaryKeys : ApprovalSigner {
    private val approval = SigningPair()
    private val management = SigningPair()

    override fun approvalKeys(): ApprovalPublicKeys = approval.publicKeys()

    override fun managementKeys(): ApprovalPublicKeys = management.publicKeys()

    override fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
    ): ByteArray = (if (action.management) management else approval).sign(kind, message)

    override fun biometricKeyEnded(): Boolean = false

    override fun biometricKeys(): ApprovalPublicKeys? = null

    override fun signBiometric(
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
    ): ByteArray = throw DecisionException(DecisionFailure.Unavailable)
}

private class SigningPair {
    private val classic: KeyPair =
        KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
    private val quantum: KeyPair =
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_ML_DSA_87).generateKeyPair()

    fun publicKeys(): ApprovalPublicKeys =
        ApprovalPublicKeys(
            classic.public.encoded.takeLast(CLASSIC_KEY_LENGTH).toByteArray(),
            quantum.public.encoded.takeLast(QUANTUM_KEY_LENGTH).toByteArray(),
        )

    fun sign(kind: ApprovalKeyKind, message: ByteArray): ByteArray {
        val (algorithm, keys) =
            when (kind) {
                ApprovalKeyKind.Classic -> "SHA256withECDSA" to classic
                ApprovalKeyKind.Quantum -> KeyProperties.KEY_ALGORITHM_ML_DSA_87 to quantum
            }
        return Signature.getInstance(algorithm)
            .apply {
                initSign(keys.private)
                update(message)
            }
            .sign()
    }
}
