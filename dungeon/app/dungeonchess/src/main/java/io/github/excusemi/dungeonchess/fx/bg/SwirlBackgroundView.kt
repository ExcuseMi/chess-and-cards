package io.github.excusemi.dungeonchess.fx.bg

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.View
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The swirling paint background of ART-DIRECTION.md (v2.1 tone). Put it behind everything, full screen.
 *
 * API 33+: `assets/shaders/swirl.agsl` in a RuntimeShader, drawn into a quarter-size layer and scaled up.
 * Below, or when the shader fails: a few big gradient blobs that drift, same palette and events.
 * It animates only while attached and visible. The maths is mirrored in shaders/preview.py.
 */
class SwirlBackgroundView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs), Choreographer.FrameCallback {

    data class Palette(
        @ColorInt val abyss: Int = 0xFF0B0716.toInt(),
        @ColorInt val blue: Int = 0xFF182C5C.toInt(),
        @ColorInt val oxblood: Int = 0xFF3E1220.toInt(),
        @ColorInt val alert: Int = 0xFF7E1A24.toInt(),
        @ColorInt val gold: Int = 0xFFFFC233.toInt(),
    )

    var palette = Palette()
        set(value) { field = value; fallback.palette = value; invalidate() }

    /** Contrast: 1 in a game, about 1.5 on the home screen. */
    var intensity = 1f
    /** 0..1: the corners keep 1 - vignette of their light. */
    var vignette = 0.72f
    /** Dark ramp behind a hand, as a fraction of the height. Two players: set both. */
    var handRampBottom = 0.16f
    var handRampTop = 0f
    var grain = 0.04f
    /** Swirl centre, 0..1 of the view. Keep it on the centre line for two players. */
    var centerX = 0.5f
    var centerY = 0.5f
    /** Layer size relative to the view. 0.25 = quarter resolution. */
    var renderScale = 0.25f
    /** Frame cap; 0 follows the display. */
    var maxFps = 30
    /** 1 = normal, 0 = frozen (reduced motion). Events still colour the frame. */
    var speed = 1f

    /** While true the red share stays up and beats slowly. */
    var check = false
        set(value) { field = value; kick() }

    /** A card was played: speed x4, back to normal in 0.6 s. */
    fun cardPlay() { cardAt = clock; kick() }

    /** Natural 20: gold flood for 1 s. */
    fun crit() { critAt = clock; kick() }

    /** A 1: red share to 50 % for 1 s. */
    fun fumble() { fumbleAt = clock; kick() }

    private var clock = 0.0          // s, runs while animating
    private var swirlTime = 0.0      // s, integrated with the speed kick
    private var cardAt = NEVER
    private var critAt = NEVER
    private var fumbleAt = NEVER
    private var checkLevel = 0f
    private var lastFrameNanos = 0L
    private var lastDrawNanos = 0L
    private var running = false
    private var visible = false

    private val fallback = CanvasSwirl().also { it.palette = palette }
    private val agsl: Any? = if (Build.VERSION.SDK_INT >= 33) {
        try {
            AgslSwirl(context.assets.open(ASSET).bufferedReader().use { it.readText() })
        } catch (e: Exception) {  // missing asset or a compile error on this GPU
            Log.w(TAG, "AGSL swirl unavailable, using the canvas fallback", e)
            null
        }
    } else null

    /** True when the AGSL path is in use. */
    val usesShader: Boolean get() = agsl != null

    // --- run only while visible ---

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        if (isVisible) start() else stop()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun start() {
        if (running || !visible || !isAttachedToWindow) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    /** An event with speed 0 still needs frames. */
    private fun kick() { if (visible) start(); invalidate() }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        if (maxFps > 0 && lastDrawNanos != 0L &&
            frameTimeNanos - lastDrawNanos < 1_000_000_000L / maxFps - 2_000_000L) return
        val dt = if (lastFrameNanos == 0L) 0.0 else min(0.1, (frameTimeNanos - lastFrameNanos) / 1e9)
        lastFrameNanos = frameTimeNanos
        lastDrawNanos = frameTimeNanos
        clock += dt
        swirlTime += dt * speed * (1.0 + 3.0 * envCard((clock - cardAt).toFloat()))
        checkLevel += ((if (check) 1f else 0f) - checkLevel) * min(1f, dt.toFloat() * 6f)
        invalidate()
    }

