package com.driftdroid.android.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Scroller
import com.driftdroid.android.T
import com.driftdroid.android.ui.Icon
import com.driftdroid.android.ui.IconDrawable
import com.driftdroid.android.ui.Lx
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Square cells, [columns] to a row, [gapPx] apart. With a [maxHeight] for [fitRows] rows, the cells
 * shrink (down to [leastCell]) so those rows fit in it, and the grid centres.
 */
internal class FixedGrid(context: Context, private val columns: Int, private val gapPx: Int) : ViewGroup(context) {
    private var cell = 0
    private var inset = 0
    var maxHeight = Int.MAX_VALUE
    var fitRows = 0
    var leastCell = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        cell = max(1, (width - gapPx * (columns - 1)) / columns)
        if (fitRows > 0 && maxHeight < Int.MAX_VALUE) {
            val byHeight = (maxHeight - paddingTop - paddingBottom - gapPx * (fitRows - 1)) / fitRows
            cell = max(1, min(cell, max(leastCell, byHeight)))
        }
        inset = max(0, (width - columns * cell - (columns - 1) * gapPx) / 2)
        val spec = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        val rows = (childCount + columns - 1) / columns
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rows * cell + max(0, rows - 1) * gapPx + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = paddingLeft + inset + (i % columns) * (cell + gapPx)
            val y = paddingTop + (i / columns) * (cell + gapPx)
            getChildAt(i).layout(x, y, x + cell, y + cell)
        }
    }
}

/**
 * A part picker a page at a time: [columns] x [rows] choices, with arrows and the page number under
 * them, and a sideways swipe to turn the page. [make] builds the view for choice i; [update]
 * refreshes one already on screen (its picture, whether it's picked). Given a [maxHeight], the
 * choices shrink so a whole page and its arrows fit in it: one screen, no scrolling.
 */
@SuppressLint("ViewConstructor")
internal class PartPager(
    context: Context,
    private val count: Int,
    private val columns: Int,
    private val rows: Int,
    private val make: (Int) -> View,
    private val update: (View, Int) -> Unit,
) : LinearLayout(context) {
    /** The most height the page and its arrows may take, worked out as it's measured; null for no limit. */
    var maxHeight: (() -> Int)? = null

    private var footer: View? = null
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
            this.footer = footer
        }
        // A picker with fewer choices than a page fits only the rows it has.
        cells.fitRows = minOf(rows, (count + columns - 1) / columns)
        cells.leastCell = Lx.dp(context, LEAST_CELL)
        show()
    }

    companion object {
        /** The smallest a choice may shrink to, in dp. */
        const val LEAST_CELL = 48f

        /** The room the page arrows take under the choices, in dp: the buttons and the space above them. */
        const val FOOTER = 44f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = maxHeight?.invoke() ?: 0
        cells.maxHeight =
            if (limit <= 0) {
                Int.MAX_VALUE
            } else {
                val under = footer?.let {
                    it.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                    it.measuredHeight + ((it.layoutParams as? MarginLayoutParams)?.topMargin ?: 0)
                } ?: 0
                limit - under
            }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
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

/** A ScrollView that knows how tall its window is while its content is measured, so content can fit one screen. */
internal class FitScroll(context: Context) : android.widget.ScrollView(context) {
    var viewport = 0
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            viewport = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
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
 * repeats while held, so a long press glides a part across the face (and, on a long range like
 * height, speeds up after a moment). A [Toggle] adds one plain
 * button (flip the parting).
 */
internal class MovePad(context: Context, private val onChange: (direction: Int) -> Unit) : LinearLayout(context) {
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
            val long = axis.max - axis.min > LONG_RANGE
            val less = button(axis.lessIcon, axis.lessLabel, long) { step(axis, -axis.step * it) }
            val more = button(axis.moreIcon, axis.moreLabel, long) { step(axis, axis.step * it) }
            row.addView(less)
            val name = Lx.label(context, axis.label, Lx.MUTED, 10.5f)
            name.gravity = Gravity.CENTER
            // Smaller rather than cut off ("UP/DO...") where the column is narrow.
            name.setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, TypedValue.COMPLEX_UNIT_SP)
            row.addView(name, Lx.lp(context, 0f, 40f, 1f, start = 4f, end = 4f))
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
        onChange(if (by > 0) 1 else -1)
        sync()
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun button(icon: Icon, label: String, long: Boolean, action: (Int) -> Boolean): View {
        val b = ImageView(context)
        b.setImageDrawable(IconDrawable(icon, Lx.TEXT))
        val p = Lx.dp(context, 9f)
        b.setPadding(p, p, p, p)
        b.background = Lx.pressable(context, Lx.SURFACE_HI, 10f)
        b.contentDescription = T(label)
        b.layoutParams = LayoutParams(Lx.dp(context, 46f), Lx.dp(context, 40f))
        b.isClickable = true
        b.isFocusable = true
        // A tap moves one step; holding keeps stepping, faster after a moment, and on a long range
        // several steps at a time after that.
        val repeat = object : Runnable {
            var count = 0

            override fun run() {
                if (!b.isPressed || !b.isEnabled) return
                if (!action(if (long && count > 12) 3 else 1)) return
                count++
                handler.postDelayed(this, if (count > 6) 45L else 110L)
            }
        }
        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!v.isEnabled) return@setOnTouchListener false
                    v.isPressed = true
                    action(1)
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
        b.setOnClickListener { action(1) }
        return b
    }

    private companion object {
        /** Ranges wider than this (height, weight) take bigger steps once held for a while. */
        const val LONG_RANGE = 60
    }
}

