package io.github.excusemi.dungeonchess.fx.ui21

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import android.view.MotionEvent
import android.view.View

/**
 * The painted parts (UI-KIT.md): iron, bronze, red, panel and parchment, drawn as nine parts so the corners are never
 * stretched. A face of one size is drawn once, with its shadow, and kept as a bitmap.
 */
object Painted {
    /** [corner]: in the file; [scale]: of the corners at 720 wide; [calm]: the even tone under the words. [sheet]: the metal inside the frame, a large painting that is never stretched (owner, 2026-12-31). */
    enum class Face(val file: String, val corner: Int, val scale: Float, val calm: Int, val sheet: String? = null) {
        IRON("ui_plate_frame", 34, 0.8f, 0, "ui_iron"), BRONZE("ui_plate_bronze", 34, 0.8f, 0x73C49E5C), RED("ui_plate_red", 60, 0.5f, 0x594A100E),
        PANEL("ui_panel", 110, 0.62f, 0x50141211), /** Behind a chart: the dents softened. */
        SOFT("ui_plate_frame", 34, 0.8f, 0x60201F20, "ui_iron"), PARCHMENT("ui_parchment", 90, 0.4f, 0), SQUARE("ui_square", 34, 0.8f, 0x73282626)
    }
    /** Room around a face for its shadow. */
    private val M get() = U.ipx(16)
    private val cache = object : LruCache<String, Bitmap>(36 shl 20) { override fun sizeOf(k: String, b: Bitmap) = b.allocationByteCount }
    fun clear() = cache.evictAll()
    private val bp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** Small keys and low rows have smaller corners. */
    fun corners(f: Face, r: RectF) = if ((f == Face.IRON || f == Face.BRONZE) && minOf(r.width(), r.height()) < U.px(82)) 0.6f else f.scale

    /** [f] over [r]; [light] below 1 darker (pressed, off). [scale]: other corners than usual. */
    fun draw(cv: Canvas, c: Context, f: Face, r: RectF, light: Float = 1f, scale: Float = f.scale, shadow: Boolean = true, /** Which piece of the [Face.sheet], so that plates under each other differ. */ part: Int = 0) {
        val w = r.width().toInt(); val h = r.height().toInt(); if (w < 4 || h < 4) return
        val n = if (f.sheet == null) 0 else part.mod(PARTS); val key = "$f/$w/$h/$scale/$shadow/$n"
        val b = cache[key] ?: (make(c, f, w, h, scale, shadow, n) ?: return).also { cache.put(key, it) }
        bp.colorFilter = if (light == 1f) null else (light * 255).toInt().let { android.graphics.LightingColorFilter(android.graphics.Color.rgb(it, it, it), 0) }
        cv.drawBitmap(b, r.left - M, r.top - M, bp)
    }

    private fun make(c: Context, f: Face, w: Int, h: Int, scale: Float, shadow: Boolean, part: Int): Bitmap? {
        val s = U.raw(c, f.file) ?: return null; val o = Bitmap.createBitmap(w + 2 * M, h + 2 * M, Bitmap.Config.ARGB_8888); val cv = Canvas(o); val m = M.toFloat()
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (shadow) { p.color = 0xB0000000.toInt(); p.maskFilter = BlurMaskFilter(U.px(6).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL); cv.drawRoundRect(m + 1, m + U.px(7), m + w + 1, m + h + U.px(7), U.px(8), U.px(8), p); p.maskFilter = null; p.color = -0x1000000 }
        f.sheet?.let { sheet(cv, U.raw(c, it) ?: return null, RectF(m + U.px(3), m + U.px(3), m + w - U.px(3), m + h - U.px(3)), part) }
        val k = U.ipx(f.corner * scale).coerceAtMost(minOf(w, h) / 2); val q = f.corner
        val sx = intArrayOf(0, q, s.width - q, s.width); val sy = intArrayOf(0, q, s.height - q, s.height); val dx = intArrayOf(0, k, w - k, w); val dy = intArrayOf(0, k, h - k, h)
        for (i in 0..2) for (j in 0..2) cv.drawBitmap(s, Rect(sx[i], sy[j], sx[i + 1], sy[j + 1]), Rect(M + dx[i], M + dy[j], M + dx[i + 1], M + dy[j + 1]), p)
        val inset = U.px(27).coerceAtMost(h * 0.3f)
        if (f.calm != 0) { p.color = f.calm; p.maskFilter = BlurMaskFilter((inset * 0.5f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL); cv.drawRect(m + inset, m + inset, m + w - inset, m + h - inset, p) }
        return o
    }

    private const val PARTS = 5
    /** Piece [part] of the sheet [s] over [r], as large as it was painted; only a larger place gets it larger. A soft light from above, dark along the edge. */
    private fun sheet(cv: Canvas, s: Bitmap, r: RectF, part: Int) {
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); val z = maxOf(U.u, r.width() / s.width, r.height() / s.height); val w = r.width() / z; val h = r.height() / z
        val x = (s.width - w) * floatArrayOf(0.1f, 0.8f, 0.35f, 1f, 0.6f)[part]; val y = (s.height - h) * floatArrayOf(0.62f, 0.2f, 0.95f, 0.45f, 0.78f)[part]; val round = U.px(8)
        cv.save(); cv.clipPath(android.graphics.Path().apply { addRoundRect(r, round, round, android.graphics.Path.Direction.CW) })
        cv.drawBitmap(s, Rect(x.toInt(), y.toInt(), (x + w).toInt(), (y + h).toInt()), r, p)
        p.shader = android.graphics.LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0x1CFFF0DC, 0x06FFF0DC, 0x40000000), floatArrayOf(0f, 0.4f, 1f), android.graphics.Shader.TileMode.CLAMP); cv.drawRect(r, p); p.shader = null
        val e = minOf(U.px(16), r.height() * 0.2f); p.style = Paint.Style.STROKE; p.strokeWidth = e; p.color = 0x90000000.toInt(); p.maskFilter = BlurMaskFilter((e * 0.6f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL); cv.drawRoundRect(r, round, round, p); cv.restore()
    }
    /** A dark slot cut into the metal: under choices and numbers. */
    fun slot(cv: Canvas, r: RectF) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val q = U.px(10)
        p.color = 0x26FFFFFF; cv.drawRoundRect(r.left, r.top + U.px(2), r.right, r.bottom + U.px(2), q, q, p); p.color = 0xFF0D0C0D.toInt(); cv.drawRoundRect(r, q, q, p)
        cv.save(); cv.clipPath(android.graphics.Path().apply { addRoundRect(r, q, q, android.graphics.Path.Direction.CW) })
        p.shader = android.graphics.LinearGradient(0f, r.top, 0f, r.top + U.px(16), 0xD0000000.toInt(), 0, android.graphics.Shader.TileMode.CLAMP); cv.drawRect(r, p); p.shader = null; cv.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0xB0000000.toInt(); cv.drawRoundRect(r, q, q, p)
    }

    /** Words on painted metal: cut in, with a dark edge below. */
    const val CREAM = 0xFFFAE8C0.toInt(); const val SOFT = 0xFFE2D2B2.toInt(); const val DARK = 0xFF140A02.toInt(); const val AMBER = 0xFFFFC460.toInt()
}

