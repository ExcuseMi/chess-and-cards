package io.github.excusemi.evoemu

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max

/**
 * One Evo LED as the real board shows it (dungeon/media/evo-reference.jpg): a neon rounded-square ring inset in the
 * square (about 75 % of it, line about 6 %), saturated colour with a white-hot core and a soft bloom; the inside unlit.
 */
object LedRing {
    private val bloom = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r = RectF()
    private var blurFor = -1f

    /** Colours are boosted to full strength (the board dims them; dim ones must still read on screen). [level] 0..1 for patterns. */
    fun draw(canvas: Canvas, cx: Float, cy: Float, cell: Float, rgb: Int, level: Float = 1f) {
        if (rgb and 0xFFFFFF == 0 || level <= 0.02f) return
        val m = max(1, max(rgb shr 16 and 255, max(rgb shr 8 and 255, rgb and 255)))
        val k = 255f / m
        val col = Color.rgb(((rgb shr 16 and 255) * k).toInt(), ((rgb shr 8 and 255) * k).toInt(), ((rgb and 255) * k).toInt())
        val half = cell * 0.375f
        r.set(cx - half, cy - half, cx + half, cy + half)
        val radius = cell * 0.09f
        if (blurFor != cell) { bloom.maskFilter = BlurMaskFilter(cell * 0.07f, BlurMaskFilter.Blur.NORMAL); blurFor = cell }
        val a = (255 * level.coerceIn(0f, 1f)).toInt()
        bloom.color = col; bloom.alpha = (a * 0.8f).toInt(); bloom.strokeWidth = cell * 0.13f
        canvas.drawRoundRect(r, radius, radius, bloom)
        line.color = col; line.alpha = a; line.strokeWidth = cell * 0.06f
        canvas.drawRoundRect(r, radius, radius, line)
        // White-hot core: the colour mixed toward white.
        core.color = Color.rgb((Color.red(col) + 255 * 2) / 3, (Color.green(col) + 255 * 2) / 3, (Color.blue(col) + 255 * 2) / 3)
        core.alpha = a; core.strokeWidth = cell * 0.02f
        canvas.drawRoundRect(r, radius, radius, core)
    }
}
