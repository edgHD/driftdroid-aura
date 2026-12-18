package com.driftdroid.android.mii.render

import java.io.File

/**
 * The Wii's library of Mii parts, RFL_Res.dat: every face shape, hairstyle, nose and glasses frame
 * as a small 3D model, and every eye, eyebrow, mouth, mustache and mole as a texture.
 *
 * It belongs to Nintendo and never ships with the app. It is read from the player's own copy of
 * the game: the disc carries it inside files/contents/RFLRes01.arc, and the emulated Wii copies it
 * to shared2/menu/FaceLib the first time the game asks for it.
 *
 * Layout (big-endian), as RVLFaceLib reads it in the ogws decompilation
 * (github.com/kiwi515/ogws, RFL_NANDLoader.c): a u16 archive count (18), a u16 version, then the
 * offset of each archive. Each archive is a u16 file count, a u16 biggest-file size and
 * count + 1 file offsets; a file runs from one offset to the next.
 */
internal class RflResources(private val data: ByteArray) {
    /** The archives in the order the file lists them. */
    enum class Archive {
        BEARD, EYE, EYEBROW, FACELINE, FACE_TEX, FOREHEAD, GLASS, GLASS_TEX, HAIR,
        MASK, MOLE, MOUTH, MUSTACHE, NOSE, NOSELINE, NOSELINE_TEX, CAP, CAP_TEX,
    }

    private val tableAt = IntArray(Archive.entries.size)
    private val dataAt = IntArray(Archive.entries.size)
    private val counts = IntArray(Archive.entries.size)
    private val textures = HashMap<Int, GxTexture>()

    init {
        require(data.size > 4 + Archive.entries.size * 4) { "too small to be RFL_Res.dat" }
        require(u16(0) == Archive.entries.size) { "not RFL_Res.dat (archive count ${u16(0)})" }
        for (archive in Archive.entries) {
            val section = u32((archive.ordinal + 1) * 4)
            require(section in 4 until data.size - 4) { "RFL_Res.dat: ${archive.name} is outside the file" }
            val count = u16(section)
            require(count in 1..512) { "RFL_Res.dat: ${archive.name} lists $count files" }
            val table = section + 4
            val start = table + (count + 1) * 4
            require(start + u32(table + count * 4) <= data.size) { "RFL_Res.dat: ${archive.name} runs past the end" }
            tableAt[archive.ordinal] = table
            dataAt[archive.ordinal] = start
            counts[archive.ordinal] = count
        }
    }

    fun count(archive: Archive): Int = counts[archive.ordinal]

    /** File [index] of [archive], as its own bytes. */
    fun file(archive: Archive, index: Int): ByteArray {
        val table = tableAt[archive.ordinal]
        val i = index.coerceIn(0, counts[archive.ordinal] - 1)
        val from = u32(table + i * 4)
        val to = u32(table + (i + 1) * 4)
        require(to >= from) { "RFL_Res.dat: ${archive.name} $i has a negative size" }
        val start = dataAt[archive.ordinal]
        return data.copyOfRange(start + from, start + to)
    }

    /** A texture part, decoded once and kept. */
    fun texture(archive: Archive, index: Int): GxTexture {
        val key = archive.ordinal * 1024 + index.coerceIn(0, counts[archive.ordinal] - 1)
        synchronized(textures) { textures[key] }?.let { return it }
        val decoded = GxTexture.parse(file(archive, index))
        synchronized(textures) { textures[key] = decoded }
        return decoded
    }

    private fun u16(at: Int): Int = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)

    private fun u32(at: Int): Int =
        ((data[at].toInt() and 0xFF) shl 24) or ((data[at + 1].toInt() and 0xFF) shl 16) or
            ((data[at + 2].toInt() and 0xFF) shl 8) or (data[at + 3].toInt() and 0xFF)

    companion object {
        const val FILE_NAME = "RFL_Res.dat"
        private const val NAND_PATH = "WiiCompiled/NAND/shared2/menu/FaceLib/$FILE_NAME"
        private const val DISC_PATH = "WiiCompiled/DiscData/files/contents/RFLRes01.arc"

        /** Whether either copy is on the device, without reading it. */
        fun present(filesDir: File): Boolean = File(filesDir, NAND_PATH).isFile || File(filesDir, DISC_PATH).isFile

        /**
         * The library from the app's own files: the copy the emulated Wii keeps, or else the one on
         * the imported disc. Null when neither is there (no game imported yet) or both are damaged.
         */
        fun load(filesDir: File): RflResources? {
            val nand = File(filesDir, NAND_PATH)
            if (nand.isFile) runCatching { return RflResources(nand.readBytes()) }
            val arc = File(filesDir, DISC_PATH)
            if (arc.isFile) {
                runCatching { U8.extract(arc.readBytes(), FILE_NAME)?.let { return RflResources(it) } }
            }
            return null
        }
    }
}

/**
 * The Wii's U8 archive format, just enough to pull one file out by name. A 32-byte header, then
 * 12-byte nodes (type in the top byte of the first word over a name offset, data offset, size;
 * the root's size is the node count), then the node names.
 */
internal object U8 {
    private const val MAGIC = 0x55AA382D

    fun extract(archive: ByteArray, name: String): ByteArray? {
        if (archive.size < 0x20 || u32(archive, 0) != MAGIC) return null
        val root = u32(archive, 4)
        if (root < 0 || root + 12 > archive.size) return null
        val nodes = u32(archive, root + 8)
        if (nodes <= 0 || nodes > archive.size / 12 || root + nodes * 12 > archive.size) return null
        val names = root + nodes * 12
        for (i in 1 until nodes) {
            val node = root + i * 12
            val word = u32(archive, node)
            if ((word ushr 24) != 0) continue
            if (nodeName(archive, names + (word and 0xFFFFFF)) != name) continue
            val at = u32(archive, node + 4)
            val size = u32(archive, node + 8)
            if (at < 0 || size < 0 || at + size > archive.size) return null
            return archive.copyOfRange(at, at + size)
        }
        return null
    }

    private fun nodeName(bytes: ByteArray, at: Int): String {
        if (at !in bytes.indices) return ""
        var end = at
        while (end < bytes.size && bytes[end] != 0.toByte()) end++
        return String(bytes, at, end - at, Charsets.US_ASCII)
    }

    private fun u32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
}
