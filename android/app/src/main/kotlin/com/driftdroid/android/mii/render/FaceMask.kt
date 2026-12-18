package com.driftdroid.android.mii.render

import com.driftdroid.android.mii.render.RflResources.Archive
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The face texture a Mii wears over its head: eyebrows, eyes, mouth, mustache and mole painted
 * flat, each where the Mii's sliders put it. A port of RVLFaceLib's RFLiSetFaceParts and
 * RFLiCapture (RFL_MakeTex.c in the ogws decompilation): the same placement numbers, the same
 * colouring of each texture's channels, and the same two passes that paint parts "under" the ones
 * already there, so the first part drawn ends up on top.
 */
internal object FaceMask {
    // RFLi_Config.h. The face texture is 64 units square, y down.
    private const val SCALE_X = 0.88961464f
    private const val SCALE_Y = 0.9276675f
    private const val Y_STEP = 1.1600001f
    private const val EYE_Y = 18.451525f
    private const val EYE_W = 342f / 64f
    private const val EYE_H = 288f / 64f
    private const val BROW_Y = 16.549807f
    private const val BROW_W = 324f / 64f
    private const val BROW_H = 288f / 64f
    private const val MOUTH_Y = 29.25885f
    private const val MOUTH_W = 396f / 64f
    private const val MOUTH_H = 288f / 64f
    private const val MUSTACHE_Y = 31.763554f
    private const val MUSTACHE_W = 288f / 64f
    private const val MUSTACHE_H = 576f / 64f
    private const val MOLE_X = 17.766165f
    private const val MOLE_Y = 17.95986f

    /** A shut eye's line: nearly black, like the outline of an open one. */
    private const val SHUT_EYE = 0xFF141010.toInt()

    // A shut eye in the eye quad's own units (width and height 1): how wide the line runs, where
    // it sits, how far it bends and how thick it is.
    private const val SHUT_SPAN = 0.30f
    private const val SHUT_Y = 0.06f
    private const val SHUT_BLINK_BEND = 0.08f
    private const val SHUT_HAPPY_BEND = 0.20f
    private const val SHUT_THICK = 0.085f

    private val EYE_ROT_OFFSET = intArrayOf(
        29, 28, 28, 28, 29, 28, 28, 28, 29, 28, 28, 28, 28, 29, 29, 28, 28,
        28, 29, 29, 28, 29, 28, 29, 29, 28, 29, 28, 28, 29, 28, 28, 28, 29,
        29, 29, 28, 28, 29, 29, 29, 28, 28, 29, 29, 29, 29, 29, 28, 28,
    )
    private val BROW_ROT_OFFSET = intArrayOf(
        26, 26, 27, 25, 26, 25, 26, 25, 28, 25, 26, 24,
        27, 27, 26, 26, 25, 25, 26, 26, 27, 26, 25, 27,
    )

    private const val CENTER = 0
    private const val RIGHT = 1
    private const val LEFT = 2

    private const val EYE = 0
    private const val MOUTH = 1
    private const val FLAT = 2

    private fun scale2dim(s: Int) = 1f + 0.4f * s

    private fun rotate2ang(r: Int) = (360f / 32f) * (r % 32)

    /** Where the parts sit for [look], in 64ths of the texture: for focusing a camera on one. */
    fun eyeCenter(look: MiiLook): FloatArray = floatArrayOf(32f - SCALE_X * look.eyeX, EYE_Y + Y_STEP * SCALE_Y * look.eyeY)

    fun browCenter(look: MiiLook): FloatArray = floatArrayOf(32f - SCALE_X * look.browX, BROW_Y + Y_STEP * SCALE_Y * look.browY)

    fun mouthCenter(look: MiiLook): FloatArray = floatArrayOf(32f, MOUTH_Y + Y_STEP * SCALE_Y * look.mouthY)

    fun mustacheCenter(look: MiiLook): FloatArray = floatArrayOf(32f, MUSTACHE_Y + Y_STEP * SCALE_Y * look.mustacheY)

    fun moleCenter(look: MiiLook): FloatArray = floatArrayOf(MOLE_X + 2f * SCALE_X * look.moleX, MOLE_Y + Y_STEP * SCALE_Y * look.moleY)

