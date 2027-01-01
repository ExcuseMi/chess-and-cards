package io.github.excusemi.dungeonchess.fx.dice

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * The die throws itself ("Roll the die automatically"): one of five ways, never the same twice in a row, each a little different every time.
 * The way is chosen first, the throw is real physics ([DicePhysics]), and of a few throws the one that shows its way best and takes
 * [SHORT] to [LONG] seconds is taken. None of that looks at a number: the result is drawn apart from it, so every number is as likely in every way.
 */
object AutoThrow {
    /** A hard flick that comes back off the far edge; a soft roll; spinning like a top; from the side in a curve; dropped from high up. */
    enum class Style { FLICK, SOFT, SPIN, CURVE, DROP }
    const val SHORT = 1.5; const val LONG = 2.4
    /** The hand that takes it up, frames. */
    private const val WIND = 15
    private const val TRIES = 100

    /** The way of the last throw, whoever threw. */
    private var last: Style? = null
    @Synchronized fun next(random: Random): Style = Style.entries.filter { it != last }.random(random).also { last = it }

    /** The die lies at [x], [y], turned [q]. [clear]: where other dice come to rest. */
    fun plan(style: Style, x: Double, y: Double, q: Quat, table: Table, random: Random, forced: Int? = null, clear: List<Pair<Double, Double>> = emptyList(), /** No longer than this over the choice. */ most: Long = Long.MAX_VALUE): ThrowPlan {
        val from = System.nanoTime()
        var best: ThrowPlan? = null; var least = Double.MAX_VALUE; var k = 0
        // The way it goes stays the same over the tries, so none of them is a rare one.
        val side = if (random.nextBoolean()) 1.0 else -1.0
        while (k++ < TRIES && least > 0.05 && (k == 1 || (System.nanoTime() - from) / 1_000_000 < most)) {
            val i = input(style, x, y, q, table, side, random); val p = DicePhysics.plan(i, table, random, forced); val c = cost(style, p, table, clear)
            if (c < least) { least = c; best = wound(p, x, y, q, i, table) }
        }
        return best!!
    }

    private fun input(s: Style, x: Double, y: Double, q: Quat, t: Table, side: Double, rnd: Random): ThrowInput {
        val r = t.radius; fun n(a: Double, b: Double) = rnd.nextDouble(a, b)
        // Away from whoever sits at the near side; from the far half toward him.
        val away = if (y > t.height / 2) -1.0 else 1.0
        fun go(speed: Double, aside: Double, spin: Double, z: Double, up: Double, fromX: Double = x, fromY: Double = y, curve: Double = 0.0, top: Double = 1.1, lively: Double = 1.0) =
            ThrowInput(fromX.coerceIn(r, t.width - r), fromY.coerceIn(r, t.height - r), sin(aside) * speed * r, away * cos(aside) * speed * r, spin, (Quat.axisAngle(Vec3(n(-1.0, 1.0), n(-1.0, 1.0), 0.3).normalized(), n(0.4, 1.4)) * q).normalized(), z * r, up * r, curve, lively, top)
        return when (s) {
            Style.FLICK -> go(n(19.0, 23.0), side * n(0.04, 0.3), n(-4.0, 4.0), 0.5, n(1.5, 3.0), top = 1.0)
            Style.SOFT -> go(n(7.5, 9.5), side * n(0.1, 0.5), n(-1.0, 1.0), 0.2, n(0.5, 1.5), lively = 0.7)
            Style.SPIN -> go(n(12.0, 15.0), side * n(0.0, 0.4), side * n(17.0, 22.0), 0.6, n(2.0, 3.5))
            // In from the edge of the table, and round to the middle.
            Style.CURVE -> go(n(14.0, 17.0), side * n(-0.1, 0.1), side * n(3.0, 7.0), 0.4, n(1.5, 3.0), fromX = if (side > 0) r * 1.1 else t.width - r * 1.1, fromY = y - away * r * 0.8, curve = -away * side * n(1.0, 1.6))
            Style.DROP -> go(n(6.5, 9.5), side * n(0.0, 0.6), n(-3.0, 3.0), n(3.2, 3.9), n(0.0, 0.8), fromY = y + away * r * 1.5, top = 2.0)
        }
    }

