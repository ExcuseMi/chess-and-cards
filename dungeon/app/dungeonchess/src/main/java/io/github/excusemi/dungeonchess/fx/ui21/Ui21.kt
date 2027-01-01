package io.github.excusemi.dungeonchess.fx.ui21

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import io.github.excusemi.dungeonchess.R
import io.github.excusemi.dungeonchess.fx.EvalBarView
import kotlin.math.max
import kotlin.math.min

/**
 * The v2.1 look (art/mockups/v21_*, kit in art/src/mockups_v21.py and mockups_screens.py): bevelled dark metal with a
 * thin gold edge, engraved Cinzel headings, Atkinson text. Sizes are the mockups' pixels times [U.u] (720 px wide).
 * Static pieces (tray, ladder, card slot, gems, icons) come from tools/export-ui21 as ui21_* drawables.
 */
object U {
    const val EDGE = 0xFFC9A04A.toInt()
    const val BONE = 0xFFFFF4DC.toInt()
    const val GOLD = 0xFFFFC233.toInt()
    const val CYAN = 0xFFA6E4E2.toInt()
    const val LIT = 0xFFFFD98A.toInt()
    const val DIM = 0xFFC9BCA0.toInt()
    const val INK = 0xFF0A0710.toInt()
    const val ABYSS = 0xFF140C22.toInt()

    /** Pixels per mockup pixel (the mockups are 720 wide). */
    var u = 1f
    lateinit var app: Context; private set
    fun init(context: Context) { app = context.applicationContext; u = io.github.excusemi.dungeonchess.Look.column(context) / 720f }
    fun px(v: Number) = (v.toFloat() * u)
    fun ipx(v: Number) = (v.toFloat() * u).toInt()

    private var cinzelTf: Typeface? = null
    private val weights = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()
    /** Cinzel in weight [w], built once: setting the weight on each new Paint builds a whole font every time, and Android keeps those (0.4 MB for every new game screen). */
    fun cinzel(c: Context, w: Int): Typeface = weights.getOrPut(w) { Paint().apply { typeface = cinzel(c); fontVariationSettings = "'wght' $w" }.typeface ?: cinzel(c) }
    fun cinzel(c: Context): Typeface = cinzelTf ?: (runCatching { c.resources.getFont(R.font.cinzel) }.getOrNull() ?: Typeface.SERIF).also { cinzelTf = it }
    fun atk(c: Context, bold: Boolean = false): Typeface = runCatching { c.resources.getFont(if (bold) R.font.atkinson_bold else R.font.atkinson_regular) }.getOrDefault(Typeface.SANS_SERIF)

    private val bitmaps = HashMap<String, Bitmap?>()
    fun bmp(c: Context, name: String): Bitmap? = bitmaps.getOrPut(name) {
        val id = c.resources.getIdentifier("ui21_$name", "drawable", c.packageName)
        if (id == 0) null else BitmapFactory.decodeResource(c.resources, id, BitmapFactory.Options().apply { inScaled = false })
    }

    /** A picture under its own name, without the ui21 in front. */
    fun raw(c: Context, name: String): Bitmap? = bitmaps.getOrPut("raw:$name") { c.resources.getIdentifier(name, "drawable", c.packageName).let { id -> if (id == 0) null else BitmapFactory.decodeResource(c.resources, id, BitmapFactory.Options().apply { inScaled = false }) } }

    /** Draws a bitmap scaled by [u] with its top-left at (x, y) in view pixels. */
    fun draw(cv: Canvas, b: Bitmap?, x: Float, y: Float, paint: Paint? = null, scale: Float = u) {
        b ?: return
        cv.drawBitmap(b, null, RectF(x, y, x + b.width * scale, y + b.height * scale), paint ?: bp)
    }
    private val bp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** A painted plate (UI-KIT.md): bronze for the light ones, red, a framed panel when it is large, else iron. The shadow is drawn by [shadow] or by the caller. */
    fun plate(cv: Canvas, r: RectF, face: Painted.Face = Painted.Face.IRON, light: Float = 1f, part: Int = 0) = Painted.draw(cv, app, face, r, light, Painted.corners(face, r), shadow = false, part = part)

    /** The plate of chips, rows and panels: a frame with rivets when there is room for one. */
    fun panel(cv: Canvas, r: RectF) = plate(cv, r, if (r.width() >= px(420) && r.height() >= px(230)) Painted.Face.PANEL else Painted.Face.IRON)

    /** hard_shadow(): a soft dark drop under a shape. */
    fun shadow(cv: Canvas, r: RectF, radius: Float, dy: Float = px(6)) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); maskFilter = android.graphics.BlurMaskFilter(px(5).coerceAtLeast(1f), android.graphics.BlurMaskFilter.Blur.NORMAL) }
        cv.drawRoundRect(RectF(r.left, r.top + dy, r.right, r.bottom + dy), radius, radius, p)
    }

    /** display(): engraved Cinzel Black with a thin dark outline and a soft 2 px drop. */
    /** ribbon(): a bronze plate with the word cut in; (x, y) is its top left, 64 px high. */
    fun ribbon(c: Canvas, context: Context, x: Float, y: Float, w: Float, verdict: String, size: Float) {
        val r = RectF(x - px(20), y - px(4), x + w + px(20), y + px(68))
        Painted.draw(c, context, Painted.Face.BRONZE, r)
        val s = fit(context, verdict, px(size), w - px(24))
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cinzel(context, 900); textSize = s; textAlign = Paint.Align.CENTER }
        val base = r.centerY() - (tp.ascent() + tp.descent()) / 2
        tp.color = 0x90FFF0C8.toInt(); c.drawText(verdict, r.centerX(), base + px(2), tp)
        tp.color = Painted.DARK; c.drawText(verdict, r.centerX(), base, tp)
    }

    /** The largest Cinzel size up to [size] at which [text] fits in [room]. */
    fun fit(c: Context, text: String, size: Float, room: Float): Float {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cinzel(c, 900); textSize = size }
        val w = p.measureText(text)
        return if (w <= room) size else size * room / w
    }

    /** Smallest text on any screen (px at 720 wide). */
    const val MIN = 28f

    /**
     * A key's label: engraved capitals, or, where those would get smaller than [MIN], plain sentence case in Atkinson,
     * on two lines when needed ([plain]: always, so that keys next to each other look the same).
     */
    fun label(cv: Canvas, c: Context, text: String, x: Float, y: Float, size: Float, room: Float, color: Int, align: Paint.Align = Paint.Align.CENTER, plain: Boolean = false) {
        val caps = fit(c, text.uppercase(), size.coerceAtLeast(px(MIN)), room)
        if (!plain && caps >= px(MIN) * 0.99f) { display(cv, c, text.uppercase(), x, y, caps, color, align); return }
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = atk(c, true); this.color = color; textSize = size.coerceIn(px(MIN), px(34)) }
        while (p.measureText(text) > room && p.textSize > px(MIN)) p.textSize = (p.textSize - 1f).coerceAtLeast(px(MIN))
        val cut = text.indices.filter { text[it] == ' ' }.minByOrNull { kotlin.math.abs(it - text.length / 2) }
        val lines = if (p.measureText(text) <= room || cut == null) listOf(text) else listOf(text.substring(0, cut), text.substring(cut + 1))
        p.textAlign = align
        val lh = p.textSize * 1.12f
        lines.forEachIndexed { i, l -> cv.drawText(l, x, y + (i - (lines.size - 1) / 2f) * lh - (p.ascent() + p.descent()) / 2, p) }
    }
    /** How wide a plain [label] is. */
    fun plain(c: Context, text: String, size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = atk(c, true); textSize = size.coerceIn(px(MIN), px(34)) }.measureText(text)
    /** True when a label of these would not fit in capitals of [MIN]. */
    fun needsPlain(c: Context, labels: List<String>, room: Float) = labels.any { fit(c, it.uppercase(), px(MIN), room) < px(MIN) * 0.99f }

    fun display(cv: Canvas, c: Context, text: String, x: Float, y: Float, size: Float, color: Int = BONE, align: Paint.Align = Paint.Align.CENTER) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cinzel(c, 900); textSize = size; textAlign = align }
        val base = y - (p.ascent() + p.descent()) / 2f
        if (color == Painted.DARK) { p.color = 0x80FFF0C8.toInt(); cv.drawText(text, x, base + max(1f, size / 30f), p); p.color = color; cv.drawText(text, x, base, p); return }
        val st = max(1f, size / 40f)
        p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = st; p.color = 0xAA000000.toInt()
        cv.drawText(text, x, base + max(2f, size / 30f), p)
        p.color = 0xFF140C22.toInt(); cv.drawText(text, x, base, p)
        p.style = Paint.Style.FILL; p.color = color; cv.drawText(text, x, base, p)
    }

    fun shade(c: Int, k: Float): Int {
        fun ch(v: Int) = (v * k).toInt().coerceIn(0, 255)
        return (c and 0xFF000000.toInt()) or (ch((c shr 16) and 255) shl 16) or (ch((c shr 8) and 255) shl 8) or ch(c and 255)
    }
}

