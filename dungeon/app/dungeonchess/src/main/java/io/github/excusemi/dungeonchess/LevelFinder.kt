package io.github.excusemi.dungeonchess

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * How strong a player is by his own moves (UPGRADES.md, "A new or weaker player"): for ten levels, how likely the network finds the moves he made.
 * Measured with 169 Lichess players (tools/measure/level_from_moves.py): usually 135 off after one game, 107 after three. Pure sums, no screen.
 */
object LevelFit {
    val LEVELS = (600..2400 step 200).toList()
    /** Half moves at the start that everybody knows; own moves of one game at most; so many are needed to say anything. */
    const val SKIP = 6; const val MOST = 30; const val ENOUGH = 10
    /** Before a move is seen: most people are around here, give or take. */
    private const val MIDDLE = 1300.0; private const val WIDE = 500.0
    /** The straight line from what the sums say to what the players really were, after 1, 2 and 3 games. */
    private val LINE = listOf(0.96260 to 63.004, 0.95572 to 63.801, 0.93296 to 90.585)

    /** How likely [move] is for each of [LEVELS], as logarithms; null: there was no choice. */
    fun row(e: Engine, p: ChessPosition, move: ChessMove): DoubleArray? = if (p.legalMoves.size < 2) null else
        DoubleArray(LEVELS.size) { i -> one(e, p, move, i) }
    fun one(e: Engine, p: ChessPosition, move: ChessMove, i: Int): Double = ln((e.analyze(p, LEVELS[i]).moves.firstOrNull { it.first.uci == move.uci }?.second ?: 0f).toDouble().coerceAtLeast(1e-12))

    /** The level the [sums] point to, as the script says it. */
    fun raw(sums: DoubleArray): Double {
        val c = curve(sums); var top = Double.NEGATIVE_INFINITY; val f = (400..2600 step 20).toList()
        val p = f.map { x -> val t = at(x.coerceIn(LEVELS.first(), LEVELS.last()).toDouble()); val z = (x - MIDDLE) / WIDE; c.foldRight(0.0) { a, s -> s * t + a } - z * z / 2 }.onEach { top = maxOf(top, it) }.map { exp(it - top) }
        return f.indices.sumOf { f[it] * p[it] } / p.sum()
    }
    /** The same, put right by what the measured players really were; [games] went into it. */
    fun level(sums: DoubleArray, games: Double): Int = LINE[(games.roundToInt() - 1).coerceIn(0, 2)].let { (a, b) -> (raw(sums) * a + b).roundToInt() }

    /** The level of one game that is going on, from the [rows] of the moves so far; null: too few of them. */
    fun now(rows: List<DoubleArray>): Int? = if (rows.size < ENOUGH) null else level(DoubleArray(LEVELS.size) { i -> rows.sumOf { it[i] } }, 1.0)

    private fun at(level: Double) = (level - 1500) / 900
    /** Least squares, degree 4. */
    private fun curve(y: DoubleArray): DoubleArray {
        val n = 5; val m = Array(n) { DoubleArray(n + 1) }
        for ((i, l) in LEVELS.withIndex()) { val pow = DoubleArray(n); pow[0] = 1.0; for (k in 1 until n) pow[k] = pow[k - 1] * at(l.toDouble())
            for (r in 0 until n) { for (k in 0 until n) m[r][k] += pow[r] * pow[k]; m[r][n] += pow[r] * y[i] } }
        for (k in 0 until n) { val b = (k until n).maxByOrNull { Math.abs(m[it][k]) }!!; val t = m[k]; m[k] = m[b]; m[b] = t
            for (r in 0 until n) if (r != k) { val q = m[r][k] / m[k][k]; for (j in k..n) m[r][j] -= q * m[k][j] } }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }

    /** Which of [moves] (each with the position before it) by [side] tell something: not the first ones of the game, not those in [not] (numbers from 1); [from] half moves were played before. */
    fun <M> own(moves: List<M>, side: (M) -> PieceColor, c: PieceColor, not: Set<Int> = emptySet(), from: Int = 0, choice: (M) -> Boolean): List<M> =
        moves.filterIndexed { i, m -> side(m) == c && from + i >= SKIP && i + 1 !in not && choice(m) }.take(MOST)

