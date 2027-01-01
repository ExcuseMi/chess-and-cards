package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import java.io.File

/**
 * "Your mistakes" (owner 2027-01-01): the big mistakes of somebody's last games for which he has not found a better move himself yet.
 * The list never says what kind of mistake it was: that would be half the answer. No Android in here; not for the screen's thread.
 */
object OpenMistakes {
    /** Only the last games: what is older goes by itself, so that the list stays short. */
    const val GAMES = 6
    /** Move [n] of game [id]; [shown]: he asked for the answer, so it comes back behind the others. */
    data class One(val id: String, val n: Int, val number: Int, val fen: String, val from: String, val to: String, val setup: GameSetup, val white: Boolean, val shown: Boolean) { val key get() = "$id $n" }

    /** Of player [who] (empty: a guest), the oldest first. [by]: who must have judged the games, as Review will ask it. */
    fun of(dir: File, who: String, by: String?): List<One> = Replay.games(dir, who).filter { (o, s) -> !Tape.practice(o) && !s.battle && o.has("result") }.take(GAMES).asReversed().flatMap { (o, _) ->
        runCatching { one(o, dir, who, by) }.getOrDefault(emptyList()) }.sortedBy { it.shown }
    private fun one(o: JSONObject, dir: File, who: String, by: String?): List<One> {
        val id = o.optString("id"); val r = Replay.open(dir, id, by)?.takeIf { it.done } ?: return emptyList(); val me = Replay.side(r.setup, who)
        // A move that only cost the most of a game without big mistakes is no big mistake.
        return r.faults.keys.filter { r.mover(it) == me && it !in r.costly && it !in r.solved }.map { n -> val m = r.moves[n - 1]; One(id, n, r.number(n), r.positions[n - 1].fen, m.from, m.to, r.setupAt(n), me == PieceColor.WHITE, n in r.known) }
    }
}
