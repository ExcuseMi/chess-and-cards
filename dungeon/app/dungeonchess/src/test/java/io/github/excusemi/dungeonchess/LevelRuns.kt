package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Does a level stay honest, and does the app pick the right help? Series of games drawn from a pool of played ones (cards_elo.sh, help<step>) go through the app's own
 * [Known], [Levels], [Ratings] and slider. Every game of a series is a new draw for the step the app chose, so only the games are borrowed, never the rules.
 * <pool> <older games: scores only> [<fresh games>: a step that was played there comes only from there]
 */
object LevelRuns {
    class Game(val score: Double, val mine: DoubleArray, val n: Int, val his: DoubleArray, val m: Int)
    private val rules by lazy { Rules.parse(File("src/main/assets/rules.json").readText()) }
    /** weak, strong, careless, step */
    data class Cell(val weak: Int, val strong: Int, val careless: Boolean, val step: Int)
    private val games = HashMap<Cell, MutableList<Game>>(); private val scores = HashMap<Cell, MutableList<Double>>()
    private const val A = "a"; private const val B = "b"

    private fun read(pool: File, old: File, fresh: File?) {
        val seen = HashSet<String>(); fun step(w: List<String>) = when (w[2]) { "all" -> 0; "up0" -> 1; "up16" -> 5; "top16" -> 6; else -> if (w[2].startsWith("help")) w[2].drop(4).toInt() else null }
        val again = fresh?.readLines()?.map { it.split(' ') }?.filter { it[0] != "ERROR" }?.map { Triple(it[0], it[1], step(it)) }?.toSet().orEmpty()
        for (f in listOfNotNull(pool, old, fresh)) for (l in f.readLines()) { val w = l.split(' '); if (w[0] == "ERROR" || 'v' !in w[0] || !seen.add(f.name + w.take(4))) continue
            val (a, b) = w[0].split('v').map(String::toInt); val step = step(w) ?: continue; if (f != fresh && Triple(w[0], w[1], step) in again) continue
            for (c in if (w[1] == "NONE") listOf(false, true) else listOf(w[1] == "CARELESS")) { val k = Cell(a, b, c, step); scores.getOrPut(k) { ArrayList() } += w[5].toDouble()
                if (f != old) { val p = w.last().split('|').take(2).map { x -> x.substringBefore(':').toInt() to x.substringAfter(':').split(',').map(String::toDouble).toDoubleArray() }
                    games.getOrPut(k) { ArrayList() } += Game(w[5].toDouble(), p[0].second, p[0].first, p[1].second, p[1].first) } } }
    }
    /** The simulated players look weaker to the finder than people of their level do. So that only the help is measured, the finder is set right for them on games without help: the curve of a side moves [by] points. */
private fun shift(x: DoubleArray, by: Double) = DoubleArray(10) { i -> val at = i - by / 200
        if (at < 0) x[0] + below(x, at) else { val k = kotlin.math.floor(at).toInt().coerceIn(0, 8); x[k] + (x[k + 1] - x[k]) * (at - k) } }
    /** Under the lowest level of the finder: along the parabola through the first six (least squares). */
    private fun below(x: DoubleArray, at: Double): Double { val c = 2.5; val u = DoubleArray(6) { it - c }; val q = DoubleArray(6) { u[it] * u[it] - 17.5 / 6 }
        val b = (0..5).sumOf { u[it] * x[it] } / 17.5; val a = (0..5).sumOf { q[it] * x[it] } / q.sumOf { it * it }; val v = { t: Double -> b * (t - c) + a * (t - c) * (t - c) }; return v(at) - v(0.0) }
    private fun off(l: List<Pair<DoubleArray, Int>>, level: Int): Double { val m = DoubleArray(10) { i -> l.sumOf { it.first[i] } * 6 / l.size }; var a = -600.0; var b = 1500.0
        repeat(40) { val c = (a + b) / 2; if (LevelFit.level(shift(m, c), 6.0) < level) a = c else b = c }; return (a + b) / 2 }
    private fun setRight() { val none = games.filterKeys { it.step == 0 && !it.careless }
        val weak = none.keys.map { it.weak }.distinct().associateWith { w -> off(none.filterKeys { it.weak == w }.values.flatten().map { it.mine to it.n }, w) }
        val strong = none.keys.map { it.strong }.distinct().associateWith { w -> off(none.filterKeys { it.strong == w }.values.flatten().map { it.his to it.m }, w) }
        println("the finder is set right by: weaker side ${weak.mapValues { f(it.value) }}, stronger side ${strong.mapValues { f(it.value) }}")
        for ((k, l) in games) for (i in l.indices) l[i].let { g -> l[i] = Game(g.score, shift(g.mine, weak.getValue(k.weak)), g.n, shift(g.his, strong.getValue(k.strong)), g.m) } }
    private fun List<Double>.sd() = average().let { m -> sqrt(sumOf { (it - m) * (it - m) } / size) }