    /** How far [p] is from what its way should look like; 0 is right. About time and place only. */
    private fun cost(s: Style, p: ThrowPlan, t: Table, clear: List<Pair<Double, Double>>): Double {
        val r = t.radius; val sec = p.durationSeconds; val end = p.frames.last(); val tips = p.impacts.filter { it.tip }
        var c = 2 * max(0.0, SHORT - sec) + 2 * max(0.0, sec - LONG) + (if (p.settledNaturally) 0.0 else 9.0)
        // The end is one slow tip: it hangs on an edge for a moment and falls over.
        val slow = if (tips.size < 2) 0 else tips.last().frame - tips[tips.size - 2].frame
        c += max(0, LAST - slow) * 0.02
        // The side that ends on top gets there late, and enough sides have been there before it.
        val tops = p.frames.map { Icosahedron.topFace(it.q) }; val late = tops.size - 1 - tops.indexOfLast { it != tops.last() }
        c += max(0, late - LATE) * 0.02 + max(0, FACES - tops.distinct().size) * 0.1
        // It rolls: this many sides on the table one after the other, as far as there is room.
        val rolled = (p.felt + 1 until tops.size).count { tops[it] != tops[it - 1] }
        c += max(0, (if (t.height < 8 * r) 4 else if (s == Style.SOFT) SOFT else ROLLED) - rolled) * 0.12
        val far = if (p.frames[0].y > t.height / 2) p.frames.minOf { it.y } <= r + 1 else p.frames.maxOf { it.y } >= t.height - r - 1
        val walls = p.impacts.count { !it.floor }
        c += when (s) {
            Style.FLICK -> if (far) 0.0 else 0.6
            Style.SOFT -> 0.3 * walls
            Style.SPIN -> 0.15 * walls
            Style.CURVE -> 0.2 * walls
            Style.DROP -> 0.2 * walls + (if (p.impacts.count { it.floor && !it.tip } >= 2) 0.0 else 0.5)
        }
        for (o in clear) c += max(0.0, 2.7 - kotlin.math.hypot(end.x - o.first, end.y - o.second) / r)
        return c
    }
    /** Frames of the last tip; at most from the last side to rest; sides that were on top. */
    private const val LAST = 13; private const val LATE = 36; private const val FACES = 6
    private const val ROLLED = 10; private const val SOFT = 6

    /** The throw [p] with the hand before it: up from the wood, a little back, and away. */
    private fun wound(p: ThrowPlan, x: Double, y: Double, q: Quat, i: ThrowInput, t: Table): ThrowPlan {
        val z = i.z ?: 0.0; val turn = i.orientation * Quat(q.w, -q.x, -q.y, -q.z); val a = 2 * kotlin.math.acos(turn.w.coerceIn(-1.0, 1.0)); val s = sin(a / 2)
        val axis = if (abs(s) < 1e-6) Vec3.UP else Vec3(turn.x / s, turn.y / s, turn.z / s)
        val wind = (0 until WIND).map { k -> val f = k / WIND.toDouble(); val e = f * f * (3 - 2 * f); val back = sin(PI * f) * -0.03
            Frame((x + (i.x - x) * e + i.vx * back).coerceIn(t.radius, t.width - t.radius), (y + (i.y - y) * e + i.vy * back).coerceIn(t.radius, t.height - t.radius), (Quat.axisAngle(axis, a * e) * q).normalized(), z * e) }
        return ThrowPlan(wind + p.frames, p.impacts.map { it.copy(frame = it.frame + WIND) }, p.result, p.settledNaturally, p.felt + WIND, WIND)
    }
}
