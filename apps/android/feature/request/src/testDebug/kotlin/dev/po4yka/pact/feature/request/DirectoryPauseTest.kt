// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.DeviceGeneration
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RecoveryJournal
import dev.po4yka.pact.core.ffi.RecoveryTask
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.TrustHistory
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The rows of the directory that end a pause or continue an exchange. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class DirectoryPauseTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private var keyReads = 0
    private val engine =
        object :
            PersistentRequests by Directory(),
            DeviceEnrollment by unexpected<DeviceEnrollment>(),
            RecoveryJournal by unexpected<RecoveryJournal>() {
            override suspend fun contacts() =
                persistentListOf(
                    SavedContact(byteArrayOf(1), "Phone", "A", access = ContactAccess.Paused),
                    SavedContact(byteArrayOf(2), "Phone", "B", rotationPending = true),
                )

            override suspend fun trustHistory(): List<TrustHistory> = emptyList()

            override suspend fun deviceRotation(): DeviceGeneration {
                keyReads++
                throw RequestException(RequestFailure.Cancelled)
            }

            override suspend fun recoveryTasks(
                contacts: ImmutableList<SavedContact>,
            ): ImmutableList<RecoveryTask> = persistentListOf()
        }
    private lateinit var model: InboxModel

    private fun show() {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            Themed {
                RequestsHost(
                    model,
                    directory = true,
                    transfers = transferSlots(model, null, {}, platform, TransferHaptics(true) {}),
                )
            }
        }
        compose.runOnIdle { model.unlock() }
    }

    private fun scrollTo(row: SemanticsMatcher) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(row)
    }

    @Test
    fun eachPauseLeadsToItsOwnTask() {
        show()
        val trust = hasContentDescription("Trust history and permissions · Phone · A")
        val key = hasContentDescription("Resume key change · Phone · B")
        scrollTo(key)
        compose
            .onNode(hasContentDescription("Trust history and permissions · Phone · B"))
            .assertDoesNotExist()
        compose.onNode(key).performClick()
        compose.runOnIdle { assertEquals(1, keyReads) }
        scrollTo(trust)
        compose.onNode(hasContentDescription("Resume key change · Phone · A")).assertDoesNotExist()
        compose.onNode(trust).performClick()
        val title = hasAnyAncestor(isDialog()) and hasText("Trust history and permissions")
        compose.onNode(title).assertIsDisplayed()
        compose.runOnIdle { model.lock() }
        compose.onNode(title).assertDoesNotExist()
    }

    @Test
    fun theFirstCardContinuesAnExchangeAndClosesAtALock() {
        show()
        compose.onNodeWithText("Continue exchange").assertIsDisplayed().performClick()
        compose.onNodeWithText("No operations to resume.").assertIsDisplayed()
        compose.runOnIdle { model.lock() }
        compose.onNodeWithText("No operations to resume.").assertDoesNotExist()
    }
}
