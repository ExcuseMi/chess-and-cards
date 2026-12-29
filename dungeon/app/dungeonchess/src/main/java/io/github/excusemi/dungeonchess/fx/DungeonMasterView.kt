package io.github.excusemi.dungeonchess.fx

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.excusemi.dungeonchess.R
import org.json.JSONObject
import kotlin.math.sin
import kotlin.random.Random

/**
 * The Dungeon Master: a hooded portrait (placeholder art until dungeon/art has his picture) whose eyes glow
 * while he speaks, and his speech line. Lines come from dungeon/texts/<lang>.json (assets/texts).
 */
class DungeonMasterView(context: Context, lineOnly: Boolean = false) : LinearLayout(context) {
    private val portrait = Portrait(context)
    private val line = TextView(context).apply {
        textSize = 15f; setTextColor(Palette.GOLD_PALE); typeface = io.github.excusemi.dungeonchess.fx.ui21.U.atk(context)
        setShadowLayer(6f, 0f, 2f, 0xFF000000.toInt()); maxLines = 3
    }
    private val dp = resources.displayMetrics.density
    /** Line size; 32 on the Evo's single layout (full-width bubble, 2 lines, rhymes 4). */
    var lineSp = 15f
        set(v) { field = v; line.textSize = v; line.maxLines = if (v > 20f) 4 else 3 }

    init {
        gravity = Gravity.CENTER_VERTICAL
        if (!lineOnly) addView(portrait, LayoutParams((72 * dp).toInt(), (72 * dp).toInt()).apply { marginEnd = (10 * dp).toInt() })
        else line.gravity = Gravity.CENTER
        addView(line, LayoutParams(0, -2, 1f))
    }

