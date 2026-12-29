package io.github.excusemi.dungeonchess.fx.ui21

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** The name on the start screen, 720 x 280, from a picture of twice that size; made by art/src/look_title_app.py. */
class LogoLetters(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    override fun onDraw(c: Canvas) { U.raw(context, "logo_letters")?.let { b -> if (!b.hasMipMap()) b.setHasMipMap(true); c.drawBitmap(b, null, RectF(0f, 0f, width.toFloat(), width.toFloat() * b.height / b.width), p) } }
}

/** Small wide-set letters, as the line under the name: [t] as wide as [wide] mockup pixels where that is not too wide a gap. */
class Spaced(context: Context, private val t: String, size: Float, private val ink: Int, private val wide: Float) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.cinzel(context, 700); textSize = U.px(size); color = ink; setShadowLayer(U.px(5), 0f, U.px(2), 0xE6000000.toInt()) }
    init { contentDescription = t; val gaps = (t.length - 1).coerceAtLeast(1); val bare = p.measureText(t); p.letterSpacing = ((U.px(wide) - bare) / gaps / p.textSize).coerceIn(0f, 0.3f) }
    override fun onDraw(c: Canvas) { val w = p.measureText(t) - p.letterSpacing * p.textSize; c.drawText(t, (width - w) / 2, height / 2f - (p.ascent() + p.descent()) / 2, p) }
}
