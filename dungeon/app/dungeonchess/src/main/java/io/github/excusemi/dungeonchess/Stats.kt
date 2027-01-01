package io.github.excusemi.dungeonchess

import android.content.Context
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import java.io.File

/** What kind of big mistake it was, by the lesson that Review gives with it ([DungeonGame.lessonOf]). [OTHER]: nothing that is sure. */
enum class Slip(val lesson: String?) { MATED("lesson_mated"), ALONE("lesson_alone"), CHEAP("lesson_cheap"), FREE("lesson_free"), FORK("lesson_fork"), MATE("lesson_checkmate"), OTHER(null);
    companion object { fun of(m: Msg) = entries.firstOrNull { it.lesson == m.key } ?: OTHER } }

/** What stays of a game for the statistics when its [Tape] has gone (owner, 2026-12-31: "Advanced Stats: missing"). */
data class Fact(val id: String, /** When it began. */ val time: Long, val mode: Mode, val white: Boolean, /** 1 won, 0 draw, -1 lost. */ val result: Int,
                /** Own moves on the board. */ val moves: Int, val slips: Map<Slip, Int>,
                /** Played with cards. */ val cards: Boolean, /** What the upgraded cards were worth in points; 0: none. */ val help: Int,
                /** So often the Shield spoke and another move was played. */ val saved: Int, val eco: String = "", val opening: String = "") {
    val big get() = slips.values.sum()
    fun json(): JSONObject = JSONObject().put("v", 1).put("id", id).put("t", time).put("mode", mode.name).put("white", white).put("res", result).put("moves", moves)
        .put("slips", JSONObject(slips.map { (k, n) -> k.name to n }.toMap())).put("cards", cards).put("help", help).put("saved", saved).put("eco", eco).put("opening", opening)

    companion object {
        fun of(line: String): Fact? = runCatching { val o = JSONObject(line); val s = o.getJSONObject("slips")
            Fact(o.getString("id").also { require(it.isNotEmpty()) }, o.getLong("t"), Mode.valueOf(o.getString("mode")), o.getBoolean("white"), o.getInt("res").coerceIn(-1, 1), o.getInt("moves"),
                Slip.entries.filter { s.optInt(it.name) > 0 }.associateWith { s.getInt(it.name) }, o.optBoolean("cards"), o.optInt("help"), o.optInt("saved"), o.optString("eco"), o.optString("opening")) }.getOrNull()

        /** For every player of this device in a finished game that was judged ([Replay.done]); empty: it says nothing about anybody. Nor does a game that was made even: it began as one kind and ended as another. */
        fun of(r: Replay, lines: List<JSONObject>): Map<String, Fact> {
            val s = r.setup; if (!r.done || r.result == null || s.practice || s.battle || r.even != null || r.last <= Replay.SHORT && r.reason != Ev.CHECKMATE) return emptyMap()
            val use = CardUse(r, lines)
            return PieceColor.entries.filter { c -> s[c == PieceColor.WHITE].let { it.kind == PlayerKind.HUMAN && it.who.isNotEmpty() } }.associate { c ->
                val p = s[c == PieceColor.WHITE]; val slips = r.mistakes(c).filter { it.lesson.key != "lesson_costly" }.groupingBy { Slip.of(it.lesson) }.eachCount()
                p.who to Fact(r.info.optString("id"), r.info.optLong("started"), s.kind, c == PieceColor.WHITE, if (r.winner == null) 0 else if (r.winner == c) 1 else -1, (1..r.last).count { r.mover(it) == c }, slips,
                    p.help.cards, s.aid?.takeIf { it.player == p.slot }?.worth ?: 0, use.savedOf(c), r.info.optString("eco"), r.info.optString("opening"))
            }
        }
    }
}

/** The facts of every player, a line per game, only ever added to, as in [PastBook]. A player's file goes with him. */
class FactBook(private val dir: File) {
    private fun file(who: String) = File(dir, who.filter { it.isLetterOrDigit() } + ".jsonl")
    /** Oldest first, every game once. */
    @Synchronized fun of(who: String): List<Fact> = if (who.isEmpty()) emptyList() else runCatching { file(who).takeIf { it.isFile }?.useLines { l -> l.mapNotNull(Fact::of).toList() } }.getOrNull().orEmpty().distinctBy { it.id }.sortedBy { it.time }
    @Synchronized fun add(who: String, f: Fact): Boolean = runCatching {
        if (who.isEmpty() || of(who).any { it.id == f.id }) return false
        dir.mkdirs(); val to = file(who)
        // After half a line (the power went): that one is lost, not this one too.
        val open = to.length() > 0 && java.io.RandomAccessFile(to, "r").use { it.seek(it.length() - 1); it.read() } != 10
        java.io.FileOutputStream(to, true).use { it.write(((if (open) "\n" else "") + f.json() + "\n").toByteArray()); it.fd.sync() }; true
    }.getOrDefault(false)
    @Synchronized fun drop(who: String) { if (who.isNotEmpty()) runCatching { file(who).delete() } }

