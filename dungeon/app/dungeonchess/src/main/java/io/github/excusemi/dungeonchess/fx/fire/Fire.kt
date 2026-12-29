package io.github.excusemi.dungeonchess.fx.fire

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** The flames of art/src/fire.py: one looping sheet, drawn as light (additive). */
object Fire {
    private const val COLS = 7; private const val ROWS = 4; const val FRAMES = 28
    private val light = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val src = Rect(); private val dst = RectF()
    /** Reduced motion: the system's animations are off. */
    val calm get() = !ValueAnimator.areAnimatorsEnabled()

    /** Everything that moves by itself does so on this one beat, 22 times a second: views that each kept their own time drew 40 pictures a second between them. */
    const val EVERY = 45L
    fun wait(beats: Int = 1): Long { val e = EVERY * beats; return e - android.os.SystemClock.uptimeMillis() % e }

    /** One flame standing on ([cx], [bottom]); [frame] runs on, one loop per [FRAMES]. [lean] moves its tip sideways. */
    fun flame(cv: Canvas, c: Context, cx: Float, bottom: Float, w: Float, h: Float, frame: Float, alpha: Float = 1f, mirror: Boolean = false, lean: Float = 0f, sheet: Bitmap? = null) {
        val b = sheet ?: U.bmp(c, "fire_flames") ?: return; if (alpha <= 0.01f || h < 2f) return
        val i = ((frame.toInt() % FRAMES) + FRAMES) % FRAMES
        val fw = b.width / COLS; val fh = b.height / ROWS; src.set(i % COLS * fw, i / COLS * fh, i % COLS * fw + fw, i / COLS * fh + fh)
        light.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        val s = cv.save(); cv.translate(cx, bottom); if (lean != 0f) cv.skew(-lean / h, 0f); if (mirror) cv.scale(-1f, 1f)
        dst.set(-w / 2, -h, w / 2, 0f); cv.drawBitmap(b, src, dst, light); cv.restoreToCount(s)
    }

    /** Warm light on what is around the fire. */
    fun glow(cv: Canvas, c: Context, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Float, sheet: Bitmap? = null) {
        val b = sheet ?: U.bmp(c, "fire_glow") ?: return
        light.alpha = (255 * alpha).toInt().coerceIn(0, 255); dst.set(cx - rx, cy - ry, cx + rx, cy + ry); cv.drawBitmap(b, null, dst, light)
    }

    /** When each spot of a burning card goes, 0..1: from the bottom up, torn by noise. One map per size. */
    private val maps = HashMap<Long, FloatArray>()
    fun burnMap(w: Int, h: Int): FloatArray = maps.getOrPut(w.toLong() shl 32 or h.toLong()) {
        val rnd = Random(4); val g = FloatArray(64 * 64) { rnd.nextFloat() }
        fun n(x: Float, y: Float): Float {
            val xi = floor(x).toInt(); val yi = floor(y).toInt(); var fx = x - xi; var fy = y - yi; fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
            fun a(i: Int, j: Int) = g[(yi + j and 63) * 64 + (xi + i and 63)]
            return (a(0, 0) * (1 - fx) + a(1, 0) * fx) * (1 - fy) + (a(0, 1) * (1 - fx) + a(1, 1) * fx) * fy
        }
        val m = FloatArray(w * h); var lo = 9f; var hi = -9f
        for (y in 0 until h) for (x in 0 until w) {
            val u = x / w.toFloat(); val v = y / w.toFloat()
            val f = 0.50f * n(u * 4, v * 4) + 0.27f * n(u * 9 + 7, v * 9) + 0.15f * n(u * 20, v * 20 + 3) + 0.08f * n(u * 45, v * 45)
            // The edges of the card catch a little before its middle.
            val t = (1f - y / h.toFloat()) + 0.62f * (f - 0.5f) - 0.16f * (2 * u - 1) * (2 * u - 1); m[y * w + x] = t; if (t < lo) lo = t; if (t > hi) hi = t
        }
        for (i in m.indices) m[i] = (m[i] - lo) / (hi - lo)
        m
    }
}

