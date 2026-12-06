// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import com.sun.jna.Memory
import com.sun.jna.NativeLibrary

/**
 * One synchronous copy on the thread that entered the callback. The array has the length of the
 * item; Rust rejects any other length.
 */
internal interface SlotTransfer {
    fun read(id: ULong, destination: ByteArray)

    fun write(id: ULong, source: ByteArray)
}

/** JNA receives a pointer to owned memory. It never marshals a secret array. */
internal object NativeSlots : SlotTransfer {
    private val library by lazy { NativeLibrary.getInstance(SLOT_LIBRARY) }

    override fun read(id: ULong, destination: ByteArray) {
        withBuffer(destination) { buffer ->
            copy("pact_slot_read_v1", id, buffer)
            buffer.read(0, destination, 0, destination.size)
        }
    }

    override fun write(id: ULong, source: ByteArray) {
        withBuffer(source) { buffer ->
            buffer.write(0, source, 0, source.size)
            copy("pact_slot_write_v1", id, buffer)
        }
    }

    private fun copy(symbol: String, id: ULong, buffer: Memory) {
        val result =
            library
                .getFunction(symbol)
                .invokeInt(arrayOf(id.toLong(), buffer, buffer.size().toInt()))
        when (result) {
            0 -> Unit
            1 -> throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            else -> throw PactCoreException(PactErrorCategory.INTERNAL_FAILURE)
        }
    }

    private inline fun withBuffer(bytes: ByteArray, copy: (Memory) -> Unit) {
        require(bytes.isNotEmpty())
        Memory(bytes.size.toLong()).use { buffer ->
            try {
                copy(buffer)
            } finally {
                buffer.clear()
            }
        }
    }
}
