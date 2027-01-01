package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject

/** The Shield's word about [m], from what the best move ([top]) and [m] ([mine]) are worth: 0 nothing, 1 a small mistake, 2 a mistake, 3 a big one. In the game and in Review. */
internal fun shieldGrade(rules: Rules, before: ChessPosition, m: ChessMove, top: Float, mine: Float): Int {
    val g = rules.shieldGrades.count { top - mine >= it }
    // Far ahead or behind a piece hardly changes the chance; giving one away still deserves a word.
    return if (g < 2 && Shades.pawns(top) - Shades.pawns(mine) >= 2f && Tactics.blunderLoss(before, m, 3) > 0) 2 else g
}

/**
 * What the helping cards did in a game, or could have done, for Review (owner, 2026-12-30: "more info on the usefulness of which cards").
 * Only what is certain: a card in the hand is named when its own check, asked again, would have spoken at that move. From the [Tape], so older games have it too.
 */
class CardUse(private val r: Replay, private val lines: List<JSONObject>) {
    /** Move n: the square the Shield warned about, the last time that turn was played. */
    private val warned: Map<Int, String> = HashMap<Int, String>().also { w ->
        var n = 0
        for (l in lines) when (l.optString("k")) {
            // A move that waits for the answer to the question is not counted yet.
            "state" -> l.optJSONObject("state")?.takeIf { !it.has("tail") }?.let { s -> n = s.optInt("plies") - r.from; w.keys.removeAll { it > n + 1 } }
            // The move it speaks about may be counted already, while the Shield was still thinking.
            "ev" -> if (l.optString("id") == Ev.BLUNDER_GUARD_FIRE && l.optBoolean("shield")) listOf(n + 1, n).firstOrNull { it in 1..r.last && r.mover(it).name == l.optString("side") }?.let { w[it] = l.optString("square") }
        }
    }
    /** Moves where the Shield spoke and another move was played. */
    val saved: Set<Int> = warned.filter { (n, sq) -> r.moves[n - 1].to != sq }.keys
    fun savedOf(c: PieceColor) = saved.count { r.mover(it) == c }

    /** The text to show at mistake [n]; null: nothing that is sure. Asks the engine, and [judge] for what Stockfish decides in the game too: not on the screen's thread. */
    fun at(n: Int, engine: Engine, rules: Rules, judge: () -> Judge? = { null }): String? {
        if (r.setup.battle || n !in 1..r.last) return null
        val c = r.mover(n); val p = r.positions[n - 1]; val m = r.moves[n - 1]
        if (warned[n] == m.to) return "use_warned"
        // One card in a turn: with another one played this would only be hindsight.
        if (r.cards[n].orEmpty().any { it.first == c }) return null
        val h = PlayOn.moment(r, lines, n - 1)?.optJSONObject(c.name) ?: return null
        val v = Hand.versions(h.optString("versions"))
        val had = h.optString("cards").split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }.filter { rules.cost(it, v[it] ?: 1) <= h.optInt("mana") }.toSet()
        val seen = HashMap<String, Analysis>(); val advice = Advice(rules) { q -> seen.getOrPut(q.fen) { engine.analyze(q, rules.evalElo) } }
        fun loses(x: ChessMove) = Tactics.blunderLoss(p, x, rules.shieldLossPawns)
        val free = h.optInt("shield") <= 0
        /** As in the game: Stockfish says it, upgraded also a small mistake; without it the count of the exchanges. */
        fun warns(): Boolean {
            val lost = loses(m); if (lost >= 100) return true
            runCatching { Judge.compare(p, m, rules.shieldNodes, judge) }.getOrNull()?.let { (top, mine) -> return shieldGrade(rules, p, m, top, mine) >= if ((v[CardType.SHIELD] ?: 1) > 1) 1 else 2 }
            return lost > 0 && !advice.worthIt(p, p.play(m)) && (!rules.guardNeedsSafeMove || p.legalMoves.any { loses(it) == 0 })
        }
        fun loose() = runCatching { judge()?.use { Loose.of(it, p, c).yours } }.getOrNull() ?: Tactics.dangers(p, c)
        return when {
            free && CardType.SHIELD in had && warns() -> "use_shield"
            // The piece that was taken next stood in danger already.
            CardType.LOOSE_PIECES in had && r.moves.getOrNull(n)?.captureSquare?.let { sq -> sq != m.to && loose().any { it.square == sq } } == true -> "use_loose_pieces"
            free && CardType.SECOND_OPINION in had && advice.weigh(p, m) == Advice.Verdict.AGAIN -> "use_second_opinion"

            else -> null
        }
    }
}
