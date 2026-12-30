package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject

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

    /** The text to show at mistake [n]; null: nothing that is sure. Asks the engine: not on the screen's thread. */
    fun at(n: Int, engine: Engine, rules: Rules): String? {
        if (r.setup.battle || n !in 1..r.last) return null
        val c = r.mover(n); val p = r.positions[n - 1]; val m = r.moves[n - 1]
        if (warned[n] == m.to) return "use_warned"
        // One card in a turn: with another one played this would only be hindsight.
        if (r.cards[n].orEmpty().any { it.first == c }) return null
        val h = PlayOn.moment(r, lines, n - 1)?.optJSONObject(c.name) ?: return null
        val had = h.optString("cards").split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }.filter { rules.cost(it) <= h.optInt("mana") }.toSet()
        val seen = HashMap<String, Analysis>(); val advice = Advice(rules) { q -> seen.getOrPut(q.fen) { engine.analyze(q, rules.evalElo) } }
        fun loses(x: io.github.excusemi.evo.chesscore.ChessMove) = Tactics.blunderLoss(p, x, rules.shieldLossPawns)
        val free = h.optInt("shield") <= 0
        return when {
            free && CardType.SHIELD in had && loses(m).let { it >= 100 || it > 0 && !advice.worthIt(p, p.play(m)) } && (!rules.guardNeedsSafeMove || p.legalMoves.any { loses(it) == 0 }) -> "use_shield"
            // The piece that was taken next stood in danger already.
            CardType.LOOSE_PIECES in had && r.moves.getOrNull(n)?.captureSquare?.let { sq -> sq != m.to && Tactics.dangers(p, c).any { it.square == sq } } == true -> "use_loose_pieces"
            free && CardType.SECOND_OPINION in had && advice.weigh(p, m) == Advice.Verdict.AGAIN -> "use_second_opinion"
            CardType.ADVISOR in had -> "use_advisor"
            else -> null
        }
    }
}