/** A key of painted metal: iron, bronze for the main one, red to give up or delete. Pressed it sinks 4 px. Icon and/or label. */
class Key(context: Context, var kind: Kind = Kind.SLATE, var label: String? = null, var icon: String? = null,
          var labelSize: Float = 40f, var iconSize: Float? = null) : View(context) {
    enum class Kind(val face: Painted.Face) { SLATE(Painted.Face.IRON), GOLD(Painted.Face.BRONZE), RED(Painted.Face.RED) }
    private val part = made++
    /** Second line under the label (the home PLAY key's caption). */
    var caption: String? = null
    /** Cannot be used now: darker iron, dim words. */
    var off = false
        set(v) { field = v; invalidate() }
    /** Switched on: bronze. */
    var held = false
        set(v) { field = v; invalidate() }
    var labelColor: Int? = null
    /** label_key(): icon and label at the left, an optional icon at the right (a row that opens a page). */
    var leftAligned = false
    /** Icon and label beside each other in the middle. */
    var beside = false
    var rightIcon: String? = null
    var plain = false
    private var down = false
    init { isClickable = true; isFocusable = true }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { down = false; invalidate() }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat() - U.px(4)
        val face = if (off) Painted.Face.IRON else if (held) Painted.Face.BRONZE else kind.face
        val dy = if (down) U.px(4) else 0f; val box = RectF(0f, dy, w, h + dy)
        Painted.draw(cv, context, face, box, if (off) 0.38f else if (down) 0.78f else 1f, Painted.corners(face, box), part = part)
        val tc = if (off) 0xFFB8AC94.toInt() else if (face == Painted.Face.BRONZE) Painted.DARK else labelColor ?: Painted.CREAM
        val ink = if (face == Painted.Face.BRONZE) INK else if (off) FADED else null
        if (icon in Enamel.STEPS && label == null) { if (off) cv.saveLayerAlpha(0f, 0f, w, height.toFloat(), 110); Enamel.step(cv, icon!!, w / 2, h / 2 + dy, U.px(iconSize ?: 60f) * 0.58f); if (off) cv.restore(); return }
        val ic = icon?.let { U.bmp(context, "ic_$it") }
        val l = label
        if (leftAligned) {
            var x = U.px(28)
            if (ic != null) { val isz = U.px(iconSize ?: 44f); U.draw(cv, ic, x, (h - isz) / 2 + dy, ink, scale = isz / ic.width); x += isz + U.px(28) }
            if (l != null) U.label(cv, context, l, x, h / 2 + dy - U.px(2), U.px(labelSize), w - x - U.px(if (rightIcon != null) 76 else 20), tc, Paint.Align.LEFT, plain)
            rightIcon?.let { U.bmp(context, "ic_$it") }?.let { ri -> val isz = U.px(44f); U.draw(cv, ri, w - isz - U.px(24), (h - isz) / 2 + dy, ink, scale = isz / ri.width) }
            return
        }
        when {
            ic != null && l != null && beside -> {
                val isz = U.px(iconSize ?: 52f); val gap = U.px(18); val lw = U.plain(context, l, U.px(labelSize * 0.85f)); val x = (w - isz - gap - lw) / 2
                U.draw(cv, ic, x, (h - isz) / 2 + dy, ink, scale = isz / ic.width)
                U.label(cv, context, l, x + isz + gap, h / 2 + dy - U.px(2), U.px(labelSize * 0.85f), w - x - isz - gap - U.px(10), tc, Paint.Align.LEFT, plain = true)
            }
            ic != null && l != null -> {
                val isz = U.px(iconSize ?: (h / U.u * 0.42f))
                U.draw(cv, ic, (w - isz) / 2, h * 0.08f + dy, ink, scale = isz / ic.width)
                U.label(cv, context, l, w / 2, h * 0.76f + dy, U.px(labelSize * 0.8f), w - U.px(16), tc, plain = plain)
            }
            ic != null -> {
                val isz = U.px(iconSize ?: (h / U.u * 0.6f))
                U.draw(cv, ic, (w - isz) / 2, (h - isz) / 2 + dy, ink, scale = isz / ic.width)
            }
            l != null -> {
                val cap = caption
                if (cap == null) U.label(cv, context, l, w / 2, h / 2 + dy - U.px(2), U.px(labelSize * 0.85f), w - U.px(20), tc, plain = plain)
                else {
                    if (plain) U.label(cv, context, l, w / 2, h * 0.34f + dy, U.px(labelSize), w - U.px(20), tc, plain = true) else if (face != Painted.Face.BRONZE) U.label(cv, context, l, w / 2, h * 0.34f + dy, U.px(labelSize * 0.85f), w - U.px(20), tc) else U.display(cv, context, l.uppercase(), w / 2, h * 0.37f + dy, U.px(labelSize), tc)
                    val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context); textSize = U.px(if (plain) 27 else if (face != Painted.Face.BRONZE) 30 else 32); color = if (plain || face != Painted.Face.BRONZE) tc else Painted.DARK; textAlign = Paint.Align.CENTER }
                    // Bronze has a rim with screws: the line stays off it.
                    val free = w - U.px(if (plain || face != Painted.Face.BRONZE) 28 else 60)
                    if (p.measureText(cap) > free) p.textSize *= free / p.measureText(cap)
                    cv.drawText(cap, w / 2, h * 0.75f + dy - (p.ascent() + p.descent()) / 2, p)
                }
            }
        }
    }
    private companion object { private var made = 0;
        val INK = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = android.graphics.PorterDuffColorFilter(Painted.DARK, android.graphics.PorterDuff.Mode.SRC_IN) }
        val FADED = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = 170 }
    }
}

/**
 * A choice: one iron plate for the whole row, the chosen option a worn bronze inlay sunk into it that slides to the
 * next one (choice() in art/src/look_menu.py). Every option is a view of its own with [tags] as its description.
 */
class ChoiceRow(context: Context, words: List<String>, sel: Int, private val size: Float = 32f, private val tags: List<String> = words, /** Each as wide as its word needs, not all the same. */ private val byWord: Boolean = false, private val pick: (Int) -> Unit) : FrameLayout(context) {
    /** Each begins with a capital, however the word is written elsewhere. */
    private val labels = words.map { it.replaceFirstChar(Char::titlecase) }
    var chosen = sel; private set
    private var at = sel.toFloat(); private var move: android.animation.ValueAnimator? = null
    private val pad get() = U.px(12)
    init {
        setWillNotDraw(false)
        labels.indices.forEach { i -> addView(View(context).apply { contentDescription = tags[i]; isClickable = true; isSelected = i == sel; setOnClickListener { if (chosen != i) set(i); pick(i) } }) }
    }
    fun set(i: Int) {
        if (at < 0f || i < 0) at = i.toFloat()
        chosen = i; for (j in 0 until childCount) getChildAt(j).isSelected = j == i
        move?.cancel(); if (io.github.excusemi.dungeonchess.fx.fire.Fire.calm || !isAttachedToWindow) { at = i.toFloat(); invalidate(); return }
        move = android.animation.ValueAnimator.ofFloat(at, i.toFloat()).apply { duration = 180; addUpdateListener { at = it.animatedValue as Float; invalidate() }; start() }
    }
    /** The left side of each choice, and the right side of the last one. */
    private fun edges(): FloatArray { val all = width - 2 * pad; val n = labels.size
        val w = if (byWord) labels.map { U.plain(context, it, U.px(size)) }.let { l -> val more = (all - l.sum()) / n; l.map { it + more } } else labels.map { all / n }
        return w.runningFold(pad) { a, b -> a + b }.toFloatArray() }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { val e = edges(); for (i in 0 until childCount) getChildAt(i).layout(e[i].toInt(), 0, e[i + 1].toInt(), b - t) }
    /** Where the lit plate is while it slides from one choice to the next. */
    private fun slide(e: FloatArray, by: Int): Float { val i = at.toInt().coerceIn(0, labels.size - 1); val j = minOf(i + 1, labels.size - 1); return e[i + by] + (at - i) * (e[j + by] - e[i + by]) }
    override fun onDraw(cv: Canvas) {
        val h = height - U.px(4); val e = edges(); Painted.slot(cv, RectF(U.px(1), U.px(1), width - U.px(1), h - U.px(1)))
        val y = U.px(10); val r = RectF(slide(e, 0) + U.px(2), y, slide(e, 1) - U.px(2), h - y)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // A thin cut between two that are not chosen.
        for (i in 1 until labels.size) if (kotlin.math.abs(i - 0.5f - at) > 0.6f) { val cx = e[i]; p.color = 0xFF0A0909.toInt(); cv.drawRect(cx - U.px(1), y + U.px(6), cx + U.px(1), h - y - U.px(6), p); p.color = 0xFF5C5042.toInt(); cv.drawRect(cx + U.px(1), y + U.px(6), cx + U.px(2), h - y - U.px(6), p) }
        // -1: none of them.
        if (at >= 0f) chosenPlate(cv, context, r)
        // Always the same letters, also where the carved capitals would fit (owner, 2026-12-30): these rows stand under each other.
        labels.forEachIndexed { i, l -> val on = kotlin.math.abs(at - i) < 0.5f; U.label(cv, context, l, (e[i] + e[i + 1]) / 2, h / 2 - U.px(1), U.px(size), e[i + 1] - e[i] - U.px(12), if (on) Painted.DARK else 0xFFE8D8B8.toInt(), plain = true) }
    }
}