    /**
     * The moves of [r] that were not only [c]'s own: with a card's help, an answer of the opening book, a warning, and everything after a move was taken back.
     * Rather one too many than one too few.
     */
    fun helped(r: Replay, lines: List<JSONObject>, c: PieceColor): Set<Int> {
        val out = HashSet<Int>(); var n = 0; var cut = Int.MAX_VALUE; val book = HashMap<Int, List<String>>()
        fun next(k: Int) = (k + 1..k + 2).firstOrNull { it <= r.last && r.mover(it) == c }
        for (l in lines) when (l.optString("k")) {
            "state" -> l.optJSONObject("state")?.let { s ->
                n = (s.optInt("plies", l.optInt("n")) - r.from).coerceAtLeast(0); if (s.optBoolean("tookBack")) cut = minOf(cut, n)
                // A card that goes on for some turns.
                s.optJSONObject(c.name)?.optJSONObject("runs")?.let { if (it.length() > 0) next(n)?.let(out::add) }
            }
            "ev" -> if (l.optString("side") == c.name) when (l.optString("id")) {
                Ev.CARD_PLAY -> if (l.optString("card") !in PURSE) next(n)?.let(out::add)
                "hint_shown" -> next(n)?.let(out::add)
                // The move it is about may be counted already.
                Ev.BLUNDER_GUARD_FIRE, "weighed" -> { next(n)?.let(out::add); if (n in 1..r.last && r.mover(n) == c) out += n }
                "book" -> next(n)?.let { book[it] = l.optString("moves").split(',') }
            }
        }
        for ((k, m) in book) if (r.moves[k - 1].uci in m) out += k
        for ((k, l) in r.cards) if (l.any { it.first == c && it.second.trimEnd('+') !in PURSE }) next(k - 1)?.let(out::add)
        // Made even on the way: only the plain part tells.
        r.even?.let { cut = minOf(cut, it.joined - r.from) }
        if (cut < r.last) out += cut + 1..r.last
        return out
    }
    /** These bring gems, cards or time and say nothing about a move. */
    private val PURSE = listOf(CardType.TREASURE_CHEST, CardType.PAYDAY, CardType.PICK_A_CARD, CardType.BIGGER_POUCH, CardType.UPGRADE, CardType.HOURGLASS).map { it.id }.toSet()

    /** The number of each move of [c] in [r] that counts. */
    fun of(r: Replay, lines: List<JSONObject>, c: PieceColor): List<Int> = if (!tells(r.setup, c)) emptyList() else
        own((1..r.last).toList(), r::mover, c, helped(r, lines, c), r.from) { r.positions[it - 1].legalMoves.size > 1 }
    /** Chess by the rules, by a player of this device, without warnings all the time. */
    fun tells(s: GameSetup, c: PieceColor) = !s.battle && !s.practice && s[c == PieceColor.WHITE].let { it.kind == PlayerKind.HUMAN && it.who.isNotEmpty() && it.help.threats == ThreatHelp.OFF && it.help.guardMax == 0 }
}

/** What the moves of every player say so far, for each kind of game and for all of them together. */
class Levels(text: String? = null) {
    /** [sums] for [LevelFit.LEVELS]; older games weigh less and less. [said]: the level told, null while there is too little. */
    class Found(val sums: DoubleArray, val moves: Double, val games: Double, val said: Int?)
    private val all = LinkedHashMap<String, MutableMap<String, Found>>()
    private val done = LinkedHashSet<String>()

    init { runCatching { JSONObject(text ?: "{}") }.getOrNull()?.let { o ->
        o.optJSONObject("players")?.let { p -> for (id in p.keys()) { val m = LinkedHashMap<String, Found>(); val x = p.optJSONObject(id) ?: continue
            for (k in x.keys()) x.optJSONObject(k)?.let { f -> f.optJSONArray("sums")?.takeIf { it.length() == LevelFit.LEVELS.size }?.let { a -> m[k] = Found(DoubleArray(a.length()) { a.optDouble(it) }, f.optDouble("moves"), f.optDouble("games"), if (f.has("said")) f.optInt("said") else null) } }
            all[id] = m } }
        o.optJSONArray("done")?.let { a -> for (i in 0 until a.length()) done += a.optString(i) } } }

    fun json(): JSONObject = JSONObject().put("done", JSONArray(done.toList())).put("players", JSONObject().also { p -> for ((id, m) in all) p.put(id, JSONObject().also { o ->
        for ((k, f) in m) o.put(k, JSONObject().put("sums", JSONArray(f.sums.toList())).put("moves", f.moves).put("games", f.games).also { x -> f.said?.let { x.put("said", it) } }) }) })

