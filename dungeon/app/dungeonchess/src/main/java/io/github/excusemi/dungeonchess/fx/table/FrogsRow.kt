package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.Dots
import io.github.excusemi.dungeonchess.Meaning
import io.github.excusemi.dungeonchess.R
import io.github.excusemi.dungeonchess.fx.fire.Fire
import io.github.excusemi.dungeonchess.fx.ui21.MoveLine
import io.github.excusemi.dungeonchess.fx.ui21.MoveLineView
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/**
 * Three Choices: three dart frogs hop in, each to the sign of its move and in its colour (dungeon/LEARN-WHY.md). Each sign has the edge in the colour of its move on the board
 * ([Colors.door]); with one of them in the hand or touched the others are darker. After the move the sign of the best one turns green, its frog croaks, and they hop off ([answer]).
 */
class FrogsRow(context: Context, /** On a phone only the signs: there is no room for who sits on them. */ private val signsOnly: Boolean = false) : LinearLayout(context) {
    /** Upgraded: this frog, the worst, hops away before she chooses, and its sign goes with it. */
    var away: Int? = null; set(v) { if (v == field) return; field = v ?: return; val s = signs[v].parent as View; s.isClickable = false; signs[v].animate().alpha(0f).setStartDelay(if (Fire.calm) 0 else AWAY_MS.toLong()).setDuration(500).start() }
    var onPick: (Int?) -> Unit = {}
    /** The answer was tapped away. */
    var onSeen: () -> Unit = {}
    private var picked: Int? = null; private var now: Int? = -1; private var best: Int? = null
    private val born = SystemClock.uptimeMillis(); private var told = 0L
    private val frogs = if (signsOnly) emptyList() else List(3) { Frog(it) }; private val signs = List(3) { Sign() }
    private val said = kitText(context, U.px(30), U.BONE, true).apply { gravity = Gravity.CENTER; maxLines = 3; contentDescription = "frog_answer"; background = PanelDrawable(); setPadding(U.ipx(18), U.ipx(8), U.ipx(18), U.ipx(14)); visibility = INVISIBLE }
    init {
        orientation = VERTICAL; contentDescription = "frogs"; clipChildren = false; clipToPadding = false
        addView(LinearLayout(context).apply { clipChildren = false
            for (i in 0..2) addView(LinearLayout(context).apply { orientation = VERTICAL; contentDescription = "frog_$i"; clipChildren = false
                if (!signsOnly) addView(frogs[i], LayoutParams(-1, U.ipx(HIGH)))
                addView(signs[i], LayoutParams(-1, U.ipx(if (signsOnly) LOW else LINE)).apply { marginStart = U.ipx(5); marginEnd = U.ipx(5); topMargin = if (signsOnly) 0 else -U.ipx(FEET) })
                // It sits on the table behind the sign.
                if (!signsOnly) frogs[i].translationZ = 1f; signs[i].stateListAnimator = null
                setOnClickListener { if (best != null) onSeen() else { picked = if (picked == i) null else i; onPick(picked) } } }, LayoutParams(0, -2, 1f)) }, LayoutParams(-1, -2))
        addView(said, LayoutParams(-1, -2).apply { topMargin = U.ipx(6); marginStart = U.ipx(5); marginEnd = U.ipx(5) })
        setOnClickListener { if (best != null) onSeen() }
    }

    /** [moves] as pictures, [text] as they are said. */
    fun set(moves: List<MoveLine.Row>, text: List<String>, turn: Int?, pick: Int?) {
        picked = pick; for (i in 0..2) signs[i].line.set(moves[i], text[i])
        // The answer keeps its green: the table is set again all the time.
        if (best == null && turn != now) { now = turn; frogs.forEach { it.invalidate() }; signs.forEachIndexed { i, s -> s.lit = if (turn == null || i == turn) Meaning.screen(io.github.excusemi.dungeonchess.Colors.door(i)) else 0 } }
    }
    /** [best]: whose move was the best one. [text]: that, and why. */
    fun answer(text: String, best: Int) {
        if (this.best != best) { this.best = best; now = -1; told = SystemClock.uptimeMillis(); frogs.forEach { it.invalidate() }
            signs.forEachIndexed { i, s -> s.lit = if (i == best) Meaning.GOOD.screen else 0; s.alpha = if (i == best) 1f else if (i == away) 0f else 0.45f }; contentDescription = "frogs_answer best=$best" }
        if (said.tag != text) { said.tag = text; said.text = Dots.show(text); said.visibility = VISIBLE }
    }

