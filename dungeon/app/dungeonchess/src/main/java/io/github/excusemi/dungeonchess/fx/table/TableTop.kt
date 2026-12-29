package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import io.github.excusemi.dungeonchess.fx.ui21.U

/** The table top of a phone: the opponent sits behind its far edge, so that nothing on it lies on his legs or paws. The planks are those of the table for two. */
class TableTop(context: Context) : View(context) {
    private val wood by lazy { TableView.load(context, "table_two") }
    private val p = Paint(Paint.FILTER_BITMAP_FLAG); private val q = Paint(Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(); private val dst = RectF()
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val e = U.px(EDGE); val b = wood ?: return
        // Mirrored, so that a dark knot lies under the board. His shadow falls on the far part.
        src.set(70, 1160, 650, 1160 + (580 * (h - e) / w).toInt().coerceAtMost(b.height - 1160)); dst.set(0f, e, w, h)
        p.colorFilter = PorterDuffColorFilter(0xFFA49CA4.toInt(), PorterDuff.Mode.MULTIPLY); c.save(); c.scale(-1f, 1f, w / 2, 0f); c.drawBitmap(b, src, dst, p); c.restore()
        q.shader = LinearGradient(0f, e, 0f, e + U.px(90), 0xB0000000.toInt(), 0, Shader.TileMode.CLAMP); c.drawRect(0f, e, w, e + U.px(90), q)
        // The far edge: one plank across, lit from above.
        src.set(250, 700, 262, 1420); c.save(); c.translate(0f, e); c.rotate(-90f); dst.set(0f, 0f, e, w); p.colorFilter = null; c.drawBitmap(b, src, dst, p); c.restore()
        q.shader = LinearGradient(0f, 0f, 0f, e, intArrayOf(0x90E8C890.toInt(), 0x00000000, 0xC0000000.toInt()), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, e, q); q.shader = null
        q.color = 0xFF070505.toInt(); c.drawRect(0f, e, w, e + U.px(2), q); c.drawRect(0f, 0f, w, U.px(1.5f), q); q.color = -0x1000000
    }
    companion object { /** Mockup pixels. */ const val EDGE = 12f }
}