    /** Paints the face texture for [look] at [size] pixels square. */
    fun render(res: RflResources, look: MiiLook, size: Int): GxTexture {
        val c = Canvas(size)
        val unit = size / 64f

        val eyeX = SCALE_X * look.eyeX
        val eyeY = EYE_Y + Y_STEP * SCALE_Y * look.eyeY
        val eyeW = EYE_W * scale2dim(look.eyeScale)
        val eyeH = EYE_H * scale2dim(look.eyeScale)
        val eyeA = rotate2ang(look.eyeRotate + EYE_ROT_OFFSET[look.eyeType.coerceIn(0, EYE_ROT_OFFSET.size - 1)])
        val browX = SCALE_X * look.browX
        val browY = BROW_Y + Y_STEP * SCALE_Y * look.browY
        val browW = BROW_W * scale2dim(look.browScale)
        val browH = BROW_H * scale2dim(look.browScale)
        val browA = rotate2ang(look.browRotate + BROW_ROT_OFFSET[look.browType.coerceIn(0, BROW_ROT_OFFSET.size - 1)])
        val mouthY = MOUTH_Y + Y_STEP * SCALE_Y * look.mouthY
        val mouthW = MOUTH_W * scale2dim(look.mouthScale)
        val mouthH = MOUTH_H * scale2dim(look.mouthScale)
        val mustacheY = MUSTACHE_Y + Y_STEP * SCALE_Y * look.mustacheY
        val mustacheW = MUSTACHE_W * scale2dim(look.mustacheScale)
        val mustacheH = MUSTACHE_H * scale2dim(look.mustacheScale)
        val moleX = MOLE_X + 2f * SCALE_X * look.moleX
        val moleY = MOLE_Y + Y_STEP * SCALE_Y * look.moleY
        val moleW = scale2dim(look.moleScale)

        // Drawn in RFLiCapture's order; each part goes under the ones before it.
        if (look.has(MiiLook.MUSTACHE) && look.mustache > 0) {
            val tex = res.texture(Archive.MUSTACHE, look.mustache)
            val color = RflColors.pick(RflColors.HAIR, look.beardColor)
            c.part(tex, 32f * unit, mustacheY * unit, mustacheW * unit, mustacheH * unit, 0f, RIGHT, FLAT, color)
            c.part(tex, 32f * unit, mustacheY * unit, mustacheW * unit, mustacheH * unit, 0f, LEFT, FLAT, color)
        }
        if (look.has(MiiLook.MOUTH)) {
            val tex = res.texture(Archive.MOUTH, look.mouthType)
            c.part(
                tex, 32f * unit, mouthY * unit, mouthW * unit, mouthH * unit, 0f, CENTER, MOUTH,
                RflColors.pick(RflColors.MOUTH, look.mouthColor), RflColors.pick(RflColors.MOUTH_DARK, look.mouthColor),
            )
        }
        if (look.has(MiiLook.BROWS)) {
            val tex = res.texture(Archive.EYEBROW, look.browType)
            val color = RflColors.pick(RflColors.HAIR, look.browColor)
            c.part(tex, (32f - browX) * unit, browY * unit, browW * unit, browH * unit, browA, RIGHT, FLAT, color)
            c.part(tex, (32f + browX) * unit, browY * unit, browW * unit, browH * unit, 360f - browA, LEFT, FLAT, color)
        }
        if (look.has(MiiLook.EYES) && look.eyes != MiiLook.EYES_OPEN) {
            // Shut: a line where each eye was, turned and sized as the eye is.
            val happy = look.eyes == MiiLook.EYES_HAPPY
            for ((side, angle) in listOf(RIGHT to eyeA, LEFT to 360f - eyeA)) {
                val anchor = if (side == RIGHT) 32f - eyeX else 32f + eyeX
                c.shut(anchor * unit, eyeY * unit, eyeW * unit, eyeH * unit, angle, side, happy, SHUT_EYE)
            }
        } else if (look.has(MiiLook.EYES)) {
            val tex = res.texture(Archive.EYE, look.eyeType)
            // Two eye shapes have coloured whites: orange (9) and cyan (20).
            val white = when (look.eyeType) {
                9 -> 0xFFFF8200.toInt()
                20 -> 0xFF00FFFF.toInt()
                else -> 0xFF000000.toInt()
            }
            val iris = RflColors.pick(RflColors.EYE, look.eyeColor)
            c.part(tex, (32f - eyeX) * unit, eyeY * unit, eyeW * unit, eyeH * unit, eyeA, RIGHT, EYE, white, iris)
            c.part(tex, (32f + eyeX) * unit, eyeY * unit, eyeW * unit, eyeH * unit, 360f - eyeA, LEFT, EYE, white, iris)
        }
        if (look.has(MiiLook.MOLE) && look.mole) {
            val tex = res.texture(Archive.MOLE, 1)
            c.part(tex, moleX * unit, moleY * unit, moleW * unit, moleW * unit, 0f, CENTER, FLAT, RflColors.MOLE)
        }
        return c.finish()
    }

