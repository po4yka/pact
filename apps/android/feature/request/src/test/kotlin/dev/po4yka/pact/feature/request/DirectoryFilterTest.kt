// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryFilterTest {
    @Test
    fun aliasUsesUtf8BytesAndCanBeClearedAfterARejection() {
        val editor = AliasEditor("Дача")
        editor.edit("Я".repeat(32))
        assertTrue(!editor.invalid)
        editor.edit("Я".repeat(33))
        assertTrue(editor.invalid)
        editor.rejected = true
        editor.edit("  ")
        assertEquals(null, editor.alias)
        assertTrue(!editor.invalid)
    }

    @Test
    fun filterCombinesLocalAliasOrFingerprintWithEffectiveAccess() {
        val first = SavedContact(byteArrayOf(1), "Phone", "ABCD", localAlias = "Дача")
        val remote = SavedContact(byteArrayOf(2), "Phone", "EF01", remote = "Signal")
        val paused =
            SavedContact(
                byteArrayOf(3),
                "Phone",
                "EF02",
                remote = "Signal",
                access = ContactAccess.Paused,
            )
        val devices = listOf(first, remote, paused)
        val filter = DirectoryFilter()
        filter.query = " даЧА "
        assertEquals(listOf(first), filter.matching(devices))
        filter.query = "eF 0"
        assertEquals(listOf(remote, paused), filter.matching(devices))
        filter.access = ContactAccess.Checks
        assertEquals(listOf(remote), filter.matching(devices))
        filter.query = "phone"
        filter.access = ContactAccess.Paused
        assertEquals(listOf(paused), filter.matching(devices))
        filter.reset()
        assertEquals(devices, filter.matching(devices))
    }

    @Test
    fun aLateAliasChangeCannotUseAnotherDirectoryOrReopenAfterLock() = runTest {
        val directory = Directory()
        val model = InboxModel(directory, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        val original = checkNotNull(model.book.value)
        model.saveAlias(original, directory.first, "Work", {}) { error("unexpected rejection") }
        runCurrent()
        val current = checkNotNull(model.book.value)
        assertEquals("Work", current.devices.first().localAlias)
        assertEquals("Phone", current.devices.first().name)
        model.saveAlias(original, directory.first, "Wrong", {}) { error("stale") }
        model.lock()
        model.saveAlias(current, current.devices.first(), "Wrong", {}) { error("locked") }
        runCurrent()
        assertTrue(model.book.value == null)
        assertEquals("Work", directory.contacts().first().localAlias)
    }
}
