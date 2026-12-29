package io.github.excusemi.dungeonchess.fx.ui21

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader

/**
 * The style of the small signs and the charts (LOOK.md): clean enamel in calm colours, in a thin bronze ring, lit softly from above, with a small shadow.
 * Nothing worn or torn. A sign is drawn once for each size and kept.
 */
object Enamel {
    const val LINE = 0xFFDCB678.toInt(); const val CREAM = 0xFFF3E4C2.toInt(); private const val DARK = 0xFF14100C.toInt()
    private const val RING_LIGHT = 0xFFD9A468.toInt(); private const val RING_DARK = 0xFF6E4C2C.toInt()
    enum class Shape { ROUND, DIAMOND, CARD }
    enum class Cut { NONE, CHECK, CROSS, EQUAL, DOTS }

    /** [c] with [part] of white (above zero) or of black (below zero) in it. */
    fun shade(c: Int, part: Float): Int { val to = if (part > 0) 255 else 0; val k = kotlin.math.abs(part); fun f(s: Int): Int { val v = (c shr s) and 255; return (v + (to - v) * k).toInt() shl s }; return 0xFF000000.toInt() or f(16) or f(8) or f(0) }

    private val made = HashMap<String, Bitmap>(); private val whole = Paint(Paint.FILTER_BITMAP_FLAG)
    /** A sign with its middle at ([x], [y]), [size] wide with its ring. */
    fun sign(c: Canvas, x: Float, y: Float, size: Float, color: Int, shape: Shape = Shape.ROUND, cut: Cut = Cut.NONE) {
        val b = made.getOrPut("$size $color $shape $cut") { make(size, color, shape, cut) }; c.drawBitmap(b, x - b.width / 2f, y - b.height / 2f, whole)
    }
    private fun outline(shape: Shape, r: Float) = Path().apply { when (shape) {
        Shape.ROUND -> addCircle(0f, 0f, r, Path.Direction.CW)
        Shape.DIAMOND -> { moveTo(0f, -r); lineTo(r * 0.94f, 0f); lineTo(0f, r); lineTo(-r * 0.94f, 0f); close() }
        Shape.CARD -> addRoundRect(-r * 0.66f, -r * 0.92f, r * 0.66f, r * 0.92f, r * 0.2f, r * 0.2f, Path.Direction.CW)
    } }
    private fun make(size: Float, color: Int, shape: Shape, cut: Cut): Bitmap {
        val room = size * 0.16f; val side = kotlin.math.ceil(size + 2 * room).toInt(); val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.translate(side / 2f, side / 2f)
        val r = size / 2; val p = Paint(Paint.ANTI_ALIAS_FLAG); val outer = outline(shape, r)
        // A small sign has a thinner ring, or nothing of the colour is left.
        val ring = if (size > U.px(50)) size * 0.058f else size * 0.09f; val inner = outline(shape, r - ring * (if (shape == Shape.DIAMOND) 1.4f else 1f))
        p.color = 0x99000000.toInt(); p.maskFilter = BlurMaskFilter((room * 0.5f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL); c.save(); c.translate(0f, room * 0.45f); c.drawPath(outer, p); c.restore(); p.maskFilter = null; p.color = DARK
        p.shader = LinearGradient(0f, -r, 0f, r, RING_LIGHT, RING_DARK, Shader.TileMode.CLAMP); c.drawPath(outer, p)
        val k = c.saveLayer(null, null); p.shader = LinearGradient(0f, -r, 0f, r, shade(color, 0.16f), shade(color, -0.18f), Shader.TileMode.CLAMP); c.drawPath(inner, p); p.shader = null
        // It lies a little deeper than the ring: a soft shadow along its upper edge.
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP); p.style = Paint.Style.STROKE; p.strokeWidth = size * 0.08f; p.shader = LinearGradient(0f, -r, 0f, r * 0.5f, 0x78000000, 0, Shader.TileMode.CLAMP); p.maskFilter = BlurMaskFilter((size * 0.035f).coerceAtLeast(0.6f), BlurMaskFilter.Blur.NORMAL)
        c.save(); c.translate(0f, size * 0.015f); c.drawPath(inner, p); c.restore(); p.maskFilter = null; p.shader = null; p.xfermode = null; c.restoreToCount(k)
        if (cut != Cut.NONE) {
            val s = r * 0.40f; val line = Path().apply { when (cut) {
                Cut.CHECK -> { moveTo(-s, s * 0.08f); lineTo(-s * 0.28f, s * 0.8f); lineTo(s * 1.06f, -s * 0.8f) }
                Cut.CROSS -> { moveTo(-s * 0.8f, -s * 0.8f); lineTo(s * 0.8f, s * 0.8f); moveTo(s * 0.8f, -s * 0.8f); lineTo(-s * 0.8f, s * 0.8f) }
                Cut.EQUAL -> { moveTo(-s, -s * 0.5f); lineTo(s, -s * 0.5f); moveTo(-s, s * 0.5f); lineTo(s, s * 0.5f) }
                else -> for (i in -1..1) { moveTo(i * s * 1.1f, 0f); lineTo(i * s * 1.1f + 0.1f, 0f) } } }
            // Light on dark enamel, dark on the light one of a draw.
            val pale = ((color shr 8) and 255) > 200; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            if (!pale) { p.strokeWidth = size * 0.145f; p.color = 0xFF5A3C22.toInt(); c.drawPath(line, p) }
            p.strokeWidth = size * 0.092f; p.color = if (pale) 0xFF5A3C22.toInt() else CREAM; c.drawPath(line, p)
        }
        return b
    }