    /** The plate with the move, with an edge of light. */
    private inner class Sign : android.widget.FrameLayout(context) {
        val line = MoveLineView(context, 76f)
        var lit = 0; set(v) { if (v != field) { field = v; invalidate() } }
        init { background = PanelDrawable(); addView(line, LayoutParams(-1, -1).apply { setMargins(U.ipx(10), U.ipx(8), U.ipx(10), U.ipx(14)) }) }
        private var metal: Bitmap? = null; private var metalOf = 0
        /** Its own metal rim and corners in the colour [lit], with their scratches and shine: nothing laid over it (owner, 12-29). */
        private fun rim(): Bitmap? { if (width == 0 || height == 0) return null
            metal?.takeIf { metalOf == lit && it.width == width && it.height == height }?.let { return it }
            val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); U.plate(Canvas(b), RectF(0f, 0f, width.toFloat(), height.toFloat()), io.github.excusemi.dungeonchess.fx.ui21.Painted.Face.IRON)
            val px = IntArray(width * height); b.getPixels(px, 0, width, 0, 0, width, height); val thick = U.px(7.5f); val corner = U.px(34)
            for (y in 0 until height) for (x in 0 until width) { val p = px[y * width + x]; val r = Color.red(p); val g = Color.green(p); val u = Color.blue(p)
                val dx = minOf(x, width - 1 - x).toFloat(); val dy = minOf(y, height - 1 - y).toFloat(); val rim = ((thick - minOf(dx, dy)) / U.px(2) + .5f).coerceIn(0f, 1f)
                // The corner pieces are warm metal, the plate is grey iron.
                val bronze = if (dx + dy < corner) maxOf((r - u - 7) / 12f, (corner * .5f - dx - dy) / U.px(4)).coerceIn(0f, 1f) else 0f
                val k = (0.30f * r + 0.59f * g + 0.11f * u) / 255f; val v = 0.34f + 1.5f * k; val white = ((k - 0.45f) * 0.8f).coerceIn(0f, 0.5f)
                fun c(of: Int) = ((of * v).coerceAtMost(255f) * (1 - white) + 255 * white).toInt()
                px[y * width + x] = Color.argb((Color.alpha(p) * maxOf(rim, bronze)).toInt(), c(Color.red(lit)), c(Color.green(lit)), c(Color.blue(lit))) }
            b.setPixels(px, 0, width, 0, 0, width, height); metal = b; metalOf = lit; return b }
        override fun dispatchDraw(c: Canvas) { if (lit != 0) rim()?.let { c.drawBitmap(it, 0f, 0f, null) }; super.dispatchDraw(c) }
    }

    private inner class Frog(private val n: Int) : View(context) {
        private val art: Bitmap = BitmapFactory.decodeResource(resources, ART[n], BitmapFactory.Options().apply { inScaled = false }).let { b -> val k = U.px(1f) * STAND[n].size
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { setScale(if (STAND[n].turned) -k else k, k) }, true) }
        /** The middle of its feet in [art]: that stands on the middle of the sign, not the middle of beak and tail. */
        private val footX = art.width * STAND[n].let { if (it.turned) 1 - it.x else it.x }; private val footY = art.height * STAND[n].y
        private val pad = U.ipx(26); private var glow = 0f
        /** What it throws on the table: soft under the belly, dark right under the toes. Made once. */
        private val shade: Bitmap = Bitmap.createBitmap(art.width + 2 * pad, art.height + 2 * pad, Bitmap.Config.ARGB_8888).also { b -> val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val w = art.width.toFloat(); val h = art.height.toFloat(); c.translate(pad.toFloat(), pad.toFloat())
            p.color = 0xD0000000.toInt(); p.maskFilter = BlurMaskFilter(U.px(13), BlurMaskFilter.Blur.NORMAL); c.drawOval(w * .10f, h * .72f, w * .95f, h * .95f, p)
            val a = art.extractAlpha(); for ((r, d) in listOf(7f to 7f, 2.5f to 3f)) { p.color = 0xE0000000.toInt(); p.maskFilter = BlurMaskFilter(U.px(r), BlurMaskFilter.Blur.NORMAL); c.drawBitmap(a, U.px(d) * .7f, U.px(d), p) }
            // Only the lower part lies on the table; it begins softly.
            c.drawPaint(Paint().apply { shader = android.graphics.LinearGradient(0f, h * .55f, 0f, h * .82f, 0, 0xFF000000.toInt(), android.graphics.Shader.TileMode.CLAMP); xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_IN) }) }
        private val lit = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val dim = Paint(lit).apply { colorFilter = PorterDuffColorFilter(0xFF909090.toInt(), PorterDuff.Mode.MULTIPLY) }; private val soft = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun onDraw(c: Canvas) {
            val t = SystemClock.uptimeMillis(); val calm = Fire.calm; val good = best == n; var more = false
            // One after the other with a hop from the side; away the same way, the best one last.
            val down = if (calm) 1f else ((t - born - n * 170f) / LAND_MS).coerceIn(0f, 1f)
            val leave = if (n == away) (if (calm) 1f else ((t - born - AWAY_MS) / FLY_MS).coerceIn(0f, 1f)) else if (best == null) 0f else ((t - told - (if (good) STAY_MS else 250f + n * 120f)) / FLY_MS).coerceIn(0f, 1f).let { if (calm) (if (it > 0f) 1f else 0f) else it }
            if (down < 1f || (best != null || n == away) && leave < 1f) more = true
            val on = if (now == n || now == null || good) 1f else 0f; glow = if (calm) on else glow + (on - glow).coerceIn(-0.08f, 0.08f); if (glow != on) more = true
            if (leave < 1f && down > 0f) {
                val side = if (n == 0) -1f else 1f; val pi = Math.PI.toFloat(); val far = (1 - down) + leave
                val up = kotlin.math.sin(pi * down) + kotlin.math.sin(pi * leave)
                // Down on its toes: a short dip. It croaks: it swells a little, twice.
                val dip = if (calm) 0f else ((t - born - n * 170f - LAND_MS) / 220f).let { a -> if (a in 0f..1f) { more = true; kotlin.math.sin(pi * a) } else 0f }
                val croak = if (good && !calm) (t - told).let { a -> if (a < 600) kotlin.math.abs(kotlin.math.sin(a / 600f * 2 * pi)) else 0f } else 0f
                val x = width / 2f - footX + side * far * U.px(330); val y = height - U.px(FEET - EDGE) - footY - up * U.px(130)
                // The shadow stays on the table while it is in the air.
                soft.alpha = (minOf(1f, down * 4f, (1 - leave) * 4f) * (1 - up * .6f) * 255).toInt(); c.drawBitmap(shade, x - pad, height - U.px(FEET - EDGE) - footY - pad, soft)
                c.save(); c.translate(x, y); c.rotate(side * (leave - (1 - down)) * 12f, footX, footY); c.scale(1f + dip * 0.05f + croak * 0.05f - up * 0.04f, 1f - dip * 0.09f + croak * 0.02f + up * 0.06f, footX, footY)
                val see = (minOf(1f, down * 4f, (1 - leave) * 4f) * 255).toInt()
                (if (glow > 0.5f) lit else dim).let { it.alpha = see; c.drawBitmap(art, 0f, 0f, it) }
                c.restore()
            }
            if (more) postInvalidateOnAnimation()
        }
    }

    companion object {
        private val ART = intArrayOf(R.drawable.frog_1, R.drawable.frog_2, R.drawable.frog_3)
        /** A frog in its picture (art/src/frogs.py): the middle of its front feet and the lowest toe as a part of width and height, its size, mirrored. */
        class Stand(val x: Float, val y: Float, val size: Float, val turned: Boolean = false)
        val STAND = listOf(Stand(179f / 350, 436f / 440, 0.49f), Stand(180f / 338, 436f / 440, 0.49f), Stand(176f / 352, 436f / 440, 0.49f))
        /** It sits on the table: the toes end just above the sign. */
        private const val EDGE = -2
        /** Mockup pixels: a frog, how far its feet stand over the edge of its sign, and the sign. */
        const val HIGH = 226; const val FEET = 10; const val LINE = 98; const val LOW = 84
        private const val LAND_MS = 620f; private const val FLY_MS = 800f; private const val STAY_MS = 2600f; /** All three have landed and were seen. */ private const val AWAY_MS = 1700f
    }
}
