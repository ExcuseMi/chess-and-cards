package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.*
import android.widget.TextView
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.U

/** Who sits there and his level (two lines): old bronze, screwed flat on the table before him, so it leans back with the wood (owner 12-29: no floating words). */
class NamePlate(context: Context, /** Screwed on the edge of a frame, seen from the front, name and level in one line. */ private val flat: Boolean = false) : TextView(context) {
    private val lay = Matrix(); private val r = RectF()
    private val dark = Paint(Paint.ANTI_ALIAS_FLAG); private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var metal: Bitmap? = null
    private val bp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val m = U.px(6); val lean = if (flat) 0f else w * 0.045f; r.set(m, m, w - m, h - U.px(9))
        lay.setPolyToPoly(floatArrayOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom), 0,
            floatArrayOf(r.left + lean, r.top, r.right - lean, r.top, r.right, r.bottom, r.left, r.bottom), 0, 4)
        metal = null
    }

    override fun onDraw(c: Canvas) {
        if (width == 0 || height == 0) return
        val b = metal ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { paint(Canvas(it)); metal = it }
        c.drawBitmap(b, 0f, 0f, bp)
        val l = text.split('\n')
        if (flat) { line(c, l[0].uppercase(resources.configuration.locales[0]), l.getOrNull(1).orEmpty()); return }
        c.save(); c.concat(lay); val x = r.centerX()
        cut(c, l[0].uppercase(resources.configuration.locales[0]), x, r.top + r.height() * 0.50f, U.cinzel(context), 30f)
        l.getOrNull(1)?.let { cut(c, it, x, r.top + r.height() * 0.84f, U.atk(context, true), 21f) }
        c.restore()
    }

    /** Cut into the metal: dark above, a thin light below. */
    private fun cut(c: Canvas, s: String, x: Float, y: Float, f: Typeface, size: Float) {
        ink.typeface = f; ink.textSize = U.px(size); val room = r.width() - U.px(if (r.width() < U.px(190)) 26 else 52); ink.measureText(s).let { if (it > room) ink.textSize *= room / it }
        ink.color = 0xC0100A05.toInt(); c.drawText(s, x, y - U.px(1.5f), ink); ink.color = Painted.CREAM; c.drawText(s, x, y, ink)
    }

    private fun line(c: Canvas, name: String, level: String) {
        val room = r.width() - U.px(48); val gap = U.px(14); var k = 1f; var a = 0f; var b = 0f
        fun measure() { ink.typeface = U.cinzel(context); ink.textSize = U.px(30) * k; a = ink.measureText(name); ink.typeface = U.atk(context, true); ink.textSize = U.px(21); b = if (level.isEmpty()) 0f else ink.measureText(level) + gap }
        measure(); if (a + b > room) { k = (room - b) / a; measure() }
        val x = r.centerX() - (a + b) / 2; val y = r.centerY() + U.px(9)
        cut(c, name, x + a / 2, y, U.cinzel(context), 30f * k); if (level.isNotEmpty()) cut(c, level, x + a + gap + (b - gap) / 2, y, U.atk(context, true), 21f)
    }

    private fun paint(c: Canvas) {
        // Its shadow, close: it lies on the wood.
        c.save(); c.concat(lay)
        dark.color = 0xD0000000.toInt(); dark.maskFilter = BlurMaskFilter(U.px(4), BlurMaskFilter.Blur.NORMAL); c.drawRoundRect(r.left - U.px(1), r.top + U.px(2), r.right + U.px(1), r.bottom + U.px(5), U.px(8), U.px(8), dark)
        // The side of the metal, seen from the front.
        dark.maskFilter = null; dark.color = 0xFF2A1B10.toInt(); c.drawRoundRect(r.left, r.top + U.px(4), r.right, r.bottom + U.px(3), U.px(7), U.px(7), dark)
        Painted.draw(c, context, Painted.Face.BRONZE, r, 0.50f, 0.5f, shadow = false)
        // The far side has less light.
        dark.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0x70000000, 0, Shader.TileMode.CLAMP); c.drawRoundRect(r, U.px(7), U.px(7), dark); dark.shader = null
        c.restore()
    }
}
