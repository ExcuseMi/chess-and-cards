package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.pieceColor
import org.json.JSONObject
import kotlin.random.Random

/** A mission from dungeon/texts/<lang>.json (missions.child / missions.parent); [rule] is the machine rule (texts README). */
class MissionDef(val id: String, val title: String, val text: String, val rule: JSONObject, val parent: Boolean)

/** What happened, for the mission rules. Piece names are "pawn".."king"; [toRank] counts from the side's own back rank. */
data class MEvent(
    val name: String, val piece: String? = null, val victim: String? = null, val toRank: Int? = null,
    val promotedTo: String? = null, val promotion: Boolean = false, val castleSide: String? = null, val gain: Int? = null,
)

class Mission(val def: MissionDef, val color: PieceColor) {
    private val r = def.rule
    private val goal = r.optString("goal", "do")
    private val event = r.optString("event")
    private val where = r.optJSONObject("where")
    private val fromMove = r.optInt("from_move", 1)
    private val until = if (r.has("until_move")) r.getInt("until_move") else null
    private val atMove = if (r.has("at_move")) r.getInt("at_move") else null
    private val count = r.optInt("count", 1)
    private val distinct = r.optString("distinct").ifEmpty { null }
    private val needWin = r.optString("result") == "win"
    private var hits = 0
    private val seen = mutableSetOf<String>()
    /** Reached, but it also needs a win. */
    private var waitingForWin = false

    var done = false; private set
    var failed = false; private set
    var halfway = false; private set
    val open get() = !done && !failed
    val id get() = def.id

    fun save(): JSONObject = JSONObject().put("id", id).put("hits", hits).put("seen", seen.joinToString(",")).put("won", waitingForWin).put("done", done).put("failed", failed).put("half", halfway)
    /** As far as it was when the game was left. */
    fun restore(o: JSONObject) = apply {
        hits = o.optInt("hits"); seen += o.optString("seen").split(',').filter { it.isNotEmpty() }; waitingForWin = o.optBoolean("won"); done = o.optBoolean("done"); failed = o.optBoolean("failed"); halfway = o.optBoolean("half")
    }

    private fun inWindow(n: Int) = n >= fromMove && (until == null || n <= until)