/** The bright bronze of what is chosen, over [r]: calm enough for dark letters up to its edge. */
fun chosenPlate(cv: Canvas, c: Context, r: RectF) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    // The dark seam, the painted bronze and its worn edge.
    p.color = 0xFF090706.toInt(); cv.drawRoundRect(r.left - U.px(3), r.top - U.px(3), r.right + U.px(3), r.bottom + U.px(3), U.px(9), U.px(9), p)
    U.raw(c, "ui_plate_bronze")?.let { b -> cv.save(); cv.clipPath(Path().apply { addRoundRect(r, U.px(7), U.px(7), Path.Direction.CW) })
        val sw = (r.width() / U.u * 1.9f).toInt().coerceAtMost(b.width - 60); val sx = minOf(300, b.width - 30 - sw).coerceAtLeast(30); val sh = (r.height() / U.u * 2.3f).toInt().coerceAtMost(b.height - 52)
        p.color = -1; cv.drawBitmap(b, Rect(sx, 26, sx + sw, 26 + sh), r, p); p.color = 0x70C89C58; cv.drawRect(r, p); cv.restore() }
    p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0x90FFE2A0.toInt(); cv.drawRoundRect(r.left + U.px(1), r.top + U.px(1), r.right - U.px(1), r.bottom - U.px(1), U.px(6), U.px(6), p)
}

/**
 * What the boss says: parchment with a small tail toward him; an optional key word (SCHAAK!) over dark ink in Atkinson 32. Holds a child for the line (the DM view).
 */
class Bubble(context: Context) : FrameLayout(context) {
    companion object { private const val TAIL = 30; private const val TAIL_UP = 14; const val INKRED = 0xFF8C1210.toInt() }
    class KeyWord(context: Context) : View(context) {
        var text: String = ""
        var color = INKRED
        override fun onDraw(cv: Canvas) { if (text.isNotEmpty()) { val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.cinzel(context, 900); textSize = U.fit(context, text, U.px(44), width.toFloat()); this.color = this@KeyWord.color }; cv.drawText(text, 0f, height / 2f - (p.ascent() + p.descent()) / 2, p) } }
    }
    val keyWord = KeyWord(context)
    init {
        setWillNotDraw(false)
        val padL = U.ipx(44 + 30); val padR = U.ipx(30)
        setPadding(padL, U.ipx(20), padR, U.ipx(22))
        addView(keyWord, LayoutParams(-1, U.ipx(64)))
    }
    /** The boss sits under it: the full width, the tail points down to him. */
    var tailDown = false; set(v) { field = v; setPadding(U.ipx(22), U.ipx(12), U.ipx(18), U.ipx(14 + TAIL)); override.setLineSpacing(0f, 1f) }
    /** Where the tail points, 0 to 1 of the width. */
    var tailAt = 0.5f
    /** It hangs before his chest and grows up, the tail to his mouth; as wide as [wide], mockup pixels. */
    var tailUp = false; set(v) { field = v; if (v) setPadding(U.ipx(24), U.ipx(TAIL_UP + 8), U.ipx(24), U.ipx(12)) }
    var wide = 374
    /** In a two-player half the plaque lies right above the gems: less air, smaller long lines. */
    private var low = false
    fun low() { low = true; setPadding(paddingLeft, U.ipx(12), paddingRight, U.ipx(16)); override.setLineSpacing(0f, 1f) }
    fun setKeyWord(t: String?, color: Int = INKRED) {
        if (keyWord.text == (t ?: "") && keyWord.color == color && (keyWord.visibility == GONE) == t.isNullOrEmpty()) return
        keyWord.text = t ?: ""; keyWord.color = color
        keyWord.visibility = if (t.isNullOrEmpty()) GONE else VISIBLE
        keyWord.invalidate(); requestLayout()
    }
    private var lineView: View? = null
    private var shown: String? = null
    private val override = kitText(context, U.px(32), Painted.DARK, true).apply { setShadowLayer(0f, 0f, 0f, 0); setLineSpacing(U.px(8), 1f); visibility = GONE }
    /** The line view goes under the key word. */
    fun setLine(v: View) {
        lineView = v
        addView(v, LayoutParams(-1, -2).apply { topMargin = 0 })
        addView(override, LayoutParams(-1, -2))
        requestLayout()
    }
    private fun size(text: String) = if (asks) 34 else if (text.length > (if (low) 70 else if (tailDown) 60 else 90)) 28 else 32
    /** Two players on a phone: a question has the room of the cards, its words are large and clear of the torn edge. */
    var asks = false; set(v) { if (field == v) return; field = v; setPadding(paddingLeft, paddingTop, U.ipx(if (v) 48 else 30), paddingBottom); shown?.let { override.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(size(it))) } }
    /** A question (or another fixed line) replaces the DM's line until cleared. */
    fun setOverride(text: String?) {
        val on = !text.isNullOrEmpty()
        if (!on && shown != null && tailDown) { shown = null }
        if (on && tailDown) { if (shown != text) { shown = text; Pages.show(override, text!!, U.ipx(wide - 40), tailUp) } }
        else if (on && shown != text) { override.text = io.github.excusemi.dungeonchess.Dots.show(if (low) text!!.replace('\n', ' ') else text!!); shown = text; override.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(size(text!!))) }
        override.visibility = if (on) VISIBLE else GONE
        lineView?.visibility = if (on) GONE else VISIBLE
    }
    override fun onMeasure(w: Int, h: Int) {
        // Stack: key word (if any) then the line.
        val kw = keyWord.visibility == VISIBLE
        for (i in 1 until childCount) (getChildAt(i).layoutParams as? LayoutParams)?.topMargin = if (kw) U.ipx(64) else 0
        super.onMeasure(w, h)
    }
    /** Empty (no key word, no override, a silent DM): the plaque is not drawn. */
    val silent get() = empty()
    private fun empty() = keyWord.visibility != VISIBLE && override.visibility != VISIBLE &&
        lineView.let { it != null && !speaks(it) }
    /** The line view is a slot; the Dungeon Master sits inside it. */
    private fun speaks(v: View): Boolean = if (v is io.github.excusemi.dungeonchess.fx.DungeonMasterView) v.hasText()
        else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).any { speaks(g.getChildAt(it)) } } ?: false
    override fun dispatchDraw(cv: Canvas) { if (!empty()) super.dispatchDraw(cv) }
    override fun onDraw(cv: Canvas) {
        if (empty()) { postInvalidateDelayed(300); return }
        if (tailUp) {
            val r = RectF(0f, U.px(TAIL_UP), width.toFloat(), height.toFloat()); val x = width * tailAt
            parchment(cv, r, x - U.px(20), r.top + U.px(8), x, 0f, x + U.px(20), r.top + U.px(8))
            return
        }
        if (tailDown) {
            val r = RectF(0f, 0f, width.toFloat(), height - U.px(TAIL)); val x = width * tailAt
            parchment(cv, r, x - U.px(24), r.bottom - U.px(9), x + U.px(4), r.bottom + U.px(TAIL - 6), x + U.px(24), r.bottom - U.px(9))
            return
        }
        val h = height.toFloat(); val l = U.px(44)
        val r = RectF(l, 0f, width.toFloat(), h - U.px(8))
        val bh = r.height()
        parchment(cv, r, l + U.px(9), bh * 0.4f, U.px(10), bh * 0.6f, l + U.px(9), bh * 0.62f)
    }
    /** The sheet and its tail, a torn corner in the same colour. */
    private fun parchment(cv: Canvas, r: RectF, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
        Painted.draw(cv, context, Painted.Face.PARCHMENT, r)
        val tail = Path().apply { moveTo(x0, y0); lineTo(x1, y1); lineTo(x2, y2) }; val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB08E5E.toInt() }
        cv.drawPath(Path(tail).apply { close() }, p); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0xFF5A3C1C.toInt(); cv.drawPath(tail, p)
    }
}

/** How the game stands for one side, in seven steps: -3 (the other is winning) to 3 (this side is). A step is only left when it is clearly over. */
object Standing {
    private val EDGES = floatArrayOf(0.08f, 0.20f, 0.35f)
    fun step(own: Float, was: Int = 0): Int {
        val d = own - 0.5f; val n = EDGES.count { kotlin.math.abs(d) >= it } * (if (d < 0) -1 else 1)
        if (n == was || kotlin.math.abs(n - was) > 1) return n
        val edge = EDGES[maxOf(kotlin.math.abs(n), kotlin.math.abs(was)) - 1]
        return if (kotlin.math.abs(kotlin.math.abs(d) - edge) < 0.02f) was else n
    }
    fun key(step: Int) = when { step == 0 -> "score_even"; step > 0 -> "score_you_$step"; else -> "score_other_${-step}" }
}

/**
 * The score (V062): you against the other, whatever colour you play. A slim upright glass like the gem row: ivory from
 * below is you, wine red from above the other, a gold tick on both sides is even. No number: the taken pieces have one.
 */
