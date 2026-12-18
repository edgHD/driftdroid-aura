package com.driftdroid.android.mii.render

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * How one shape is coloured: the Wii's TEV set-ups from RFLDrawOpaCore and RFLDrawXluCore, plus
 * the plain colours the body uses.
 */
internal class Material(
    val kind: Int,
    val color: Int = 0xFFFFFFFF.toInt(),
    val tex: GxTexture? = null,
    val cull: Boolean = true,
    val lit: Boolean = true,
    /** How strong a white highlight it takes where the light glances off towards the camera; 0 for none. */
    val shine: Float = 0f,
) {
    val blend: Boolean get() = kind == MASK || kind == NOSELINE || kind == GLASSES || kind == SHADOW

    companion object {
        /** colour = K */
        const val SOLID = 0

        /** colour = (K x texture + K) / 2: a cap in the favourite colour, its pattern half as bright. */
        const val CAP = 1

        /** colour = skin x (1 - G) + (R, A, B) x G: the face line with its makeup or wrinkles. */
        const val FACE = 2

        /** colour, alpha = texture: the face texture with the eyes, mouth and so on. */
        const val MASK = 3

        /** black, alpha = texture: the shading line along the nose. */
        const val NOSELINE = 4

        /** colour = K x texture intensity, alpha = texture alpha. */
        const val GLASSES = 5

        /** black, alpha = K's alpha x texture intensity: a soft shadow on the floor. */
        const val SHADOW = 6
    }
}

/**
 * A small software rasterizer: perspective camera, per-vertex lighting (as the Wii's lighting
 * channel works), perspective-correct texturing, a depth buffer, back-face culling and alpha
 * blending, drawn [ss] times larger than asked and filtered down for smooth edges.
 *
 * Coordinates are the Mii model's: y up, the face looking down +z.
 *
 * The frame buffer (premultiplied ARGB) and depth buffer are reused per thread, so a thread draws
 * one picture at a time: a new Raster on the same thread takes the buffers over.
 */
internal class Raster(val width: Int, val height: Int, private val ss: Int = 2) {
    private val w = width * ss
    private val h = height * ss
    private val color: IntArray
    private val depth: FloatArray

    // World to camera, row-major 3x4.
    private val view = FloatArray(12)
    private var focal = 1f
    private var centerX = w / 2f
    private var centerY = h / 2f

    private val light = floatArrayOf(-0.35f, 0.45f, 0.82f)
    private val camera = FloatArray(3)
    private var ambient = 0.62f
    private var diffuse = 0.5f

    init {
        require(width > 0 && height > 0 && ss in 1..4) { "bad raster size" }
        val n = w * h
        val scratch = SCRATCH.get()!!
        if (scratch.color.size < n) {
            scratch.color = IntArray(n)
            scratch.depth = FloatArray(n)
        } else {
            java.util.Arrays.fill(scratch.color, 0, n, 0)
            java.util.Arrays.fill(scratch.depth, 0, n, 0f)
        }
        color = scratch.color
        depth = scratch.depth
        identity(view)
        lookAt(floatArrayOf(0f, 0f, 300f), floatArrayOf(0f, 0f, 0f), 20f)
    }

