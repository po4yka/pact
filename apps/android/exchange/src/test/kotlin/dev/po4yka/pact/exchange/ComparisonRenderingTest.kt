// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
            val content = ComposeView(activity)
            content.setContent {
                PactTheme(darkTheme = false) {
                    ExchangeScreen(
                        ScreenState(Stage.FIRST_MATCH, details = code),
                        signingSupported = true,
                        proofSupported = false,
                        perform = { _, _ -> error("Reading a code cannot confirm it") },
                        stop = {},
                    )
                }
            }
            activity.setContentView(content)
            content.createComposition()
            shadowOf(Looper.getMainLooper()).idle()
            val width = 390
            val height = 920
            content.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            content.layout(0, 0, width, height)
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            content.draw(Canvas(image))
            val output = File("build/reports/exchange/comparison-ru.png")
            output.parentFile?.mkdirs()
            output.outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
    }
}
