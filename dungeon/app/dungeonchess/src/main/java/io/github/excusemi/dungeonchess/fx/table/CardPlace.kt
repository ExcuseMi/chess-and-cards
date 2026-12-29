package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.*
import android.view.View
import io.github.excusemi.dungeonchess.fx.ui21.U

/**
 * Where a played card lies: a card's outline worn into the wood, under everything else on the table. At rest it is not there;
 * while a card is held it lights up softly from inside, brighter the nearer the card comes. [inset]: room for the light around it (mockup px).
 */
class CardPlace(context: Context, private val inset: Int) : View(context) {
    private var on = 0f; private var near = 0f; private var wantOn = 0f; private var wantNear = 0f; private var last = 0L
    fun held(near: Float, on: Boolean) { val o = if (on) 1f else 0f; val n = if (on) near else 0f; if (o == wantOn && n == wantNear) return; if (this.on == 0f && last == 0L) last = System.nanoTime(); wantOn = o; wantNear = n; invalidate() }
    /** The card's own place, view pixels. */
    fun card() = RectF(U.px(inset), U.px(inset), width - U.px(inset), height - U.px(inset))
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glow: Shader? = null; private var made = 0
    override fun onDraw(c: Canvas) {
        val now = System.nanoTime(); val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
        val calm = io.github.excusemi.dungeonchess.fx.fire.Fire.calm
        on = if (calm) wantOn else on + (wantOn - on).coerceIn(-dt * 5f, dt * 5f); near = if (calm) wantNear else near + (wantNear - near) * (dt * 12f).coerceAtMost(1f)
        val busy = on != wantOn || kotlin.math.abs(near - wantNear) > 0.01f; last = if (busy) now else 0L
        if (busy) postInvalidateOnAnimation()
        if (on <= 0.01f) return
        val r = card(); val q = r.width() * 0.07f
        // The light lies in the hollow and dies out over its edge.
        if (glow == null || made != width) { made = width; glow = RadialGradient(0f, 0f, 1f, intArrayOf(0xFFFFC677.toInt(), 0x9CE08A35.toInt(), 0x00B05A18), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP) }
        glow!!.setLocalMatrix(Matrix().apply { setScale(width / 2f, height / 2f); postTranslate(width / 2f, height / 2f) })
        light.shader = glow; light.alpha = (on * (96 + 120 * near)).toInt(); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), light)
        // Worn wood: a thin dark cut with a lighter lip below it.
        line.strokeWidth = U.px(5); line.color = 0xFF140B05.toInt(); line.alpha = (on * 245).toInt(); c.drawRoundRect(r, q, q, line)
        line.strokeWidth = U.px(2.2f); line.color = 0xFFE8B878.toInt(); line.alpha = (on * (130 + 90 * near)).toInt(); val e = U.px(2.6f); c.drawRoundRect(r.left + e, r.top + e, r.right - e, r.bottom - e, q, q, line)
    }
}

/** Two players: the light of whose turn it is, soft on all sides, on the wood around the hand and the gems. */
class TurnLight(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        p.shader = RadialGradient(0f, 0f, 1f, intArrayOf(0x66FFB45E, 0x4AF0983E, 0x1ED07A2A, 0x00B86420), floatArrayOf(0f, 0.4f, 0.75f, 1f), Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(w / 2f, h / 2f); postTranslate(w / 2f, h / 2f) }) }
    }
    override fun onDraw(c: Canvas) = c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
}
