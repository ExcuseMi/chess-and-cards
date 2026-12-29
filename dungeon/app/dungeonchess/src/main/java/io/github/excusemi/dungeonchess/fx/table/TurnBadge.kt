package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import io.github.excusemi.dungeonchess.fx.fire.Fire
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.math.PI
import kotlin.math.sin

/** A number in a round bronze badge: until the next card on the pile, and how many turns a card that lies on the table still works. */
object TurnBadge {
    const val R = 22f; const val PULSE = 700L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Around ([x], [y]). [last]: the last turn, in soft red. [pulse]: how far a pulse is, 0..1: once larger and back. Up to 20 fits. */
    fun draw(c: Canvas, context: Context, x: Float, y: Float, n: Int, last: Boolean = false, pulse: Float = 1f) {
        val r = U.px(R) * if (pulse in 0f..1f && !Fire.calm) 1f + 0.28f * sin(pulse * PI.toFloat()) else 1f
        p.color = 0xFF140E0A.toInt(); c.drawCircle(x, y, r, p); p.color = if (last) io.github.excusemi.dungeonchess.Meaning.DANGER.screen else 0xFFB98A48.toInt(); c.drawCircle(x, y, r - U.px(2), p)
        U.display(c, context, "$n", x, y, r * if (n > 9) 1.15f else 1.45f, if (last) Painted.CREAM else Painted.DARK, Paint.Align.CENTER)
    }
}
