package com.driftdroid.android.mii.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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

/** Width over height of the space a head needs, any hairstyle: see [MiiRenderer.head]. */
private const val HEAD_ASPECT = 40f / 47f

/**
 * A Mii drawn live from its own data: the head, or ([body]) the whole Mii standing. Every [show]
 * redraws it on a background thread; while one drawing is under way, later changes wait and only
 * the newest is drawn next, so it keeps up with a held button or a dragged slider. Drag sideways to
 * turn it; double-tap to face it forwards again.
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

    /** Called on the main thread if the parts library can't be read after all. */
    var onUnavailable: (() -> Unit)? = null

    private var look: MiiLook? = null
    private var yaw = 0f
    private var frame: Bitmap? = null
    private var busy = false
    private var again = false
    private var dragging = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()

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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        request()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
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

    private fun request() {
        val l = look ?: return
        if (width == 0 || height == 0) return
        if (busy) {
            again = true
            return
        }
        busy = true
        again = false
        // Draw at up to ~560 pixels and let the view scale: plenty sharp, and quick.
        val scale = min(1f, (if (body) 640f else 560f) / max(width, height))
        val w = max(1, (width * scale).toInt())
        val h = max(1, (height * scale).toInt())
        // A head is taller than it is wide: never draw it wider than that, or it only adds empty space.
        val hw = min(w, (h * HEAD_ASPECT).toInt())
        val hh = min(h, (w / HEAD_ASPECT).toInt().coerceAtLeast(hw))
        val turn = yaw
        val asBody = body
        val ss = if (dragging) 1 else 2
        val app = context.applicationContext
        LocalMii.preview.execute {
            val bitmap =
                runCatching {
                    val r = LocalMii.renderer(app) ?: return@runCatching null
                    if (asBody) {
                        Bitmap.createBitmap(r.body(l, w, h, turn, ss), w, h, Bitmap.Config.ARGB_8888)
                    } else {
                        Bitmap.createBitmap(r.head(l, hw, hh, turn, 0f, ss), hw, hh, Bitmap.Config.ARGB_8888)
                    }
                }.getOrNull()
            post {
                busy = false
                if (bitmap != null) {
                    frame = bitmap
                    invalidate()
                } else if (look != null) {
                    onUnavailable?.invoke()
                }
                if (again) request()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val b = frame ?: return
        val scale = min(width.toFloat() / b.width, height.toFloat() / b.height)
        val w = b.width * scale
        val h = b.height * scale
        dst.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        canvas.drawBitmap(b, null, dst, paint)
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