class Gauge(context: Context, private val white: Boolean) : EvalBarView(context) {
    /** The step changed: what it is now, for this side; [first]: only just known (a continued game), nothing to announce. */
    var onStep: (step: Int, first: Boolean) -> Unit = { _, _ -> }
    var step = 0; private set
    private var first = true
    override fun setScore(p: Float) {
        super.setScore(p); val n = Standing.step(if (white) p else 1 - p, step); val was = step; step = n
        if (n != was) onStep(n, first); first = false; postInvalidateOnAnimation()
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val path = Path(); private val m = android.graphics.Matrix()
    private var movedAt = 0L; private var last = -1f
    private fun liquid(c: Canvas, name: String, clip: Path, groove: RectF, now: Long, seed: Int) {
        val b = U.raw(context, name) ?: return; val k = groove.width() / b.width * 1.35f; val t = if (io.github.excusemi.dungeonchess.fx.fire.Fire.calm) 0f else now / 1000f
        c.save(); c.clipPath(clip)
        val s = shaders.getOrPut(name) { android.graphics.BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.REPEAT) }
        // Two layers of the same paint, each at its own slow speed.
        for (i in 0..1) { m.setScale(if (i == 0) k else -k * 1.3f, k * (1f + 0.3f * i)); m.postTranslate(groove.left + groove.width() * (0.1f * kotlin.math.sin(t * 0.35f + seed + i * 2f) + i), groove.bottom - t * U.px(3.2f + 2.6f * i) % (b.height * k * (1f + 0.3f * i))); s.setLocalMatrix(m); p.shader = s; p.alpha = if (i == 0) 255 else 95; c.drawRect(groove, p) }
        p.shader = null; p.alpha = 255
        c.restore()
    }
    private val shaders = HashMap<String, android.graphics.BitmapShader>()
    override fun onDraw(c: Canvas) {
        val bar = U.raw(context, "bar_iron") ?: return; val calm = io.github.excusemi.dungeonchess.fx.fire.Fire.calm; val now = System.currentTimeMillis() % 3_600_000L
        val h = minOf(height.toFloat(), U.px(292)); val k = h / bar.height; val w = bar.width * k; val x = (if (width < U.px(88)) width / 2f /* a narrow place: in the middle of it */ else width - U.px(44)) - w / 2; val y = (height - h) / 2
        val g = RectF(x + 33 * k, y + 118 * k, x + 89 * k, y + 768 * k)
        val own = if (white) shown else 1 - shown; if (last < 0f) last = own; if (kotlin.math.abs(own - last) > 0.004f) { movedAt = now; last = own }
        val split = g.bottom - g.height() * own.coerceIn(0.06f, 0.94f)
        p.color = 0x70000000; p.maskFilter = SOFT; c.drawRect(x + 24 * k, y + 110 * k, x + 104 * k, y + 792 * k, p); p.maskFilter = null; p.color = -0x1000000
        // Where the two meet: level at rest, it rocks for a moment after a change.
        val age = (now - movedAt).coerceAtLeast(0) / 1000f; val a = if (calm || movedAt == 0L || age > 3f) 0f else U.px(5) * kotlin.math.exp(-1.6f * age) * kotlin.math.sin(age * 9f)
        val bend = if (calm) 0f else U.px(1.5f) * kotlin.math.sin(now / 1300f)
        fun surface(q: Path) { q.moveTo(g.left, split - a); q.cubicTo(g.left + g.width() * 0.35f, split - a * 0.3f + bend, g.left + g.width() * 0.65f, split + a * 0.3f - bend, g.right, split + a) }
        path.reset(); surface(path); path.lineTo(g.right, g.bottom); path.lineTo(g.left, g.bottom); path.close(); liquid(c, if (white) "liquid_pearl" else "liquid_ink", path, g, now, 1)
        path.reset(); surface(path); path.lineTo(g.right, g.top); path.lineTo(g.left, g.top); path.close(); liquid(c, if (white) "liquid_ink" else "liquid_pearl", path, g, now, 4)
        path.reset(); surface(path); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(6); p.color = 0x50FFC460; c.drawPath(path, p); p.strokeWidth = U.px(2.5f); p.color = Painted.AMBER; c.drawPath(path, p); p.style = Paint.Style.FILL
        // A round glass: darker at both sides.
        p.color = -0x1000000; p.shader = LinearGradient(g.left, 0f, g.right, 0f, intArrayOf(0x88000000.toInt(), 0x18FFFFFF, 0x99000000.toInt()), floatArrayOf(0f, 0.38f, 1f), Shader.TileMode.CLAMP); c.drawRect(g, p); p.shader = null
        c.drawBitmap(bar, null, RectF(x, y, x + w, y + h), p)
        if (!calm && isShown) postInvalidateDelayed(if (a != 0f) 16 else io.github.excusemi.dungeonchess.fx.fire.Fire.wait(2))
    }
    private companion object { val SOFT by lazy { android.graphics.BlurMaskFilter(U.px(8).coerceAtLeast(1f), android.graphics.BlurMaskFilter.Blur.NORMAL) } }
}

