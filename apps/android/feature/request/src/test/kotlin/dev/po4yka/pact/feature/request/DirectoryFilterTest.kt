// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryFilterTest {
    @Test
    fun filteringNeverShowsAHiddenContactOrChangesTheRequestRecipient() {
        val first = SavedContact(byteArrayOf(1), "One", "ABCD")
        val second = SavedContact(byteArrayOf(2), "Two", "EF01")
        val book = ContactBook(persistentListOf(first, second), first, true)
        val filter = DirectoryFilter()
        assertEquals(first, filter.detail(book))
        filter.focused = second
        assertEquals(second, filter.detail(book))
        filter.query = "One"
        assertEquals(first, filter.detail(book))
        filter.query = "No match"
        assertEquals(null, filter.detail(book))
        filter.reset()
        assertEquals(second, filter.detail(book))
        assertEquals(first, book.selected)
    }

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
    fun aRemoteContactAfterItsWaitIsNotLimitedToContactChecks() {
        val opened =
            SavedContact(
                byteArrayOf(1),
                "Phone",
                "A",
                remote = "Signal",
                requestKinds = setOf(RequestKind.ContactCheck, RequestKind.ClaimConfirmation),
            )
        val filter = DirectoryFilter()
        filter.access = ContactAccess.Checks
        assertTrue(filter.matching(listOf(opened)).isEmpty())
        filter.access = ContactAccess.Ordinary
        assertEquals(listOf(opened), filter.matching(listOf(opened)))
    }

    @Test
    fun aKeyChangePausesBothLocalAndRemoteContactsUntilRecovery() {
        val local = SavedContact(byteArrayOf(1), "Phone", "A", rotationPending = true)
        val remote =
            SavedContact(byteArrayOf(2), "Phone", "B", remote = "Signal", rotationPending = true)
        val devices = listOf(local, remote)
        val filter = DirectoryFilter()
        filter.access = ContactAccess.Ordinary
        assertTrue(filter.matching(devices).isEmpty())
        filter.access = ContactAccess.Checks
        assertTrue(filter.matching(devices).isEmpty())
        filter.access = ContactAccess.Paused
        assertEquals(devices, filter.matching(devices))
    }

    @Test
    fun aLateHistoryReadCannotShowTheContactAfterLock() = runTest {
        val directory = Directory()
        val release = CompletableDeferred<Unit>()
        var delayHistory = false
        val session =
            object : PersistentRequests by directory {
                override suspend fun snapshot(requested: SavedContact?) = composed(requested)

                override suspend fun history() =
                    withContext(NonCancellable) {
                        if (delayHistory) release.await()
                        directory.history()
                    }
            }
        val model = InboxModel(session, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        delayHistory = true
        model.journal(directory.first)
        runCurrent()
        model.lock()
        release.complete(Unit)
        runCurrent()
        assertEquals(RequestRoute.Inbox, model.route.value)
        assertEquals(null, model.book.value)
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
