// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.graphics.withSave
import dev.po4yka.pact.core.ffi.QrParts
import java.io.ByteArrayOutputStream

private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
internal const val PAPER_CODES = 6
private const val SIDE = 192f
private const val QUIET = 4
private const val LEFT_MARGIN = 40f
private const val PAGE_NUMBER_X = 495f
private const val TITLE_BASELINE = 38f
private const val LINE_HEIGHT = 18f
private const val CAPTION_X = 80f
private const val CAPTION_GAP = 10f

/** Use the first sequence only. Later fountain parts can repeat a fragment. */
internal fun paperDocument(
    title: String,
    steps: String,
    fingerprint: String,
    parts: QrParts,
    matrix: (String) -> QrMatrix,
): ByteArray {
    val total = parts.total
    require(total > 0)
    val pages = (total + PAPER_CODES - 1) / PAPER_CODES
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
    val pdf = PdfDocument()
    return try {
        for (number in 1..pages) {
            val page =
                pdf.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, number).create(),
                )
            val canvas = page.canvas
            try {
                canvas.drawText(title, LEFT_MARGIN, TITLE_BASELINE, label)
                canvas.drawText("$number / $pages", PAGE_NUMBER_X, TITLE_BASELINE, label)
                canvas.drawText(fingerprint, LEFT_MARGIN, TITLE_BASELINE + LINE_HEIGHT, label)
                canvas.drawText(steps, LEFT_MARGIN, TITLE_BASELINE + 2 * LINE_HEIGHT, label)
                canvas.drawPaperCodes(number, parts, matrix)
            } finally {
                pdf.finishPage(page)
            }
        }
        ByteArrayOutputStream().use { output ->
            pdf.writeTo(output)
            output.toByteArray()
        }
    } finally {
        pdf.close()
    }
}

internal fun Canvas.drawPaperCodes(number: Int, parts: QrParts, matrix: (String) -> QrMatrix) {
    val total = parts.total
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
    for (slot in 0 until PAPER_CODES) {
        val index = (number - 1) * PAPER_CODES + slot
        if (index >= total) break
        val x = 70f + (slot % 2) * 260f
        val y = 95f + (slot / 2) * 235f
        drawGrid(matrix(parts.next()), x, y)
        drawText("${index + 1} / $total", x + CAPTION_X, y + SIDE + CAPTION_GAP, label)
    }
}

private fun Canvas.drawGrid(qr: QrMatrix, x: Float, y: Float) {
    val scale = SIDE / (qr.size + 2 * QUIET)
    val ink = Paint()
    withSave {
        translate(x + QUIET * scale, y + QUIET * scale)
        scale(scale, scale)
        for (row in 0 until qr.size) {
            var column = 0
            while (column < qr.size) {
                if (!qr[column, row]) {
                    column++
                    continue
                }
                val start = column
                while (column < qr.size && qr[column, row]) column++
                drawRect(start.toFloat(), row.toFloat(), column.toFloat(), row + 1f, ink)
            }
        }
    }
}
