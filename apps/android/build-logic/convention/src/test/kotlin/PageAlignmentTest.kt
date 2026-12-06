// SPDX-License-Identifier: MPL-2.0

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PageAlignmentTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun anElfFileWith16KbSegmentsHasNoDefect() {
        assertEquals(emptyList<String>(), PageAlignment.elfDefects(elf(16_384, 16_384)))
        assertEquals(emptyList<String>(), PageAlignment.elfDefects(elf(65_536)))
    }

    @Test
    fun anElfFileWithA4KbSegmentIsADefect() {
        val defects = PageAlignment.elfDefects(elf(16_384, 4_096))

        assertEquals(listOf("PT_LOAD segment 1 has the alignment 4096"), defects)
    }

    @Test
    fun anAlignmentThatIsNotAMultipleOf16KbIsADefect() {
        assertEquals(1, PageAlignment.elfDefects(elf(24_576)).size)
        assertEquals(1, PageAlignment.elfDefects(elf(0)).size)
    }

    @Test
    fun aFileThatTheCheckCannotParseIsADefect() {
        val notElf = ByteArray(128) { 0x41 }
        val thirtyTwoBit = elf(16_384).also { it[4] = 1 }
        val bigEndian = elf(16_384).also { it[5] = 2 }
        val noLoadSegment = elf(16_384, segmentType = 2)
        val truncated = elf(16_384).copyOf(70)

        for (file in
            listOf(ByteArray(0), notElf, thirtyTwoBit, bigEndian, noLoadSegment, truncated)) {
            assertTrue(PageAlignment.elfDefects(file).isNotEmpty())
        }
    }

    @Test
    fun anApkWithAlignedLibrariesForEachAbiHasNoDefect() {
        val apk =
            apk(
                listOf(
                    Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384)),
                    Entry("lib/x86_64/libpact_ffi.so", elf(16_384)),
                ),
            )

        assertEquals(
            emptyList<String>(),
            PageAlignment.apkDefects(apk, listOf("arm64-v8a", "x86_64"), rustLibrary),
        )
        assertEquals(2, PageAlignment.nativeLibraries(apk).size)
    }

    @Test
    fun aLibraryAtAnOffsetThatIsNotAMultipleOf16KbIsADefect() {
        val apk = apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384), aligned = false)))

        val defects = PageAlignment.apkDefects(apk, listOf("arm64-v8a"), rustLibrary)

        assertEquals(1, defects.size)
        assertTrue(defects.single().contains("starts at the file offset"))
    }

    @Test
    fun aCompressedLibraryIsADefect() {
        val apk = apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384), stored = false)))

        val defects = PageAlignment.apkDefects(apk, listOf("arm64-v8a"), rustLibrary)

        assertEquals(listOf("${apk.name}: lib/arm64-v8a/libpact_ffi.so is compressed"), defects)
    }

    @Test
    fun aLibraryWithA4KbSegmentInsideAnApkIsADefect() {
        val apk =
            apk(
                listOf(
                    Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384)),
                    Entry("lib/arm64-v8a/libjnidispatch.so", elf(4_096)),
                ),
            )

        val defects = PageAlignment.apkDefects(apk, listOf("arm64-v8a"), rustLibrary)

        assertEquals(1, defects.size)
        assertTrue(
            defects
                .single()
                .contains("libjnidispatch.so: PT_LOAD segment 0 has the alignment 4096"),
        )
    }

    @Test
    fun anApkWithADifferentLibraryOnlyDoesNotSatisfyTheRequirement() {
        val apk = apk(listOf(Entry("lib/arm64-v8a/libjnidispatch.so", elf(16_384))))

        val defects = PageAlignment.apkDefects(apk, listOf("arm64-v8a"), rustLibrary)

        assertEquals(listOf("${apk.name}: no libpact_ffi.so for the ABI arm64-v8a"), defects)
    }

    @Test
    fun aMissingAbiIsADefect() {
        val apk = apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384))))

        val defects = PageAlignment.apkDefects(apk, listOf("arm64-v8a", "x86_64"), rustLibrary)

        assertEquals(listOf("${apk.name}: no libpact_ffi.so for the ABI x86_64"), defects)
    }

    @Test
    fun anEntryThatIsNotANativeLibraryIsIgnored() {
        val apk =
            apk(
                listOf(
                    Entry("classes.dex", ByteArray(64)),
                    Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384)),
                    Entry("assets/lib/arm64-v8a/data.so.txt", ByteArray(8)),
                ),
            )

        assertEquals(
            listOf("lib/arm64-v8a/libpact_ffi.so"),
            PageAlignment.nativeLibraries(apk).map { it.name },
        )
    }

    @Test
    fun splitApksThatTogetherHaveEachAbiHaveNoDefect() {
        val apks =
            listOf(
                apk(listOf(Entry("classes.dex", ByteArray(64)))),
                apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384)))),
                apk(listOf(Entry("lib/x86_64/libpact_ffi.so", elf(16_384)))),
            )

        assertEquals(
            emptyList<String>(),
            PageAlignment.apkSetDefects(apks, listOf("arm64-v8a", "x86_64"), rustLibrary),
        )
    }

    @Test
    fun anAbiThatNoApkOfTheSetHasIsADefect() {
        val apks = listOf(apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384)))))

        val defects = PageAlignment.apkSetDefects(apks, listOf("arm64-v8a", "x86_64"), rustLibrary)

        assertEquals(listOf("the APK set has no libpact_ffi.so for the ABI x86_64"), defects)
    }

    @Test
    fun aDefectOfOneApkOfTheSetIsADefectOfTheSet() {
        val aligned = apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384))))
        val unaligned =
            apk(listOf(Entry("lib/x86_64/libpact_ffi.so", elf(16_384), aligned = false)))

        val defects =
            PageAlignment.apkSetDefects(
                listOf(aligned, unaligned),
                listOf("arm64-v8a", "x86_64"),
                rustLibrary,
            )

        assertEquals(1, defects.size)
        assertTrue(defects.single().startsWith("${unaligned.name}: lib/x86_64/libpact_ffi.so"))
    }

    @Test
    fun aFileOfTheSetThatIsNotAnApkIsRejected() {
        val apk = apk(listOf(Entry("lib/arm64-v8a/libpact_ffi.so", elf(16_384))))
        val file = temporaryFolder.newFile("toc.apk").apply { writeBytes(ByteArray(1_024)) }

        assertThrows(IllegalArgumentException::class.java) {
            PageAlignment.apkSetDefects(listOf(apk, file), listOf("arm64-v8a"), rustLibrary)
        }
    }

    @Test
    fun anEmptyApkSetIsADefect() {
        assertEquals(
            listOf("the APK set has no APK"),
            PageAlignment.apkSetDefects(emptyList(), listOf("arm64-v8a"), rustLibrary),
        )
    }

    @Test
    fun aFileThatIsNotAZipArchiveIsRejected() {
        val file = temporaryFolder.newFile("not-an.apk").apply { writeBytes(ByteArray(1_024)) }

        assertThrows(IllegalArgumentException::class.java) { PageAlignment.nativeLibraries(file) }
    }

    /**
     * Builds a minimal 64-bit little-endian ELF file with one program header for each alignment.
     */
    private fun elf(vararg alignments: Long, segmentType: Int = 1): ByteArray {
        val headerSize = 64
        val entrySize = 56
        val buffer =
            ByteBuffer.allocate(headerSize + entrySize * alignments.size)
                .order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(
            byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1),
        )
        buffer.putLong(0x20, headerSize.toLong())
        buffer.putShort(0x36, entrySize.toShort())
        buffer.putShort(0x38, alignments.size.toShort())
        alignments.forEachIndexed { index, alignment ->
            val entry = headerSize + entrySize * index
            buffer.putInt(entry, segmentType)
            buffer.putLong(entry + 0x30, alignment)
        }
        return buffer.array()
    }

    private class Entry(
        val name: String,
        val content: ByteArray,
        val stored: Boolean = true,
        val aligned: Boolean = true,
    )

    /**
     * Writes a ZIP archive. A stored entry gets padding so that its data starts at a 16 KB offset.
     */
    private fun apk(entries: List<Entry>): File {
        val file = temporaryFolder.newFile("test-${entries.hashCode()}.apk")
        var offset = 0L
        ZipOutputStream(file.outputStream()).use { zip ->
            for (entry in entries) {
                val zipEntry = ZipEntry(entry.name)
                val nameSize = entry.name.toByteArray(Charsets.UTF_8).size
                var extraSize = 0
                if (entry.stored) {
                    zipEntry.method = ZipEntry.STORED
                    zipEntry.size = entry.content.size.toLong()
                    zipEntry.compressedSize = entry.content.size.toLong()
                    zipEntry.crc = CRC32().apply { update(entry.content) }.value
                    val unpaddedDataOffset = offset + LOCAL_HEADER_SIZE + nameSize
                    val padding = Math.floorMod(-unpaddedDataOffset, REQUIRED_PAGE_SIZE).toInt()
                    extraSize =
                        if (padding >= EXTRA_HEADER_SIZE) padding
                        else padding + REQUIRED_PAGE_SIZE.toInt()
                    if (!entry.aligned) extraSize += 1
                    val extra = ByteBuffer.allocate(extraSize).order(ByteOrder.LITTLE_ENDIAN)
                    extra
                        .putShort(PADDING_EXTRA_FIELD_ID)
                        .putShort((extraSize - EXTRA_HEADER_SIZE).toShort())
                    zipEntry.extra = extra.array()
                } else {
                    zipEntry.method = ZipEntry.DEFLATED
                }
                zip.putNextEntry(zipEntry)
                zip.write(entry.content)
                zip.closeEntry()
                zip.flush()
                offset =
                    if (entry.stored)
                        offset + LOCAL_HEADER_SIZE + nameSize + extraSize + entry.content.size
                    else file.length()
            }
        }
        return file
    }

    private val rustLibrary = listOf("libpact_ffi.so")

    private companion object {
        const val LOCAL_HEADER_SIZE = 30
        const val EXTRA_HEADER_SIZE = 4
        const val PADDING_EXTRA_FIELD_ID: Short = 0x7A50
    }
}
