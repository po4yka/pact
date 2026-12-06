// SPDX-License-Identifier: MPL-2.0

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The page size that each native library MUST support (docs/ARCHITECTURE.md §14.11). */
const val REQUIRED_PAGE_SIZE: Long = 16_384

/** One native library entry of an APK. */
data class NativeLibraryEntry(
    val name: String,
    val isStored: Boolean,
    val dataOffset: Long,
    val storedSize: Long,
)

/**
 * Checks of the 16 KB page size support of native libraries.
 *
 * The checks fail closed: a file that the code cannot parse is a defect, not a pass.
 */
object PageAlignment {
    private const val ELF_MAGIC = 0x7F454C46
    private const val ELF_CLASS_64: Byte = 2
    private const val ELF_DATA_LITTLE_ENDIAN: Byte = 1
    private const val ELF64_HEADER_SIZE = 64
    private const val ELF64_PROGRAM_HEADER_SIZE = 56
    private const val PT_LOAD = 1

    private const val END_OF_CENTRAL_DIRECTORY_SIGNATURE = 0x06054b50
    private const val END_OF_CENTRAL_DIRECTORY_SIZE = 22
    private const val MAX_ZIP_COMMENT_SIZE = 65_535
    private const val CENTRAL_HEADER_SIGNATURE = 0x02014b50
    private const val CENTRAL_HEADER_SIZE = 46
    private const val LOCAL_HEADER_SIGNATURE = 0x04034b50
    private const val LOCAL_HEADER_SIZE = 30
    private const val COMPRESSION_STORED = 0

    private val nativeLibraryPath = Regex("lib/([^/]+)/[^/]+\\.so")

    /**
     * Returns the defects of one ELF file, or an empty list if each `PT_LOAD` segment has an
     * alignment that is a multiple of 16 KB.
     */
    fun elfDefects(elf: ByteArray): List<String> {
        if (elf.size < ELF64_HEADER_SIZE) return listOf("the file is shorter than an ELF header")
        val header = ByteBuffer.wrap(elf)
        if (header.order(ByteOrder.BIG_ENDIAN).getInt(0) != ELF_MAGIC) {
            return listOf("the file is not an ELF file")
        }
        if (elf[4] != ELF_CLASS_64) return listOf("the file is not a 64-bit ELF file")
        if (elf[5] != ELF_DATA_LITTLE_ENDIAN) return listOf("the file is not little-endian")

        header.order(ByteOrder.LITTLE_ENDIAN)
        val tableOffset = header.getLong(0x20)
        val entrySize = header.getShort(0x36).toInt() and 0xFFFF
        val entryCount = header.getShort(0x38).toInt() and 0xFFFF
        if (entrySize < ELF64_PROGRAM_HEADER_SIZE || entryCount == 0) {
            return listOf("the file has no program header table")
        }
        val tableEnd = tableOffset + entrySize.toLong() * entryCount
        if (tableOffset < ELF64_HEADER_SIZE || tableEnd > elf.size) {
            return listOf("the program header table is outside the file")
        }

        val defects = mutableListOf<String>()
        var loadSegments = 0
        for (index in 0 until entryCount) {
            val entry = (tableOffset + entrySize.toLong() * index).toInt()
            if (header.getInt(entry) != PT_LOAD) continue
            loadSegments += 1
            val alignment = header.getLong(entry + 0x30)
            if (alignment < REQUIRED_PAGE_SIZE || alignment % REQUIRED_PAGE_SIZE != 0L) {
                defects += "PT_LOAD segment $index has the alignment $alignment"
            }
        }
        if (loadSegments == 0) defects += "the file has no PT_LOAD segment"
        return defects
    }

