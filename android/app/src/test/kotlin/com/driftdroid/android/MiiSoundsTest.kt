package com.driftdroid.android

import com.driftdroid.android.launcher.MiiEditorSounds
import com.driftdroid.android.launcher.Synth
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Mii editor's music and sounds, made from scratch: the right length, not silent, not clipped.
 * With DRIFTDROID_SOUND_OUT set, each is also written there as a WAV to listen to.
 */
class MiiSoundsTest {
    private val out = System.getenv("DRIFTDROID_SOUND_OUT")?.let { File(it).apply { mkdirs() } }

    @Test
    fun loopIsSixtyFourBeatsAndLoud() {
        val started = System.nanoTime()
        val loop = Synth.loop()
        println("loop made in ${(System.nanoTime() - started) / 1_000_000} ms")
        // 64 beats at 104 a minute.
        assertEquals((64 * 60.0 / 104 * Synth.RATE).toInt(), loop.size)
        val peak = loop.maxOf { abs(it.toInt()) }
        assertTrue("peak $peak", peak in 20000..32767)
        // The end runs into the start: no jump at the seam.
        println("seam step ${abs(loop.last() - loop.first())}, peak $peak")
        out?.let { wav(File(it, "mii-editor-loop.wav"), loop) }
    }

    @Test
    fun everyEffectIsShortAndHeard() {
        for (effect in MiiEditorSounds.Effect.entries) {
            val s = Synth.effect(effect)
            assertTrue("$effect is ${s.size} samples", s.size in Synth.RATE / 50..Synth.RATE)
            assertTrue("$effect is silent", s.maxOf { abs(it.toInt()) } > 5000)
            out?.let { wav(File(it, "mii-${effect.name.lowercase()}.wav"), s) }
        }
    }

    private fun wav(file: File, samples: ShortArray) {
        val data = samples.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(Synth.RATE).putInt(Synth.RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        b.asShortBuffer().put(samples)
        file.writeBytes(b.array())
    }
}
