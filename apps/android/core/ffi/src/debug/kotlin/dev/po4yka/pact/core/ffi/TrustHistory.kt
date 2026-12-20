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
    source: TrialTrustHistory,
    public val events: ImmutableList<TrustEvent>,
) {
    public val primaryId: String = source.primaryId
    public val primaryName: String = source.primaryName
    public val secondaryId: String = source.secondaryId
    public val secondaryName: String = source.secondaryName
    public val canManage: Boolean = source.canManage
    public val revocationOnly: Boolean = source.revocationOnly
    public val localSecondary: Boolean = source.localSecondary
    public val status: String = source.status
    public val version: ULong = source.version

    public fun sameLinkAs(other: TrustHistory): Boolean =
        primaryId == other.primaryId && secondaryId == other.secondaryId

    /** Read this from the saved history. A preview can advance across several saved events. */
    public val waiting: List<TrustEvent>
        get() = events.filter { it.version > version }

    internal val effectivePermission: TrustPermission?
        get() =
            when (status) {
                "current",
                "blocked" -> events.firstOrNull { it.version == version }?.permission
                else -> null
            }
}

internal fun TrialTrustHistory.display(): TrustHistory =
    TrustHistory(
        this,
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
        when (link.effectivePermission) {
            TrustPermission.Checks -> access = ContactAccess.Checks
            TrustPermission.Revoked,
            null -> return ContactAccess.Paused
            TrustPermission.Linked,
            TrustPermission.Full -> Unit
        }
    }
    return access
}
