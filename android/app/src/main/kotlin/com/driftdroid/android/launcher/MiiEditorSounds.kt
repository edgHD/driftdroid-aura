package com.driftdroid.android.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * The Mii editor's sound: a light loop of its own (a vibraphone tune over soft electric-piano
 * chords, an airy pad, a round bass, a shaker and the odd bubble) and a little sound for each
 * choice. All of it is made here from sine waves and noise the first time the editor opens - no
 * recordings ship with the app - and kept in the cache after that.
 *
 * The loop stays quiet if music is already playing on the phone, and pauses if another app starts
 * some. The music and the sounds each have their own switch, remembered (in Settings, and behind the
 * editor's speaker button).
 */
internal class MiiEditorSounds(private val context: Context) {
    enum class Effect { PICK, COLOR, STEP_UP, STEP_DOWN, ON, OFF, FAVORITE_ON, FAVORITE_OFF, BOY, GIRL, TAB, SAVED, WHEEL }

    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val musicAttributes =
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val pool =
        SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
    private val ids = IntArray(Effect.entries.size)
    private var lastStep = 0L
    private var lastWheel = 0L

    @Volatile private var music: ShortArray? = null
    @Volatile private var track: AudioTrack? = null
    private var writer: Thread? = null
    private var focus: AudioFocusRequest? = null
    private var showing = false
    private var fade: Runnable? = null

    @Volatile private var released = false

    /** The loop on or off; remembered. */
    var musicOn: Boolean
        get() = musicOn(context)
        set(value) {
            setMusicOn(context, value)
            if (value) startMusic() else pauseMusic()
        }

    /** The little sounds on or off; remembered. */
    var effectsOn: Boolean
        get() = effectsOn(context)
        set(value) = setEffectsOn(context, value)

    init {
        Thread({ prepare() }, "mii-sounds").apply {
            isDaemon = true
            start()
        }
    }

    /** The editor is on screen: the loop plays (once it's made, if it isn't yet). */
    fun show() {
        showing = true
        startMusic()
    }

    /** The editor is covered or the app left: the loop pauses where it is. */
    fun hide() {
        showing = false
        pauseMusic()
    }

    /** The editor closed for good. A sound still playing (Saved!) gets to finish. */
    fun release() {
        if (released) return
        released = true
        showing = false
        stopMusic()
        main.postDelayed({ pool.release() }, 1500)
    }

    fun play(effect: Effect) {
        if (released || !effectsOn) return
        val now = SystemClock.uptimeMillis()
        if (effect == Effect.STEP_UP || effect == Effect.STEP_DOWN) {
            // A held arrow steps every 45 ms; a tick for each is plenty, but no faster.
            if (now - lastStep < 40) return
            lastStep = now
        }
        if (effect == Effect.WHEEL) {
            // A flung wheel passes rows faster than that: one click per 30 ms reads as a whirr.
            if (now - lastWheel < 30) return
            lastWheel = now
        }
        val id = ids[effect.ordinal]
        if (id != 0) pool.play(id, EFFECT_VOLUME, EFFECT_VOLUME, 1, 0, 1f)
    }

    /** Off the main thread: makes (or finds in the cache) every sound, then starts the loop. */
    private fun prepare() {
        // Below the screen's work, but not so far below that the Mii's pictures starve it.
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        runCatching {
            val dir = File(context.cacheDir, "mii-sounds/$VERSION").apply { mkdirs() }
            for (effect in Effect.entries) {
                val file = File(dir, effect.name.lowercase() + ".wav")
                if (!file.exists()) save(file, wav(Synth.effect(effect)))
                if (released) return
                ids[effect.ordinal] = pool.load(file.path, 1)
            }
            val loopFile = File(dir, "loop.pcm")
            music = read(loopFile) ?: Synth.loop().also { save(loopFile, pcm(it)) }
            main.post { startMusic() }
        }
    }

    private fun startMusic() {
        if (released || !showing || !musicOn) return
        val loop = music ?: return
        // Someone's listening to their own music: leave it be.
        if (audio.isMusicActive) return
        val existing = track
        if (existing != null) {
            if (existing.playState == AudioTrack.PLAYSTATE_PLAYING || !gainFocus()) return
            existing.play()
            fadeIn(existing)
            return
        }
        if (!gainFocus()) return
        val minBuffer = AudioTrack.getMinBufferSize(Synth.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t =
            runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(musicAttributes)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(Synth.RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(max(minBuffer, Synth.RATE / 2 * 2))
                    .build()
            }.getOrNull() ?: return
        track = t
        t.setVolume(0f)
        t.play()
        fadeIn(t)
        writer = Thread({ feed(t, loop) }, "mii-music").apply {
            isDaemon = true
            start()
        }
    }

    /** Round and round the loop. A paused track holds the writer until it plays again. */
    private fun feed(t: AudioTrack, loop: ShortArray) {
        var at = 0
        val chunk = Synth.RATE / 10
        while (!released && track === t) {
            val wrote = t.write(loop, at, min(chunk, loop.size - at))
            if (wrote < 0) break
            at = (at + wrote) % loop.size
        }
    }

    private fun fadeIn(t: AudioTrack) {
        fade?.let { main.removeCallbacks(it) }
        val started = SystemClock.uptimeMillis()
        val step =
            object : Runnable {
                override fun run() {
                    if (track !== t) return
                    val k = ((SystemClock.uptimeMillis() - started) / FADE_MS.toFloat()).coerceIn(0f, 1f)
                    t.setVolume(MUSIC_VOLUME * k * k)
                    if (k < 1f) main.postDelayed(this, 40)
                }
            }
        fade = step
        main.post(step)
    }

    private fun pauseMusic() {
        fade?.let { main.removeCallbacks(it) }
        track?.pause()
        focus?.let { audio.abandonAudioFocusRequest(it) }
    }

    private fun stopMusic() {
        fade?.let { main.removeCallbacks(it) }
        val t = track ?: return
        track = null
        runCatching {
            t.pause()
            t.flush()
            t.stop()
        }
        writer?.join(300)
        writer = null
        runCatching { t.release() }
        focus?.let { audio.abandonAudioFocusRequest(it) }
    }

    private val focusChange =
        AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                // Another app's music or a call: stop, and wait for the editor to be opened again.
                AudioManager.AUDIOFOCUS_LOSS -> pauseMusic()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> track?.pause()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> track?.setVolume(MUSIC_VOLUME * 0.3f)
                AudioManager.AUDIOFOCUS_GAIN ->
                    if (showing && musicOn) {
                        track?.let {
                            it.setVolume(MUSIC_VOLUME)
                            it.play()
                        }
                    }
            }
        }

    private fun gainFocus(): Boolean {
        val request =
            focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(musicAttributes)
                .setOnAudioFocusChangeListener(focusChange, main)
                .build()
                .also { focus = it }
        return audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    // --- Files: written whole to a temporary name, then renamed, so a cut-off write isn't kept ---

    private fun save(file: File, bytes: ByteArray) {
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) tmp.delete()
    }

    private fun pcm(samples: ShortArray): ByteArray {
        val b = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.asShortBuffer().put(samples)
        return b.array()
    }

    private fun read(file: File): ShortArray? {
        if (!file.isFile || file.length() < 2) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val out = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    private fun wav(samples: ShortArray): ByteArray {
        val data = samples.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(Synth.RATE).putInt(Synth.RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        b.asShortBuffer().put(samples)
        return b.array()
    }

    companion object {
        private const val PREFS = "mii_editor"
        private const val KEY_MUSIC = "music"
        private const val KEY_EFFECTS = "effects"

        /** One switch for both, before each had its own: what it was set to is where they start. */
        private const val KEY_BOTH = "sound"

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun musicOn(context: Context): Boolean = prefs(context).let { it.getBoolean(KEY_MUSIC, it.getBoolean(KEY_BOTH, true)) }

        fun effectsOn(context: Context): Boolean = prefs(context).let { it.getBoolean(KEY_EFFECTS, it.getBoolean(KEY_BOTH, true)) }

        fun setMusicOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_MUSIC, on).apply()

        fun setEffectsOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_EFFECTS, on).apply()

        /** Bump when the sounds change, so the cached ones are made again. */
        const val VERSION = "v1"
        const val MUSIC_VOLUME = 0.5f
        const val EFFECT_VOLUME = 0.8f
        const val FADE_MS = 1500
    }
}

