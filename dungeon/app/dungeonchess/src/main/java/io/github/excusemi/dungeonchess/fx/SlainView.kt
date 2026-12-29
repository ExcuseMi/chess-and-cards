package io.github.excusemi.dungeonchess.fx

import io.github.excusemi.dungeonchess.R
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Chess pieces with their value, glyph and lift sound. */
enum class Piece(val value: Int, val glyph: String, val lift: Sfx) {
    PAWN(1, "\u265F\uFE0E", Sfx.LIFT_PAWN), KNIGHT(3, "\u265E\uFE0E", Sfx.LIFT_KNIGHT), BISHOP(3, "\u265D\uFE0E", Sfx.LIFT_BISHOP),
    ROOK(5, "\u265C\uFE0E", Sfx.LIFT_ROOK), QUEEN(9, "\u265B\uFE0E", Sfx.LIFT_QUEEN), KING(0, "\u265A\uFE0E", Sfx.LIFT_KING);

    /** Bigger piece, bigger show: 0..1. */
    val drama get() = when (this) { PAWN -> 0.15f; KNIGHT, BISHOP -> 0.45f; ROOK -> 0.65f; QUEEN, KING -> 1f }
}

object PieceArt {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }

    /** Draws [p] centred at (x, y) with height about [size]. */
    fun draw(c: Canvas, p: Piece, white: Boolean, x: Float, y: Float, size: Float, alpha: Int = 255) {
        fill.textSize = size; stroke.textSize = size
        stroke.strokeWidth = size * 0.05f
        val base = y + size * 0.36f
        stroke.color = if (white) 0xFF1A1410.toInt() else Palette.GOLD
        stroke.alpha = alpha
        c.drawText(p.glyph, x, base, stroke)
        fill.color = if (white) 0xFFEDE3CC.toInt() else 0xFF2A2235.toInt()
        fill.alpha = alpha
        c.drawText(p.glyph, x, base, fill)
    }
}

/**
 * The capture show on a strip of four dungeon squares: the attacker lifts, charges and strikes
 * (slash, flash, shake), the victim shatters into shards (pawns sink into the floor).
 * Bigger pieces get a bigger show; the queen gets slow motion, more debris and a rhyme.
 * API: slay(attacker, victim, attackerWhite), [onSlain], [banner], [shakeTarget].
 */
class SlainView(context: Context) : View(context) {
    var onSlain: ((victim: Piece, byWhite: Boolean) -> Unit)? = null
    var banner: RiddleBanner? = null
    var shakeTarget: View? = null

    private var attacker = Piece.KNIGHT
    private var victim = Piece.ROOK
    private var white = true
    private var time = -1f
    private var reported = false
    private val parts = Particles()
    private class Shard(val path: Path, var dx: Float, var dy: Float, var vx: Float, var vy: Float, var rot: Float, val vr: Float, val cx: Float, val cy: Float)
    private val shards = ArrayList<Shard>()
    private var victimBmp: Bitmap? = null
    private var flash = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val trail = ArrayDeque<Pair<Float, Float>>()
    private val loop = FrameLoop(this) { dt -> step(dt); time >= 0 || parts.alive }
    private val rnd = Random(System.nanoTime())

    private val sq get() = width / 5.2f
    private fun squareX(i: Int) = width / 2f + (i - 1.5f) * sq
    private val rowY get() = height * 0.55f
    private val totalTime get() = 2.2f
    val busy get() = time >= 0

    fun slay(attacker: Piece, victim: Piece, attackerWhite: Boolean) {
        if (busy) return
        this.attacker = attacker; this.victim = victim; this.white = attackerWhite
        time = 0f; reported = false; shards.clear(); trail.clear()
        victimBmp = null
        SoundEngine.play(attacker.lift)
        loop.start()
    }

    /** Slow motion around the hit, only for the queen. */
    private fun speedAt(t: Float) = if (victim == Piece.QUEEN && t in 0.55f..1.5f) 0.3f else 1f