/** mana_bar(): gems on a panel and the count "2/3" in engraved cyan. Gems shrink when the maximum is above 3. */
class ManaRow(context: Context) : View(context) {
    var mana = 0; var max = 0
    /** 60/84 in the two-player halves. */
    var scale = 1f
    /** The width there is (mockup px): with many gems they get smaller, the number does not. 0: as wide as it likes. */
    var room = 0f
    /** At least so much between the gems and a wide number (mockup px); 0: as it falls. */
    var free = 0f
    /** So wide and high (mockup px), from the corner of the row: one stone with the number, on a plate of its own; null: the whole row. */
    var one: Pair<Int, Int>? = null; set(v) { if (v != field) { field = v; invalidate() } }
    private fun drawOne(c: Canvas, w: Float, h: Float) {
        val r = RectF(0f, 0f, w, h); U.shadow(c, r, U.px(8)); U.plate(c, r)
        val stone = U.raw(context, if (mana > 0) "gem_full" else "gem_empty"); val text = "$mana/$max"; val tone = if (missing > 0) io.github.excusemi.dungeonchess.Meaning.DANGER.screen else U.CYAN
        fun size(room: Float) = U.fit(context, text, U.px(44), room)
        // Beside each other, or on a narrow plate the stone over its number.
        if (w > h * 1.4f) { val s = h * 0.7f; val x = U.px(12); gem(c, stone, x + s / 2, h / 2, s); val from = x + s + U.px(4); U.display(c, context, text, (from + w - U.px(12)) / 2, h / 2, size(w - from - U.px(14)), tone) }
        else { gem(c, stone, w / 2, h * 0.3f, h * 0.4f); U.display(c, context, text, w / 2, h * 0.73f, minOf(size(w - U.px(18)), h * 0.36f), tone) }
    }
    /** Gems on their way (Treasure Chest): outlined places after the full ones. */
    var coming = 0; set(v) { if (v != field) { field = v; invalidate() } }
    /** Gems a card still needs: red places after the full ones. */
    var missing = 0; set(v) { if (v != field) { field = v; invalidate() } }
    private var lackAt = 0L; private var lack = 0
    /** The places of the [n] gems that are missing light up red, once. */
    fun lacks(n: Int) { lack = n; lackAt = System.currentTimeMillis(); invalidate() }
    /** 0..1: the gems lie in the dark (the other one's turn, a question). */
    var dark = 0f; set(v) { if (v != field) { field = v; invalidate() } }
    private val inDark = Paint()
    override fun draw(c: Canvas) {
        if (dark <= 0f) { super.draw(c); return }
        val k = 1f - 0.35f * dark; inDark.colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setScale(k, k, k, 1f) })
        // A gem on its way may still be outside the row.
        c.saveLayer(-U.px(40), -U.px(420), width + U.px(420), height + U.px(60), inDark); super.draw(c); c.restore()
    }
    private var flyAt = 0L; private var flyN = 1; private var glowAt = 0L
    /** There is no room for the gem of this turn. */
    fun glow() { glowAt = System.currentTimeMillis(); invalidate() }
    /** Where the next new gem comes from (row pixels); null: the table. */
    var source: android.graphics.PointF? = null
    /** It leaves [source] this much later. */
    var sourceWait = 0L
    private var from: android.graphics.PointF? = null
    /** A new gem flies in and lands with its sound. */
    fun set(n: Int, total: Int) {
        if (n == mana && total == max) return
        if (n > mana && total == max && isAttachedToWindow && !io.github.excusemi.dungeonchess.fx.sound.SoundEngine.held) {
            flyAt = System.currentTimeMillis() + sourceWait; from = source; flyN = n - mana
            postDelayed({ io.github.excusemi.dungeonchess.fx.sound.SoundEngine.small("mana_gain") }, FLY_MS + sourceWait)
        }
        // A bigger pouch: the row lights up round its new place.
        if (total > max && max > 0 && isAttachedToWindow) glow()
        source = null; sourceWait = 0; mana = n; max = total; invalidate()
    }
    /** Where the drawn row ends (panel plus the count), in mockup px: the chips start right of it. */
    fun contentWidth(): Float {
        if (max <= 0) return 0f
        one?.let { return it.first.toFloat() }
        return panelWidth() + 90f * factor() + count() / 2 + 8f
    }
    private fun factor() = scale * when { max <= 3 -> 1f; max == 4 -> 0.85f; else -> 0.66f }
    /** More than this many lie in two rows: beside each other they would get too small to count. */
    private val rows get() = if (max > ROW) 2 else 1
    private val per get() = (max + rows - 1) / rows
    private fun panelWidth() = gems() * (per * GEM_W + 30f)
    /** The panel is as high as its number needs; for two rows as high as there is room. */
    private fun panelHigh() = 114f * factor().let { if (rows == 1 || height == 0) it else maxOf(it, minOf(it * 1.45f, (height / U.u - 18f) / 114f)) }
    /** Two rows grow upwards round the middle of the one row: under it lie the cards. */
    private fun panelTop() = if (rows == 1) 10f else 10f + 57f * factor() - panelHigh() / 2
    /** The middle of place [i], mockup px. */
    private fun at(i: Int, k: Float): Pair<Float, Float> = (58 * k + i % per * GEM_W * k) to (panelTop() + panelHigh() / 2 + (if (rows == 1) 0f else (i / per - 0.5f) * ROW_H * k))
    /** The size of one gem: [factor], or what fits in [room]. */
    private fun gems(): Float = factor().let { k -> if (room <= 0) k else minOf(k, (room - 8f - 90f * k - count() / 2) / (per * GEM_W + 30f)) }.let { k -> if (rows == 1) k else minOf(k, panelHigh() / (2 * ROW_H + 26f)) }
    private fun count(): Float {
        val k = factor()
        return TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.cinzel(context, 900); textSize = 64f * k }.measureText("$mana/$max")
    }
    override fun onDraw(c: Canvas) {
        if (max <= 0) return
        one?.let { (w, h) -> drawOne(c, U.px(w), U.px(h)); return }
        val n = factor(); val k = gems()
        val pw = U.px(panelWidth()); val ph = U.px(panelHigh())
        val r = RectF(0f, U.px(panelTop()), pw, U.px(panelTop()) + ph)
        U.shadow(c, r, U.px(8), U.px(8)); U.plate(c, r)
        val full = U.raw(context, "gem_full"); val empty = U.raw(context, "gem_empty")
        // Gem body 60x84 (times k) inside a sprite with 30 px padding; first body at 28, one every gw.
        val age = System.currentTimeMillis() - flyAt
        val flying = age < FLY_MS + 260 && mana > 0
        for (i in 0 until max) gem(c, if (i < mana && !(flying && i >= mana - flyN)) full else empty, U.px(at(i, k).first), U.px(at(i, k).second), U.px(80 * k))
        val red = (System.currentTimeMillis() - lackAt) / 900f; val lit = if (red in 0f..1f) kotlin.math.sin(red * Math.PI).toFloat() else 0f; if (lit > 0f) postInvalidateOnAnimation()
        for (i in mana until minOf(max, mana + maxOf(coming, missing, if (lit > 0f) lack else 0))) { val need = missing > 0 || lit > 0f && i < mana + lack; if (!need && i >= mana + coming) continue
            val tone = if (need) io.github.excusemi.dungeonchess.Meaning.DANGER.screen else U.CYAN
            val x = at(i, k).first - 30 * k; val y = at(i, k).second - 42 * k; val w = 60 * k; val h = 84 * k
            val gem = Path().apply { moveTo(U.px(x + w / 2), U.px(y)); lineTo(U.px(x + w), U.px(y + h * 0.27f)); lineTo(U.px(x + w), U.px(y + h * 0.73f)); lineTo(U.px(x + w / 2), U.px(y + h)); lineTo(U.px(x), U.px(y + h * 0.73f)); lineTo(U.px(x), U.px(y + h * 0.27f)); close() }
            c.drawPath(gem, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(5); color = tone; if (missing == 0 && need) alpha = (255 * lit).toInt(); strokeJoin = Paint.Join.ROUND })
            if (!need) U.display(c, context, "+", U.px(x + w / 2), U.px(y + h / 2), U.px(46 * k), tone)
        }
        if (flying && full != null) for (j in 0 until flyN) {
            // From the tray down into its place, then a short bump.
            postInvalidateOnAnimation(); if (age < 0) continue
            val t = (age / FLY_MS.toFloat()).coerceAtMost(1f); val e = t * t * (3 - 2 * t); val b = ((age - FLY_MS) / 260f).coerceIn(0f, 1f)
            val s = if (t < 1f) 2.2f - 1.2f * e else 1f + 0.35f * kotlin.math.sin(b * Math.PI).toFloat()
            val x1 = U.px(at(mana - 1 - j, k).first); val y1 = U.px(at(mana - 1 - j, k).second)
            val cx = x1 + (1 - e) * (from?.let { it.x - x1 } ?: U.px(210)); val cy = y1 + (1 - e) * (from?.let { it.y - y1 } ?: -U.px(330))
            c.save(); c.translate(cx, cy); c.scale(s, s); gem(c, full, 0f, 0f, U.px(80 * k)); c.restore()
        }
        // "+1" above the place it landed on; a full row glows once.
        val up = (age - FLY_MS) / 700f
        if (up in 0f..1f && flyAt > 0) { val x = U.px(at(mana - 1, k).first); c.saveLayerAlpha(null, (255 * (1 - up * up)).toInt()); U.display(c, context, "+$flyN", x, U.px(2f - 26f * up), U.px(44 * n), U.LIT); c.restore() }
        val shine = (System.currentTimeMillis() - glowAt) / 900f
        if (shine in 0f..1f) { val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(7); color = Painted.AMBER; alpha = (255 * kotlin.math.sin(shine * Math.PI)).toInt() }; c.drawRoundRect(r, U.px(20), U.px(20), g) }
        if (up in 0f..1f || shine in 0f..1f) postInvalidateOnAnimation()
        U.display(c, context, "$mana/$max", pw + U.px(if (free > 0f) maxOf(90 * n, count() / 2 + free) else 90 * n), r.centerY(), U.px(64 * n), U.CYAN)
    }
    private val dst = RectF(); private val gp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private fun gem(c: Canvas, b: Bitmap?, x: Float, y: Float, w: Float) { b ?: return; val h = w * b.height / b.width; dst.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2); c.drawBitmap(b, null, dst, gp) }
    private companion object { const val FLY_MS = 520L; const val GEM_W = 84f * 0.72f + 26f; const val ROW = 6; const val ROW_H = 92f }
}

/** chip(): a small panel with an icon and an optional number (turns left, moves left). [ring]: the status colour. */
class Chip(context: Context, var icon: String, var value: String? = null, var ring: Int? = null, var iconDrawable: Drawable? = null) : View(context) {
    /** A word under icon and number, for a chip that does not explain itself. */
    var word: String? = null
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat() - U.px(8)
        val r = RectF(0f, 0f, w, h)
        U.shadow(c, r, U.px(8)); U.plate(c, r)
        fun ring() = ring?.let { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(3); color = 0xFF000000.toInt() or it }
            c.drawRoundRect(RectF(U.px(3), U.px(3), w - U.px(4), h - U.px(4)), U.px(15), U.px(15), p) }
        word?.let { t ->
            ring()
            val s = U.px(if (value == null) 48 else 42)
            U.bmp(context, "ic_$icon")?.let { U.draw(c, it, if (value == null) (w - s) / 2 else U.px(12), U.px(if (value == null) 10 else 13), scale = s / it.width) }
            value?.let { U.display(c, context, it, U.px(60), U.px(34), U.px(40), U.BONE, Paint.Align.LEFT) }
            U.label(c, context, t, w / 2, h - U.px(26), U.px(28), w - U.px(12), U.BONE, plain = true)
            return
        }
        ring()
        val isz = U.px(56)
        val x = if (value != null) U.px(10) else (w - isz) / 2
        val d = iconDrawable
        if (d != null) { d.setBounds(x.toInt(), ((h - isz) / 2).toInt(), (x + isz).toInt(), ((h + isz) / 2).toInt()); d.draw(c) }
        else U.bmp(context, "ic_$icon")?.let { U.draw(c, it, x, (h - isz) / 2, scale = isz / it.width) }
        value?.let { U.display(c, context, it, w - U.px(14), h / 2 - U.px(2), U.px(40), U.BONE, Paint.Align.RIGHT) }
    }
}

/**
 * The middle of the painted table (0.6.2: nothing of its own to see). [floor] holds the stage content (card slot, status card).
 */
class Tray(context: Context, val small: Boolean = false) : FrameLayout(context) {
    val size = if (small) 430 else 600
    private val pad = 44
    private val rim = if (small) 24 else 28
    val floor = FrameLayout(context)
    /** The status caption on the floor (set by the table). */
    var caption: View? = null
    /** A played card lies on the tray: no question, no status card, no caption. */
    var rolling = false
    init {
        setWillNotDraw(false); clipChildren = false
        val f = U.ipx(rim + 6)
        addView(floor, LayoutParams(U.ipx(size) - 2 * f, U.ipx(size) - 2 * f).apply { leftMargin = U.ipx(pad) + f; topMargin = U.ipx(pad) + f })
    }

    /** The floor is the whole view: whoever lays it out says where things lie. */
    fun bare() { floor.layoutParams = LayoutParams(-1, -1) }
    fun widthPx() = U.ipx(size + 2 * pad)
    fun heightPx() = U.ipx(size + 2 * pad + 12)

}

/**
 * Card zoom (v21_1b): the table dims, the card large with a slow shine, what it does in steps, what it
 * costs, the mana row and the gold SPEEL key (dim when it cannot be played now), and the key that throws it into the fire. Back or a tap
 * outside closes it. [half]: two players, everything within one player's half (700 high), the words beside the card.
 */
