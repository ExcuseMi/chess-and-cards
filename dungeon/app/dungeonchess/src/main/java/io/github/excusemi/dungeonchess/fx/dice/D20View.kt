package io.github.excusemi.dungeonchess.fx.dice

import io.github.excusemi.dungeonchess.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import io.github.excusemi.dungeonchess.fx.Ease
import io.github.excusemi.dungeonchess.fx.FrameLoop
import io.github.excusemi.dungeonchess.fx.Haptics
import io.github.excusemi.dungeonchess.fx.Palette
import io.github.excusemi.dungeonchess.fx.Particles
import io.github.excusemi.dungeonchess.fx.Shake
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine
import io.github.excusemi.dungeonchess.fx.sound.TableSounds
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * A d20 you grab and fling. API: [onResult], [shakeTarget], [forceNext] (demo only).
 * The result is drawn fairly at release; see [DicePhysics].
 */
class D20View(context: Context, skin: String = material) : View(context) {
    companion object {
        /** How fast a die goes that is only touched, radii per second. */
        private const val TAP = 8.0
        /** ivory, obsidian, ember or crystal (art/look/die_<name>.webp). */
        var material = "ivory"
    }
    var onResult: ((Int) -> Unit)? = null
    /** The view to shake on big moments (default: this view). */
    var shakeTarget: View? = null
    /** Demo only: the next throw lands on this number. */
    var forceNext: Int? = null
    /** Middle of the die before the throw, as a part of the height. */
    var startAt = 0.7f
    var startX = 0.5f
    /** Two or three dice (Lucky throw, upgraded cards): these are thrown with [lead], which takes the touches and gives the result when all lie still. */
    var others: List<D20View> = emptyList(); private set
    val second get() = others.firstOrNull()
    private var lead: D20View? = null
    private val group get() = (lead ?: this).let { listOf(it) + it.others }
    fun pair(o: D20View) { others = listOf(o); o.lead = this; startX = 0.29f; o.startX = 0.71f }
    /** Three, a little smaller so that they lie apart. */
    fun three(o: D20View, p: D20View) { others = listOf(o, p); for ((i, d) in group.withIndex()) { if (i > 0) d.lead = this; d.startX = 0.18f + 0.32f * i; d.part = 0.13 } }
    private var held: D20View? = null
    var onRelease: (() -> Unit)? = null
    var onThrow: (() -> Unit)? = null
    val resting get() = state == State.IDLE || state == State.DRAG
    val dieRadius get() = radius.toFloat()
    /** Radius as a part of the smallest side. */
    var part = 0.17
    /** One of several on the table: no light over the whole screen, and only on its turn it can be taken up. */
    var small = false
    var locked = false
    /** Lies there with [n] on top, thrown before. */
    fun lie(n: Int) { forceNext = null; result = n; state = State.DONE; DicePhysics.plan(ThrowInput(x, y, radius * 8, radius * 3, 0.0, q), table(), random, n).frames.last().let { f -> x = f.x; y = f.y; q = f.q; z = 0.0 }; invalidate() }
    private fun layoutTable() {
        radius = min(width, height) * part
        if (state == State.IDLE) { x = width * startX.toDouble(); y = height * startAt.toDouble() }
    }

    private enum class State { IDLE, DRAG, ROLL, DONE }
    private var state = State.IDLE
    private val haptics = Haptics(context)
    private val random = Random(System.nanoTime())