    /** A camera at [eye] looking at [target] with [fovY] degrees of view top to bottom. */
    fun lookAt(eye: FloatArray, target: FloatArray, fovY: Float, shiftX: Float = 0f, shiftY: Float = 0f) {
        var fx = target[0] - eye[0]
        var fy = target[1] - eye[1]
        var fz = target[2] - eye[2]
        val fl = sqrt(fx * fx + fy * fy + fz * fz)
        fx /= fl; fy /= fl; fz /= fl
        // Right = forward x up(0,1,0); up' = right x forward.
        var rx = -fz
        var rz = fx
        val rl = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-6f)
        rx /= rl; rz /= rl
        val ux = -rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy
        eye.copyInto(camera)
        view[0] = rx; view[1] = 0f; view[2] = rz
        view[4] = ux; view[5] = uy; view[6] = uz
        view[8] = -fx; view[9] = -fy; view[10] = -fz
        view[3] = -(view[0] * eye[0] + view[1] * eye[1] + view[2] * eye[2])
        view[7] = -(view[4] * eye[0] + view[5] * eye[1] + view[6] * eye[2])
        view[11] = -(view[8] * eye[0] + view[9] * eye[1] + view[10] * eye[2])
        focal = (h / 2f) / tan(Math.toRadians(fovY / 2.0).toFloat())
        centerX = w / 2f + shiftX * w
        centerY = h / 2f + shiftY * h
    }

    /** Light from [dir] (towards the light, world space), plus [ambient] everywhere. */
    fun light(dir: FloatArray, ambient: Float, diffuse: Float) {
        val l = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2])
        light[0] = dir[0] / l; light[1] = dir[1] / l; light[2] = dir[2] / l
        this.ambient = ambient
        this.diffuse = diffuse
    }

    // Per-triangle scratch.
    private val sx = FloatArray(3)
    private val sy = FloatArray(3)
    private val iw = FloatArray(3)
    private val lu = FloatArray(3)
    private val lv = FloatArray(3)
    private val ll = FloatArray(3)
    private val ls = FloatArray(3)

    /** Draws [mesh], placed in the world by [model] (row-major 3x4, null for as-is). */
    fun draw(mesh: Mesh, mat: Material, model: FloatArray? = null) {
        val pos = mesh.pos
        val nrm = mesh.nrm
        val uv = mesh.uv
        val m = model ?: IDENTITY
        for (t in 0 until mesh.triangles) {
            var behind = false
            for (k in 0 until 3) {
                val c = t * 3 + k
                val px = pos[c * 3]
                val py = pos[c * 3 + 1]
                val pz = pos[c * 3 + 2]
                val wx = m[0] * px + m[1] * py + m[2] * pz + m[3]
                val wy = m[4] * px + m[5] * py + m[6] * pz + m[7]
                val wz = m[8] * px + m[9] * py + m[10] * pz + m[11]
                val vx = view[0] * wx + view[1] * wy + view[2] * wz + view[3]
                val vy = view[4] * wx + view[5] * wy + view[6] * wz + view[7]
                val vz = view[8] * wx + view[9] * wy + view[10] * wz + view[11]
                val depthW = -vz
                if (depthW < 1f) {
                    behind = true
                    break
                }
                iw[k] = 1f / depthW
                sx[k] = centerX + vx * focal * iw[k]
                sy[k] = centerY - vy * focal * iw[k]
                if (mat.lit) {
                    val nx = nrm[c * 3]
                    val ny = nrm[c * 3 + 1]
                    val nz = nrm[c * 3 + 2]
                    val tx = m[0] * nx + m[1] * ny + m[2] * nz
                    val ty = m[4] * nx + m[5] * ny + m[6] * nz
                    val tz = m[8] * nx + m[9] * ny + m[10] * nz
                    val nl = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-6f)
                    val d = (tx * light[0] + ty * light[1] + tz * light[2]) / nl
                    ll[k] = min(1f, ambient + diffuse * max(0f, d))
                    ls[k] = if (mat.shine > 0f) {
                        // Blinn-Phong: the normal against the half-way vector between light and eye.
                        val ex = camera[0] - wx
                        val ey = camera[1] - wy
                        val ez = camera[2] - wz
                        val el = sqrt(ex * ex + ey * ey + ez * ez).coerceAtLeast(1e-6f)
                        val hx = light[0] + ex / el
                        val hy = light[1] + ey / el
                        val hz = light[2] + ez / el
                        val hl = sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(1e-6f)
                        val nh = (tx * hx + ty * hy + tz * hz) / (nl * hl)
                        if (nh > 0f) mat.shine * Math.pow(nh.toDouble(), SHININESS).toFloat() else 0f
                    } else {
                        0f
                    }
                } else {
                    ll[k] = 1f
                    ls[k] = 0f
                }
                if (uv != null) {
                    lu[k] = uv[c * 2]
                    lv[k] = uv[c * 2 + 1]
                }
            }
            if (behind) continue
            triangle(mat)
        }
    }

    private fun triangle(mat: Material) {
        // Snap to 1/16 pixel so edges shared by two triangles are tested identically.
        val x0 = snap(sx[0]); val y0 = snap(sy[0])
        var x1 = snap(sx[1]); var y1 = snap(sy[1])
        var x2 = snap(sx[2]); var y2 = snap(sy[2])
        var area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
        if (area == 0L) return
        // Counter-clockwise in the world is clockwise on a y-down screen: negative area faces us.
        val front = area < 0
        if (mat.cull && !front) return
        var a = 1
        var b = 2
        if (area < 0) {
            x1 = snap(sx[2]); y1 = snap(sy[2])
            x2 = snap(sx[1]); y2 = snap(sy[1])
            area = -area
            a = 2
            b = 1
        }
        val minX = max(0, floor(min(sx[0], min(sx[1], sx[2]))).toInt())
        val maxX = min(w - 1, ceil(max(sx[0], max(sx[1], sx[2]))).toInt())
        val minY = max(0, floor(min(sy[0], min(sy[1], sy[2]))).toInt())
        val maxY = min(h - 1, ceil(max(sy[0], max(sy[1], sy[2]))).toInt())
        if (minX > maxX || minY > maxY) return

        // Edge functions, each zero on one edge and positive inside; top-left fill rule.
        val e0dx = x2 - x1; val e0dy = y2 - y1 // opposite vertex 0
        val e1dx = x0 - x2; val e1dy = y0 - y2 // opposite vertex a
        val e2dx = x1 - x0; val e2dy = y1 - y0 // opposite vertex b
        val bias0 = if (topLeft(e0dx, e0dy)) 0L else -1L
        val bias1 = if (topLeft(e1dx, e1dy)) 0L else -1L
        val bias2 = if (topLeft(e2dx, e2dy)) 0L else -1L
        val px0 = minX * 16L + 8L
        val py0 = minY * 16L + 8L
        var row0 = e0dx * (py0 - y1) - e0dy * (px0 - x1) + bias0
        var row1 = e1dx * (py0 - y2) - e1dy * (px0 - x2) + bias1
        var row2 = e2dx * (py0 - y0) - e2dy * (px0 - x0) + bias2
        val step0x = -e0dy * 16L
        val step1x = -e1dy * 16L
        val step2x = -e2dy * 16L
        val step0y = e0dx * 16L
        val step1y = e1dx * 16L
        val step2y = e2dx * 16L
        val inv = 1f / area

        val iw0 = iw[0]; val iwa = iw[a]; val iwb = iw[b]
        val u0 = lu[0] * iw0; val ua = lu[a] * iwa; val ub = lu[b] * iwb
        val v0 = lv[0] * iw0; val va = lv[a] * iwa; val vb = lv[b] * iwb
        val l0 = ll[0] * iw0; val la = ll[a] * iwa; val lb = ll[b] * iwb
        val shiny = mat.shine > 0f
        val s0 = ls[0] * iw0; val sa = ls[a] * iwa; val sb = ls[b] * iwb
        val kr = ((mat.color ushr 16) and 0xFF) / 255f
        val kg = ((mat.color ushr 8) and 0xFF) / 255f
        val kb = (mat.color and 0xFF) / 255f
        val ka = (mat.color ushr 24) / 255f
        val tex = mat.tex
        val blend = mat.blend

        for (y in minY..maxY) {
            var e0 = row0
            var e1 = row1
            var e2 = row2
            var i = y * w + minX
            for (x in minX..maxX) {
                if ((e0 or e1 or e2) >= 0L) {
                    val b0 = (e0 - bias0) * inv
                    val ba = (e1 - bias1) * inv
                    val bb = (e2 - bias2) * inv
                    val z = b0 * iw0 + ba * iwa + bb * iwb
                    if (z >= depth[i]) {
                        val pz = 1f / z
                        val lit = (b0 * l0 + ba * la + bb * lb) * pz
                        var r: Float
                        var g: Float
                        var bl: Float
                        var al = 1f
                        when (mat.kind) {
                            Material.SOLID -> { r = kr; g = kg; bl = kb }
                            else -> {
                                val u = (b0 * u0 + ba * ua + bb * ub) * pz
                                val v = (b0 * v0 + ba * va + bb * vb) * pz
                                val t = tex?.sample(u, v) ?: -1
                                val tr = ((t ushr 16) and 0xFF) / 255f
                                val tg = ((t ushr 8) and 0xFF) / 255f
                                val tb = (t and 0xFF) / 255f
                                val ta = (t ushr 24) / 255f
                                when (mat.kind) {
                                    Material.CAP -> {
                                        r = (kr * tr + kr) * 0.5f; g = (kg * tg + kg) * 0.5f; bl = (kb * tb + kb) * 0.5f
                                    }
                                    Material.FACE -> {
                                        // Swap table 1: colour (R, A, B), alpha G.
                                        r = kr * (1f - tg) + tr * tg; g = kg * (1f - tg) + ta * tg; bl = kb * (1f - tg) + tb * tg
                                    }
                                    Material.MASK -> { r = tr; g = tg; bl = tb; al = ta }
                                    Material.NOSELINE -> { r = 0f; g = 0f; bl = 0f; al = ta }
                                    Material.GLASSES -> { r = kr * tr; g = kg * tg; bl = kb * tb; al = ta }
                                    Material.SHADOW -> { r = 0f; g = 0f; bl = 0f; al = ka * tr }
                                    else -> { r = kr; g = kg; bl = kb }
                                }
                            }
                        }
                        // Alpha compare: GREATER 0. A fragment that fails writes nothing.
                        if (al > 0f) {
                            r *= lit; g *= lit; bl *= lit
                            if (shiny) {
                                val sp = (b0 * s0 + ba * sa + bb * sb) * pz
                                r += sp; g += sp; bl += sp
                            }
                            if (blend) {
                                val keep = (1f - al) / 255f
                                val d = color[i]
                                color[i] = pack(
                                    al + (d ushr 24) * keep,
                                    r * al + ((d ushr 16) and 0xFF) * keep,
                                    g * al + ((d ushr 8) and 0xFF) * keep,
                                    bl * al + (d and 0xFF) * keep,
                                )
                            } else {
                                color[i] = pack(1f, r, g, bl)
                            }
                            if (mat.kind != Material.SHADOW) depth[i] = z
                        }
                    }
                }
                e0 += step0x
                e1 += step1x
                e2 += step2x
                i++
            }
            row0 += step0y
            row1 += step1y
            row2 += step2y
        }
    }

    /** The picture, filtered down to [width] x [height], as ARGB with straight alpha. */
    fun pixels(): IntArray {
        val out = IntArray(width * height)
        val n = (ss * ss).toFloat()
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                var a = 0
                for (sy in 0 until ss) {
                    var i = (y * ss + sy) * w + x * ss
                    for (sx in 0 until ss) {
                        val c = color[i]
                        a += c ushr 24; r += (c ushr 16) and 0xFF; g += (c ushr 8) and 0xFF; b += c and 0xFF
                        i++
                    }
                }
                if (a == 0) continue
                // Premultiplied sums over the samples, back to straight colour.
                val k = 1f / a
                out[y * width + x] = (byte(a / n / 255f) shl 24) or (byte(r * k) shl 16) or (byte(g * k) shl 8) or byte(b * k)
            }
        }
        return out
    }

    private fun byte(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)

    /** Premultiplied channels, 0..1, into one ARGB int. */
    private fun pack(a: Float, r: Float, g: Float, b: Float): Int =
        (byte(a) shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)

    private fun snap(v: Float): Long = Math.round(v * 16.0)

    private fun topLeft(dx: Long, dy: Long): Boolean = dy < 0 || (dy == 0L && dx > 0)

    private class Scratch {
        var color = IntArray(0)
        var depth = FloatArray(0)
    }

    companion object {
        private val SCRATCH = ThreadLocal.withInitial { Scratch() }

        /** How tight a highlight is: higher, smaller and sharper. */
        private const val SHININESS = 14.0

        private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)

        private fun identity(m: FloatArray) = IDENTITY.copyInto(m)

        /** A model matrix: scale by [s], turn [yaw] degrees about y and [pitch] about x, then move by [t]. */
        fun place(yaw: Float = 0f, pitch: Float = 0f, s: Float = 1f, t: FloatArray = floatArrayOf(0f, 0f, 0f)): FloatArray {
            val cy = kotlin.math.cos(Math.toRadians(yaw.toDouble())).toFloat()
            val sy = kotlin.math.sin(Math.toRadians(yaw.toDouble())).toFloat()
            val cp = kotlin.math.cos(Math.toRadians(pitch.toDouble())).toFloat()
            val sp = kotlin.math.sin(Math.toRadians(pitch.toDouble())).toFloat()
            // R = Rx(pitch) * Ry(yaw)
            return floatArrayOf(
                s * cy, 0f, s * sy, t[0],
                s * sp * sy, s * cp, -s * sp * cy, t[1],
                -s * cp * sy, s * sp, s * cp * cy, t[2],
            )
        }

        /** [a] then [b]: b x a, both row-major 3x4. */
        fun then(a: FloatArray, b: FloatArray): FloatArray {
            val o = FloatArray(12)
            for (r in 0 until 3) {
                for (c in 0 until 4) {
                    var v = b[r * 4] * a[c] + b[r * 4 + 1] * a[4 + c] + b[r * 4 + 2] * a[8 + c]
                    if (c == 3) v += b[r * 4 + 3]
                    o[r * 4 + c] = v
                }
            }
            return o
        }
    }
}