class Zoom(context: Context, title: String, private val face: io.github.excusemi.dungeonchess.fx.hand.CardFaces.Face, mana: Int, max: Int, canPlay: Boolean, playLabel: String, help: String, line: String, private val half: Boolean, fire: Pair<String, Boolean>?, /** What the card costs: the gems still missing are shown in the row. */ cost: Int,
           /** Null: only to look at, it lies on the table. */ onPlay: (() -> Unit)?, onBurn: () -> Unit, private val onClose: () -> Unit, /** The height of a phone, mockup pixels; 0: the Evo. */ private val phone: Int = 0) : FrameLayout(context) {
    /** A phone: the card smaller, the rest right under it. */
    private val wide = if (phone == 0) 470 else 330 + (phone - 1560) * 2 / 3; private val top = if (phone == 0) 150 else 128
    private val t0 = System.currentTimeMillis()
    private val titleText = title.uppercase()
    private fun at(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    init {
        setWillNotDraw(false); isClickable = true
        setOnClickListener { onClose() }
        io.github.excusemi.dungeonchess.BackKey.add(this) { onClose() }
        fun words(t: String, size: Int, color: Int, desc: String) = kitText(context, U.px(size), color, true).apply { text = t; gravity = android.view.Gravity.CENTER; contentDescription = desc }
        fun key(kind: Key.Kind, label: String, desc: String, size: Float, go: () -> Unit) = Key(context, kind, label, labelSize = size).apply { contentDescription = desc; plain = kind != Key.Kind.GOLD; setOnClickListener { go() } }
        val play = key(Key.Kind.GOLD, playLabel, "zoom_play", if (half) 46f else 56f) { onPlay?.invoke() }.apply { off = !canPlay }
        val change = fire?.let { (label, ready) -> key(Key.Kind.SLATE, label.substringBefore('\n'), "zoom_fire", if (half) 34f else 42f) { onBurn() }.apply { off = !ready; caption = label.substringAfter('\n') } }
        fun steps(w: Int, h: Int) = io.github.excusemi.dungeonchess.CardSteps.view(context, help, w, h)
        if (half) {
            at(steps(STEPS_HALF.first, STEPS_HALF.second), 286, 32, STEPS_HALF.first, STEPS_HALF.second); at(words(line, 26, U.LIT, "zoom_line"), 286, 366, 420, 104)
            if (onPlay != null) at(play, 330, 478, 340, 96); change?.let { at(it, 330, 584, 340, 92) }
        } else if (phone > 0) { val y = top + wide * 3 / 2 + 12
            at(steps(STEPS.first, STEPS.second), 50, y, STEPS.first, STEPS.second); at(words(line, 34, U.LIT, "zoom_line"), 40, y + 394, 640, 96)
            if (onPlay != null) { at(ManaRow(context).apply { set(mana, max); missing = cost - mana }, 200, y + 494, 520, 124); at(play, 150, y + 622, 420, 118) }; change?.let { at(it, 80, y + 752, 560, 118) }
        } else {
            at(steps(STEPS.first, STEPS.second), 50, 900, STEPS.first, STEPS.second); at(words(line, 34, U.LIT, "zoom_line"), 40, 1300, 640, 100)
            if (onPlay != null) { at(ManaRow(context).apply { set(mana, max); missing = cost - mana }, 200, 1400, 520, 130); at(play, 150, 1536, 420, 118) }; change?.let { at(it, 80, 1672, 560, 118) }
        }
    }
    override fun onDraw(c: Canvas) {
        // Only this view: the table does not clip what lies on it.
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = 0xF206040C.toInt() })
        // The card has its own name on it; only whose it is, when it is not yours.
        if (titleText.isNotEmpty()) U.display(c, context, titleText, if (half) U.px(415) else width / 2f, U.px(if (half) 24 else 90), U.fit(context, titleText, U.px(if (half) 32 else 48), U.px(560)), 0xFFE6C06A.toInt())
        // A slight tilt and a moving shine. With a grand frame all of it stays on the screen, above the steps: then the card itself is a little smaller.
        var w = U.px(if (half) 240 else wide); val tall = face.card.height() / face.card.width().toFloat(); var y = U.px(if (half) 122 else top)
        if (face.grand) { val from = U.px(if (titleText.isEmpty()) 14 else 124); val to = U.px(top + wide * 3 / 2 + if (phone > 0) 10 else 40); val k = minOf(w / face.card.width(), U.px(696) / face.b.width, (to - from) / face.b.height)
            w = k * face.card.width(); y = (y - face.card.top * k).coerceIn(from, maxOf(from, to - face.b.height * k)) + face.card.top * k }  // a tall frame fills the room exactly: rounding made that an empty range
        val h = w * tall; val x = if (half) U.px(24) else (width - w) / 2f
        val dst = RectF(x, y, x + w, y + h)
        c.save(); c.rotate(-1.2f, dst.centerX(), dst.centerY())
        U.shadow(c, dst, U.px(30), U.px(22))
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFC233.toInt(); maskFilter = android.graphics.BlurMaskFilter(U.px(18), android.graphics.BlurMaskFilter.Blur.OUTER) }
        if (!face.grand) c.drawRoundRect(RectF(dst.left + U.px(6), dst.top + U.px(6), dst.right - U.px(6), dst.bottom - U.px(6)), U.px(30), U.px(30), glow)
        face.draw(c, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val k = ((System.currentTimeMillis() - t0) % 3200) / 3200f
        val bx = x - w * 0.6f + k * w * 2.2f
        val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(bx, y, bx + w * 0.35f, y + h * 0.3f, intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        }
        c.clipRect(dst); c.drawRect(dst, shine)
        c.restore()
        postInvalidateDelayed(33)
    }
    companion object { /** Room for the steps, mockup pixels: one player, and within a half. */ val STEPS = 620 to 390; val STEPS_HALF = 420 to 324 }
}

/** The boss's played card over the table: big, its face, and a line under it when that says more ([parchment]). */
class BigCard(context: Context, private val face: io.github.excusemi.dungeonchess.fx.hand.CardFaces.Face, line: String, parchment: Boolean) : FrameLayout(context) {
    /** On a low screen the words lie beside the card. */
    private val low = io.github.excusemi.dungeonchess.Look.low(context)
    init {
        setWillNotDraw(false); isClickable = true; contentDescription = "maia_card"; alpha = 0f; animate().alpha(1f).setDuration(160).start()
        // The card says it; what only the sentence tells stands on parchment.
        if (parchment) addView(kitText(context, U.px(36), Painted.DARK, true).apply { setShadowLayer(0f, 0f, 0f, 0); text = line; gravity = android.view.Gravity.CENTER; setPadding(U.ipx(40), U.ipx(24), U.ipx(40), U.ipx(28)); setBackgroundResource(io.github.excusemi.dungeonchess.R.drawable.ui_parchment); contentDescription = "maia_card_line" }, if (low) LayoutParams(U.ipx(600), -2, android.view.Gravity.CENTER_VERTICAL).apply { leftMargin = U.ipx(1000) } else LayoutParams(U.ipx(600), -2).apply { leftMargin = U.ipx(60); topMargin = U.ipx(1150) })
        else contentDescription = "maia_card: $line"
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(0xEC06040C.toInt())
        val w = U.px(if (low) 440 else 480); val h = w * face.card.height() / face.card.width(); val x = if (low && childCount > 0) U.px(500) else (width - w) / 2; val y = if (low) (height - h) / 2 else U.px(372)
        face.draw(c, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
}

/**
 * Double or Nothing: how many gems to stake (V062). Back puts the card back in the hand ([onBack]).
 */
class ChoiceView(context: Context, title: String, line: String, private val stakes: List<Int>, private val half: Boolean, private val pick: (Int) -> Unit, onBack: () -> Unit, /** Mockup pixels. */ private val high: Int = 1920) : FrameLayout(context) {
    private val titleText = title
    private val boxes = ArrayList<RectF>()
    init {
        setWillNotDraw(false); isClickable = true; contentDescription = "choice"
        addView(kitText(context, U.px(if (half) 34 else 46), U.LIT, true).apply { text = titleText; gravity = android.view.Gravity.CENTER; contentDescription = "choice_title" }, LayoutParams(U.ipx(540), U.ipx(130)).apply { leftMargin = U.ipx(140); topMargin = U.ipx(if (half) 10 else 200) })
        if (line.isNotEmpty() && !half) addView(kitText(context, U.px(34), U.BONE, true).apply { text = line; gravity = android.view.Gravity.CENTER }, LayoutParams(U.ipx(640), U.ipx(200)).apply { leftMargin = U.ipx(40); topMargin = U.ipx(1480 - (1920 - high)) })
        io.github.excusemi.dungeonchess.BackKey.add(this) { onBack() }
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(0xE606040C.toInt()); boxes.clear()
        val n = stakes.size
        for (i in 0 until n) {
            val w = U.px(280); val h = U.px(if (half) 330 else 420); val x = width / 2f + (i - (n - 1) / 2f) * (w + U.px(24)) - w / 2; val y = U.px(if (half) 190 else 700 - (1920 - high) / 2)
            val r = RectF(x, y, x + w, y + h); boxes += r; U.shadow(c, r, U.px(8)); U.plate(c, r)
            val b = U.raw(context, "gem_full"); val gap = U.px(96); val gw = U.px(92)
            for (j in 0 until stakes[i]) b?.let { U.draw(c, it, r.centerX() + (j - (stakes[i] - 1) / 2f) * gap - gw / 2, y + h * 0.36f - gw / 2, scale = gw / it.width) }
            U.display(c, context, "${stakes[i]}", r.centerX(), y + h * 0.80f, U.px(90), U.BONE)
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) boxes.indexOfFirst { it.contains(e.x, e.y) }.let { if (it >= 0) pick(it) }
        return true
    }
    /** For the QA driver: the middle of each choice, in this view. */
    fun points() = boxes.map { it.centerX() to it.centerY() }
}

/** The fire of a hand, in an iron brazier: ready it burns high, after a card it grows back from embers in [wait] own moves (art/src/fire.py). */
/** What to do now because of a card, beside its small picture. */
class TaskView(context: Context) : android.widget.LinearLayout(context) {
    private val art = android.widget.ImageView(context); private val line = kitText(context, U.px(40), U.LIT, true).apply { contentDescription = "task_line"; gravity = android.view.Gravity.CENTER_VERTICAL }
    /** Which card this is about. */
    private val title = kitText(context, U.px(30), U.BONE, true).apply { contentDescription = "task_card" }
    init { orientation = HORIZONTAL; gravity = android.view.Gravity.CENTER; contentDescription = "task"; addView(art, LayoutParams(U.ipx(168), U.ipx(252)))
        addView(android.widget.LinearLayout(context).apply { orientation = VERTICAL; addView(title, LayoutParams(-1, -2)); addView(line, LayoutParams(-1, -2)) }, LayoutParams(0, -2, 1f).apply { marginStart = U.ipx(24) }) }
    /** On a phone: only the words, as high as the row they lie over ([high], [wide] in mockup pixels). */
    fun low(high: Int, wide: Int) { full = wide - 40; room = full; art.visibility = GONE; title.visibility = GONE; setPadding(U.ipx(18), U.ipx(8), U.ipx(18), U.ipx(14)); minimumHeight = U.ipx(high); line.gravity = android.view.Gravity.CENTER }
    private var room = 0; private var full = 0; private var free = 0
    /** Room on the left for small cards that lie on the plate ([px] mockup pixels, 0: none); they take the place of its own picture. */
    fun beside(px: Int) { if (px == free) return; free = px; val low = full > 0
        if (low) { room = full - px; setPadding(U.ipx(18 + px), paddingTop, paddingRight, paddingBottom) } else { art.visibility = if (px > 0) GONE else VISIBLE; setPadding(U.ipx(22 + px), paddingTop, paddingRight, paddingBottom) }
        fit() }
    private fun fit() { if (room > 0) for (s in intArrayOf(36, 32, 28)) { line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(s)); if (android.text.StaticLayout.Builder.obtain(line.text, 0, line.text.length, line.paint, U.ipx(room)).build().lineCount <= (if (s > 30) 1 else 2)) break } }
    /** What there is to see and read. */
    fun parts(): List<View> = listOf(art, title, line)
    private var card = -1
    fun set(kind: Int, face: () -> android.graphics.Bitmap, name: String, text: String) { if (title.text.toString() != name) title.text = name; if (kind != card) { card = kind; art.setImageBitmap(face()) }; if (line.tag != text) { line.tag = text; line.text = io.github.excusemi.dungeonchess.Dots.show(if (room > 0) "$name. $text" else text); fit() } }
}

object Pages {
    /** What the boss says is always there as a whole, on as many lines as it needs: verses run on. */
    fun whole(text: String) = text.split('\n').joinToString(" ") { it.trim() }.trim()
    /** The largest size at which [text] takes three lines in [width]; a longer one the smallest, and the parchment grows down. */
    fun size(v: android.widget.TextView, text: String, width: Int, flat: Boolean = false): Float { val p = android.text.TextPaint(v.paint)
        for (s in if (flat) intArrayOf(32, 30, 28) else intArrayOf(32, 30)) { p.textSize = U.px(s); val t = io.github.excusemi.dungeonchess.Dots.show(text); if (android.text.StaticLayout.Builder.obtain(t, 0, t.length, p, width.coerceAtLeast(1)).build().lineCount <= (if (flat) 2 else 3)) return U.px(s) }
        return U.px(28) }
    /** [flat]: a wide low plate, two lines. */
    fun show(v: android.widget.TextView, text: String, width: Int, flat: Boolean = false) { v.text = io.github.excusemi.dungeonchess.Dots.show(whole(text)); v.maxLines = 9; v.minHeight = if (flat) 0 else U.ipx(80); v.gravity = if (flat) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL; v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size(v, v.text.toString(), width, flat)) }
}

