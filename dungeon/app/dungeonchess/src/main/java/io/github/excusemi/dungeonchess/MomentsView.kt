package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.MoveLine
import io.github.excusemi.dungeonchess.fx.ui21.MoveLineView
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/**
 * The moments to remember on the end screen (MINI-BOARD.md): the position before the move on a small board, green what
 * was better, red what was played, and a key to the moment before and after it. The real board only on request.
 * [list] in the order of the game, starting at the biggest one; [board]: the small board in mockup pixels.
 */
@SuppressLint("ViewConstructor")
class MomentsView(context: Context, private val list: List<Mistake>, start: Int, private val black: Boolean, private val compact: Boolean, private val board: Int, private val say: Words, /** Opens the question at a moment ([SecondTry]); null: the answer is told at once. */ private val ask: Ask? = null) : FrameLayout(context) {
    interface Words {
        fun lesson(m: Mistake): String
        /** What it did, without the better move; null: not known. */
        fun harm(m: Mistake): String?
        /** What the other side does then. */
        fun then(m: Mistake): String?
        fun better(m: Mistake): String
        fun played(m: Mistake): String
        /** "Beter:" and "Jij:", before the moves in pictures. */
        fun leads(): Pair<String, String>
        fun title(n: Int, of: Int): String
        /** What the lights on the real board mean now, or null: they are off. */
        fun lights(short: Boolean): String?
        fun on(m: Mistake): Boolean
        fun toggle(m: Mistake)
    }
    interface Ask { fun open(m: Mistake): Boolean; fun go(m: Mistake) }
    /** What was better is still a question. */
    private val secret get() = ask?.open(shown) == true
    private var at = start
    val shown get() = list[at]
    private fun line(size: Int, color: Int, bold: Boolean) = kitText(context, U.px(size), color, bold).apply { gravity = Gravity.CENTER }
    private val title = Engraved(context, "", if (compact) 26f else 34f, Painted.CREAM)
    private val lesson = line(if (compact) 25 else 33, U.BONE, true)
    private fun move(lead: String, ink: Int, compact: Boolean) = MoveLineView(context, if (compact) 44f else 50f, lead, Painted.CREAM, if (compact) 24f else 31f, under = compact, sign = ink)
    private val better = move(say.leads().first, GREEN, compact); private val played = move(say.leads().second, RED, compact); private val then = move(context.getString(R.string.ask_then), Meaning.HIS_MOVE.screen, compact); private val lights = line(if (compact) 22 else 28, Painted.CREAM, true)
    private val small = BoardView(context).apply { contentDescription = "mini_board" }
    private fun key(t: Int, size: Float, desc: String, go: () -> Unit) = Key(context, Key.Kind.SLATE, context.getString(t), labelSize = size).apply { plain = true; contentDescription = desc; setOnClickListener { go() } }
    private val prev = key(R.string.end_prev, if (compact) 26f else 36f, "moment_prev") { go(-1) }
    private val next = key(R.string.end_next, if (compact) 26f else 36f, "moment_next") { go(1) }
    private val show = key(R.string.end_show, if (compact) 26f else 34f, "show_on_board") { if (secret) ask!!.go(shown) else say.toggle(shown) }

    /** The height that belongs to [board]. */
    init {
        background = PanelDrawable(); isClickable = true
        fun put(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
        if (compact) {
            put(small, 14, 22, board, board); val x = board + 24; val w = 680 - x - 18
            put(title, x, 14, w, 34); put(lesson, x, 48, w, 100); put(better, x, 148, w, 62); put(played, x, 210, w, 62); put(then, x, 210, w, 62); put(lights, x, 148, w, 124)
            // Too narrow for the words: arrows.
            for ((k, i) in listOf(prev to "step_back", next to "step_next")) { k.label = null; k.icon = i; k.iconSize = 40f }
            put(prev, x, 274, w / 2 - 4, 60); put(next, x + w / 2 + 4, 274, w / 2 - 4, 60); put(show, x, 338, w, 98)
        } else {
            put(title, 20, 16, 640, 44); put(lesson, 24, 60, 632, 88)
            // The strip with the numbers is at its left: the squares themselves in the middle.
            put(small, 340 - board / 2 - (board * 0.026f).toInt(), 152, board, board)
            val y = 152 + board + 4
            put(better, 16, y - 4, 648, 54); put(played, 16, y + 54, 648, 54); put(then, 16, y + 54, 648, 54); put(lights, 16, y, 648, 104)
            put(prev, 20, y + 110, 314, 84); put(next, 346, y + 110, 314, 84); put(show, 20, y + 204, 640, 80)
        }
        refresh()
    }

    private fun go(by: Int) { val on = say.on(shown); at = (at + by).coerceIn(list.indices); if (on) say.toggle(shown); refresh() }

    fun refresh() {
        val m = shown; val on = say.on(m); val told = if (on) say.lights(compact) else null
        title.text = say.title(at + 1, list.size); title.invalidate()
        val secret = secret; lesson.text = Dots.show(if (secret) say.harm(m) ?: context.getString(R.string.end_ask) else say.lesson(m)); better.set(MoveLine.of(m.better), say.better(m)); played.set(MoveLine.of(m.move), say.played(m))
        lights.text = told ?: ""; for (v in listOf(better, played)) v.visibility = if (told == null && !(secret && v === better)) View.VISIBLE else View.INVISIBLE; val reply = m.harm?.answer?.takeIf { secret && told == null }; then.visibility = if (reply == null) View.INVISIBLE else View.VISIBLE; reply?.let { then.set(MoveLine.of(it), say.then(m).orEmpty()) }
        played.translationY = if (reply != null) -U.px(if (compact) 62 else 58) else if (secret && !compact) -U.px(28) else 0f
        small.show(m.fenBefore, black, listOfNotNull(Triple(m.move.from, m.move.to, Meaning.DANGER.led), if (secret) reply?.let { Triple(it.from, it.to, Meaning.HIS_MOVE.led) } else Triple(m.better.from, m.better.to, Meaning.GOOD.led)), listOfNotNull(m.about?.takeIf { !secret }?.let { Mark(null, it, Meaning.DANGER.led) }))
        prev.visibility = if (list.size > 1) View.VISIBLE else View.INVISIBLE; next.visibility = prev.visibility
        prev.off = at == 0; next.off = at == list.size - 1
        show.label = context.getString(if (secret) R.string.ask_title else if (on) R.string.end_hide else R.string.end_show); show.held = on; show.invalidate()
    }

    companion object {
        val GREEN = Meaning.GOOD.screen; val RED = Meaning.DANGER.screen
        const val COMPACT = 408
        fun height(board: Int) = 152 + board + 4 + 204 + 80 + 20
        const val COMPACT_HEIGHT = 446
    }
}
