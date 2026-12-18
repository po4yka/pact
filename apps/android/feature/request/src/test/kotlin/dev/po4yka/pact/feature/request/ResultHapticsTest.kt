// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.Context
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A view that counts the system feedback patterns that the screen asks for. */
private class CountingView(context: Context) : View(context) {
    var patterns = 0

    override fun performHapticFeedback(feedbackConstant: Int): Boolean {
        patterns++
        return true
    }

    override fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
        patterns++
        return true
    }
}

/**
 * The vault preference for system feedback reaches the result (docs/DESIGN.md §2.5): when the user
 * turns feedback off, the result of an answer plays no pattern.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ResultHapticsTest {
    @get:Rule val compose = createComposeRule()

    private val scope = CoroutineScope(UnconfinedTestDispatcher() + Job())

    @After
    fun cancelScope() {
        scope.cancel()
    }

    private fun patternsAtTheResult(haptics: Boolean): Int {
        val model = InboxModel(FakeSession(), scope)
        model.refresh()
        model.sendContactCheck()
        model.paste(CapsuleText.encode(byteArrayOf(9, 8, 7)))
        assertTrue(model.route.value is RequestRoute.Result)
        val view = CountingView(ApplicationProvider.getApplicationContext())
        compose.setContent {
            CompositionLocalProvider(LocalView provides view) {
                Themed { RequestsHost(model, haptics = haptics) }
            }
        }
        compose.onNodeWithText("The keys were verified in person").assertIsDisplayed()
        return view.patterns
    }

    @Test
    fun theResultPlaysOnePatternWhenFeedbackIsOn() {
        assertEquals(1, patternsAtTheResult(haptics = true))
    }

    @Test
    fun theResultPlaysNoPatternWhenTheVaultTurnedFeedbackOff() {
        assertEquals(0, patternsAtTheResult(haptics = false))
    }
}