/** The fire bowl beside the hand. */
class FireBowl(context: Context) : View(context) {
    /** You may burn a card now: flames; else embers. */
    var ready = false; set(v) { if (v != field) { field = v; invalidate() } }
    private var shakeAt = 0L
    /** Not now: it shakes. */
    fun shake() { shakeAt = System.currentTimeMillis(); puff() }
    /** Its fire stays under the strip with the answers. */
    var modest = false; set(v) { if (v != field) { field = v; invalidate() } }
    /** A tap while a card burns ends the show. */
    var onSkip: (() -> Unit)? = null
    private var near = 0f; private var held = false; private var lean = 0f; private var level = -1f; private var fedAt = 0L; private var fedFor = 1L; private var puffAt = 0L; private var last = 0L; private var frame = 0f
    /** A card is held: how near it is and on which side (pixels). */
    fun hover(n: Float, h: Boolean, side: Float = 0f) { near = n; held = h; lean = side; invalidate() }
    /** A card went in: it flares up for [ms]. */
    fun feed(ms: Long = 1350) { fedAt = System.currentTimeMillis(); fedFor = ms; invalidate() }
    fun calm() { fedFor = minOf(fedFor, System.currentTimeMillis() - fedAt + 250); invalidate() }
    val burning get() = System.currentTimeMillis() - fedAt < fedFor
    /** Too low: a dull puff. */
    fun puff() { puffAt = System.currentTimeMillis(); io.github.excusemi.dungeonchess.fx.sound.SoundEngine.play(io.github.excusemi.dungeonchess.fx.sound.Sfx.CARD_BLOCKED, 0.5f, pitch = 0.6f); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val dst = RectF()
    private fun sprite(c: Canvas, name: String, cx: Float, bottom: Float, w: Float, h: Float, a: Float = 1f) { val b = U.bmp(context, name) ?: return; p.alpha = (255 * a).toInt().coerceIn(0, 255); dst.set(cx - w / 2, bottom - h, cx + w / 2, bottom); c.drawBitmap(b, null, dst, p) }
    /** Where the fire stands, in this view. */
    val originY get() = height - width * BOWL * (1f - FIRE_Y)
    /** The front rim, over the flames and over a card that burns in the bowl; [r] is this view on that canvas. */
    fun front(c: Canvas, r: RectF) = part(c, "fire_bowl_front", r.left, r.right, r.bottom)
    /** The opening; what goes into the fire is seen only through it. [r] is this view on that canvas. */
    fun mouth(r: RectF): RectF { val k = r.width() / 480f; val x = r.left + 239 * k; val y = r.bottom - r.width() * BOWL + 131 * k; return RectF(x - 198 * k, y - 113 * k, x + 198 * k, y + 113 * k) }
    private fun part(c: Canvas, name: String, left: Float, right: Float, bottom: Float) {
        val b = U.raw(context, name) ?: return; if (!b.hasMipMap()) b.setHasMipMap(true)
        dst.set(left, bottom - (right - left) * BOWL, right, bottom); p.color = 0xFF000000.toInt(); p.style = Paint.Style.FILL; c.drawBitmap(b, null, dst, p)
    }
    private val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(0f, 0f, 1f, intArrayOf(0xB4000000.toInt(), 0x78000000, 0), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP) }
    /** Soft and dark, under the foot. */
    private fun shadow(c: Canvas, cx: Float, w: Float) { c.save(); c.translate(cx, height - w * 0.17f); c.scale(w * 0.56f, w * 0.25f); c.drawCircle(0f, 0f, 1f, dark); c.restore() }
    override fun onDraw(c: Canvas) {
        val now = System.currentTimeMillis(); val dt = ((now - last) / 1000f).coerceIn(0f, 0.1f); last = now; val still = io.github.excusemi.dungeonchess.fx.fire.Fire.calm
        val w = width.toFloat(); val cx = w / 2; val y = originY; val fire = io.github.excusemi.dungeonchess.fx.fire.Fire
        val open = ready; val rest = if (!ready) 0f else if (modest) 0.26f else 0.42f
        val want = when { burning -> 1.1f; held && open -> 0.78f + 0.32f * near; else -> rest }
        val sq = (now - shakeAt) / 420f; c.save(); if (sq < 1f) c.translate(kotlin.math.sin(sq * 25f) * w * 0.05f * (1f - sq), 0f)
        // The place to drop the card you hold.
        if (held && open) { p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.035f; p.color = 0xFFFFC24A.toInt(); p.alpha = (150 + 100 * near).toInt(); c.drawRoundRect(RectF(w * 0.03f, w * 0.03f, w * 0.97f, height - w * 0.03f), w * 0.14f, w * 0.14f, p); p.style = Paint.Style.FILL; p.color = -0x1000000 }
        level = if (level < 0f) want else level + (want - level) * (dt * (if (want > level) 9f else 3.5f)).coerceAtMost(1f)
        if (!still) frame += dt * (15f + 9f * level)
        val flick = if (still) 1f else 0.9f + 0.06f * kotlin.math.sin(now / 90.0).toFloat() + 0.04f * kotlin.math.sin(now / 37.0).toFloat()
        shadow(c, cx, w)
        // Its light on the table.
        if (level > 0.04f) fire.glow(c, context, cx, y - w * 0.10f * level, w * (0.62f + 0.5f * level), w * (0.44f + 0.58f * level), (0.24f + 0.42f * level) * flick)
        part(c, "fire_bowl", 0f, w, height.toFloat())
        // The coals are in the picture: they only glow a little up and down.
        fire.glow(c, context, cx, y - w * 0.06f, w * 0.36f, w * 0.15f, (if (still) 0.22f else 0.20f + 0.12f * kotlin.math.sin(now / 480.0).toFloat()) + 0.35f * level)
        if (level > 0.04f) {
            val h = w * (0.10f + 0.80f * level); val fw = w * (0.30f + 0.30f * level.coerceAtMost(1.2f)); val to = (lean * 0.35f).coerceIn(-w * 0.4f, w * 0.4f) * (if (held && open) 1f else 0f); val foot = y + w * 0.04f; val fx = cx - w * 0.01f
            fire.flame(c, context, fx - w * 0.15f, foot - w * 0.03f, fw * 0.8f, h * 0.66f, frame + 9.4f, 0.8f, true, to * 0.6f)
            fire.flame(c, context, fx + w * 0.16f, foot - w * 0.03f, fw * 0.8f, h * 0.72f, frame * 1.07f + 18.7f, 0.8f, false, to * 0.6f)
            fire.flame(c, context, fx, foot, fw * 1.15f, h, frame, 1f, false, to)
            // A few sparks that go up with the heat.
            if (!still && level > 0.3f) for (k in 0..6) {
                val per = 900 + k * 173L; val q = ((now + k * 377) % per) / per.toFloat(); val n = (now + k * 377) / per + k * 31; val r = ((n * 7919) % 97) / 97f
                val sx = cx + (r - 0.5f) * w * 0.5f + kotlin.math.sin(q * 7 + r * 9) * w * 0.06f; val sy = y - q * h * (0.9f + 0.5f * r)
                p.color = if (q < 0.5f) 0xFFFFDC7A.toInt() else 0xFFFF7A1C.toInt(); p.alpha = (255 * (1f - q) * (level * 1.4f).coerceAtMost(1f)).toInt().coerceIn(0, 255); c.drawCircle(sx, sy, w * (0.012f - 0.006f * q), p)
            }
        }
        part(c, "fire_bowl_front", 0f, w, height.toFloat())
        // The fire shines on the front rim.
        if (level > 0.04f) fire.glow(c, context, cx, y + w * 0.02f, w * 0.44f, w * 0.09f, (0.06f + 0.26f * level.coerceAtMost(1f)) * flick)
        val s = (now - puffAt) / 700f
        if (s < 1f) sprite(c, "fire_smoke", cx, y - s * w * 0.4f, w * (0.4f + 0.4f * s), w * (0.4f + 0.4f * s), 1f - s)
        p.alpha = 255; c.restore()
        if (still) postInvalidateDelayed(250) else if (held || burning || s < 1f || sq < 1f) postInvalidateOnAnimation() else postInvalidateDelayed(fire.wait(if (level > 0.1f) 1 else 2))
    }
    companion object {
        /** The picture fire_bowl (480 x 447): height by width, and where the flames stand in it, from the top. */
        const val BOWL = 447f / 480f; const val FIRE_Y = 245f / 447f
    }
}

