package io.github.excusemi.dungeonchess

import android.content.Context
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** One puzzle of Lichess (tools/puzzles.py): in [fen] the other side plays the first of [moves], then it is the player's turn. [kinds]: letters of [Kind]. */
class Puzzle(val id: String, val fen: String, val moves: List<String>, val level: Int, val kinds: String) {
    /** What it is called afterwards: the most telling of its kinds. */
    val kind get() = Kind.entries.firstOrNull { it.letter in kinds }
    companion object {
        fun parse(line: String): Puzzle? = line.split(',').takeIf { it.size == 5 }?.let { (id, fen, moves, level, kinds) -> Puzzle(id, "$fen 0 1", moves.split(' '), level.toIntOrNull() ?: return null, kinds) }
    }
}

/** In the order of what says most about a puzzle; [first]: on the page itself, the others under "More kinds". [fen], [files] and [ranks]: its small picture, with an arrow or a red square. */
enum class Kind(val letter: Char, val first: Boolean, val fen: String, val left: Int, val top: Int, val arrows: List<String>, val red: String? = null) {
    BACK('b', false, "4R1k1/5ppp/8/8/8/8/8/8", 4, 0, emptyList(), "g8"),
    DISCOVERED('d', false, "8/8/3q4/8/5N2/3R4/8/8", 2, 2, listOf("d3d6")),
    FORK('f', true, "8/8/2r1k3/8/3N4/8/8/8", 2, 2, listOf("d4c6", "d4e6")),
    PIN('p', true, "8/8/4k3/4n3/8/4R3/8/8", 2, 2, listOf("e3e5")),
    SKEWER('s', true, "8/8/8/R1kq4/8/8/8/8", 0, 2, listOf("a5c5")),
    TRAPPED('t', false, "8/8/8/8/8/1P6/b1P5/2K5", 0, 4, emptyList(), "a2"),
    LURE('l', false, "6k1/5pp1/8/7R/8/8/8/8", 4, 0, listOf("h5h8")),
    SACRIFICE('x', false, "6k1/5ppp/8/5B2/8/8/8/8", 4, 0, listOf("f5h7")),
    PROMOTION('q', false, "8/3P4/5k2/8/8/8/8/8", 2, 0, listOf("d7d8")),
    HANGING('h', true, "8/8/8/3n4/8/1B6/8/8", 1, 2, listOf("b3d5")),
    MATE('m', true, "6k1/6Q1/5P2/8/8/8/8/8", 4, 0, emptyList(), "g8"),
    ENDGAME('e', true, "8/8/3k4/8/3PK3/8/8/8", 2, 2, emptyList());
    val key get() = name.lowercase()
    companion object { /** As the page shows them. */ val PAGE = listOf(FORK, PIN, SKEWER, MATE, HANGING, ENDGAME); val MORE = entries.filter { !it.first } }
}

/** How far a player is: his level, what he solved and what he missed. */
class PuzzleState(text: String? = null, /** Where he begins. */ begin: Int = BEGIN) {
    var level = begin.coerceIn(LOW, HIGH); private set
    /** So many counted for the level. */
    var count = 0; private set
    /** So many seen, of any sort. */
    private var turn = 0
    private val done = LinkedHashSet<String>()
    /** id, level and when: they come back. */
    private val missed = LinkedHashMap<String, Pair<Int, Int>>()
    /** One that is over: [free]: without a hint and without knowing the kind, [after]: his level then. */
    data class Past(val id: String, val of: Int, val kinds: String, val good: Boolean, val free: Boolean, val after: Int, val time: Long)
    /** The last [KEEP], the oldest first. */
    val log = ArrayList<Past>()
    /** Where the line of his level begins. */
    var began = level; private set
    /** Every time one was missed. */
    var wrong = 0; private set
    val solved get() = done.size
    /** Of every hundred of a kind, how many he solved by himself; the one he does least well first. Only what was met [ENOUGH] times. */
    fun strength(): List<Pair<Kind, Int>> = Kind.entries.mapNotNull { k -> log.filter { it.free && k.letter in it.kinds }.takeIf { it.size >= ENOUGH }?.let { l -> k to l.count { it.good } * 100 / l.size } }.sortedBy { it.second }
    /** His level after every one that counted, the beginning first. */
    fun line(): List<Int> = (if (log.size < KEEP) listOf(began) else emptyList()) + log.map { it.after }
    val waiting get() = missed.size

