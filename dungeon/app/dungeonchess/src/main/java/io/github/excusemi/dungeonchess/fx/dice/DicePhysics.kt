package io.github.excusemi.dungeonchess.fx.dice

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Where the die is at the moment of release, in screen pixels (y down) and rad/s. */
data class ThrowInput(
    val x: Double, val y: Double,
    val vx: Double, val vy: Double,
    /** Extra spin around the view axis, from the curve of the finger's path. */
    val spin: Double,
    val orientation: Quat,
    /** Height and speed upward at the release, pixels; null: the usual lob of a flick. */
    val z: Double? = null, val vz: Double? = null,
    /** In the air it swerves this much, rad/s. */
    val curve: Double = 0.0,
    /** 0: a throw by finger. Up to 1: a die that rolls on for long over the wood: it keeps more of its turning at every edge, and its turning drives it on at a hit. */
    val lively: Double = 0.0,
    /** Turning forward at the release; 1.1 is about what rolling at this speed has. */
    val top: Double = 1.1,
)

/** The table: a rectangle of [width] x [height] pixels and a die of circumradius [radius] pixels, which ends at least [margin] from the edge. */
data class Table(val width: Double, val height: Double, val radius: Double, val margin: Double = 0.0)

class Frame(val x: Double, val y: Double, val q: Quat, /** Height of the die above the felt, pixels. */ val z: Double = 0.0)

/** A hit on the felt or a wall at [frame] with [strength] 0..1, for sound and haptics. [tip]: it rolled over onto its next edge. */
data class Impact(val frame: Int, val strength: Double, val floor: Boolean = false, val tip: Boolean = false)

class ThrowPlan(
    val frames: List<Frame>,
    val impacts: List<Impact>,
    val result: Int,
    /** False when the die had to be forced to rest at the time limit (should not happen). */
    val settledNaturally: Boolean,
    /** From this frame on it stays on the felt. */
    val felt: Int = 0,
    /** So many frames before the release: a hand takes it up ([AutoThrow]). */
    val wind: Int = 0,
) {
    val durationSeconds get() = frames.size / DicePhysics.FPS.toDouble()
    /** How many different numbers were on top during the roll. */
    val facesSeen get() = frames.map { Icosahedron.topFace(it.q) }.distinct().size
}

/**
 * A d20 thrown onto felt seen from above: it flies in an arc under gravity, bounces 2 to 4 times
 * (restitution 0.35), hits the walls, and then tips edge over edge: on the felt the corner or edge that touches it never
 * slips, so the die only gets on by turning, loses speed with every tip and drops onto a face ([Tumble]).
 *
 * Fair without steering: the throw is simulated to rest first, then the result is drawn uniformly
 * and the face numbering is remapped (a fixed symmetry of the icosahedron applied from the first
 * frame) so the face that physically ends on top carries it. The die is never turned toward a face.
 */
object DicePhysics {
    const val STEP_HZ = 240
    const val FPS = 60
    private const val SUB = STEP_HZ / FPS
    private const val FELT_HZ = 120
    private const val MAX_SECONDS = 4.0
    const val RESTITUTION = 0.35

    /** Below this release speed (in radii per second) a throw does not count. */
    const val MIN_SPEED = 7.0
    const val MAX_SPEED = 30.0

    /** A throw by finger: which way and how hard is the finger's, and it stays low, so that the die rolls over the table instead of turning in the air. A harder flick rolls further. */
    fun flick(x: Double, y: Double, vx: Double, vy: Double, spin: Double, q: Quat, table: Table): ThrowInput {
        val r = table.radius; val speed = hypot(vx, vy) / r; val go = min(speed, MAX_SPEED).let { if (it <= EASY) it else EASY + (it - EASY) * (HARD - EASY) / (MAX_SPEED - EASY) }; val f = if (speed > 0) go / speed else 0.0
        return ThrowInput(x, y, vx * f, vy * f, spin, q, 0.4 * r, (0.14 * go).coerceIn(0.8, 3.0) * r, lively = 0.75 + 0.25 * min(1.0, go / HARD), top = 1.0)
    }
    /** Up to this speed a flick is taken as it is, radii per second; the hardest one becomes [HARD]: faster than that is a blur. */
    private const val EASY = 12.0; private const val HARD = 28.0

