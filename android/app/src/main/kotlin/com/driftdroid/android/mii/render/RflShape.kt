package com.driftdroid.android.mii.render

/**
 * Triangles ready to draw. Every corner carries its own position (3 floats), normal (3) and, for
 * textured shapes, texture coordinate (2), so a triangle never needs an index lookup. Corners
 * come in counter-clockwise order seen from outside the shape.
 */
internal class Mesh(val pos: FloatArray, val nrm: FloatArray, val uv: FloatArray?) {
    val triangles: Int get() = pos.size / 9

    init {
        require(pos.size % 9 == 0 && nrm.size == pos.size && (uv == null || uv.size == pos.size / 3 * 2)) { "bad mesh" }
    }
}

/**
 * RVLFaceLib's shape files (RFL_Model.c, RFLiInitShapeRes): a 4-byte tag, three Vec3 anchors on a
 * face line (where the nose, beard and hair attach), u16 count + s16 xyz positions in 1/256ths,
 * u16 count + s16 xyz normals in 1/16384ths, u16 count + s16 st texture coordinates in 1/8192ths
 * (not for hair, forehead, beard or nose), then a display list: a u8 primitive count, and per
 * primitive a u8 vertex count, a u8 GX primitive and an index per attribute per vertex.
 */
internal object RflShape {
    /** A face line's anchor points, in model units. */
    class Anchors(val nose: FloatArray, val beard: FloatArray, val hair: FloatArray)

    class Result(val mesh: Mesh?, val anchors: Anchors?)

    /**
     * Reads [file]. With [transform], positions are scaled by [scale], moved by [trans] and, with
     * [flipX], mirrored, all in the same fixed-point steps the Wii takes, so parts land on exactly
     * the same spot. [faceline] reads the anchors; [textured] whether texture coordinates follow.
     */
    fun read(
        file: ByteArray,
        textured: Boolean,
        faceline: Boolean = false,
        transform: Boolean = false,
        scale: Float = 1f,
        trans: FloatArray = floatArrayOf(0f, 0f, 0f),
        flipX: Boolean = false,
    ): Result {
        val r = Reader(file)
        r.skip(4)
        var anchors: Anchors? = null
        if (faceline) anchors = Anchors(r.vec3(), r.vec3(), r.vec3())
        val numPos = r.u16()
        if (numPos == 0) return Result(null, anchors)

        val positions = FloatArray(numPos * 3)
        val s = (256f * scale).toInt()
        val t = IntArray(3) { (256f * trans[it]).toInt() }
        for (i in 0 until numPos) {
            for (axis in 0 until 3) {
                var v = r.s16()
                if (axis == 0 && flipX) v = -v
                if (transform) v = (t[axis] + ((v * s) shr 8)).toShort().toInt()
                positions[i * 3 + axis] = v / 256f
            }
        }
        val numNrm = r.u16()
        val normals = FloatArray(numNrm * 3)
        for (i in 0 until numNrm) {
            for (axis in 0 until 3) {
                var v = r.s16()
                if (axis == 0 && flipX) v = -v
                normals[i * 3 + axis] = v / 16384f
            }
        }
        var texcoords: FloatArray? = null
        if (textured) {
            val numTxc = r.u16()
            texcoords = FloatArray(numTxc * 2) { r.s16() / 8192f }
        }

        val pos = FloatList()
        val nrm = FloatList()
        val uv = if (textured) FloatList() else null
        val primitives = r.u8()
        val pi = IntArray(256)
        val ni = IntArray(256)
        val ti = IntArray(256)
        for (p in 0 until primitives) {
            val count = r.u8()
            val kind = r.u8() and 0xF8
            for (v in 0 until count) {
                pi[v] = r.u8().coerceAtMost(numPos - 1)
                ni[v] = r.u8().coerceAtMost((numNrm - 1).coerceAtLeast(0))
                if (textured) ti[v] = r.u8().coerceAtMost(texcoords!!.size / 2 - 1)
            }

            fun corner(v: Int) {
                pos.add(positions, pi[v] * 3, 3)
                if (numNrm > 0) nrm.add(normals, ni[v] * 3, 3) else nrm.add(0f, 0f, 1f)
                if (uv != null) uv.add(texcoords!!, ti[v] * 2, 2)
            }

            // The Wii winds front faces clockwise; [Mesh] wants counter-clockwise, so two corners
            // swap. Mirroring turns triangles inside out again, so a mirrored shape keeps its order.
            fun tri(a: Int, b: Int, c: Int) {
                corner(a)
                if (flipX) { corner(b); corner(c) } else { corner(c); corner(b) }
            }
            when (kind) {
                GX_QUADS -> for (q in 0 until count / 4) {
                    tri(q * 4, q * 4 + 1, q * 4 + 2)
                    tri(q * 4, q * 4 + 2, q * 4 + 3)
                }
                GX_TRIANGLES -> for (k in 0 until count / 3) tri(k * 3, k * 3 + 1, k * 3 + 2)
                GX_TRIANGLESTRIP -> for (k in 0 until count - 2) {
                    if (k % 2 == 0) tri(k, k + 1, k + 2) else tri(k + 1, k, k + 2)
                }
                GX_TRIANGLEFAN -> for (k in 1 until count - 1) tri(0, k, k + 1)
                else -> Unit // Lines and points: RVLFaceLib's shapes have none.
            }
        }
        if (pos.size == 0) return Result(null, anchors)
        return Result(Mesh(pos.toArray(), nrm.toArray(), uv?.toArray()), anchors)
    }

    private const val GX_QUADS = 0x80
    private const val GX_TRIANGLES = 0x90
    private const val GX_TRIANGLESTRIP = 0x98
    private const val GX_TRIANGLEFAN = 0xA0

    private class Reader(private val b: ByteArray) {
        var at = 0

        fun skip(n: Int) {
            at += n
        }

        fun u8(): Int {
            require(at < b.size) { "shape file cut short" }
            return b[at++].toInt() and 0xFF
        }

        fun u16(): Int = (u8() shl 8) or u8()

        fun s16(): Int = u16().toShort().toInt()

        fun vec3(): FloatArray = FloatArray(3) { Float.fromBits((u16() shl 16) or u16()) }
    }
}

/** A growable float array without boxing. */
internal class FloatList(capacity: Int = 256) {
    private var data = FloatArray(capacity)
    var size = 0
        private set

    private fun room(n: Int) {
        if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
    }

    fun add(vararg v: Float) {
        room(v.size)
        for (x in v) data[size++] = x
    }

    fun add(src: FloatArray, from: Int, count: Int) {
        room(count)
        System.arraycopy(src, from, data, size, count)
        size += count
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