    /** What the finder says after very many games of this side without any help: where a level ends that nothing disturbs. */
    private fun start(l: List<Pair<DoubleArray, Int>>, level: Int) = JSONObject().put("sums", JSONArray(List(10) { i -> l.map { it.first[i] }.average() / (1 - Levels.FADE) })).put("moves", l.map { it.second }.average() / (1 - Levels.FADE)).put("games", 1 / (1 - Levels.FADE)).put("said", level)

    class Run(val a: IntArray, val b: IntArray, val steps: IntArray, val score: DoubleArray, val num: IntArray, var wrong: Int = 0)
    /** [two] people at one board, else against the computer. [known]: at the right level from the start. [plain]: the slider stays at none (what the finder does without help). */
    private fun series(weak: Int, strong: Int, careless: Boolean, two: Boolean, known: Boolean, n: Int, rnd: Random, pool: (Cell) -> List<Game>, worth: (Cell) -> List<Double>, plain: Boolean = false, first: Int = weak, mode: Mode = Mode.CLASSIC): Run {
        val players = Players("""{"list":[{"id":"$A","name":"A"},{"id":"$B","name":"B"}]}"""); val zero = pool(Cell(weak, strong, careless, 0))
        val sa = start(zero.map { it.mine to it.n }, weak); val sb = start(zero.map { it.his to it.m }, strong); fun all(o: JSONObject) = JSONObject().put("ALL", o).put("CLASSIC", o).put("ALLIES", o)
        var levels = if (known) Levels(JSONObject().put("players", JSONObject().put(A, all(sa)).put(B, all(sb))).toString()) else Levels()
        fun num(id: String, v: Int) = """{"id":"$id","CLASSIC":{"value":$v,"games":20},"ALLIES":{"value":$v,"games":20}}"""
        val ratings = if (known) Ratings("""{"players":[${num(A, first)},${num(B, strong)}]}""") else Ratings()
        val ng = if (two) NewGame(two = true, who1 = A, name1 = "A", who2 = B, name2 = "B", side = Side.WHITE).with(mode) else NewGame(who1 = A, name1 = "A", level = strong, side = Side.WHITE).with(Mode.ALLIES)
        val out = Run(IntArray(n + 1), IntArray(n + 1), IntArray(n + 1), DoubleArray(n + 1), IntArray(n + 1))
        for (i in 0..n) {
            val k = Known(players, ratings, levels)
            out.a[i] = (if (two) k.chess(A, ng.kind) else k.bare(A, ng.kind, rules)) ?: 0; out.b[i] = (if (two) k.chess(B, ng.kind) else null) ?: 0; out.num[i] = ratings.level(A, if (two) Mode.ALLIES else ng.kind) ?: 0
            val e = if (plain) Edge(1, 0) else ng.edge(k, Pairs(), rules); val s = if (plain) ng.build(rules) else ng.build(rules).stronger(rules, k, Pairs(), ng)
            val wrong = e.step > 0 && e.player == 2; if (wrong) out.wrong++; out.steps[i] = if (wrong) -e.step else e.step
            val cell = Cell(weak, strong, careless, if (wrong) 0 else e.step); val g = pool(cell).random(rnd)
            // The stronger one was helped by mistake: nobody played that, so by the curve of the measured table.
            val score = if (wrong) { val p = 1 / (1 + 10.0.pow(0.87 * (strong - weak + rules.helpWorth(e.step, strong)) / 400)); if (rnd.nextDouble() < p) 1.0 else 0.0 } else if (two) g.score else worth(cell).random(rnd)
            out.score[i] = if (wrong) score else worth(cell).average()
            if (i == n) break
            val win = if (score == 0.5) null else if (score == 1.0) PieceColor.WHITE else PieceColor.BLACK
            ratings.count("g$i", s, win, strong, false)
            for ((id, x, m) in listOfNotNull(Triple(A, g.mine, g.n), if (two) Triple(B, g.his, g.m) else null)) { levels.add("g$i", id, s.kind, x, m); levels.found(id, s.kind)?.let { ratings.start(id, it, rules.helpWorth(Helping.CARDS, it)) } }
        }
        return out
    }