/**
 * Makes the sounds. The tune and its chords are this app's own: a bright, easy-going loop in C,
 * 16 bars at 104 beats a minute with a light swing.
 */
internal object Synth {
    const val RATE = 24000
    private const val TABLE = 4096
    private val SINE = FloatArray(TABLE + 1) { sin(2 * PI * it / TABLE).toFloat() }

    /** One partial of a note: a multiple of its pitch, how loud, and how fast it dies away. */
    private class P(val ratio: Double, val level: Float, val decay: Double)

    private val VIBES = arrayOf(P(1.0, 1f, 1.4), P(4.0, 0.22f, 0.12), P(10.0, 0.05f, 0.03))
    private val PIANO = arrayOf(P(1.0, 1f, 0.9), P(2.0, 0.35f, 0.5), P(3.0, 0.12f, 0.15))
    private val PAD = arrayOf(P(1.0, 1f, 1e9), P(1.004, 0.9f, 1e9), P(2.0, 0.2f, 1e9))
    private val BASS = arrayOf(P(1.0, 1f, 0.6), P(2.0, 0.6f, 0.35), P(3.0, 0.3f, 0.2))
    private val BELL = arrayOf(P(1.0, 1f, 0.3), P(2.76, 0.3f, 0.07), P(5.4, 0.1f, 0.025))
    private val TICK = arrayOf(P(1.0, 1f, 0.018), P(2.0, 0.3f, 0.008))

