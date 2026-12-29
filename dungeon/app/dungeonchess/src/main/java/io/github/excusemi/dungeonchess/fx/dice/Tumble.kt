package io.github.excusemi.dungeonchess.fx.dice

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * The die on the felt, in units of its radius (x right, y up the screen, z toward the eye). It turns about the corner or the
 * edge that touches the felt and never slips. When the next corner lands, that one takes over: the turning about it goes on,
 * the rest of the speed is lost, as with a real die on cloth. Too slow to get over the next edge it drops back, rocks and is
 * [still]. [x] and [y] are in screen directions (y down), [sx] and [sy] the size of the screen.
 */
internal class Tumble(var q: Quat, turning: Vec3, speed: Vec3, var x: Double, var y: Double, private val sx: Double, private val sy: Double,
    /** This part of the speed that a new edge would take is kept (wood gives back more than cloth); it never gains any. */ private val keep: Double = 0.0,
    /** Its way bends, rad/s at full speed. */ private val curve: Double = 0.0) {
    private var w = turning
    private var on = IntArray(0)
    var z = 0.0; private set
    var still = false; private set
    /** It had to be pushed back from the edge of the screen. */
    var slipped = false; private set
    var walls = 0; private set
    /** This step: how hard it hit a wall, and how fast it turned onto a next corner. */
    var hitWall = 0.0; private set
    var landed = 0.0; private set

    private fun corner(i: Int) = q.rotate(Icosahedron.vertices[i])
    private fun arm() = -corner(on[0])
    /** Only the height of every corner, from the centre: this is asked at every step. */
    private fun heights(q: Quat, to: DoubleArray) { val a = 2 * (q.x * q.z - q.w * q.y); val b = 2 * (q.y * q.z + q.w * q.x); val c = 1 - 2 * (q.x * q.x + q.y * q.y); for (i in 0 until 12) { val v = Icosahedron.vertices[i]; to[i] = a * v.x + b * v.y + c * v.z } }
    private val h = DoubleArray(12); private val now = DoubleArray(12)
    private var pushed = 0.0

    init { z = height(q); touch(speed, w, (0 until 12).minBy { corner(it).z }); calm() }

    /** A die that rolls on turns no faster than the eye follows. */
    private fun calm() { val a = w.length(); if (keep > 0 && a > FASTEST) w *= FASTEST / a }

    /** The speed of the centre, which follows from the turning alone. */
    val velocity: Vec3 get() = if (still) Vec3.ZERO else w cross arm()

    /** The turning about corner arm [r] that is left of turning [w0] with speed [v0]. */
    private fun about(r: Vec3, v0: Vec3, w0: Vec3): Vec3 { val b = w0 * INERTIA + (r cross v0); return (b + r * ((r dot b) / INERTIA)) * (1 / (INERTIA + (r dot r))) }

    /** Corner [new] is on the felt: which corners hold the die now, and how it turns on. */
    private fun touch(v0: Vec3, w0: Vec3, new: Int) {
        heights(q, now); val low = now[new]
        val t = (listOf(new) + (0 until 12).filter { it != new && now[it] - low < NEAR }).take(3)
        val c = t.map(::corner)
        // The others must rise; one that hardly does falls back at once: then it stands on the edge between the two.
        fun up(w1: Vec3, i: Int, j: Int, least: Double) = c.indices.all { it == i || it == j || (w1 cross (c[it] - c[i])).z > least }
        var most = -1.0; var next = Vec3.ZERO; var hold = t.toIntArray()
        for (i in t.indices) { val w1 = about(-c[i], v0, w0); if (up(w1, i, i, RISE) && w1.length() > most) { most = w1.length(); next = w1; hold = intArrayOf(t[i]) } }
        if (most < 0) for (i in t.indices) for (j in i + 1 until t.size) {
            val u = (c[j] - c[i]).normalized(); val r = -c[i]; val d = r - u * (r dot u)
            val w1 = u * ((u dot (w0 * INERTIA + (r cross v0))) / (INERTIA + (d dot d)))
            if (up(w1, i, j, -1e-6) && w1.length() > most) { most = w1.length(); next = w1; hold = intArrayOf(t[i], t[j]) }
        }
        w = next; on = hold
        if (t.size == 3 && w.length() < STOP) { still = true; w = Vec3.ZERO; q = (Quat.between(q.rotate(Icosahedron.normals[Icosahedron.topFace(q)]), Vec3.UP) * q).normalized(); z = FLAT }
    }

    fun step(dt: Double) {
        hitWall = 0.0; landed = 0.0
        if (still) return
        heights(q, h); for (i in 0 until 12) h[i] += z
        val q0 = q; val r0 = arm()
        // Gravity turns it about what it stands on.
        val turn = if (on.size == 1) {
            val b = (r0 cross Vec3(0.0, 0.0, -GRAVITY)) - (r0 cross (w cross (w cross r0)))
            (b + r0 * ((r0 dot b) / INERTIA)) * (1 / (INERTIA + (r0 dot r0)))
        } else {
            val u = (corner(on[1]) - corner(on[0])).normalized(); val d = r0 - u * (r0 dot u)
            u * ((u dot (r0 cross Vec3(0.0, 0.0, -GRAVITY))) / (INERTIA + (d dot d)))
        }
        w += turn * dt
        if (curve != 0.0) w = Quat.axisAngle(Vec3.UP, -curve * min(1.0, w.length() / 8) * dt).rotate(w)
        w = Vec3(w.x, w.y, w.z * exp(-3.0 * dt)) * exp(-DRAG * dt)
        if (on.size == 2) { val u = (corner(on[1]) - corner(on[0])).normalized(); w = u * (w dot u) }
        q = q0.integrate(w, dt)
        // The first other corner that reaches the felt within this step, and when.
        var first = 1.0; var who = -1
        heights(q, now); val lift = -now[on[0]]
        for (i in 0 until 12) if (i !in on) { val n = lift + now[i]; if (n < 0) { val f = if (h[i] <= 1e-9) 0.0 else h[i] / (h[i] - n); if (f < first || who < 0) { first = f; who = i } } }
        if (who >= 0) q = q0.integrate(w, dt * first)
        val r1 = arm()
        x += r1.x - r0.x; y -= r1.y - r0.y; z = r1.z
        if (who >= 0) { val was = w; landed = w.length(); touch(w cross r1, was, who)
            if (keep > 0 && !still) { val a = w.length(); if (a > 1e-6 && a < landed) /* Too slow for the next edge it settles as any die. */ w *= (a + (landed - a) * keep * ((landed - 2) / 2).coerceIn(0.0, 1.0)) / a }; calm() }
        edges()
    }

    private fun edges() {
        val v = velocity
        val out = Vec3(if (x < 1 && v.x < 0) -1.0 else if (x > sx - 1 && v.x > 0) 1.0 else 0.0, if (y < 1 && v.y > 0) 1.0 else if (y > sy - 1 && v.y < 0) -1.0 else 0.0, 0.0)
        if (out.length() > 0) {
            walls++; hitWall = abs(v dot out)
            val back = Vec3(if (out.x != 0.0) -0.7 * v.x else 0.85 * v.x, if (out.y != 0.0) -0.7 * v.y else 0.85 * v.y, v.z)
            val r = arm(); val rr = r dot r
            val was = w
            touch(back, (r cross back) * (1 / rr) + r * ((r dot was) / rr), on[0])
            // On an edge it cannot always turn that way: then back the way it came.
            if (!still && (velocity dot out) > 0) touch(v * -0.6, was * -0.6, on[0])
        }
        val cx = x.coerceIn(1.0, sx - 1); val cy = y.coerceIn(1.0, sy - 1)
        pushed += abs(cx - x) + abs(cy - y); if (pushed > 0.03) slipped = true
        x = cx; y = cy
    }

    companion object {
        /** Of a solid icosahedron with corners at 1. */
        const val INERTIA = 0.2895
        const val GRAVITY = 34.0
        /** Height of the centre when it lies flat. */
        const val FLAT = 0.794654
        private const val FASTEST = 18.0
        private const val DRAG = 0.3
        private const val STOP = 0.6
        private const val RISE = 0.3
        private const val NEAR = 0.004
        /** How high the centre is when the lowest corner touches the felt. */
        fun height(q: Quat): Double { val a = 2 * (q.x * q.z - q.w * q.y); val b = 2 * (q.y * q.z + q.w * q.x); val c = 1 - 2 * (q.x * q.x + q.y * q.y); return -Icosahedron.vertices.minOf { a * it.x + b * it.y + c * it.z } }
    }
}