/** A card that burns: the picture is worked out point by point, because the Evo's Android has no shaders of its own. */
class BurnCard(card: Bitmap) {
    val w = 150; val h = (w * card.height / card.width).coerceIn(40, 260)
    private val face = IntArray(w * h); private val px = IntArray(w * h); private val map = Fire.burnMap(w, h)
    val bitmap: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    init { Canvas(bitmap).drawBitmap(card, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)); bitmap.getPixels(face, 0, w, 0, 0, w, h) }

    /** [p] 0..1: how far it has burnt; [t] seconds, for the flicker of the edge. */
    fun update(p: Float, t: Float) {
        val front = -HEAT + p * (1f + HEAT + 0.02f); val flick = 0.88f + 0.12f * sin(t * 31f)
        for (i in face.indices) {
            val d = map[i] - front; val c = face[i]; val a = c ushr 24
            px[i] = when {
                a == 0 -> 0
                d >= HEAT -> c
                // Gone, with a last glowing thread.
                d < -0.012f -> 0
                d < 0.022f -> { val k = (d + 0.012f) / 0.034f; val e = (if (k < 0.55f) k / 0.55f else 1f); rgb((255 * flick), (120 + 120 * (1 - kotlin.math.abs(k - 0.5f) * 2)) * flick, 24 + 90 * (1 - kotlin.math.abs(k - 0.5f) * 2), (a * e)) }
                d < 0.045f -> { val k = (0.045f - d) / 0.023f; rgb(28 + 200 * k * k, 14 + 62 * k * k, 10f, a.toFloat()) }
                d < 0.13f -> { val k = (d - 0.045f) / 0.085f; mix(c, 0xFF1C0E0A.toInt(), 1f - k * k * 0.75f, a) }
                // Browned, and lit by the fire below.
                else -> { val k = 1f - (d - 0.13f) / (HEAT - 0.13f); warm(c, k, a) }
            }
        }
        bitmap.setPixels(px, 0, w, 0, 0, w, h)
    }
    private fun rgb(r: Float, g: Float, b: Float, a: Float) = (a.toInt().coerceIn(0, 255) shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
    private fun mix(c: Int, o: Int, k: Float, a: Int) = rgb(part(c, o, k, 16), part(c, o, k, 8), part(c, o, k, 0), a.toFloat())
    private fun part(c: Int, o: Int, k: Float, s: Int): Float = ((c shr s) and 255) * (1f - k) + ((o shr s) and 255) * k
    private fun warm(c: Int, k: Float, a: Int): Int { val f = 1f - 0.75f * k * k; return rgb((c shr 16 and 255) * f + 70 * k * (1 - k) * 2, (c shr 8 and 255) * f * (1 - 0.2f * k) + 26 * k * (1 - k) * 2, (c and 255) * f * (1 - 0.45f * k), a.toFloat()) }

    private class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val size: Float, val ash: Boolean, val turn: Float)
    private val bits = ArrayList<Bit>(); private val rnd = Random(9); private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private var fed = 0f
    /** Ash flakes and sparks that come off the edge and rise, in card widths. */
    fun step(dt: Float, p: Float) {
        fed += dt * 70f
        while (fed > 1f) { fed -= 1f
            if (p in 0.03f..0.97f) { val y = 0.5f - p + (rnd.nextFloat() - 0.5f) * 0.16f; val ash = rnd.nextFloat() < 0.45f
                bits += Bit((rnd.nextFloat() - 0.5f) * 0.9f, y * h / w, (rnd.nextFloat() - 0.5f) * 0.5f, -0.5f - rnd.nextFloat() * 1.1f, 0.5f + rnd.nextFloat() * 0.6f, if (ash) 0.010f + rnd.nextFloat() * rnd.nextFloat() * 0.034f else 0.008f + rnd.nextFloat() * 0.012f, ash, rnd.nextFloat() * 700 - 350) } }
        val i = bits.iterator(); while (i.hasNext()) { val b = i.next(); b.life -= dt; if (b.life <= 0f) { i.remove(); continue }; b.vx += sin(b.life * 9f + b.turn) * dt * 1.6f; b.x += b.vx * dt; b.y += b.vy * dt; if (b.ash) b.vy *= 1 - 0.8f * dt }
    }
    fun drawBits(cv: Canvas, cw: Float) {
        for (b in bits) { val k = b.life.coerceIn(0f, 1f); val x = b.x * cw; val y = b.y * cw; val s = b.size * cw
            if (b.ash) { val v = cv.save(); cv.translate(x, y); cv.rotate(b.turn * b.life); paint.color = if (b.life > 0.8f) 0xFFC2480E.toInt() else if (b.life > 0.62f) 0xFF5A2410.toInt() else 0xFF26201E.toInt(); paint.alpha = (230 * (k * 2.5f).coerceAtMost(1f)).toInt(); cv.scale(s, s * (0.35f + 0.65f * kotlin.math.abs(sin(b.life * 8f + b.turn)))); cv.drawPath(FLAKES[kotlin.math.abs(b.turn.toInt()) % FLAKES.size], paint); cv.restoreToCount(v) }
            else { paint.color = if (b.life > 0.6f) 0xFFFFE08A.toInt() else 0xFFFF8A28.toInt(); paint.alpha = (255 * (k * 2f).coerceAtMost(1f)).toInt(); cv.drawCircle(x, y, s, paint) } }
    }
    private companion object { const val HEAT = 0.34f
        /** Torn bits of paper, no two sides alike. */
        val FLAKES = List(5) { k -> val r = Random(k + 20); android.graphics.Path().apply { val n = 7; for (i in 0 until n) { val a = i * 6.283f / n + r.nextFloat() * 0.6f; val d = 0.45f + r.nextFloat() * 0.75f; val x = kotlin.math.cos(a) * d; val y = sin(a) * d; if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() } } }
}