    private fun f(x: Double, d: Int = 0) = "%.${d}f".format(Locale.ROOT, x)
    /** Many series; the pool itself is drawn anew [OUTER] times, for the uncertainty that comes from its size. */
    private const val OUTER = 40; private const val RUNS = 50
    private fun many(go: (Random, (Cell) -> List<Game>, (Cell) -> List<Double>) -> Run): List<List<Run>> = (1..OUTER).map { o -> val r = Random(o)
        val p = HashMap<Cell, List<Game>>(); val w = HashMap<Cell, List<Double>>(); val pool = { c: Cell -> p.getOrPut(c) { games[c]?.let { l -> List(l.size) { l.random(r) } } ?: error("no games: $c") } }; val worth = { c: Cell -> w.getOrPut(c) { scores.getValue(c).let { l -> List(l.size) { l.random(r) } } } }
        (1..RUNS).map { go(r, pool, worth) } }
    private fun say(name: String, l: List<List<Run>>, right: Int, right2: Int?, at: List<Int>, number: Int = right) { println(name); val all = l.flatten()
        for (i in at) { fun one(right: Int, v: (Run) -> Int): String { val x = all.map { v(it).toDouble() }; val means = l.map { q -> q.map { v(it).toDouble() }.average() }; val near = l.map { q -> q.count { abs(v(it) - right) <= 100 } * 100.0 / q.size }
                return "${f(x.average())} (± ${f(1.96 * means.sd())}, spread ${f(x.sd())}), within 100: ${f(near.average())} % (± ${f(1.96 * near.sd())})" }
            println("   after %2d: ".format(i) + one(right) { it.a[i] } + (if (all.any { it.num[i] != 0 && it.num[i] != it.a[i] }) " | number " + one(number) { it.num[i] } else "") + (right2?.let { r -> "  | the stronger: " + one(r) { it.b[i] } } ?: "")) }
        val sc = l.map { q -> q.map { it.score.drop(1).average() * 100 }.average() }; val st = all.flatMap { it.steps.drop(1) }
        println("   help: " + st.groupingBy { it }.eachCount().toSortedMap().entries.joinToString { (k, v) -> (if (k < 0) "stronger +${-k}" else "$k") + " ${f(100.0 * v / st.size)} %" } + "; the weaker one scores ${f(sc.average())} % (± ${f(1.96 * sc.sd())})") }

