// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.navigation3.runtime.NavKey
import dev.po4yka.pact.feature.about.AboutKey
import dev.po4yka.pact.feature.about.ContactsKey
import dev.po4yka.pact.feature.about.ProfileKey
import dev.po4yka.pact.feature.about.RequestsKey
import dev.po4yka.pact.feature.vault.VaultKey
import org.junit.Assert.assertEquals
import org.junit.Test

class PactNavDisplayTest {
    @Test
    fun practiceLocksOnceAndDoesNotRetainAProfileOnTheBackStack() {
        val stack = mutableListOf<NavKey>(VaultKey)
        var locks = 0
        for (key in
            listOf(ContactsKey, RequestsKey, AboutKey, ProfileKey("example"), RequestsKey)) {
            openDestination(stack, key) { locks++ }
        }
        assertEquals(listOf(VaultKey, RequestsKey), stack)
        assertEquals(1, locks)
    }

    @Test
    fun leavingVaultLocksItBeforeAboutAndProfilesReplaceEachOther() {
        val stack = mutableListOf<NavKey>(VaultKey)
        var locks = 0
        fun select(key: NavKey) =
            openDestination(stack, key) {
                assertEquals(VaultKey, stack.last())
                locks++
            }
        select(VaultKey)
        assertEquals(0, locks)
        select(AboutKey)
        select(AboutKey)
        select(ProfileKey("first"))
        select(ProfileKey("second"))
        assertEquals(listOf(VaultKey, AboutKey, ProfileKey("second")), stack)
        select(AboutKey)
        assertEquals(listOf(VaultKey, AboutKey), stack)
        select(ProfileKey("first"))
        select(VaultKey)
        assertEquals(listOf(VaultKey), stack)
        assertEquals(1, locks)
    }
}
