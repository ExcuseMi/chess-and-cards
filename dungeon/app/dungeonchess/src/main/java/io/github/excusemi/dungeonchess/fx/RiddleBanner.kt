package io.github.excusemi.dungeonchess.fx

import io.github.excusemi.dungeonchess.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.random.Random

/** Rhyme categories, each a string-array of couplets in res/values(-nl)/strings.xml. */
enum class Rhyme(val res: Int) {
    CRIT(R.array.rhyme_crit), FUMBLE(R.array.rhyme_fumble), CHECK(R.array.rhyme_check),
    QUEEN(R.array.rhyme_queen), WON(R.array.rhyme_won)
}

/** Special moves: a sound event and a short banner that says what happened. */
enum class SpecialMove(val sfx: Sfx, val text: Int) {
    EN_PASSANT(Sfx.EN_PASSANT, R.string.move_en_passant),
    CASTLE_SHORT(Sfx.CASTLE_SHORT, R.string.move_castle_short), CASTLE_LONG(Sfx.CASTLE_LONG, R.string.move_castle_long),
    PROMOTION(Sfx.PROMOTION_QUEEN, R.string.move_promotion), UNDERPROMOTION(Sfx.UNDERPROMOTION, R.string.move_underpromotion),
    STALEMATE(Sfx.STALEMATE, R.string.move_stalemate), SMOTHERED_MATE(Sfx.SMOTHERED_MATE, R.string.move_smothered_mate),
    MATE_WITH_PAWN(Sfx.MATE_WITH_PAWN, R.string.move_mate_with_pawn), DRAW_REPETITION(Sfx.DRAW_REPETITION, R.string.move_draw_repetition);
}

/** The game says what happened. */
private fun words(a: Announce) = when (a) {
    Announce.FIRST_BLOOD -> R.string.ann_first_blood
    Announce.STREAK_2 -> R.string.ann_streak_2; Announce.STREAK_3 -> R.string.ann_streak_3
    Announce.STREAK_4 -> R.string.ann_streak_4
    Announce.STREAK_5PLUS -> R.string.ann_streak_5
    Announce.COMEBACK -> R.string.ann_comeback
    Announce.DOMINATION -> R.string.ann_domination
    Announce.EVAL_BIG_DROP -> R.string.ann_eval_drop
    Announce.EVAL_BIG_RISE -> R.string.ann_eval_rise
    Announce.GOOD_TRADE -> R.string.ann_good_trade; Announce.GOOD_SACRIFICE -> R.string.ann_good_sacrifice
}

/**
 * What just happened, on a sheet of parchment for a moment: a rhyme, a special move or a mistake. Overlay view: touches pass through.
 * API: show(Rhyme.CRIT) picks a line (never the same twice in a row), show(text), show(SpecialMove) and show(Announce) with their sound.
 */
class RiddleBanner(context: Context) : View(context) {
    private var age = -1f
    private var layout: StaticLayout? = null
    private var said = ""; private var big = false
    private val last = HashMap<Rhyme, Int>()
    private val rnd = Random(System.nanoTime())
    private val loop = FrameLoop(this) { dt -> age += dt; age in 0f..HOLD + OUT }

    /** There is something on it now. */
    val up get() = age in 0f..HOLD + OUT
    init { isClickable = false; isFocusable = false }

    fun show(kind: Rhyme) {
        val all = resources.getStringArray(kind.res)
        var i = rnd.nextInt(all.size)
        if (i == last[kind]) i = (i + 1) % all.size
        last[kind] = i
        show(all[i])
    }
    fun show(move: SpecialMove) { put(context.getString(move.text), true); SoundEngine.playVaried(move.sfx) }
    fun show(a: Announce) { put(context.getString(textOf(a)), true); Sfx.of(a.event)?.let { SoundEngine.play(it) } }
    fun show(s: String) = put(s, false)
    val busy get() = age in 0f..HOLD + OUT
    /** Something else that stands in this place goes. */
    var starts: () -> Unit = {}
    /** As soon as nothing else stands here. */
    fun after(s: String) { val left = if (age < 0) 0f else HOLD + OUT - age; if (left > 0) postDelayed({ after(s) }, (left * 1000).toLong() + 150) else put(s, false) }

    private fun put(s: String, big: Boolean) {
        starts(); said = s; this.big = big; layout = null; age = 0f; contentDescription = s
        SoundEngine.play(Sfx.FX_WHOOSH, 0.35f)
        loop.start()
    }

    /** As large as fits in one line (a rhyme: as its lines are written), else smaller and on as few lines as the place has. */
    private fun lines(): StaticLayout = layout ?: run {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = if (big) U.cinzel(context, 800) else U.atk(context, true); color = Painted.DARK }
        val room = width - 2 * (side + U.px(if (narrow) 8 else 20)); val rows = said.split("\n")
        p.textSize = U.px(if (big) 52 else 34); val widest = rows.maxOf { p.measureText(it) }
        if (widest > room) p.textSize = maxOf(p.textSize * room / widest, U.px(if (big) 36 else 27))
        // A narrow place: no word is broken in two.
        val word = said.split(' ', '\n').maxOf { p.measureText(it) }; if (word > room) p.textSize *= room / word * 0.98f
        fun made(w: Float = minOf(room, rows.maxOf { p.measureText(it) } + 1f)): StaticLayout {
            return StaticLayout.Builder.obtain(said, 0, said.length, p, w.toInt().coerceAtLeast(1)).setAlignment(Layout.Alignment.ALIGN_CENTER).build() }
        var l = made(); while (l.height + U.px(40) > height && p.textSize > U.px(26)) { p.textSize -= U.px(1); l = made() }
        // Lines of about the same length, no last word on its own.
        if (narrow) while (l.width - U.px(6) >= word) { val b = made(l.width - U.px(6)); if (b.lineCount > l.lineCount) break; l = b }
        l.also { layout = it }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layout = null }
    override fun onDraw(c: Canvas) {
        if (age < 0 || age > HOLD + OUT || said.isEmpty() || width == 0) return
        val l = lines(); val w = l.width + 2 * side; val h = l.height + U.px(40)
        val a = Ease.clamp(age / 0.2f) * (1 - Ease.clamp((age - HOLD) / OUT)); val z = 0.9f + 0.1f * Ease.outCubic(Ease.clamp(age / 0.25f))
        val s = c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * a).toInt())
        c.translate(width / 2f, height / 2f); c.scale(z, z)
        Painted.draw(c, context, Painted.Face.PARCHMENT, RectF(-w / 2, -h / 2, w / 2, h / 2))
        c.translate(-l.width / 2f, -l.height / 2f - U.px(2)); l.draw(c)
        c.restoreToCount(s)
    }

    private val narrow get() = width < U.px(400)
    private val side get() = U.px(if (narrow) 20 else SIDE)
    companion object {
        private const val HOLD = 3.2f; private const val OUT = 0.5f; private const val SIDE = 34
        fun textOf(a: Announce) = words(a)
    }
}