    private var x = 0.0; private var y = 0.0
    /** Height above the felt (pixels): the die arcs, its shadow separates. */
    private var z = 0.0
    private var fingerX = 0.0; private var fingerY = 0.0
    /** Ready faces with number and wear (art/look): 1 to 20 bright in two rows of ten, under them the same faded. */
    private val atlas = android.graphics.BitmapFactory.decodeResource(resources, resources.getIdentifier("die_$skin", "drawable", context.packageName), android.graphics.BitmapFactory.Options().apply { inScaled = false })
    private val atlasPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** Where the die is (for the bot's ghost hand). */
    fun diePoint() = android.graphics.PointF(x.toFloat(), y.toFloat())
    private var q = Quat.axisAngle(Vec3(1.0, 0.4, 0.2), 0.7)
    private var radius = 100.0
    private var plan: ThrowPlan? = null
    private var time = 0.0
    private var impactIdx = 0
    private var hop = 0f

    private var result = 0
    private var resultAge = 0f
    private var flash = 0f
    private var flashColor = Color.WHITE
    private var weakAge = -1f
    private val sparks = Particles()
    private var idleT = 0f

    private val tracker = VelocityTracker.obtain()
    private val history = ArrayDeque<Triple<Float, Float, Long>>()
    private var grabDx = 0.0; private var grabDy = 0.0
    private var downX = 0f; private var downY = 0f; private var moved = false
    private var lastTouchX = 0f; private var lastTouchY = 0f

    private val loop = FrameLoop(this) { dt -> step(dt); isAttachedToWindow }

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = io.github.excusemi.dungeonchess.fx.ui21.U.cinzel(context, 800); textAlign = Paint.Align.CENTER }
    private val misc = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shadowBox = android.graphics.RectF()
    private val shadow = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).drawCircle(64f, 64f, 64f, Paint().apply { shader = RadialGradient(64f, 64f, 64f, intArrayOf(0xD2000000.toInt(), 0xC8000000.toInt(), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP) })
    }
    /** Face lighting in 24 steps, so a rolling die makes no new objects. */
    private val lights = HashMap<Int, android.graphics.LightingColorFilter>()
    private fun lit(b: Float, add: Int): android.graphics.LightingColorFilter {
        val k = (b * 24).toInt(); val a = add / 12
        // Candle light: a little less blue.
        return lights.getOrPut(k * 100 + a) { val v = 255 * k / 24; val w = a * 12; android.graphics.LightingColorFilter(Color.rgb(v, v * 95 / 100, v * 86 / 100), Color.rgb(w, w * 9 / 10, w * 6 / 10)) }
    }
    private val path = Path()
    private val m = Matrix()
    private val dst = FloatArray(6)
    private val atlasSrc = FloatArray(6)
    /** The candle: upper left, warm (art/src/look_dice.py). */
    private val light = Vec3(-0.45, 0.6, 0.66).normalized()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); loop.start() }
    override fun onDetachedFromWindow() { loop.stop(); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        layoutTable()
    }

    private fun table() = Table(width.toDouble(), height.toDouble(), radius, margin = radius * 0.9)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (others.isEmpty()) return handle(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) held = group.minByOrNull { hypot(e.x - it.x, e.y - it.y) }
        return (held ?: this).handle(e)
    }

    private fun handle(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (state == State.ROLL || locked) return false
                if (hypot(e.x - x, e.y - y) > radius * 1.6) return false
                android.util.Log.d("DungeonFx", "d20_press"); state = State.DRAG; result = 0; weakAge = -1f
                grabDx = x - e.x; grabDy = y - e.y; fingerX = x; fingerY = y; downX = e.x; downY = e.y; moved = false
                tracker.clear(); tracker.addMovement(e); history.clear()
                history.addLast(Triple(e.x, e.y, e.eventTime))
                lastTouchX = e.x; lastTouchY = e.y
                SoundEngine.play(Sfx.DICE_PICKUP)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (state == State.DRAG) {
                tracker.addMovement(e); if (hypot(e.x - downX, e.y - downY) > radius * 0.2) moved = true
                history.addLast(Triple(e.x, e.y, e.eventTime))
                while (history.size > 2 && e.eventTime - history.first().third > 140) history.removeFirst()
                val dx = (e.x - lastTouchX).toDouble(); val dy = (e.y - lastTouchY).toDouble()
                q = q.integrate(Vec3(dy / radius, dx / radius, 0.0), 1.0)
                lastTouchX = e.x; lastTouchY = e.y
                fingerX = (e.x + grabDx).coerceIn(radius, width - radius); fingerY = (e.y + grabDy).coerceIn(radius, height - radius)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (state == State.DRAG) {
                tracker.addMovement(e)
                tracker.computeCurrentVelocity(1000)
                var vx = tracker.xVelocity.toDouble(); var vy = tracker.yVelocity.toDouble()
                // A quick flick on a busy screen can come as a press and a release only.
                if (history.size < 2 && e.actionMasked == MotionEvent.ACTION_UP) history.addLast(Triple(e.x, e.y, e.eventTime))
                // Injected or laggy events can leave the tracker near zero: fall back to the recent path.
                if (history.size >= 2) {
                    val a = history.first(); val b = history.last()
                    val dt = (b.third - a.third).coerceAtLeast(8) / 1000.0
                    val hx = (b.first - a.first) / dt; val hy = (b.second - a.second) / dt
                    if (hypot(hx, hy) > hypot(vx, vy)) { vx = hx; vy = hy }
                }
                // Only touched: it rolls gently, away from the side where it lies.
                if (e.actionMasked == MotionEvent.ACTION_UP && !moved && hypot(e.x - downX, e.y - downY) <= radius * 0.2) { val a = random.nextDouble(-0.5, 0.5); vx = sin(a) * radius * TAP; vy = (if (y > height / 2) -1 else 1) * Math.cos(a) * radius * TAP; release(vx, vy, 0.0) }
                else release(vx, vy, curveSpin())
                return true
            }
        }
        return state == State.DRAG
    }

    /** Spin from the bend of the last part of the finger's path: a curved flick spins the die. */
    private fun curveSpin(): Double {
        if (history.size < 3) return 0.0
        val a = history.first(); val b = history.elementAt(history.size / 2); val c = history.last()
        val d1x = b.first - a.first; val d1y = b.second - a.second
        val d2x = c.first - b.first; val d2y = c.second - b.second
        if (hypot(d1x, d1y) < 4 || hypot(d2x, d2y) < 4) return 0.0
        val turn = atan2(d1x * d2y - d1y * d2x, d1x * d2x + d1y * d2y)
        return (-turn * 14.0).coerceIn(-22.0, 22.0)
    }

    /** Throws for the player (Maia, automation): a random strong flick from where the die rests. */
    fun autoThrow() {
        if (state == State.ROLL || state == State.DONE || width == 0) return
        val ang = random.nextDouble(0.0, 2 * Math.PI)
        val speed = radius * random.nextDouble(14.0, 21.0)
        release(Math.cos(ang) * speed, Math.sin(ang) * speed, random.nextDouble(-10.0, 10.0))
        if (state != State.ROLL) release(Math.cos(ang) * speed * 2, Math.sin(ang) * speed * 2, 6.0)
    }

    private var due = false
    /** The die of a player who has it thrown ("Roll the die automatically"), in [wait] ms: one of the ways of [AutoThrow]. That time is for finding a good throw, beside the screen; a finger may still be first. */
    fun throwItself(wait: Long) {
        val all = group; if (due || all.any { it.state != State.IDLE }) return
        if (width == 0 || height == 0) { postDelayed({ throwItself(wait - 50) }, 50); return }
        due = true
        val from = android.os.SystemClock.uptimeMillis(); val most = (wait - 150).coerceAtLeast(100) / all.size
        val t = table(); val force = all.map { it.forceNext }; val rnd = Random(random.nextLong()); val style = AutoThrow.next(rnd); val at = all.map { Triple(it.x, it.y, it.q) }
        Thread {
            val plans = ArrayList<ThrowPlan>(); for ((i, d) in at.withIndex()) plans += AutoThrow.plan(style, d.first, d.second, d.third, t, rnd, force[i], plans.map { p -> p.frames.last().let { e -> e.x to e.y } }, most)
            postDelayed({
                due = false; if (!isAttachedToWindow || state == State.ROLL || state == State.DONE || (all - this).any { it.state != State.IDLE }) return@postDelayed
                // It was taken up and put down, or lies elsewhere now: again, from there.
                if (state != State.IDLE || all.map { Triple(it.x, it.y, it.q) } != at || table() != t) { postDelayed({ throwItself(500) }, 500); return@postDelayed }
                android.util.Log.i("DungeonFx", "d20_itself ${style.name.lowercase()}")
                for ((i, d) in all.withIndex()) { d.forceNext = null; d.plan = plans[i]; d.roll() }
                onRelease?.invoke(); onThrow?.invoke()
            }, (wait - (android.os.SystemClock.uptimeMillis() - from)).coerceAtLeast(0))
        }.start()
    }

    private fun release(vx: Double, vy: Double, spin: Double) {
        val input = DicePhysics.flick(x, y, vx, vy, spin, q, table())
        if (DicePhysics.isTooWeak(input, table())) {
            state = State.IDLE
            weakAge = 0f; android.util.Log.i("DungeonFx", "d20_weak ${vx.toInt()},${vy.toInt()}")
            SoundEngine.play(Sfx.DICE_TOO_WEAK, 0.6f)
            return
        }
        val first = lead ?: this
        plan = DicePhysics.plan(input, table(), random, forceNext).also { forceNext = null }
        roll()
        val gone = arrayListOf(this); for (o in group) if (o !== this) { o.follow(gone, vx, vy, spin); gone += o }
        first.onRelease?.invoke(); first.onThrow?.invoke()
    }

    /** This die leaves the hand with [gone], a little aside, and comes to rest beside them. */
    private fun follow(gone: List<D20View>, vx: Double, vy: Double, spin: Double) {
        val ends = gone.map { it.plan!!.frames.last() }; val force = forceNext; forceNext = null
        plan = (0 until 14).asSequence().map { i ->
            val a = (if (i % 2 == 0) 0.25 else -0.25) * (1 + i / 4.0); val c = Math.cos(a); val s = Math.sin(a)
            table().let { t -> DicePhysics.plan(DicePhysics.flick(x, y, vx * c - vy * s, vx * s + vy * c, -spin, q, t), t, random, force) }
        }.let { l -> var best: ThrowPlan? = null; var far = -1.0
            for (p in l) { val f = p.frames.last(); val d = ends.minOf { hypot(f.x - it.x, f.y - it.y) }; if (d > far) { far = d; best = p }; if (d > radius * 2.7) break }
            best }
        roll()
    }

    private fun roll() {
        away = (plan?.wind ?: 0) == 0; if (away) SoundEngine.play(Sfx.DICE_THROW, 0.6f) else SoundEngine.play(Sfx.DICE_PICKUP)
        plan?.let { android.util.Log.i("DungeonFx", "d20_release result=${it.result} seconds=${"%.2f".format(it.durationSeconds - it.wind / DicePhysics.FPS.toDouble())} faces=${it.facesSeen} floorHits=${it.impacts.count { i -> i.floor }}") }
        time = 0.0; impactIdx = 0
        state = State.ROLL
    }

    /** It has left the hand. */
    private var away = true

    private fun step(dt: Float) {
        idleT += dt
        hop = max(0f, hop - dt * 4)
        flash = max(0f, flash - dt * 2.8f)
        if (weakAge >= 0) { weakAge += dt; if (weakAge > 1.8f) weakAge = -1f }
        sparks.step(dt)
        if (state == State.DRAG) {
            // Follows the finger with a little lag, lifted off the felt, tilting with the motion.
            val k = 1 - Math.pow(0.0005, dt.toDouble())
            val dx = (fingerX - x) * k; val dy = (fingerY - y) * k
            x += dx; y += dy
            z += (radius * 0.9 - z) * k
            q = q.integrate(Vec3(dy / radius * 0.6, dx / radius * 0.6, 0.0), 1.0)
        } else if (state != State.ROLL) z = max(0.0, z - dt * radius * 6)
        val p = plan
        if (state == State.ROLL && p != null) {
            time += dt
            val i = min((time * DicePhysics.FPS).toInt(), p.frames.size - 1)
            val f = p.frames[i]
            x = f.x; y = f.y; q = f.q; z = f.z
            if (!away && i >= p.wind) { away = true; SoundEngine.play(Sfx.DICE_THROW, 0.6f) }
            while (impactIdx < p.impacts.size && p.impacts[impactIdx].frame <= i) {
                val s = p.impacts[impactIdx].strength.toFloat()
                // Edge over edge: a soft tick that fades with the speed.
                if (p.impacts[impactIdx].tip) { TableSounds.hit(0.08f + 0.4f * s); haptics.tick(0.4f * s); impactIdx++; continue }
                TableSounds.hit(0.2f + 0.8f * s, wall = !p.impacts[impactIdx].floor)
                haptics.tick(s)
                hop = max(hop, 0.6f * s)
                impactIdx++
            }
            if (i >= p.frames.size - 1) finish(p.result)
        }
        if (state == State.DONE) resultAge += dt
    }

    private fun finish(n: Int) {
        state = State.DONE
        result = n; resultAge = 0f
        TableSounds.rest()
        haptics.tick(0.5f)
        val all = group
        if (all.size == 1) { effect(n); onResult?.invoke(n); return }
        if (all.any { it.state != State.DONE }) return
        // All lie still: only the best one counts, the others go dark.
        val best = all.maxByOrNull { it.result }!!
        for (d in all) if (d.result != best.result) d.alpha = 0.35f
        best.effect(best.result)
        all[0].onResult?.invoke(best.result)
    }

    private fun effect(n: Int) {
        val target = shakeTarget ?: this
        when (n) {
            20 -> {
                if (!small) flash = 1f; flashColor = Palette.GOLD_PALE
                sparks.burst(x.toFloat(), y.toFloat(), 90, radius.toFloat() * 9, Palette.GOLD, 5f, 1.4f, gravity = 500f, streak = true)
                sparks.burst(x.toFloat(), y.toFloat(), 40, radius.toFloat() * 4, Palette.TORCH, 4f, 1.0f, gravity = 200f)
                SoundEngine.play(Sfx.FX_SPARKLE, 0.8f, 120)
                Shake.shake(target, radius.toFloat() * 0.25f, 500)
                haptics.tick(1f)
            }
            1 -> {
                if (!small) flash = 1f; flashColor = io.github.excusemi.dungeonchess.Meaning.DANGER.screen
                SoundEngine.play(Sfx.FX_CRACK)
                Shake.shake(target, radius.toFloat() * 0.18f, 400)
                haptics.tick(1f)
            }
            else -> Shake.shake(target, radius.toFloat() * 0.06f, 220)
        }
    }

    override fun onDraw(c: Canvas) {
        val r = radius.toFloat()
        val cx = x.toFloat(); val cy = y.toFloat()
        val h = (z / radius).toFloat()
        // Higher is a little bigger (closer to the eye) and drawn up the screen; the shadow stays on the felt,
        // drifts away from the light, shrinks, softens and fades with height.
        val s = r * (1f + 0.12f * h)
        val dy = -h * r * 0.35f
        val off = r * 0.1f + h * r * 0.45f
        val sr = r * (1.05f - 0.18f * h.coerceAtMost(2f))
        val soft = (0.35f + 0.3f * h).coerceAtMost(0.9f)
        // One soft disc, drawn once and scaled: no new shader per frame.
        val half = sr * (1 + soft)
        misc.alpha = (255 / (1 + h)).toInt()
        shadowBox.set(cx + off * 0.8f - half, cy + off - half, cx + off * 0.8f + half, cy + off + half)
        c.drawBitmap(shadow, null, shadowBox, misc)

        drawDie(c, cx, cy + dy, s)

        sparks.draw(c)
        if (flash > 0) { c.drawColor(Color.argb((flash * flash * 170).toInt(), Color.red(flashColor), Color.green(flashColor), Color.blue(flashColor))) }
        if (weakAge >= 0) drawWeak(c)
    }

    private val corners = Array(12) { Vec3(0.0, 0.0, 0.0) }
    private fun drawDie(c: Canvas, cx: Float, cy: Float, s: Float) {
        val top = Icosahedron.topFace(q)
        for (i in 0 until 12) corners[i] = q.rotate(Icosahedron.vertices[i])
        // While it rolls every number is bright; at rest only the thrown one, the others fade.
        val rest = state == State.DONE; val fade = if (rest) Ease.clamp(resultAge / 0.25f) else 0f
        for (f in 0 until 20) {
            val n = q.rotate(Icosahedron.normals[f])
            if (n.z <= 0.02) continue
            val idx = Icosahedron.faces[f]
            path.reset()
            for (k in 0 until 3) {
                val v = corners[idx[k]]
                // Seen from nearby: what is in front is a little bigger.
                val z = 3.6 / (3.6 - v.z) * 0.86
                val px = cx + (v.x * z * s).toFloat(); val py = cy - (v.y * z * s).toFloat()
                dst[2 * k] = px; dst[2 * k + 1] = py
                if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            val b = (0.42 + 0.72 * max(0.0, n dot light) + (if (rest && f == top) 0.10 else 0.0)).toFloat() * 1.05f
            val add = (50 * max(0.0, n dot light).pow(14)).toInt()
            atlasPaint.colorFilter = lit(b.coerceAtMost(1f), add)
            // Mirror-safe: the lower corners of the cell follow the winding on the screen.
            val area = (dst[2] - dst[0]) * (dst[5] - dst[1]) - (dst[4] - dst[0]) * (dst[3] - dst[1])
            if (area > 0) { swap(dst, 2, 4); swap(dst, 3, 5) }
            val save = c.save()
            c.clipPath(path)
            c.drawPath(path, face.apply { color = under })
            face(c, f, false, 1f)
            if (fade > 0f && f != top) face(c, f, true, fade)
            c.restoreToCount(save)
        }
    }
    /** The colour of the material under the picture, so no wood shines through a seam. */
    private val under by lazy { val a = atlas.getPixel(atlas.width / 20, atlas.height / 8 - 40); Color.rgb(Color.red(a) / 2, Color.green(a) / 2, Color.blue(a) / 2) }
    private fun face(c: Canvas, f: Int, faded: Boolean, alpha: Float) {
        val cell = atlas.width / 10f; val ox = f % 10 * cell; val oy = (f / 10 + (if (faded) 2 else 0)) * cell
        atlasSrc[0] = ox + 0.5f * cell; atlasSrc[1] = oy + 0.02f * cell; atlasSrc[2] = ox + 0.02f * cell; atlasSrc[3] = oy + 0.85f * cell; atlasSrc[4] = ox + 0.98f * cell; atlasSrc[5] = oy + 0.85f * cell
        m.setPolyToPoly(atlasSrc, 0, dst, 0, 3)
        atlasPaint.alpha = (255 * alpha).toInt(); c.drawBitmap(atlas, m, atlasPaint); atlasPaint.alpha = 255
    }

    private fun swap(a: FloatArray, i: Int, j: Int) { val t = a[i]; a[i] = a[j]; a[j] = t }

    private fun drawWeak(c: Canvas) {
        val k = weakAge / 1.8f
        val wob = sin(weakAge * 30f) * 12f * (1 - k)
        val text = context.getString(R.string.d20_too_weak)
        big.textSize = width * 0.085f; big.textSize = min(big.textSize, big.textSize * width * 0.94f / big.measureText(text))
        big.color = Palette.TORCH
        big.alpha = (255 * (1 - Ease.inCubic(k))).toInt()
        big.setShadowLayer(18f, 0f, 0f, Palette.TORCH)
        c.drawText(text, width / 2f + wob, height * startAt - radius.toFloat() * 1.8f, big)
        big.clearShadowLayer(); big.alpha = 255
    }
}