/**
 * Round colour swatches, the picked one ringed, in as many rows as the room allows: a grid when they
 * all fit (rows evenly filled - six in four columns are two rows of three). When they nearly fit,
 * they shrink a little until they do; only when even that's not enough do the rows that fit slide
 * sideways, faded at the cut edge and turned to keep the picked colour in view.
 */
internal class Swatches(
    context: Context,
    private val palette: IntArray,
    private val get: () -> Int,
    private val pick: (Int) -> Unit,
    names: List<String>? = null,
) : HorizontalScrollView(context) {
    private val dots = ArrayList<FrameLayout>()
    private val fullSize = Lx.dp(context, 34f)
    private val leastSize = Lx.dp(context, 26f)
    private var size = fullSize
    private var gap = gapFor(fullSize)
    private val grid = Grid()
    private var revealed = -1

    /** One row's height at full size: the room they ask for. */
    val rowHeight: Int get() = fullSize

    init {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(Lx.dp(context, 28f))
        palette.forEachIndexed { i, color ->
            val dot = FrameLayout(context)
            val check = ImageView(context)
            val light = android.graphics.Color.luminance(color) > 0.45f
            check.setImageDrawable(IconDrawable(Icon.CHECK, if (light) Lx.BG else Lx.TEXT))
            dot.addView(check, FrameLayout.LayoutParams(Lx.dp(context, 16f), Lx.dp(context, 16f), Gravity.CENTER))
            dot.contentDescription = names?.getOrNull(i)?.let { T(it) } ?: T("Colour %s").format(i + 1)
            dot.setOnClickListener {
                pick(i)
                sync()
            }
            dots += dot
            grid.addView(dot)
        }
        addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        sync()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val n = palette.size
        val room = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 4 else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val tall = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 4 else MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
        // The biggest swatches (full size down to the least) at which every colour fits - or, if
        // those leave a row short (3 + 3 + 2), a little smaller ones that fill every row (4 + 4).
        var pick = -1
        var rows = 1
        var s = fullSize
        while (s >= leastSize) {
            val need = rowsAt(s, n, room, tall)
            if (need > 0) {
                if (pick < 0) {
                    pick = s
                    rows = need
                    if (n % need == 0) break
                } else if (n % need == 0) {
                    pick = s
                    rows = need
                    break
                }
                if (s < pick * 85 / 100) break
            }
            s--
        }
        if (pick < 0) {
            // They don't fit even small: full size, in the rows there's room for, sliding.
            pick = fullSize
            rows = max(1, (tall + gapFor(fullSize)) / (fullSize + gapFor(fullSize))).coerceAtMost(n)
        }
        val perRow = (n + rows - 1) / rows
        if (perRow != grid.perRow || pick != size) {
            grid.perRow = perRow
            size = pick
            gap = gapFor(pick)
            revealed = -1
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** How many rows all [n] take at size [s] in [room] x [tall]: 0 if they don't fit. */
    private fun rowsAt(s: Int, n: Int, room: Int, tall: Int): Int {
        val g = gapFor(s)
        val across = max(1, (room + g) / (s + g))
        val down = max(1, (tall + g) / (s + g))
        val need = (n + across - 1) / across
        return if (need <= down) need else 0
    }

    /** The space between swatches, in step with their size. */
    private fun gapFor(s: Int): Int = (s * 8 + 17) / 34

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        reveal(get(), smooth = false)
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
        if (isLaidOut) reveal(current, smooth = true)
    }

    /** Slides the picked colour into view if it's past the edge. */
    private fun reveal(index: Int, smooth: Boolean) {
        if (index == revealed || index !in palette.indices || width == 0) return
        revealed = index
        val x = (index % grid.perRow) * (size + gap)
        if (x >= scrollX && x + size <= scrollX + width) return
        val to = (x - (width - size) / 2).coerceAtLeast(0)
        if (smooth) smoothScrollTo(to, 0) else scrollTo(to, 0)
    }

    private inner class Grid : ViewGroup(context) {
        var perRow = 1

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
            for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
            val rows = (childCount + perRow - 1) / perRow
            setMeasuredDimension(perRow * size + (perRow - 1) * gap, rows * size + max(0, rows - 1) * gap)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in 0 until childCount) {
                val x = (i % perRow) * (size + gap)
                val y = (i / perRow) * (size + gap)
                getChildAt(i).layout(x, y, x + size, y + size)
            }
        }
    }
}

