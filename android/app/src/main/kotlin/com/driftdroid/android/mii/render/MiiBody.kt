package com.driftdroid.android.mii.render

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The body a Mii's head sits on, in the Wii's style: a shirt in the favourite colour with long
 * sleeves and round hands of the same colour, the arms held out a little, dark grey trousers on
 * thin legs with rounded shoes, and a soft shadow underfoot. A boy's shirt ends at the hips over
 * round-bottomed trousers; a girl's flares out into a tunic that reaches the tops of her legs. A
 * Mii marked as a favourite wears red trousers and shoes, as on the Wii.
 *
 * Drawn here from plain shapes (nothing is taken from a game), to proportions measured off the
 * Wii's own Miis: at the average build the head is a little under half the Mii's height.
 *
 * Units are the head's (its chin is at y = 0, its face about 53 across); the floor is y = 0 and
 * the figure faces +z.
 */
internal object MiiBody {
    private const val PANTS = 0xFF41444F.toInt()
    private const val SHOES = 0xFF373943.toInt()
    private const val FAVORITE_PANTS = 0xFF96241E.toInt()
    private const val FAVORITE_SHOES = 0xFF601C1A.toInt()

    /** How glossy the clothes are: the Wii's Miis have a soft sheen. */
    private const val SHEEN = 0.22f
    private const val SHOE_SHEEN = 0.3f

    /** 0.62 (height 0) to 1.38 (127); an average Mii (64) is 1. */
    fun tall(height: Int): Float = 0.62f + 0.76f * (height.coerceIn(0, 127) / 127f)

    /** 0.66 (weight 0) to 1.34 (127). */
    fun wide(weight: Int): Float = 0.66f + 0.68f * (weight.coerceIn(0, 127) / 127f)

    /**
     * Where everything goes for one build, measured off the Wii's own boy and girl at the average
     * build (head-unit equivalents of their pixels): height stretches legs and body alike, weight
     * widens the body and thickens the limbs.
     */
    class Frame(val girl: Boolean, height: Int, weight: Int, arms: Float = 0f) {
        constructor(look: MiiLook) : this(look.girl, look.height, look.weight, look.arms)

        val t = tall(height)
        val wd = wide(weight)
        val limb = sqrt(wd)
        private val thick = wd.pow(0.7f)

        val footTop = 7.1f * (0.6f + 0.4f * t)
        val crotch = footTop + 33.6f * t
        /** Where the head's chin goes. */
        val chin = crotch + 46f * t
        /** The bottom of the shirt: the hips for a boy, the tops of the legs for a girl. */
        val hem = if (girl) crotch + 0.8f * t else crotch + 14.1f * t
        /** Where a boy's shirt starts to round over into the shoulders. */
        val shoulderLine = crotch + 37.4f * t
        /** The top of the shirt, just inside the head. */
        val collar = chin + 1.1f

        /** Half widths. A boy's shirt goes straight down; a girl's tunic flares from her shoulders to the hem. */
        val chest = 14.1f * wd
        val tunicTop = 10.2f * wd
        val tunicTopY = crotch + 34.3f * t
        val tunicHem = 18.7f * wd

        /** A leg's radius at the top, the knee and the ankle: thick thighs, slim calves. */
        val legTop = 5.5f * thick
        val knee = 4.2f * thick
        val ankle = 3.3f * thick
        val legX = 7f * wd.pow(0.8f)
        /** The trousers' half width where the legs leave them: the legs' outsides carry straight on. */
        val seat = legX + legTop

        val armR = 3.9f * thick
        val handR = 6f * limb
        /** Where an arm starts, inside the shoulder so its rounded end never shows. */
        val shoulder = floatArrayOf(8.4f * wd, crotch + 40.2f * t, 0f)
        val hand: FloatArray

        init {
            // Held out at the Wii's angle (a girl's a little wider, clear of her tunic), and
            // further if the hand would sink into a wide body.
            val y = crotch + 6f * t
            val x = maxOf(shoulder[0] + (if (girl) 22.6f else 21.6f) * t, halfWidthAt(y) + handR + 1.5f)
            if (arms <= 0f) {
                hand = floatArrayOf(x, y, 1f)
            } else {
                // Raised: the arm swings up about the shoulder, out to the side, to a cheer a
                // little above level - clear of the head and its hair - and a touch forward.
                val dx = x - shoulder[0]
                val dy = y - shoulder[1]
                val a = Math.toRadians((RAISE * arms.coerceAtMost(1f)).toDouble())
                val c = cos(a).toFloat()
                val s = sin(a).toFloat()
                hand = floatArrayOf(shoulder[0] + c * dx - s * dy, shoulder[1] + s * dx + c * dy, 1f + 3f * arms)
            }
        }

