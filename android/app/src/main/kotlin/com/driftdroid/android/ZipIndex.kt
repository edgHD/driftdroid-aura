package com.driftdroid.android

import java.util.zip.CRC32
import java.util.zip.Inflater

/**
 * Reads a zip's own index (its central directory, which sits at the end of the file) from bytes
 * fetched in parts, so one file can be found and taken out of a remote archive without downloading
 * the rest. RetroRewindCatalog uses it to see whether a Retro Rewind update changes game code:
 * those update archives are often more than 100 MB, and the index is a few KB.
 *
 * Only plain zips are read. A zip64 archive, or anything unexpected, gives null, and the caller
 * reads the archive as it streams by instead.
 */
internal object ZipIndex {
    /** Where the central directory is: [size] bytes at [offset] from the start of the file. */
    data class Directory(val offset: Long, val size: Long, val entries: Int)

    /** One file in the directory. [localOffset] is where its local header starts in the zip. */
    data class Entry(
        val name: String,
        val method: Int,
        val crc: Long,
        val compressedSize: Long,
        val size: Long,
        val localOffset: Long,
    )

    /** The end record is 22 bytes plus a comment of up to 64 KB, so the last [TAIL_BYTES] always hold it. */
    const val TAIL_BYTES = 22L + 0xFFFF

    /** Size of a local file header before its name and extra field. */
    const val LOCAL_HEADER = 30

    private const val END_SIGNATURE = 0x06054b50L
    private const val ENTRY_SIGNATURE = 0x02014b50L
    private const val LOCAL_SIGNATURE = 0x04034b50L
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val ZIP64_MARK = 0xFFFFFFFFL

    /**
     * Finds the end record in [tail], the last bytes of a zip that start at [tailStart] in the
     * file, and says where the directory is. Null when there is none or the zip is a zip64 one.
     */
    fun locate(tail: ByteArray, tailStart: Long): Directory? {
        // Walk back from the last place a record fits; a match only counts when its comment runs
        // exactly to the end, so a comment that happens to hold the signature can't fool it.
        var at = tail.size - 22
        while (at >= 0) {
            if (u32(tail, at) == END_SIGNATURE && at + 22 + u16(tail, at + 20) == tail.size) {
                val entries = u16(tail, at + 10)
                val size = u32(tail, at + 12)
                val offset = u32(tail, at + 16)
                if (entries == 0xFFFF || size == ZIP64_MARK || offset == ZIP64_MARK) return null
                if (offset + size > tailStart + at) return null
                return Directory(offset, size, entries)
            }
            at--
        }
        return null
    }

    /** The files listed in a central directory. Null when it isn't one. */
    fun entries(directory: ByteArray): List<Entry>? {
        val found = ArrayList<Entry>()
        var at = 0
        while (at + 46 <= directory.size) {
            if (u32(directory, at) != ENTRY_SIGNATURE) return null
            val nameLength = u16(directory, at + 28)
            val next = at + 46 + nameLength + u16(directory, at + 30) + u16(directory, at + 32)
            if (next > directory.size) return null
            val compressed = u32(directory, at + 20)
            val size = u32(directory, at + 24)
            val local = u32(directory, at + 42)
            if (compressed == ZIP64_MARK || size == ZIP64_MARK || local == ZIP64_MARK) return null
            found.add(
                Entry(
                    name = String(directory, at + 46, nameLength, Charsets.UTF_8),
                    method = u16(directory, at + 10),
                    crc = u32(directory, at + 16),
                    compressedSize = compressed,
                    size = size,
                    localOffset = local,
                ),
            )
            at = next
        }
        return found
    }

    /** Where an entry's data starts in [local], which begins with its local header. Null when it
     * isn't one, or too little of it is there to tell. */
    fun dataStart(local: ByteArray): Int? {
        if (local.size < LOCAL_HEADER || u32(local, 0) != LOCAL_SIGNATURE) return null
        return LOCAL_HEADER + u16(local, 26) + u16(local, 28)
    }

    /**
     * Takes [entry]'s file out of [local] (its local header, then its data) and checks it against
     * the directory's size and CRC. Null when the data is cut short, uses a method other than
     * stored or deflate, or doesn't match.
     */
    fun extract(local: ByteArray, entry: Entry): ByteArray? {
        val start = dataStart(local) ?: return null
        if (start + entry.compressedSize > local.size || entry.size > Int.MAX_VALUE) return null
        val data =
            when (entry.method) {
                STORED -> local.copyOfRange(start, start + entry.compressedSize.toInt())
                DEFLATED -> inflate(local, start, entry.compressedSize.toInt(), entry.size.toInt()) ?: return null
                else -> return null
            }
        if (data.size.toLong() != entry.size) return null
        val crc = CRC32().apply { update(data) }.value
        return if (crc == entry.crc) data else null
    }

    private fun inflate(bytes: ByteArray, start: Int, length: Int, size: Int): ByteArray? {
        val inflater = Inflater(true)
        return try {
            // Raw deflate wants one byte past the end to be sure the stream is over.
            val input = ByteArray(length + 1)
            System.arraycopy(bytes, start, input, 0, length)
            inflater.setInput(input)
            val out = ByteArray(size)
            var done = 0
            while (done < size) {
                val n = inflater.inflate(out, done, size - done)
                if (n == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) break
                done += n
            }
            if (done == size) out else null
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, at: Int): Long = u16(b, at).toLong() or (u16(b, at + 2).toLong() shl 16)
}
