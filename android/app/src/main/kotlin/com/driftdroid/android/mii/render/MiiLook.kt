package com.driftdroid.android.mii.render

import com.driftdroid.android.mii.Mii

/**
 * Everything about a Mii that shows in a picture, and which of its parts to draw. Being a data
 * class it compares by value, so a picture can be reused for as long as nothing in it changed.
 *
 * Field names follow RVLFaceLib's RFLiCharInfo; [of] fills them from a [Mii]. [parts] lets an
 * editor show one part on a blank head: a face with just these eyes, just this nose.
 */
internal data class MiiLook(
    val faceline: Int,
    val skin: Int,
    val faceTex: Int,
    val hair: Int,
    val hairColor: Int,
    val hairFlip: Boolean,
    val browType: Int,
    val browColor: Int,
    val browScale: Int,
    val browRotate: Int,
    val browX: Int,
    val browY: Int,
    val eyeType: Int,
    val eyeColor: Int,
    val eyeScale: Int,
    val eyeRotate: Int,
    val eyeX: Int,
    val eyeY: Int,
    val noseType: Int,
    val noseScale: Int,
    val noseY: Int,
    val mouthType: Int,
    val mouthColor: Int,
    val mouthScale: Int,
    val mouthY: Int,
    val glassType: Int,
    val glassColor: Int,
    val glassScale: Int,
    val glassY: Int,
    val mustache: Int,
    val beard: Int,
    val beardColor: Int,
    val mustacheScale: Int,
    val mustacheY: Int,
    val mole: Boolean,
    val moleScale: Int,
    val moleX: Int,
    val moleY: Int,
    val favorite: Int,
    val height: Int = 64,
    val weight: Int = 64,
    /** A girl's Mii wears a tunic; a boy's a shirt and trousers. */
    val girl: Boolean = false,
    /** Marked as a favourite: red trousers. */
    val favoriteMii: Boolean = false,
    /** [EYES_OPEN], or shut for a blink ([EYES_BLINK]) or a happy moment ([EYES_HAPPY]). */
    val eyes: Int = EYES_OPEN,
    /** How far the arms are raised for a moment: 0 hanging at the Wii's angle, 1 up in a cheer. */
    val arms: Float = 0f,
    val parts: Int = ALL,
) {
    fun has(part: Int): Boolean = parts and part != 0

    /** Only [keep] of the parts drawn: the rest of the head stays blank. */
    fun only(keep: Int): MiiLook = copy(parts = keep)

    /** The mask-texture fields alone: two looks with the same key share one face texture. */
    val maskKey: List<Any>
        get() = listOf(
            parts and MASK_PARTS,
            browType, browColor, browScale, browRotate, browX, browY,
            eyeType, eyeColor, eyeScale, eyeRotate, eyeX, eyeY, eyes,
            mouthType, mouthColor, mouthScale, mouthY,
            mustache, beardColor, mustacheScale, mustacheY,
            mole, moleScale, moleX, moleY,
        )

    companion object {
        const val HAIR = 1
        const val BROWS = 2
        const val EYES = 4
        const val NOSE = 8
        const val MOUTH = 16
        const val GLASSES = 32
        const val BEARD = 64
        const val MUSTACHE = 128
        const val MOLE = 256
        const val FACE_TEX = 512
        const val ALL = 1023
        const val NONE = 0
        const val MASK_PARTS = BROWS or EYES or MOUTH or MUSTACHE or MOLE

        const val EYES_OPEN = 0

        /** Lids down: a soft line curving down, as in a blink. */
        const val EYES_BLINK = 1

        /** Shut tight with joy: arches, like a smile turned up. */
        const val EYES_HAPPY = 2

        fun of(m: Mii, parts: Int = ALL): MiiLook =
            MiiLook(
                faceline = m.faceShape,
                skin = m.skinColor,
                faceTex = m.facialFeature,
                hair = m.hairType,
                hairColor = m.hairColor,
                hairFlip = m.hairFlipped,
                browType = m.browType,
                browColor = m.browColor,
                browScale = m.browSize,
                browRotate = m.browRotation,
                browX = m.browSpacing,
                browY = m.browVertical,
                eyeType = m.eyeType,
                eyeColor = m.eyeColor,
                eyeScale = m.eyeSize,
                eyeRotate = m.eyeRotation,
                eyeX = m.eyeSpacing,
                eyeY = m.eyeVertical,
                noseType = m.noseType,
                noseScale = m.noseSize,
                noseY = m.noseVertical,
                mouthType = m.lipType,
                mouthColor = m.lipColor,
                mouthScale = m.lipSize,
                mouthY = m.lipVertical,
                glassType = m.glassesType,
                glassColor = m.glassesColor,
                glassScale = m.glassesSize,
                glassY = m.glassesVertical,
                mustache = m.mustacheType,
                beard = m.beardType,
                beardColor = m.facialHairColor,
                mustacheScale = m.mustacheSize,
                mustacheY = m.mustacheVertical,
                mole = m.moleOn,
                moleScale = m.moleSize,
                moleX = m.moleHorizontal,
                moleY = m.moleVertical,
                favorite = m.favoriteColor,
                height = m.height,
                weight = m.weight,
                girl = m.isGirl,
                favoriteMii = m.isFavorite,
                parts = parts,
            )
    }
}

/**
 * RVLFaceLib's own colours (RFL_Model.c and RFLi_Config.h), as opaque ARGB. Swatches use these
 * too, so the colour picked is the colour drawn.
 */
internal object RflColors {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    val SKIN = intArrayOf(rgb(240, 216, 196), rgb(255, 188, 128), rgb(216, 136, 80), rgb(255, 176, 144), rgb(152, 80, 48), rgb(82, 46, 28))

    /** Hair, and also eyebrows and facial hair: all three share one palette. */
    val HAIR = intArrayOf(
        rgb(30, 26, 24), rgb(56, 32, 21), rgb(85, 38, 23), rgb(112, 64, 36),
        rgb(114, 114, 120), rgb(73, 54, 26), rgb(122, 89, 40), rgb(193, 159, 100),
    )
    val GLASSES = intArrayOf(rgb(16, 16, 16), rgb(96, 56, 16), rgb(152, 24, 16), rgb(32, 48, 96), rgb(144, 88, 0), rgb(96, 88, 80))
    val FAVORITE = intArrayOf(
        rgb(184, 64, 48), rgb(240, 120, 40), rgb(248, 216, 32), rgb(128, 200, 40),
        rgb(0, 116, 40), rgb(32, 72, 152), rgb(64, 160, 216), rgb(232, 96, 120),
        rgb(112, 44, 168), rgb(72, 56, 24), rgb(224, 224, 224), rgb(24, 24, 20),
    )

    /** The iris: the eye texture's blue channel is tinted with this. */
    val EYE = intArrayOf(rgb(0, 0, 0), rgb(124, 128, 128), rgb(112, 80, 64), rgb(112, 110, 64), rgb(88, 104, 184), rgb(72, 128, 104))

    /** Lips: the mouth texture's red channel takes [MOUTH] and its green [MOUTH_DARK]. */
    val MOUTH = intArrayOf(rgb(190, 78, 38), rgb(216, 48, 40), rgb(207, 68, 71))
    val MOUTH_DARK = intArrayOf(rgb(113, 42, 4), rgb(120, 21, 16), rgb(126, 37, 40))
    val MOLE = rgb(18, 15, 15)

    fun pick(palette: IntArray, index: Int): Int = palette[index.coerceIn(0, palette.size - 1)]
}