    private fun hz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun sine(cycles: Double): Float {
        val x = (cycles - floor(cycles)) * TABLE
        val i = x.toInt()
        return SINE[i] + (SINE[i + 1] - SINE[i]) * (x - i).toFloat()
    }

    /**
     * Adds a note to [out] at [start] seconds, held [length] then let go over [release]. A [loop]
     * buffer wraps the tail round to its start, so the loop has no seam.
     */
    private fun note(
        out: FloatArray,
        start: Double,
        length: Double,
        freq: Double,
        level: Float,
        partials: Array<P>,
        attack: Double = 0.004,
        release: Double = 0.08,
        tremolo: Float = 0f,
        loop: Boolean = false,
    ) {
        val total = ((length + release) * RATE).toInt()
        val first = (start * RATE).toInt()
        val amps = FloatArray(partials.size) { partials[it].level }
        val falls = FloatArray(partials.size) { exp(-1.0 / (partials[it].decay * RATE)).toFloat() }
        for (k in 0 until total) {
            val t = k.toDouble() / RATE
            var env = if (t < attack) (t / attack).toFloat() else 1f
            if (t > length) env *= (1.0 - (t - length) / release).toFloat().coerceAtLeast(0f)
            var v = 0f
            for (p in partials.indices) {
                v += amps[p] * sine(freq * partials[p].ratio * t)
                amps[p] *= falls[p]
            }
            if (tremolo > 0f) v *= 1f - tremolo * (0.5f + 0.5f * sine(5.5 * t))
            val i = first + k
            if (loop) out[i % out.size] += level * env * v else if (i < out.size) out[i] += level * env * v
        }
    }

    /** A rising glide, like a bubble popping up. */
    private fun bubble(out: FloatArray, start: Double, from: Double, to: Double, length: Double, level: Float, loop: Boolean = false) {
        val total = (length * RATE).toInt()
        val first = (start * RATE).toInt()
        var phase = 0.0
        for (k in 0 until total) {
            val f = k.toDouble() / total
            phase += from * (to / from).pow(f) / RATE
            val env = sin(PI * f).toFloat()
            val i = first + k
            val v = level * env * sine(phase)
            if (loop) out[i % out.size] += v else if (i < out.size) out[i] += v
        }
    }

    /** A short burst of brightened noise: a shaker, or the click of a tab. */
    private fun noise(out: FloatArray, start: Double, decay: Double, level: Float, random: Random, loop: Boolean = false) {
        val total = (decay * 5 * RATE).toInt()
        val first = (start * RATE).toInt()
        var last = 0f
        for (k in 0 until total) {
            val n = random.nextFloat() * 2f - 1f
            val v = (n - last) * 0.5f * level * exp(-k / (decay * RATE)).toFloat()
            last = n
            val i = first + k
            if (loop) out[i % out.size] += v else if (i < out.size) out[i] += v
        }
    }

    private fun toPcm(mix: FloatArray, peak: Float): ShortArray {
        var top = 1e-6f
        for (v in mix) top = max(top, abs(v))
        val gain = peak / top
        return ShortArray(mix.size) { (mix[it] * gain * 32767f).toInt().coerceIn(-32768, 32767).toShort() }
    }

    // --- The loop ---

    private const val BPM = 104.0
    private const val SWING = 0.07
    private const val BEATS = 64

