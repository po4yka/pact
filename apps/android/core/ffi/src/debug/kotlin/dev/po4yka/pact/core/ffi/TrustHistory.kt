// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustHistory
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

public interface TrustHistoryReader {
    public suspend fun changeTrust(link: TrustHistory, permission: TrustPermission): ByteArray

    public suspend fun trustHistory(): List<TrustHistory>

    public suspend fun inspectTrust(packet: ByteArray): TrustHistory

    public suspend fun applyTrust(packet: ByteArray): TrustHistory
}

public enum class TrustPermission(internal val wire: String) {
    Linked("linked"),
    Checks("checks"),
    Full("full"),
    Revoked("revoked"),
}

public class TrustEvent
internal constructor(
    public val version: ULong,
    public val permission: TrustPermission,
    public val packet: ByteArray,
)

public class TrustHistory
internal constructor(
    public val primaryId: String,
    public val primaryName: String,
    public val secondaryId: String,
    public val secondaryName: String,
    public val canManage: Boolean,
    public val localSecondary: Boolean,
    public val status: String,
    public val version: ULong,
    public val events: ImmutableList<TrustEvent>,
)

internal fun TrialTrustHistory.display(): TrustHistory =
    TrustHistory(
        primaryId,
        primaryName,
        secondaryId,
        secondaryName,
        canManage,
        localSecondary,
        status,
        version,
        events
            .map { event ->
                val permission =
                    TrustPermission.entries.singleOrNull { it.wire == event.permission }
                        ?: throw RequestException(RequestFailure.Rejected)
                TrustEvent(event.version, permission, event.packet)
            }
            .toImmutableList(),
    )

internal fun List<TrustHistory>.accessFor(id: String): ContactAccess {
    var access = ContactAccess.Ordinary
    for (link in this) {
        if (!link.localSecondary && link.secondaryId != id) continue
        if (link.status != "current" && link.status != "blocked") return ContactAccess.Paused
        when (link.events.firstOrNull { it.version == link.version }?.permission) {
            TrustPermission.Checks -> access = ContactAccess.Checks
            TrustPermission.Revoked,
            null -> return ContactAccess.Paused
            TrustPermission.Linked,
            TrustPermission.Full -> Unit
        }
    }
    return access
}