/**
 * The top of the editor on a phone held upright: the Mii on the left, [stageHeight] tall; its name
 * and the move pad on the right; and the open tab's [colors] in the room left under the pad, in as
 * many rows as fit there (sliding sideways if they still don't all fit). With no room there for even
 * one row, they go under the Mii instead, in one sliding row across the whole width.
 */
@SuppressLint("ViewConstructor")
internal class MiiTop(
    context: Context,
    private val stage: View,
    private val side: View,
    private val colors: LinearLayout,
    private val stageHeight: Int,
) : ViewGroup(context) {
    private val gap = Lx.dp(context, 12f)
    private var beside = true

    init {
        addView(stage)
        addView(side)
        addView(colors)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - paddingLeft - paddingRight
        val stageWidth = ((inner - gap) * STAGE_SHARE).toInt()
        val sideWidth = inner - gap - stageWidth
        stage.measure(exactly(stageWidth), exactly(stageHeight))
        side.measure(exactly(sideWidth), UNSPECIFIED)
        var height = max(stageHeight, side.measuredHeight)
        if (colors.visibility != View.GONE) {
            val room = stageHeight - side.measuredHeight - gap
            beside = room >= least(colors, sideWidth)
            if (beside) {
                colors.measure(exactly(sideWidth), MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST))
            } else {
                colors.measure(exactly(inner), MeasureSpec.makeMeasureSpec(least(colors, inner), MeasureSpec.AT_MOST))
                height += gap + colors.measuredHeight
            }
        }
        setMeasuredDimension(width, height + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val x = paddingLeft
        val y = paddingTop
        stage.layout(x, y, x + stage.measuredWidth, y + stage.measuredHeight)
        val sideX = x + stage.measuredWidth + gap
        side.layout(sideX, y, sideX + side.measuredWidth, y + side.measuredHeight)
        if (colors.visibility == View.GONE) return
        val (cx, cy) = if (beside) sideX to y + side.measuredHeight + gap else x to y + max(stageHeight, side.measuredHeight) + gap
        colors.layout(cx, cy, cx + colors.measuredWidth, cy + colors.measuredHeight)
    }

    /** The height [box] needs to show its labels and one row of each set of swatches. */
    private fun least(box: LinearLayout, width: Int): Int {
        var h = box.paddingTop + box.paddingBottom
        for (i in 0 until box.childCount) {
            val v = box.getChildAt(i)
            if (v.visibility == View.GONE) continue
            val lp = v.layoutParams as? MarginLayoutParams
            h += (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
            h += if (v is Swatches) v.rowHeight else v.run { measure(exactly(width), UNSPECIFIED); measuredHeight }
        }
        return h
    }

    private fun exactly(px: Int) = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)

    private companion object {
        /** The Mii's share of the width; the pad and colours get the rest. */
        const val STAGE_SHARE = 1.1f / 2.1f
        val UNSPECIFIED = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    }
}