    private fun at(beat: Double): Double {
        val whole = floor(beat)
        val frac = beat - whole
        return (whole + if (abs(frac - 0.5) < 1e-6) 0.5 + SWING else frac) * 60.0 / BPM
    }

    private fun span(beats: Double): Double = beats * 60.0 / BPM

    // Chords, voiced round middle C, with the bass note under each.
    private val C = intArrayOf(55, 59, 60, 64) to 48
    private val AM = intArrayOf(55, 57, 60, 64) to 45
    private val DM = intArrayOf(57, 60, 62, 65) to 50
    private val G7SUS = intArrayOf(55, 60, 62, 65) to 43
    private val G7 = intArrayOf(55, 59, 62, 65) to 43
    private val F = intArrayOf(57, 60, 64, 65) to 41
    private val EM = intArrayOf(55, 59, 62, 64) to 40
    private val A7 = intArrayOf(55, 57, 61, 64) to 45
    private val C6 = intArrayOf(55, 57, 60, 64) to 48

    /** Each bar's chords: (chord, beats). */
    private val BARS: List<List<Pair<Pair<IntArray, Int>, Double>>> =
        listOf(
            listOf(C to 4.0), listOf(AM to 4.0), listOf(DM to 4.0), listOf(G7SUS to 2.0, G7 to 2.0),
            listOf(C to 4.0), listOf(F to 4.0), listOf(EM to 2.0, A7 to 2.0), listOf(DM to 2.0, G7 to 2.0),
            listOf(C to 4.0), listOf(AM to 4.0), listOf(DM to 4.0), listOf(G7 to 4.0),
            listOf(EM to 4.0), listOf(A7 to 4.0), listOf(DM to 2.0, G7 to 2.0), listOf(C6 to 4.0),
        )

    /** The tune: beat it starts on, beats it lasts, note. */
    private val TUNE: Array<DoubleArray> =
        arrayOf(
            doubleArrayOf(0.5, .5, 76.0), doubleArrayOf(1.0, .5, 79.0), doubleArrayOf(1.5, 1.0, 83.0), doubleArrayOf(2.5, .5, 81.0), doubleArrayOf(3.0, 1.0, 79.0),
            doubleArrayOf(4.0, .5, 76.0), doubleArrayOf(4.5, .5, 72.0), doubleArrayOf(5.0, .5, 76.0), doubleArrayOf(5.5, 1.5, 81.0), doubleArrayOf(7.0, .5, 79.0), doubleArrayOf(7.5, .5, 76.0),
            doubleArrayOf(8.0, 1.0, 77.0), doubleArrayOf(9.0, .5, 81.0), doubleArrayOf(9.5, .5, 84.0), doubleArrayOf(10.0, .5, 83.0), doubleArrayOf(10.5, .5, 81.0), doubleArrayOf(11.0, 1.0, 77.0),
            doubleArrayOf(12.0, 1.5, 79.0), doubleArrayOf(13.5, .5, 77.0), doubleArrayOf(14.0, .5, 74.0), doubleArrayOf(14.5, .5, 71.0), doubleArrayOf(15.0, 1.0, 74.0),
            doubleArrayOf(16.5, .5, 72.0), doubleArrayOf(17.0, .5, 76.0), doubleArrayOf(17.5, .5, 79.0), doubleArrayOf(18.0, 1.0, 84.0), doubleArrayOf(19.0, .5, 83.0), doubleArrayOf(19.5, .5, 79.0),
            doubleArrayOf(20.0, 1.5, 81.0), doubleArrayOf(21.5, .5, 79.0), doubleArrayOf(22.0, .5, 77.0), doubleArrayOf(22.5, .5, 76.0), doubleArrayOf(23.0, 1.0, 77.0),
            doubleArrayOf(24.0, .5, 79.0), doubleArrayOf(24.5, .5, 76.0), doubleArrayOf(25.0, 1.0, 71.0), doubleArrayOf(26.0, .5, 73.0), doubleArrayOf(26.5, .5, 76.0), doubleArrayOf(27.0, 1.0, 79.0),
            doubleArrayOf(28.0, .5, 77.0), doubleArrayOf(28.5, .5, 76.0), doubleArrayOf(29.0, 1.0, 74.0), doubleArrayOf(30.0, .5, 71.0), doubleArrayOf(30.5, .5, 74.0), doubleArrayOf(31.0, 1.0, 79.0),
            doubleArrayOf(32.5, .5, 76.0), doubleArrayOf(33.0, .5, 79.0), doubleArrayOf(33.5, 1.0, 83.0), doubleArrayOf(34.5, .5, 84.0), doubleArrayOf(35.0, 1.0, 86.0),
            doubleArrayOf(36.0, .5, 84.0), doubleArrayOf(36.5, .5, 81.0), doubleArrayOf(37.0, 1.0, 76.0), doubleArrayOf(38.0, .5, 79.0), doubleArrayOf(38.5, 1.5, 81.0),
            doubleArrayOf(40.0, .5, 77.0), doubleArrayOf(40.5, .5, 81.0), doubleArrayOf(41.0, 1.0, 86.0), doubleArrayOf(42.0, .5, 84.0), doubleArrayOf(42.5, .5, 81.0), doubleArrayOf(43.0, 1.0, 77.0),
            doubleArrayOf(44.0, .5, 79.0), doubleArrayOf(44.5, .5, 83.0), doubleArrayOf(45.0, .5, 86.0), doubleArrayOf(45.5, 1.0, 84.0), doubleArrayOf(46.5, .5, 83.0), doubleArrayOf(47.0, 1.0, 79.0),
            doubleArrayOf(48.0, 1.5, 83.0), doubleArrayOf(49.5, .5, 79.0), doubleArrayOf(50.0, 1.0, 76.0), doubleArrayOf(51.0, .5, 74.0), doubleArrayOf(51.5, .5, 76.0),
            doubleArrayOf(52.0, .5, 73.0), doubleArrayOf(52.5, .5, 76.0), doubleArrayOf(53.0, 1.0, 81.0), doubleArrayOf(54.0, .5, 79.0), doubleArrayOf(54.5, .5, 76.0), doubleArrayOf(55.0, 1.0, 73.0),
            doubleArrayOf(56.0, .5, 74.0), doubleArrayOf(56.5, .5, 77.0), doubleArrayOf(57.0, 1.0, 81.0), doubleArrayOf(58.0, .5, 79.0), doubleArrayOf(58.5, .5, 77.0), doubleArrayOf(59.0, 1.0, 74.0),
            doubleArrayOf(60.0, 1.0, 76.0), doubleArrayOf(61.0, .5, 74.0), doubleArrayOf(61.5, 1.5, 72.0),
        )