    /**
     * The face texture's frame buffer: colour and two alphas. The Wii paints the parts twice: the
     * first pass sets the colour (and an alpha it then throws away), the second, with colour
     * writes off, builds the alpha that's kept. Both passes see the parts in the same order, so
     * they run here side by side.
     */
    private class Canvas(val size: Int) {
        val r = FloatArray(size * size)
        val g = FloatArray(size * size)
        val b = FloatArray(size * size)
        val a1 = FloatArray(size * size)
        val a2 = FloatArray(size * size)

        /**
         * RFLiDrawQuad: a unit quad scaled to [w] x [h], turned by [angle] degrees, squashed by the
         * texture's aspect and moved to ([x], [y]). [origin] says which edge sits on ([x], [y]);
         * LEFT also mirrors the texture, which is how one eye texture makes both eyes.
         */
        fun part(tex: GxTexture, x: Float, y: Float, w: Float, h: Float, angle: Float, origin: Int, tev: Int, c0: Int, c1: Int = 0) {
            if (w <= 0f || h <= 0f) return
            val baseX = when (origin) {
                RIGHT -> -1f
                LEFT -> 0f
                else -> -0.5f
            }
            val rad = Math.toRadians(angle.toDouble())
            val cs = cos(rad).toFloat()
            val sn = sin(rad).toFloat()
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (lx in floatArrayOf(baseX, baseX + 1f)) {
                for (ly in floatArrayOf(-0.5f, 0.5f)) {
                    val px = x + SCALE_X * (cs * w * lx - sn * h * ly)
                    val py = y + SCALE_Y * (sn * w * lx + cs * h * ly)
                    minX = min(minX, px); maxX = max(maxX, px)
                    minY = min(minY, py); maxY = max(maxY, py)
                }
            }
            val x0 = floor(minX).toInt().coerceAtLeast(0)
            val x1 = floor(maxX).toInt().coerceAtMost(size - 1)
            val y0 = floor(minY).toInt().coerceAtLeast(0)
            val y1 = floor(maxY).toInt().coerceAtMost(size - 1)
            val c0r = ((c0 ushr 16) and 0xFF) / 255f
            val c0g = ((c0 ushr 8) and 0xFF) / 255f
            val c0b = (c0 and 0xFF) / 255f
            val c1r = ((c1 ushr 16) and 0xFF) / 255f
            val c1g = ((c1 ushr 8) and 0xFF) / 255f
            val c1b = (c1 and 0xFF) / 255f
            for (py in y0..y1) {
                for (px in x0..x1) {
                    // Back from the pixel centre to the quad's own units.
                    val dx = (px + 0.5f - x) / SCALE_X
                    val dy = (py + 0.5f - y) / SCALE_Y
                    val lx = (cs * dx + sn * dy) / w
                    val ly = (-sn * dx + cs * dy) / h
                    if (lx < baseX || lx > baseX + 1f || ly < -0.5f || ly > 0.5f) continue
                    val s = if (origin == LEFT) 1f - lx else lx - baseX
                    val texel = tex.sample(s, ly + 0.5f, GxTexture.CLAMP, GxTexture.CLAMP)
                    val ta = (texel ushr 24) / 255f
                    // Alpha compare: GREATER 0.
                    if (ta <= 0f) continue
                    val tr = ((texel ushr 16) and 0xFF) / 255f
                    val tg = ((texel ushr 8) and 0xFF) / 255f
                    val tb = (texel and 0xFF) / 255f
                    val sr: Float
                    val sg: Float
                    val sb: Float
                    when (tev) {
                        // Eye: red takes the white's colour, blue the iris, green stays white.
                        EYE -> {
                            sr = min(1f, tr * c0r + tb * c1r + tg)
                            sg = min(1f, tr * c0g + tb * c1g + tg)
                            sb = min(1f, tr * c0b + tb * c1b + tg)
                        }
                        // Mouth: red takes the lip colour, green the darker lip, blue stays white.
                        MOUTH -> {
                            sr = min(1f, tr * c0r + tg * c1r + tb)
                            sg = min(1f, tr * c0g + tg * c1g + tb)
                            sb = min(1f, tr * c0b + tg * c1b + tb)
                        }
                        else -> {
                            sr = c0r
                            sg = c0g
                            sb = c0b
                        }
                    }
                    val i = py * size + px
                    // Pass 1, blend INVDSTALPHA / DSTALPHA: new parts go under what's there.
                    val d1 = a1[i]
                    r[i] = sr * (1f - d1) + r[i] * d1
                    g[i] = sg * (1f - d1) + g[i] * d1
                    b[i] = sb * (1f - d1) + b[i] * d1
                    a1[i] = ta * (1f - d1) + d1 * d1
                    // Pass 2, blend INVDSTALPHA / ONE on alpha alone.
                    val d2 = a2[i]
                    a2[i] = ta * (1f - d2) + d2
                }
            }
        }

