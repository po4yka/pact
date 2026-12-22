// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The vector file of the core, from the root of the repository. */
private const val VECTORS = "crates/pact-trial/vectors/$QR_VECTORS"

/**
 * The QR image of the pairing screen, read back with the ZXing decoder of the debug build. The
 * parts come from the core encoder, and a core test reads the same parts with the core decoder. So
 * the core, the QR grid, and the ZXing scanner agree on each text. `TrialQrDecoderDeviceTest` does
 * the same check for ML Kit on a device.
 */
class TrialQrScanTest {
    @Test
    fun eachPartOfTheCoreReadsBackFromItsQrImage() {
        val parts = jvmVectorParts()
        assertTrue(parts.size >= 2)
        for (part in parts) {
            assertEquals(listOf(part), scan(listOf(qrLumaFrame(part, padding = 0))))
        }
    }

    @Test
    fun theScannerReadsAFrameWithPaddedRows() {
        val part = jvmVectorParts().first()

        assertEquals(listOf(part), scan(listOf(qrLumaFrame(part, padding = ROW_PADDING))))
    }

    @Test
    fun theScannerGivesATextOnceForFramesInARow() {
        val (first, second) = jvmVectorParts()

        val texts =
            scan(
                listOf(
                    qrLumaFrame(first, padding = 0),
                    qrLumaFrame(first, padding = ROW_PADDING),
                    qrLumaFrame(second, padding = 0),
                ),
            )

        assertEquals(listOf(first, second), texts)
    }

    @Test
    fun theZxingDecoderReadsEachPartOfTheCore() {
        ZxingQrDecoder().use { decoder ->
            for (part in jvmVectorParts()) {
                assertEquals(part, decoder.decode(qrLumaFrame(part, padding = ROW_PADDING)))
            }
        }
    }

    @Test
    fun theZxingDecoderGivesNullForAFrameWithNoCode() {
        val blank = LumaFrame(ByteArray(64 * 64) { 0x7F }, 64, 64, 64)

        ZxingQrDecoder().use { assertEquals(null, it.decode(blank)) }
    }

    @Test
    fun theAnalyzerOpensTheDecoderOnceAtTheFirstFrame() {
        val part = jvmVectorParts().first()
        var opened = 0
        val analyzer = QrAnalyzer({ ZxingQrDecoder().also { opened++ } }) {}
        assertEquals(0, opened)

        repeat(2) { analyzer.analyze(FrameProxy(qrLumaFrame(part, padding = 0))) }

        assertEquals(1, opened)
    }

    @Test
    fun aClosedAnalyzerReadsNoFrame() {
        val part = jvmVectorParts().first()
        val texts = mutableListOf<String>()
        val analyzer = QrAnalyzer(::ZxingQrDecoder) { texts += it }
        val frame = FrameProxy(qrLumaFrame(part, padding = 0))

        analyzer.close()
        analyzer.analyze(frame)

        assertEquals(emptyList<String>(), texts)
        assertTrue(frame.closed)
    }

    @Test
    fun theAnalyzerReportsADecoderThatFailsAndThenReadsAgain() {
        var frames = 0
        val decoder =
            object : QrDecoder {
                override fun decode(frame: LumaFrame): String? {
                    if (frames++ == 0) {
                        throw QrDecoderUnavailable(IllegalStateException("No decoder"))
                    }
                    return null
                }
            }
        val readable = mutableListOf<Boolean>()
        val analyzer = QrAnalyzer({ decoder }, { readable += it }) {}
        val frame = LumaFrame(ByteArray(16), 4, 4, 4)

        repeat(2) { analyzer.analyze(FrameProxy(frame)) }

        assertEquals(listOf(false, true), readable)
    }

    private fun scan(frames: List<LumaFrame>): List<String> {
        val texts = mutableListOf<String>()
        val analyzer = QrAnalyzer(::ZxingQrDecoder) { texts += it }
        val proxies = frames.map(::FrameProxy)
        proxies.forEach(analyzer::analyze)
        assertTrue(proxies.all { it.closed })
        return texts
    }

    private fun jvmVectorParts(): List<String> {
        val start = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        val file =
            generateSequence(start) { it.parentFile }
                .map { File(it, VECTORS) }
                .firstOrNull { it.isFile } ?: error("$VECTORS is not in a parent of $start.")
        return vectorParts(file.readText())
    }
}
