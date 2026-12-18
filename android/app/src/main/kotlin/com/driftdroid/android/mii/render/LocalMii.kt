package com.driftdroid.android.mii.render

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.LruCache
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.driftdroid.android.ui.Icon
import com.driftdroid.android.ui.IconDrawable
import com.driftdroid.android.ui.Lx
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Mii renderer on the phone: one copy of the parts library for the whole app (read the first
 * time a picture is asked for), background threads to draw on, and a cache of part pictures.
 */
internal object LocalMii {
    @Volatile
    private var renderer: MiiRenderer? = null
    private val lock = Any()

    /** Whether the game files with the parts library are on this device. Cheap. */
    fun available(context: Context): Boolean = renderer != null || RflResources.present(context.filesDir)

    /** The renderer, reading the library on first use. Blocks: call it off the main thread. */
    fun renderer(context: Context): MiiRenderer? {
        renderer?.let { return it }
        synchronized(lock) {
            renderer?.let { return it }
            val res = RflResources.load(context.applicationContext.filesDir) ?: return null
            return MiiRenderer(res).also { renderer = it }
        }
    }

    private fun threads(name: String) = ThreadFactory { r -> Thread(r, name).apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }

    /** The big picture: one at a time, so a quick run of changes never piles up. */
    val preview: ExecutorService = Executors.newSingleThreadExecutor(threads("mii-preview"))

    /** Part pictures. */
    val tiles: ExecutorService = Executors.newFixedThreadPool(2, threads("mii-tiles"))

    /** Part pictures already drawn, by what's in them; about 24 MB. */
    val tileCache =
        object : LruCache<Any, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: Any, value: Bitmap): Int = value.byteCount
        }
}

/**
 * A Mii drawn live from its own data: head and shoulders, as the Wii's editor shows it while the
 * face is worked on, or ([body]) the whole Mii standing. Every [show] redraws it on a background
 * thread; while one drawing is under way, later changes wait and only the newest is drawn next, so
 * it keeps up with a held button or a dragged slider. Drag sideways to turn it; double-tap to face
 * it forwards again.
 *
 * While [idle], it stands like a Mii in the Wii's editor: it sways a little from the feet,
 * breathes, and blinks now and then. [celebrate] shuts its eyes with joy and has it hop. The
 * movement moves the finished picture, so it costs no redrawing; a blink is one more picture, drawn
 * when the Mii has been left alone a moment. With animations off in the phone's settings, it
 * stands still.
 */
@SuppressLint("ViewConstructor")
internal class MiiRenderView(context: Context) : View(context) {
    var body = false
        set(value) {
            if (field == value) return
            field = value
            yaw = 0f
            request()
        }