    private const val RIM = 0xFF7A5632.toInt(); private val path = Path(); private val fills = HashMap<String, LinearGradient>(); private val sm = Matrix(); private val s = Paint(Paint.ANTI_ALIAS_FLAG)
    /** A soft light from above over [top] to [bottom], in these colours. */
    private fun lit(id: String, top: Float, bottom: Float, vararg cs: Int) = fills.getOrPut(id) { LinearGradient(0f, 0f, 0f, 1f, cs, null, Shader.TileMode.CLAMP) }.also { sm.setScale(1f, bottom - top); sm.postTranslate(0f, top); it.setLocalMatrix(sm) }
    private fun paint(style: Paint.Style, width: Float, color: Int, g: Shader? = null) = s.apply { this.style = style; strokeWidth = width; this.color = color; shader = g; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    /** [path] with a bronze rim [rim] wide and a small shadow; [g] fills it, or colours its line of [line] wide. */
    private fun raised(c: Canvas, rim: Float, g: Shader, line: Float = 0f) {
        val st = if (line > 0) Paint.Style.STROKE else Paint.Style.FILL_AND_STROKE; val w = line + 2 * rim
        for ((d, a) in listOf(1.9f to 0x38000000, 1.1f to 0x60000000)) { c.save(); c.translate(0f, rim * d); c.drawPath(path, paint(st, w, a)); c.restore() }
        c.drawPath(path, paint(st, w, RIM)); c.drawPath(path, paint(if (line > 0) st else Paint.Style.FILL, line, DARK, g)); s.shader = null
    }
    /** The arrow of a move, from [x] to the right, its middle at [y]. */
    fun arrow(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val t = h * 0.15f; val neck = x + w * 0.48f; path.rewind(); path.moveTo(x, y - t); path.lineTo(neck, y - t); path.lineTo(neck, y - h / 2); path.lineTo(x + w, y); path.lineTo(neck, y + h / 2); path.lineTo(neck, y + t); path.lineTo(x, y + t); path.close()
        raised(c, h * 0.07f, lit("arrow", y - h / 2, y + h / 2, 0xFFEFC27C.toInt(), 0xFFDCA659.toInt(), 0xFFB98240.toInt()))
    }
    val STEPS = setOf("step_back", "step_next", "step_play")
    /** Back, on and play: ivory in a thin bronze rim, [h] high around ([x], [y]). */
    fun step(c: Canvas, id: String, x: Float, y: Float, h: Float) {
        val r = h / 2; val ivory = lit("ivory", y - r, y + r, 0xFFF7EED8.toInt(), 0xFFEEE2C6.toInt(), 0xFFD6C5A0.toInt()); path.rewind()
        if (id == "step_play") { path.moveTo(x - r * 0.66f, y - r); path.lineTo(x + r * 0.94f, y); path.lineTo(x - r * 0.66f, y + r); path.close(); raised(c, h * 0.06f, ivory); return }
        val d = if (id == "step_back") -1 else 1; path.moveTo(x - d * r * 0.5f, y - r); path.lineTo(x + d * r * 0.5f, y); path.lineTo(x - d * r * 0.5f, y + r); raised(c, h * 0.06f, ivory, h * 0.2f)
    }
    /** A piece of a chessboard from ([x], [y]), [n] squares of [q] a side, bronze only around it. */
    fun board(c: Canvas, x: Float, y: Float, q: Float, n: Int, edge: Float, light: IntArray, dark: IntArray) {
        val all = q * n; box.set(x - edge, y - edge, x + all + edge, y + all + edge)
        for ((d, a) in listOf(1.6f to 0x40000000, 0.8f to 0x66000000)) { c.save(); c.translate(0f, edge * d); c.drawRoundRect(box, edge, edge, paint(Paint.Style.FILL, 0f, a)); c.restore() }
        c.drawRoundRect(box, edge, edge, paint(Paint.Style.FILL, 0f, DARK, lit("ring", box.top, box.bottom, RING_LIGHT, RING_DARK)))
        for ((k, two) in listOf(light, dark).withIndex()) { paint(Paint.Style.FILL, 0f, DARK, lit("board ${two[0]} ${two[1]}", y, y + all, two[0], two[1])); for (i in 0 until n * n) if ((i % n + i / n) % 2 == k) c.drawRect(x + i % n * q, y + i / n * q, x + (i % n + 1) * q, y + (i / n + 1) * q, s) }
        s.shader = null
    }
    val IVORY = intArrayOf(0xFFF3E8CE.toInt(), 0xFFDDCDA8.toInt()); val SLATE = intArrayOf(0xFF50555A.toInt(), 0xFF383B3F.toInt())
    /** A small lamp of [size] in a bronze ring; [color] null: it is out. */
    fun lamp(c: Canvas, x: Float, y: Float, size: Float, color: Int?) {
        val r = size / 2; if (color != null) c.drawCircle(x, y, r * 1.8f, paint(Paint.Style.FILL, 0f, DARK, android.graphics.RadialGradient(x, y, r * 1.8f, (color and 0xFFFFFF).let { intArrayOf(0x70000000 or it, 0x70000000 or it, it) }, floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)))
        c.drawCircle(x, y, r, paint(Paint.Style.FILL, 0f, DARK, lit("ring", y - r, y + r, RING_LIGHT, RING_DARK)))
        val on = color ?: 0xFF24282A.toInt(); c.drawCircle(x, y, r * 0.74f, paint(Paint.Style.FILL, 0f, DARK, lit("lamp $on", y - r, y + r, shade(on, if (color == null) -0.3f else 0.12f), shade(on, if (color == null) 0.1f else -0.14f)))); s.shader = null
    }

    private val bars = HashMap<Int, LinearGradient>(); private val m = Matrix(); private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val box = RectF()
    /** A straight bar of a chart: one calm colour with soft shading and a small shadow. */
    fun bar(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int) {
        val q = minOf(U.px(3), (b - t) / 2); p.shader = null
        for ((d, a) in listOf(U.px(3) to 0x38000000, U.px(1.5f) to 0x60000000)) { p.color = a; box.set(l, t + d, r, b + d); c.drawRoundRect(box, q, q, p) }
        val g = bars.getOrPut(color) { LinearGradient(0f, 0f, 0f, 1f, intArrayOf(shade(color, 0.12f), color, shade(color, -0.11f)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP) }
        m.setScale(1f, b - t); m.postTranslate(0f, t); g.setLocalMatrix(m); p.color = DARK; p.shader = g; box.set(l, t, r, b); c.drawRoundRect(box, q, q, p); p.shader = null
    }
    /** A thin even line with a soft shadow under it. */
    fun line(c: Canvas, path: Path, width: Float = U.px(3.4f), color: Int = LINE) {
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = width; p.color = 0x90000000.toInt(); c.save(); c.translate(0f, U.px(2)); c.drawPath(path, p); c.restore()
        p.color = color; c.drawPath(path, p); p.style = Paint.Style.FILL
    }
    fun point(c: Canvas, x: Float, y: Float, lit: Boolean = false) { val r = U.px(if (lit) 7.5f else 5f); p.shader = null; p.color = 0xFF262422.toInt(); c.drawCircle(x, y, r + U.px(2), p); p.color = if (lit) 0xFFFFF0D0.toInt() else LINE; c.drawCircle(x, y, r, p) }
    /** An even light on the plate behind what is chosen, soft at its edges. */
    fun light(c: Canvas, x: Float, half: Float, top: Float, bottom: Float) {
        val a = LinearGradient(x - half, 0f, x + half, 0f, intArrayOf(0x00FFE2B0, 0x2EFFE2B0, 0x00FFE2B0), null, Shader.TileMode.CLAMP); val f = LinearGradient(0f, top, 0f, bottom, intArrayOf(0x00FFFFFF, -1, -1, 0x00FFFFFF), floatArrayOf(0f, 0.18f, 0.85f, 1f), Shader.TileMode.CLAMP)
        p.color = -1; p.shader = android.graphics.ComposeShader(a, f, PorterDuff.Mode.DST_IN); c.drawRect(x - half, top, x + half, bottom, p); p.shader = null
    }
}
