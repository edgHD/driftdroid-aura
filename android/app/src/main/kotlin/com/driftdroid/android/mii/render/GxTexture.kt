package com.driftdroid.android.mii.render

import kotlin.math.floor

/**
 * One decoded Wii texture: [texels] as ARGB ints (straight alpha), [width] by [height], with the
 * wrap mode the file asks for on each axis. Intensity formats put the intensity in all four
 * channels, the way the Wii's texture unit hands them to the shader.
 */
internal class GxTexture(
    val width: Int,
    val height: Int,
    val texels: IntArray,
    val wrapS: Int = CLAMP,
    val wrapT: Int = CLAMP,
) {
    init {
        require(width > 0 && height > 0 && texels.size == width * height) { "bad texture size" }
    }

    /** Bilinear sample at ([u], [v]), 0..1 across the texture, as ARGB. */
    fun sample(u: Float, v: Float, s: Int = wrapS, t: Int = wrapT): Int {
        val x = u * width - 0.5f
        val y = v * height - 0.5f
        val fx0 = floor(x)
        val fy0 = floor(y)
        val wx = ((x - fx0) * 256f).toInt().coerceIn(0, 256)
        val wy = ((y - fy0) * 256f).toInt().coerceIn(0, 256)
        val x0 = wrap(fx0.toInt(), width, s)
        val x1 = wrap(fx0.toInt() + 1, width, s)
        val y0 = wrap(fy0.toInt(), height, t) * width
        val y1 = wrap(fy0.toInt() + 1, height, t) * width
        val c00 = texels[y0 + x0]
        val c10 = texels[y0 + x1]
        val c01 = texels[y1 + x0]
        val c11 = texels[y1 + x1]
        if (c00 == c10 && c00 == c01 && c00 == c11) return c00
        var out = 0
        var shift = 0
        while (shift < 32) {
            val a = (c00 ushr shift) and 0xFF
            val b = (c10 ushr shift) and 0xFF
            val c = (c01 ushr shift) and 0xFF
            val d = (c11 ushr shift) and 0xFF
            val top = a * (256 - wx) + b * wx
            val bottom = c * (256 - wx) + d * wx
            val value = (top * (256 - wy) + bottom * wy + 32768) ushr 16
            out = out or (value.coerceIn(0, 255) shl shift)
            shift += 8
        }
        return out
    }

    companion object {
        const val CLAMP = 0
        const val REPEAT = 1
        const val MIRROR = 2

        const val I4 = 0
        const val I8 = 1
        const val IA4 = 2
        const val IA8 = 3
        const val RGB565 = 4
        const val RGB5A3 = 5
        const val RGBA8 = 6

        /**
         * A texture file from RFL_Res.dat: RVLFaceLib's 32-byte header (format, alpha flag, u16
         * width and height, wrap S and T, ..., u32 image offset at 0x1C), then the image.
         */
        fun parse(file: ByteArray): GxTexture {
            require(file.size >= 0x20) { "texture header cut short" }
            val format = file[0].toInt() and 0xFF
            val width = ((file[2].toInt() and 0xFF) shl 8) or (file[3].toInt() and 0xFF)
            val height = ((file[4].toInt() and 0xFF) shl 8) or (file[5].toInt() and 0xFF)
            val wrapS = (file[6].toInt() and 0xFF).coerceAtMost(MIRROR)
            val wrapT = (file[7].toInt() and 0xFF).coerceAtMost(MIRROR)
            val image = ((file[0x1C].toInt() and 0xFF) shl 24) or ((file[0x1D].toInt() and 0xFF) shl 16) or
                ((file[0x1E].toInt() and 0xFF) shl 8) or (file[0x1F].toInt() and 0xFF)
            require(width in 1..1024 && height in 1..1024) { "texture is ${width}x$height" }
            require(image in 0x20 until file.size) { "texture image is outside its file" }
            return GxTexture(width, height, decode(format, width, height, file, image), wrapS, wrapT)
        }

        /**
         * GX's tiled formats. Images are stored in blocks (8x8 texels for I4, 8x4 for I8 and IA4,
         * 4x4 for the rest), left to right then top to bottom, and a size that isn't a whole number
         * of blocks is padded out to one; the padding is decoded and dropped.
         */
        fun decode(format: Int, width: Int, height: Int, src: ByteArray, start: Int): IntArray {
            val out = IntArray(width * height)
            val bw: Int
            val bh: Int
            val bytesPerBlock: Int
            when (format) {
                I4 -> { bw = 8; bh = 8; bytesPerBlock = 32 }
                I8, IA4 -> { bw = 8; bh = 4; bytesPerBlock = 32 }
                IA8, RGB565, RGB5A3 -> { bw = 4; bh = 4; bytesPerBlock = 32 }
                RGBA8 -> { bw = 4; bh = 4; bytesPerBlock = 64 }
                else -> throw IllegalArgumentException("texture format $format isn't supported")
            }
            val blocksX = (width + bw - 1) / bw
            val blocksY = (height + bh - 1) / bh
            require(start + blocksX * blocksY * bytesPerBlock <= src.size) { "texture image cut short" }

            fun put(x: Int, y: Int, argb: Int) {
                if (x < width && y < height) out[y * width + x] = argb
            }

            fun u8(at: Int) = src[at].toInt() and 0xFF
            fun u16(at: Int) = (u8(at) shl 8) or u8(at + 1)

            var p = start
            for (by in 0 until blocksY) {
                for (bx in 0 until blocksX) {
                    val ox = bx * bw
                    val oy = by * bh
                    when (format) {
                        I4 -> for (y in 0 until 8) for (x in 0 until 8 step 2) {
                            val b = u8(p++)
                            put(ox + x, oy + y, gray((b ushr 4) * 17))
                            put(ox + x + 1, oy + y, gray((b and 15) * 17))
                        }
                        I8 -> for (y in 0 until 4) for (x in 0 until 8) put(ox + x, oy + y, gray(u8(p++)))
                        IA4 -> for (y in 0 until 4) for (x in 0 until 8) {
                            val b = u8(p++)
                            val i = (b and 15) * 17
                            put(ox + x, oy + y, ((b ushr 4) * 17 shl 24) or (i shl 16) or (i shl 8) or i)
                        }
                        IA8 -> for (y in 0 until 4) for (x in 0 until 4) {
                            val a = u8(p)
                            val i = u8(p + 1)
                            p += 2
                            put(ox + x, oy + y, (a shl 24) or (i shl 16) or (i shl 8) or i)
                        }
                        RGB565 -> for (y in 0 until 4) for (x in 0 until 4) {
                            val v = u16(p)
                            p += 2
                            put(ox + x, oy + y, (0xFF shl 24) or (five(v ushr 11) shl 16) or (six((v ushr 5) and 63) shl 8) or five(v and 31))
                        }
                        RGB5A3 -> for (y in 0 until 4) for (x in 0 until 4) {
                            put(ox + x, oy + y, rgb5a3(u16(p)))
                            p += 2
                        }
                        RGBA8 -> {
                            for (i in 0 until 16) {
                                val a = u8(p + i * 2)
                                val r = u8(p + i * 2 + 1)
                                val g = u8(p + 32 + i * 2)
                                val b = u8(p + 32 + i * 2 + 1)
                                put(ox + (i and 3), oy + (i ushr 2), (a shl 24) or (r shl 16) or (g shl 8) or b)
                            }
                            p += 64
                        }
                    }
                }
            }
            return out
        }

        /** Top bit set: opaque RGB555. Clear: 3 bits of alpha over RGB444. */
        fun rgb5a3(v: Int): Int =
            if (v and 0x8000 != 0) {
                (0xFF shl 24) or (five((v ushr 10) and 31) shl 16) or (five((v ushr 5) and 31) shl 8) or five(v and 31)
            } else {
                val a3 = (v ushr 12) and 7
                val a = (a3 shl 5) or (a3 shl 2) or (a3 ushr 1)
                (a shl 24) or (((v ushr 8) and 15) * 17 shl 16) or (((v ushr 4) and 15) * 17 shl 8) or ((v and 15) * 17)
            }

        private fun gray(i: Int) = (i shl 24) or (i shl 16) or (i shl 8) or i

        private fun five(v: Int) = (v shl 3) or (v ushr 2)

        private fun six(v: Int) = (v shl 2) or (v ushr 4)

        fun wrap(i: Int, size: Int, mode: Int): Int =
            when (mode) {
                REPEAT -> Math.floorMod(i, size)
                MIRROR -> {
                    val m = Math.floorMod(i, size * 2)
                    if (m >= size) size * 2 - 1 - m else m
                }
                else -> i.coerceIn(0, size - 1)
            }
    }
}
