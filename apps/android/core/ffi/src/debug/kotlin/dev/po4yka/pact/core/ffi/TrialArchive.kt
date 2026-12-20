// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialArchive
import dev.po4yka.pact.core.ffi.generated.trial.TrialRecovery

/** The recovery key is never part of a document or a saved UI state. */
public class PortableArchive
internal constructor(public val file: ByteArray, private val archive: TrialArchive) :
    AutoCloseable {
    public fun takeRecoveryKey(): String = trialCall { archive.takeRecoveryKey() }

    override fun close() {
        archive.close()
    }
}

/** Own the handle until the ticket check and the return to the caller both succeed. */
internal class ArchiveExport : AutoCloseable {
    private var pending: TrialArchive? = null

    fun read(archive: TrialArchive): ByteArray {
        pending = archive
        return archive.file()
    }

    fun deliver(file: ByteArray): PortableArchive =
        PortableArchive(file, checkNotNull(pending)).also { pending = null }

    override fun close() {
        pending?.close()
    }
}

public class HistoricalContact(
    public val deviceId: String,
    public val deviceName: String,
    public val revoked: Boolean,
)

public class RecoveredData(
    public val contacts: List<HistoricalContact>,
    public val history: List<RequestRecord>,
    public val haptics: Boolean?,
)

internal fun TrialRecovery.historical(): RecoveredData =
    RecoveredData(
        contacts.map { HistoricalContact(it.deviceId, it.deviceName, it.revoked) },
        history.map { it.toModel() },
        haptics,
    )

/** Imported device information for the user. This record confers no trust. */
public class ReplacementPlan(
    public val sourceId: String,
    public val sourceName: String,
    public val replacementId: String,
    public val remainingIds: List<String>,
)

public interface ArchiveOperations {
    public suspend fun replacementPlan(): ReplacementPlan?

    public suspend fun checkLostDevice(event: ByteArray): Boolean

    public suspend fun exportArchive(haptics: Boolean): PortableArchive

    public suspend fun checkArchive(file: ByteArray)

    public suspend fun restoreArchive(file: ByteArray, recoveryKey: String): RecoveredData

    public suspend fun recoveredData(): RecoveredData

    public suspend fun clearRecoveredData()
}
