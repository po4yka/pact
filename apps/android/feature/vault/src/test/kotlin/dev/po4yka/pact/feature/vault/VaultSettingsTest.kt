// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultStatus
import dev.po4yka.pact.core.platform.AuthenticationSupport
import dev.po4yka.pact.core.platform.DeviceSupport
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theLockedVaultInLightAppearanceAgreesWithItsScreenshot() {
        checkLockedScreen(dark = false, file = "vault_locked_light.png")
    }

    @Test
    fun theLockedVaultInDarkAppearanceAgreesWithItsScreenshot() {
        checkLockedScreen(dark = true, file = "vault_locked_dark.png")
    }

    private val supported =
        DeviceSupport(AuthenticationSupport.DEVICE_CREDENTIAL, true, false, false, false)

    @Test
    fun entryNeverOffersCreationForAResumeAnErrorOrAnUncertainCommit() {
        val actions = mutableListOf<VaultEntry?>()
        val state = mutableStateOf(VaultUiState(entry = VaultEntry.CREATE))
        val support = mutableStateOf(supported)
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultContent(state.value, SupportCheck(support.value), { actions += it }, {}, {}) {}
            }
        }
        compose.onNodeWithText("Create vault").assertIsDisplayed()
        compose.onNodeWithText("Unlock vault").assertDoesNotExist()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_create.png")
        compose.onNodeWithText("Create vault").performClick()
        support.value = supported.copy(authentication = AuthenticationSupport.SET_LOCK)
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Check again").assertIsDisplayed()
        compose.onNodeWithText("Check again").performClick()
        support.value = supported
        state.value = VaultUiState(entry = VaultEntry.RESUME)
        compose.onNodeWithText("Continue setup").assertIsDisplayed()
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Continue setup").performClick()
        assertEquals(listOf(VaultEntry.CREATE, null, VaultEntry.RESUME), actions)
        state.value = VaultUiState(error = PactErrorCategory.STORAGE_FAILURE)
        compose.onNodeWithText("Check again").assertIsDisplayed()
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Unlock vault").assertDoesNotExist()
        state.value = VaultUiState(needsReconciliation = true, entry = VaultEntry.CREATE)
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("The change may be saved", substring = true).assertIsDisplayed()
    }

    @Test
    fun aStorageFailureOnlyOffersARepeatCheck() {
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultContent(
                    VaultUiState(error = PactErrorCategory.STORAGE_FAILURE),
                    SupportCheck(supported),
                    {},
                    {},
                    {},
                ) {}
            }
        }
        compose.onNodeWithText("Check again").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_failure.png")
    }

    private fun checkLockedScreen(dark: Boolean, file: String) {
        compose.setContent {
            PactTheme(darkTheme = dark) {
                VaultContent(
                    VaultUiState(entry = VaultEntry.UNLOCK),
                    SupportCheck(supported),
                    {},
                    {},
                    {},
                ) {}
            }
        }
        compose.onNodeWithText("Unlock vault").assertIsDisplayed()
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Check device support").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/$file")
    }

    @Test
    fun supportDetailsSeparateTheScreenLockFromSigningAndMarkBothAsSensitive() {
        val support =
            DeviceSupport(
                authentication = AuthenticationSupport.SET_LOCK,
                hardwareKeystore = true,
                strongBox = false,
                hardwareMlDsa = false,
                protectedConfirmation = false,
            )
        compose.setContent { PactTheme { DeviceSupportDetails(support) } }
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        for (text in
            listOf("Set a PIN", "requires KeyMint 5", "Protected Confirmation is unavailable")) {
            compose
                .onNode(hasText(text, substring = true) and sensitive, useUnmergedTree = true)
                .assertExists()
        }
    }

    @Test
    fun editingTheVaultNameOnlySavesAfterTheUserConfirms() {
        val status = VaultStatus(4uL, "Personal", 1uL, null)
        val saved = mutableListOf<String>()
        compose.setContent {
            PactTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VaultSettings(
                        status,
                        busy = false,
                        save = { saved += it },
                        rotate = {},
                        verify = {},
                        rotateRecipient = {},
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_name.png")
        compose.onNodeWithText("Encryption key generation 4").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save name").assertIsNotEnabled()
        compose.onNodeWithText("Work").performScrollTo().performClick()
        compose.onNodeWithText("Leaving the vault", substring = true).assertExists()
        assertEquals(emptyList<String>(), saved)
        compose.onNodeWithText("Save name").performScrollTo().performClick()
        assertEquals(listOf("Work"), saved)
    }

    /**
     * "Savings" is not one of the fixed names, so the screen shows the label as a text. A fixed
     * text, such as the label of an action, is not the data of the vault.
     */
    @Test
    fun theNodesWithTheDataOfTheVaultAreSensitiveData() {
        val status = VaultStatus(4uL, "Savings", 3uL, 2uL)
        compose.setContent {
            PactTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VaultSettings(
                        status,
                        busy = false,
                        save = {},
                        rotate = {},
                        verify = {},
                        rotateRecipient = {},
                    )
                }
            }
        }

        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        val selectable = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        for (text in
            listOf(
                "Encryption key generation 4",
                "Savings",
                "Recipient key generation 3",
                "At the last check, Pact retained recipient key generation 2.",
            )) {
            compose.onNode(hasText(text) and sensitive, useUnmergedTree = true).assertExists()
        }
        compose.onAllNodes(selectable and sensitive, useUnmergedTree = true).assertCountEquals(3)
        compose.onAllNodes(selectable and !sensitive, useUnmergedTree = true).assertCountEquals(0)
        compose.onNode(hasText("Save name") and !sensitive, useUnmergedTree = true).assertExists()
    }

    @Test
    fun recipientRotationNeedsConfirmationForThisVaultStatus() {
        val status = mutableStateOf(VaultStatus(4uL, "Personal", 1uL, null))
        var rotations = 0
        compose.setContent {
            PactTheme {
                VaultSettings(
                    status.value,
                    busy = false,
                    save = {},
                    rotate = {},
                    verify = {},
                    rotateRecipient = { rotations++ },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        val rotate = compose.onNodeWithText("Rotate recipient key")
        val confirm = compose.onNodeWithText("Confirm recipient key rotation")
        rotate.performScrollTo().performClick()
        compose.onNodeWithText("up to 24 hours", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_rotation.png")
        compose.onNodeWithText("Cancel").performClick()
        rotate.performScrollTo().performClick()
        compose.runOnIdle { status.value = VaultStatus(4uL, "Personal", 2uL, 1uL) }
        confirm.assertDoesNotExist()
        assertEquals(0, rotations)
        rotate.performScrollTo().performClick()
        confirm.performScrollTo().performClick()
        assertEquals(1, rotations)
    }
}