    /** Every judged game in [tapes] that is not in the book yet, for the players that are [known]. After each game, and before the page shows: so the games from before this are in it too. */
    @Synchronized fun gather(tapes: File, known: (String) -> Boolean) {
        val had = HashMap<String, Set<String>>()
        for (o in Tape.list(tapes)) runCatching {
            val id = o.getString("id"); if (!o.has("result") || Tape.practice(o) || o.has("even") || !Replay.evals(tapes, id).exists()) return@runCatching
            val s = GameSetup.parse(o.getJSONObject("setup").toString()); val who = listOf(s.white, s.black).filter { it.kind == PlayerKind.HUMAN && it.who.isNotEmpty() && known(it.who) }.map { it.who }
            if (who.all { w -> id in had.getOrPut(w) { of(w).map { it.id }.toSet() } }) return@runCatching
            val r = Replay.open(tapes, id) ?: return@runCatching
            for ((w, f) in Fact.of(r, runCatching { Tape.read(tapes, id) }.getOrDefault(emptyList()))) if (w in who) add(w, f)
        }
    }

    companion object {
        fun open(c: Context) = FactBook(File(c.filesDir, "facts"))
        /** Not on the screen's thread. */
        fun gather(c: Context) { runCatching { val p = Players.load(c); open(c).gather(File(c.filesDir, "replays")) { p.of(it) != null } } }
    }
}

/** What the page says about [facts] (one kind of game, oldest first): the last [LAST] games against the [LAST] before them. Without Android, for the tests. */
class Stats(facts: List<Fact>) {
    /** [before] null: too few games to compare with. */
    data class Trend(val now: Float, val before: Float?) { /** Below zero: fewer than before. Null: no difference worth a word. */ val by: Float? get() = before?.let { now - it }?.takeIf { kotlin.math.abs(it) >= MIN } }
    data class Opening(val name: String, val games: Int, val won: Int, val drawn: Int, val lost: Int)
    private val last = facts.takeLast(LAST); private val old = facts.dropLast(last.size).takeLast(LAST)
    val games = last.size
    /** With fewer games nothing is said. */
    val enough = games >= FEW
    /** Big mistakes in a game. */
    val slips: Trend? = trend { it.big.toFloat() }
    /** What help there was, in points; null when there never was any. */
    val help: Trend? = trend { it.help.toFloat() }?.takeIf { t -> t.now > 0 || (t.before ?: 0f) > 0 }
    /** The mistakes with a name, the most frequent first, how often each. */
    val kinds: List<Pair<Slip, Int>> = Slip.entries.filter { it != Slip.OTHER }.map { k -> k to last.sumOf { it.slips[k] ?: 0 } }.filter { it.second > 0 }.sortedByDescending { it.second }
    /** The one to work on: seen more than once, and no other as often. */
    val most: Slip? = kinds.firstOrNull()?.takeIf { k -> enough && k.second >= 2 && kinds.getOrNull(1)?.second != k.second }?.first
    val saved = last.sumOf { it.saved }
    /** By family, the most played first; at least [FEW] games. Over everything that was played. */
    val openings: List<Opening> = facts.filter { it.opening.isNotEmpty() }.groupBy { it.opening.substringBefore(":") }.filter { it.value.size >= FEW }
        .map { (n, l) -> Opening(n, l.size, l.count { it.result > 0 }, l.count { it.result == 0 }, l.count { it.result < 0 }) }.sortedByDescending { it.games }
    private fun trend(of: (Fact) -> Float): Trend? = if (!enough) null else Trend(last.map(of).average().toFloat(), old.takeIf { it.size >= FEW }?.map(of)?.average()?.toFloat())

    companion object { const val LAST = 10; const val FEW = 5; /** Less than this in a game is chance. */ const val MIN = 0.3f }
}