    fun loop(): ShortArray {
        val out = FloatArray((span(BEATS.toDouble()) * RATE).toInt())
        val random = Random(7)
        var beat = 0.0
        for ((bar, chords) in BARS.withIndex()) {
            for ((chord, beats) in chords) {
                val (notes, root) = chord
                // An airy pad under everything, the length of the chord.
                for (n in notes) note(out, at(beat), span(beats), hz(n + 12), 0.022f, PAD, attack = 0.45, release = 0.6, loop = true)
                // Electric piano on the beat and just after the second, bossa style.
                for (hit in doubleArrayOf(0.0, 1.5, 2.5)) {
                    if (hit >= beats) continue
                    val loud = if (hit == 0.0) 0.07f else 0.05f
                    for (n in notes) note(out, at(beat + hit), span(min(1.0, beats - hit)), hz(n), loud, PIANO, release = 0.15, loop = true)
                }
                // A round bass: the root, then the fifth.
                note(out, at(beat), span(1.4), hz(root), 0.2f, BASS, attack = 0.006, release = 0.06, loop = true)
                if (beats >= 4.0) note(out, at(beat + 2.0), span(0.9), hz(root + 7), 0.16f, BASS, attack = 0.006, release = 0.06, loop = true)
                beat += beats
            }
            // A few bubbles to end every fourth bar.
            if (bar % 4 == 3) {
                val end = (bar + 1) * 4.0
                bubble(out, at(end - 0.75), 520.0, 1150.0, 0.07, 0.05f, loop = true)
                bubble(out, at(end - 0.5), 700.0, 1500.0, 0.07, 0.045f, loop = true)
                bubble(out, at(end - 0.25), 610.0, 1320.0, 0.07, 0.04f, loop = true)
            }
        }
        // Shaker on every eighth (the off-beats a little louder), a soft click on two and four.
        for (e in 0 until BEATS * 2) {
            val b = e / 2.0
            noise(out, at(b), 0.012, if (e % 2 == 1) 0.06f else 0.035f, random, loop = true)
            if (e % 4 == 2) note(out, at(b), 0.01, 1650.0, 0.05f, TICK, release = 0.02, loop = true)
        }
        for (n in TUNE) note(out, at(n[0]), span(n[1]) * 0.9, hz(n[2].toInt()), 0.22f, VIBES, release = 0.5, tremolo = 0.18f, loop = true)
        return toPcm(out, 0.8f)
    }

