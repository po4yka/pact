// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.VaultBootTime as GeneratedVaultBootTime
import dev.po4yka.pact.core.ffi.generated.VaultClockProvider
import dev.po4yka.pact.core.ffi.generated.VaultController
import dev.po4yka.pact.core.ffi.generated.VaultEntry as GeneratedVaultEntry
import dev.po4yka.pact.core.ffi.generated.VaultFilesProvider
import dev.po4yka.pact.core.ffi.generated.VaultStatus as GeneratedVaultStatus
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine

/** The verified status for one unlocked vault. The label is private. */
public class VaultStatus(
    public val keyGeneration: ULong,
    public val label: String,
    public val recipientGeneration: ULong,
    public val retiringGeneration: ULong?,
    public val journal: ImmutableList<VaultContact>? = null,
    public val journalCapacity: VaultCapacity? = null,
)

/** Device boot identity and milliseconds since that boot, including sleep. */
public class VaultBootTime(public val bootId: String, public val elapsedMillis: ULong)

internal class VaultClockBridge(private val sample: () -> VaultBootTime?) : VaultClockProvider {
    override fun readBootTime(): GeneratedVaultBootTime? = bridged {
        sample()?.let { GeneratedVaultBootTime(it.bootId, it.elapsedMillis) }
    }

    override fun readUnixSeconds(): ULong = bridged {
        val seconds = Instant.now().epochSecond
        if (seconds < 0) throw PactCoreException(PactErrorCategory.STALE_STATE)
        seconds.toULong()
    }
}

public enum class VaultEntry {
    CREATE,
    RESUME,
    UNLOCK,
}

/** A foreground-only connection. Lock discards this connection permanently. */
public interface VaultSession {
    public suspend fun entry(): VaultEntry

    public suspend fun createVault(): VaultStatus

    public suspend fun unlockVault(): VaultStatus

    public suspend fun prepareJournal(): VaultStatus

    public suspend fun cleanJournal(): VaultStatus

    public suspend fun setVaultLabel(label: String): VaultStatus

    public suspend fun rotateDek(): VaultStatus

    public suspend fun rotateRecipientSeed(): VaultStatus

    public suspend fun verifyRecipientSeed(): VaultStatus

    /**
     * Invalidates pending operations before this call returns, including during a system prompt.
     */
    public fun lockVault()
}

/** The directory and protection callback for the same vault. */
public class VaultFileAccess(
    public val directory: () -> String,
    public val protectFiles: () -> Unit,
)

/**
 * Creates a session with trusted platform providers. The private directory is resolved off the UI
 * thread.
 */
public fun rustVaultSession(
    dispatcher: CoroutineDispatcher,
    files: VaultFileAccess,
    storage: SecureStorage,
    bootTime: () -> VaultBootTime?,
    cancelPrompt: () -> Unit,
): VaultSession = RustVaultSession(VaultHandle(dispatcher, files, storage, bootTime, cancelPrompt))

private class VaultHandle(
    private val dispatcher: CoroutineDispatcher,
    private val access: VaultFileAccess,
    private val storage: SecureStorage,
    private val bootTime: () -> VaultBootTime?,
    private val cancelPrompt: () -> Unit,
) {
    private val monitor = Any()
    private var controller: VaultController? = null
    private var retired = false

    private fun controller(): VaultController {
        val existing =
            synchronized(monitor) {
                if (retired) throw PactCoreException(PactErrorCategory.LOCKED)
                controller
            }
        if (existing != null) return existing
        val files =
            object : VaultFilesProvider {
                override fun protectFiles(): Unit = bridged { access.protectFiles() }
            }
        val clock = VaultClockBridge(bootTime)
        val path = access.directory()
        val fresh = callCore { VaultController(path, SecureStorageBridge(storage), files, clock) }
        return synchronized(monitor) {
            if (!retired && controller == null) {
                controller = fresh
                fresh
            } else {
                fresh.close()
                controller ?: throw PactCoreException(PactErrorCategory.LOCKED)
            }
        }
    }

    fun lockVault() {
        val current =
            synchronized(monitor) {
                retired = true
                controller.also { controller = null }
            }
        try {
            if (current != null) callCore { current.lockVault() }
        } finally {
            cancelPrompt()
            current?.close()
        }
    }

    suspend fun <T> dispatch(action: (VaultController) -> T): T =
        suspendCancellableCoroutine { result ->
            result.invokeOnCancellation {
                try {
                    lockVault()
                } catch (_: PactCoreException) {}
            }
            dispatcher.dispatch(result.context) { if (result.isActive) complete(result, action) }
        }

    /** Runs [action] on the dispatcher thread and resumes [result] for each outcome. */
    // The last catch is generic on purpose: failClosed ends the call for each throwable that
    // callCore does not map, so that no caller waits.
    @Suppress("detekt:TooGenericExceptionCaught")
    private fun <T> complete(
        result: CancellableContinuation<T>,
        action: (VaultController) -> T,
    ) {
        try {
            result.resume(callCore { action(controller()) })
        } catch (failure: PactCoreException) {
            result.resumeWithException(failure)
        } catch (failure: CancellationException) {
            result.cancel(failure)
        } catch (failure: Throwable) {
            failClosed(result, failure)
        }
    }

    /**
     * Ends the call for a throwable that [callCore] does not map: a checked exception, for example
     * from JNA, or an [Error]. The session is locked first, so no later call reaches the
     * controller. The caller never waits. An [Error] is rethrown after the resume, so that the
     * process still stops (docs/ARCHITECTURE.md §15.6).
     */
    private fun <T> failClosed(result: CancellableContinuation<T>, failure: Throwable) {
        try {
            lockVault()
        } catch (_: PactCoreException) {} finally {
            result.resumeWithException(
                failure as? Error ?: PactCoreException(PactErrorCategory.INTERNAL_FAILURE),
            )
        }
        if (failure is Error) throw failure
    }
}

private class RustVaultSession(private val handle: VaultHandle) : VaultSession {
    override fun lockVault(): Unit = handle.lockVault()

    override suspend fun entry(): VaultEntry = handle.dispatch {
        when (it.vaultEntry()) {
            GeneratedVaultEntry.CREATE -> VaultEntry.CREATE
            GeneratedVaultEntry.RESUME -> VaultEntry.RESUME
            GeneratedVaultEntry.UNLOCK -> VaultEntry.UNLOCK
            GeneratedVaultEntry.ORPHANED -> throw PactException.StorageFailure()
        }
    }

    private suspend fun execute(action: (VaultController) -> GeneratedVaultStatus): VaultStatus =
        handle.dispatch { controller ->
            val status = action(controller)
            VaultStatus(
                status.keyGeneration,
                status.label,
                status.recipientGeneration,
                status.retiringGeneration,
                status.journal?.map { it.toVaultContact() }?.toImmutableList(),
                status.journalCapacity?.let(::VaultCapacity),
            )
        }

    override suspend fun prepareJournal(): VaultStatus = execute { it.prepareJournal() }

    override suspend fun cleanJournal(): VaultStatus = execute { it.cleanJournal() }

    override suspend fun createVault(): VaultStatus = execute { it.createVault() }

    override suspend fun unlockVault(): VaultStatus = execute { it.unlockVault() }

    override suspend fun rotateDek(): VaultStatus = execute { it.rotateDek() }

    override suspend fun rotateRecipientSeed(): VaultStatus = execute { it.rotateRecipientSeed() }

    override suspend fun verifyRecipientSeed(): VaultStatus = execute { it.verifyRecipientSeed() }

    override suspend fun setVaultLabel(label: String): VaultStatus = execute {
        it.setVaultLabel(label)
    }
}
