// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun editingTheVaultNameOnlySavesAfterTheUserConfirms() {
        val status = VaultStatus(4uL, "Personal")
        val saved = mutableListOf<String>()
        compose.setContent {
            PactTheme {
                Column {
                    VaultSettings(
                        status,
                        busy = false,
                        save = { saved += it },
                        rotate = {},
                        verify = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Encryption key generation 4").assertIsDisplayed()
        compose.onNodeWithText("Save name").assertIsNotEnabled()
        compose.onNodeWithText("Work").performClick()
        assertEquals(emptyList<String>(), saved)
        compose.onNodeWithText("Save name").performClick()
        assertEquals(listOf("Work"), saved)
    }
}