    /** The editor is on screen: the Mii moves a little and blinks. */
    var idle = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                nextBlink = SystemClock.uptimeMillis() + blinkGap()
                invalidate()
            }
        }

    /** Called on the main thread if the parts library can't be read after all. */
    var onUnavailable: (() -> Unit)? = null

    /** One picture to draw: the look, the turn, body or bust, and its size. */
    private data class Shot(val look: MiiLook, val yaw: Float, val body: Boolean, val w: Int, val h: Int)

    private var look: MiiLook? = null
    private var yaw = 0f
    private var frame: Bitmap? = null
    private var frameShot: Shot? = null
    private var frameFinal = false
    private var frameAt = 0L
    private var busy = false
    private var again = false
    private var dragging = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val started = SystemClock.uptimeMillis()
    private val random = java.util.Random()

    // A blink: the same picture with the eyes shut, shown for a moment.
    private var blink: Bitmap? = null
    private var blinkShot: Shot? = null
    private var blinkBusy = false
    private var nextBlink = 0L
    private var blinkUntil = 0L

    /**
     * A hop for joy, drawn ahead: the Mii with its eyes shut in three poses (arms down, halfway,
     * up) and its shadow apart, so the shadow stays on the floor. [top] is the first row with any
     * of the Mii in it, for how high it can hop without leaving the picture.
     */
    private class Joy(val look: MiiLook, val poses: List<Bitmap>, val shadow: Bitmap, val top: Int)

    private var joy: Joy? = null
    private var joyReady: Joy? = null
    private var joyFor: MiiLook? = null
    private var joyStart = 0L
    private var joyDone: (() -> Unit)? = null
    private var joyWaiting: (() -> Unit)? = null

    private val gestures =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                    if (!dragging && abs(dx) < abs(dy)) return false
                    if (!dragging) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    yaw = (yaw - dx / max(1, width) * 200f).coerceIn(-80f, 80f)
                    request()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    yaw = 0f
                    request()
                    return true
                }
            },
        )

    init {
        contentDescription = "Mii"
    }

    fun show(look: MiiLook) {
        // Nothing in the picture changed (the name was typed, say): keep the one on screen.
        if (look == this.look && (frame != null || busy)) return
        this.look = look
        request()
    }

    /** Starts drawing the hop for the Mii as it is now, so [celebrate] can start without a wait. */
    fun prepareJoy() {
        val l = look ?: return
        if (width == 0 || height == 0 || !ValueAnimator.areAnimatorsEnabled()) return
        if (joyFor != l) drawJoy(l)
    }

    /**
     * The Mii shuts its eyes with joy and hops, arms up while it's in the air (the whole Mii,
     * facing forwards); [onDone] runs once it has landed and beamed a moment. Straight away if it
     * can't be shown.
     */
    fun celebrate(onDone: () -> Unit) {
        val l = look
        if (l == null || width == 0 || height == 0 || !ValueAnimator.areAnimatorsEnabled()) {
            onDone()
            return
        }
        body = true
        yaw = 0f
        joyWaiting = onDone
        if (joyReady?.look == l) startJoy() else if (joyFor != l) drawJoy(l)
    }

    private fun drawJoy(l: MiiLook) {
        joyFor = l
        joyReady = null
        val s = shot(l.copy(eyes = MiiLook.EYES_HAPPY), 0f, true)
        val app = context.applicationContext
        LocalMii.preview.execute {
            val made =
                runCatching {
                    val r = LocalMii.renderer(app) ?: return@runCatching null
                    val poses = ARM_POSES.map { r.body(s.look.copy(arms = it), s.w, s.h, 0f, 2, MiiRenderer.FIGURE) }
                    val down = poses.first()
                    val top = down.indices.firstOrNull { (down[it] ushr 24) != 0 }?.div(s.w) ?: 0
                    val shadow = r.body(s.look, s.w, s.h, 0f, 2, MiiRenderer.SHADOW)
                    Joy(l, poses.map { bitmap(it, s) }, bitmap(shadow, s), top)
                }.getOrNull()
            post {
                if (joyFor != l) return@post
                if (made == null) {
                    joyFor = null
                    joyWaiting?.invoke()
                    joyWaiting = null
                    return@post
                }
                joyReady = made
                if (joyWaiting != null) startJoy()
            }
        }
    }

    private fun startJoy() {
        val done = joyWaiting ?: return
        joyWaiting = null
        joy = joyReady
        joyStart = SystemClock.uptimeMillis()
        joyDone = done
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        request()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (joy != null) return true
        val handled = gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (dragging) {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                request() // once more at full quality
            }
        }
        return handled || super.onTouchEvent(event)
    }

    /** What to draw for [l] at this view's size: up to ~560-640 pixels, and the view scales it. */
    private fun shot(l: MiiLook, turn: Float, asBody: Boolean): Shot {
        val scale = min(1f, (if (asBody) 640f else 560f) / max(width, height))
        val w = max(1, (width * scale).toInt())
        val h = max(1, (height * scale).toInt())
        if (asBody) return Shot(l, turn, true, w, h)
        // A bust is taller than it is wide: never draw it wider than that, or it only adds empty space.
        val hw = min(w, (h * MiiRenderer.BUST_ASPECT).toInt())
        val hh = min(h, (w / MiiRenderer.BUST_ASPECT).toInt().coerceAtLeast(hw))
        return Shot(l, turn, false, hw, hh)
    }

    private fun bitmap(px: IntArray, s: Shot): Bitmap = Bitmap.createBitmap(px, s.w, s.h, Bitmap.Config.ARGB_8888)

    private fun render(r: MiiRenderer, s: Shot, ss: Int): Bitmap =
        bitmap(if (s.body) r.body(s.look, s.w, s.h, s.yaw, ss) else r.bust(s.look, s.w, s.h, s.yaw, ss), s)

    private fun request() {
        val l = look ?: return
        if (width == 0 || height == 0) return
        if (busy) {
            again = true
            return
        }
        busy = true
        again = false
        val s = shot(l, yaw, body)
        val ss = if (dragging) 1 else 2
        val app = context.applicationContext
        LocalMii.preview.execute {
            val bitmap =
                runCatching {
                    val r = LocalMii.renderer(app) ?: return@runCatching null
                    render(r, s, ss)
                }.getOrNull()
            post {
                busy = false
                if (bitmap != null) {
                    frame = bitmap
                    frameShot = s
                    frameFinal = ss == 2
                    frameAt = SystemClock.uptimeMillis()
                    invalidate()
                } else if (look != null) {
                    onUnavailable?.invoke()
                }
                if (again) request()
            }
        }
    }

    /** The picture on screen with its eyes shut, drawn once for each picture the Mii is left at. */
    private fun requestBlink() {
        val s = frameShot ?: return
        if (blinkBusy || busy || s == blinkShot) return
        blinkBusy = true
        val app = context.applicationContext
        LocalMii.preview.execute {
            val bitmap =
                runCatching {
                    val r = LocalMii.renderer(app) ?: return@runCatching null
                    render(r, s.copy(look = s.look.copy(eyes = MiiLook.EYES_BLINK)), 2)
                }.getOrNull()
            post {
                blinkBusy = false
                if (bitmap != null) {
                    blink = bitmap
                    blinkShot = s
                }
            }
        }
    }

    /** 2.5 to 6 seconds, like a person's. */
    private fun blinkGap(): Long = 2500L + random.nextInt(3500)

    private fun fit(b: Bitmap) {
        val scale = min(width.toFloat() / b.width, height.toFloat() / b.height)
        val w = b.width * scale
        val h = b.height * scale
        dst.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        joy?.let {
            drawHop(canvas, it, now)
            return
        }
        var b = frame ?: return
        val moving = idle && ValueAnimator.areAnimatorsEnabled()
        if (moving && !dragging) {
            if (now >= nextBlink) {
                val ready = blink != null && blinkShot == frameShot && frameFinal
                when {
                    ready -> {
                        blinkUntil = now + BLINK_MS
                        // Now and then two in a row.
                        nextBlink = now + if (random.nextInt(5) == 0) BLINK_MS + 160L else blinkGap()
                    }
                    // Just changed: wait until it's been left alone a moment before drawing a blink.
                    !frameFinal || busy || now - frameAt < SETTLE_MS -> nextBlink = now + SETTLE_MS
                    else -> {
                        requestBlink()
                        nextBlink = now + 300L
                    }
                }
            }
            if (now < blinkUntil && blinkShot == frameShot) b = blink ?: b
        }
        fit(b)
        if (!moving) {
            canvas.drawBitmap(b, null, dst, paint)
            return
        }
        // A slow lean from the feet (a shear, so the feet stay put and the head sways) and a breath.
        val t = (now - started) / 1000f
        val lean = sin(2.0 * PI * t / SWAY_S).toFloat() * (if (body) BODY_LEAN else BUST_LEAN)
        val breath = sin(2.0 * PI * t / BREATH_S).toFloat()
        val cx = dst.centerX()
        val base = if (body) dst.bottom - dst.height() * FEET else dst.bottom
        canvas.save()
        canvas.translate(cx, base)
        canvas.skew(lean, 0f)
        canvas.scale(1f - 0.004f * breath, 1f + 0.009f * breath)
        canvas.translate(-cx, -base)
        canvas.drawBitmap(b, null, dst, paint)
        canvas.restore()
        postInvalidateOnAnimation()
    }

    /**
     * The hop: a crouch, up and down, a smaller second hop, then it beams a moment. It stretches
     * as it leaves the ground and lands, and squashes as it crouches and lands; the arms go up as
     * it rises and come down as it lands; its shadow stays on the floor, smaller and fainter the
     * higher it is.
     */
    private fun drawHop(canvas: Canvas, j: Joy, now: Long) {
        val down = j.poses.first()
        fit(down)
        val p = (now - joyStart).toFloat()
        var lift = 0f
        var stretch = 0f // + taller and thinner, - squashed
        when {
            p < 100f -> stretch = -0.07f * ease(p / 100f)
            p < 440f -> {
                val u = (p - 100f) / 340f
                lift = 4f * u * (1f - u)
                stretch = 0.05f * abs(1f - 2f * u)
            }
            p < 520f -> stretch = -0.07f * sin(PI.toFloat() * (p - 440f) / 80f)
            p < 760f -> {
                val u = (p - 520f) / 240f
                lift = 0.45f * 4f * u * (1f - u)
                stretch = 0.03f * abs(1f - 2f * u)
            }
            p < 840f -> stretch = -0.04f * sin(PI.toFloat() * (p - 760f) / 80f)
        }
        val scale = dst.height() / down.height
        val headroom = dst.top + j.top * scale - Lx.dp(context, 2f)
        val jump = min(dst.height() * 0.13f, headroom).coerceAtLeast(dst.height() * 0.05f)
        val cx = dst.centerX()
        val feet = dst.bottom - dst.height() * FEET
        val k = 1f - 0.35f * lift
        shade.alpha = (255 * (1f - 0.45f * lift)).toInt()
        canvas.save()
        canvas.scale(k, k, cx, feet)
        canvas.drawBitmap(j.shadow, null, dst, shade)
        canvas.restore()
        // Arms halfway up just off the ground and on the way down, all the way up near the top.
        val figure = j.poses[when {
            lift > 0.5f -> 2
            lift > 0.12f -> 1
            else -> 0
        }]
        canvas.save()
        canvas.translate(0f, -lift * jump)
        canvas.scale(1f - 0.6f * stretch, 1f + stretch, cx, feet)
        canvas.drawBitmap(figure, null, dst, paint)
        canvas.restore()
        if (p >= JOY_MS) {
            val done = joyDone
            joyDone = null
            joy = null
            done?.invoke()
            invalidate()
        } else {
            postInvalidateOnAnimation()
        }
    }

    private fun ease(x: Float): Float = 1f - (1f - x) * (1f - x)

    private companion object {
        const val BLINK_MS = 130L

        /** How long a picture is left alone before its blink is drawn. */
        const val SETTLE_MS = 700L

        /** One lean there and back, and one breath, in seconds. */
        const val SWAY_S = 3.8
        const val BREATH_S = 2.6

        /** How far the lean goes: the head moves this much of its height above the feet. */
        const val BODY_LEAN = 0.022f
        const val BUST_LEAN = 0.014f

        /** Where the soles are, up from the bottom of a whole-body picture. */
        const val FEET = 0.05f

        /** The whole hop, with its moment of beaming after landing. */
        const val JOY_MS = 1350f

        /** The arms for the hop: hanging, halfway, up. */
        val ARM_POSES = listOf(0f, 0.5f, 1f)
    }
}