    fun of(who: String, m: Mode?): Found? = all[who]?.get(m?.name ?: ALL)
    /** The level found for [who] in a kind of game; from all his games while that kind has too few. Null: not known yet. */
    fun found(who: String, m: Mode): Int? = if (who.isEmpty()) null else of(who, m)?.said ?: of(who, null)?.said
    fun knows(game: String) = game in done

    /** One game more: the [sums] of [moves] own moves. A game never counts twice. What is told goes at most [STEP] up or down at once. */
    fun add(game: String, who: String, m: Mode, sums: DoubleArray, moves: Int) {
        val key = "$game $who"; if (who.isEmpty() || moves == 0 || !done.add(key)) return
        while (done.size > 40) done.remove(done.first())
        val mine = all.getOrPut(who) { LinkedHashMap() }; val before = mine[ALL]?.said
        for (k in listOf(m.name, ALL)) { val f = mine[k]
            val s = DoubleArray(sums.size) { (f?.sums?.get(it) ?: 0.0) * FADE + sums[it] }; val n = (f?.moves ?: 0.0) * FADE + moves; val g = (f?.games ?: 0.0) * FADE + 1
            val last = f?.said ?: before; val now = if (n < LevelFit.ENOUGH) null else LevelFit.level(s, g)
            mine[k] = Found(s, n, g, if (now == null) f?.said else if (last == null) now else now.coerceIn(last - STEP, last + STEP)) }
    }
    fun drop(who: String) { all.remove(who) }

    companion object {
        private const val ALL = "ALL"
        /** What the games before weigh when one is added: the last six or seven matter. */
        const val FADE = 0.85
        /** Two players that both move this much change the help between them by one step of [Rules.upgradeGap]. */
        const val STEP = 100
        private fun prefs(c: Context) = c.getSharedPreferences("ratings", Context.MODE_PRIVATE)
        fun load(c: Context) = Levels(prefs(c).getString("levels", null))
        fun save(c: Context, l: Levels) { prefs(c).edit().putString("levels", l.json().toString()).apply() }
    }
}

