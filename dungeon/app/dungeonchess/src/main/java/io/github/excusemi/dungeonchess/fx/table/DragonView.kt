package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.fx.fire.Fire
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Fire Dragon at a hand (V062 "The other side's cards"): the table goes dark, a breath of fire flies to the row, its cards rise and
 * grow. [at] >= 0: a light jumps from card to card and stops on that one. Else all glow and the player picks: a tap brings a
 * card forward, a second tap is the choice. With [back] they come from under her paw as backs into the middle: all turn over
 * to choose from, or only the one the light stops on; [leave]: the others slide back.
 */
class DragonView(context: Context, private val cards: List<Bitmap>, /** Where they lie, in this view; empty: in the middle. */ private val from: List<RectF>,
                 private val title: String, private val again: String, private val at: Int, private val back: Bitmap? = null, private val onPick: (Int) -> Unit) : View(context) {
    private val t0 = android.os.SystemClock.uptimeMillis()
    private val dst = RectF(); private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val places = cards.map { RectF() }
    private val home = RectF()
    private var picked = -1; private var pickedAt = 0L
    private var done = false; private var lastJump = -1
    private var leftAt = 0L; private var chosen = -1
    private val middle = back != null || from.isEmpty()
    /** Card [i] was taken: the others go back where they came from. */
    fun leave(i: Int) { chosen = i; leftAt = android.os.SystemClock.uptimeMillis(); invalidate() }
    /** Where card [i] is, in this view. */
    fun place(i: Int) = RectF(places[i])
    /** How far card [i] is turned: 0 its back, 1 its face. */
    private fun turned(i: Int, age: Long): Float {
        if (back == null) return 1f
        val from = if (at < 0) RISE + 60L * i else if (i == at) jumps.last().first + 120 else return 0f
        return if (Fire.calm) (if (age >= from) 1f else 0f) else ((age - from) / TURN.toFloat()).coerceIn(0f, 1f)
    }
    /** When the light is on which card: slower and slower. */
    private val jumps: List<Pair<Long, Int>> = if (at < 0) emptyList() else ArrayList<Pair<Long, Int>>().also { l ->
        val n = cards.size; val total = if (n == 1) 1 else n * (if (n > 2) 2 else 4) + at + 1; var t = RISE + 100L
        for (k in 0 until total) { l += t to k % n; val q = k / total.toFloat(); t += (90 + 330 * q * q).toLong() }
    }
    init { isClickable = true; contentDescription = "dragon" }

    /** For the QA driver: the middle of each card, in this view. */
    fun points() = places.map { it.centerX() to it.centerY() }

    override fun onDraw(c: Canvas) {
        val now = android.os.SystemClock.uptimeMillis(); val age = now - t0
        val rise = ((age - 350) / (RISE - 350f)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        // Taken: the dark and the card fade while the hand burns it or gives it away.
        val left = if (leftAt > 0L) 1f - ((now - leftAt) / 300f).coerceIn(0f, 1f) else 1f
        c.drawColor(((0xC8 * (age / 300f).coerceAtMost(1f) * left).toInt() shl 24) or 0x060408)
        val n = cards.size; val w = U.px(BIG); val h = w * 1.5f; val gap = minOf(w * 1.06f, (width - w - U.px(16)) / (n - 1).coerceAtLeast(1))
        val row = from.takeIf { !middle }?.map { it.centerY() }?.average()?.toFloat() ?: (height / 2f)
        val cy = (row + U.px(if (row > height * 0.75f) -110 else 10)).coerceIn(h / 2 + U.px(10), height - h / 2 - U.px(10))
        val light = if (at < 0) -1 else jumps.lastOrNull { it.first <= age }?.second ?: -1
        val turn = jumps.indexOfLast { it.first <= age }
        if (turn != lastJump) { lastJump = turn; if (turn >= 0) SoundEngine.tick(if (turn == jumps.lastIndex) 9 else 2, 0.5f) }
        val stopped = at >= 0 && turn == jumps.lastIndex
        for (i in cards.indices) if (i != picked) {
            val x1 = width / 2f + (i - (n - 1) / 2f) * gap; val f = from.getOrNull(i)
            val x0 = f?.centerX() ?: x1; val y0 = f?.centerY() ?: cy; val w0 = f?.width() ?: (w * 0.8f)
            val on = i == light; val k = if (on) 1.07f else 1f; val ww = (w0 + (w - w0) * rise) * k; val hh = ww * 1.5f; val x = x0 + (x1 - x0) * rise; val y = y0 + (cy - y0) * rise - sin(rise * PI.toFloat()) * U.px(30)
            val gone = if (leftAt > 0L && i != chosen && back != null) ((now - leftAt) / 380f).coerceIn(0f, 1f).let { it * it } else 0f
            places[i].set(x - ww / 2, y - hh / 2, x + ww / 2, y + hh / 2)
            if (gone > 0f) { val gw = ww + (w0 - ww) * gone; val gx = x + (x0 - x) * gone; val gy = y + (y0 - y) * gone; dst.set(gx - gw / 2, gy - gw * 0.75f, gx + gw / 2, gy + gw * 0.75f); if (gone < 1f) c.drawBitmap(back!!, null, dst, p); continue }
            val glow = if (at >= 0) (if (on) 1f else 0f) else (0.75f + 0.25f * sin(now / 260f + i)) * rise * (if (picked >= 0) 0.3f else 1f)
            if (glow * left > 0f) Fire.glow(c, context, x, y, ww * 1.35f, hh * 1.05f, glow * left)
            p.alpha = if (i == chosen) (255 * left).toInt() else if (picked >= 0) 110 else if (stopped && !on) 120 else 255
            val turn1 = turned(i, age); val flat = kotlin.math.abs(kotlin.math.cos(turn1 * PI.toFloat())).coerceAtLeast(0.02f)
            dst.set(x - ww / 2 * flat, y - hh / 2, x + ww / 2 * flat, y + hh / 2); c.drawBitmap(if (turn1 < 0.5f && back != null) back else cards[i], null, dst, p); p.alpha = 255
        }
        // The breath of the dragon: from the middle of the table to the row, along the cards.
        if (age < 900) {
            val q = (age / 900f); val x = width * (0.1f + 0.8f * q); val y = cy + h * 0.55f + (1 - q) * U.px(120) * (if (row > height / 2f) -1 else 1); val a = sin(q * PI.toFloat())
            Fire.glow(c, context, x, y, U.px(260), U.px(170), 0.8f * a)
            for (k in 0..3) Fire.flame(c, context, x - k * U.px(46), y + U.px(20 + 10 * k), U.px(150 - 18 * k), U.px(210 - 30 * k), now / 38f + k * 7f, a, k % 2 == 1, -U.px(60))
        }
        if (picked >= 0) {
            val q = ((now - pickedAt) / 260f).coerceAtMost(1f).let { 1 - (1 - it) * (1 - it) }; val ww = w + (U.px(330) - w) * q; val hh = ww * 1.5f; val s = places[picked]
            val sx = width / 2f + (picked - (n - 1) / 2f) * gap; val ty = (cy + U.px(100)).coerceAtMost(height - U.px(330) * 0.75f - U.px(20)); val x = sx + (width / 2f - sx) * q; val y = cy + (ty - cy) * q
            s.set(x - ww / 2, y - hh / 2, x + ww / 2, y + hh / 2); if (left > 0f) Fire.glow(c, context, x, y, ww * 0.9f, hh * 0.75f, 0.9f * left); p.alpha = (255 * left).toInt(); c.drawBitmap(cards[picked], null, s, p); p.alpha = 255
        }
        if (at < 0 && rise >= 1f && leftAt == 0L) {
            val text = if (picked >= 0) again else title
            U.display(c, context, text, width / 2f, (cy - h / 2 - U.px(if (middle) 100 else 150)).coerceAtLeast(U.px(60)), U.fit(context, text, U.px(52), width - U.px(60)), U.LIT)
        }
        if (stopped && !done && age > jumps.last().first + if (back == null) 650 else 120 + TURN + 900) { done = true; post { onPick(at) } }
        if (!done || at < 0 || leftAt > 0L) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (at >= 0 || e.actionMasked != MotionEvent.ACTION_UP || android.os.SystemClock.uptimeMillis() - t0 < RISE + (if (back != null) TURN + 60 * cards.size else 0)) return true
        // The second tap: on the large card, or on the place it came from (a finger does not move between two taps).
        if (picked >= 0 && (places[picked].contains(e.x, e.y) || home.contains(e.x, e.y))) { if (android.os.SystemClock.uptimeMillis() - pickedAt < 350) return true; if (!done) { done = true; onPick(picked) }; return true }
        val i = places.indices.lastOrNull { it != picked && places[it].contains(e.x, e.y) } ?: -1
        if (i >= 0) home.set(places[i]); picked = i; pickedAt = android.os.SystemClock.uptimeMillis(); if (i >= 0) SoundEngine.playVaried(Sfx.CARD_HOVER)
        invalidate(); return true
    }

    private companion object { const val BIG = 160f; const val RISE = 900L; const val TURN = 380L }
}
