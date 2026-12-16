// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.os.SystemClock
import android.security.ConfirmationPrompt
import dev.po4yka.pact.core.ffi.SecureStorageBridge
import dev.po4yka.pact.core.ffi.bridged
import dev.po4yka.pact.core.ffi.generated.VaultBootTime
import dev.po4yka.pact.core.ffi.generated.VaultClockProvider
import dev.po4yka.pact.core.ffi.generated.VaultController
import dev.po4yka.pact.core.ffi.generated.VaultFilesProvider
import dev.po4yka.pact.core.platform.KeystoreSecureStorage
import dev.po4yka.pact.core.platform.PromptHost
import dev.po4yka.pact.core.platform.VaultDirectory
import dev.po4yka.pact.core.platform.VaultDomain
import dev.po4yka.pact.core.platform.readVaultBootTime
import java.util.concurrent.atomic.AtomicReference
import uniffi.approval_exchange.Authorization
import uniffi.approval_exchange.ExchangeClock
import uniffi.approval_exchange.ExchangeException
import uniffi.approval_exchange.ExchangeLanguage
import uniffi.approval_exchange.ExchangeNative
import uniffi.approval_exchange.PublicKeys

internal fun readClock(): ExchangeClock {
    val elapsed = SystemClock.elapsedRealtime()
    val utc = System.currentTimeMillis()
    if (elapsed < 0 || utc < 0) throw ExchangeException.Stale()
    return ExchangeClock(elapsedMillis = elapsed.toULong(), utcMillis = utc.toULong())
}

internal class AndroidNative(
    private val activity: ExchangeActivity,
    private val enableConfirmation: Boolean,
    private val initial: Operation = Action.START,
) : ExchangeNative {
    val language =
        if (activity.resources.configuration.locales[0].language == "ru") ExchangeLanguage.RUSSIAN
        else ExchangeLanguage.ENGLISH
    val admission: Boolean = initial is AdmissionCommand
    private val resume = initial == AdmissionCommand.Resume || initial == AdmissionCommand.Cancel
    private val store = SigningKeys(activity.packageManager, admission)
    private val confirmed = AtomicReference<ByteArray?>()
    val prompts = Prompts(activity)
    var report: (String) -> Unit = {}

    fun phase(label: Int) = report(activity.getString(label))

    private fun authorization(title: Int, progress: Authorization): String {
        val step =
            activity.getString(
                R.string.authorization_progress,
                progress.position.toInt(),
                progress.total.toInt(),
            )
        report("$step · ${activity.getString(title)}")
        return step
    }

    private val domain = if (admission) VaultDomain.ADMISSION else VaultDomain.DEFAULT

    private val storage =
        KeystoreSecureStorage(
            activity.applicationContext,
            PromptHost { if (activity.resumed) activity else null },
            activity.getString(R.string.vault_title),
            activity.getString(R.string.vault_subtitle),
            domain,
        )

    fun vault(): VaultController = guarded {
        val directory = VaultDirectory(activity.applicationContext, domain)
        val files =
            object : VaultFilesProvider {
                override fun protectFiles(): Unit = bridged { directory.protectFiles() }
            }
        val clock =
            object : VaultClockProvider {
                override fun readBootTime(): VaultBootTime? = bridged {
                    readVaultBootTime(activity.applicationContext)?.let {
                        VaultBootTime(it.bootId, it.elapsedMillis)
                    }
                }
            }
        VaultController(
            directory.prepare().absolutePath,
            SecureStorageBridge(storage),
            files,
            clock,
        )
    }

    fun retire() {
        storage.retire()
        prompts.retire()
        confirmed.getAndSet(null)?.fill(0)
    }

    fun clearKeys() {
        confirmed.getAndSet(null)?.fill(0)
        store.clear()
    }

    override fun clock(): ExchangeClock = guarded { readClock() }

    override fun keys(): PublicKeys = guarded { store.create(resume) }

    override fun managementKeys(): PublicKeys = guarded { store.createManagement(resume) }

    override fun signManagementClassic(message: ByteArray, progress: Authorization): ByteArray =
        authorizedSignature(
            message,
            progress,
            SigningKey.MANAGEMENT_CLASSIC,
            when (initial) {
                is AdmissionCommand -> R.string.admission_classic
                is QuorumTrial -> R.string.quorum_classic
                else -> R.string.manage_classic
            },
        )

    override fun signManagementQuantum(message: ByteArray, progress: Authorization): ByteArray =
        authorizedSignature(
            message,
            progress,
            SigningKey.MANAGEMENT_QUANTUM,
            when (initial) {
                is AdmissionCommand -> R.string.admission_quantum
                is QuorumTrial -> R.string.quorum_quantum
                else -> R.string.manage_quantum
            },
        )

    override fun enroll(challenge: ByteArray): List<ByteArray> = guarded {
        if (!enableConfirmation) emptyList()
        else {
            if (!ConfirmationPrompt.isSupported(activity)) throw ExchangeException.Unavailable()
            store.register(challenge)
        }
    }

    override fun confirm(prompt: String, extra: ByteArray, progress: Authorization): ByteArray =
        guarded {
            if (!enableConfirmation || confirmed.get() != null) throw ExchangeException.Rejected()
            authorization(R.string.protected_display, progress)
            val system = prompts.confirm(prompt, extra)
            if (system.size !in 1..4096) {
                system.fill(0)
                throw ExchangeException.Rejected()
            }
            confirmed.set(system)
            system.copyOf()
        }

    override fun signConfirmation(): ByteArray = guarded {
        val system = confirmed.getAndSet(null) ?: throw ExchangeException.Rejected()
        try {
            val operation = store.operation(SigningKey.CONFIRMATION)
            prompts.requireActive()
            operation.update(system)
            operation.sign()
        } finally {
            system.fill(0)
        }
    }

    override fun signClassic(message: ByteArray, progress: Authorization): ByteArray =
        authorizedSignature(message, progress, SigningKey.CLASSIC, R.string.authorize_classic)

    override fun signQuantum(message: ByteArray, progress: Authorization): ByteArray =
        authorizedSignature(message, progress, SigningKey.QUANTUM, R.string.authorize_quantum)

    private fun authorizedSignature(
        data: ByteArray,
        progress: Authorization,
        kind: SigningKey,
        title: Int,
    ): ByteArray =
        try {
            guarded {
                require(data.size in 1..65_536)
                val operation = store.operation(kind)
                prompts.authorize(operation, title, authorization(title, progress))
                operation.update(data)
                operation.sign()
            }
        } finally {
            data.fill(0)
        }

    private inline fun <T> guarded(action: () -> T): T =
        try {
            prompts.requireActive()
            action().also { prompts.requireActive() }
        } catch (typed: ExchangeException) {
            confirmed.getAndSet(null)?.fill(0)
            throw typed
        } catch (_: Exception) {
            confirmed.getAndSet(null)?.fill(0)
            throw ExchangeException.Unavailable()
        } catch (_: LinkageError) {
            confirmed.getAndSet(null)?.fill(0)
            throw ExchangeException.Unavailable()
        }
}