        /** How far the shirt (or trousers) reaches either side at height [y]. */
        fun halfWidthAt(y: Float): Float =
            when {
                y < (if (girl) hem else crotch) -> seat
                girl -> tunicHem + (tunicTop - tunicHem) * ((y - hem) / (tunicTopY - hem)).coerceIn(0f, 1f)
                y < hem -> seat + (chest - seat) * (y - crotch) / (hem - crotch)
                else -> chest
            }
    }

    /** How far up raised arms swing, in degrees: from the Wii's hanging angle to about 30 above level. */
    private const val RAISE = 88f

    /** Where the head's base sits for this build. */
    fun neck(look: MiiLook): Float = Frame(look).chin

    /** The top of the tallest hairstyle above the chin. */
    const val HAIR_TOP = 72f

    /** The tallest any Mii gets, head included: for a camera that keeps every build in frame. */
    val TALLEST: Float = Frame(false, 127, 64).chin + HAIR_TOP

    fun build(look: MiiLook): List<Pair<Mesh, Material>> {
        val f = Frame(look)
        val shirt = Material(Material.SOLID, RflColors.pick(RflColors.FAVORITE, look.favorite), shine = SHEEN)
        val pants = Material(Material.SOLID, if (look.favoriteMii) FAVORITE_PANTS else PANTS, shine = SHEEN)
        val shoes = Material(Material.SOLID, if (look.favoriteMii) FAVORITE_SHOES else SHOES, shine = SHOE_SHEEN)
        val out = ArrayList<Pair<Mesh, Material>>()

        out += (if (f.girl) tunic(f) else shirt(f)) to shirt
        if (!f.girl) out += trousers(f) to pants

        for (side in floatArrayOf(-1f, 1f)) {
            val x = side * f.legX
            // Up inside the shirt or trousers, so nothing shows where they join.
            val top = if (f.girl) f.hem + 3f else f.crotch + 4f * f.t
            out += leg(x, top, f) to pants
            out += shoe(x, f) to shoes

            val from = floatArrayOf(side * f.shoulder[0], f.shoulder[1], f.shoulder[2])
            val to = floatArrayOf(side * f.hand[0], f.hand[1], f.hand[2])
            out += capsule(from, to, f.armR * 1.05f, f.armR * 0.95f) to shirt
            out += ellipsoid(to, floatArrayOf(f.handR, f.handR, f.handR)) to shirt
        }

        // A soft oval shadow on the floor, drawn without lighting.
        val rx = 28f * f.limb
        val rz = 22f * f.limb
        val pos = floatArrayOf(-rx, 0.2f, -rz, -rx, 0.2f, rz, rx, 0.2f, rz, -rx, 0.2f, -rz, rx, 0.2f, rz, rx, 0.2f, -rz)
        val nrm = FloatArray(18) { if (it % 3 == 1) 1f else 0f }
        val uv = floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        out += Mesh(pos, nrm, uv) to Material(Material.SHADOW, 0x40000000, SHADOW_TEX, cull = false, lit = false)
        return out
    }

    /** A boy's shirt: straight down from round shoulders to the hips, with a flat hem. */
    private fun shirt(f: Frame): Mesh {
        val r = f.chest
        val rings = ArrayList<Ring>()
        rings += Ring(f.hem - 0.5f, 0f, 0f)
        rings += Ring(f.hem - 0.5f, r * 0.94f, r * DEPTH * 0.94f)
        rings += Ring(f.hem, r, r * DEPTH)
        // A little fuller at the middle on a heavy Mii.
        val belly = 1f + 0.1f * (f.wd - 1f).coerceAtLeast(0f)
        rings += Ring(f.hem + (f.shoulderLine - f.hem) * 0.45f, r * belly, r * DEPTH * belly)
        rings += Ring(f.shoulderLine, r, r * DEPTH)
        dome(rings, f.shoulderLine, r, f.collar)
        return lathe(rings)
    }

    /** A girl's tunic: narrow at the shoulders, flaring in straight lines to a wide hem. */
    private fun tunic(f: Frame): Mesh {
        val rings = ArrayList<Ring>()
        rings += Ring(f.hem - 0.4f, 0f, 0f)
        rings += Ring(f.hem - 0.4f, f.tunicHem * 0.95f, f.tunicHem * DEPTH * 0.95f)
        rings += Ring(f.hem, f.tunicHem, f.tunicHem * DEPTH)
        for (k in 1..4) {
            val y = f.hem + (f.tunicTopY - f.hem) * k / 4f
            val r = f.tunicHem + (f.tunicTop - f.tunicHem) * k / 4f
            rings += Ring(y, r, r * DEPTH)
        }
        dome(rings, f.tunicTopY, f.tunicTop, f.collar)
        return lathe(rings)
    }