/** A big iron plate with a round picture, a name and one plain line: one answer to the question of a page. */
class Choose(context: Context, private val medal: String?, private val title: String, private val line: String, private val chosen: Boolean = false, private val size: Int = 226, private val letters: Int = 54, private val small: Int = 33) : View(context) {
    private var down = false; private var text: StaticLayout? = null; private var at = -1; private val part = made++
    private companion object { var made = 0 }
    /** Room kept free at the right (keys that lie on the plate). */
    var margin = 26
    /** In place of the medal. */
    var pic: android.graphics.Bitmap? = null
    /** Lit from inside: this one fits you. */
    var glow = false
    init { isClickable = true; isFocusable = true }
    override fun onTouchEvent(e: MotionEvent): Boolean { if (isClickable) when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { down = true; invalidate() }; MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { down = false; invalidate() } }; return super.onTouchEvent(e) }
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); cv.save(); if (down) cv.translate(0f, U.px(4))
        Painted.draw(cv, context, Painted.Face.IRON, RectF(0f, 0f, w, h), if (down) 0.78f else 1f, scale = if (h < U.px(200)) 0.8f else 1f, part = part)
        if (glow) cv.drawRoundRect(U.px(4), U.px(4), w - U.px(4), h - U.px(4), U.px(10), U.px(10), Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.RadialGradient(U.px(92), h / 2, w * 0.7f, 0x70FFB84A, 0x00FFB84A, android.graphics.Shader.TileMode.CLAMP) })
        // The one chosen last time: a lit rim.
        if (chosen) cv.drawRoundRect(U.px(5), U.px(5), w - U.px(5), h - U.px(5), U.px(10), U.px(10), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(5); color = 0xFFD9A24A.toInt() })
        var x = U.px(26); (pic ?: medal?.let { m -> U.raw(context, m) }).let { it?.let { b -> val s = U.px(size); x = U.px(18); cv.drawBitmap(b, null, RectF(x, (h - s) / 2, x + s, (h + s) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); x += s + U.px(20) } }
        val room = w - x - U.px(margin); val t = U.fit(context, title.uppercase(), U.px(letters), room)
        if (at != width) { at = width; val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textSize = U.px(small); color = Painted.SOFT; setShadowLayer(U.px(2), 0f, U.px(2), 0xC0000000.toInt()) }
            text = if (line.isEmpty()) null else StaticLayout.Builder.obtain(line, 0, line.length, p, room.toInt().coerceAtLeast(1)).setLineSpacing(U.px(3), 1f).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build() }
        val th = text?.height ?: 0; val gap = if (th > 0) U.px(if (h < U.px(200)) 4 else 14) else 0f; val top = (h - t * 1.05f - gap - th) / 2
        U.display(cv, context, title.uppercase(), x, top + t * 0.52f, t, Painted.CREAM, Paint.Align.LEFT)
        text?.let { cv.translate(x, top + t * 1.05f + gap); it.draw(cv) }
        cv.restore()
    }
}

/** A painted place behind a page with its torches burning. */
class Scene(context: Context, name: String, light: Float = 0.62f) : android.widget.FrameLayout(context) {
    init { addView(Backdrop(context, name, light), LayoutParams(-1, -1)); addView(io.github.excusemi.dungeonchess.fx.fire.Torches(context, name, if (name == "bg_library") DIM else light, centred = true), LayoutParams(-1, -1)) }
    /** The pages of the library are full of words that pass over its torches. */
    private companion object { const val DIM = 0.2f }
}

/** The picture itself, darker so that words stand out. Without its flames, so never by itself: [Scene]. */
private class Backdrop(context: Context, private val name: String, private val light: Float = 0.62f) : View(context) {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    init { val k = (light * 255).toInt(); p.colorFilter = android.graphics.LightingColorFilter(android.graphics.Color.rgb(k, k, k), 0) }
    override fun onDraw(cv: Canvas) { val b = U.raw(context, name) ?: return; val k = maxOf(width / b.width.toFloat(), height / b.height.toFloat()); val w = b.width * k; val h = b.height * k; cv.drawBitmap(b, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), p) }
}