    // Envelopes: the same as env_card and env_flash in preview.py. t = seconds since the event.
    private fun envCard(t: Float) = if (t < 0f || t > 0.6f) 0f else (1f - t / 0.6f).let { it * it }

    private fun envFlash(t: Float) =
        if (t < 0f || t > 1f) 0f else smooth(0f, 0.1f, t) * (1f - smooth(0.45f, 1f, t))

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val crit = envFlash((clock - critAt).toFloat())
        val beat = 0.85f + 0.15f * sin(clock * 2.0 * PI * 1.2).toFloat()
        val alert = max(envFlash((clock - fumbleAt).toFloat()), 0.6f * checkLevel * beat)
        // Wrapped so the float uniform keeps its precision. Every rate used is a multiple of 0.001,
        // so 2 pi * 1000 s is a whole number of turns for all of them: no jump at the wrap.
        val t = (swirlTime % (2.0 * PI * 1000.0)).toFloat()
        if (Build.VERSION.SDK_INT >= 33 && agsl != null && canvas.isHardwareAccelerated) {
            (agsl as AgslSwirl).draw(canvas, this, t, crit, alert)
        } else {
            fallback.draw(canvas, this, t, crit, alert)
        }
    }

    @RequiresApi(33)
    private class AgslSwirl(source: String) {
        private val shader = RuntimeShader(source)
        private val paint = Paint().apply { shader = this@AgslSwirl.shader }
        private val node = RenderNode("swirl")

        fun draw(canvas: Canvas, v: SwirlBackgroundView, t: Float, crit: Float, alert: Float) {
            val scale = v.renderScale.coerceIn(0.05f, 1f)
            val lw = max(1, ceil(v.width * scale).toInt())
            val lh = max(1, ceil(v.height * scale).toInt())
            val p = v.palette
            shader.setFloatUniform("uResolution", lw.toFloat(), lh.toFloat())
            shader.setFloatUniform("uCenter", v.centerX, v.centerY)
            shader.setFloatUniform("uTime", t)
            rgb("uAbyss", p.abyss); rgb("uBlue", p.blue); rgb("uOxblood", p.oxblood)
            rgb("uAlert", p.alert); rgb("uGold", p.gold)
            shader.setFloatUniform("uIntensity", v.intensity)
            shader.setFloatUniform("uCrit", crit)
            shader.setFloatUniform("uAlertAmt", alert)
            shader.setFloatUniform("uVignette", v.vignette)
            shader.setFloatUniform("uHand", v.handRampBottom, v.handRampTop)
            shader.setFloatUniform("uGrain", v.grain)

            // A small node on its own layer, scaled up: the shader runs on lw x lh pixels only.
            node.setPosition(0, 0, lw, lh)
            node.setUseCompositingLayer(scale < 1f, null)
            node.setPivotX(0f); node.setPivotY(0f)
            node.setScaleX(v.width / lw.toFloat()); node.setScaleY(v.height / lh.toFloat())
            val rc = node.beginRecording()
            try { rc.drawPaint(paint) } finally { node.endRecording() }
            canvas.drawRenderNode(node)
        }

        private fun rgb(name: String, @ColorInt c: Int) =
            shader.setFloatUniform(name, Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)
    }

    /** Cheap stand-in: soft blobs on slow circles, a vignette and the hand ramps. No per-pixel work on the CPU. */
    private class CanvasSwirl {
        var palette = Palette()
            set(value) { field = value; blobs = null }

        private class Blob(val kind: Int, val orbit: Float, val size: Float, val rate: Float, val phase: Float,
                           val paint: Paint)

        private var blobs: List<Blob>? = null
        private val m = Matrix()
        private val dark = Paint()
        private var darkKey = 0L

        private fun blob(kind: Int, @ColorInt c: Int, orbit: Float, size: Float, rate: Float, phase: Float): Blob {
            val g = RadialGradient(0f, 0f, 1f, intArrayOf(c, c and 0x00FFFFFF), floatArrayOf(0.25f, 1f),
                Shader.TileMode.CLAMP)
            return Blob(kind, orbit, size, rate, phase, Paint().apply { shader = g; isDither = true })
        }

        private fun build(): List<Blob> = palette.let { p ->
            listOf(
                blob(BLUE, p.blue, 0.42f, 0.75f, 0.07f, 0.3f),
                blob(BLUE, p.blue, 0.55f, 0.60f, -0.05f, 2.6f),
                blob(BLUE, p.blue, 0.20f, 0.50f, 0.09f, 4.4f),
                blob(RED, p.oxblood, 0.34f, 0.30f, 0.11f, 1.5f),
                blob(RED, p.oxblood, 0.60f, 0.26f, -0.08f, 5.2f),
                blob(ALERT, p.alert, 0.30f, 0.80f, 0.11f, 1.5f),
                blob(ALERT, p.alert, 0.55f, 0.70f, -0.08f, 5.2f),
                blob(GOLD, p.gold, 0.25f, 0.95f, 0.09f, 0.9f),
                blob(GOLD, p.gold, 0.55f, 0.70f, -0.06f, 3.8f),
            )
        }

        fun draw(canvas: Canvas, v: SwirlBackgroundView, t: Float, crit: Float, alert: Float) {
            val w = v.width.toFloat()
            val h = v.height.toFloat()
            val half = hypot(w, h) / 2f
            val cx = v.centerX * w
            val cy = v.centerY * h
            canvas.drawColor(palette.abyss or 0xFF000000.toInt())
            val list = blobs ?: build().also { blobs = it }
            val k = v.intensity.coerceIn(0f, 1.6f)
            for (b in list) {
                val a = when (b.kind) {
                    BLUE -> 0.85f * (1f - 0.6f * alert) * (1f - crit)
                    RED -> 0.9f * (1f - alert) * (1f - crit)
                    ALERT -> 0.9f * alert * (1f - crit)
                    else -> 0.42f * crit
                } * k
                if (a <= 0.004f) continue
                val ang = b.phase + t * b.rate
                m.setScale(b.size * half, b.size * half)
                m.postTranslate(cx + cos(ang) * b.orbit * half, cy + sin(ang * 1.3f) * b.orbit * half)
                b.paint.shader.setLocalMatrix(m)
                b.paint.alpha = (a.coerceIn(0f, 1f) * 255f).toInt()
                canvas.drawPaint(b.paint)
            }
            // Vignette, then the hand ramps.
            val key = (v.width.toLong() shl 40) or (v.height.toLong() shl 20) or (v.vignette * 1000f).toLong()
            if (key != darkKey) {
                darkKey = key
                val edge = (v.vignette.coerceIn(0f, 1f) * 255f).toInt() shl 24
                dark.shader = RadialGradient(0f, 0f, 1f, intArrayOf(0, 0, edge), floatArrayOf(0f, 0.3f, 1f),
                    Shader.TileMode.CLAMP)
                dark.isDither = true
            }
            m.setScale(half, half)
            m.postTranslate(cx, cy)
            dark.shader.setLocalMatrix(m)
            canvas.drawPaint(dark)
            ramp(canvas, w, h, v.handRampBottom, true)
            ramp(canvas, w, h, v.handRampTop, false)
        }

        private val rampPaint = Paint()

        private fun ramp(canvas: Canvas, w: Float, h: Float, frac: Float, bottom: Boolean) {
            if (frac <= 0f) return
            val steps = 12  // a few flat strips: no gradient object per frame, and it sits under the cards anyway
            val stripH = frac * h / steps
            for (i in 0 until steps) {
                val x = 1f - (i + 0.5f) / steps  // 1 at the edge of the screen
                rampPaint.color = ((0.65f * x * x * (3f - 2f * x) * 255f).toInt() shl 24)
                val y0 = if (bottom) h - (i + 1) * stripH else i * stripH
                canvas.drawRect(0f, y0, w, y0 + stripH, rampPaint)
            }
        }
    }

    private companion object {
        const val TAG = "SwirlBackground"
        const val ASSET = "shaders/swirl.agsl"
        const val NEVER = -1e9
        const val BLUE = 0
        const val RED = 1
        const val ALERT = 2
        const val GOLD = 3
    }
}