    /** Rounds the top of a shirt over, from [r] wide at [from] to a point at [top], like a shoulder. */
    private fun dome(rings: MutableList<Ring>, from: Float, r: Float, top: Float) {
        val steps = 7
        for (k in 1..steps) {
            val a = Math.PI / 2 * k / steps
            val w = r * cos(a).toFloat()
            rings += Ring(from + (top - from) * sin(a).toFloat(), w, w * DEPTH)
        }
    }

    /**
     * A boy's trousers above the legs: as wide as the shirt at the top, narrowing a little to where
     * the legs leave them, so the legs' outsides carry straight on; only a notch shows between them.
     */
    private fun trousers(f: Frame): Mesh {
        val top = f.chest * 0.985f
        val seat = f.seat
        val rings = ArrayList<Ring>()
        fun ring(y: Float, w: Float) { rings += Ring(y, w, w * DEPTH) }
        ring(f.crotch - 0.9f, 0f)
        ring(f.crotch - 0.7f, seat * 0.5f)
        ring(f.crotch - 0.2f, seat * 0.82f)
        ring(f.crotch + 0.8f, seat * 0.96f)
        ring(f.crotch + 2.2f, seat)
        ring(f.hem - 1f, top)
        ring(f.hem + 1f, top)
        ring(f.hem + 1.5f, 0f)
        return lathe(rings)
    }

    /** A leg, from inside the shoe up to [top]: a thick thigh narrowing to a slim calf and ankle. */
    private fun leg(x: Float, top: Float, f: Frame): Mesh {
        val foot = f.footTop
        val length = f.crotch - foot
        val rings = ArrayList<Ring>()
        fun ring(y: Float, r: Float) { rings += Ring(y, r, r, x, 0f) }
        ring(foot - 1.5f, 0f)
        ring(foot - 1.2f, f.ankle * 0.7f)
        ring(foot - 0.5f, f.ankle * 0.95f)
        ring(foot, f.ankle)
        ring(foot + 0.5f * length, f.knee)
        ring(foot + 0.82f * length, f.legTop * 0.96f)
        ring(f.crotch, f.legTop)
        ring(top, f.legTop)
        ring(top + 0.3f, 0f)
        return lathe(rings, 24)
    }

    /** A rounded shoe, flat underneath and a little longer than it is wide, poking out in front. */
    private fun shoe(x: Float, f: Frame): Mesh {
        val w = 5.5f * f.limb
        val d = 7f * f.limb
        val h = f.footTop + 0.6f
        val z = 1.8f
        val profile = floatArrayOf(0f, 0f, 0f, 0.86f, 0.12f, 0.98f, 0.4f, 1f, 0.68f, 0.93f, 0.88f, 0.7f, 0.97f, 0.42f, 1f, 0f)
        val rings = ArrayList<Ring>()
        for (k in 0 until profile.size / 2) rings += Ring(h * profile[k * 2], w * profile[k * 2 + 1], d * profile[k * 2 + 1], x, z)
        return lathe(rings, 24)
    }

    /** Front to back over side to side, for the shirt. */
    private const val DEPTH = 0.8f

