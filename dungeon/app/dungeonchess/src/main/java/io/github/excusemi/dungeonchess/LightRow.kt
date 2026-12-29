package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.Enamel
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.Slider
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText
import kotlin.math.roundToInt

/** The lights of the board, 1 to [Bright.STEPS], on one row, [w] mockup px wide and [HIGH] high, or [NAMED] with its [name] over the slider. Stored at once; [now] passes every step on to the board. */
class LightRow(context: Context, w: Int, name: String? = null, now: (Float) -> Unit) : FrameLayout(context) {
    init {
        val sp = AppPrefs.of(context); val from = Bright.step(sp.getFloat(Bright.KEY, Bright.DEFAULT)); val last = Bright.STEPS - 1; val top = if (name == null) 0 else NAMED - HIGH
        val shown = Engraved(context, "$from", 40f, U.LIT, Paint.Align.RIGHT)
        val slider = Slider(context, (from - 1f) / last, last) { v ->
            val n = 1 + (v * last).roundToInt(); shown.text = "$n"; shown.invalidate(); sp.edit().putFloat(Bright.KEY, Bright.light(n)).apply(); now(Bright.light(n))
        }.apply { contentDescription = "bright_slider" }
        at(LitSquares(context), 0, 98, top); at(slider, 102, w - 102 - 90 - 110, top); at(shown, w - 200, 88, top)
        if (name != null) addView(kitText(context, U.px(30), U.BONE, true).apply { text = name; gravity = Gravity.CENTER_VERTICAL }, LayoutParams(U.ipx(w - 110), U.ipx(40)).apply { leftMargin = U.ipx(110) })
    }
    private fun at(v: View, x: Int, w: Int, top: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(HIGH)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(top) })

    companion object { const val HIGH = 90; const val NAMED = 122 }
}

/** A corner of the board with lit squares. */
private class LitSquares(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun onDraw(c: Canvas) {
        val s = U.px(24); val x0 = U.px(42) - s * 1.5f; val y0 = height / 2f - s * 1.5f
        // Darker than a real one: the lights are what counts.
        Enamel.board(c, x0, y0, s, 3, U.px(3), intArrayOf(0xFF6E6350.toInt(), 0xFF5C5242.toInt()), intArrayOf(0xFF332F2B.toInt(), 0xFF282522.toInt()))
        for ((i, col) in listOf(1 to 0xFFFFF4DC.toInt(), 4 to 0xFFFFF4DC.toInt(), 6 to Meaning.GOOD.screen)) {
            val r = U.px(5); val x = x0 + i % 3 * s + r; val y = y0 + i / 3 * s + r; val z = s - 2 * r
            for ((w, a) in listOf(6f to 0x30, 4.5f to 0x48)) { p.color = (col and 0xFFFFFF) or (a shl 24); p.strokeWidth = U.px(w); c.drawRoundRect(x, y, x + z, y + z, U.px(2), U.px(2), p) }
            p.color = col; p.strokeWidth = U.px(2.6f); c.drawRoundRect(x, y, x + z, y + z, U.px(2), U.px(2), p)
        }
    }
}
