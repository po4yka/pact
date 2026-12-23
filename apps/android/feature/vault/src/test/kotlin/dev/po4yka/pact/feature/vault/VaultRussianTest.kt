// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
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
import dev.po4yka.pact.core.ffi.VaultStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultRussianTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h780dp")
    fun theRussianVaultShowsLocalizedNamesAndSavesOnlyTheOriginalValue() {
        val saves = mutableListOf<String>()
        compose.setContent {
            PactTheme {
                VaultContent(
                    VaultUiState(status = VaultStatus(4uL, "Personal", 2uL, null)),
                    null,
                    {},
                    {},
                ) {
                    VaultSettings(
                        it,
                        null,
                        null,
                        VaultActions({ label -> saves += label }, {}, {}, {}),
                    )
                }
            }
        }
        compose.onNodeWithText("Личное").assertIsDisplayed()
        compose.onNodeWithText("Заблокировать хранилище").assertIsDisplayed()
        compose.onNodeWithText("Версия ключа 2").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_overview_ru.png")
        compose.onNodeWithText("Имя хранилища").performClick()
        compose.onNodeWithText("Личное").assertIsSelected()
        compose.onNodeWithText("Работа").performClick()
        compose.onNodeWithText("Сохранить имя").performScrollTo().performClick()
        assertEquals(listOf("Work"), saves)
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h470dp")
    fun largeRussianTextLeavesTheLockAndDetailActionsReachable() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent {
            PactTheme {
                VaultContent(
                    VaultUiState(status = VaultStatus(4uL, "Family", 2uL, null)),
                    null,
                    {},
                    {},
                ) {
                    VaultSettings(it, null, null, VaultActions({}, {}, {}, {}))
                }
            }
        }
        compose.onNodeWithContentDescription("Заблокировать хранилище").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_overview_ru_large.png")
        compose
            .onNodeWithText("Ключ для входящих запросов")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Сменить ключ получателя").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Назад к хранилищу")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
