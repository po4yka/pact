// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.JournalCapacity

/** Local capacity after the core reserves room for decisions and revocations. */
public class VaultCapacity internal constructor(source: JournalCapacity) {
    public val events: UInt = source.events
    public val eventLimit: UInt = source.eventLimit
    public val reservedEvents: UInt = source.reservedEvents
    public val bytes: UInt = source.bytes
    public val byteLimit: UInt = source.byteLimit
    public val reservedBytes: UInt = source.reservedBytes
    public val removableBytes: UInt = source.removableBytes
    public val retentionDays: UInt = source.retentionDays
    public val nearLimit: Boolean = source.nearLimit
}