    private fun matches(e: MEvent): Boolean {
        if (e.name != event) return false
        val w = where ?: return true
        fun list(k: String) = w.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }
        list("piece")?.let { if (e.piece !in it) return false }
        list("victim")?.let { if (e.victim !in it) return false }
        list("promoted_to")?.let { if (e.promotedTo !in it) return false }
        if (w.has("to_rank") && e.toRank != w.getInt("to_rank")) return false
        if (w.has("to_rank_min") && (e.toRank ?: 0) < w.getInt("to_rank_min")) return false
        if (w.has("promotion") && e.promotion != w.getBoolean("promotion")) return false
        if (w.has("side") && e.castleSide != w.getString("side")) return false
        if (w.has("value_gain_min") && (e.gain ?: Int.MIN_VALUE) < w.getInt("value_gain_min")) return false
        return true
    }

    private fun reach(): String? = if (needWin) { waitingForWin = true; null } else { done = true; Ev.MISSION_DONE }
    private fun fail(): String { failed = true; return Ev.MISSION_FAILED }

    /** An event for this side at its own move number [n]. Returns a mission event id when the state changes. */
    fun onEvent(e: MEvent, n: Int): String? {
        if (!open || waitingForWin || !inWindow(n)) return null
        when (goal) {
            "do" -> if (matches(e)) {
                if (distinct != null) seen += (if (distinct == "piece") e.piece else e.victim) ?: "" else hits++
                if ((if (distinct != null) seen.size else hits) >= count) return reach()
            }
            "avoid" -> if (matches(e)) return fail()
            "only" -> if (e.name == event && !matches(e)) return fail()
        }
        return null
    }

    /** After this side's own move [n] with the position [pos]: windows close and state rules are tested. */
    fun afterOwnMove(n: Int, pos: ChessPosition): String? {
        if (!open || waitingForWin) return null
        if (goal == "state") {
            val ok = state(pos)
            if (atMove != null) { if (n == atMove) return if (ok) reach() else fail() }
            else if (ok && (until == null || n <= until)) return reach()
            else if (until != null && n >= until) return fail()
        } else if (until != null && n >= until) {
            return when (goal) { "do" -> fail(); else -> reach() }
        }
        val deadline = atMove ?: until
        if (!halfway && deadline != null && n * 2 >= deadline) { halfway = true; return Ev.MISSION_PROGRESS }
        return null
    }

    /** At the end of the game. [won]: this side won. */
    fun gameEnd(won: Boolean): String? {
        if (waitingForWin) return if (won) { done = true; Ev.MISSION_DONE } else fail()
        if (!open) return null
        if (goal == "do" && event == "game_end") return if (won && (until == null)) reach() else fail()
        if ((goal == "avoid" || goal == "only") && until == null) return if (!needWin || won) { done = true; Ev.MISSION_DONE } else fail()
        return if (goal == "avoid" && needWin && won) { done = true; Ev.MISSION_DONE } else fail()
    }

    private fun state(pos: ChessPosition): Boolean {
        val b = pos.board
        val own = { p: Char -> p != ' ' && pieceColor(p) == color }
        fun countOf(kind: Char) = b.count { own(it) && it.lowercaseChar() == kind }
        return when (r.optString("state")) {
            "pawn_on" -> r.optJSONArray("squares")?.let { a -> (0 until a.length()).any { val p = b[BoardFen.index(a.getString(it))]; own(p) && p.lowercaseChar() == 'p' } } ?: false
            "pawn_count_min" -> countOf('p') >= r.optInt("value")
            "piece_count_min" -> countOf(KIND_LETTER[r.optString("piece")] ?: 'x') >= r.optInt("value")
            "no_queens" -> b.none { it.lowercaseChar() == 'q' }
            "rooks_connected" -> {
                val rooks = (0 until 64).filter { own(b[it]) && b[it].lowercaseChar() == 'r' }
                rooks.size >= 2 && rooks.indices.any { i -> (i + 1 until rooks.size).any { j -> clear(b, rooks[i], rooks[j]) } }
            }
            else -> false
        }
    }

    private fun clear(b: CharArray, a: Int, c: Int): Boolean {
        val step = when { a / 8 == c / 8 -> 1; a % 8 == c % 8 -> 8; else -> return false }
        val (lo, hi) = if (a < c) a to c else c to a
        var i = lo + step
        while (i < hi) { if (b[i] != ' ') return false; i += step }
        return true
    }

    companion object {
        val KIND_LETTER = mapOf("pawn" to 'p', "knight" to 'n', "bishop" to 'b', "rook" to 'r', "queen" to 'q', "king" to 'k')
        val KIND_NAME = KIND_LETTER.entries.associate { (k, v) -> v to k }
        val VALUE = mapOf('p' to 1, 'n' to 3, 'b' to 3, 'r' to 5, 'q' to 9, 'k' to 0)

        /** The stronger side (parent, Learner) gets a parent mission, the others a child one. */
        fun pick(pool: List<MissionDef>, color: PieceColor, strong: Boolean, rnd: Random, only: List<String>? = null): Mission? {
            // Learner (BUILD-SPEC 5): each side picks from its own pool when the rules name one.
            val list = pool.filter { it.parent == strong }.let { l -> only?.let { ids -> l.filter { it.id in ids }.ifEmpty { l } } ?: l }.ifEmpty { pool }
            return if (list.isEmpty()) null else Mission(list.random(rnd), color)
        }

        fun load(texts: JSONObject?): List<MissionDef> {
            val m = texts?.optJSONObject("missions") ?: return emptyList()
            return listOf("child" to false, "parent" to true).flatMap { (k, parent) ->
                val a = m.optJSONArray(k) ?: return@flatMap emptyList()
                (0 until a.length()).map { a.getJSONObject(it) }.map { MissionDef(it.getString("id"), it.optString("title"), it.optString("text"), it.getJSONObject("rule"), parent) }
            }
        }
    }
}