    @JvmStatic fun main(a: Array<String>) { read(File(a[0]), File(a[1]), a.getOrNull(2)?.let(::File))
        println("pool: ${games.filter { !it.key.careless || it.key.step > 0 }.values.sumOf { it.size }} games; scores per cell"); for ((k, v) in scores.toSortedMap(compareBy({ it.careless }, { it.weak }, { it.strong }, { it.step }))) println("   $k ${v.size}: ${f(100 * v.average())} % (± ${f(196 * v.sd() / sqrt(v.size.toDouble()))})")
        println("\nthe finder on one game, and on many: level said - real level")
        for (c in listOf(false, true)) for (w in listOf(800, 1200)) for (step in 0..6) { val g = games.filterKeys { it.weak == w && it.careless == c && it.step == step }.values.flatten(); if (g.isEmpty()) continue
            val s = DoubleArray(10) { i -> g.sumOf { it.mine[i] } * 3 / g.size }; val one = g.filter { it.n >= LevelFit.ENOUGH }.map { LevelFit.level(it.mine, 1.0) - w.toDouble() }
            println("   $w careless $c step $step: ${g.size} games, own moves ${f(g.map { it.n }.average(), 1)}, three games' worth of the average ${LevelFit.level(s, 3.0) - w}, one game ${f(one.average())} (spread ${f(one.sd())}, ${one.size} games)") }
        for (w in listOf(1000, 1200, 1400, 1600)) { val g = games.filterKeys { it.strong == w && !it.careless }.values.flatten(); val one = g.filter { it.m >= 10 }.map { LevelFit.level(it.his, 1.0) - w.toDouble() }; println("   the stronger one $w: ${g.size} games, one game ${f(one.average())} (spread ${f(one.sd())})") }
        setRight(); val at = listOf(10, 20, 30, 60); val pairs = listOf(800 to 1000, 800 to 1200, 1200 to 1400, 1200 to 1600)
        // The right number in Card Chess: the own level and what the cards really give this player (CARDS-ELO.md).
        fun right(w: Int, c: Boolean) = w + if (c) (if (w == 800) 60 else 25) else (if (w == 800) 255 else 220)
        for (c in listOf(false, true)) for ((w, s) in pairs) { val n = "$w against $s, ${if (c) "careless" else "careful"}"; val ok = right(w, c)
            for (from in listOf(w + rules.helpWorth(Helping.CARDS, w), ok)) say("\n[computer, begins at $from, right is $ok] $n", many { r, p, q -> series(w, s, c, false, true, 60, r, p, q, first = from) }, w, null, at, ok)
            for (two in listOf(true, false)) { println("\n[unknown, ${if (two) "two, Classic" else "computer"}] $n"); first(c, w, s, two) } }
        // People are harder to judge than this simulated player: usually 107 off after three games.
        println("\nTHE ERROR OF REAL PEOPLE (usually 107 off after three games, both players)")
        for (c in listOf(false, true)) for ((w, s) in listOf(800 to 1000, 800 to 1200, 1200 to 1400, 1200 to 1600)) { val r = java.util.Random(1); val got = (1..20000).map { val x = (w + 159 * r.nextGaussian()).toInt(); val y = (s + 159 * r.nextGaussian()).toInt(); val e = Edge.advice(rules, if (x <= y) 1 else 2, minOf(x, y), abs(x - y), false); value(w, s, c, e) }
            println("   $w against $s ${if (c) "careless" else "careful"}: ${f(100 * got.average())} % on average, between 45 and 55 % in ${f(100.0 * got.count { it in 0.45..0.55 } / got.size)} %, 40 to 60 in ${f(100.0 * got.count { it in 0.40..0.60 } / got.size)} %") }
    }
    private fun value(w: Int, s: Int, c: Boolean, e: Edge) = if (e.player == 2 && e.step > 0) 1 / (1 + 10.0.pow(0.87 * (s - w + rules.helpWorth(e.step, s)) / 400)) else scores.getValue(Cell(w, s, c, e.step)).average()
    /** The help for the game after the third, and what the weaker one scores with it. */
    private fun first(c: Boolean, w: Int, s: Int, two: Boolean) { val l = many { r, p, q -> series(w, s, c, two, false, 10, r, p, q) }
        for (g in listOf(3, 10)) { val x = l.map { q -> q.map { 100 * it.score[g] }.average() }; val st = l.flatten().map { it.steps[g] }; val near = l.flatten().map { it.a[g].toDouble() }
        println("   game ${g + 1}: his level ${f(near.average())} (spread ${f(near.sd())}, within 100: ${f(100.0 * near.count { abs(it - w) <= 100 } / near.size)} %); he scores ${f(x.average())} % (± ${f(1.96 * x.sd())}); help " + st.groupingBy { it }.eachCount().toSortedMap().entries.joinToString { (k, v) -> "$k ${f(100.0 * v / st.size)} %" }) } }
}
