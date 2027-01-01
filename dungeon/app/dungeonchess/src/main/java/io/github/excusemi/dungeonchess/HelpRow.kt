package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.ChoiceRow
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.Slider
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/**
 * The slider "Help", 680 mockup px wide and [high] high: seven steps ([Helping]), with two players also for whom ([names]).
 * A small stone over the bar marks the [advice]; the line below says what the step is and leads to [which] cards begin upgraded.
 */
class HelpRow(context: Context, private val rules: Rules, private val clock: Boolean, private val names: List<String>?, start: Edge, private val advice: Edge?, private val nothing: String,
              private val which: (() -> Unit)? = null, /** The plain cards are in his number already ([Known.bare]): only what comes on top is told. */ private val cardsIn: Boolean = false, private val change: (Edge) -> Unit) : FrameLayout(context) {
    var now = start; private set
    private val top = if (names == null) 6 else 92
    val high = top + BAR + LINE + 8
    private val line = FrameLayout(context); private val mark = Mark(context)
    private val slider = Slider(context, start.step / Helping.MOST.toFloat(), Helping.MOST) { v -> set(now.copy(step = Math.round(v * Helping.MOST))) }

    init {
        background = PanelDrawable(); contentDescription = "help_row"
        val title = kitText(context, U.px(32), U.BONE, true).apply { text = context.getString(R.string.slider_row); gravity = Gravity.CENTER_VERTICAL }
        if (names == null) at(title, 24, top, 110, BAR) else {
            at(title, 24, 6, 130, 84)
            at(ChoiceRow(context, names, start.player - 1, 30f, listOf("help_for_1", "help_for_2")) { i -> set(now.copy(player = i + 1)) }, 160, 6, 506, 84)
        }
        val x = if (names == null) 126 else 14; val w = if (names == null) 540 else 652
        // For whoever cannot see the bar: every step by its name, under the slider so that a finger still drags it.
        for (s in Helping.NONE..Helping.MOST) at(View(context).apply { contentDescription = "help_$s"; isClickable = true; setOnClickListener { slider.value = s / Helping.MOST.toFloat(); slider.invalidate(); set(now.copy(step = s)) } }, x + at(w, s) - 44, top, 88, BAR)
        at(slider.apply { contentDescription = "help_slider" }, x, top, w, BAR); at(mark, x, top, w, BAR); at(line, 14, top + BAR, 652, LINE); say()
    }
    private fun at(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    private fun at(w: Int, step: Int) = (w * (118 + 650f * step / Helping.MOST) / 876).toInt()

    private fun set(e: Edge) { if (e == now) return; now = e; say(); change(e) }
    private fun say() {
        line.removeAllViews(); mark.invalidate(); val said = said(context, rules, now, clock, nothing, advice, cardsIn); slider.stateDescription(said)
        val v = if (which != null && rules.helpCount(now.step, clock).let { it > 0 && it < rules.upgradable(clock).size }) Key(context, Key.Kind.SLATE, said, labelSize = 30f).apply { leftAligned = true; rightIcon = "next"; contentDescription = "help_which"; setOnClickListener { which.invoke() } }
            else kitText(context, U.px(30), U.BONE, true).apply { text = said; gravity = Gravity.CENTER; maxLines = 2; if (android.os.Build.VERSION.SDK_INT >= 23) breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED; contentDescription = "help_line" }
        line.addView(v, LayoutParams(-1, -1))
    }
    private fun View.stateDescription(s: String) { if (android.os.Build.VERSION.SDK_INT >= 30) stateDescription = s }

    /** Where the levels say it should stand. */
    private inner class Mark(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun onDraw(c: Canvas) {
            val a = advice ?: return; if (names != null && a.step != Helping.NONE && a.player != now.player) return
            val x = width * (118 + 650f * a.step / Helping.MOST) / 876; val s = U.px(26)
            U.raw(context, "slider_stone")?.let { c.drawBitmap(it, null, RectF(x - s / 2, 0f, x + s / 2, s), p) }
        }
    }

    companion object {
        const val BAR = 90; const val LINE = 84
        /** What step [step] gives, and what that is worth once it was measured. */
        fun said(c: Context, r: Rules, now: Edge, clock: Boolean, nothing: String, advice: Edge?, cardsIn: Boolean = false): String { val step = now.step
            if (step == Helping.MOST && advice?.tooFar == true && advice.player == now.player) return c.getString(R.string.slider_too_far)
            val s = when { step == Helping.NONE -> nothing; step == Helping.CARDS -> c.getString(R.string.slider_cards); step == Helping.MOST -> c.getString(R.string.slider_most); step >= Helping.ALL -> c.getString(R.string.slider_all); else -> c.getString(R.string.slider_some, r.helpCount(step, clock)) }
            return (if (r.helpWorth.isEmpty()) 0 else ((advice?.level ?: Rules.HELP_LEVEL).let { l -> r.helpWorth(step, l) - if (cardsIn) r.helpWorth(Helping.CARDS, l) else 0 }.coerceAtLeast(0) + 25) / 50 * 50).takeIf { it > 0 }?.let { c.getString(R.string.slider_worth, s, it) } ?: s
        }
    }
}