    init { runCatching { JSONObject(text ?: "") }.getOrNull()?.let { o ->
        level = o.optInt("level", level); count = o.optInt("count"); began = o.optInt("began", level); wrong = o.optInt("wrong"); turn = o.optInt("turn"); o.optString("done").split(' ').filterTo(done) { it.isNotEmpty() }
        o.optJSONArray("missed")?.let { a -> for (i in 0 until a.length()) a.getJSONArray(i).let { missed[it.getString(0)] = it.getInt(1) to it.getInt(2) } }
        o.optJSONArray("log")?.let { a -> for (i in 0 until a.length()) a.getJSONArray(i).let { log += Past(it.getString(0), it.getInt(1), it.getString(2), it.getInt(3) and 1 == 1, it.getInt(3) and 2 == 2, it.getInt(4), it.getLong(5)) } } } }
    fun json(): String = JSONObject().put("level", level).put("count", count).put("began", began).put("wrong", wrong).put("turn", turn).put("done", done.joinToString(" "))
        .put("missed", JSONArray(missed.map { (id, m) -> JSONArray().put(id).put(m.first).put(m.second) }))
        .put("log", JSONArray(log.map { JSONArray().put(it.id).put(it.of).put(it.kinds).put((if (it.good) 1 else 0) + (if (it.free) 2 else 0)).put(it.after).put(it.time) })).toString()

    /** The next one out of [book] near his level, of [kind] if he practises one; one that he missed comes back after [LATER] others. [not]: the one that is there now. */
    fun next(book: (Int) -> List<Puzzle>, kind: Kind?, random: kotlin.random.Random, not: String? = null): Puzzle? {
        fun fits(p: Puzzle) = p.id != not && (kind == null || kind.letter in p.kinds)
        for ((id, m) in missed) if (turn - m.second >= LATER) book(band(m.first)).firstOrNull { it.id == id && fits(it) }?.let { return it }
        var wide = NEAR
        while (wide < 4 * HIGH) { val l = (band(level - wide)..band(level + wide)).flatMap(book).filter { abs(it.level - level) <= wide && it.id !in done && it.id !in missed && fits(it) }; if (l.size >= FEW || wide > HIGH && l.isNotEmpty()) return l.random(random); wide *= 2 }
        return book(band(level)).filter(::fits).randomOrNull(random)
    }
    /** True: it was missed before, so it says nothing new about the level. */
    fun back(p: Puzzle) = p.id in missed || p.id in done

    /** [p] is over; [good]: every move right at once. What it did to the level; practising one kind, where the kind is known, one that came back and one solved with a [hint] do nothing. */
    fun ended(p: Puzzle, good: Boolean, kind: Kind? = null, hint: Boolean = false, time: Long = 0): Int {
        val counts = kind == null && !back(p) && !(good && hint); turn++; missed.remove(p.id); if (good) done += p.id else { done -= p.id; missed[p.id] = p.level to turn; while (missed.size > MANY) missed.remove(missed.keys.first()) }
        if (!good) wrong++; val was = level
        if (counts) { level = (level + (if (count < FIRST) K_FIRST else K) * ((if (good) 1.0 else 0.0) - Ratings.expected(level, p.level))).roundToInt().coerceIn(LOW, HIGH); count++ }
        log += Past(p.id, p.level, p.kinds, good, kind == null && !hint, level, time); while (log.size > KEEP) log.removeAt(0)
        return level - was
    }