    private fun step(dt: Float) {
        parts.step(dt)
        flash = max(0f, flash - dt * 3)
        if (time < 0) return
        val prev = time
        time += dt * speedAt(time)
        for (s in shards) {
            val k = dt * speedAt(time)
            s.vy += 1400f * k; s.vx *= 1 - 0.8f * k
            s.dx += s.vx * k; s.dy += s.vy * k; s.rot += s.vr * k
            val floor = sq * 0.55f
            if (s.dy + s.cy > floor) { s.dy = floor - s.cy; s.vy *= -0.35f; s.vx *= 0.6f }
        }
        if (prev < 0.65f && time >= 0.65f) impact()
        if (prev < 1.3f && time >= 1.3f) SoundEngine.play(Sfx.PLACE)
        if (prev < 1.45f && time >= 1.45f && !reported) { reported = true; onSlain?.invoke(victim, white) }
        if (time > totalTime) time = -1f
    }

    private fun impact() {
        val d = victim.drama
        flash = 0.5f + 0.5f * d
        SoundEngine.capture(attacker.name.lowercase(), victim.name.lowercase(), 0.6f + 0.4f * d)
        val vx = squareX(3); val vy = rowY
        Shake.shake(shakeTarget ?: this, sq * (0.04f + 0.18f * d), (250 + 400 * d).toLong())
        if (victim != Piece.PAWN) {
            makeShards(if (victim == Piece.QUEEN) 40 else 8 + victim.value * 3)
        }
        parts.burst(vx, vy, (20 + 80 * d).toInt(), sq * (3 + 6 * d), Palette.GOLD, 3f + 3 * d, 0.8f + 0.6f * d, gravity = 900f, streak = true)
        parts.burst(vx, vy + sq * 0.3f, (10 + 40 * d).toInt(), sq * 1.5f, 0xFF8A8290.toInt(), 6f + 6 * d, 1.2f + d, gravity = -40f, drag = 2.5f)
        if (victim == Piece.QUEEN) {
            parts.burst(vx, vy, 60, sq * 8, Palette.GOLD_PALE, 4f, 1.6f, gravity = 300f, streak = true)
            banner?.show(Rhyme.QUEEN)
        }
    }

    private fun makeShards(n: Int) {
        val s = sq
        val bmp = Bitmap.createBitmap(s.toInt(), s.toInt(), Bitmap.Config.ARGB_8888)
        PieceArt.draw(Canvas(bmp), victim, !white, s / 2, s / 2, s * 0.9f)
        victimBmp = bmp
        // Wedges from the hit point (a bit toward the attacker) out to a ring: together they make the whole piece.
        val hx = s * 0.4f; val hy = s * 0.45f
        val angles = (0 until n).map { (it + rnd.nextFloat() * 0.7f) / n * 2 * PI.toFloat() }.sorted()
        for (i in angles.indices) {
            val a0 = angles[i]; val a1 = if (i + 1 < angles.size) angles[i + 1] else angles[0] + 2 * PI.toFloat()
            val r0 = s * (0.8f + rnd.nextFloat() * 0.3f)
            val p = Path().apply {
                moveTo(hx, hy); lineTo(hx + cos(a0) * r0, hy + sin(a0) * r0)
                lineTo(hx + cos((a0 + a1) / 2) * r0 * 1.1f, hy + sin((a0 + a1) / 2) * r0 * 1.1f)
                lineTo(hx + cos(a1) * r0, hy + sin(a1) * r0); close()
            }
            val mid = (a0 + a1) / 2
            val sp = s * (2.5f + rnd.nextFloat() * 4f) * (0.6f + victim.drama)
            shards += Shard(p, 0f, 0f, cos(mid) * sp + s * 3f, sin(mid) * sp - s * 3f, 0f, (rnd.nextFloat() - 0.5f) * 900f,
                hx + cos(mid) * s * 0.3f - s / 2, hy + sin(mid) * s * 0.3f - s / 2)
        }
    }

