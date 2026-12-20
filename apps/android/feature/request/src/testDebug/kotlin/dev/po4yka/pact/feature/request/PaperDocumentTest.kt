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
            assertEquals(Color.WHITE, page.getPixel(70, 95))
            assertEquals(Color.BLACK, page.getPixel(155, 180))
            assertEquals(if (number == 1) Color.BLACK else Color.WHITE, page.getPixel(415, 180))
        }
        assertEquals((1..7).map { it.toString() }, seen)
    }
}
