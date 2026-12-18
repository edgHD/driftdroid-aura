package com.driftdroid.android.mii.render

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A simple, clean body for a Mii's head to sit on: rounded torso in the favourite colour, arms,
 * hands in the skin tone, dark trousers and shoes, a soft shadow underfoot. Drawn here from plain
 * shapes, not taken from any game; it is only there so height and weight can be seen.
 *
 * Units are the head's (a face is about 50 across); the floor is y = 0 and the figure faces +z.
 */
internal object MiiBody {
    private const val PANTS = 0xFF3B3F48.toInt()
    private const val SHOES = 0xFF2A2C33.toInt()

    /** 0.62 (height 0) to 1.38 (127); an average Mii (64) is 1. */
    fun tall(height: Int): Float = 0.62f + 0.76f * (height.coerceIn(0, 127) / 127f)

    /** 0.66 (weight 0) to 1.34 (127). */
    fun wide(weight: Int): Float = 0.66f + 0.68f * (weight.coerceIn(0, 127) / 127f)

    /** Where the head's base sits for this build. */
    fun neck(look: MiiLook): Float {
        val t = tall(look.height)
        return 6f + 40f * t + 54f * t + 1f
    }

    /** The tallest any Mii gets, head included: for a camera that keeps every build in frame. */
    val TALLEST: Float get() = 6f + 94f * tall(127) + 1f + 80f

    fun build(look: MiiLook): List<Pair<Mesh, Material>> {
        val t = tall(look.height)
        val wd = wide(look.weight)
        val limb = sqrt(wd)
        val shirt = RflColors.pick(RflColors.FAVORITE, look.favorite)
        val skin = RflColors.pick(RflColors.SKIN, look.skin)
        val out = ArrayList<Pair<Mesh, Material>>()

        val hip = 6f + 40f * t
        val shoulder = hip + 54f * t
        val halfW = 21f * wd
        val halfD = 13f * (0.55f + 0.45f * wd)

        // Torso: a tall rounded bean, widest at the chest, narrowing into the neck.
        val torso = listOf(
            Ring(hip - 6f, 0f, 0f),
            Ring(hip - 5f, halfW * 0.62f, halfD * 0.62f),
            Ring(hip - 2f, halfW * 0.92f, halfD * 0.92f),
            Ring(hip + 4f * t, halfW, halfD),
            Ring(hip + 18f * t, halfW * 0.97f, halfD * 0.97f),
            Ring(hip + 34f * t, halfW * 1.0f, halfD),
            Ring(shoulder - 8f, halfW * 1.04f, halfD * 1.02f),
            Ring(shoulder - 3f, halfW * 0.98f, halfD * 0.95f),
            Ring(shoulder, halfW * 0.82f, halfD * 0.82f),
            Ring(shoulder + 2.5f, halfW * 0.52f, halfD * 0.6f),
            Ring(shoulder + 3.5f, 7f, 6f),
            Ring(shoulder + 6f, 6.5f, 6f),
            Ring(shoulder + 7f, 0f, 0f),
        )
        out += lathe(torso) to Material(Material.SOLID, shirt)

        // Trousers: a short round piece the legs come out of.
        val belt = listOf(
            Ring(hip - 8f, 0f, 0f),
            Ring(hip - 7f, halfW * 0.7f, halfD * 0.7f),
            Ring(hip - 3f, halfW * 0.97f, halfD * 0.96f),
            Ring(hip + 3f * t, halfW * 1.01f, halfD * 1.01f),
            Ring(hip + 4f * t, halfW * 0.9f, halfD * 0.9f),
            Ring(hip + 4.5f * t, 0f, 0f),
        )
        out += lathe(belt) to Material(Material.SOLID, PANTS)

        // Legs and shoes.
        val legR = 8.2f * limb
        val legX = halfW * 0.46f
        for (side in floatArrayOf(-1f, 1f)) {
            out += capsule(floatArrayOf(side * legX, 7f, 0f), floatArrayOf(side * legX, hip - 2f, 0f), legR * 0.9f, legR) to Material(Material.SOLID, PANTS)
            out += ellipsoid(floatArrayOf(side * legX, 4.5f, 3.5f), floatArrayOf(legR * 1.05f, 4.8f, legR * 1.55f)) to Material(Material.SOLID, SHOES)
        }

        // Arms hang slightly away from the body; hands are skin-coloured balls.
        val armR = 5.6f * limb
        for (side in floatArrayOf(-1f, 1f)) {
            val top = floatArrayOf(side * (halfW * 0.96f), shoulder - 6f, 0f)
            val hand = floatArrayOf(side * (halfW + armR + 4f), shoulder - 6f - 42f * t, 1f)
            out += capsule(top, hand, armR * 1.08f, armR) to Material(Material.SOLID, shirt)
            out += ellipsoid(floatArrayOf(hand[0], hand[1] - armR * 0.6f, hand[2]), floatArrayOf(armR * 1.15f, armR * 1.2f, armR * 1.15f)) to Material(Material.SOLID, skin)
        }

        // A soft round shadow on the floor, drawn without lighting.
        val r = halfW * 2.2f
        val pos = floatArrayOf(-r, 0.2f, -r, -r, 0.2f, r, r, 0.2f, r, -r, 0.2f, -r, r, 0.2f, r, r, 0.2f, -r)
        val nrm = FloatArray(18) { if (it % 3 == 1) 1f else 0f }
        val uv = floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        out += Mesh(pos, nrm, uv) to Material(Material.SHADOW, 0x48000000, SHADOW_TEX, cull = false, lit = false)
        return out
    }

    private val SHADOW_TEX: GxTexture by lazy {
        val n = 64
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val dx = (x + 0.5f) / n * 2f - 1f
            val dy = (y + 0.5f) / n * 2f - 1f
            val v = (1f - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f)
            val i = (v * v * (3f - 2f * v) * 255f).toInt()
            px[y * n + x] = (0xFF shl 24) or (i shl 16) or (i shl 8) or i
        }
        GxTexture(n, n, px)
    }

    private class Ring(val y: Float, val rx: Float, val rz: Float, val x: Float = 0f, val z: Float = 0f)

    private const val SEGMENTS = 28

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
