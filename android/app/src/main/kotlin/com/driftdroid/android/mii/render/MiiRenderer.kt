package com.driftdroid.android.mii.render

import kotlin.math.atan

/**
 * Pictures of a Mii from the player's own RFL_Res.dat: the head turned to any angle, the whole
 * Mii standing on a body, or one part close up on an otherwise blank head. Everything comes back
 * as ARGB pixels with a transparent background; nothing here touches Android, so it runs (and is
 * tested) anywhere.
 *
 * Safe to call from several threads at once; each picture gets its own frame buffer.
 */
internal class MiiRenderer(val res: RflResources) {
    /** What a close-up looks at. */
    enum class Focus { HEAD, FACE, BROWS, EYES, NOSE, MOUTH, GLASSES, MUSTACHE, BEARD, MOLE }

    private val masks =
        object : LinkedHashMap<List<Any>, GxTexture>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Any>, GxTexture>?) = size > 48
        }

    /** The face texture for [look], kept while it's in use: turning the head doesn't repaint it. */
    fun mask(look: MiiLook, size: Int): GxTexture {
        val key = look.maskKey + size
        synchronized(masks) { masks[key] }?.let { return it }
        val made = FaceMask.render(res, look, size)
        synchronized(masks) { masks[key] = made }
        return made
    }

    /** The head alone, [size] pixels square, turned [yaw] degrees (positive: towards its left). */
    fun head(look: MiiLook, size: Int, yaw: Float = 0f, pitch: Float = 0f, ss: Int = 2): IntArray = head(look, size, size, yaw, pitch, ss)

    /**
     * The head alone, [width] x [height]. Every hairstyle fits whatever the shape: a picture taller
     * than it is wide (up to the head's own shape) shows the head bigger, not more empty space.
     */
    fun head(look: MiiLook, width: Int, height: Int, yaw: Float = 0f, pitch: Float = 0f, ss: Int = 2): IntArray {
        val head = MiiHead.build(res, look, mask(look, if (maxOf(width, height) >= 220) 512 else 256))
        val r = Raster(width, height, ss)
        lights(r)
        val center = floatArrayOf(0f, HEAD_CENTER_Y, 0f)
        val half = maxOf(HEAD_HALF, HEAD_HALF_WIDE * height / width)
        r.lookAt(floatArrayOf(0f, HEAD_CENTER_Y, HEAD_DISTANCE), center, fov(half, HEAD_DISTANCE))
        head.drawInto(r, about(center, yaw, pitch))
        return r.pixels()
    }

    /**
     * The whole Mii standing, [width] x [height]. The camera stays put whatever the build, so a
     * taller or heavier Mii really does fill more of the picture.
     */
    fun body(look: MiiLook, width: Int, height: Int, yaw: Float = 0f, ss: Int = 2): IntArray {
        val head = MiiHead.build(res, look, mask(look, 256))
        val r = Raster(width, height, ss)
        lights(r)
        val top = MiiBody.TALLEST
        val aspect = width.toFloat() / height
        // Fit the tallest Mii top to bottom, and the widest side to side on narrow pictures.
        val halfY = maxOf(top / 2f + 6f, 70f / aspect)
        val distance = 900f
        val center = floatArrayOf(0f, top / 2f - 2f, 0f)
        r.lookAt(floatArrayOf(0f, center[1] + 40f, distance), center, fov(halfY, distance))
        val turn = about(floatArrayOf(0f, 0f, 0f), yaw, 0f)
        for ((mesh, mat) in MiiBody.build(look)) r.draw(mesh, mat, turn)
        val place = Raster.then(Raster.place(t = floatArrayOf(0f, MiiBody.neck(look) - 3f, 1.5f)), turn)
        head.drawInto(r, place)
        return r.pixels()
    }

    /**
     * One part close up on a blank head: the same face line and skin, with only what
     * [look].parts allows drawn. [focus] picks where the camera looks and how close.
     */
    fun part(look: MiiLook, focus: Focus, size: Int, ss: Int = 2): IntArray {
        val head = MiiHead.build(res, look, mask(look, 256))
        val r = Raster(size, size, ss)
        lights(r)
        val target: FloatArray
        val half: Float
        when (focus) {
            Focus.HEAD -> { target = floatArrayOf(0f, HEAD_CENTER_Y, 0f); half = HEAD_HALF }
            Focus.FACE -> { target = floatArrayOf(0f, 26f, 10f); half = 33f }
            // Wide enough for both brows, and aimed below them: above them a bald head soon ends.
            Focus.BROWS -> { target = point(head, FaceMask.browCenter(look), 32f, 38f).also { it[1] -= 5f }; half = 19f }
            Focus.EYES -> { target = point(head, FaceMask.eyeCenter(look), 32f, 34f); half = 16f }
            Focus.MOUTH -> { target = point(head, FaceMask.mouthCenter(look), 32f, 18f); half = 13f }
            Focus.MUSTACHE -> { target = point(head, FaceMask.mustacheCenter(look), 32f, 16f); half = 14f }
            Focus.MOLE -> { target = point(head, FaceMask.moleCenter(look), null, 26f); half = 15f }
            // Face on, like the Mii itself: the nose's outline reads best from the front.
            Focus.NOSE -> { target = floatArrayOf(head.nose[0], head.nose[1] - 2f, head.nose[2]); half = 13f }
            Focus.GLASSES -> { target = floatArrayOf(head.glasses[0], head.glasses[1], head.glasses[2]); half = 25f }
            Focus.BEARD -> { target = floatArrayOf(0f, 14f, 8f); half = 28f }
        }
        val distance = 240f
        r.lookAt(floatArrayOf(target[0], target[1], target[2] + distance), target, fov(half, distance))
        head.drawInto(r, null)
        return r.pixels()
    }

    /** The spot on the head under face-texture point [p] (64ths), with x pinned to [x] unless it's null. */
    private fun point(head: MiiHead, p: FloatArray, x: Float?, fallbackY: Float): FloatArray {
        val u = (x ?: p[0]) / 64f
        return head.maskPoint(u, p[1] / 64f) ?: floatArrayOf(0f, fallbackY, 22f)
    }

    private fun lights(r: Raster) = r.light(floatArrayOf(-0.35f, 0.5f, 1f), AMBIENT, DIFFUSE)

    private fun fov(half: Float, distance: Float): Float = Math.toDegrees(2.0 * atan((half / distance).toDouble())).toFloat()

    /** Turns about [pivot]. */
    private fun about(pivot: FloatArray, yaw: Float, pitch: Float): FloatArray {
        val back = Raster.place(t = floatArrayOf(-pivot[0], -pivot[1], -pivot[2]))
        val turn = Raster.place(yaw = yaw, pitch = pitch, t = pivot)
        return Raster.then(back, turn)
    }

    companion object {
        /** Middle of every hairstyle on every face, and how far up and down to show. */
        const val HEAD_CENTER_Y = 33f
        const val HEAD_HALF = 47f

        /** How far either side the widest hairstyle (and a head turned side-on) reaches. */
        private const val HEAD_HALF_WIDE = 40f
        private const val HEAD_DISTANCE = 300f
        private const val AMBIENT = 0.6f
        private const val DIFFUSE = 0.5f
    }
}