    fun isTooWeak(input: ThrowInput, table: Table) = hypot(input.vx, input.vy) / table.radius < MIN_SPEED

    /** The die may end this much turned from upright; the bounce onto the felt may turn its way by [BEND]. */
    private const val CROOKED = 10 * Math.PI / 180
    private const val BEND = 25 * Math.PI / 180

    /**
     * [forced] fixes the result, for demo screenshots and the first throw only; normal play leaves it null. The throw as
     * made may end against an edge or with every number askew: then a slightly different last bounce, or throw, is used. How a number
     * would lie is the same for all twenty, so this chooses no number.
     */
    fun plan(input: ThrowInput, table: Table, random: Random, forced: Int? = null): ThrowPlan {
        fun open(x: Double, y: Double) = minOf(x, table.width - x, y, table.height - y) - table.radius
        fun askew(q: Quat) = Icosahedron.symmetriesTaking(0, Icosahedron.topFace(q)).map { Icosahedron.tilt((q * it).normalized()) }.minBy { abs(it) }
        var best: Sim? = null; var turn = 0.0; var least = Double.MAX_VALUE
        var k = 0
        var flight: Flight? = null
        while (k < 15 * SPILLS && least > 0) {
            // The flight as thrown; of its last bounce, where the edge that strikes decides the way anyway, a few are tried.
            if (k % SPILLS == 0) { val j = k / SPILLS; val a = 0.1 * ((j + 1) / 2) * (if (j % 2 == 0) 1 else -1); val f = 1 - 0.02 * j
                flight = fly(if (j == 0) input else input.copy(vx = (input.vx * cos(a) - input.vy * sin(a)) * f, vy = (input.vx * sin(a) + input.vy * cos(a)) * f), table) }
            val s = roll(flight!!, table, k % SPILLS)
            k++
            val tilt = askew(s.qs.last())
            // Turning the way over the felt with the die keeps every tip true; past an edge of the screen that cannot be.
            val d = if (s.feltWall) 0.0 else tilt.coerceIn(-BEND, BEND)
            val from = s.felt; val c = cos(d); val n = sin(d)
            var out = 0.0; var ex = s.xs.last(); var ey = s.ys.last()
            for (i in from until s.xs.size) { val dx = s.xs[i] - s.xs[from]; val dy = s.ys[i] - s.ys[from]; ex = s.xs[from] + dx * c + dy * n; ey = s.ys[from] - dx * n + dy * c; out = max(out, -open(ex, ey)) }
            val cost = 3 * max(0.0, abs(tilt - d) - CROOKED) + 4 * max(0.0, table.margin - open(ex, ey)) / table.radius + (if (out > 1e-6) 100 + out else 0.0) + (if (s.natural) 0 else 50) + max(0.0, s.xs.size / FPS.toDouble() - (if (input.lively > 0) 2.55 else LONGEST))
            if (cost < least) { least = cost; best = s; turn = d }
        }
        val sim = best!!; val from = sim.felt
        val result = forced ?: random.nextInt(1, 21)
        val b = Icosahedron.symmetriesTaking(Icosahedron.faceOf(result), Icosahedron.topFace(sim.qs.last())).minBy { abs(Icosahedron.tilt((sim.qs.last() * it).normalized())) }
        val c = cos(turn); val n = sin(turn)
        val frames = sim.qs.indices.map { i ->
            val q = (Quat.axisAngle(Vec3.UP, turn * min(1.0, i / max(1, from).toDouble())) * sim.qs[i] * b).normalized()
            if (i <= from) Frame(sim.xs[i], sim.ys[i], q, sim.zs[i])
            else { val dx = sim.xs[i] - sim.xs[from]; val dy = sim.ys[i] - sim.ys[from]; Frame(sim.xs[from] + dx * c + dy * n, sim.ys[from] - dx * n + dy * c, q, sim.zs[i]) }
        }
        return ThrowPlan(frames, sim.impacts, result, sim.natural, from)
    }

