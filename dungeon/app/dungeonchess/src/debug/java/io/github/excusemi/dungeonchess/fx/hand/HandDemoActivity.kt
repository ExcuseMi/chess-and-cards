package io.github.excusemi.dungeonchess.fx.hand

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.RotateLayout
import io.github.excusemi.dungeonchess.fx.BotInput
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine

/**
 * Debug-only demo of [HandView]: 5 real cards on a swirl background, buttons to deal, toggle mana, run a scripted
 * touch sequence (synthesized MotionEvents, the same path as the bot's ghost hand) and turn the hand 180 degrees.
 * `adb shell am start -n io.github.excusemi.dungeonchess/.fx.hand.HandDemoActivity --ez script true` starts the script.
 */
class HandDemoActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(io.github.excusemi.dungeonchess.Look.fixedScale(base))

    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var hand: HandView
    private lateinit var holder: RotateLayout
    private lateinit var arena: View
    private val kinds = listOf(0, 3, 5, 1, 4)

    /** Writes the large face of every card, in English, to files/faces, for the public card page (dungeon/public/CARDS.md). */
    private fun faces() {
        val rules = with(io.github.excusemi.dungeonchess.Rules) { parse(assets.open("rules.json").use { it.readBytes().decodeToString() }) }; val all = io.github.excusemi.dungeonchess.CardType.entries
        CardInfo.costs = all.map { rules.cost(it) }.toIntArray(); val dir = java.io.File(filesDir, "faces").apply { mkdirs() }; val made = CardFaces(createConfigurationContext(android.content.res.Configuration(resources.configuration).apply { setLocale(java.util.Locale.ENGLISH) }))
        for (t in all) if (resources.getIdentifier("card_face_" + t.id, "string", packageName) != 0 && resources.getIdentifier("card_" + t.id, "string", packageName) != 0) java.io.File(dir, t.id + ".png").outputStream().use { made.front(t.ordinal).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("faces", false)) { faces(); finish(); return }
        SoundEngine.prewarm()
        root = FrameLayout(this).apply { clipChildren = false }
        if (!intent.getBooleanExtra("noswirl", false)) root.addView(SwirlView(this), FrameLayout.LayoutParams(-1, -1))
        arena = TrayView(this)
        root.addView(arena, FrameLayout.LayoutParams(-1, 680).apply { topMargin = 440; leftMargin = 60; rightMargin = 60 })
        holder = RotateLayout(this, intent.getIntExtra("angle", 0)).apply { clipChildren = false }
        hand = HandView(this).apply { demo = false; playable = true; manaMax = 5; mana = 5 }
        holder.addView(hand, FrameLayout.LayoutParams(-1, -1))
        root.addView(holder, FrameLayout.LayoutParams(-1, 470, Gravity.BOTTOM))
        // The arena rect in the hand's own coordinates (also right when the hand is turned).
        hand.dropZone = {
            val a = IntArray(2).also { arena.getLocationInWindow(it) }
            val h = IntArray(2).also { holder.getLocationInWindow(it) }
            val l = (a[0] - h[0]).toFloat(); val t = (a[1] - h[1]).toFloat()
            if (holder.angle % 360 == 180) RectF(holder.width - l - arena.width, holder.height - t - arena.height, holder.width - l, holder.height - t)
            else RectF(l, t, l + arena.width, t + arena.height)
        }
        hand.canPlay = { true }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun btn(label: String, f: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { f() } }.also { bar.addView(it) }
        btn("Deal") { hand.dealKinds(kinds) }
        btn("Mana") { hand.mana = if (hand.mana >= 3) 1 else 5 }
        btn("Script") { script() }
        btn("Turn") { hand.playable = false; hand.playable = true }
        btn("180") { holder.angle = (holder.angle + 180) % 360; holder.invalidate() }
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = 40 })
        setContentView(root)
        window.decorView.post { hideBars() }
        if (!intent.getBooleanExtra("nohand", false)) main.postDelayed({ hand.dealKinds(kinds) }, 600)
        if (intent.getBooleanExtra("script", false)) main.postDelayed({ script() }, 2500)
    }

    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---- Scripted touch: a finger browsing, tapping, being refused, dragging back, playing ----

    private var downTime = 0L
    private fun send(action: Int, p: PointF) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val e = MotionEvent.obtain(downTime, now, action, p.x, p.y, 0)
        root.rootView.dispatchTouchEvent(e)
        e.recycle()
    }

    /** Window point of a card of [kind] (or of a hand-local point). */
    private fun win(p: PointF): PointF = io.github.excusemi.dungeonchess.Look.toWindow(hand, p.x, p.y)
    private fun cardW(kind: Int) = hand.cardPoint(kind)?.let { win(it) } ?: PointF(360f, 1700f)

    private class G(val at: Long, val run: () -> Unit)
    private val queue = ArrayList<G>()
    private var clock = 0L
    private fun after(ms: Long, f: () -> Unit) { clock += ms; queue += G(clock, f) }

    /** Moves the pressed finger from [a] to [b] in [ms], one MOVE per frame, eased. */
    private fun glide(a: () -> PointF, b: () -> PointF, ms: Long, curve: Float = 0f) {
        val start = clock
        var pa: PointF? = null; var pb: PointF? = null
        val n = (ms / 16).toInt().coerceAtLeast(1)
        for (i in 1..n) queue += G(start + i * 16L) {
            if (pa == null) { pa = a(); pb = b() }
            val t = i / n.toFloat(); val e = if (t < 0.5f) 2 * t * t else 1 - (-2 * t + 2) * (-2 * t + 2) / 2
            val x = pa!!.x + (pb!!.x - pa!!.x) * e; val y = pa!!.y + (pb!!.y - pa!!.y) * e - kotlin.math.sin(e * Math.PI).toFloat() * curve
            send(MotionEvent.ACTION_MOVE, PointF(x, y))
        }
        clock = start + n * 16L
    }

    private var last = PointF()
    private fun script() {
        queue.clear(); clock = 0L
        val y = { cardW(kinds[0]).y }
        after(100) { hand.mana = 5; hand.playable = false; hand.playable = true }
        // 1. Browse: finger down on the left card, slide across the fan and back, like thumbing through a real hand.
        after(900) { last = cardW(kinds[0]); send(MotionEvent.ACTION_DOWN, last) }
        glide({ cardW(kinds[0]) }, { PointF(cardW(kinds[4]).x + 30f, y()) }, 1800)
        glide({ PointF(cardW(kinds[4]).x + 30f, y()) }, { PointF(cardW(kinds[2]).x, y() - 40f) }, 900)
        // 2. Rest on the epic card and roll the finger around: tilt, glare and foil follow.
        val c = { PointF(cardW(kinds[2]).x, y() - 50f) }
        glide({ PointF(cardW(kinds[2]).x, y() - 40f) }, { PointF(c().x - 110f, c().y) }, 400)
        for (k in 0 until 3) {
            glide({ PointF(c().x - 110f, c().y) }, { PointF(c().x + 110f, c().y - 70f) }, 420)
            glide({ PointF(c().x + 110f, c().y - 70f) }, { PointF(c().x - 110f, c().y) }, 420)
        }
        after(100) { send(MotionEvent.ACTION_UP, PointF(c().x - 110f, c().y)) }
        // 3. Low mana: the epic card (cost 3) refuses the drag and shakes no.
        after(700) { hand.mana = 1 }
        after(600) { send(MotionEvent.ACTION_DOWN, cardW(kinds[2])) }
        glide({ cardW(kinds[2]) }, { PointF(cardW(kinds[2]).x + 20f, cardW(kinds[2]).y - 260f) }, 450)
        after(500) { send(MotionEvent.ACTION_UP, PointF(cardW(kinds[2]).x, cardW(kinds[2]).y - 260f)) }
        // 4. Drag the Seer toward the arena, change of mind, release outside: it springs back.
        after(700) { hand.mana = 5 }
        after(500) { send(MotionEvent.ACTION_DOWN, cardW(kinds[0])) }
        glide({ cardW(kinds[0]) }, { PointF(260f, 1250f) }, 600, 60f)
        glide({ PointF(260f, 1250f) }, { PointF(420f, 1440f) }, 500, -40f)
        after(150) { send(MotionEvent.ACTION_UP, PointF(420f, 1440f)) }
        // 5. Maia's ghost hand (BotInput, synthesized touches) plays the epic card into the arena.
        after(1100) {
            val bot = BotInput(this, root, 0xFF7A5CFF.toInt())
            val at = cardW(kinds[2])
            val drop = win(hand.dropPoint())
            bot.dragCard(PointF(at.x, at.y - 500f), at, drop) {}
        }
        // 6. One card per turn: the next drag is refused until the new turn.
        after(5200) { send(MotionEvent.ACTION_DOWN, cardW(kinds[1])) }
        glide({ cardW(kinds[1]) }, { PointF(cardW(kinds[1]).x, cardW(kinds[1]).y - 280f) }, 400)
        after(400) { send(MotionEvent.ACTION_UP, PointF(cardW(kinds[1]).x, cardW(kinds[1]).y - 280f)) }
        // 7. New turn: playable cards jiggle; the Shield is flung into the arena by a quick human drag.
        after(900) { hand.playable = false; hand.playable = true }
        after(1200) { send(MotionEvent.ACTION_DOWN, cardW(kinds[1])) }
        glide({ cardW(kinds[1]) }, { win(hand.dropPoint()) }, 520, 120f)
        after(200) { send(MotionEvent.ACTION_UP, win(hand.dropPoint())) }
        // 8. Shuffle back and deal a fresh hand.
        after(3300) { hand.dealKinds(kinds) }
        after(2500) { }
        val t0 = SystemClock.uptimeMillis()
        for (g in queue) main.postAtTime(g.run, t0 + g.at)
    }

    override fun onDestroy() { main.removeCallbacksAndMessages(null); super.onDestroy() }

    /** The arena tray: a dark felt slab with a gold dashed rim (drop target). */
    private class TrayView(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(cv: Canvas) {
            val r = 36f
            p.style = Paint.Style.FILL; p.color = 0x99080614.toInt()
            cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0x66E8B54A
            p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(22f, 14f), 0f)
            cv.drawRoundRect(10f, 10f, width - 10f, height - 10f, r, r, p)
            p.pathEffect = null
        }
    }

    /** ART-DIRECTION v2 swirl: dungeon blue paint with red streaks, dark (6 to 26 % luminance), vignette, grain. */
    private class SwirlView(c: Context) : View(c) {
        private val shader: Any? = if (Build.VERSION.SDK_INT >= 33) RuntimeShader("""
            uniform float2 res; uniform float time;
            float h(float2 p) { return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453); }
            half4 main(float2 p) {
                float2 uv = (p - 0.5 * res) / res.y;
                float r = length(uv); float a = atan(uv.y, uv.x);
                float sw = a + 3.2 * r - time * 0.12 + 0.5 * sin(r * 7.0 - time * 0.35);
                float f = 0.5 + 0.5 * sin(sw * 3.0 + 1.3 * sin(uv.x * 4.0 + time * 0.2));
                float g = 0.5 + 0.5 * sin(sw * 4.0 - time * 0.25 + uv.y * 3.0);
                half3 deep = half3(0.035, 0.04, 0.10); half3 blue = half3(0.12, 0.23, 0.45); half3 red = half3(0.60, 0.14, 0.16);
                half3 c = mix(deep, blue, half(f * 0.75));
                c = mix(c, red, half(smoothstep(0.85, 1.0, g) * 0.32));
                float v = smoothstep(0.3, 0.95, length((p - 0.5 * res) / (0.5 * res)) * 0.75);
                c *= half(mix(1.0, 0.4, v));
                c *= half(mix(1.0, 0.5, smoothstep(res.y - 300.0, res.y, p.y)));
                c += half((h(p + time) - 0.5) * 0.04);
                return half4(c, 1.0);
            }
        """) else null
        init { setLayerType(LAYER_TYPE_HARDWARE, null) }
        private val p = Paint()
        private val t0 = SystemClock.uptimeMillis()
        override fun onDraw(cv: Canvas) {
            if (Build.VERSION.SDK_INT >= 33 && shader is RuntimeShader) {
                shader.setFloatUniform("res", width.toFloat(), height.toFloat())
                shader.setFloatUniform("time", (SystemClock.uptimeMillis() - t0) / 1000f)
                p.shader = shader
                postInvalidateDelayed(33) // 30 fps, drawn into its own layer (ART-DIRECTION: capped at 30 fps)
            } else if (p.shader == null) {
                p.shader = RadialGradient(width / 2f, height * 0.45f, height * 0.7f, intArrayOf(0xFF1F3B73.toInt(), 0xFF0D1430.toInt(), Color.BLACK), null, Shader.TileMode.CLAMP)
            }
            cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        }
    }
}
