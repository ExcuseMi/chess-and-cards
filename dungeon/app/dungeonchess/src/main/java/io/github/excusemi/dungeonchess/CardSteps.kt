package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.PorterDuff
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** What a card does (card_help_*): at most three short steps, each "icon|text" on its own line, and at most one line "no|" with what is not allowed or "note|". */
object CardSteps {
    class Step(val icon: String?, val text: String) { val small get() = icon == "no" || icon == "note" && this.last; internal var last = false }
    fun of(text: String): List<Step> = text.split('\n').filter { it.isNotBlank() }.map { l -> l.split('|', limit = 2).let { if (it.size == 2) Step(it[0], it[1]) else Step(null, l) } }.also { l -> if (l.size > 1) l.last().last = true }
    /** As one text, for a place without room for steps. */
    fun plain(text: String) = of(text).joinToString(" ") { it.text }
    /** What every card says in the same words: whether it is the move of this turn. */
    fun full(help: String, card: CardType, line: (Int) -> String) = (if (card.isMove) "flag|" + line(R.string.card_is_move) else "next|" + line(R.string.card_then_move)) + "\n" + help

    /** The pieces come from [PieceArt]. */
    val PIECES = mapOf("pawn" to 'P', "knight" to 'N', "bishop" to 'B', "rook" to 'R', "queen" to 'Q')
    fun icon(name: String): Int = when (name) {
        "die" -> R.drawable.ui21_die_rest; "gem" -> R.drawable.gem_full; "armour" -> R.drawable.status_armour; "shield" -> R.drawable.status_shield; "ice" -> R.drawable.status_frozen
        "life" -> R.drawable.status_nine_lives; "spikes" -> R.drawable.status_porcupine; "fire" -> R.drawable.status_burning; "light" -> R.drawable.ui21_ic_candle_lit; "door" -> R.drawable.ui21_ic_door
        "no" -> R.drawable.ui21_ic_close; "off" -> R.drawable.ui21_ic_minus; "check" -> R.drawable.ui21_ic_check; "swap" -> R.drawable.ui21_ic_swap; "undo" -> R.drawable.ui21_ic_undo; "next" -> R.drawable.ui21_ic_next
        "plus" -> R.drawable.ui21_ic_plus; "flag" -> R.drawable.ui21_ic_flag
        else -> throw IllegalArgumentException(name)
    }
    /** The sizes a page tries, the largest that fits first; the small line and the icon go with it. */
    val SIZES = intArrayOf(36, 34, 32, 30, 28, 26, 24)
    const val ICON = 1.35f; const val GAP = 16; const val BETWEEN = 12
    fun small(size: Int) = (size * 0.84f).toInt()

    /** The steps of [text] in [w] x [h] mockup pixels ([h] 0: as high as needed, at [size]). */
    fun view(c: Context, text: String, w: Int, h: Int, size: Int = 0, desc: String = "zoom_help"): LinearLayout {
        val steps = of(text); fun iconW(s: Int) = (s * ICON).toInt() + GAP
        fun high(s: Int): Float = steps.sumOf { st -> val p = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(c, true); textSize = U.px(if (st.small) small(s) else s) }
            val t = Dots.show(st.text); StaticLayout.Builder.obtain(t, 0, t.length, p, U.ipx(w - if (st.icon == null) 0 else iconW(s)).coerceAtLeast(1)).build().height.toDouble() }.toFloat() + U.px(BETWEEN * (steps.size - 1))
        val s = if (size > 0) size else SIZES.firstOrNull { high(it) <= U.px(h) } ?: SIZES.last()
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; contentDescription = desc + ": " + Dots.plain(plain(text))
            steps.forEachIndexed { i, st -> addView(row(c, st, s, iconW(s)), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = U.ipx(BETWEEN) }) }
        }
    }
    private fun row(c: Context, st: Step, s: Int, iconW: Int): View {
        val words = kitText(c, U.px(if (st.small) small(s) else s), if (st.small) 0xFFD9B98C.toInt() else U.BONE, true).apply { text = Dots.show(st.text); includeFontPadding = false; if (st.icon == null) gravity = Gravity.CENTER }
        if (st.icon == null) return words
        val side = U.ipx(if (st.small) (s * 0.95f).toInt() else (s * ICON).toInt())
        return LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(c).apply { PIECES[st.icon]?.let { setImageDrawable(PieceArt.drawable(c, it)) } ?: if (st.icon == "note") setImageDrawable(Stud) else setImageResource(icon(st.icon)); if (st.icon == "no") setColorFilter(Meaning.DANGER.screen, PorterDuff.Mode.SRC_IN) else if (st.icon in KIT) setColorFilter(U.LIT, PorterDuff.Mode.SRC_IN) }, LinearLayout.LayoutParams(side, side).apply { marginEnd = U.ipx(iconW) - side })
            addView(words, LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    private val KIT = setOf("check", "swap", "undo", "next", "plus", "off", "flag", "door")
    /** Before a remark: a small painted stud, no sign that means something of its own. */
    private object Stud : android.graphics.drawable.Drawable() {
        override fun draw(c: android.graphics.Canvas) { val b = bounds; io.github.excusemi.dungeonchess.fx.ui21.Enamel.sign(c, b.exactCenterX(), b.exactCenterY(), b.width() * 0.46f, 0xFF50555A.toInt()) }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
