// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.QrParts
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

private const val QUIET_ZONE_X = 70
private const val QUIET_ZONE_Y = 95
private const val FIRST_CODE_X = 155
private const val SECOND_CODE_X = 415
private const val FIRST_ROW_Y = 180

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaperDocumentTest {
    @Test
    fun theSecondPageEndsWithTheLastOriginalFragment() {
        val parts =
            object : QrParts {
                override val total = 7
                var index = 0

                override fun next() = (++index).toString()

                override fun close() = Unit
            }
        val seen = mutableListOf<String>()
        val page = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        for (number in 1..2) {
            canvas.drawColor(Color.WHITE)
            canvas.drawPaperCodes(number, parts) { text ->
                seen.add(text)
                QrMatrix(2, booleanArrayOf(true, false, true, true))
            }
            assertEquals(Color.WHITE, page.getPixel(QUIET_ZONE_X, QUIET_ZONE_Y))
            assertEquals(Color.BLACK, page.getPixel(FIRST_CODE_X, FIRST_ROW_Y))
            assertEquals(
                if (number == 1) Color.BLACK else Color.WHITE,
                page.getPixel(SECOND_CODE_X, FIRST_ROW_Y),
            )
        }
        assertEquals((1..parts.total).map { it.toString() }, seen)
    }
}
