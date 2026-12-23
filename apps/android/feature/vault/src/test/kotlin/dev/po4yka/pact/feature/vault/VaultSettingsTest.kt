// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.Manifest
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultStatus
import dev.po4yka.pact.core.platform.AuthenticationSupport
import dev.po4yka.pact.core.platform.DeviceSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private val supported =
    DeviceSupport(AuthenticationSupport.DEVICE_CREDENTIAL, true, false, false, false)

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultAccessTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aReturnToVaultDoesNotReplayEntryOrLeavePrivateTextDuringLock() {
        val entrance = DiscEntrance()
        val actions = VaultActions({}, {}, {}, {})
        val visible = mutableStateOf(true)
        val state = mutableStateOf(VaultUiState(entry = VaultEntry.UNLOCK))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme(darkTheme = false) {
                if (visible.value) {
                    val compression = rememberVaultCompression(state.value.operation)
                    VaultContent(
                        state.value,
                        SupportCheck(supported),
                        {},
                        {},
                        entrance = entrance,
                        compression = compression,
                    ) {
                        VaultSettings(it, null, null, actions, compression = compression)
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(480)
        val ready = discColumn()
        compose.runOnIdle { visible.value = false }
        compose.mainClock.advanceTimeBy(32)
        compose.runOnIdle { visible.value = true }
        compose.mainClock.advanceTimeBy(48)
        assertEquals(ready, discColumn())
        compose.runOnIdle { state.value = VaultUiState(operation = VaultOperation.UNLOCK) }
        compose.mainClock.advanceTimeBy(96)
        compose.runOnIdle {
            state.value = VaultUiState(status = VaultStatus(4uL, "Hidden label", 1uL, null))
        }
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithText("Hidden label").assertIsDisplayed()
        compose.runOnIdle {
            state.value = VaultUiState(entry = VaultEntry.UNLOCK)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Hidden label", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Unlock vault").assertIsDisplayed()
        compose.mainClock.autoAdvance = true
    }

    private fun discColumn(): List<Int> {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        return (0 until pixels.height).map { pixels[pixels.width / 2 - 18, it].toArgb() }
    }

    @Test
    fun theLockedVaultInLightAppearanceAgreesWithItsScreenshot() {
        checkLockedScreen(dark = false, file = "vault_locked_light.png")
    }

    @Test
    fun theLockedVaultInDarkAppearanceAgreesWithItsScreenshot() {
        checkLockedScreen(dark = true, file = "vault_locked_dark.png")
    }

    @Test
    fun entryNeverOffersCreationForAResumeAnErrorOrAnUncertainCommit() {
        val actions = mutableListOf<VaultEntry?>()
        val state = mutableStateOf(VaultUiState(entry = VaultEntry.CREATE))
        val support = mutableStateOf(supported)
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultContent(state.value, SupportCheck(support.value), { actions += it }, {}) {}
            }
        }
        compose.onNodeWithText("Create vault").assertIsDisplayed()
        compose.onNodeWithText("Unlock vault").assertDoesNotExist()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_create.png")
        compose.onNodeWithText("Create vault").performSemanticsAction(SemanticsActions.OnClick)
        support.value = supported.copy(authentication = AuthenticationSupport.SET_LOCK)
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Set a screen lock").assertIsDisplayed()
        compose.onNodeWithText("Check again").assertDoesNotExist()
        compose.onNodeWithText("Set a PIN", substring = true).assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_set_lock.png")
        compose
            .onNodeWithText("Open security settings")
            .performSemanticsAction(SemanticsActions.OnClick)
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Settings.ACTION_SECURITY_SETTINGS, started.action)
        support.value = supported
        state.value = VaultUiState(entry = VaultEntry.RESUME)
        compose.onNodeWithText("Continue setup").assertIsDisplayed()
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_resume.png")
        compose.onNodeWithText("Continue setup").performClick()
        assertEquals(listOf(VaultEntry.CREATE, VaultEntry.RESUME), actions)
        state.value = VaultUiState(error = PactErrorCategory.STORAGE_FAILURE)
        compose.onNodeWithText("Check again").assertIsDisplayed()
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Unlock vault").assertDoesNotExist()
        compose.onRoot().assertAccessible()
        state.value = VaultUiState(needsReconciliation = true, entry = VaultEntry.CREATE)
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("The change may be saved", substring = true).assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    fun cancellationOffersAReadOnlyRetryAndNeverClaimsAnOutage() {
        val state = mutableStateOf(VaultUiState(operation = VaultOperation.UNLOCK))
        val requests = mutableListOf<VaultEntry?>()
        compose.setContent {
            PactTheme {
                VaultContent(state.value, SupportCheck(supported), { requests += it }, {}) {}
            }
        }
        compose.onNodeWithText("Unlocking vault…").assertIsDisplayed()
        compose.runOnIdle { state.value = VaultUiState(error = PactErrorCategory.CANCELLED) }
        compose.onNodeWithText("Sign-in canceled").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_canceled.png")
        compose.onNodeWithText("Vault unavailable").assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf<VaultEntry?>(null), requests)
        state.value = state.value.copy(cancelledWhileOpen = true)
        compose.onNodeWithText("Action canceled").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        state.value = state.value.copy(needsReconciliation = true)
        compose.onNodeWithText("Check the last change").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Check again").performScrollTo().performClick()
        assertEquals(listOf<VaultEntry?>(null, null), requests)
    }

    @Test
    fun aStorageFailureOnlyOffersARepeatCheck() {
        val state = mutableStateOf(VaultUiState(operation = VaultOperation.CHECK))
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultContent(state.value, SupportCheck(supported), {}, {}) {}
            }
        }
        compose.onNodeWithText("Checking vault…").assertIsDisplayed()
        compose.runOnIdle { state.value = VaultUiState(error = PactErrorCategory.STORAGE_FAILURE) }
        compose.onNodeWithText("Check again").assertIsDisplayed()
        compose.onRoot().assertAccessible()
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
                ) {}
            }
        }
        compose.onNodeWithText("Unlock vault").assertIsDisplayed()
        compose.onNodeWithText("Create vault").assertDoesNotExist()
        compose.onNodeWithText("Show device details").assertIsDisplayed()
        compose.onNodeWithText("Vault").assertIsDisplayed()
        compose.onNodeWithText("Lock vault").assertDoesNotExist()
        compose.onNodeWithContentDescription("Lock vault").assertDoesNotExist()
        compose.onRoot().assertAccessible()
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
            listOf(
                "Set a PIN",
                "does not support the signing keys",
                "cannot show a confirmation",
            )) {
            compose
                .onNode(hasText(text, substring = true) and sensitive, useUnmergedTree = true)
                .assertExists()
        }
    }

    @Test
    fun unlockingHasOneLabeledProgressIndicatorAndALockAction() {
        compose.setContent {
            PactTheme {
                VaultContent(
                    VaultUiState(operation = VaultOperation.UNLOCK),
                    SupportCheck(supported),
                    {},
                    {},
                ) {}
            }
        }
        compose.onNodeWithText("Vault locked").assertIsDisplayed()
        compose.onNodeWithText("Unlocking vault…").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Lock vault").assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    fun deviceDetailsOpenAndCloseWithoutStartingAnOperation() {
        compose.setContent {
            PactTheme {
                VaultContent(
                    VaultUiState(entry = VaultEntry.UNLOCK),
                    SupportCheck(supported),
                    { error("Unexpected access") },
                    {},
                ) {}
            }
        }
        val details = compose.onNodeWithText("does not support the signing keys", substring = true)
        details.assertDoesNotExist()
        compose
            .onNodeWithText("Show device details")
            .performSemanticsAction(SemanticsActions.OnClick)
        details.performScrollTo().assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_details.png")
        compose.onNodeWithText("Hide device details").performScrollTo().performClick()
        details.assertDoesNotExist()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "xxhdpi")
    fun editingTheVaultNameOnlySavesAfterTheUserConfirms() {
        val status = VaultStatus(4uL, "Personal", 1uL, null)
        val saved = mutableListOf<String>()
        val state = mutableStateOf(VaultUiState(entry = VaultEntry.UNLOCK))
        compose.setContent {
            PactTheme {
                VaultContent(state.value, SupportCheck(supported), {}, {}) { current ->
                    VaultSettings(
                        current,
                        operation = null,
                        completed = null,
                        actions = VaultActions({ saved += it }, {}, {}, {}),
                    )
                }
            }
        }
        compose.onNodeWithText("Unlock vault").assertIsDisplayed()
        compose.onNodeWithText("Personal").assertDoesNotExist()
        compose.runOnIdle { state.value = VaultUiState(status = status) }
        compose.onNodeWithText("Key version 4").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_overview.png")
        open("Vault name")
        compose.onRoot().assertAccessible(exemptDisabledText = true)
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_name.png")
        compose.onNodeWithText("Save name").assertIsNotEnabled()
        compose.onNodeWithText("Work").performScrollTo().performClick()
        compose.onNodeWithText("Leaving the vault", substring = true).assertExists()
        compose.onRoot().assertAccessible()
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
        shadowOf(RuntimeEnvironment.getApplication())
            .grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        var rotations = 0
        compose.setContent {
            PactTheme {
                VaultSettings(status, null, null, VaultActions({}, { rotations++ }, {}, {}))
            }
        }
        val sensitive = SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true)
        fun assertSensitive(text: String) {
            compose.onNode(hasText(text) and sensitive, useUnmergedTree = true).assertExists()
        }
        assertSensitive("Savings")
        assertSensitive("Key version 4")
        assertSensitive("Key version 3")
        open("Stored data")
        assertSensitive("Encryption key version 4")
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Rotate encryption key").performScrollTo().performClick()
        assertEquals(0, rotations)
        compose.onNodeWithText("Rotate key").performClick()
        assertEquals(1, rotations)
        goBack()
        open("Key for incoming requests")
        assertSensitive("Recipient key version 3")
        assertSensitive("At the last check, Pact retained recipient key version 2.")
        compose.onRoot().assertAccessible()
        goBack()
        open("Vault name")
        assertSensitive("Savings")
        val selectable = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        compose.onAllNodes(selectable and sensitive, useUnmergedTree = true).assertCountEquals(3)
        compose.onAllNodes(selectable and !sensitive, useUnmergedTree = true).assertCountEquals(0)
        compose.onNode(hasText("Save name") and !sensitive, useUnmergedTree = true).assertExists()
    }

    private fun open(label: String) {
        compose
            .onNodeWithText(label)
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun goBack() {
        compose.onNodeWithContentDescription("Back to vault").performClick()
    }

    @Test
    fun recipientRotationNeedsConfirmationForThisVaultStatus() =
        reviewRotation(1f, "vault_rotation")

    @Test
    fun largeTextKeepsTheStartOfTheWarningVisible() =
        reviewRotation(2f, "vault_rotation_large_text")

    private fun reviewRotation(scale: Float, file: String) {
        shadowOf(RuntimeEnvironment.getApplication())
            .grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val status = mutableStateOf(VaultStatus(4uL, "Personal", 1uL, null))
        var rotations = 0
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            PactTheme {
                VaultContent(VaultUiState(status = status.value), null, {}, {}) { snapshot ->
                    VaultSettings(snapshot, null, null, VaultActions({}, {}, {}, { rotations++ }))
                }
            }
        }
        open("Key for incoming requests")
        val rotate = compose.onNodeWithText("Rotate recipient key")
        compose.onRoot().assertAccessible()
        val confirm = compose.onNodeWithText("Confirm recipient key rotation")
        rotate.performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("up to 24 hours", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Rotate recipient key?").assertIsDisplayed()
        if (scale == 2f) confirm.assertIsNotDisplayed()
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        val window = checkNotNull(dialog.window)
        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        assertTrue(window.decorView.isAccessibilityDataSensitive)
        assertTrue(window.decorView.filterTouchesWhenObscured)
        compose.onNode(isDialog()).assertAccessible()
        compose.onNode(isDialog()).captureRoboImage("src/test/screenshots/$file.png")
        compose.runOnIdle { dialog.onBackPressedDispatcher.onBackPressed() }
        confirm.assertDoesNotExist()
        rotate.assertIsDisplayed().performClick()
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        rotate.assertIsDisplayed()
        rotate.performScrollTo().performClick()
        compose.runOnIdle { status.value = VaultStatus(4uL, "Personal", 2uL, 1uL) }
        confirm.assertDoesNotExist()
        assertEquals(0, rotations)
        rotate.performScrollTo().performClick()
        confirm.performScrollTo().performClick()
        assertEquals(1, rotations)
    }

    @Test
    @Config(qualifiers = "xxhdpi")
    fun refreshingKeysPreservesAnEditUntilTheVaultLocks() {
        val status = mutableStateOf<VaultStatus?>(VaultStatus(4uL, "Personal", 1uL, null))
        compose.setContent {
            PactTheme {
                VaultContent(
                    VaultUiState(status = status.value),
                    SupportCheck(supported),
                    {},
                    { status.value = null },
                ) { current ->
                    VaultSettings(current, null, null, VaultActions({}, {}, {}, {}))
                }
            }
        }
        open("Vault name")
        val work = compose.onNodeWithText("Work")
        val save = compose.onNodeWithText("Save name")
        work.performScrollTo().performClick()
        goBack()
        compose.onNodeWithText("Unsaved name").assertExists()
        open("Vault name")
        for (updated in
            listOf(
                VaultStatus(4uL, "Personal", 1uL, null),
                VaultStatus(5uL, "Personal", 1uL, null),
                VaultStatus(5uL, "Personal", 2uL, 1uL),
            )) {
            compose.runOnIdle { status.value = updated }
            work.assertIsSelected()
            save.assertIsEnabled()
        }
        compose.runOnIdle { status.value = VaultStatus(5uL, "Family", 2uL, 1uL) }
        compose.onNodeWithText("The saved name changed", substring = true).assertExists()
        compose.onRoot().assertAccessible(exemptDisabledText = true)
        save.assertIsNotEnabled()
        compose.onNodeWithText("Use saved name").performScrollTo().performClick()
        compose.onNodeWithText("Family").assertIsSelected()
        save.assertIsNotEnabled()
        work.performScrollTo().performClick()
        save.assertIsEnabled()
        compose.onNodeWithText("Lock vault").assertIsDisplayed().performClick()
        work.assertDoesNotExist()
        compose.runOnIdle { status.value = VaultStatus(5uL, "Personal", 2uL, 1uL) }
        open("Vault name")
        compose.onNodeWithText("Personal").assertIsSelected()
        save.assertIsNotEnabled()
    }
}