/** Looks at finished games, one position at a time and never in the way of a move. What the app could not finish waits for the next game. */
object LevelFinder {
    /** Somebody waits for the network now: the opponent thinks. */
    @Volatile var busy = false
    private const val WAIT = "levels_wait"
    private val thread by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "level").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } } }
    private fun prefs(c: Context) = c.getSharedPreferences("ratings", Context.MODE_PRIVATE)
    private fun waiting(c: Context) = prefs(c).getString(WAIT, "").orEmpty().split(' ').filter { it.isNotEmpty() }

    /** What was worked out already, so that a game can be looked at while it is played. */
    private val rows = object : LinkedHashMap<String, DoubleArray>() { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, DoubleArray>?) = size > 200 }
    private fun key(p: ChessPosition, m: ChessMove) = p.fen + " " + m.uci
    fun known(p: ChessPosition, m: ChessMove): DoubleArray? = synchronized(rows) { rows[key(p, m)] }
    /** As long as it works it also rests: half of one core pair at most. */
    private fun ask(e: Engine, p: ChessPosition, m: ChessMove): DoubleArray = known(p, m) ?: DoubleArray(LevelFit.LEVELS.size) { i ->
        while (busy || Stockfish.busy) Thread.sleep(100); val t = System.nanoTime(); LevelFit.one(e, p, m, i).also { Thread.sleep(((System.nanoTime() - t) / 1_000_000).coerceIn(1, 1000)) }
    }.also { r -> synchronized(rows) { rows[key(p, m)] = r } }

    /** A move of the game that is played now. */
    fun watch(c: Context, p: ChessPosition, m: ChessMove) { val app = c.applicationContext; if (known(p, m) == null) thread.execute { runCatching { (Engines.get(app) as? Maia)?.let { ask(it, p, m) } } } }

    /** [game] is over and written down ([Tape.end]). */
    fun after(c: Context, game: String) {
        val app = c.applicationContext; prefs(app).edit().putString(WAIT, (waiting(app) - game + game).takeLast(10).joinToString(" ")).apply()
        Tape.writer.execute { thread.execute { for (id in waiting(app)) runCatching { look(app, id) }.onFailure { Log.w("Dungeon", "level", it) } } }
    }

    private fun look(app: Context, id: String) {
        val dir = File(app.filesDir, "replays"); val e = Engines.get(app) as? Maia ?: return; val t = SystemClock.uptimeMillis()
        val got = ArrayList<Triple<String, DoubleArray, Int>>(); val r = Replay.open(dir, id)
        if (r != null) { val lines = runCatching { Tape.read(dir, id) }.getOrNull()
            // Without its lines nobody knows what was help.
            if (lines != null) for (c in PieceColor.entries) { val n = LevelFit.of(r, lines, c); val s = DoubleArray(LevelFit.LEVELS.size)
                for (k in n) ask(e, r.positions[k - 1], r.moves[k - 1]).forEachIndexed { i, x -> s[i] += x }
                if (n.isNotEmpty()) got += Triple(r.setup[c == PieceColor.WHITE].who, s, n.size) } }
        // Written where the numbers of the game are written too.
        Handler(Looper.getMainLooper()).post {
            val p = Players.load(app); val l = Levels.load(app)
            for ((who, s, n) in got) if (p.of(who) != null) { val was = l.found(who, r!!.setup.kind); l.add(id, who, r.setup.kind, s, n)
                // His number moves there: that is said once.
                if (was == null && p.of(who)?.level == null) l.found(who, r.setup.kind)?.let { prefs(app).edit().putBoolean(SAY + who, true).apply() }; Log.i("Dungeon", "level: ${n} own moves, found ${l.found(who, r.setup.kind)}, ${SystemClock.uptimeMillis() - t} ms") }
            if (got.isNotEmpty()) { Levels.save(app, l); Ratings.load(app).let { x -> for ((who, _, _) in got) (p.of(who)?.level ?: l.found(who, r!!.setup.kind))?.let { x.start(who, it, app.rules().helpWorth(Helping.CARDS, it)) }; Ratings.save(app, x) } }
            prefs(app).edit().putString(WAIT, (waiting(app) - id).joinToString(" ")).apply(); found?.invoke()
        }
    }
    private const val SAY = "level_said_"
    /** A level was found for [who] for the first time and nobody has told him yet; true only once. */
    fun news(c: Context, who: String): Boolean = prefs(c).getBoolean(SAY + who, false).also { if (it) prefs(c).edit().remove(SAY + who).apply() }
    /** The end screen hears when a game was looked at. */
    var found: (() -> Unit)? = null
}

/**
 * How strong everybody is, from all there is to know: what was said by hand on his page goes first ([Person.level]).
 * [cards]: for playing against the computer, where his number already has his cards in it. [chess]: without any help, for two players.
 */
class Known(private val players: Players, private val ratings: Ratings, private val levels: Levels) {
    fun hand(who: String): Int? = if (who.isEmpty()) null else players.of(who)?.level
    fun found(who: String, m: Mode): Int? = levels.found(who, m)
    fun cards(who: String, m: Mode): Int? = hand(who) ?: ratings.level(who, m) ?: levels.found(who, m)
    /** [cards] without what the cards give: the slider and the hints add that themselves. A number of real chess has nothing in it, and neither has one of a few games that began at [Ratings.START]. */
    fun bare(who: String, m: Mode, rules: Rules): Int? = hand(who) ?: ratings.level(who, m)?.let { if (m == Mode.ALLIES && ratings.of(who)!!.let { p -> p.begun(m).plus > 0 || p.get(m).games >= Ratings.FIRST }) rules.withoutCards(it) else it } ?: ratings.of(who)?.classic(m) ?: levels.found(who, m)
    /** Mostly his own moves; the results of real chess count for a third once there are enough. Without moves to go by: his number. */
    fun chess(who: String, m: Mode): Int? = hand(who) ?: run {
        val r = ratings.of(who)?.get(if (m == Mode.FREESTYLE) m else Mode.CLASSIC)?.takeIf { it.games >= Ratings.FIRST }?.value; val f = levels.found(who, m)
        if (f == null) r ?: ratings.level(who, m) else if (r == null) f else (2 * f + r) / 3 }

    companion object {
        fun load(c: Context) = Known(Players.load(c), Ratings.load(c), Levels.load(c))
        /** What can be said by hand. */
        val BY_HAND = (300..2400 step 100).toList()
        /** To a round number, as it is told. */
        fun about(level: Int) = ((level + 25) / 50 * 50)
    }
}
