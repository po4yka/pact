// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ru-rRU-w390dp-h920dp-mdpi")
class ComparisonRenderingTest {
    @Test
    fun theComparisonUsesTheRussianInstructionsAndTheCompleteCode() {
        val app: Application = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        Robolectric.buildActivity(ExchangeActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            assertTrue(activity.getString(R.string.first_code).startsWith("Сверка 1"))
            val code = List(16) { "0abcde" + it.toString(16).padStart(2, '0') }.joinToString(" ")
            val first = ScreenState(Stage.FIRST_MATCH, details = code)
            val second = ScreenState(Stage.SECOND_MATCH, details = code.reversed())
            val screen = mutableStateOf(first)
            val content = ComposeView(activity)
            content.setContent {
                PactTheme(darkTheme = false) {
                    ExchangeScreen(
                        screen.value,
                        signingSupported = true,
                        proofSupported = false,
                        perform = { _, _ -> error("Reading a code cannot confirm it") },
                        stop = {},
                        showCurrentCode = {},
                    )
                }
            }
            activity.setContentView(content)
            content.createComposition()
            fun render(state: ScreenState, name: String): Bitmap {
                screen.value = state
                shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
                val width = 390
                val height = 920
                content.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                )
                content.layout(0, 0, width, height)
                val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                content.draw(Canvas(image))
                val output = File("build/reports/exchange/$name-ru.png")
                output.parentFile?.mkdirs()
                output.outputStream().use {
                    assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                return image
            }

            val wasPaused = ShadowChoreographer.isPaused()
            ShadowChoreographer.setPaused(true)
            try {
                val comparison = render(first, "comparison")
                val working = render(first.copy(busy = true), "working")
                assertFalse(comparison.sameAs(working))
                val transfer = render(ScreenState(Stage.INTRODUCTION), "transfer")
                val missing =
                    render(ScreenState(Stage.INTRODUCTION, message = R.string.no_input), "missing")
                assertFalse(transfer.sameAs(missing))
                val nextCode = render(second, "second")
                assertFalse(comparison.sameAs(nextCode))
                val paused = render(second.copy(message = R.string.no_input), "paused")
                val other = render(first.copy(message = R.string.no_input), "paused-other")
                assertTrue(paused.sameAs(other))
            } finally {
                ShadowChoreographer.setPaused(wasPaused)
            }
        }
    }
}