    private val SHADOW_TEX: GxTexture by lazy {
        val n = 64
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val dx = (x + 0.5f) / n * 2f - 1f
            val dy = (y + 0.5f) / n * 2f - 1f
            val v = (1f - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f)
            // Solid in the middle, fading only at the rim, like the Wii's.
            val e = (v * 2.2f).coerceAtMost(1f)
            val i = (e * e * (3f - 2f * e) * 255f).toInt()
            px[y * n + x] = (0xFF shl 24) or (i shl 16) or (i shl 8) or i
        }
        GxTexture(n, n, px)
    }

    private class Ring(val y: Float, val rx: Float, val rz: Float, val x: Float = 0f, val z: Float = 0f)

    private const val SEGMENTS = 32

    /** A surface of revolution through [rings] (bottom to top), elliptical in cross-section. */
    private fun lathe(rings: List<Ring>, segments: Int = SEGMENTS): Mesh {
        val grid = Array(rings.size) { i ->
            val ring = rings[i]
            Array(segments) { j ->
                val a = 2.0 * Math.PI * j / segments + Math.PI / 2
                floatArrayOf(ring.x + ring.rx * cos(a).toFloat(), ring.y, ring.z + ring.rz * sin(a).toFloat())
            }
        }
        return surface(grid)
    }

    /** A rounded tube from [p0] (radius [r0]) to [p1] (radius [r1]). */
    private fun capsule(p0: FloatArray, p1: FloatArray, r0: Float, r1: Float): Mesh {
        val dx = p1[0] - p0[0]
        val dy = p1[1] - p0[1]
        val dz = p1[2] - p0[2]
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        val rings = ArrayList<Ring>()
        val steps = 6
        for (k in 0..steps) {
            val phi = -Math.PI / 2 + Math.PI / 2 * k / steps
            rings += Ring(r0 * sin(phi).toFloat(), r0 * cos(phi).toFloat(), r0 * cos(phi).toFloat())
        }
        for (k in 0..steps) {
            val phi = Math.PI / 2 * k / steps
            rings += Ring(len + r1 * sin(phi).toFloat(), r1 * cos(phi).toFloat(), r1 * cos(phi).toFloat())
        }
        return orient(lathe(rings, 20), p0, floatArrayOf(dx / len, dy / len, dz / len))
    }

    private fun ellipsoid(center: FloatArray, radii: FloatArray): Mesh {
        val rings = ArrayList<Ring>()
        val steps = 12
        for (k in 0..steps) {
            val phi = -Math.PI / 2 + Math.PI * k / steps
            val c = cos(phi).toFloat()
            rings += Ring(center[1] + radii[1] * sin(phi).toFloat(), radii[0] * c, radii[2] * c, center[0], center[2])
        }
        return lathe(rings, 20)
    }

    /** Stands a shape built along +y on its end at [origin], pointing along [dir]. */
    private fun orient(mesh: Mesh, origin: FloatArray, dir: FloatArray): Mesh {
        // Basis: y' = dir, x' perpendicular to it in the x-y plane where possible, z' = x' x y'.
        var xx = dir[1]
        var xy = -dir[0]
        var l = sqrt(xx * xx + xy * xy)
        if (l < 1e-4f) { xx = 1f; xy = 0f; l = 1f }
        xx /= l; xy /= l
        val xz = 0f
        val zx = xy * dir[2] - xz * dir[1]
        val zy = xz * dir[0] - xx * dir[2]
        val zz = xx * dir[1] - xy * dir[0]
        fun map(src: FloatArray, dst: FloatArray, move: Boolean) {
            for (i in 0 until src.size / 3) {
                val a = src[i * 3]; val b = src[i * 3 + 1]; val c = src[i * 3 + 2]
                dst[i * 3] = a * xx + b * dir[0] + c * zx + if (move) origin[0] else 0f
                dst[i * 3 + 1] = a * xy + b * dir[1] + c * zy + if (move) origin[1] else 0f
                dst[i * 3 + 2] = a * xz + b * dir[2] + c * zz + if (move) origin[2] else 0f
            }
        }
        val pos = FloatArray(mesh.pos.size)
        val nrm = FloatArray(mesh.nrm.size)
        map(mesh.pos, pos, true)
        map(mesh.nrm, nrm, false)
        return Mesh(pos, nrm, null)
    }

    /**
     * Triangles over a grid of points (rows bottom to top, columns around), wrapping around the
     * columns, with smooth normals averaged from the faces at each point.
     */
    private fun surface(grid: Array<Array<FloatArray>>): Mesh {
        val rows = grid.size
        val cols = grid[0].size
        val normals = Array(rows) { Array(cols) { FloatArray(3) } }
        val faces = ArrayList<Array<IntArray>>()
        for (i in 0 until rows - 1) {
            for (j in 0 until cols) {
                val j1 = (j + 1) % cols
                val a = intArrayOf(i, j)
                val b = intArrayOf(i, j1)
                val c = intArrayOf(i + 1, j1)
                val d = intArrayOf(i + 1, j)
                faces += arrayOf(a, d, c)
                faces += arrayOf(a, c, b)
            }
        }
        for (f in faces) {
            val pa = grid[f[0][0]][f[0][1]]; val pb = grid[f[1][0]][f[1][1]]; val pc = grid[f[2][0]][f[2][1]]
            val ux = pb[0] - pa[0]; val uy = pb[1] - pa[1]; val uz = pb[2] - pa[2]
            val vx = pc[0] - pa[0]; val vy = pc[1] - pa[1]; val vz = pc[2] - pa[2]
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            for (p in f) {
                val n = normals[p[0]][p[1]]
                n[0] += nx; n[1] += ny; n[2] += nz
            }
        }
        val pos = FloatList(faces.size * 9)
        val nrm = FloatList(faces.size * 9)
        for (f in faces) {
            for (p in f) {
                val q = grid[p[0]][p[1]]
                pos.add(q[0], q[1], q[2])
                val n = normals[p[0]][p[1]]
                val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
                if (l > 1e-6f) nrm.add(n[0] / l, n[1] / l, n[2] / l) else nrm.add(0f, if (p[0] == 0) -1f else 1f, 0f)
            }
        }
        return Mesh(pos.toArray(), nrm.toArray(), null)
    }
}