    /** Returns the native library entries of an APK, read from its central directory. */
    fun nativeLibraries(apk: File): List<NativeLibraryEntry> =
        RandomAccessFile(apk, "r").use { file ->
            val (entryCount, directoryOffset) = centralDirectory(file)
            val entries = mutableListOf<NativeLibraryEntry>()
            var position = directoryOffset
            repeat(entryCount) {
                val header = file.readLittleEndian(position, CENTRAL_HEADER_SIZE)
                require(header.getInt(0) == CENTRAL_HEADER_SIGNATURE) {
                    "The central directory of ${apk.name} is damaged"
                }
                val compression = header.getShort(10).toInt() and 0xFFFF
                val storedSize = header.getInt(20).toLong() and 0xFFFFFFFFL
                val nameSize = header.getShort(28).toInt() and 0xFFFF
                val extraSize = header.getShort(30).toInt() and 0xFFFF
                val commentSize = header.getShort(32).toInt() and 0xFFFF
                val localOffset = header.getInt(42).toLong() and 0xFFFFFFFFL
                val nameBytes = ByteArray(nameSize)
                file.seek(position + CENTRAL_HEADER_SIZE)
                file.readFully(nameBytes)
                val name = String(nameBytes, Charsets.UTF_8)
                if (nativeLibraryPath.matches(name)) {
                    val local = file.readLittleEndian(localOffset, LOCAL_HEADER_SIZE)
                    require(local.getInt(0) == LOCAL_HEADER_SIGNATURE) {
                        "The local header of $name in ${apk.name} is damaged"
                    }
                    val localNameSize = local.getShort(26).toInt() and 0xFFFF
                    val localExtraSize = local.getShort(28).toInt() and 0xFFFF
                    entries +=
                        NativeLibraryEntry(
                            name = name,
                            isStored = compression == COMPRESSION_STORED,
                            dataOffset =
                                localOffset + LOCAL_HEADER_SIZE + localNameSize + localExtraSize,
                            storedSize = storedSize,
                        )
                }
                position += CENTRAL_HEADER_SIZE + nameSize + extraSize + commentSize
            }
            entries
        }

    /**
     * Returns the defects of the native libraries of an APK.
     *
     * Each library MUST be stored without compression at a file offset that is a multiple of 16 KB,
     * and it MUST pass [elfDefects]. Each ABI of [requiredAbis] MUST have each library of
     * [requiredLibraries], so a missing Rust library is a defect and not an empty pass.
     */
    fun apkDefects(
        apk: File,
        requiredAbis: List<String>,
        requiredLibraries: List<String>,
    ): List<String> {
        val libraries = nativeLibraries(apk)
        val defects = mutableListOf<String>()
        for (abi in requiredAbis) {
            for (library in requiredLibraries) {
                if (libraries.none { it.name == "lib/$abi/$library" }) {
                    defects += "${apk.name}: no $library for the ABI $abi"
                }
            }
        }
        RandomAccessFile(apk, "r").use { file ->
            for (library in libraries) {
                val prefix = "${apk.name}: ${library.name}"
                if (!library.isStored) {
                    defects += "$prefix is compressed"
                    continue
                }
                if (library.dataOffset % REQUIRED_PAGE_SIZE != 0L) {
                    defects += "$prefix starts at the file offset ${library.dataOffset}"
                }
                val elf = ByteArray(Math.toIntExact(library.storedSize))
                file.seek(library.dataOffset)
                file.readFully(elf)
                defects += elfDefects(elf).map { "$prefix: $it" }
            }
        }
        return defects
    }

    /**
     * Returns the defects of the APKs that bundletool makes from one App Bundle.
     *
     * Each APK MUST pass [apkDefects]. A split APK has the libraries of one ABI only, so the
     * requirement of each library of [requiredLibraries] for each ABI of [requiredAbis] applies to
     * all APKs together.
     */
    fun apkSetDefects(
        apks: List<File>,
        requiredAbis: List<String>,
        requiredLibraries: List<String>,
    ): List<String> {
        if (apks.isEmpty()) return listOf("the APK set has no APK")
        val defects = apks.flatMap { apkDefects(it, emptyList(), emptyList()) }.toMutableList()
        val names = apks.flatMap { apk -> nativeLibraries(apk).map { it.name } }.toSet()
        for (abi in requiredAbis) {
            for (library in requiredLibraries) {
                if ("lib/$abi/$library" !in names) {
                    defects += "the APK set has no $library for the ABI $abi"
                }
            }
        }
        return defects
    }

    private fun centralDirectory(file: RandomAccessFile): Pair<Int, Long> {
        val length = file.length()
        require(length >= END_OF_CENTRAL_DIRECTORY_SIZE) { "The file is not a ZIP archive" }
        val searchSize =
            minOf(length, (END_OF_CENTRAL_DIRECTORY_SIZE + MAX_ZIP_COMMENT_SIZE).toLong()).toInt()
        val tail = file.readLittleEndian(length - searchSize, searchSize)
        for (index in searchSize - END_OF_CENTRAL_DIRECTORY_SIZE downTo 0) {
            if (tail.getInt(index) == END_OF_CENTRAL_DIRECTORY_SIGNATURE) {
                val entryCount = tail.getShort(index + 10).toInt() and 0xFFFF
                val directoryOffset = tail.getInt(index + 16).toLong() and 0xFFFFFFFFL
                return entryCount to directoryOffset
            }
        }
        throw IllegalArgumentException("The file has no ZIP central directory")
    }

    private fun RandomAccessFile.readLittleEndian(offset: Long, size: Int): ByteBuffer {
        val bytes = ByteArray(size)
        seek(offset)
        readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }
}
