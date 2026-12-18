package com.driftdroid.android.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.driftdroid.android.T
import com.driftdroid.android.ui.Icon
import com.driftdroid.android.ui.IconDrawable
import com.driftdroid.android.ui.Lx
import kotlin.math.abs
import kotlin.math.max

/** Square cells, [columns] to a row, [gapPx] apart. */
internal class FixedGrid(context: Context, private val columns: Int, private val gapPx: Int) : ViewGroup(context) {
    private var cell = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        cell = max(1, (width - gapPx * (columns - 1)) / columns)
        val spec = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        val rows = (childCount + columns - 1) / columns
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rows * cell + max(0, rows - 1) * gapPx + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = paddingLeft + (i % columns) * (cell + gapPx)
            val y = paddingTop + (i / columns) * (cell + gapPx)
            getChildAt(i).layout(x, y, x + cell, y + cell)
        }
    }
}

/**
 * A part picker a page at a time: [columns] x [rows] choices, with arrows and the page number under
 * them, and a sideways swipe to turn the page. [make] builds the view for choice i; [update]
 * refreshes one already on screen (its picture, whether it's picked).
 */
@SuppressLint("ViewConstructor")
internal class PartPager(
    context: Context,
    private val count: Int,
    private val columns: Int,
    rows: Int,
    private val make: (Int) -> View,
    private val update: (View, Int) -> Unit,
) : LinearLayout(context) {
    private val perPage = columns * rows
    private val pages = (count + perPage - 1) / perPage
    var page = 0
        private set
    private val swipe = SwipeFrame(context)
    private val cells = FixedGrid(context, columns, Lx.dp(context, 8f))
    private val pageLabel = Lx.text(context, "", 13f, Lx.MUTED, Lx.CONDENSED, 1)
    private val prev = Lx.iconButton(context, Icon.ARROW_LEFT, "Previous page", sizeDp = 36f) { goTo(page - 1) }
    private val next = Lx.iconButton(context, Icon.ARROW_RIGHT, "Next page", sizeDp = 36f) { goTo(page + 1) }

    init {
        orientation = VERTICAL
        swipe.addView(cells, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(swipe, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (pages > 1) {
            val footer = Lx.hbox(context, Gravity.CENTER)
            footer.addView(prev)
            pageLabel.gravity = Gravity.CENTER
            footer.addView(pageLabel, Lx.lp(context, 84f, -2f))
            footer.addView(next)
            addView(footer, Lx.lp(context, top = 8f))
        }
        show()
    }

    fun pageOf(index: Int): Int = (index / perPage).coerceIn(0, max(0, pages - 1))

    fun goTo(target: Int) {
        val p = target.coerceIn(0, max(0, pages - 1))
        if (p == page && cells.childCount > 0) return
        page = p
        show()
    }

    /** Refreshes the choices on screen. */
    fun refresh() {
        for (i in 0 until cells.childCount) update(cells.getChildAt(i), page * perPage + i)
    }

    private fun show() {
        cells.removeAllViews()
        val from = page * perPage
        for (i in from until minOf(count, from + perPage)) {
            val v = make(i)
            cells.addView(v)
            update(v, i)
        }
        pageLabel.text = T("%s of %s").format(page + 1, pages)
        Lx.setEnabled(prev, page > 0)
        Lx.setEnabled(next, page < pages - 1)
    }

    /** Takes a sideways swipe over from the tiles under the finger and turns the page with it. */
    private inner class SwipeFrame(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var swiping = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    swiping = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - downX
                    if (pages > 1 && abs(dx) > slop * 2 && abs(dx) > abs(ev.y - downY) * 1.5f) {
                        swiping = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if ((ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) && swiping) {
                swiping = false
                val dx = ev.x - downX
                if (ev.actionMasked == MotionEvent.ACTION_UP && abs(dx) > width / 6f) goTo(if (dx < 0) page + 1 else page - 1)
                return true
            }
            return swiping || ev.actionMasked == MotionEvent.ACTION_DOWN
        }
    }
}

/**
 * One thing the move pad can change by a [step] each way: what the two buttons show and say, the
 * label between them, and the value with its limits.
 */
internal class Axis(
    val label: String,
    val lessIcon: Icon,
    val lessLabel: String,
    val moreIcon: Icon,
    val moreLabel: String,
    val min: Int,
    val max: Int,
    val get: () -> Int,
    val set: (Int) -> Unit,
    val step: Int = 1,
)

/**
 * The move pad beside the Mii: a row per [Axis] - a button each way with its name between - that
 * repeats while held, so a long press glides a part across the face. A [Toggle] adds one plain
 * button (flip the parting).
 */
internal class MovePad(context: Context, private val onChange: () -> Unit) : LinearLayout(context) {
    class Toggle(val icon: Icon, val label: String, val action: () -> Unit)

    private class Row(val axis: Axis, val less: View, val more: View)

    private val rows = ArrayList<Row>()
    private val handler = Handler(Looper.getMainLooper())

    init {
        orientation = VERTICAL
    }

    fun set(axes: List<Axis>, toggle: Toggle? = null) {
        removeAllViews()
        rows.clear()
        for (axis in axes) {
            val row = Lx.hbox(context)
            val less = button(axis.lessIcon, axis.lessLabel) { step(axis, -axis.step) }
            val more = button(axis.moreIcon, axis.moreLabel) { step(axis, axis.step) }
            row.addView(less)
            val name = Lx.label(context, axis.label, Lx.MUTED, 10.5f)
            name.gravity = Gravity.CENTER
            row.addView(name, Lx.lp(context, 0f, -2f, 1f, start = 4f, end = 4f))
            row.addView(more)
            addView(row, Lx.lp(context, top = if (rows.isEmpty()) 0f else 6f))
            rows += Row(axis, less, more)
        }
        if (toggle != null) {
            val b = Lx.button(context, toggle.label, Lx.Tone.SECONDARY, toggle.icon, compact = true) { toggle.action() }
            addView(b, Lx.lp(context, top = if (rows.isEmpty()) 0f else 8f))
        }
        sync()
    }

    /** Greys out a button once its value is at the end of its range. */
    fun sync() {
        for (r in rows) {
            val v = r.axis.get()
            Lx.setEnabled(r.less, v > r.axis.min)
            Lx.setEnabled(r.more, v < r.axis.max)
        }
    }

    fun stop() = handler.removeCallbacksAndMessages(null)

    private fun step(axis: Axis, by: Int): Boolean {
        val v = axis.get()
        val n = (v + by).coerceIn(axis.min, axis.max)
        if (n == v) return false
        axis.set(n)
        onChange()
        sync()
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun button(icon: Icon, label: String, action: () -> Boolean): View {
        val b = ImageView(context)
        b.setImageDrawable(IconDrawable(icon, Lx.TEXT))
        val p = Lx.dp(context, 9f)
        b.setPadding(p, p, p, p)
        b.background = Lx.pressable(context, Lx.SURFACE_HI, 10f)
        b.contentDescription = T(label)
        b.layoutParams = LayoutParams(Lx.dp(context, 46f), Lx.dp(context, 40f))
        b.isClickable = true
        b.isFocusable = true
        // A tap moves one step; holding keeps stepping, faster after a moment.
        val repeat = object : Runnable {
            var count = 0

            override fun run() {
                if (!b.isPressed || !b.isEnabled) return
                if (!action()) return
                count++
                handler.postDelayed(this, if (count > 6) 45L else 110L)
            }
        }
        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!v.isEnabled) return@setOnTouchListener false
                    v.isPressed = true
                    action()
                    repeat.count = 0
                    handler.postDelayed(repeat, 380L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    handler.removeCallbacks(repeat)
                }
                MotionEvent.ACTION_MOVE -> if (e.x < 0 || e.y < 0 || e.x > v.width || e.y > v.height) {
                    v.isPressed = false
                    handler.removeCallbacks(repeat)
                }
            }
            true
        }
        // Keyboard and gamepad: a click is one step.
        b.setOnClickListener { action() }
        return b
    }
}

