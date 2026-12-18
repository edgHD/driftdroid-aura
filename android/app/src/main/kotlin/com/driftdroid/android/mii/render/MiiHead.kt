package com.driftdroid.android.mii.render

import com.driftdroid.android.mii.render.RflResources.Archive

/**
 * A Mii's head as shapes to draw, put together the way RVLFaceLib's RFLiInitCharModelRes does:
 * the face line says where the nose, beard and hair attach; the nose and glasses are scaled and
 * moved by their sliders; a flipped parting mirrors the hair, forehead and cap. [opaque] and
 * [translucent] are in RFLDrawOpaCore's and RFLDrawXluCore's order.
 */
internal class MiiHead private constructor(
    val opaque: List<Pair<Mesh, Material>>,
    val translucent: List<Pair<Mesh, Material>>,
    private val mask: Mesh?,
    val nose: FloatArray,
    val glasses: FloatArray,
) {
    fun drawInto(r: Raster, model: FloatArray?) {
        for ((mesh, mat) in opaque) r.draw(mesh, mat, model)
        for ((mesh, mat) in translucent) r.draw(mesh, mat, model)
    }

    /**
     * The point on the head where face-texture coordinate ([u], [v]) (0..1, y down) lands, found
     * through the mask shape's own texture coordinates. Null if it falls off the mask.
     */
    fun maskPoint(u: Float, v: Float): FloatArray? {
        val m = mask ?: return null
        val uv = m.uv ?: return null
        var best: FloatArray? = null
        var bestZ = -Float.MAX_VALUE
        for (t in 0 until m.triangles) {
            val c = t * 3
            val au = uv[c * 2]; val av = uv[c * 2 + 1]
            val bu = uv[c * 2 + 2]; val bv = uv[c * 2 + 3]
            val cu = uv[c * 2 + 4]; val cv = uv[c * 2 + 5]
            val d = (bv - cv) * (au - cu) + (cu - bu) * (av - cv)
            if (d == 0f) continue
            val w0 = ((bv - cv) * (u - cu) + (cu - bu) * (v - cv)) / d
            val w1 = ((cv - av) * (u - cu) + (au - cu) * (v - cv)) / d
            val w2 = 1f - w0 - w1
            if (w0 < -1e-4f || w1 < -1e-4f || w2 < -1e-4f) continue
            val p = FloatArray(3) { k -> w0 * m.pos[c * 3 + k] + w1 * m.pos[c * 3 + 3 + k] + w2 * m.pos[c * 3 + 6 + k] }
            // The front-most hit, in case the mask folds back on itself.
            if (p[2] > bestZ) {
                bestZ = p[2]
                best = p
            }
        }
        return best
    }

    companion object {
        fun build(res: RflResources, look: MiiLook, maskTex: GxTexture): MiiHead {
            val face = RflShape.read(res.file(Archive.FACELINE, look.faceline), textured = true, faceline = true)
            val anchors = face.anchors ?: RflShape.Anchors(floatArrayOf(0f, 24.5f, 26f), FloatArray(3), FloatArray(3))
            val n = anchors.nose
            val skin = RflColors.pick(RflColors.SKIN, look.skin)
            val opaque = ArrayList<Pair<Mesh, Material>>()
            val translucent = ArrayList<Pair<Mesh, Material>>()

            if (look.has(MiiLook.BEARD) && look.beard > 0) {
                RflShape.read(res.file(Archive.BEARD, look.beard), textured = false, transform = true, trans = anchors.beard).mesh?.let {
                    opaque += it to Material(Material.SOLID, RflColors.pick(RflColors.HAIR, look.beardColor))
                }
            }
            val noseScale = 0.4f + 0.175f * look.noseScale
            val noseTrans = floatArrayOf(n[0], n[1] + -1.5f * (look.noseY - 8), n[2])
            if (look.has(MiiLook.NOSE)) {
                RflShape.read(res.file(Archive.NOSE, look.noseType), textured = false, transform = true, scale = noseScale, trans = noseTrans).mesh?.let {
                    opaque += it to Material(Material.SOLID, skin)
                }
            }
            RflShape.read(res.file(Archive.FOREHEAD, look.hair), textured = false, transform = true, trans = anchors.hair, flipX = look.hairFlip).mesh?.let {
                opaque += it to Material(Material.SOLID, skin)
            }
            if (look.has(MiiLook.HAIR)) {
                RflShape.read(res.file(Archive.HAIR, look.hair), textured = false, transform = true, trans = anchors.hair, flipX = look.hairFlip).mesh?.let {
                    opaque += it to Material(Material.SOLID, RflColors.pick(RflColors.HAIR, look.hairColor))
                }
                RflShape.read(res.file(Archive.CAP, look.hair), textured = true, transform = true, trans = anchors.hair, flipX = look.hairFlip).mesh?.let {
                    opaque += it to Material(Material.CAP, RflColors.pick(RflColors.FAVORITE, look.favorite), res.texture(Archive.CAP_TEX, look.hair))
                }
            }
            face.mesh?.let {
                val feature = if (look.has(MiiLook.FACE_TEX)) look.faceTex else 0
                opaque += it to Material(Material.FACE, skin, res.texture(Archive.FACE_TEX, feature))
            }

            val mask = RflShape.read(res.file(Archive.MASK, look.faceline), textured = true).mesh
            mask?.let { translucent += it to Material(Material.MASK, tex = maskTex) }
            if (look.has(MiiLook.NOSE)) {
                RflShape.read(res.file(Archive.NOSELINE, look.noseType), textured = true, transform = true, scale = noseScale, trans = noseTrans).mesh?.let {
                    translucent += it to Material(Material.NOSELINE, tex = res.texture(Archive.NOSELINE_TEX, look.noseType))
                }
            }
            val glassTrans = floatArrayOf(n[0], 5f + n[1] + -1.5f * (look.glassY - 11), 2f + n[2])
            if (look.has(MiiLook.GLASSES) && look.glassType > 0) {
                val scale = 0.15f * look.glassScale + 0.4f
                RflShape.read(res.file(Archive.GLASS, 0), textured = true, transform = true, scale = scale, trans = glassTrans).mesh?.let {
                    translucent += it to Material(
                        Material.GLASSES, RflColors.pick(RflColors.GLASSES, look.glassColor),
                        res.texture(Archive.GLASS_TEX, look.glassType), cull = false,
                    )
                }
            }
            return MiiHead(opaque, translucent, mask, noseTrans, glassTrans)
        }
    }
}
