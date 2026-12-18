package com.driftdroid.android.launcher

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.driftdroid.android.ModePickerActivity
import com.driftdroid.android.T
import com.driftdroid.android.mii.Mii
import com.driftdroid.android.mii.MiiDatabase
import com.driftdroid.android.mii.MiiImages
import com.driftdroid.android.mii.MiiStudio
import com.driftdroid.android.mii.render.LocalMii
import com.driftdroid.android.mii.render.MiiLook
import com.driftdroid.android.mii.render.MiiRenderView
import com.driftdroid.android.mii.render.MiiRenderer.Focus
import com.driftdroid.android.mii.render.RenderTile
import com.driftdroid.android.mii.render.RflColors
import com.driftdroid.android.profile.SaveFile
import com.driftdroid.android.ui.DriftSheet
import com.driftdroid.android.ui.DriftUi
import com.driftdroid.android.ui.Icon
import com.driftdroid.android.ui.IconDrawable
import com.driftdroid.android.ui.Lx
import com.driftdroid.android.ui.TabStrip
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Edits one Mii, or makes a new one. The Mii stays in view - on top on a phone held upright, on
 * the left otherwise - drawn on this device from the game's own parts, and redrawn the moment
 * anything changes; drag it to turn it. Each tab picks a part from pictures of that part alone on a
 * blank head, a page at a time. The arrows beside the Mii move, size and tilt the part, and its
 * colours sit by the Mii too, in one row under the arrows (under the Mii itself when the arrows fill
 * the space beside it). A little music plays, and each choice makes a sound; the speaker by Save
 * turns them off. Saving writes that one slot of the Mii file back (with a backup), and renames any
 * license that races as this Mii.
 */