/**
 * One choice in a part picker: that part alone on a blank head, drawn in the background and kept
 * in [LocalMii.tileCache]. Outlined green with a tick when it's the one the Mii has.
 */
internal class RenderTile(context: Context, caption: String? = null) : FrameLayout(context) {
    private val image = ImageView(context)
    private val check = ImageView(context)
    private val number = Lx.text(context, "", 15f, Lx.FAINT, Lx.CONDENSED, 1)

    @Volatile
    private var token: Any? = null

    /** What's on the tile, or being drawn for it. */
    private var shown: Any? = null

    init {
        background = Lx.pressable(context, Lx.SURFACE_HI, 10f)
        Lx.clipRounded(this, 10f)
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        number.gravity = Gravity.CENTER
        addView(number, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (caption != null) {
            val label = Lx.label(context, caption, Lx.TEXT, 10f)
            label.gravity = Gravity.CENTER
            label.setPadding(0, Lx.dp(context, 3f), 0, Lx.dp(context, 3f))
            label.setBackgroundColor(Lx.alpha(Lx.BG, 0.6f))
            addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
        check.setImageDrawable(IconDrawable(Icon.CHECK, Lx.ACCENT_TEXT))
        val p = Lx.dp(context, 2f)
        check.setPadding(p, p, p, p)
        check.background = Lx.rounded(context, Lx.ACCENT, 4f)
        check.visibility = View.GONE
        addView(check, LayoutParams(Lx.dp(context, 18f), Lx.dp(context, 18f), Gravity.TOP or Gravity.END).apply {
            setMargins(0, Lx.dp(context, 4f), Lx.dp(context, 4f), 0)
        })
    }

    fun setPicked(picked: Boolean) {
        foreground = if (picked) Lx.rounded(context, 0, 10f, Lx.ACCENT, 2.5f) else null
        check.visibility = if (picked) View.VISIBLE else View.GONE
        isSelected = picked
    }

    /** Just a number, for when there are no game files to draw from. */
    fun showNumber(text: String) {
        token = null
        shown = null
        image.setImageDrawable(null)
        number.text = text
    }

    /**
     * [look] close up at [focus], [px] pixels square. Asking again for the picture already there
     * (or on its way) does nothing; a new one replaces the old when it's ready, without a blank.
     */
    fun show(look: MiiLook, focus: MiiRenderer.Focus, px: Int) {
        val key = Triple(look, focus, px)
        if (key == shown) return
        shown = key
        number.text = ""
        LocalMii.tileCache.get(key)?.let {
            token = null
            image.setImageBitmap(it)
            return
        }
        val mine = Any()
        token = mine
        val app = context.applicationContext
        LocalMii.tiles.execute {
            // Paged away or redrawn before its turn came: skip it.
            if (token !== mine) return@execute
            val bitmap =
                runCatching {
                    val r = LocalMii.renderer(app) ?: return@runCatching null
                    Bitmap.createBitmap(r.part(look, focus, px), px, px, Bitmap.Config.ARGB_8888)
                }.getOrNull() ?: return@execute
            LocalMii.tileCache.put(key, bitmap)
            post { if (token === mine) image.setImageBitmap(bitmap) }
        }
    }
}