    // --- The effects ---

    fun effect(effect: MiiEditorSounds.Effect): ShortArray {
        val out = FloatArray(RATE * 9 / 10)
        val random = Random(effect.ordinal + 11)
        var peak = 0.7f
        when (effect) {
            MiiEditorSounds.Effect.PICK -> {
                note(out, 0.0, 0.05, hz(84), 0.45f, BELL)
                note(out, 0.055, 0.12, hz(91), 0.45f, BELL, release = 0.2)
            }
            MiiEditorSounds.Effect.COLOR -> {
                bubble(out, 0.0, 520.0, 1250.0, 0.09, 0.5f)
                note(out, 0.07, 0.1, hz(88), 0.3f, BELL, release = 0.2)
            }
            MiiEditorSounds.Effect.STEP_UP -> {
                note(out, 0.0, 0.02, 1900.0, 0.5f, TICK, release = 0.03)
                peak = 0.4f
            }
            MiiEditorSounds.Effect.STEP_DOWN -> {
                note(out, 0.0, 0.02, 1450.0, 0.5f, TICK, release = 0.03)
                peak = 0.4f
            }
            MiiEditorSounds.Effect.ON -> {
                note(out, 0.0, 0.05, hz(88), 0.4f, BELL)
                note(out, 0.06, 0.1, hz(93), 0.4f, BELL, release = 0.2)
            }
            MiiEditorSounds.Effect.OFF -> {
                note(out, 0.0, 0.05, hz(93), 0.35f, BELL)
                note(out, 0.06, 0.1, hz(88), 0.35f, BELL, release = 0.2)
                peak = 0.55f
            }
            MiiEditorSounds.Effect.FAVORITE_ON -> {
                intArrayOf(84, 88, 91, 96).forEachIndexed { i, n -> note(out, i * 0.045, 0.08, hz(n), 0.35f, BELL, release = 0.3) }
                bubble(out, 0.18, 900.0, 2200.0, 0.12, 0.15f)
            }
            MiiEditorSounds.Effect.FAVORITE_OFF -> {
                note(out, 0.0, 0.06, hz(91), 0.35f, BELL)
                note(out, 0.07, 0.15, hz(84), 0.35f, BELL, release = 0.25)
                peak = 0.55f
            }
            MiiEditorSounds.Effect.BOY -> {
                note(out, 0.0, 0.07, hz(67), 0.5f, PIANO, release = 0.1)
                note(out, 0.08, 0.15, hz(74), 0.5f, PIANO, release = 0.2)
            }
            MiiEditorSounds.Effect.GIRL -> {
                note(out, 0.0, 0.06, hz(83), 0.4f, BELL)
                note(out, 0.065, 0.15, hz(88), 0.4f, BELL, release = 0.25)
            }
            MiiEditorSounds.Effect.TAB -> {
                noise(out, 0.0, 0.004, 0.4f, random)
                note(out, 0.0, 0.008, 2600.0, 0.3f, TICK, release = 0.015)
                peak = 0.3f
            }
            MiiEditorSounds.Effect.WHEEL -> {
                // A soft wooden click, lower and shorter than an arrow's tick.
                noise(out, 0.0, 0.003, 0.25f, random)
                note(out, 0.0, 0.012, 1150.0, 0.45f, TICK, release = 0.02)
                peak = 0.28f
            }
            MiiEditorSounds.Effect.SAVED -> {
                intArrayOf(72, 76, 79).forEachIndexed { i, n -> note(out, i * 0.07, 0.07, hz(n), 0.3f, VIBES, release = 0.15) }
                for (n in intArrayOf(84, 88, 91)) note(out, 0.24, 0.35, hz(n), 0.25f, VIBES, release = 0.25, tremolo = 0.15f)
            }
        }
        // Trim the silence after it.
        var end = out.size
        while (end > 1 && abs(out[end - 1]) < 1e-4f) end--
        return toPcm(out.copyOf(min(out.size, end + RATE / 100)), peak)
    }
}