internal class MiiEditorPage(
    host: ModePickerActivity,
    private val slot: Int?,
    private val original: Mii?,
) : Page(host) {
    private val mii: Mii = original?.copy() ?: Mii.blank()
    private var dirty = false
    private var saving = false
    private var celebrating = false
    private var closed = false

    /** Drawn here from the game's files; without them, the online picture or a simple drawing. */
    private var local = LocalMii.available(context)

    private val sounds = MiiEditorSounds(context)

    override val title: String get() = if (original == null) T("New Mii") else T("Edit %s").format(original.displayName)
    override val subtitle: String
        get() = when {
            saving -> T("Saving...")
            dirty -> T("Unsaved changes")
            slot != null -> T("Slot %s of 100").format(slot + 1)
            else -> T("Not saved yet")
        }

    private lateinit var preview: MiiRenderView
    private lateinit var fallback: ImageView
    private lateinit var nameView: TextView
    private lateinit var creatorView: TextView
    private lateinit var pad: MovePad
    private lateinit var padHint: TextView
    private lateinit var controls: LinearLayout

    /** The open tab's colours, kept by the Mii rather than with the parts. */
    private lateinit var colorBox: LinearLayout
    private lateinit var scroll: FitScroll
    private lateinit var tabStrip: TabStrip

    /** What the open tab needs brought up to date after any change: pictures and swatches. */
    private val syncers = ArrayList<() -> Unit>()
    private var padAxes = 0


    private class Tab(val label: String, val body: Boolean = false, val build: () -> Unit)

    private val tabs: List<Tab> =
        listOf(
            // The whole Mii here too, so a favourite's red trousers show.
            Tab(T("Info"), body = true) { infoTab() },
            Tab(T("Body"), body = true) { bodyTab() },
            Tab(T("Face")) { faceTab() },
            Tab(T("Hair")) { hairTab() },
            Tab(T("Eyebrows")) { browTab() },
            Tab(T("Eyes")) { eyeTab() },
            Tab(T("Nose")) { noseTab() },
            Tab(T("Mouth")) { mouthTab() },
            Tab(T("Glasses")) { glassesTab() },
            Tab(T("Facial hair")) { facialHairTab() },
            Tab(T("Mole")) { moleTab() },
        )

    // Set in build() from the screen: the picker's grid and the size its pictures are drawn at.
    private var columns = 4
    private var rows = 3
    private var tilePx = 200

    override fun actions(): List<View> {
        val speaker = Lx.iconButton(context, Icon.VOLUME_UP, "Music and sounds") {}
        val paint = {
            val on = sounds.musicOn || sounds.effectsOn
            speaker.setImageDrawable(IconDrawable(if (on) Icon.VOLUME_UP else Icon.VOLUME_OFF, if (on) Lx.TEXT else Lx.MUTED))
        }
        speaker.setOnClickListener {
            val sheet = DriftSheet(host, T("Music and sounds"))
            sheet.toggle("Music", "The tune that plays while you edit", sounds.musicOn) {
                sounds.musicOn = it
                paint()
            }
            sheet.toggle("Sound effects", "A little sound for each choice, step and turn of a wheel", sounds.effectsOn) {
                sounds.effectsOn = it
                if (it) sounds.play(MiiEditorSounds.Effect.ON)
                paint()
            }
            sheet.note("Also in Settings, under Launcher.")
            sheet.button("Done", DriftUi.Style.PRIMARY) { sheet.dismiss() }
            sheet.show()
        }
        paint()
        (speaker.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8f)
        return listOf(speaker, Lx.button(context, "Save", Lx.Tone.PRIMARY, Icon.CHECK, compact = true) { save() })
    }

    override fun build(): View {
        val config = context.resources.configuration
        val density = context.resources.displayMetrics.density
        val stage = FrameLayout(context)
        stage.background = Lx.rounded(context, Lx.SURFACE, 12f)
        preview = MiiRenderView(context)
        preview.onUnavailable = { useFallback() }
        fallback = ImageView(context)
        fallback.visibility = View.GONE
        stage.addView(fallback, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(12f), dp(12f), dp(12f), dp(12f)) })
        stage.addView(preview, FrameLayout.LayoutParams(-1, -1))
        nameView = Lx.display(context, "", if (compact) 20f else 22f)
        creatorView = Lx.caption(context, "", Lx.MUTED, 1)
        pad = MovePad(context) { direction ->
            sounds.play(if (direction > 0) MiiEditorSounds.Effect.STEP_UP else MiiEditorSounds.Effect.STEP_DOWN)
            changed()
        }
        padHint = Lx.caption(context, T(TURN_HINT), Lx.FAINT, 4)
        tabStrip = TabStrip(context, tabs.map { it.label }, fill = false) {
            sounds.play(MiiEditorSounds.Effect.TAB)
            selectTab(it)
        }
        controls = Lx.vbox(context)
        controls.setPadding(gutter, dp(4f), gutter, dp(32f))
        scroll = FitScroll(context)
        scroll.addView(controls, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        colorBox = Lx.vbox(context)
        colorBox.visibility = View.GONE

        val root: View
        if (compact) {
            // Upright phone: the Mii on top with its name and the move pad beside it, and the
            // colours in the room left under the pad (or under the Mii when the pad fills that); the
            // parts scroll below. The turning hint goes on the Info tab instead.
            columns = 4
            rows = 3
            val column = Lx.vbox(context)
            val side = Lx.vbox(context)
            side.addView(nameView)
            side.addView(creatorView, Lx.lp(context, top = 2f, bottom = 10f))
            side.addView(pad)
            val top = MiiTop(context, stage, side, colorBox, dp(232f))
            top.setPadding(gutter, 0, gutter, dp(10f))
            column.addView(top)
            column.addView(tabStrip.view, Lx.lp(context).apply { marginStart = dp(4f) })
            column.addView(Lx.divider(context))
            column.addView(scroll, Lx.lp(context, -1f, 0f, 1f))
            root = column
            tilePx = min(256, ((config.screenWidthDp - 40f) / columns * density).toInt())
        } else {
            // Sideways or a big screen: the Mii on the left, the move pad and colours beside it, the
            // parts on the right.
            val stageDp = min(300, max(180, config.screenHeightDp - 140)).toFloat()
            val row = Lx.hbox(context, Gravity.TOP)
            val left = Lx.vbox(context)
            left.addView(stage, Lx.lp(context, stageDp, stageDp))
            left.addView(nameView.apply { gravity = Gravity.CENTER }, Lx.lp(context, -1f, -2f, top = 10f))
            left.addView(creatorView.apply { gravity = Gravity.CENTER }, Lx.lp(context, -1f, -2f, top = 2f, bottom = 16f))
            row.addView(ScrollView(context).apply { addView(left) }, Lx.lp(context, stageDp, -1f, start = 20f))
            val side = Lx.vbox(context)
            side.addView(pad)
            side.addView(padHint, Lx.lp(context, top = 6f))
            side.addView(colorBox, Lx.lp(context, top = 16f, bottom = 16f))
            row.addView(ScrollView(context).apply { addView(side) }, Lx.lp(context, 176f, -1f, start = 14f))
            val right = Lx.vbox(context)
            right.addView(tabStrip.view, Lx.lp(context).apply { marginStart = dp(4f) })
            right.addView(Lx.divider(context))
            right.addView(scroll, Lx.lp(context, -1f, 0f, 1f))
            row.addView(right, Lx.lp(context, 0f, -1f, 1f, start = 10f))
            root = row
            val paneDp = config.screenWidthDp - stageDp - 176f - 90f
            columns = (paneDp / 96f).toInt().coerceIn(3, 7)
            rows = if (config.screenHeightDp < 520) 2 else 3
            tilePx = min(256, (paneDp / columns * density).toInt())
        }
        if (!local) useFallback()
        selectTab(0)
        tabStrip.select(0)
        paint()
        return root
    }

    override fun onBack(): Boolean {
        if (!dirty) return false
        leave()
        return true
    }

    override fun onShow() {
        sounds.show()
        if (::preview.isInitialized) preview.idle = true
    }

    override fun onHide() {
        sounds.hide()
        if (::preview.isInitialized) preview.idle = false
    }

    override fun onClose() {
        closed = true
        pad.stop()
        sounds.release()
        if (::preview.isInitialized) preview.idle = false
    }

    override fun onDataChanged(what: Data) {
        // Mii pictures turned on or off in Settings: that only matters without the game's files.
        if (what == Data.MIIS && ::fallback.isInitialized && !local) paintFallback()
    }

    private fun leave() {
        if (!dirty) {
            host.back(force = true)
            return
        }
        DriftSheet.confirm(host, "Discard your changes?", "Your changes to this Mii haven't been saved.", "Discard", danger = true, cancelLabel = "Keep editing") {
            dirty = false
            host.back(force = true)
        }
    }

    /** No parts library after all: the online picture (when allowed) or a simple drawing instead. */
    private fun useFallback() {
        local = false
        preview.visibility = View.GONE
        fallback.visibility = View.VISIBLE
        paintFallback()
    }

    private fun paintFallback() = MiiImages.bind(fallback, mii.copy(), MiiStudio.Size.LARGE)

    private fun selectTab(index: Int) {
        syncers.clear()
        controls.removeAllViews()
        colorBox.removeAllViews()
        colorBox.visibility = View.GONE
        padAxes = 0
        pad.set(emptyList())
        preview.body = tabs[index].body
        if (!local) {
            controls.addView(
                Lx.caption(context, T("Mii pictures are drawn from the game's own files. Import Mario Kart Wii to see your Mii here, and every part as a picture."), Lx.AMBER, 4),
                Lx.lp(context, top = 14f),
            )
        }
        tabs[index].build()
        padHint.visibility = if (padAxes == 0) View.VISIBLE else View.GONE
        scroll.scrollTo(0, 0)
    }

    private fun changed() {
        dirty = true
        refreshHeader()
        paint()
    }

    /** Brings everything on screen up to date with [mii]: the picture first, so it starts drawing. */
    private fun paint() {
        if (local) preview.show(MiiLook.of(mii)) else paintFallback()
        nameView.text = mii.displayName
        creatorView.text = mii.creatorName.takeIf { it.isNotBlank() }?.let { T("by %s").format(it) } ?: T("No creator name")
        syncers.forEach { it() }
        pad.sync()
    }

    // --- Control builders ---

    private fun section(label: String) {
        controls.addView(Lx.section(context, label), Lx.lp(context, top = if (controls.childCount == 0) 14f else 24f, bottom = 12f))
    }

    /**
     * The look every part picture starts from: this Mii's colours, skin and face shape, with each
     * part at a new Mii's size and place. Moving a part doesn't redraw the pictures - they compare
     * shapes; the pad places them.
     */
    private fun blank(parts: Int): MiiLook {
        val b = BLANK
        val look = MiiLook.of(mii, parts)
        // Leave out what a close-up never shows (the build, and the hair when it isn't drawn), so
        // pictures that look the same are one picture in the cache.
        val bare = if (look.has(MiiLook.HAIR)) look else look.copy(hair = 0, hairColor = 0, hairFlip = false)
        return bare.copy(
            height = b.height, weight = b.weight, girl = false, favoriteMii = false,
            browScale = b.browScale, browRotate = b.browRotate, browX = b.browX, browY = b.browY,
            eyeScale = b.eyeScale, eyeRotate = b.eyeRotate, eyeX = b.eyeX, eyeY = b.eyeY,
            noseScale = b.noseScale, noseY = b.noseY, mouthScale = b.mouthScale, mouthY = b.mouthY,
            glassScale = b.glassScale, glassY = b.glassY, mustacheScale = b.mustacheScale, mustacheY = b.mustacheY,
            moleScale = b.moleScale, moleX = b.moleX, moleY = b.moleY,
        )
    }

    /**
     * A part's shapes, a page at a time: each alone on a blank head ([parts] says which parts are
     * drawn; [with] puts choice i into the look), seen close up at [focus].
     */
    private fun picker(
        label: String,
        count: Int,
        get: () -> Int,
        set: (Int) -> Unit,
        parts: Int,
        focus: Focus,
        noneFirst: Boolean = false,
        with: (MiiLook, Int) -> MiiLook,
    ) {
        section(label)
        val title = controls.getChildAt(controls.childCount - 1)
        val pager =
            PartPager(
                context, count, columns, rowsThatFit(title, count),
                make = { i ->
                    val none = noneFirst && i == 0
                    RenderTile(context, if (none) T("None") else null).apply {
                        contentDescription = if (none) T("%s: none").format(T(label)) else T("%s %s").format(T(label), if (noneFirst) i else i + 1)
                        setOnClickListener {
                            if (get() != i) {
                                set(i)
                                sounds.play(MiiEditorSounds.Effect.PICK)
                                changed()
                            }
                        }
                    }
                },
                update = { v, i ->
                    val tile = v as RenderTile
                    tile.setPicked(get() == i)
                    when {
                        local -> tile.show(with(blank(parts), i), focus, tilePx)
                        noneFirst && i == 0 -> tile.showNumber("")
                        else -> tile.showNumber((if (noneFirst) i else i + 1).toString())
                    }
                },
            )
        pager.goTo(pager.pageOf(get()))
        syncers += { pager.refresh() }
        // A whole page and its arrows on one screen with the title above: the tiles shrink to fit.
        pager.maxHeight = {
            val lp = title.layoutParams as ViewGroup.MarginLayoutParams
            scroll.viewport - controls.paddingTop - (lp.topMargin + title.measuredHeight + lp.bottomMargin) - dp(10f)
        }
        controls.addView(pager)
    }

    /**
     * How many rows of a picker's choices to show at once: all [rows] if they fit on one screen
     * under [title], with the page arrows, at no less than three quarters of their full size;
     * otherwise fewer, bigger ones (and more pages).
     */
    private fun rowsThatFit(title: View, count: Int): Int {
        val viewport = scroll.viewport
        val width = controls.width - controls.paddingLeft - controls.paddingRight
        if (viewport <= 0 || width <= 0) return rows
        title.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val lp = title.layoutParams as ViewGroup.MarginLayoutParams
        val footer = if (count > columns * rows) dp(PartPager.FOOTER) else 0
        val room = viewport - controls.paddingTop - (lp.topMargin + title.measuredHeight + lp.bottomMargin) - footer - dp(10f)
        val gap = dp(8f)
        val full = (width - gap * (columns - 1)) / columns
        val most = minOf(rows, (count + columns - 1) / columns)
        for (r in most downTo 2) {
            if ((room - gap * (r - 1)) / r >= full * 3 / 4) return r
        }
        return if (most >= 2 && (room - gap) / 2 >= dp(PartPager.LEAST_CELL)) 2 else 1
    }

    /** A part's colours, by the Mii: under it on a phone held upright, under the move pad otherwise. */
    private fun swatches(label: String, palette: IntArray, get: () -> Int, set: (Int) -> Unit, names: List<String>? = null) {
        colorBox.addView(Lx.label(context, label, Lx.MUTED, 11f), Lx.lp(context, top = if (colorBox.childCount == 0) 0f else 12f, bottom = 8f))
        val row = Swatches(context, palette, get, { if (get() != it) { set(it); sounds.play(MiiEditorSounds.Effect.COLOR); changed() } }, names)
        syncers += { row.sync() }
        colorBox.addView(row)
        colorBox.visibility = View.VISIBLE
    }

    /**
     * The move pad's arrows for this tab. With [shown], only while the part is there (a mole, a
     * mustache, glasses): none to move a part the Mii doesn't have.
     */
    private fun moves(vararg axes: Axis, toggle: MovePad.Toggle? = null, shown: (() -> Boolean)? = null) {
        if (shown == null) {
            pad.set(axes.toList(), toggle)
            padAxes = axes.size
            return
        }
        var showing: Boolean? = null
        val update = {
            val now = shown()
            if (now != showing) {
                showing = now
                pad.set(if (now) axes.toList() else emptyList(), if (now) toggle else null)
                padAxes = if (now) axes.size else 0
                padHint.visibility = if (padAxes == 0) View.VISIBLE else View.GONE
            }
        }
        update()
        syncers += update
    }

    private fun axis(
        label: String,
        less: Pair<Icon, String>,
        more: Pair<Icon, String>,
        min: Int,
        max: Int,
        get: () -> Int,
        set: (Int) -> Unit,
        step: Int = 1,
    ) = Axis(label, less.first, less.second, more.first, more.second, min, max, get, set, step)

    // On a Mii a bigger "vertical" number sits lower, so up is one less.
    private fun upDown(min: Int, max: Int, get: () -> Int, set: (Int) -> Unit) =
        axis("Up/down", Icon.ARROW_DOWN to "Move down", Icon.ARROW_UP to "Move up", min, max, { max + min - get() }, { set(max + min - it) })

    private fun spacing(min: Int, max: Int, get: () -> Int, set: (Int) -> Unit) =
        axis("Spacing", Icon.CLOSER to "Closer together", Icon.APART to "Further apart", min, max, get, set)

    private fun size(min: Int, max: Int, get: () -> Int, set: (Int) -> Unit) =
        axis("Size", Icon.REMOVE to "Smaller", Icon.ADD to "Bigger", min, max, get, set)

    // A bigger angle lifts the outer corners.
    private fun tilt(min: Int, max: Int, get: () -> Int, set: (Int) -> Unit) =
        axis("Angle", Icon.ROTATE_LEFT to "Tilt down", Icon.ROTATE_RIGHT to "Tilt up", min, max, get, set)

    /** [sound] picks the sound for the new state; none for a plain setting. */
    private fun toggle(
        label: String,
        detail: String?,
        get: () -> Boolean,
        set: (Boolean) -> Unit,
        sound: ((Boolean) -> MiiEditorSounds.Effect)? = { if (it) MiiEditorSounds.Effect.ON else MiiEditorSounds.Effect.OFF },
    ) {
        controls.addView(
            Lx.toggleRow(context, label, detail, get()) {
                set(it)
                sound?.let { s -> sounds.play(s(it)) }
                changed()
            },
        )
    }

    private fun choice(label: String, options: List<String>, get: () -> Int, set: (Int) -> Unit, sound: ((Int) -> MiiEditorSounds.Effect)? = null) {
        section(label)
        val row = Lx.hbox(context)
        val chips = ArrayList<TextView>()
        options.forEachIndexed { i, option ->
            val chip = Lx.chip(context, option, get() == i) {
                if (get() != i) sound?.let { sounds.play(it(i)) }
                set(i)
                chips.forEachIndexed { j, c -> Lx.paintChip(c, j == i) }
                changed()
            }
            chips += chip
            row.addView(chip, Lx.lp(context, 0f, 42f, 1f, end = if (i < options.size - 1) 8f else 0f))
        }
        controls.addView(row)
    }

    private fun field(label: String, hint: String, get: () -> String, set: (String) -> Unit) {
        section(label)
        val input = Lx.textField(context, hint, get(), Mii.NAME_CHARS)
        watch(input) { text ->
            if (text != get()) {
                set(text)
                changed()
            }
        }
        controls.addView(input)
    }

    private fun watch(input: EditText, onText: (String) -> Unit) =
        input.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

                override fun afterTextChanged(s: Editable?) = onText(s?.toString().orEmpty())
            },
        )

    /**
     * The birthday: just the date, until it's tapped; then two wheels, day and month, in the order
     * this phone's language writes a date, until Done (or the date again) folds them away.
     * "–" on either is no birthday, and the other follows it; turning one while the other is
     * still "–" fills that in, and a shorter month rolls the day back to its last. So the date
     * is always a real one, or none.
     */
    private fun birthday() {
        section("Birthday")
        val month0 = mii.birthMonth.takeIf { it in 1..12 } ?: 0
        val day0 = if (month0 == 0) 0 else mii.birthDay.coerceIn(1, daysIn(month0))
        val said = Lx.text(context, "", 15f, Lx.TEXT, Lx.MEDIUM, 1)
        val chevron = ImageView(context)
        chevron.setImageDrawable(IconDrawable(Icon.CHEVRON, Lx.MUTED))
        chevron.rotation = 90f
        val summary = Lx.hbox(context)
        summary.background = Lx.fieldBackground(context)
        summary.setPadding(dp(14f), 0, dp(10f), 0)
        summary.addView(said, Lx.lp(context, 0f, -2f, 1f))
        summary.addView(chevron, Lx.lp(context, 24f, 24f))
        val tell = { d: Int, m: Int ->
            said.text = if (m == 0) T("No birthday") else dayAndMonth(d, m)
            summary.contentDescription = if (m == 0) T("Birthday: none. Tap to choose") else T("Birthday: %s. Tap to change").format(dayAndMonth(d, m))
        }
        lateinit var days: Wheel
        lateinit var months: Wheel
        val store = { d: Int, m: Int ->
            tell(d, m)
            if (d != mii.birthDay || m != mii.birthMonth) {
                mii.birthDay = d
                mii.birthMonth = m
                changed()
            }
        }
        days =
            Wheel(context, "Day") { d ->
                val m = when {
                    d == 0 -> 0
                    months.value == 0 -> 1
                    else -> months.value
                }
                if (m != months.value) months.select(m)
                days.setItems(dayChoices(m), d)
                store(d, m)
            }
        months =
            Wheel(context, "Month") { m ->
                val d = when {
                    m == 0 -> 0
                    days.value == 0 -> 1
                    else -> min(days.value, daysIn(m))
                }
                days.setItems(dayChoices(m), d)
                store(d, m)
            }
        days.setItems(dayChoices(month0), day0, animate = false)
        months.setItems(listOf(Wheel.NONE) + (1..12).map { monthName(it) }, month0, animate = false)
        // A soft click for each day or month that rolls past.
        days.onTick = { sounds.play(MiiEditorSounds.Effect.WHEEL) }
        months.onTick = { sounds.play(MiiEditorSounds.Effect.WHEEL) }
        val row = Lx.hbox(context, Gravity.TOP)
        val order = if (dayFirst()) listOf(days to "Day", months to "Month") else listOf(months to "Month", days to "Day")
        order.forEachIndexed { i, (wheel, label) ->
            val box = Lx.vbox(context)
            box.addView(Lx.label(context, label, Lx.MUTED, 11f), Lx.lp(context, bottom = 6f))
            box.addView(wheel)
            row.addView(box, Lx.lp(context, 0f, -2f, if (wheel === months) 1.4f else 1f, end = if (i == 0) 12f else 0f))
        }
        val open = Lx.vbox(context)
        open.visibility = View.GONE
        open.addView(row, Lx.lp(context, top = 12f))
        val done = Lx.button(context, "Done", Lx.Tone.SECONDARY, Icon.CHECK, compact = true) {}
        open.addView(done, Lx.lp(context, -2f, -2f, top = 10f).apply { gravity = Gravity.END })
        val fold = { opening: Boolean ->
            open.visibility = if (opening) View.VISIBLE else View.GONE
            chevron.rotation = if (opening) -90f else 90f
            // Bring the wheels into view once they're laid out, if they open below the fold.
            if (opening) {
                scroll.post {
                    val need = open.bottom + dp(16f) - scroll.height
                    if (need > scroll.scrollY) scroll.smoothScrollTo(0, need)
                }
            }
        }
        summary.setOnClickListener { fold(open.visibility != View.VISIBLE) }
        done.setOnClickListener { fold(false) }
        controls.addView(summary, Lx.lp(context, -1f, 48f))
        controls.addView(open)
        tell(day0, month0)
    }

    private fun dayChoices(month: Int): List<String> = listOf(Wheel.NONE) + (1..(if (month == 0) 31 else daysIn(month))).map { it.toString() }

    /** Whether this phone's language puts the day first ("24 December"). */
    private fun dayFirst(): Boolean {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "dMMMM")
        val d = pattern.indexOf('d')
        val m = pattern.indexOfFirst { it == 'M' || it == 'L' }
        return d >= 0 && (m < 0 || d < m)
    }

    /** 29 for February: a Mii's birthday has no year. */
    private fun daysIn(month: Int): Int = intArrayOf(31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[month - 1]

    /** "24 December" or "December 24", as this phone's language writes it. */
    private fun dayAndMonth(day: Int, month: Int): String {
        val locale = java.util.Locale.getDefault()
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMMM")
        val date = java.util.Calendar.getInstance().apply {
            clear()
            set(2000, month - 1, day) // a leap year, for 29 February
        }
        return java.text.SimpleDateFormat(pattern, locale).format(date.time)
    }

    // --- Tabs ---

    private fun infoTab() {
        // Upright, the pad's column has no room for this hint; it's said once, here.
        if (compact) controls.addView(Lx.caption(context, T(TURN_HINT), Lx.FAINT, 3), Lx.lp(context, top = 14f))
        field("Name", "Up to 10 characters", { mii.name }, { mii.name = it })
        field("Made by", "Creator's name", { mii.creatorName }, { mii.creatorName = it })
        choice("Gender", listOf("Boy", "Girl"), { if (mii.isGirl) 1 else 0 }, { mii.isGirl = it == 1 }) {
            if (it == 1) MiiEditorSounds.Effect.GIRL else MiiEditorSounds.Effect.BOY
        }
        swatches("Favorite colour", RflColors.FAVORITE, { mii.favoriteColor }, { mii.favoriteColor = it }, Mii.FAVORITE_COLOR_NAMES)
        birthday()
        section("More")
        toggle("Favorite", "Marked as a favorite in the Mii Channel: wears red trousers", { mii.isFavorite }, { mii.isFavorite = it }) {
            if (it) MiiEditorSounds.Effect.FAVORITE_ON else MiiEditorSounds.Effect.FAVORITE_OFF
        }
        toggle("Allow copying and mingling", "Lets this Mii travel to other consoles", { !mii.mingleOff }, { mii.mingleOff = !it }, sound = null)
    }

    /** The month's own name ("June"), as on a calendar page. */
    private fun monthName(month: Int): String {
        val locale = java.util.Locale.getDefault()
        val date = java.util.Calendar.getInstance().apply {
            clear()
            set(2000, month - 1, 1)
        }
        return java.text.SimpleDateFormat("LLLL", locale).format(date.time).replaceFirstChar { it.titlecase(locale) }
    }

    /**
     * Height and weight, on the whole Mii: the picture shows it standing while this tab is open. As
     * on the Wii, a bar from one end to the other with no number on it; a word says where it is.
     */
    private fun bodyTab() {
        moves(
            // 128 settings each: a tap moves one, and holding speeds up.
            axis("Height", Icon.ARROW_DOWN to "Shorter", Icon.ARROW_UP to "Taller", 0, 127, { mii.height }, { mii.height = it }),
            axis("Weight", Icon.CLOSER to "Slimmer", Icon.APART to "Heavier", 0, 127, { mii.weight }, { mii.weight = it }),
        )
        section("Build")
        bar("Height", "Short" to "Tall", HEIGHT_WORDS, { mii.height }, { mii.height = it })
        bar("Weight", "Slim" to "Heavy", WEIGHT_WORDS, { mii.weight }, { mii.weight = it })
        controls.addView(
            Lx.caption(context, T("Slide, or tap an arrow by the Mii for one small step. The camera stays put, so a taller Mii stands taller in the picture."), Lx.FAINT, 3),
            Lx.lp(context, top = 10f),
        )
        swatches("Shirt (favorite colour)", RflColors.FAVORITE, { mii.favoriteColor }, { mii.favoriteColor = it }, Mii.FAVORITE_COLOR_NAMES)
    }

    /** A 0-127 setting on a bar; [words] (very low to very high) say roughly where it is. */
    private fun bar(label: String, ends: Pair<String, String>, words: List<String>, get: () -> Int, set: (Int) -> Unit) {
        val word = { v: Int -> T(words[(v * words.size / 128).coerceIn(0, words.size - 1)]) }
        val slider =
            Lx.slider(context, label, 0, 127, get(), word, T(ends.first) to T(ends.second)) { v ->
                val was = get()
                if (v == was) return@slider
                set(v)
                sounds.play(if (v > was) MiiEditorSounds.Effect.STEP_UP else MiiEditorSounds.Effect.STEP_DOWN)
                changed()
            }
        val seek = slider.getChildAt(1) as SeekBar
        val value = (slider.getChildAt(0) as LinearLayout).getChildAt(1) as TextView
        syncers += {
            if (seek.progress != get()) seek.progress = get()
            value.text = word(get())
        }
        controls.addView(slider)
    }

    private fun faceTab() {
        // With the Mii's own hair: a face shape is mostly its outline, and hair frames it.
        picker("Face shape", 8, { mii.faceShape }, { mii.faceShape = it }, MiiLook.HAIR, Focus.HEAD) { l, i -> l.copy(faceline = i) }
        swatches("Skin tone", RflColors.SKIN, { mii.skinColor }, { mii.skinColor = it })
        picker("Features and makeup", 12, { mii.facialFeature }, { mii.facialFeature = it }, MiiLook.HAIR or MiiLook.FACE_TEX, Focus.HEAD, noneFirst = true) { l, i ->
            l.copy(faceTex = i)
        }
    }

    private fun hairTab() {
        moves(toggle = MovePad.Toggle(Icon.FLIP, "Flip parting") {
            mii.hairFlipped = !mii.hairFlipped
            sounds.play(if (mii.hairFlipped) MiiEditorSounds.Effect.ON else MiiEditorSounds.Effect.OFF)
            changed()
        })
        picker("Hairstyle", 72, { mii.hairType }, { mii.hairType = it }, MiiLook.HAIR, Focus.HEAD) { l, i -> l.copy(hair = i) }
        swatches("Hair colour", RflColors.HAIR, { mii.hairColor }, { mii.hairColor = it })
    }

    private fun browTab() {
        picker("Eyebrows", 24, { mii.browType }, { mii.browType = it }, MiiLook.BROWS, Focus.BROWS) { l, i -> l.copy(browType = i) }
        swatches("Colour", RflColors.HAIR, { mii.browColor }, { mii.browColor = it })
        moves(
            upDown(3, 18, { mii.browVertical }, { mii.browVertical = it }),
            spacing(0, 12, { mii.browSpacing }, { mii.browSpacing = it }),
            size(0, 8, { mii.browSize }, { mii.browSize = it }),
            tilt(0, 11, { mii.browRotation }, { mii.browRotation = it }),
        )
    }

    private fun eyeTab() {
        picker("Eyes", 48, { mii.eyeType }, { mii.eyeType = it }, MiiLook.EYES, Focus.EYES) { l, i -> l.copy(eyeType = i) }
        swatches("Colour", RflColors.EYE, { mii.eyeColor }, { mii.eyeColor = it })
        moves(
            upDown(0, 18, { mii.eyeVertical }, { mii.eyeVertical = it }),
            spacing(0, 12, { mii.eyeSpacing }, { mii.eyeSpacing = it }),
            size(0, 7, { mii.eyeSize }, { mii.eyeSize = it }),
            tilt(0, 7, { mii.eyeRotation }, { mii.eyeRotation = it }),
        )
    }

    private fun noseTab() {
        picker("Nose", 12, { mii.noseType }, { mii.noseType = it }, MiiLook.NOSE, Focus.NOSE) { l, i -> l.copy(noseType = i) }
        moves(
            upDown(0, 18, { mii.noseVertical }, { mii.noseVertical = it }),
            size(0, 8, { mii.noseSize }, { mii.noseSize = it }),
        )
    }

    private fun mouthTab() {
        picker("Mouth", 24, { mii.lipType }, { mii.lipType = it }, MiiLook.MOUTH, Focus.MOUTH) { l, i -> l.copy(mouthType = i) }
        swatches("Colour", RflColors.MOUTH, { mii.lipColor }, { mii.lipColor = it })
        moves(
            upDown(0, 18, { mii.lipVertical }, { mii.lipVertical = it }),
            size(0, 8, { mii.lipSize }, { mii.lipSize = it }),
        )
    }

    private fun glassesTab() {
        picker("Glasses", 9, { mii.glassesType }, { mii.glassesType = it }, MiiLook.GLASSES, Focus.GLASSES, noneFirst = true) { l, i ->
            l.copy(glassType = i)
        }
        swatches("Colour", RflColors.GLASSES, { mii.glassesColor }, { mii.glassesColor = it })
        moves(
            upDown(0, 20, { mii.glassesVertical }, { mii.glassesVertical = it }),
            size(0, 7, { mii.glassesSize }, { mii.glassesSize = it }),
            shown = { mii.glassesType != 0 },
        )
    }

    private fun facialHairTab() {
        picker("Mustache", 4, { mii.mustacheType }, { mii.mustacheType = it }, MiiLook.MUSTACHE, Focus.MUSTACHE, noneFirst = true) { l, i ->
            l.copy(mustache = i)
        }
        picker("Beard", 4, { mii.beardType }, { mii.beardType = it }, MiiLook.BEARD, Focus.BEARD, noneFirst = true) { l, i -> l.copy(beard = i) }
        swatches("Colour", RflColors.HAIR, { mii.facialHairColor }, { mii.facialHairColor = it })
        // The arrows move the mustache (a beard grows where it grows).
        moves(
            upDown(0, 16, { mii.mustacheVertical }, { mii.mustacheVertical = it }),
            size(0, 8, { mii.mustacheSize }, { mii.mustacheSize = it }),
            shown = { mii.mustacheType != 0 },
        )
    }

    private fun moleTab() {
        section("Mole")
        toggle("Show a mole", null, { mii.moleOn }, { mii.moleOn = it })
        moves(
            upDown(0, 30, { mii.moleVertical }, { mii.moleVertical = it }),
            axis("Across", Icon.ARROW_LEFT to "Move left", Icon.ARROW_RIGHT to "Move right", 0, 16, { mii.moleHorizontal }, { mii.moleHorizontal = it }),
            size(0, 8, { mii.moleSize }, { mii.moleSize = it }),
            shown = { mii.moleOn },
        )
    }

    // --- Saving ---

    private fun save() {
        if (saving || celebrating) return
        if (mii.name.isBlank()) {
            host.toast(T("Give the Mii a name first."), Lx.Tone.INFO)
            tabStrip.select(0)
            selectTab(0)
            return
        }
        host.guardGameRunning {
            saving = true
            refreshHeader()
            // The hop that follows a save is drawn while the save is written.
            if (local) preview.prepareJoy()
            val result = mii.copy()
            host.work({ write(result) }) { outcome ->
                saving = false
                outcome.fold(
                    onSuccess = {
                        dirty = false
                        sounds.play(MiiEditorSounds.Effect.SAVED)
                        host.toast(T("%s saved.").format(result.displayName), Lx.Tone.PRIMARY)
                        host.broadcast(Data.MIIS)
                        host.broadcast(Data.SAVES)
                        if (local) {
                            // A hop for joy, eyes shut and arms up, then back to the list.
                            celebrating = true
                            preview.celebrate { if (!closed) host.back(force = true) }
                        } else {
                            host.back(force = true)
                        }
                    },
                    onFailure = {
                        refreshHeader()
                        host.toast(T("Couldn't save: %s").format(it.message ?: "unknown error"), Lx.Tone.DANGER)
                    },
                )
            }
        }
    }

    /** Runs off the main thread. */
    private fun write(result: Mii) {
        val snapshot = MiiDatabase.load(context) ?: throw IOException("there's no Mii file yet - start Mario Kart Wii once first")
        if (slot == null || original == null) {
            result.miiId = Mii.newMiiId(snapshot.slots.map { it.mii.miiId }.toSet())
            result.systemId = snapshot.systemId ?: (Random.nextLong(1, 0xFFFFFFFFL))
            val free = MiiDatabase.firstFreeSlot(snapshot.bytes)
            if (free < 0) throw IOException("all 100 Mii slots are in use - delete one first")
            MiiDatabase.save(context, MiiDatabase.withSlot(snapshot.bytes, free, result))
            return
        }
        val current = snapshot.slots.firstOrNull { it.index == slot }
        if (current == null || current.mii.miiId != original.miiId) {
            throw IOException("the Mii file changed while you were editing - reopen this Mii and try again")
        }
        MiiDatabase.save(context, MiiDatabase.withSlot(snapshot.bytes, slot, result))
        // Licenses keep their own copy of the name; keep them matching the Mii.
        if (result.name != original.name) {
            for ((game, license) in SaveFile.licensesUsing(context, result.miiId)) {
                runCatching { SaveFile.setLicenseMii(context, game, license.index, result) }
            }
        }
    }

    private companion object {
        /** Where a new Mii's parts sit: every part picture uses these. */
        val BLANK: MiiLook = MiiLook.of(Mii.blank())

        const val TURN_HINT = "Drag the Mii to turn it. Double-tap to face it forwards."

        val HEIGHT_WORDS = listOf("Very short", "Short", "Average", "Tall", "Very tall")
        val WEIGHT_WORDS = listOf("Very slim", "Slim", "Average", "Heavy", "Very heavy")
    }
}