        /**
         * A shut eye in the eye quad that [part] would fill with ([x], [y], [w], [h], [angle],
         * [origin]): a curved line across its middle, bent up into an arch when [happy], down a
         * little otherwise. Painted under what's there, like a part.
         */
        fun shut(x: Float, y: Float, w: Float, h: Float, angle: Float, origin: Int, happy: Boolean, color: Int) {
            if (w <= 0f || h <= 0f) return
            val centre = if (origin == RIGHT) -0.5f else 0.5f
            val rad = Math.toRadians(angle.toDouble())
            val cs = cos(rad).toFloat()
            val sn = sin(rad).toFloat()
            val n = 17
            val px = FloatArray(n)
            val py = FloatArray(n)
            for (k in 0 until n) {
                val t = k * 2f / (n - 1) - 1f
                val lx = centre + t * SHUT_SPAN
                // y runs down: an arch rises in the middle, a blink sags.
                val ly = SHUT_Y + (1f - t * t) * (if (happy) -SHUT_HAPPY_BEND else SHUT_BLINK_BEND)
                px[k] = x + SCALE_X * (cs * w * lx - sn * h * ly)
                py[k] = y + SCALE_Y * (sn * w * lx + cs * h * ly)
            }
            val half = SHUT_THICK * h / 2f
            val x0 = floor((px.min() - half - 1f)).toInt().coerceAtLeast(0)
            val x1 = floor((px.max() + half + 1f)).toInt().coerceAtMost(size - 1)
            val y0 = floor((py.min() - half - 1f)).toInt().coerceAtLeast(0)
            val y1 = floor((py.max() + half + 1f)).toInt().coerceAtMost(size - 1)
            val cr = ((color ushr 16) and 0xFF) / 255f
            val cg = ((color ushr 8) and 0xFF) / 255f
            val cb = (color and 0xFF) / 255f
            for (qy in y0..y1) {
                for (qx in x0..x1) {
                    val cx = qx + 0.5f
                    val cy = qy + 0.5f
                    var best = Float.MAX_VALUE
                    for (k in 0 until n - 1) best = min(best, segment(cx, cy, px[k], py[k], px[k + 1], py[k + 1]))
                    // Round-ended, with a one-pixel soft edge.
                    val ta = (half + 0.5f - sqrt(best)).coerceIn(0f, 1f)
                    if (ta <= 0f) continue
                    val i = qy * size + qx
                    val d1 = a1[i]
                    r[i] = cr * (1f - d1) + r[i] * d1
                    g[i] = cg * (1f - d1) + g[i] * d1
                    b[i] = cb * (1f - d1) + b[i] * d1
                    a1[i] = ta * (1f - d1) + d1 * d1
                    val d2 = a2[i]
                    a2[i] = ta * (1f - d2) + d2
                }
            }
        }

        /** Squared distance from ([x], [y]) to the segment ([ax], [ay])-([bx], [by]). */
        private fun segment(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax
            val dy = by - ay
            val len = dx * dx + dy * dy
            val t = if (len == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / len).coerceIn(0f, 1f)
            val ex = ax + t * dx - x
            val ey = ay + t * dy - y
            return ex * ex + ey * ey
        }

        fun finish(): GxTexture {
            val out = IntArray(size * size)
            for (i in out.indices) {
                out[i] = (byte(a2[i]) shl 24) or (byte(r[i]) shl 16) or (byte(g[i]) shl 8) or byte(b[i])
            }
            return GxTexture(size, size, out)
        }

        private fun byte(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
    }
}
