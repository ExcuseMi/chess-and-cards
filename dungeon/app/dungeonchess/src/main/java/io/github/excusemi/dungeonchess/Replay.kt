package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A game from its [Tape], ready to look at move by move (dungeon/REPLAY.md, points 1 and 2). No board, no lights: this only reads.
 * Position n is the one after n moves.
 */
class Replay(val info: JSONObject, val setup: GameSetup, val positions: List<ChessPosition>, val moves: List<ChessMove>,
             /** Cards played before move n was made (n from 1), with who played them. */
             val cards: Map<Int, List<Pair<PieceColor, String>>>,
             /** Moves the game itself praised, by the position after them. */
             val good: Set<Int>) {
    val from = info.optInt("from"); val result: String? = info.optString("result").ifEmpty { null }; val reason: String = info.optString("reason")
    val winner: PieceColor? = info.optString("winner").let { w -> PieceColor.entries.firstOrNull { it.name == w } }
    val last get() = positions.size - 1
    /** How it was played on after "Make it even" ([GameSetup.joined]). */
    val even: GameSetup? = info.optJSONObject("even")?.let { GameSetup.parse(it.toString()) }?.takeIf { it.joined >= 0 }
    /** The setup at position [n]. */
    fun setupAt(n: Int) = even?.takeIf { from + n >= it.joined } ?: setup
    /** The number people give to the move that leads to position [n]. */
    fun number(n: Int): Int = positions[(n - 1).coerceAtLeast(0)].fen.split(' ').getOrNull(5)?.toIntOrNull() ?: ((from + n + 1) / 2)
    fun mover(n: Int): PieceColor = positions[n - 1].sideToMove

    /** What White may expect in every position, 0 to 1; null: not worked out yet. */
    val line = arrayOfNulls<Float>(positions.size)
    /** Big mistakes, by the position after them, with what was better, for both sides. */
    val faults = sortedMapOf<Int, ChessMove>()
    @Volatile var done = false; private set
    /** One at a time works on it. */
    private val turn = java.util.concurrent.locks.ReentrantLock()
    /** When somebody else does that already: waits for him and goes on with what he found. Null: stopped by [stop]. */
    private fun <T> alone(stop: () -> Boolean, step: () -> Unit, what: () -> T): T? {
        while (!turn.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) { if (stop()) return null; step() }
        try { return what() } finally { turn.unlock() }
    }
    /** Big mistakes whose better move the player has found, or asked to see: the others are a question first ([SecondTry]). */
    val known = java.util.concurrent.ConcurrentSkipListSet<Int>()
    /** Those of [known] he found himself: they leave [OpenMistakes]. */
    val solved = java.util.concurrent.ConcurrentSkipListSet<Int>()
    /** The question at mistake [n]. */
    fun second(n: Int): SecondTry? = synchronized(faults) { faults[n] }?.let { b -> SecondTry(positions[n - 1], moves[n - 1], b, moves.getOrNull(n - 2)?.captureSquare, told[n]?.line ?: listOf(b)) }
    /** What is said at a mistake: the lesson's sentence, why the other move is better ([Why], only what is sure) and how it could go on, that move first. */
    data class Told(val lesson: Msg?, val why: String?, val line: List<ChessMove>, /** What the mistake did. */ val harm: Harm? = null, /** [harm] was looked for, by a [Judge]. */ val looked: Boolean = false)
    /** Something is still to be said about a mistake. */
    fun untold() = synchronized(faults) { faults.keys.any { told[it]?.looked != true } }
    /** What the [Judge] saw after mistake [n]. */
    private val after = java.util.concurrent.ConcurrentHashMap<Int, Judge.Look>()
    private fun harm(n: Int, judge: Judge): Harm? = (after[n] ?: judge.look(positions[n], LONG)).let { l -> Harm.of(positions[n - 1], moves[n - 1], l.line, l.score) }
    val told = java.util.concurrent.ConcurrentHashMap<Int, Told>()
    /** After [work]: fills [told]; [step] after each. */
    fun explain(engine: Engine, rules: Rules, stop: () -> Boolean = { false }, judge: Judge? = null, step: () -> Unit = {}) { alone(stop, step) { words(engine, rules, stop, judge, step) } }
    private fun words(engine: Engine, rules: Rules, stop: () -> Boolean, judge: Judge?, step: () -> Unit) {
        for ((n, better) in synchronized(faults) { faults.toMap() }) { if (stop()) return
            // A look from before 0.15.26 knows what was better, not what the mistake did.
            told[n]?.let { t -> if (!t.looked && judge != null) runCatching { told[n] = t.copy(harm = harm(n, judge), looked = true) }.onSuccess { step() } }; if (n in told.keys) continue
            val before = positions[n - 1]; val line = arrayListOf(better); var p = before.play(better)
            // Its own idea, as far as it goes: another program would go on differently.
            lines[n]?.takeIf { it.first().uci == better.uci }?.let { l -> line.clear(); line += l; for (m in l.drop(1)) p = p.play(m) } ?: runCatching { while (line.size <= MORE && !p.isCheckmate && p.legalMoves.isNotEmpty()) { val m = engine.analyze(p, rules.evalElo).best ?: break; line += m; p = p.play(m) } }
            val lesson = runCatching { DungeonGame.lessonOf(number(n), before, moves[n - 1], better) }.getOrNull(); val why = Why.strong(Why.of(before, better, moves.getOrNull(n - 2)?.captureSquare))
            val harm = judge?.let { runCatching { harm(n, it) } }
            told[n] = Told(lesson, why.takeIf { lesson?.key !in SAME }, line, harm?.getOrNull(), harm?.isSuccess == true); step() }
    }

    /** What [c] had left after his own move [n]: no more than the answer that really came left him, and nothing when that was mate. */
    private fun kept(n: Int, c: PieceColor): Float = if (reason == Ev.CHECKMATE && winner == c.opposite && n >= last - 1) 0f else minOf(side(n, c)!!, if (n < last) side(n + 1, c)!! else 1f)
    /** What move [n] cost the one who made it, in expected score. */
    fun cost(n: Int): Float = mover(n).let { side(n - 1, it)!! - kept(n, it) }
    /** Moves that cost the loser of a game without one big mistake the most; they are in [faults] too. */
    val costly = java.util.concurrent.ConcurrentSkipListSet<Int>()

    /**
     * Works out what is missing, one position at a time; [step] after each. Never on the screen's thread. False: stopped by [stop].
     * A big mistake is a big drop with a clearly better move, whether or not there are words for it. Where every move was as bad, the one before it is looked at.
     */
    fun work(engine: Engine, rules: Rules, stop: () -> Boolean = { false }, limit: Float = DROP, most: Int = MOST, judge: Judge? = null, step: () -> Unit = {}): Boolean = alone(stop, step) { worked(engine, rules, stop, limit, most, judge, step) } ?: false
    private fun worked(engine: Engine, rules: Rules, stop: () -> Boolean, limit: Float, most: Int, judge: Judge?, step: () -> Unit): Boolean {
        // Finished work stays as it is: the network must not go over what a [Judge] found.
        if (done && (judge == null || by == judge.name)) return true
        if (judge != null && !setup.battle) try { return calculated(judge, stop, step) } catch (e: Exception) { broken = e; fresh() }
        val seen = HashMap<String, Analysis>(); fun ask(p: ChessPosition) = seen.getOrPut(p.fen) { engine.analyze(p, rules.evalElo) }
        fun white(p: ChessPosition) = ask(p).expected.let { if (p.sideToMove == PieceColor.WHITE) it else 1 - it }
        for (i in positions.indices) { if (stop()) return false; if (line[i] == null) { line[i] = white(positions[i]); step() } }
        if (setup.battle) { done = true; return true }
        val advice = Advice(rules, ::ask); val known = HashMap<Int, Pair<ChessMove, Float>?>()
        fun worth(p: ChessPosition, m: ChessMove) = p.play(m).let { q -> if (q.isCheckmate) 1f else if (q.legalMoves.isEmpty()) 0.5f else if (q.legalMoves.any { q.play(it).isCheckmate }) 0f else 1 - ask(q).expected }
        /** The better move instead of [n], and how much it keeps: the advice, when it is nearly as good as the best of the likely ones. */
        fun better(n: Int): Pair<ChessMove, Float>? = known.getOrPut(n) { runCatching {
            val c = mover(n); val p = positions[n - 1]; val m = moves[n - 1]; val strong = engine.analyze(p, rules.hintEloMin)
            val told = runCatching { advice.best(p, if (n >= 2) Tactics.material(positions[n - 2].board, c) else Int.MIN_VALUE, strong).takeIf { CardSense.safe(p, it) } }.getOrNull()
            val all = (listOfNotNull(told) + strong.moves.map { it.first }.take(MOVES)).distinctBy { it.uci }.filter { it.uci != m.uci }.associateWith { worth(p, it) }
            val top = all.values.maxOrNull() ?: return@runCatching null; val pick = all.keys.firstOrNull { it == told && all.getValue(it) >= top - NEAR } ?: all.keys.firstOrNull { all.getValue(it) >= top - NEAR && CardSense.safe(p, it) } ?: all.maxByOrNull { it.value }!!.key
            pick to all.getValue(pick) - kept(n, c) }.getOrNull() }
        for (n in 1..last) {
            if (stop()) return false
            // The move that let the mate in counts however bad it stood, when there was another one.
            val mate = reason == Ev.CHECKMATE && n == last - 1; if (mate) better(n)?.takeIf { it.second > 0 }?.let { b -> synchronized(faults) { faults[n] = b.first }; step(); continue }
            if (cost(n) <= limit) continue
            var k = n; while (k >= 1 && k > n - 2 * BACK) { val b = better(k); if (b != null && b.second >= limit * 0.6f) { synchronized(faults) { faults[k] = b.first }; break }; k -= 2 }
            step()
        }
        // A few moments to look at, not every slip: of many the biggest.
        for (c in PieceColor.entries) synchronized(faults) { faults.keys.filter { mover(it) == c }.sortedByDescending { if (reason == Ev.CHECKMATE && it == last - 1) 9f else maxOf(cost(it), known[it]?.second ?: 0f) }.drop(most).forEach { faults.remove(it) } }
        // Nobody loses by nothing at all: then the moves that cost most.
        val c = winner?.opposite
        if (c != null && faultsOf(c) == 0) { if (stop()) return false
            val l = (1..last).filter { mover(it) == c }.sortedByDescending(::cost).take(2 * COSTLY).mapNotNull { n -> better(n)?.let { n to it } }.filter { it.second.second > 0 }
            val pick = l.filter { it.second.second >= SMALL && cost(it.first) >= SMALL }.take(COSTLY).ifEmpty { l.take(1) }
            synchronized(faults) { for ((n, b) in pick) { costly += n; faults[n] = b.first } }; step() }
        done = true; return true
    }
    /** Who worked it out: the name of a [Judge], or empty for the network alone. */
    var by = ""; private set
    /** Why the [Judge] gave up (log, tests). */
    var broken: Exception? = null; private set
    private fun fresh() { line.fill(null); synchronized(faults) { faults.clear() }; costly.clear(); told.clear(); lines.clear(); by = ""; done = false }
    /** How the better move goes on, as the [Judge] saw it. */
    private val lines = java.util.concurrent.ConcurrentHashMap<Int, List<ChessMove>>()

    /**
     * [work] with a program that calculates (Stockfish, owner 2026-12-30): every position quickly, and where a move seems to cost much both sides of it longer.
     * Against the newest Stockfish on 40 games of players of 800 to 1400: it finds 206 of 233 big mistakes, the network 91.
     */
    private fun calculated(judge: Judge, stop: () -> Boolean, step: () -> Unit): Boolean {
        if (by != judge.name) fresh(); by = judge.name
        fun put(i: Int, s: Float) { line[i] = if (positions[i].sideToMove == PieceColor.WHITE) s else 1 - s }
        for (i in positions.indices) { if (stop()) return false; if (line[i] == null) { put(i, judge.look(positions[i], QUICK).score); step() } }
        fun drop(n: Int) = mover(n).let { side(n - 1, it)!! - side(n, it)!! }
        val better = HashMap<Int, ChessMove>(); val cost = HashMap<Int, Float>()
        /** Longer, on both sides of move [n]; what it cost then, 0 when it was the best move after all. */
        fun sure(n: Int): Float = cost.getOrPut(n) { val b = judge.look(positions[n - 1], LONG); put(n - 1, b.score); put(n, judge.look(positions[n], LONG).also { after[n] = it }.score)
            if (b.line.first().uci == moves[n - 1].uci) 0f else { better[n] = b.line.first(); lines[n] = b.line.take(MORE + 1); drop(n) } }
        fun fault(n: Int) = synchronized(faults) { faults[n] = better.getValue(n) }
        for (n in 1..last) { if (stop()) return false; if (drop(n) >= DROP * 0.6f && sure(n) >= DROP) { fault(n); step() } }
        for (c in PieceColor.entries) synchronized(faults) { faults.keys.filter { mover(it) == c }.sortedByDescending { cost.getValue(it) }.drop(MOST).forEach { faults.remove(it) } }
        // Nobody loses by nothing at all: then the moves that cost most.
        val c = winner?.opposite
        if (c != null && faultsOf(c) == 0) {
            val l = (1..last).filter { mover(it) == c }.sortedByDescending(::drop).take(2 * COSTLY).map { if (stop()) return false; it to sure(it) }.filter { it.first in better && it.second > 0 }.sortedByDescending { it.second }
            for ((n, _) in l.filter { it.second >= 2 * SMALL }.take(COSTLY).ifEmpty { l.take(1) }) { costly += n; fault(n) }; step() }
        done = true; return true
    }

    /** What [c] may expect in position [n]. */
    fun side(n: Int, c: PieceColor): Float? = line[n]?.let { if (c == PieceColor.WHITE) it else 1 - it }

    fun save(): JSONObject = JSONObject().put("v", VERSION).put("by", by).put("moves", info.optString("moves")).put("line", JSONArray(line.map { it?.toDouble() ?: JSONObject.NULL })).put("done", done).put("faults", JSONObject(faults.map { (k, v) -> "$k" to v.uci }.toMap())).put("costly", JSONArray(costly.toList())).put("known", JSONArray(known.toList())).put("solved", JSONArray(solved.toList()))
        .put("told", JSONObject(told.map { (k, v) -> "$k" to JSONObject().put("line", v.line.joinToString(" ") { it.uci }).also { o -> v.lesson?.let { o.put("lesson", it.save()) }; v.why?.let { o.put("why", it) }; if (v.looked) o.put("looked", true); v.harm?.let { h -> o.put("harm", h.said.save()); h.answer?.let { o.put("answer", it.uci) } } } }.toMap()))
    /** What an earlier look worked out; only for exactly these moves. */
    fun load(o: JSONObject) {
        if (o.optInt("v") != VERSION || o.optString("moves") != info.optString("moves")) return
        val a = o.optJSONArray("line") ?: return; if (a.length() != line.size) return
        for (i in line.indices) if (!a.isNull(i)) line[i] = a.optDouble(i).toFloat()
        val f = o.optJSONObject("faults") ?: JSONObject(); for (k in f.keys()) { val n = k.toIntOrNull() ?: continue; if (n in 1..last) positions[n - 1].move(f.optString(k))?.let { faults[n] = it } }
        o.optJSONArray("costly")?.let { l -> for (i in 0 until l.length()) l.optInt(i).takeIf { it in faults }?.let { costly += it } }
        o.optJSONArray("known")?.let { l -> for (i in 0 until l.length()) l.optInt(i).takeIf { it in faults }?.let { known += it } }
        // Kept before the two were told apart: then it counts as found.
        (o.optJSONArray("solved") ?: o.optJSONArray("known"))?.let { l -> for (i in 0 until l.length()) l.optInt(i).takeIf { it in faults }?.let { solved += it } }
        o.optJSONObject("told")?.let { t -> for (k in t.keys()) runCatching { val n = k.toInt(); val x = t.getJSONObject(k); var p = positions[n - 1]
            if (n in faults) told[n] = Told(x.optJSONObject("lesson")?.let(Msg::of), Why.strong(x.optString("why")), x.getString("line").split(' ').map { u -> p.move(u)!!.also { p = p.play(it) } },
                x.optJSONObject("harm")?.let { h -> Harm(Msg.of(h), x.optString("answer").takeIf { it.isNotEmpty() }?.let { positions[n].move(it) }) }, x.optBoolean("looked")) } }
        by = o.optString("by"); done = o.optBoolean("done") && line.all { it != null }
    }

    /** One plain fact about how the game went. */
    sealed interface Story {
        /** [who] was clearly ahead from this move number to the end. */
        data class Ahead(val who: PieceColor, val move: Int) : Story
        /** [who] was clearly ahead until then, and lost it. */
        data class Turned(val who: PieceColor, val move: Int) : Story
        /** Nobody was clearly ahead before the end. */
        data class Close(val move: Int) : Story
        data object Even : Story
        /** No winner, but [who] stood clearly better in the last position. */
        data class Better(val who: PieceColor) : Story
    }
    fun story(): Story? {
        if (line.any { it == null } || last < 1) return null
        // The end itself is certain; what counts is the way to it.
        val w = winner; val end = if (reason == Ev.CHECKMATE) last - 1 else last
        if (w == null) return PieceColor.entries.firstOrNull { side(end, it)!! >= AHEAD }?.let { Story.Better(it) } ?: Story.Even
        var i = end + 1; while (i > 0 && side(i - 1, w)!! >= AHEAD) i--
        val lost = ((i - 6).coerceAtLeast(0) until i.coerceAtMost(end + 1)).any { side(it, w.opposite)!! >= AHEAD }
        val at = number(i.coerceIn(1, last))
        return if (lost) Story.Turned(w.opposite, at) else if (i > end - 2) Story.Close(at) else Story.Ahead(w, at)
    }
    /** Big mistakes only. */
    fun faultsOf(c: PieceColor) = synchronized(faults) { faults.keys.count { mover(it) == c && it !in costly } }
    /** What there is to remember for [c], in the order of the game: for the end screen. After [work] and [explain]. */
    fun mistakes(c: PieceColor): List<Mistake> = synchronized(faults) { faults.toMap() }.filter { mover(it.key) == c }.map { (n, better) ->
        Mistake(c, moves[n - 1], better, if (reason == Ev.CHECKMATE && n == last - 1) 1f else cost(n), told[n]?.lesson ?: Msg(if (n in costly) "lesson_costly" else "lesson_big", number(n)), positions[n - 1].fen, n, told[n]?.harm) }

    fun points(c: PieceColor) = positions.last().board.sumOf { if (it != ' ' && io.github.excusemi.evo.chesscore.pieceColor(it) == c) Tactics.value(it) else 0 }

    companion object {
        /** 2: every big drop counts, also without words for it. 3: judged by Stockfish, where it runs. 4: the network changed the better moves of 3 when a game was opened again. */
        const val VERSION = 4
        /** Positions a [Judge] looks at in one go: all of them, and those around a big drop. */
        private const val QUICK = 20_000; const val LONG = 120_000
        /** Moves of both sides: up to here there is nothing to see. */
        const val SHORT = 4
        /** So much less expected score is a big mistake (220 lost games a level: at 0.08 four to eight a game, at 0.15 two to four). */
        private const val DROP = 0.15f
        /** More of one side are not shown. */
        private const val MOST = 4
        /** Likely moves of strong players that are compared; as good as the best of them within [NEAR]. */
        private const val MOVES = 6; private const val NEAR = 0.04f
        /** So many own moves are looked at when no other move would have helped; so many costly moves at most, of at least [SMALL]. */
        private const val BACK = 3; private const val COSTLY = 3; private const val SMALL = 0.02f
        /** So many moves after the better one are shown. */
        const val MORE = 3
        /** These sentences already say what the better move does. */
        private val SAME = setOf("lesson_checkmate", "lesson_free", "lesson_fork")
        /** About a pawn and a half. */
        private const val AHEAD = 0.7f

        /** Whose page it is: the side of player [who], else of the first of the people who played. */
        fun side(s: GameSetup, who: String?): PieceColor = listOf(true, false).filter { s[it].kind != PlayerKind.MAIA }.let { l -> l.firstOrNull { who != null && s[it].who == who } ?: l.minByOrNull { s[it].slot } ?: true }.let { if (it) PieceColor.WHITE else PieceColor.BLACK }
        fun evals(dir: File, id: String) = File(dir, "$id.eval")
        /** Right after a game: looks at it with the scores already [known] by FEN and keeps that for Look back. Null: stopped, or no such game. */
        fun judge(dir: File, id: String, engine: Engine, rules: Rules, known: Map<String, Float>, judge: Judge? = null, stop: () -> Boolean): Replay? = open(dir, id)?.let { same(dir, id, it) }?.takeIf { r ->
            if (judge == null) for (i in r.positions.indices) if (r.line[i] == null) r.line[i] = known[r.positions[i].fen]
            r.work(engine, rules, stop, judge = judge) && run { r.explain(engine, rules, stop, judge); !stop() } }
        private val now = HashMap<String, java.lang.ref.WeakReference<Replay>>()
        /** [r], or the same game as somebody has it in hand already: then both see one piece of work, and it is done once. */
        fun same(dir: File, id: String, r: Replay): Replay = synchronized(now) { val key = File(dir, id).path
            now.values.removeAll { it.get() == null }
            now[key]?.get()?.takeIf { o -> o.moves.map { it.uci } == r.moves.map { it.uci } && o.reason == r.reason && (o.done || !r.done) } ?: r.also { now[key] = java.lang.ref.WeakReference(it) } }
        /** Not on the screen's thread. */
        fun keep(dir: File, id: String, r: Replay) { runCatching { val f = evals(dir, id); val n = File(f.path + ".new"); n.writeText(r.save().toString()); n.renameTo(f) } }
        /** Game [id] of [dir], or null when it cannot be read; what was worked out before only when [by] did it. */
        fun open(dir: File, id: String, by: String? = null): Replay? = runCatching {
            val info = JSONObject(File(dir, "$id.json").readText()); val setup = GameSetup.parse(info.getJSONObject("setup").toString())
            val lines = runCatching { Tape.read(dir, id) }.getOrDefault(emptyList())
            val pos = ArrayList<ChessPosition>().apply { add(ChessPosition.fromFen(info.getString("fen"))) }; val moves = ArrayList<ChessMove>()
            for (u in info.optString("moves").split(' ')) { if (u.isEmpty()) continue; val m = pos.last().move(u) ?: break; moves += m; pos += pos.last().play(m) }
            // What happened between two moves: the count of the last state says where.
            val from = info.optInt("from"); var n = from; val cards = HashMap<Int, List<Pair<PieceColor, String>>>(); val good = HashSet<Int>()
            for (l in lines) when (l.optString("k")) {
                "state" -> { val k = l.optInt("n", n); if (k < n) { /* Of the turn that is played again: a card that came home says so itself, a Crystal Ball stays spent. */ cards.keys.removeAll { it > k - from + 1 }; good.removeAll { it > k - from } }; n = k }
                "ev" -> { val c = PieceColor.entries.firstOrNull { it.name == l.optString("side") }
                    if (l.optString("id") == "card_back" && c != null) (c to name(l)).let { b -> cards.keys.filter { b in cards.getValue(it) }.maxOrNull()?.let { at -> (cards.getValue(at) - b).let { r -> if (r.isEmpty()) cards.remove(at) else cards[at] = r } } }
                    if (l.optString("id") == Ev.CARD_PLAY && c != null) (n - from + 1).coerceIn(1, maxOf(1, moves.size)).let { at -> cards[at] = cards[at].orEmpty() + (c to name(l)) }
                    else if (l.optString("id") in PRAISE) good += (n - from).coerceIn(0, moves.size) }
            }
            Replay(info, setup, pos, moves, cards, good - 0).also { r -> runCatching { evals(dir, id).takeIf { it.exists() }?.let { f -> JSONObject(f.readText()).let { o -> if (by == null || o.optString("by") == by) r.load(o) } } } }
        }.getOrNull()
        /** The last finished game for the technical log: its moves and how it was judged, by nobody's name. Only what is listed here goes along. */
        fun record(dir: File): String = runCatching {
            val o = Tape.list(dir).filter { it.optString("reason").isNotEmpty() }.maxByOrNull { it.optLong("started") } ?: return@runCatching ""
            val out = JSONObject(); for (k in listOf("app", "plies", "from", "fen", "moves", "result", "reason", "winner", "ms")) if (o.has(k)) out.put(k, o.get(k))
            for (c in listOf("white", "black")) o.optJSONObject("setup")?.optJSONObject(c)?.let { p -> out.put(c, "${p.optString("kind")} ${p.optInt("elo")}") }
            evals(dir, o.optString("id")).takeIf { it.exists() }?.let { e -> JSONObject(e.readText()).let { x -> for (k in listOf("v", "by", "ms", "line", "faults", "costly")) if (x.has(k)) out.put("look_$k", x.get(k)) } }
            "the last finished game\n$out\n\n"
        }.getOrDefault("")
        /** The card of a line as [cards] has it: "spy", stronger "spy+" or "spy++". */
        private fun name(l: JSONObject) = l.optString("card") + Hand.plus(l.optInt("version", 1))
        private val PRAISE = setOf(Ev.GOOD_MOVE, Ev.GOOD_TRADE, Ev.GOOD_SACRIFICE)

        /** The games to show of player [who] (empty: a guest), the last one first, a practice game from its first move; of one or two moves there is nothing to see, unless somebody was mated. */
        fun games(dir: File, who: String): List<Pair<JSONObject, GameSetup>> = Tape.list(dir).filter { (it.optInt("plies") > SHORT && !Tape.practice(it) || Tape.practice(it) && Tape.own(it) > 0 || it.optInt("plies") > 0 && it.optString("reason") == Ev.CHECKMATE) && it.optString("id").isNotEmpty() }
            .mapNotNull { o -> runCatching { o to GameSetup.parse(o.getJSONObject("setup").toString()) }.getOrNull() }
            .filter { (_, s) -> listOf(s.white, s.black).any { it.kind == PlayerKind.HUMAN && it.who == who } }
    }
}
