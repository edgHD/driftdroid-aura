package com.driftdroid.android

import com.driftdroid.android.mii.Mii
import com.driftdroid.android.mii.MiiDatabase
import com.driftdroid.android.mii.render.FaceMask
import com.driftdroid.android.mii.render.GxTexture
import com.driftdroid.android.mii.render.Material
import com.driftdroid.android.mii.render.Mesh
import com.driftdroid.android.mii.render.MiiLook
import com.driftdroid.android.mii.render.MiiRenderer
import com.driftdroid.android.mii.render.Raster
import com.driftdroid.android.mii.render.RflResources
import com.driftdroid.android.mii.render.RflShape
import com.driftdroid.android.mii.render.U8
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class MiiRenderTest {
    @Test
    fun decodesTiledTexturesAndDropsThePadding() {
        // I4, 12x8: two 8x8 blocks; the second block's right half is padding.
        val i4 = ByteArray(64)
        i4[0] = 0xF0.toByte() // texel (0,0) = 15, (1,0) = 0
        i4[32] = 0x7A.toByte() // texel (8,0) = 7, (9,0) = 10
        val a = GxTexture.decode(GxTexture.I4, 12, 8, i4, 0)
        assertEquals(96, a.size)
        assertEquals(0xFFFFFFFF.toInt(), a[0])
        assertEquals(0, a[1])
        assertEquals(0x77777777, a[8])
        assertEquals(0xAAAAAAAA.toInt(), a[9])

        // RGB5A3: an opaque red and a half-see-through blue.
        val rgb5a3 = ByteArray(32)
        rgb5a3[0] = 0xFC.toByte(); rgb5a3[1] = 0x00 // 1 11111 00000 00000
        rgb5a3[2] = 0x40; rgb5a3[3] = 0x0F // 0 100 0000 0000 1111
        val b = GxTexture.decode(GxTexture.RGB5A3, 4, 4, rgb5a3, 0)
        assertEquals(0xFFFF0000.toInt(), b[0])
        assertEquals(0x920000FF.toInt(), b[1])

        // IA4: alpha in the high nibble, intensity in the low.
        val ia4 = ByteArray(32)
        ia4[0] = 0x3C
        assertEquals(0x33CCCCCC, GxTexture.decode(GxTexture.IA4, 8, 4, ia4, 0)[0])
    }

    @Test
    fun mirroredSamplingReflectsAtTheEdge() {
        val tex = GxTexture(2, 1, intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), GxTexture.MIRROR, GxTexture.CLAMP)
        assertEquals(0xFFFFFFFF.toInt(), tex.sample(0.75f, 0.5f))
        assertEquals(0xFFFFFFFF.toInt(), tex.sample(1.25f, 0.5f))
        assertEquals(0xFF000000.toInt(), tex.sample(1.75f, 0.5f))
    }

    @Test
    fun pullsOneFileOutOfAU8Archive() {
        val names = "\u0000RFL_Res.dat\u0000".toByteArray(Charsets.US_ASCII)
        val payload = byteArrayOf(1, 2, 3, 4, 5)
        val nodes = 2
        val root = 0x20
        val dataAt = root + nodes * 12 + names.size
        val arc = ByteArray(dataAt + payload.size)
        fun put(at: Int, v: Int) {
            arc[at] = (v ushr 24).toByte(); arc[at + 1] = (v ushr 16).toByte(); arc[at + 2] = (v ushr 8).toByte(); arc[at + 3] = v.toByte()
        }
        put(0, 0x55AA382D)
        put(4, root)
        put(root, 0x01000000); put(root + 4, 0); put(root + 8, nodes)
        put(root + 12, 1); put(root + 16, dataAt); put(root + 20, payload.size)
        names.copyInto(arc, root + nodes * 12)
        payload.copyInto(arc, dataAt)
        assertArrayEquals(payload, U8.extract(arc, "RFL_Res.dat"))
        assertNull(U8.extract(arc, "other.dat"))
        assertNull(U8.extract(ByteArray(64), "RFL_Res.dat"))
    }

    @Test
    fun readsTheArchiveTable() {
        // 18 archives of one file each; file k holds the single byte k.
        val out = ByteArrayOutputStream()
        val header = 4 + 18 * 4
        val section = 4 + 2 * 4 + 1
        fun u32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        out.write(byteArrayOf(0, 18, 0x03, 0x9D.toByte()))
        for (k in 0 until 18) out.write(u32(header + k * section))
        for (k in 0 until 18) {
            out.write(byteArrayOf(0, 1, 0, 1))
            out.write(u32(0)); out.write(u32(1))
            out.write(byteArrayOf(k.toByte()))
        }
        val res = RflResources(out.toByteArray())
        assertEquals(1, res.count(RflResources.Archive.CAP_TEX))
        assertArrayEquals(byteArrayOf(17), res.file(RflResources.Archive.CAP_TEX, 0))
        assertArrayEquals(byteArrayOf(9), res.file(RflResources.Archive.MASK, 0))
    }

    @Test
    fun drawsTrianglesThatFaceTheCameraAndCullsTheOthers() {
        val front = Mesh(floatArrayOf(-10f, -10f, 0f, 10f, -10f, 0f, 0f, 10f, 0f), FloatArray(9) { if (it % 3 == 2) 1f else 0f }, null)
        val back = Mesh(floatArrayOf(-10f, -10f, 0f, 0f, 10f, 0f, 10f, -10f, 0f), FloatArray(9) { if (it % 3 == 2) 1f else 0f }, null)
        val r1 = Raster(32, 32)
        r1.draw(front, Material(Material.SOLID, 0xFFFF0000.toInt()))
        assertTrue(r1.pixels()[16 * 32 + 16] ushr 24 == 0xFF)
        val r2 = Raster(32, 32)
        r2.draw(back, Material(Material.SOLID, 0xFFFF0000.toInt()))
        assertTrue(r2.pixels().all { it == 0 })
    }

    // --- With the real parts library: only when it's pointed at, since it can't be in the repo. ---

    private fun library(): RflResources? {
        val path = System.getenv("DRIFTDROID_RFL_RES") ?: return null
        val file = File(path)
        if (!file.isFile) return null
        val bytes = file.readBytes()
        return RflResources(U8.extract(bytes, RflResources.FILE_NAME) ?: bytes)
    }

    private fun outDir(): File? = System.getenv("DRIFTDROID_RENDER_OUT")?.let { File(it).apply { mkdirs() } }

    @Test
    fun theRealLibraryParsesAndItsShapesFaceOutwards() {
        val res = library()
        assumeTrue(res != null)
        res!!
        assertEquals(50, res.count(RflResources.Archive.EYE))
        assertEquals(72, res.count(RflResources.Archive.HAIR))
        for (archive in RflResources.Archive.entries) {
            for (i in 0 until res.count(archive)) {
                when (archive.name) {
                    "EYE", "EYEBROW", "FACE_TEX", "GLASS_TEX", "MOLE", "MOUTH", "MUSTACHE", "NOSELINE_TEX", "CAP_TEX" ->
                        assertNotNull(res.texture(archive, i))
                    else -> RflShape.read(
                        res.file(archive, i),
                        textured = archive.name !in setOf("FOREHEAD", "HAIR", "BEARD", "NOSE"),
                        faceline = archive == RflResources.Archive.FACELINE,
                    )
                }
            }
        }
        // Triangle order against the stored normals: the shapes are wound counter-clockwise.
        val face = RflShape.read(res.file(RflResources.Archive.FACELINE, 0), textured = true, faceline = true).mesh!!
        var agree = 0
        for (t in 0 until face.triangles) {
            val p = face.pos
            val o = t * 9
            val ux = p[o + 3] - p[o]; val uy = p[o + 4] - p[o + 1]; val uz = p[o + 5] - p[o + 2]
            val vx = p[o + 6] - p[o]; val vy = p[o + 7] - p[o + 1]; val vz = p[o + 8] - p[o + 2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            val n = face.nrm
            if (nx * (n[o] + n[o + 3] + n[o + 6]) + ny * (n[o + 1] + n[o + 4] + n[o + 7]) + nz * (n[o + 2] + n[o + 5] + n[o + 8]) > 0) agree++
        }
        println("faceline 0: $agree of ${face.triangles} triangles wound counter-clockwise")
        assertTrue(agree > face.triangles * 0.9)
    }

    @Test
    fun shutEyesAndShadowLayers() {
        val res = library()
        assumeTrue(res != null)
        val renderer = MiiRenderer(res!!)
        val look = MiiLook.of(Mii.blank())
        fun inked(px: IntArray) = px.count { (it ushr 24) > 128 }
        val open = renderer.mask(look, 128).texels
        val blink = renderer.mask(look.copy(eyes = MiiLook.EYES_BLINK), 128).texels
        val happy = renderer.mask(look.copy(eyes = MiiLook.EYES_HAPPY), 128).texels
        assertFalse(open.contentEquals(blink))
        assertFalse(blink.contentEquals(happy))
        // A line instead of a whole eye: less of the face painted, but still something.
        assertTrue(inked(blink) in 1 until inked(open))
        assertTrue(inked(happy) in 1 until inked(open))

        val w = 120
        val h = 180
        fun seen(px: IntArray) = px.count { (it ushr 24) > 0 }
        val whole = renderer.body(look, w, h, ss = 1)
        val figure = renderer.body(look, w, h, ss = 1, layers = MiiRenderer.FIGURE)
        val shadow = renderer.body(look, w, h, ss = 1, layers = MiiRenderer.SHADOW)
        assertTrue(seen(shadow) > 0)
        assertTrue(seen(figure) < seen(whole))
        // The shadow lies on the floor: all of it in the bottom fifth.
        val top = shadow.indices.first { (shadow[it] ushr 24) > 0 } / w
        assertTrue("shadow starts at row $top of $h", top > h * 4 / 5)
    }

    @Test
    fun rendersPictures() {
        val res = library()
        val out = outDir()
        assumeTrue(res != null && out != null)
        val renderer = MiiRenderer(res!!)
        val miis = ArrayList<Pair<String, Mii>>()
        miis += "blank" to Mii.blank()
        System.getenv("DRIFTDROID_MII_DB")?.let { File(it) }?.takeIf { it.isFile }?.let { db ->
            MiiDatabase.Snapshot(db.readBytes()).slots.take(6).forEach { miis += "slot${it.index}" to it.mii }
        }
        for ((name, mii) in miis) {
            val look = MiiLook.of(mii)
            val start = System.nanoTime()
            val head = renderer.head(look, 384)
            println("$name head 384px in ${(System.nanoTime() - start) / 1_000_000} ms")
            png(head, 384, 384, File(out, "$name-head.png"))
            png(renderer.head(look, 256, yaw = 35f), 256, 256, File(out, "$name-head-turned.png"))
            png(renderer.body(look, 240, 360), 240, 360, File(out, "$name-body.png"))
            val mask = renderer.mask(look, 256)
            png(mask.texels, 256, 256, File(out, "$name-mask.png"))
        }
        val base = MiiLook.of(miis.last().second)
        val tiles = listOf(
            "eyes" to MiiRenderer.Focus.EYES to MiiLook.EYES,
            "brows" to MiiRenderer.Focus.BROWS to MiiLook.BROWS,
            "mouth" to MiiRenderer.Focus.MOUTH to MiiLook.MOUTH,
            "nose" to MiiRenderer.Focus.NOSE to MiiLook.NOSE,
            "glasses" to MiiRenderer.Focus.GLASSES to MiiLook.GLASSES,
            "mustache" to MiiRenderer.Focus.MUSTACHE to MiiLook.MUSTACHE,
            "beard" to MiiRenderer.Focus.BEARD to MiiLook.BEARD,
            "mole" to MiiRenderer.Focus.MOLE to MiiLook.MOLE,
            "hair" to MiiRenderer.Focus.HEAD to MiiLook.HAIR,
            "face" to MiiRenderer.Focus.HEAD to (MiiLook.HAIR or MiiLook.FACE_TEX),
        )
        for ((pair, part) in tiles) {
            val (label, focus) = pair
            var look = base.only(part)
            if (part == MiiLook.GLASSES && look.glassType == 0) look = look.copy(glassType = 2)
            if (part == MiiLook.MUSTACHE && look.mustache == 0) look = look.copy(mustache = 1)
            if (part == MiiLook.BEARD && look.beard == 0) look = look.copy(beard = 2)
            if (part == MiiLook.MOLE) look = look.copy(mole = true)
            val start = System.nanoTime()
            val px = renderer.part(look, focus, 160)
            println("tile $label in ${(System.nanoTime() - start) / 1_000_000} ms")
            png(px, 160, 160, File(out, "tile-$label.png"))
        }
        // A contact sheet of every hairstyle on the blank head.
        val sheet = IntArray(12 * 96 * 6 * 96)
        val blank = MiiLook.of(Mii.blank()).only(MiiLook.HAIR)
        for (i in 0 until 72) {
            val px = renderer.part(blank.copy(hair = i), MiiRenderer.Focus.HEAD, 96, ss = 1)
            val ox = (i % 12) * 96
            val oy = (i / 12) * 96
            for (y in 0 until 96) System.arraycopy(px, y * 96, sheet, (oy + y) * 12 * 96 + ox, 96)
        }
        png(sheet, 12 * 96, 6 * 96, File(out, "sheet-hair.png"))
        // Every eyebrow, eye and face shape as the editor's pickers draw them.
        val plain = MiiLook.of(Mii.blank())
        contactSheet(File(out, "sheet-brows.png"), 8, 24, 128) { renderer.part(plain.only(MiiLook.BROWS).copy(browType = it), MiiRenderer.Focus.BROWS, 128) }
        contactSheet(File(out, "sheet-eyes.png"), 8, 48, 128) { renderer.part(plain.only(MiiLook.EYES).copy(eyeType = it), MiiRenderer.Focus.EYES, 128) }
        contactSheet(File(out, "sheet-faces.png"), 8, 8, 128) { renderer.part(plain.only(MiiLook.HAIR).copy(faceline = it), MiiRenderer.Focus.HEAD, 128) }
        contactSheet(File(out, "sheet-faces-whole.png"), 8, 8, 128) { renderer.head(plain.copy(faceline = it), 128) }
        contactSheet(File(out, "sheet-features.png"), 6, 12, 128) { renderer.part(plain.only(MiiLook.HAIR or MiiLook.FACE_TEX).copy(faceTex = it), MiiRenderer.Focus.HEAD, 128) }
        // A boy and a girl at the average build, then the extremes of height and weight.
        val girl = plain.copy(girl = true, hair = 12)
        val builds = listOf(64 to 64, 0 to 64, 127 to 64, 64 to 0, 64 to 127, 0 to 127, 127 to 0)
        for ((name, who) in listOf("boy" to plain, "girl" to girl)) {
            contactSheet(File(out, "sheet-body-$name.png"), builds.size, builds.size, 160, 300) { renderer.body(who.copy(height = builds[it].first, weight = builds[it].second), 160, 300) }
        }
        contactSheet(File(out, "pair.png"), 2, 2, 200, 300) { renderer.body(if (it == 0) plain else girl, 200, 300) }
        contactSheet(File(out, "pair-large.png"), 2, 2, 420, 640) { renderer.body((if (it == 0) plain else girl).copy(favorite = 0), 420, 640) }
        // Marked as a favourite: red trousers and shoes.
        contactSheet(File(out, "pair-favorite.png"), 2, 2, 200, 300) { renderer.body((if (it == 0) plain else girl).copy(favoriteMii = true), 200, 300) }
        // Shut eyes, for the editor's blink and its happy jump on saving: blinks on top, joy below.
        val them = listOf(plain, base, girl.copy(eyeType = 7))
        contactSheet(File(out, "sheet-eyes-shut.png"), 3, 6, 220, 270) {
            renderer.bust(them[it % 3].copy(eyes = if (it < 3) MiiLook.EYES_BLINK else MiiLook.EYES_HAPPY), 220, 270)
        }
        // The hop after saving: arms hanging, halfway and up, on a boy, a girl and the biggest build.
        val hoppers = listOf(plain, girl, plain.copy(height = 127, weight = 127))
        contactSheet(File(out, "sheet-arms.png"), 3, 9, 200, 300) {
            renderer.body(hoppers[it / 3].copy(eyes = MiiLook.EYES_HAPPY, arms = (it % 3) / 2f), 200, 300)
        }
        contactSheet(File(out, "sheet-bust.png"), 4, 4, 220, 270) {
            val who = if (it % 2 == 0) plain else girl
            renderer.bust(who.copy(weight = if (it < 2) 64 else 127), 220, 270, yaw = if (it == 3) 30f else 0f)
        }
        println("face texture eye centre: ${FaceMask.eyeCenter(base).toList()}")
        for ((archive, index) in listOf(
            RflResources.Archive.EYEBROW to 6, RflResources.Archive.EYE to 2, RflResources.Archive.MOUTH to 23,
            RflResources.Archive.FACE_TEX to 3, RflResources.Archive.GLASS_TEX to 2, RflResources.Archive.MUSTACHE to 1,
        )) {
            val t = res.texture(archive, index)
            png(t.texels, t.width, t.height, File(out, "tex-${archive.name.lowercase()}-$index.png"))
        }
    }

    /** [count] pictures of [pw] x [ph] pixels, [cols] to a row, each on a grey square with a gap. */
    private fun contactSheet(file: File, cols: Int, count: Int, pw: Int, ph: Int = pw, draw: (Int) -> IntArray) {
        val rows = (count + cols - 1) / cols
        val w = cols * (pw + 8)
        val h = rows * (ph + 8)
        val sheet = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for (i in 0 until count) {
            val pic = draw(i)
            val ox = (i % cols) * (pw + 8) + 4
            val oy = (i / cols) * (ph + 8) + 4
            for (y in 0 until ph) for (x in 0 until pw) {
                val c = pic[y * pw + x]
                val a = c ushr 24
                // Over a tile-like grey, so the edges show where a picture is cut.
                fun mix(s: Int) = (s * a + 0xE4 * (255 - a)) / 255
                sheet[(oy + y) * w + ox + x] = (0xFF shl 24) or (mix(c ushr 16 and 0xFF) shl 16) or (mix(c ushr 8 and 0xFF) shl 8) or mix(c and 0xFF)
            }
        }
        png(sheet, w, h, file)
    }

    /** A plain RGBA PNG: unit tests run against android.jar, which has no image encoder. */
    private fun png(px: IntArray, w: Int, h: Int, file: File) {
        val raw = ByteArrayOutputStream()
        for (y in 0 until h) {
            raw.write(0)
            for (x in 0 until w) {
                val c = px[y * w + x]
                raw.write(c ushr 16 and 0xFF); raw.write(c ushr 8 and 0xFF); raw.write(c and 0xFF); raw.write(c ushr 24)
            }
        }
        val out = java.io.DataOutputStream(file.outputStream())
        fun chunk(type: String, data: ByteArray) {
            out.writeInt(data.size)
            val crc = java.util.zip.CRC32()
            val t = type.toByteArray(Charsets.US_ASCII)
            out.write(t); out.write(data)
            crc.update(t); crc.update(data)
            out.writeInt(crc.value.toInt())
        }
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val ihdr = ByteArrayOutputStream()
        java.io.DataOutputStream(ihdr).apply { writeInt(w); writeInt(h); write(byteArrayOf(8, 6, 0, 0, 0)) }
        chunk("IHDR", ihdr.toByteArray())
        val z = ByteArrayOutputStream()
        java.util.zip.DeflaterOutputStream(z).use { it.write(raw.toByteArray()) }
        chunk("IDAT", z.toByteArray())
        chunk("IEND", ByteArray(0))
        out.close()
    }
}