/** The question state on the tray (v21_10): one big golden "?" with a glow, and the one thing to do as a picture. */
class QuestionMark(context: Context) : View(context) {
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = U.px(164)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.cinzel(context, 900); textSize = U.px(330); textAlign = Paint.Align.CENTER }
        val base = cy - (tp.ascent() + tp.descent()) / 2
        val pulse = 0.8f + 0.2f * kotlin.math.sin(System.currentTimeMillis() / 400.0).toFloat()
        tp.color = U.GOLD; tp.alpha = (140 * pulse).toInt(); tp.maskFilter = android.graphics.BlurMaskFilter(U.px(26), android.graphics.BlurMaskFilter.Blur.NORMAL)
        c.drawText("?", cx, base, tp)
        tp.maskFilter = null; tp.alpha = 255
        tp.style = Paint.Style.STROKE; tp.strokeWidth = U.px(8); tp.color = U.INK; c.drawText("?", cx, base, tp)
        tp.style = Paint.Style.FILL
        tp.shader = LinearGradient(0f, cy - U.px(150), 0f, cy + U.px(150), U.LIT, U.EDGE, Shader.TileMode.CLAMP)
        c.drawText("?", cx, base, tp)
        U.draw(c, U.bmp(context, "lift_pawn"), cx - U.px(70), U.px(852 - 504))
        postInvalidateDelayed(50)
    }
}

/** A question is open: soft warm light from the side of the player who is asked. [far]: he sits at the top. Dies out on all sides, no frame. */
class AskLight(context: Context) : View(context) {
    var far = false; set(v) { if (field != v) { field = v; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        p.shader = android.graphics.RadialGradient(0f, 0f, 1f, intArrayOf(0x8CFFBE6A.toInt(), 0x5CF2A04A, 0x24D88434, 0x00C07028), floatArrayOf(0f, 0.4f, 0.75f, 1f), android.graphics.Shader.TileMode.CLAMP)
            .apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(w * 0.78f, U.px(560)); postTranslate(w / 2f, h.toFloat()) }) }
    }
    override fun onDraw(c: Canvas) { val k = c.save(); if (far) c.rotate(180f, width / 2f, height / 2f); c.drawRect(0f, height - U.px(560), width.toFloat(), height.toFloat(), p); c.restoreToCount(k) }
}

/** Engraved Cinzel text (display()) as a view; [size] in mockup px. */
class Engraved(context: Context, var text: String, private val size: Float, private val color: Int = U.BONE, private val align: Paint.Align = Paint.Align.CENTER) : View(context) {
    override fun onDraw(c: Canvas) {
        val x = when (align) { Paint.Align.CENTER -> width / 2f; Paint.Align.LEFT -> 0f; else -> width.toFloat() }
        U.display(c, context, text, x, height / 2f, U.fit(context, text, U.px(size), width.toFloat()), color, align)
    }
}

/** A plain bitmap from the ui21 set, drawn at the mockup scale. */
class Picture(context: Context, private val name: String, private val scale: Float = 1f) : View(context) {
    override fun onDraw(c: Canvas) { U.draw(c, U.bmp(context, name), 0f, 0f, scale = U.u * scale) }
}

/** The iron bar lying down, liquid gold up to a stone handle; drag or tap to set. [steps] > 0 snaps. Without [knob] it only shows how far something is. */
class Slider(context: Context, var value: Float, private val steps: Int = 0, private val knob: Boolean = true, private val change: (Float) -> Unit) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val from get() = width * 118f / 876f
    private val long get() = width * 650f / 876f
    override fun onDraw(c: Canvas) {
        val bar = U.raw(context, "bar_iron") ?: return; val cy = height / 2f; val th = maxOf(width * 122f / 876f, U.px(78)); val x0 = from
        val g = RectF(x0, cy - th * 28 / 122, x0 + long, cy + th * 28 / 122); val x = x0 + long * value.coerceIn(0f, 1f)
        U.raw(context, "liquid_gold")?.let { b -> c.save(); c.clipRect(g.left, g.top, x, g.bottom); c.translate(g.left, g.bottom); c.rotate(-90f); val k = g.height() / b.width; var y = 0f; while (y < g.width()) { c.drawBitmap(b, null, RectF(0f, y, g.height(), y + b.height * k + 1), p); y += b.height * k }; c.restore() }
        p.shader = LinearGradient(0f, g.top, 0f, g.bottom, intArrayOf(0x66000000, 0x22FFFFFF, 0x77000000), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP); if (x > g.left) c.drawRect(g.left, g.top, x, g.bottom, p); p.shader = null
        c.save(); c.translate(0f, cy + th / 2); c.rotate(-90f); c.drawBitmap(bar, null, RectF(0f, 0f, th, width.toFloat()), p); c.restore()
        if (knob) { val s = U.px(74); U.raw(context, "slider_stone")?.let { c.drawBitmap(it, null, RectF(x - s / 2, cy - s / 2, x + s / 2, cy + s / 2), p) } }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!knob) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                var v = ((e.x - from) / long).coerceIn(0f, 1f)
                if (steps > 0) v = Math.round(v * steps) / steps.toFloat()
                if (v != value) { value = v; invalidate(); change(v) }
            }
        }
        return true
    }
}

/** One home for the Dungeon Master's picture (now the orb), so the portrait can be swapped later in one place. */
class DmView(context: Context) : FrameLayout(context)

/** A TextView in Atkinson, Bone, for kit text. */
fun kitText(c: Context, sizePx: Float, color: Int = U.BONE, bold: Boolean = false) = TextView(c).apply {
    typeface = U.atk(c, bold); setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sizePx); setTextColor(color)
    setShadowLayer(U.px(4), 0f, U.px(2), 0xCC000000.toInt())
}

/** [Painted.slot] as a background. */
class SlotDrawable : Drawable() {
    override fun draw(c: Canvas) = Painted.slot(c, RectF(bounds))
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** A painted panel (or another [face]) as a background. */
/** [corner]: the scale of its corners, smaller on a small plate. */
class PanelDrawable(private val face: Painted.Face = Painted.Face.IRON, private val corner: Float? = null) : Drawable() {
    private val part = made++
    override fun draw(c: Canvas) { val r = RectF(bounds); U.shadow(c, r, U.px(8)); if (corner == null) U.plate(c, r, face, part = part) else Painted.draw(c, U.app, face, r, 1f, corner, shadow = false, part = part) }
    private companion object { var made = 0 }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

@Suppress("unused") private val keepGravity = Gravity.CENTER
@Suppress("unused") private fun unusedLayout(l: Layout?, s: StaticLayout?) = l ?: s