/** A slim slider on one line: name, track, value. [sync] moves it when the pad changes the value. */
internal class CompactSlider(context: Context, private val axis: Axis, private val onChange: () -> Unit) : LinearLayout(context) {
    private val seek = SeekBar(context)
    private val value: TextView = Lx.display(context, "", 15f, Lx.TEXT)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Lx.dp(context, 40f)
        addView(Lx.text(context, T(axis.label), 13.5f, Lx.TEXT, Lx.MEDIUM, 1), Lx.lp(context, 78f, -2f))
        seek.max = axis.max - axis.min
        seek.progressTintList = ColorStateList.valueOf(Lx.ACCENT)
        seek.progressBackgroundTintList = ColorStateList.valueOf(Lx.LINE)
        seek.thumbTintList = ColorStateList.valueOf(Lx.TEXT)
        seek.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    axis.set(axis.min + progress)
                    value.text = (axis.min + progress).toString()
                    onChange()
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}

                override fun onStopTrackingTouch(bar: SeekBar) {}
            },
        )
        addView(seek, Lx.lp(context, 0f, -2f, 1f))
        value.gravity = Gravity.END
        addView(value, Lx.lp(context, 30f, -2f))
        contentDescription = T(axis.label)
        sync()
    }

    fun sync() {
        val v = axis.get()
        seek.progress = (v - axis.min).coerceIn(0, axis.max - axis.min)
        value.text = v.toString()
    }
}

/** A row of round colour swatches, the picked one ringed. Scrolls sideways if it doesn't fit. */
internal class Swatches(
    context: Context,
    private val palette: IntArray,
    private val get: () -> Int,
    private val pick: (Int) -> Unit,
    names: List<String>? = null,
) : HorizontalScrollView(context) {
    private val dots = ArrayList<FrameLayout>()

    init {
        isHorizontalScrollBarEnabled = false
        val row = Lx.hbox(context)
        palette.forEachIndexed { i, color ->
            val dot = FrameLayout(context)
            val check = ImageView(context)
            val light = android.graphics.Color.luminance(color) > 0.45f
            check.setImageDrawable(IconDrawable(Icon.CHECK, if (light) Lx.BG else Lx.TEXT))
            dot.addView(check, FrameLayout.LayoutParams(Lx.dp(context, 18f), Lx.dp(context, 18f), Gravity.CENTER))
            dot.contentDescription = names?.getOrNull(i)?.let { T(it) } ?: T("Colour %s").format(i + 1)
            dot.setOnClickListener {
                pick(i)
                sync()
            }
            dots += dot
            row.addView(dot, Lx.lp(context, 40f, 40f, end = if (i < palette.size - 1) 10f else 0f))
        }
        addView(row)
        sync()
    }

    fun sync() {
        val current = get()
        dots.forEachIndexed { i, d ->
            val on = i == current
            val shape = GradientDrawable()
            shape.shape = GradientDrawable.OVAL
            shape.setColor(palette[i])
            shape.setStroke(Lx.dp(context, if (on) 3f else 1f), if (on) Lx.TEXT else Lx.alpha(Lx.TEXT, 0.14f))
            d.background = shape
            d.getChildAt(0).visibility = if (on) View.VISIBLE else View.GONE
        }
    }
}
