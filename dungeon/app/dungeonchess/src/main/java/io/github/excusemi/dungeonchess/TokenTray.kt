package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * A player's token tray (ART-DIRECTION.md "Actions without buttons"): a cardstock strip with round tokens. Touching a
 * token lifts it and shows its name; dragging it into the play area ([zone]) and letting go does the action, letting go
 * earlier returns it. [Token.holdMs] makes it wait there first (resign tips over after 1 s). [Token.tap] tokens also
 * work with a tap (harmless ones like Review).
 */
@SuppressLint("ViewConstructor")
class TokenTray(context: Context, private val overlay: FrameLayout, private val zone: () -> View?) : View(context) {
    /** v2.1 table: dark metal and enamel instead of cardstock. */
    var kit = false
    class Token(val icon: String, val label: String, val danger: Boolean = false, val holdMs: Long = 0, val tap: Boolean = false, /** The same by hand on the board. */ val hand: String? = null, val commit: () -> Unit)

    private val dp = resources.displayMetrics.density
    var tokens: List<Token> = emptyList()
        set(v) { field = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Look.INK }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Look.INK }
    private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Look.INK }
    private val r = RectF()
    private var held: Int = -1
    private var finger = PointF()
    private var downAt = PointF()
    private var inZoneSince = 0L
    private var floating: Floater? = null

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (78 * dp).toInt())

    /** Window points of the tokens (for automated tests). */
    fun tokenPoints(): List<Pair<String, PointF>> = tokens.indices.map { tokens[it].label to center(it).let { p -> Look.toWindow(this, p.x, p.y) } }

    private fun radius() = 26 * dp
    private fun center(i: Int): PointF {
        val n = tokens.size.coerceAtLeast(1)
        val gap = width / (n + 1f)
        return PointF(gap * (i + 1), height / 2f)
    }

    override fun onDraw(c: Canvas) {
        r.set(4 * dp, 6 * dp, width - 4 * dp, height - 6 * dp)
        if (kit) io.github.excusemi.dungeonchess.fx.ui21.U.plate(c, r)
        else {
            Look.shadow(c, r, 14 * dp, dp)
            fill.color = Look.CARDSTOCK; c.drawRoundRect(r, 14 * dp, 14 * dp, fill)
            line.strokeWidth = 2 * dp; c.drawRoundRect(r, 14 * dp, 14 * dp, line)
        }
        for (i in tokens.indices) if (i != held) drawToken(c, tokens[i], center(i), false, 0f)
    }

    fun drawToken(c: Canvas, t: Token, p: PointF, lifted: Boolean, progress: Float) {
        val rad = radius() * if (lifted) 1.12f else 1f
        r.set(p.x - rad, p.y - rad, p.x + rad, p.y + rad)
        Look.shadow(c, r, rad, dp, lifted)
        if (kit) {
            // v2.1: an enamel coin set in dark metal with a gold edge.
            fill.color = if (t.danger) 0xFF5A1612.toInt() else 0xFF2A2826.toInt(); c.drawCircle(p.x, p.y, rad, fill)
            line.strokeWidth = 2 * dp; line.color = io.github.excusemi.dungeonchess.fx.ui21.U.EDGE
        } else {
            fill.color = Look.CARDSTOCK; c.drawCircle(p.x, p.y, rad, fill)
            line.strokeWidth = 2 * dp; line.color = if (t.danger) Look.WAX else Look.INK
        }
        c.drawCircle(p.x, p.y, rad, line)
        if (progress > 0f) { line.strokeWidth = 4 * dp; line.color = Look.WAX; c.drawArc(r, -90f, 360f * progress, false, line) }
        line.color = Look.INK
        glyph.textSize = rad * 1.0f; glyph.color = if (kit) io.github.excusemi.dungeonchess.fx.ui21.U.BONE else if (t.danger) Look.WAX else Look.INK
        c.drawText(t.icon, p.x, p.y + glyph.textSize * 0.35f, glyph)
        if (lifted) {
            name.textSize = 16 * dp; name.typeface = Look.display(context)
            val w = name.measureText(t.label) + 20 * dp
            r.set(p.x - w / 2, p.y - rad - 40 * dp, p.x + w / 2, p.y - rad - 10 * dp)
            fill.color = Look.CARDSTOCK; c.drawRoundRect(r, 6 * dp, 6 * dp, fill)
            line.strokeWidth = 1.5f * dp; c.drawRoundRect(r, 6 * dp, 6 * dp, line)
            c.drawText(t.label, p.x, r.bottom - 9 * dp, name)
        }
    }

    /** The lifted token, drawn above everything on the stage so it can leave the tray. */
    private inner class Floater : View(context) {
        var at = PointF(); var progress = 0f
        override fun onDraw(c: Canvas) { tokens.getOrNull(held)?.let { drawToken(c, it, at, true, progress) } }
    }

    private fun toStage(x: Float, y: Float): PointF {
        val a = Look.toWindow(this, x, y)
        val o = IntArray(2).also { overlay.getLocationInWindow(it) }
        return PointF(a.x - o[0], a.y - o[1])
    }

    private fun inZone(x: Float, y: Float): Boolean {
        val z = zone() ?: return false
        val p = Look.toWindow(this, x, y)
        val tl = Look.toWindow(z, 0f, 0f); val br = Look.toWindow(z, z.width.toFloat(), z.height.toFloat())
        return p.x in minOf(tl.x, br.x)..maxOf(tl.x, br.x) && p.y in minOf(tl.y, br.y)..maxOf(tl.y, br.y)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = tokens.indices.firstOrNull { val p = center(it); hypot(e.x - p.x, e.y - p.y) < radius() * 1.3f } ?: return false
                downAt = PointF(e.x, e.y); finger = PointF(e.x, e.y); inZoneSince = 0L
                floating = Floater().also { overlay.addView(it, FrameLayout.LayoutParams(-1, -1)); it.at = toStage(e.x, e.y) }
                parent?.requestDisallowInterceptTouchEvent(true)
                io.github.excusemi.dungeonchess.fx.sound.SoundEngine.play(io.github.excusemi.dungeonchess.fx.sound.Sfx.CARD_HOVER, 0.5f)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (held >= 0) {
                finger = PointF(e.x, e.y)
                val t = tokens[held]
                val now = SystemClock.uptimeMillis()
                if (inZone(e.x, e.y)) { if (inZoneSince == 0L) inZoneSince = now } else inZoneSince = 0L
                floating?.let { f ->
                    f.at = toStage(e.x, e.y)
                    f.progress = if (t.holdMs > 0 && inZoneSince > 0) ((now - inZoneSince).toFloat() / t.holdMs).coerceAtMost(1f) else 0f
                    f.invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held >= 0) {
                val t = tokens[held]
                val now = SystemClock.uptimeMillis()
                val tapped = hypot(e.x - downAt.x, e.y - downAt.y) < 10 * dp
                val ok = e.actionMasked == MotionEvent.ACTION_UP && (
                    (tapped && t.tap) || (inZone(e.x, e.y) && (t.holdMs == 0L || (inZoneSince > 0 && now - inZoneSince >= t.holdMs))))
                floating?.let { (it.parent as? ViewGroup)?.removeView(it) }; floating = null
                held = -1
                invalidate()
                if (ok) {
                    io.github.excusemi.dungeonchess.fx.sound.SoundEngine.play(io.github.excusemi.dungeonchess.fx.sound.Sfx.MENU_SELECT, 0.7f)
                    t.commit()
                }
            }
        }
        return true
    }

    companion object {
        const val TAKE_BACK = "↶"
        const val DRAW = "🤝\uFE0E"
        const val RESIGN = "♚\uFE0E"
        const val REVIEW = "✎"
        const val PLAY = "▶\uFE0E"
        const val KEEP = "✔\uFE0E"
        const val DECLINE = "✖\uFE0E"
        const val MENU = "☰"
    }
}
