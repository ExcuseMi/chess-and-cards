package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.fx.fire.Fire
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pick a Card, and Upgrade with the cards of the hand (one to four): the cards turn over on the dark table, each with its words on an iron plate; a tap takes one. Under each other,
 * or in a [half] (two players) beside each other. The other two slide off the table before the chosen one goes to the hand.
 */
class PickView(context: Context, private val title: String, private val cards: List<Lies>, private val half: Boolean, /** Mockup pixels. */ private val high: Int, private val onPick: (Int) -> Unit) : View(context) {
    class Lies(val face: io.github.excusemi.dungeonchess.fx.hand.CardFaces.Face, val name: String, val text: CharSequence)

    private val t0 = SystemClock.uptimeMillis(); private var taken = -1; private var takenAt = 0L; private var done = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val top = if (half) 104f else 250f * high / 1920f
    private val rowH = if (half) 0f else (high - top - 60f) / cards.size
    private val cardW = if (half) 214f else minOf(290f, (rowH - 36f) / 1.5f)
    /** Fewer than three stand in the middle. */
    private val left = 11f + (3 - cards.size) * 118f
    /** Where card [i] lies and where its words stand, mockup pixels. */
    private fun card(i: Int): RectF = if (half) (left + i * 236f + (226f - cardW) / 2).let { x -> RectF(x, top, x + cardW, top + cardW * 1.5f) }
        else (top + i * rowH + (rowH - cardW * 1.5f) / 2).let { y -> RectF(28f, y, 28f + cardW, y + cardW * 1.5f) }
    private fun words(i: Int): RectF = card(i).let { c -> if (half) RectF(left + i * 236f, c.bottom + 14f, left + i * 236f + 226f, 686f) else RectF(c.right + 22f, c.centerY() - cardW * 0.5f, 700f, c.centerY() + cardW * 0.5f) }
    private fun px(r: RectF) = RectF(U.px(r.left), U.px(r.top), U.px(r.right), U.px(r.bottom))
    private fun shift() = (width - U.px(720)) / 2f
    /** Card [i] in this view. */
    fun place(i: Int) = px(card(i)).apply { offset(shift(), 0f) }
    /** For the QA driver: the middle of each card, in this view. */
    fun points() = cards.indices.map { place(it).let { r -> r.centerX() to r.centerY() } }

    init { isClickable = true; contentDescription = "pick: " + cards.joinToString { it.name } }

    /** The largest letters with which the words of every card stay on their plates. */
    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = U.BONE; typeface = U.atk(context, true) }
    private fun lines(i: Int) = cards[i].text.let { t -> StaticLayout.Builder.obtain(t, 0, t.length, ink, U.ipx((words(i).width() - PAD * 2).toInt())).setAlignment(if (half) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build() }
    private val texts: List<StaticLayout> by lazy {
        for (s in (if (half) 30 else 42) downTo 20 step 2) { ink.textSize = U.px(s); if (cards.indices.all { i -> val l = lines(i); l.height <= U.px(words(i).height() - PAD * 2) && (0 until l.lineCount).all { l.getLineWidth(it) <= l.width } }) break }
        cards.indices.map(::lines)
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val age = if (Fire.calm) 10_000L else now - t0; val out = if (taken < 0) 0f else ((now - takenAt) / OUT.toFloat()).coerceIn(0f, 1f).let { it * it }
        c.drawColor((((0xE6 * (age / 250f).coerceAtMost(1f)) * (1 - out * 0.5f)).toInt() shl 24) or 0x06040C)
        c.save(); c.translate(shift(), 0f)
        // What to do stands on parchment, as everywhere.
        val tw = U.px(if (half) 520 else 620); val th = U.px(if (half) 76 else 104); val ty = if (half) U.px(14) else U.px(top) - th - U.px(34)
        val r = RectF(U.px(360) - tw / 2, ty, U.px(360) + tw / 2, ty + th); U.plate(c, r, Painted.Face.PARCHMENT)
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Painted.DARK; typeface = U.atk(context, true); textAlign = Paint.Align.CENTER; textSize = U.px(if (half) 32 else 40) }
        while (t.measureText(title) > tw - U.px(56)) t.textSize *= 0.96f
        c.drawText(title, r.centerX(), r.centerY() - (t.ascent() + t.descent()) / 2, t)
        for (i in cards.indices) {
            val open = ((age - 150 - STEP * i) / TURN.toFloat()).coerceIn(0f, 1f); if (open <= 0f) continue
            val a = px(card(i)); val w = px(words(i)); val away = if (taken >= 0 && i != taken) out else 0f
            c.save(); if (half) c.translate(0f, -away * U.px(720)) else c.translate(away * U.px(740), 0f)
            // Turned over: from its edge to its face.
            val flat = sin(open * Math.PI.toFloat() / 2).coerceAtLeast(0.03f); val up = if (i == taken) 1f + 0.05f * out else 1f
            val d = RectF(a.centerX() - a.width() / 2 * flat * up, a.centerY() - a.height() / 2 * up, a.centerX() + a.width() / 2 * flat * up, a.centerY() + a.height() / 2 * up)
            if (open >= 1f && taken < 0 || i == taken) Fire.glow(c, context, a.centerX(), a.centerY(), a.width() * 1.3f, a.height() * 1.04f, 0.30f + 0.06f * cos(now / 420f + i))
            U.shadow(c, d, U.px(16)); cards[i].face.draw(c, d, p)
            val seen = if (i == taken) 1f - out else ((open - 0.6f) / 0.4f).coerceIn(0f, 1f)
            if (seen > 0f) { c.saveLayerAlpha(null, (255 * seen).toInt()); U.shadow(c, w, U.px(8)); U.plate(c, w); val l = texts[i]; c.translate(w.left + U.px(PAD), w.centerY() - l.height / 2f); l.draw(c); c.restore() }
            c.restore()
        }
        c.restore()
        if (taken >= 0 && now - takenAt >= OUT && !done) { done = true; post { onPick(taken) } }
        if (!Fire.calm || taken >= 0 && !done) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // Not by the tap that played the card.
        if (e.actionMasked != MotionEvent.ACTION_UP || taken >= 0 || SystemClock.uptimeMillis() - t0 < 150 + STEP * cards.size + TURN) return true
        val i = cards.indices.firstOrNull { k -> px(card(k)).apply { union(px(words(k))); offset(shift(), 0f) }.contains(e.x, e.y) } ?: return true
        taken = i; takenAt = SystemClock.uptimeMillis(); invalidate(); return true
    }

    private companion object { const val PAD = 22f; const val STEP = 190L; const val TURN = 260L; const val OUT = 380L }
}
