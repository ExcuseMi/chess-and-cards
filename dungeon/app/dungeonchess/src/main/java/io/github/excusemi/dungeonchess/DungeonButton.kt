package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine

/**
 * The game's button (no Material widgets): the art set's nine-patch (dungeon/art/ui), a small icon glyph and a Cinzel
 * label. Pressed: content 2 dp down, an inner shadow and a 0.94 squash, with a click sound. [selected] makes it a
 * chunky selectable tile (setup screen).
 */
@SuppressLint("ViewConstructor")
class DungeonButton(context: Context, text: CharSequence, var kind: Kind = Kind.SECONDARY, icon: String? = null, sizeSp: Float = 17f) : LinearLayout(context) {
    enum class Kind { PRIMARY, SECONDARY, DANGER }

    private val dp = resources.displayMetrics.density
    private val label = TextView(context).apply {
        this.text = text; textSize = sizeSp; typeface = resources.getFont(R.font.cinzel); setTextColor(0xFFFFF1D0.toInt())
        gravity = Gravity.CENTER; maxLines = 2
    }
    private val iconView = TextView(context).apply { textSize = sizeSp + 2; setTextColor(0xFFFFE6A8.toInt()); gravity = Gravity.CENTER }
    private val shade = Paint()
    private var down = false
    var chosen = false
        set(v) { field = v; refreshLook() }

    init {
        gravity = Gravity.CENTER
        minimumHeight = (56 * dp).toInt()
        elevation = 3 * dp
        setPadding((16 * dp).toInt(), (6 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
        if (icon != null) { iconView.text = icon; addView(iconView, LayoutParams(-2, -2).apply { marginEnd = (8 * dp).toInt() }) }
        addView(label, LayoutParams(-2, -2))
        isClickable = true; isFocusable = true
        contentDescription = text
        refreshLook()
    }

    fun setText(t: CharSequence) { label.text = t; contentDescription = t }

    override fun setEnabled(enabled: Boolean) { super.setEnabled(enabled); refreshLook() }

    private fun refreshLook() {
        // Flat cardstock with an ink outline (Look); chosen = gold outline; danger = wax red text.
        background = Look.cardstock(context, accent = chosen || kind == Kind.PRIMARY)
        alpha = if (isEnabled) 1f else 0.5f
        val col = if (kind == Kind.DANGER) Look.WAX else Look.INK
        label.setTextColor(col); iconView.setTextColor(col)
        label.typeface = if (chosen) android.graphics.Typeface.create(Look.display(context), android.graphics.Typeface.BOLD) else Look.display(context)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> press(true)
            MotionEvent.ACTION_UP -> {
                press(false)
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) { SoundEngine.play(Sfx.MENU_SELECT, 0.6f); performClick() }
            }
            MotionEvent.ACTION_CANCEL -> press(false)
        }
        return true
    }

    private fun press(p: Boolean) {
        down = p
        animate().scaleX(if (p) 0.94f else 1f).scaleY(if (p) 0.94f else 1f).setDuration(if (p) 60 else 120).start()
        for (i in 0 until childCount) getChildAt(i).translationY = if (p) 2 * dp else 0f
        refreshLook()
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (down) {
            // Inner shadow along the top edge.
            shade.shader = LinearGradient(0f, 0f, 0f, height * 0.35f, 0x66000000, 0x00000000, Shader.TileMode.CLAMP)
            canvas.drawRect(4 * dp, 3 * dp, width - 4 * dp, height * 0.35f, shade)
        }
    }

    companion object {
        const val ICON_TAKE_BACK = "↶"
        const val ICON_DRAW = "⚖\uFE0E"
        const val ICON_RESIGN = "⚐\uFE0E"
        const val ICON_PLAY = "▶"
        const val ICON_REVIEW = "✎"
        const val ICON_KEEP = "✔"
    }
}