    companion object {
        const val BEGIN = 800; const val LOW = 400; const val HIGH = 2600; const val FIRST = 10; const val K_FIRST = 80; const val K = 24; const val NEAR = 60; const val FEW = 20; const val LATER = 10; const val MANY = 60; const val KEEP = 1000; const val ENOUGH = 5
        fun band(level: Int) = (level / 100).coerceIn(4, 25)
        /** Of a guest nothing is kept: only as long as the app runs. */
        private var guest: PuzzleState? = null
        private fun prefs(c: Context) = c.getSharedPreferences("puzzles", Context.MODE_PRIVATE)
        /** [who]'s; the first time he begins with his level in chess. */
        fun load(c: Context, who: String): PuzzleState = if (who.isEmpty()) guest ?: PuzzleState().also { guest = it } else PuzzleState(prefs(c).getString(who, null), begin(c, who))
        private fun begin(c: Context, who: String) = Ratings.load(c).level(who, Mode.CLASSIC) ?: Players.load(c).of(who)?.level ?: Ratings.load(c).of(who)?.begin?.takeIf { it != Ratings.START } ?: BEGIN
        fun save(c: Context, who: String, s: PuzzleState) { if (who.isEmpty()) guest = s else prefs(c).edit().putString(who, s.json()).apply() }
        /** Who of this device did any, the highest level first. */
        fun board(c: Context): List<Pair<Person, PuzzleState>> = Players.load(c).list.mapNotNull { p -> prefs(c).getString(p.id, null)?.let { p to PuzzleState(it) } }.sortedByDescending { it.second.level }
        fun forget(c: Context, who: String) { prefs(c).edit().remove(who).apply() }

        private val books = HashMap<Int, List<Puzzle>>()
        /** The puzzles of a hundred points of level. Not for the screen's thread. */
        @Synchronized fun book(c: Context, band: Int): List<Puzzle> = books.getOrPut(band) { runCatching { c.assets.open("puzzles/%02d.txt".format(java.util.Locale.ROOT, band)).bufferedReader().useLines { l -> l.mapNotNull(Puzzle::parse).toList() } }.getOrDefault(emptyList()) }
    }
}

/** A puzzle while it is played. No Android in here. */
class PuzzleRun(val puzzle: Puzzle) {
    /** The position in which the other side still has to play [opening]. */
    val start: ChessPosition = ChessPosition.fromFen(puzzle.fen)
    val opening: ChessMove = start.legalMoves.first { it.uci == puzzle.moves[0] }
    var now: ChessPosition = start.play(opening); private set
    val me = now.sideToMove
    private var at = 1
    /** The move that is asked for now; null: solved. */
    val best: ChessMove? get() = puzzle.moves.getOrNull(at)?.let { u -> now.legalMoves.first { it.uci == u } }
    /** Something was wrong, or it was shown. */
    var missed = false
    /** How many hints were asked for at this move: what to look at, then which piece. Only when he taps "?" (owner, 2027-01-02). */
    var hints = 0; private set
    /** Any hint in this puzzle. */
    var hinted = false; private set
    fun hint(): String { hinted = true; hints = minOf(2, hints + 1); val m = best ?: return ""; return if (hints == 2) "puzzle_hint_piece" else if (now.play(m).inCheck) "puzzle_hint_check" else if (m.captured != null) "puzzle_hint_take" else "puzzle_hint_quiet" }
    /** The player's moves that were right, each with the position before it. */
    val played = ArrayList<Pair<ChessPosition, ChessMove>>()

    /** Another mate is as good. */
    fun right(m: ChessMove): Boolean = best?.let { it.uci == m.uci || now.play(m).isCheckmate } == true
    /** Plays [m], a right one; the answer of the other side, null: that was all. */
    fun play(m: ChessMove): ChessMove? {
        played += now to m; hints = 0; val own = m.uci == puzzle.moves[at]; now = now.play(m); at = if (own) at + 1 else puzzle.moves.size
        val reply = best ?: return null; now = now.play(reply); at++; return reply
    }
    /** What was seen in it, shown in its own position; not for the screen's thread. */
    fun idea(): Idea? = played.firstNotNullOfOrNull { (p, m) -> val k = puzzle.kinds; Idea.of(p, m, Why.of(p, m))?.takeIf { i -> when (i.name) { "fork" -> 'f' in k; "pin" -> 'p' in k; "skewer" -> 's' in k; else -> 'h' in k } } }
}