/**
 * A wheel of choices, like a phone's clock or date picker: the picked one in the band in the
 * middle, two either side of it fading out. Drag or fling it and it settles on the nearest; tap one
 * above or below to bring it to the middle. [onPick] hears every choice made on the wheel itself
 * (by finger, keys, mouse wheel or TalkBack), not those [setItems] and [select] make.
 */
@SuppressLint("ViewConstructor")
internal class Wheel(context: Context, private val label: String, private val onPick: (Int) -> Unit) : View(context) {
    private var items: List<String> = emptyList()
    private val row = Lx.dp(context, 40f).toFloat()
    private val inset = Lx.dp(context, 6f).toFloat()
    private val radius = Lx.dp(context, 10f).toFloat()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bandRect = RectF()
    private val scroller = Scroller(context)
    private val config = ViewConfiguration.get(context)
    private var tracker: VelocityTracker? = null

    /** Item i is in the middle when this is i rows. */
    private var offset = 0f
    private var picked = 0
    private var centred = 0
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false

    val value: Int get() = picked

    /** Each time a new choice passes through the band (for a click). */
    var onTick: (() -> Unit)? = null

    init {
        isFocusable = true
        isClickable = true
        background = Lx.rounded(context, Lx.SURFACE, 12f)
    }

    /** New choices with [index] picked: the wheel rolls there (or jumps, without [animate]). */
    fun setItems(items: List<String>, index: Int, animate: Boolean = true) {
        this.items = items
        picked = index.coerceIn(0, max(0, items.size - 1))
        describe()
        if (animate) {
            roll(picked)
        } else {
            scroller.forceFinished(true)
            offset = picked * row
            centred = picked
            invalidate()
        }
    }

