package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.dice.AutoThrow
import io.github.excusemi.dungeonchess.fx.dice.DicePhysics
import io.github.excusemi.dungeonchess.fx.dice.Icosahedron
import io.github.excusemi.dungeonchess.fx.dice.Quat
import io.github.excusemi.dungeonchess.fx.dice.Table
import io.github.excusemi.dungeonchess.fx.dice.ThrowInput
import io.github.excusemi.dungeonchess.fx.dice.ThrowPlan
import io.github.excusemi.dungeonchess.fx.dice.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class DiceTest {
    /** The whole screen of the Evo: lively, over in time, at rest in the open with the number upright, and fair. */
    @Test fun rollsOverTheWholeScreen() {
        val r = 720 * 0.17; val table = Table(720.0, 1920.0, r, margin = r * 0.9)
        val rnd = Random(7)
        val counts = IntArray(21); val durs = ArrayList<Double>(); val faces = ArrayList<Int>(); val far = ArrayList<Double>(); var walls = 0
        repeat(400) { n ->
            val a = rnd.nextDouble(0.0, 6.28); val sp = r * rnd.nextDouble(9.0, 30.0)
            val q = Quat.axisAngle(Vec3(rnd.nextDouble(-1.0, 1.0), rnd.nextDouble(-1.0, 1.0), 1.0).normalized(), rnd.nextDouble(0.0, 6.0))
            val y0 = if (n % 2 == 0) 1344.0 else 576.0
            val p = DicePhysics.plan(DicePhysics.flick(360.0, y0, Math.cos(a) * sp, Math.sin(a) * sp, 0.0, q, table), table, rnd)
            val e = p.frames.last()
            assertEquals(p.result, Icosahedron.numbers[Icosahedron.topFace(e.q)])
            assertEquals("nearly upright", 0.0, Icosahedron.tilt(e.q), 0.26); assertTrue(p.settledNaturally); rolls(p, r, 0.08)
            for (f in p.frames) assertTrue("on the screen", f.x >= r - 1e-6 && f.x <= 720 - r + 1e-6 && f.y >= r - 1e-6 && f.y <= 1920 - r + 1e-6)
            assertTrue("not at an edge: ${e.x.toInt()},${e.y.toInt()}", e.x >= r * 1.85 && e.x <= 720 - r * 1.85 && e.y >= r * 1.85 && e.y <= 1920 - r * 1.85)
            counts[p.result]++; durs += p.durationSeconds; faces += p.facesSeen; walls += p.impacts.count { !it.floor }
            far += p.frames.maxOf { it.y } - p.frames.minOf { it.y }
        }
        durs.sort(); faces.sort(); far.sort()
        println("full screen: seconds p10 ${durs[40]} p50 ${durs[200]} p90 ${durs[360]} max ${durs.last()}; faces p10 ${faces[40]}; way up and down p50 ${far[200].toInt()} p90 ${far[360].toInt()}; edges hit ${walls / 400.0} a throw")
        assertTrue(durs[40] >= 1.1 && durs[360] <= 2.8); assertTrue(faces[40] >= 6)
        assertTrue((1..20).all { counts[it] in 8..35 })
    }

    /** The finger decides: harder is further, longer and over more sides; the way is the finger's, no throw takes longer than 2.6 s, and every number is as likely. */
    @Test fun aHarderFlickRollsFurther() {
        val r = 122.4; val t = Table(720.0, 1920.0, r, r * 0.9); val rnd = Random(4); val all = IntArray(21); val mid = ArrayList<Triple<Double, Double, Int>>()
        for (speed in listOf(8.0, 14.0, 27.0)) { val way = ArrayList<Double>(); val secs = ArrayList<Double>(); val sides = ArrayList<Int>()
            repeat(400) { val a = rnd.nextDouble(-0.4, 0.4); val p = DicePhysics.plan(DicePhysics.flick(360.0, 1536.0, Math.sin(a) * speed * r, -Math.cos(a) * speed * r, 0.0, Quat.axisAngle(Vec3(1.0, 0.4, 0.2).normalized(), rnd.nextDouble(0.0, 6.0)), t), t, rnd)
                assertTrue(p.settledNaturally); rolls(p, r, 0.08); all[p.result]++; secs += p.durationSeconds; way += p.frames.zipWithNext().sumOf { (a, b) -> hypot(b.x - a.x, b.y - a.y) } / r
                p.frames.map { Icosahedron.topFace(it.q) }.let { l -> sides += (p.felt + 1 until l.size).count { l[it] != l[it - 1] } }
                p.frames[6].let { assertTrue("goes where the finger sent it", Math.abs(Math.atan2(it.x - 360, 1536 - it.y) - a) < 0.6) } }
            way.sort(); secs.sort(); sides.sort(); mid += Triple(way[200], secs[200], sides[200]); println("finger at $speed: %.1f radii, %.2f s (longest %.2f), ${sides[200]} sides on the table".format(way[200], secs[200], secs.last())); assertTrue("${secs[392]} ${secs.last()}", secs[392] <= 2.6 && secs.last() <= 2.8) }
        for ((a, b) in mid.zipWithNext()) { assertTrue("$mid", b.first > a.first * 1.3 && b.second > a.second && b.third > a.third) }
        val want = all.sum() / 20.0; val chi = all.drop(1).sumOf { (it - want) * (it - want) / want }; println("finger: chi square $chi"); assertTrue(chi < 43.8)
    }

    /** Before an opponent the die had only his table (about 1300 high); on the whole screen a throw still ends in time (it took 1.95 s, 2.7 s at most, before the die rolled on), and it reaches the far edge. */
    @Test fun theWholeScreenIsNotSlower() {
        fun run(top: Double): Triple<Double, Double, Double> { val rnd = Random(11); val h = 1920 - top; val d = ArrayList<Double>(); var end = 0
            repeat(600) { n -> val r = 122.4; val a = -Math.PI / 2 + rnd.nextDouble(-0.9, 0.9); val sp = r * rnd.nextDouble(8.0, 30.0); val y0 = (if (n % 4 == 0) 0.3 else 0.7) * (1920 - TOP) + TOP - top
                val p = Table(720.0, h, r, r * 0.9).let { t -> DicePhysics.plan(DicePhysics.flick(360.0, y0, Math.cos(a) * sp, Math.sin(a) * sp, 0.0, Quat.axisAngle(Vec3(rnd.nextDouble(-1.0, 1.0), 0.4, 1.0).normalized(), rnd.nextDouble(0.0, 6.0)), t), t, rnd) }
                d += p.durationSeconds; if (p.frames.any { it.y <= r + 1 }) end++; assertTrue(p.settledNaturally) }
            d.sort(); return Triple(d[300], d.last(), end / 600.0) }
        val was = run(TOP); val now = run(0.0); println("table before an opponent (median s, longest s, reach the far edge): $was, whole screen: $now")
        assertTrue("$was -> $now", now.first <= 2.1 && now.second <= 2.6); assertTrue(now.third > 0.05)
    }
    private companion object { const val TOP = 620.0 }

    /** On the felt the centre only gets on by turning about the corner that touches it, and a die that lies flat is still. */
    private fun rolls(p: ThrowPlan, r: Double, /** Within one frame; spinning fast, the corner that lands and the one that leaves are a little further apart. */ most: Double = 0.06) {
        var sum = 0.0
        for (k in p.felt until p.frames.size - 1) {
            val f = p.frames[k]; val g = p.frames[k + 1]; val a = Icosahedron.vertices.map { f.q.rotate(it) }; val b = Icosahedron.vertices.map { g.q.rotate(it) }
            val low = a.minOf { it.z } + 0.08; val next = b.minOf { it.z } + 0.08
            val slip = (0 until 12).filter { a[it].z < low || b[it].z < next }.minOf { hypot((g.x - f.x) / r + b[it].x - a[it].x, -(g.y - f.y) / r + b[it].y - a[it].y) }
            assertTrue("slips $slip at $k", slip < most); sum += slip
            assertEquals("a corner on the felt", -a.minOf { it.z }, f.z / r + 0.794654, 0.01)
            val top = Icosahedron.normals[Icosahedron.topFace(f.q)]
            if (f.q.rotate(top).z > 0.999999 && g.q.rotate(top).z > 0.999999) { assertTrue("glides while flat", hypot(g.x - f.x, g.y - f.y) / r < 0.003); assertEquals("turns while flat", Icosahedron.tilt(f.q), Icosahedron.tilt(g.q), 0.003) }
        }
        assertTrue(sum / (p.frames.size - p.felt) < 0.006)
        for ((x, y) in p.impacts.filter { it.tip }.zipWithNext()) assertTrue("ticks apart", y.frame - x.frame >= 4)
    }

    /** The die that rolls by itself: every way looks like itself, rolls over many sides on the table in 1.5 to 2.5 seconds, ends with a slow tip, and is as fair as any throw. */
    @Test fun everyWayItRollsByItself() {
        for ((name, table) in listOf("whole screen" to Table(720.0, 1920.0, 122.4, 110.0), "beside another" to Table(720.0, 440.0, 118.8, 107.0))) {
            val big = table.height > 1000; val all = IntArray(21); val rnd = Random(5)
            for (style in AutoThrow.Style.entries) {
                val n = if (big) 400 else 20; val counts = IntArray(21); val secs = ArrayList<Double>(); val last = ArrayList<Int>(); var far = 0; var walls = 0; var bounces = 0; val high = ArrayList<Double>(); val spin = ArrayList<Double>(); val way = ArrayList<Double>(); var ms = 0L; val bend = ArrayList<Double>(); val late = ArrayList<Int>(); val faces = ArrayList<Int>(); val sides = ArrayList<Int>(); val rolled = ArrayList<Double>()
                repeat(n) { k ->
                    val y0 = if (big) (if (k % 4 == 0) 0.45 else 0.8) * 1920 else 220.0; val q = Quat.axisAngle(Vec3(1.0, 0.4, 0.2), rnd.nextDouble(0.0, 6.0))
                    val t0 = System.nanoTime(); val p = AutoThrow.plan(style, 360.0, y0, q, table, rnd); ms += System.nanoTime() - t0
                    val e = p.frames.last(); val r = table.radius
                    assertEquals(p.result, Icosahedron.numbers[Icosahedron.topFace(e.q)]); assertTrue(p.settledNaturally); rolls(p, r, 0.08)
                    for (f in p.frames) assertTrue("on the screen", f.x >= r - 1e-6 && f.x <= 720 - r + 1e-6 && f.y >= r - 1e-6 && f.y <= table.height - r + 1e-6)
                    // No jump between the hand and the throw, nor anywhere else.
                    assertTrue("starts where it lies", hypot(p.frames[0].x - 360, p.frames[0].y - y0) < 1); for ((a, b) in p.frames.zipWithNext()) assertTrue("jumps ${hypot(a.x - b.x, a.y - b.y) / r}", hypot(a.x - b.x, a.y - b.y) < r * 0.6 && Math.abs(a.z - b.z) < r * 0.6)
                    p.frames.map { Icosahedron.topFace(it.q) }.let { t -> late += t.size - 1 - t.indexOfLast { it != t.last() }; faces += t.distinct().size; sides += (p.felt + 1 until t.size).count { t[it] != t[it - 1] } }
                    rolled += p.frames.drop(p.felt).zipWithNext().sumOf { (a, b) -> hypot(b.x - a.x, b.y - a.y) } / r
                    counts[p.result]++; all[p.result]++; secs += p.durationSeconds - p.wind / 60.0; val tips = p.impacts.filter { it.tip }; if (tips.size > 1) last += tips.last().frame - tips[tips.size - 2].frame
                    val flown = p.frames.subList(p.wind, p.felt); if (p.frames.minOf { it.y } <= r + 1) far++; walls += p.impacts.count { !it.floor }; bounces += p.impacts.count { it.floor && !it.tip }; high += p.frames.maxOf { it.z } / r; way += p.frames.maxOf { it.y } - p.frames.minOf { it.y }
                    spin += flown.zipWithNext().sumOf { (a, b) -> (b.q * a.q.conj()).let { d -> 2 * d.z * Math.signum(d.w) } }.let(Math::abs)
                    val a = flown.first(); val m = flown[flown.size / 2]; val z = flown.last(); val l = hypot(z.x - a.x, z.y - a.y); bend += if (l < 1) 0.0 else Math.abs((m.x - a.x) * (z.y - a.y) - (m.y - a.y) * (z.x - a.x)) / l / r
                }
                secs.sort(); last.sort(); high.sort(); spin.sort(); way.sort(); bend.sort(); late.sort(); faces.sort(); sides.sort(); rolled.sort()
                println("$name $style: rolls over p10 ${sides[n / 10]} p50 ${sides[n / 2]} sides on the table, %.1f radii".format(rolled[n / 2]))
                println("$name $style: s p2 %.2f p50 %.2f p98 %.2f; last tip p10 ${last[last.size / 10]} p50 ${last[last.size / 2]}; far edge ${far * 100 / n}%%; walls ${walls / n.toDouble()} bounces ${bounces / n.toDouble()} high %.1f spin %.1f way ${way[n / 2].toInt()} bend %.2f; number on top p50 ${late[n / 2]} p90 ${late[n * 9 / 10]} frames before rest; sides p10 ${faces[n / 10]} p50 ${faces[n / 2]}; ${ms / n / 1000000} ms; numbers ${counts.drop(1).min()}..${counts.max()}".format(secs[n / 50], secs[n / 2], secs[n - 1 - n / 50], high[n / 2], spin[n / 2], bend[n / 2]))
                if (big) { assertTrue("$style tumbles", faces[n / 10] >= 5 && late[n / 2] <= 38); assertTrue("$style rolls", sides[n / 2] >= (if (style == AutoThrow.Style.SOFT || style == AutoThrow.Style.DROP) 6 else 9)); assertTrue(secs[n / 50] >= 1.4 && secs[n / 2] in 1.5..2.5 && secs[n - 1 - n / 50] <= 2.7); assertTrue(counts.drop(1).all { it in 6..38 }) }
            }
            val want = all.sum() / 20.0; val chi = all.drop(1).sumOf { (it - want) * (it - want) / want }; println("$name: chi square $chi"); assertTrue(chi < 43.8)
        }
    }
    @Test fun neverTheSameWayTwice() {
        val rnd = Random(1); val l = List(5000) { AutoThrow.next(rnd) }; for ((a, b) in l.zipWithNext()) assertTrue(a != b); for (s in AutoThrow.Style.entries) assertTrue(l.count { it == s } in 850..1150)
    }

    @Test fun theFirstThrowCanBeForced() {
        val table = Table(720.0, 1920.0, 122.0, 110.0); val rnd = Random(3)
        for (n in 1..20) assertEquals(n, DicePhysics.plan(ThrowInput(360.0, 1344.0, 900.0, -1500.0, 0.0, Quat.axisAngle(Vec3(0.3, 1.0, 0.2).normalized(), 1.0)), table, rnd, n).result)
    }
}
