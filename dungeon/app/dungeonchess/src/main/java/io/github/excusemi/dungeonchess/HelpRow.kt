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
        line.removeAllViews(); mark.invalidate(); val (what, worth) = said(context, rules, now, clock, nothing, advice, names?.get(now.player - 1), cardsIn); slider.stateDescription(listOfNotNull(what, worth).joinToString(" "))
        val pick = which != null && rules.helpCount(now.step, clock).let { it > 0 && it < rules.upgradable(clock).size }
        val words = android.text.SpannableStringBuilder(what).apply { if (worth != null) { append("\n" + worth); setSpan(android.text.style.ForegroundColorSpan(U.DIM), what.length, length, 0) } }
        line.addView(kitText(context, U.px(30), U.BONE, true).apply { text = words; gravity = if (pick) Gravity.CENTER_VERTICAL else Gravity.CENTER; maxLines = 4; contentDescription = "help_line"
            if (android.os.Build.VERSION.SDK_INT >= 23) breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED
            setAutoSizeTextTypeUniformWithConfiguration(U.ipx(24), U.ipx(30), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }, LayoutParams(if (pick) U.ipx(652 - PICK - 22) else -1, -1).apply { if (pick) leftMargin = U.ipx(10) })
        if (pick) line.addView(Key(context, Key.Kind.SLATE, context.getString(R.string.slider_pick), labelSize = 30f).apply { leftAligned = true; plain = true; rightIcon = "next"; contentDescription = "help_which"; setOnClickListener { which?.invoke() } }, LayoutParams(U.ipx(PICK), U.ipx(92), Gravity.END or Gravity.CENTER_VERTICAL))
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
        const val BAR = 90; const val LINE = 122; private const val PICK = 206
        /** In words: what happens at this step, for [name] or the player himself; and what that is worth, once it was measured, and whether it makes the game even. */
        fun said(c: Context, r: Rules, now: Edge, clock: Boolean, nothing: String, advice: Edge?, name: String? = null, cardsIn: Boolean = false): Pair<String, String?> { val step = now.step
            fun of(you: Int, his: Int) = if (name == null) c.getString(you) else c.getString(his, name)
            val what = when { step == Helping.NONE -> return nothing to null; step == Helping.CARDS -> of(R.string.slider_cards, R.string.slider_cards_of); step == Helping.MOST -> of(R.string.slider_most, R.string.slider_most_of); step >= Helping.ALL -> of(R.string.slider_all, R.string.slider_all_of)
                else -> r.helpCount(step, clock).let { n -> if (name == null) c.getString(R.string.slider_some, n) else c.getString(R.string.slider_some_of, name, n) } }
            val his = advice?.takeIf { it.player == now.player }
            if (step == Helping.MOST && his?.tooFar == true) return what to c.getString(R.string.slider_too_far)
            val n = (if (r.helpWorth.isEmpty()) 0 else ((advice?.level ?: Rules.HELP_LEVEL).let { l -> r.helpWorth(step, l) - if (cardsIn) r.helpWorth(Helping.CARDS, l) else 0 }.coerceAtLeast(0) + 25) / 50 * 50)
            return what to if (n == 0) null else c.getString(if (his?.step == step && !his.tooFar && !his.raised) R.string.slider_even else R.string.slider_worth, n)
        }
    }
}