    /** Rolls to [index]. */
    fun select(index: Int) = setItems(items, index)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(Lx.dp(context, 120f), widthMeasureSpec), (row * SHOWN).roundToInt())

    override fun onDraw(canvas: Canvas) {
        val mid = height / 2f
        bandRect.set(inset, mid - row / 2f, width - inset, mid + row / 2f)
        band.style = Paint.Style.FILL
        band.color = Lx.SURFACE_HI
        canvas.drawRoundRect(bandRect, radius, radius, band)
        if (isFocused) {
            band.style = Paint.Style.STROKE
            band.strokeWidth = Lx.dp(context, 2f).toFloat()
            band.color = Lx.ACCENT
            canvas.drawRoundRect(bandRect, radius, radius, band)
        }
        if (items.isEmpty()) return
        val room = width - inset * 4f
        val first = max(0, floor((offset - mid) / row).toInt())
        val last = min(items.size - 1, ceil((offset + mid) / row).toInt())
        for (i in first..last) {
            val y = mid + i * row - offset
            val away = abs(y - mid) / row
            val inBand = away < 0.5f
            text.typeface = if (inBand) Lx.MEDIUM else Typeface.DEFAULT
            text.textSize = sp(15f + 3f * (1f - away).coerceIn(0f, 1f))
            val w = text.measureText(items[i])
            if (w > room) text.textSize *= room / w
            text.color = Lx.alpha(if (inBand) Lx.TEXT else Lx.MUTED, (1f - away / 2.8f).coerceIn(0.12f, 1f))
            canvas.drawText(items[i], width / 2f, y - (text.descent() + text.ascent()) / 2f, text)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled || items.isEmpty()) return false
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                // Up and down turn the wheel, not the page around it.
                parent?.requestDisallowInterceptTouchEvent(true)
                downY = e.y
                lastY = e.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.y - downY) > config.scaledTouchSlop) dragging = true
                if (dragging) {
                    offset = (offset - (e.y - lastY)).coerceIn(0f, (items.size - 1) * row)
                    tick()
                    invalidate()
                }
                lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    t.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                    val v = t.yVelocity
                    if (abs(v) > config.scaledMinimumFlingVelocity) fling(-v) else roll(nearest())
                } else {
                    // A tap: the row under the finger comes to the middle.
                    val rows = ((e.y - height / 2f) / row).roundToInt()
                    roll((nearest() + rows).coerceIn(0, items.size - 1))
                    performClick()
                }
                release()
            }
            MotionEvent.ACTION_CANCEL -> {
                roll(nearest())
                release()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        offset = scroller.currY.toFloat()
        tick()
        if (scroller.isFinished) settle()
        postInvalidateOnAnimation()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> choose(picked - 1) || super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_DOWN -> choose(picked + 1) || super.onKeyDown(keyCode, event)
            else -> super.onKeyDown(keyCode, event)
        }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_CLASS_POINTER) && e.actionMasked == MotionEvent.ACTION_SCROLL) {
            val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (v != 0f) return choose(picked + if (v > 0f) -1 else 1)
        }
        return super.onGenericMotionEvent(e)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = true
        if (picked > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (picked < items.size - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean =
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> choose(picked + 1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> choose(picked - 1)
            else -> super.performAccessibilityAction(action, arguments)
        }

    private fun nearest(): Int = (offset / row).roundToInt().coerceIn(0, max(0, items.size - 1))

    private fun roll(index: Int) {
        scroller.forceFinished(true)
        val from = offset.roundToInt()
        val to = (index * row).roundToInt()
        if (from == to) {
            offset = to.toFloat()
            settle()
            invalidate()
            return
        }
        val rows = abs(to - from) / row
        scroller.startScroll(0, from, 0, to - from, (140 + 45 * rows).toInt().coerceAtMost(450))
        postInvalidateOnAnimation()
    }

    private fun fling(velocity: Float) {
        val end = ((items.size - 1) * row).roundToInt()
        scroller.fling(0, offset.roundToInt(), 0, velocity.roundToInt(), 0, 0, 0, end)
        // Land on a row, not between two.
        scroller.finalY = ((scroller.finalY / row).roundToInt() * row).roundToInt().coerceIn(0, end)
        postInvalidateOnAnimation()
    }

    /** At rest on a row: tells [onPick] if that's a new choice. */
    private fun settle() {
        val i = nearest()
        offset = i * row
        if (i == picked) return
        picked = i
        describe()
        post { onPick(i) }
    }

    /** A choice by key, mouse wheel or TalkBack: made at once, then rolled to. */
    private fun choose(index: Int): Boolean {
        if (items.isEmpty()) return false
        val i = index.coerceIn(0, items.size - 1)
        if (i == picked) return false
        picked = i
        describe()
        roll(i)
        onPick(i)
        return true
    }

    /** A soft click each time a new choice passes through the band. */
    private fun tick() {
        val c = nearest()
        if (c == centred) return
        centred = c
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onTick?.invoke()
    }

    private fun release() {
        tracker?.recycle()
        tracker = null
    }

    private fun describe() {
        val item = items.getOrNull(picked)
        contentDescription = "${T(label)}: ${if (item == null || item == NONE) T("Not set") else item}"
    }

    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    companion object {
        /** The "not set" choice at the top of a wheel. */
        const val NONE = "\u2013"

        /** Rows in view: the picked one and two either side. */
        private const val SHOWN = 5
    }
}