    override fun onDraw(c: Canvas) {
        val s = sq
        // Dungeon floor strip.
        for (i in 0 until 4) {
            paint.color = if (i % 2 == 0) Palette.STONE_LIGHT else Palette.STONE
            c.drawRect(squareX(i) - s / 2, rowY - s / 2, squareX(i) + s / 2, rowY + s / 2, paint)
        }
        paint.style = Paint.Style.STROKE; paint.color = Color.argb(160, 232, 181, 74); paint.strokeWidth = 3f
        c.drawRect(squareX(0) - s / 2, rowY - s / 2, squareX(3) + s / 2, rowY + s / 2, paint)
        paint.style = Paint.Style.FILL

        val t = if (time < 0) 0f else time
        val idle = time < 0
        // Victim.
        val vx = squareX(3); val vy = rowY
        if (idle && reported) {
            // After the show the attacker stands on the victim's square.
        } else if (t < 0.65f || idle) {
            val tremble = if (t > 0.4f) sin(t * 90) * s * 0.02f else 0f
            PieceArt.draw(c, victim, !white, vx + tremble, vy, s * 0.9f)
        } else if (victim == Piece.PAWN) {
            val k = Ease.clamp((t - 0.65f) / 0.8f)
            c.save(); c.clipRect(vx - s / 2, vy - s, vx + s / 2, vy + s * 0.45f)
            PieceArt.draw(c, victim, !white, vx + sin(t * 40) * s * 0.03f * (1 - k), vy + Ease.inCubic(k) * s * 1.1f, s * 0.9f, (255 * (1 - k * 0.6f)).toInt())
            c.restore()
            if (rnd.nextFloat() < 0.5f && k < 0.9f) parts.add(Particles.P(vx + (rnd.nextFloat() - 0.5f) * s * 0.6f, vy + s * 0.4f, 0f, -s * (0.5f + rnd.nextFloat()), 0.6f, 0.6f, 4f + rnd.nextFloat() * 6, 0xFF6FA07A.toInt(), 0f, 0.5f, false))
        } else {
            val bmp = victimBmp
            if (bmp != null) {
                val fade = 1 - Ease.clamp((t - 1.3f) / 0.8f)
                paint.alpha = (255 * fade).toInt()
                for (sh in shards) {
                    c.save()
                    c.translate(vx - s / 2 + sh.dx, vy - s / 2 + sh.dy)
                    c.rotate(sh.rot, sh.cx + s / 2, sh.cy + s / 2)
                    c.clipPath(sh.path)
                    c.drawBitmap(bmp, 0f, 0f, paint)
                    c.restore()
                }
                paint.alpha = 255
            }
        }

        // Attacker.
        var ax = squareX(0); var ay = rowY; var scale = 1f
        if (idle && reported) { ax = vx } else if (!idle) {
            val lift = Ease.outCubic(Ease.clamp(t / 0.3f))
            ay -= lift * s * 0.3f; scale = 1 + 0.15f * lift
            if (t > 0.3f) ax -= Ease.outCubic(Ease.clamp((t - 0.3f) / 0.2f)) * s * 0.25f
            if (t > 0.5f) {
                val k = Ease.inCubic(Ease.clamp((t - 0.5f) / 0.15f))
                ax += k * (squareX(3) - s * 0.55f - squareX(0) + s * 0.25f)
            }
            if (t > 0.65f) ax = squareX(3) - s * 0.55f - sin(Ease.clamp((t - 0.65f) / 0.2f) * PI.toFloat()) * s * 0.2f
            if (t > 1.0f) {
                val k = Ease.inOut(Ease.clamp((t - 1.0f) / 0.3f))
                ax += k * s * 0.55f; ay = rowY - s * 0.3f * (1 - k) - sin(k * PI.toFloat()) * s * 0.25f; scale = 1 + 0.15f * (1 - k)
            }
            if (t in 0.5f..0.7f) { trail.addLast(ax to ay); while (trail.size > 8) trail.removeFirst() } else if (trail.isNotEmpty() && t > 0.75f) trail.removeFirst()
        }
        for ((i, p) in trail.withIndex()) PieceArt.draw(c, attacker, white, p.first, p.second, s * 0.9f * scale, 20 + i * 12)
        // Shadow under the attacker.
        paint.shader = RadialGradient(ax, rowY + s * 0.38f, s * 0.4f, intArrayOf(0x88000000.toInt(), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawOval(ax - s * 0.4f, rowY + s * 0.3f, ax + s * 0.4f, rowY + s * 0.46f, paint)
        paint.shader = null
        PieceArt.draw(c, attacker, white, ax, ay, s * 0.9f * scale)

        // The slash: a bright arc across the victim.
        if (t in 0.63f..0.95f) {
            val k = Ease.clamp((t - 0.63f) / 0.12f); val fade = 1 - Ease.clamp((t - 0.75f) / 0.2f)
            val path = Path()
            val x0 = vx - s * 0.6f; val y0 = vy - s * 0.6f
            path.moveTo(x0, y0)
            path.quadTo(vx + s * 0.1f, vy - s * 0.1f, x0 + s * 1.3f * k, y0 + s * 1.3f * k)
            paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
            paint.color = Color.argb((120 * fade).toInt(), 255, 138, 43); paint.strokeWidth = s * 0.16f
            c.drawPath(path, paint)
            paint.color = Color.argb((255 * fade).toInt(), 255, 250, 235); paint.strokeWidth = s * 0.05f
            c.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }
        parts.draw(c)
        if (flash > 0) c.drawColor(Color.argb((flash * flash * 200).toInt(), 255, 245, 225))
        if (victim == Piece.QUEEN && time in 0.55f..1.5f) {
            // Slow motion: darken the edges.
            paint.shader = RadialGradient(width / 2f, rowY, width * 0.7f, intArrayOf(Color.TRANSPARENT, 0xAA0A0612.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
        }
    }
}

/** A strip of captured pieces for one side with a counting-up material counter. API: add(piece), clear(). */
class GraveyardView(context: Context, private val capturedWhite: Boolean) : View(context) {
    private class Grave(val piece: Piece, var age: Float = 0f)
    private val graves = ArrayList<Grave>()
    private var shown = 0f
    private var total = 0
    private var lastTick = 0
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = io.github.excusemi.dungeonchess.fx.ui21.U.cinzel(context, 800); textAlign = Paint.Align.RIGHT }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loop = FrameLoop(this) { dt ->
        graves.forEach { it.age += dt }
        if (shown < total) {
            shown = min(total.toFloat(), shown + dt * 8)
            if (shown.toInt() != lastTick) { lastTick = shown.toInt(); SoundEngine.tick(lastTick, 0.4f) }
        }
        graves.any { it.age < 0.6f } || shown < total
    }

    fun add(p: Piece) { graves += Grave(p); total += p.value; loop.start() }
    fun clear() { graves.clear(); total = 0; shown = 0f; lastTick = 0; invalidate() }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        bg.color = 0xAA0E0B14.toInt()
        c.drawRoundRect(8f, 6f, w - 8f, h - 6f, h * 0.25f, h * 0.25f, bg)
        bg.style = Paint.Style.STROKE; bg.color = 0x88E8B54A.toInt(); bg.strokeWidth = 2f
        c.drawRoundRect(8f, 6f, w - 8f, h - 6f, h * 0.25f, h * 0.25f, bg)
        bg.style = Paint.Style.FILL
        val size = h * 0.62f
        for ((i, g) in graves.withIndex()) {
            val pop = Ease.outBack(Ease.clamp(g.age / 0.4f), 2.5f)
            PieceArt.draw(c, g.piece, capturedWhite, h * 0.6f + i * size * 0.62f, h / 2, size * pop)
        }
        text.textSize = h * 0.36f
        text.color = Palette.GOLD
        val value = "+${shown.toInt()}"
        c.drawText(context.getString(R.string.material, value), w - h * 0.4f, h / 2 + text.textSize * 0.35f, text)
    }
}