    /** v2.1 plaque line: Atkinson 32 px in Bone, left aligned, up to 4 lines (BUILD-SPEC: 2 lines, rhymes 4). */
    private var kit = false
    /** The low plaque of a two-player half: rhymes run on, four lines fit above the gems. */
    private var low = false
    /** One or two lines in the middle of a wide plate. */
    fun centred() { line.gravity = Gravity.CENTER; line.layoutParams = line.layoutParams?.also { it.width = -1 } }
    fun kitLine(low: Boolean = false, narrow: Boolean = false) {
        kit = true; this.low = low
        val U = io.github.excusemi.dungeonchess.fx.ui21.U
        line.typeface = U.atk(context, true); line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(32)); line.setTextColor(io.github.excusemi.dungeonchess.fx.ui21.Painted.DARK)
        line.gravity = Gravity.START; line.maxLines = if (narrow) 5 else 4; this.narrow = narrow; line.setShadowLayer(0f, 0f, 0f, 0); line.setLineSpacing(if (low || narrow) 0f else U.px(8), 1f)
    }

    private var narrow = false
    /** Mockup pixels the plaque is wide; [flat]: two lines are all it wants ([Pages]). */
    var wide = 374; var flat = false

    enum class Face(val id: String) { NEUTRAL("neutral"), SPEAKING("speaking"), PLEASED("pleased"), AMUSED("amused"), SURPRISED("surprised") }

    /** Read: a line does not stay hanging there (owner, 12-29). */
    private val gone = Runnable { if (hasText()) line.animate().alpha(0f).setDuration(FADE).withEndAction { clear() }.start() }
    fun clear() { removeCallbacks(gone); if (hasText()) { line.animate().cancel(); line.text = ""; var p = parent; while (p is View) { p.invalidate(); p = p.parent } } }
    fun hasText() = line.text.isNotEmpty()
    /** Takes [text] away, unless something else is said meanwhile. */
    fun unsay(text: String) { if (line.text.toString() == io.github.excusemi.dungeonchess.Dots.show(text).toString()) clear() }

    fun say(raw: String, face: Face = Face.SPEAKING) {
        // "zet.." from joined sentences: one period (an ellipsis stays).
        val text = raw.replace(Regex("(?<!\\.)\\.\\.(?!\\.)"), ".").replace(":.", ".").let { if (low) it.replace("\n", " ") else it }
        if (narrow) io.github.excusemi.dungeonchess.fx.ui21.Pages.show(line, text, io.github.excusemi.dungeonchess.fx.ui21.U.ipx(wide - 40), flat)
        else if (kit) {
            // Never clip: long lines get smaller (4 lines at most in the plaque).
            val U = io.github.excusemi.dungeonchess.fx.ui21.U
            line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(when { text.length > (if (low) 70 else 90) -> 28; else -> 32 }))
            line.maxLines = 6
        }
        if (!narrow) line.text = io.github.excusemi.dungeonchess.Dots.show(text)
        line.animate().cancel(); line.alpha = 0f
        line.animate().alpha(1f).setDuration(350).withEndAction(null).start()
        removeCallbacks(gone); postDelayed(gone, stays(text))
        portrait.speak(face, 2500L + text.length * 40L)
    }

    /** Where the portrait is on screen, for the card slide. */
    fun portraitView(): View = portrait

    /** The layered portrait (dungeon/art/README.md order); the eyes glow while he speaks and blink now and then. */
    private class Portrait(context: Context) : View(context) {
        private var speakUntil = 0L
        private var face = Face.NEUTRAL
        private var nextBlink = System.currentTimeMillis() + 3000
        private fun d(name: String) = context.resources.getIdentifier(name, "drawable", context.packageName)
            .takeIf { it != 0 }?.let { androidx.core.content.ContextCompat.getDrawable(context, it) }
        private val back = d("dm_layer_back"); private val shadow = d("dm_layer_shadow")
        private val front = d("dm_layer_front"); private val beard = d("dm_layer_beard")
        private val eyes = Face.entries.associateWith { d("dm_layer_eyes_" + it.id) }
        private val expr = Face.entries.associateWith { d("dm_layer_expr_" + it.id) }

        fun speak(f: Face, ms: Long) {
            face = f; speakUntil = System.currentTimeMillis() + ms; invalidate()
        }

        override fun onDraw(c: Canvas) {
            val now = System.currentTimeMillis()
            val talking = now < speakUntil
            if (!talking && face != Face.NEUTRAL) face = Face.NEUTRAL
            val s = minOf(width, height)
            fun draw(dr: android.graphics.drawable.Drawable?) { dr ?: return; dr.setBounds(0, 0, s, s); dr.draw(c) }
            draw(back); draw(shadow)
            eyes[face]?.let { e ->
                val glow = if (talking) 0.75f + 0.25f * sin(now / 110.0).toFloat() else 0.6f
                val blinking = now in nextBlink..(nextBlink + 140)
                if (now > nextBlink + 140) nextBlink = now + 2500 + (now % 3000)
                e.alpha = (255 * glow).toInt()
                c.save()
                if (blinking) c.scale(1f, 0.1f, s / 2f, s * 0.42f)
                draw(e)
                c.restore()
            }
            draw(front); draw(beard); draw(expr[face])
            postInvalidateDelayed(if (talking) 33 else 250)
        }
    }

    /**
     * Two-sided screen: the Dungeon Master as a floating crystal orb in the shared middle. Symmetric; the eye in its
     * core turns toward the player he addresses ([look] with that half's angle, null = both). Placeholder drawing until
     * dungeon/art/dm_orb/ arrives.
     */
    class Orb(context: Context) : View(context) {
        private var eyeAngle = 0f
        private var target: Float? = null
        private var speakUntil = 0L
        private var state = "idle"
        private val start = System.currentTimeMillis()
        private fun d(name: String) = context.resources.getIdentifier(name, "drawable", context.packageName)
            .takeIf { it != 0 }?.let { androidx.core.content.ContextCompat.getDrawable(context, it)!!.mutate() }
        private val ring = d("dm_orb_layer_ring"); private val glass = d("dm_orb_layer_glass"); private val rim = d("dm_orb_layer_highlight")
        private val eyeClosed = d("dm_orb_layer_eye_closed")
        private val states = listOf("idle", "speaking", "pleased", "surprised", "stormy")
        private val eyes = states.associateWith { d("dm_orb_layer_eye_$it") }
        private val mist = states.associateWith { d("dm_orb_layer_mist_$it") }
        private val core = states.associateWith { d("dm_orb_layer_core_$it") }
        private var burstAt = 0L
        private val burst = listOf("rays", "ring", "motes").mapNotNull { d("dm_orb_burst_$it") }

        /** [toward]: the angle of the addressed player's half (0 = the bottom of the screen), null = everybody. */
        fun look(toward: Int?, ms: Long, face: Face = Face.SPEAKING) {
            target = toward?.toFloat(); speakUntil = System.currentTimeMillis() + ms
            state = when (face) { Face.PLEASED, Face.AMUSED -> "pleased"; Face.SURPRISED -> "surprised"; else -> "speaking" }
            invalidate()
        }

        /** Cards fly out of the orb: a short burst. */
        fun burst() { burstAt = System.currentTimeMillis(); invalidate() }

        override fun onDraw(c: Canvas) {
            val now = System.currentTimeMillis()
            val talking = now < speakUntil
            if (!talking) state = "idle"
            val s = minOf(width, height); val ox = (width - s) / 2f; val oy = (height - s) / 2f
            val t = (now - start) / 1000f
            c.save(); c.translate(ox, oy)
            fun draw(dr: android.graphics.drawable.Drawable?, rot: Float = 0f, scale: Float = 1f, sy: Float = 1f, alpha: Int = 255) {
                dr ?: return
                c.save(); c.rotate(rot, s / 2f, s / 2f); c.scale(scale, scale * sy, s / 2f, s / 2f)
                dr.alpha = alpha; dr.setBounds(0, 0, s, s); dr.draw(c); c.restore()
            }
            draw(ring); draw(glass)
            draw(mist[state], rot = t * 12f)
            draw(core[state], scale = 1f + (if (talking) 0.06f else 0.03f) * sin(t * (if (talking) 6f else 2f)))
            // The eye looks toward +y; turn it to the addressed player (0 = bottom), open wide for everybody.
            target?.let { tg -> eyeAngle += ((tg - eyeAngle + 540) % 360 - 180) * 0.15f }
            val blink = ((now / 100) % 45) == 0L
            val eye = eyes[state] ?: eyes["idle"]
            draw(if (blink) eyeClosed ?: eye else eye, rot = eyeAngle)
            draw(rim)
            val b = (now - burstAt) / 600f
            if (b in 0f..1f) for (dr in burst) draw(dr, scale = 0.6f + b, alpha = (255 * (1 - b)).toInt())
            c.restore()
            postInvalidateDelayed(if (talking || b <= 1f) 16 else 100)
        }
    }

    companion object {
        private const val FADE = 300L
        /** How long [text] stays: time to read it calmly, never longer than eight seconds. */
        fun stays(text: String) = (2000L + text.length * 60L).coerceIn(3000L, 8000L)
        fun loadTexts(context: Context): JSONObject? {
            val lang = context.resources.configuration.locales[0].language
            for (l in listOf(lang, "en")) runCatching {
                return JSONObject(context.assets.open("texts/$l.json").use { it.readBytes().decodeToString() })
            }
            return null
        }
        @Suppress("unused") private val res = R.string.app_name
    }
}