    internal class Sim(
        val xs: List<Double>, val ys: List<Double>, val zs: List<Double>, val qs: List<Quat>,
        val impacts: List<Impact>, val natural: Boolean, val felt: Int, val feltWall: Boolean,
    )

    private const val SPILLS = 12
    /** Way of the centre for one radian of rolling, radii. */
    private const val ROLL = 0.85
    /** Of the speed that is lost at the next edge, a lively die keeps this part. */
    private const val KEEP = 0.4
    /** Seconds; a die that leans on the edge of the screen for long is tried again. */
    private const val LONGEST = 2.7

    /** The throw up to the bounce after which it stays on the felt. */
    private class Flight(val xs: List<Double>, val ys: List<Double>, val zs: List<Double>, val qs: List<Quat>, val impacts: List<Impact>,
        val x: Double, val y: Double, val vx: Double, val vy: Double, val q: Quat, val w: Vec3, val step: Int, val lively: Double, val curve: Double)

    /** Plain physics, no result steering. Recorded at [FPS]. */
    private fun fly(input: ThrowInput, table: Table): Flight {
        val r = table.radius
        val dt = 1.0 / STEP_HZ
        val g = 34.0 * r
        // Deterministic per throw, so a plan can be replayed.
        val noise = Random((input.x * 31 + input.y * 17 + input.vx * 7 + input.vy * 3).toLong())
        var x = input.x.coerceIn(r, table.width - r)
        var y = input.y.coerceIn(r, table.height - r)
        var vx = input.vx; var vy = input.vy
        val speed0 = hypot(vx, vy)
        val cap = MAX_SPEED * r
        if (speed0 > cap) { vx *= cap / speed0; vy *= cap / speed0 }
        val speed = min(speed0, cap)
        // Released from the hand: up in the air with a lob that grows with the flick.
        var z = input.z ?: (0.9 * r)
        var vz = input.vz ?: (0.3 * speed).coerceIn(4.0 * r, 10.0 * r)
        var q = input.orientation
        var w = Vec3(vy / r * input.top + noise.nextDouble(-3.0, 3.0), vx / r * input.top + noise.nextDouble(-3.0, 3.0), input.spin + noise.nextDouble(-4.0, 4.0))
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>(); val zs = ArrayList<Double>(); val qs = ArrayList<Quat>()
        val impacts = ArrayList<Impact>()
        var step = 0
        var bounces = 0
        val maxSteps = (MAX_SECONDS * STEP_HZ).toInt()
        fun record() { xs += x; ys += y; zs += z; qs += q }
        record()
        while (step < maxSteps) {
            step++
            run {
                vz -= g * dt
                z += vz * dt
                // It lands on its lowest corner, whichever way it is turned.
                val floor = if (vz < 0) (Tumble.height(q) - Tumble.FLAT) * r else 0.0
                if (vz < 0 && z <= floor) {
                    z = floor
                    val hit = -vz
                    impacts += Impact(xs.size, min(1.0, hit / (9.0 * r)), floor = true)
                    bounces++
                    val hops = if (input.lively > 0) 3 else 4
                    vz = if (hit * RESTITUTION > (1.1 + 0.9 * input.lively) * r && bounces < hops) hit * RESTITUTION else 0.0
                    // Felt friction at the hit, and the edge that strikes first kicks the tumble.
                    val l = input.lively; val slow = 0.88 + 0.08 * l
                    // Turning faster than it goes, it is driven on; slower, held back.
                    vx = vx * slow + 0.3 * l * (w.y * r * ROLL - vx); vy = vy * slow + 0.3 * l * (w.x * r * ROLL - vy)
                    val kick = hit / r * 0.35
                    w = Vec3(w.x * 0.6 + vy / r * 0.5 + noise.nextDouble(-kick, kick),
                        w.y * 0.6 + vx / r * 0.5 + noise.nextDouble(-kick, kick),
                        w.z * 0.8 + noise.nextDouble(-kick, kick) * 0.5)
                }
            }
            if (input.curve != 0.0 && bounces == 0) { val c = cos(input.curve * dt); val s = sin(input.curve * dt); val t = vx * c - vy * s; vy = vx * s + vy * c; vx = t }
            x += vx * dt; y += vy * dt
            var hit = 0.0
            if (x < r) { x = r; hit = maxOf(hit, -vx); vy *= 0.85; vx = -vx * 0.7; w = w.copy(z = w.z - vy / r * 0.35) }
            if (x > table.width - r) { x = table.width - r; hit = maxOf(hit, vx); vy *= 0.85; vx = -vx * 0.7; w = w.copy(z = w.z + vy / r * 0.35) }
            if (y < r) { y = r; hit = maxOf(hit, -vy); vx *= 0.85; vy = -vy * 0.7; w = w.copy(z = w.z + vx / r * 0.35) }
            if (y > table.height - r) { y = table.height - r; hit = maxOf(hit, vy); vx *= 0.85; vy = -vy * 0.7; w = w.copy(z = w.z - vx / r * 0.35) }
            if (hit > 0.5 * r) impacts += Impact(xs.size, min(1.0, hit / (20 * r)))

            w = w * exp(-0.15 * dt)
            q = q.integrate(w, dt)
            if (step % SUB == 0) record()
            if (vz == 0.0) break
        }
        return Flight(xs, ys, zs, qs, impacts, x, y, vx, vy, q, w, step, input.lively, input.curve)
    }

    /** From the last bounce of [f] on: over the felt, corner by corner. [spill]: which of the slightly different bounces. */
    private fun roll(f: Flight, table: Table, spill: Int): Sim {
        val r = table.radius; val rnd = Random(spill)
        val xs = ArrayList(f.xs); val ys = ArrayList(f.ys); val zs = ArrayList(f.zs); val qs = ArrayList(f.qs); val impacts = ArrayList(f.impacts)
        val wide = if (spill == 0) 0.0 else 1.0
        // A later one goes slower and more toward the middle of the table: that is about the place, never about a face.
        val much = spill / (SPILLS - 1.0); val b = 1 - rnd.nextDouble(0.0, 0.1 + 0.4 * much) * wide; val vx = f.vx / r * b; val vy = -f.vy / r * b
        val mid = Vec3(vx, vy, 0.0).let { v -> val m = Vec3(table.width / 2 - f.x, f.y - table.height / 2, 0.0); atan2((v cross m).z, v dot m) }
        val a = (rnd.nextDouble(-0.25, 0.25) + mid.coerceIn(-1.2, 1.2) * much * rnd.nextDouble(0.5, 1.0)) * wide
        val w = f.w + Vec3(rnd.nextDouble(-2.0, 2.0), rnd.nextDouble(-2.0, 2.0), rnd.nextDouble(-1.0, 1.0)) * wide
        val t = Tumble(f.q, w, Vec3(vx * cos(a) - vy * sin(a), vx * sin(a) + vy * cos(a), 0.0), f.x / r, f.y / r, table.width / r, table.height / r, KEEP * f.lively, if (f.lively > 0) f.curve else 0.0)
        val dt = 1.0 / FELT_HZ; val sub = FELT_HZ / FPS
        var step = 0; var lastTip = -1.0; val most = ((MAX_SECONDS - f.step / STEP_HZ.toDouble()) * FELT_HZ).toInt()
        while (step < most && !t.still && t.walls < 3 && !t.slipped) {
            step++
            t.step(dt)
            if (t.hitWall > 0.5) impacts += Impact(xs.size, min(1.0, t.hitWall / 20))
            if (t.landed > 0 && step * dt - lastTip > 0.07) { impacts += Impact(xs.size, min(1.0, t.landed / 12), floor = true, tip = true); lastTip = step * dt }
            if (step % sub == 0 || t.still) { xs += t.x * r; ys += t.y * r; zs += (t.z - Tumble.FLAT) * r; qs += t.q }
        }
        return Sim(xs, ys, zs, qs, impacts, t.still && !t.slipped, f.xs.size, t.walls > 0)
    }
}
