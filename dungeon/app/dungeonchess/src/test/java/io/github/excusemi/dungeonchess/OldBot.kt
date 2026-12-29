package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor
import kotlin.random.Random

/** The card choice of 0.7.0, kept as it was: the other player in [BotStats], so that a change of [BattleBot] shows in the score. */
object OldBot {
    /** [move]: the move the card is, or her own move after it. [square]: the piece that gets the armour. */
    

    fun notices(elo: Int) = (0.45f + (elo - 600) / 1600f).coerceIn(0.3f, 0.95f)

    /** [own]: the move she would make. [armoured]: squares with armour. */
    fun choose(pos: ChessPosition, own: ChessMove, cards: List<CardType>, a: CardAnswers, armoured: Set<String>, full: Boolean, need: (ChessMove) -> Int, value: (ChessPosition) -> Float, /** The fallen pieces she can pay for. */ raise: List<ChessMove> = a.raise): BattleBot.Plan? {
        fun worth(m: ChessMove): Float {
            val hit = 1 - value(pos.play(m))
            if (m.captured == null || pos.inCheck) return hit
            if (need(m) <= Battle.SURE) return hit
            val p = Battle.chance(need(m)) / 100f
            return p * hit + (1 - p) * (1 - value(pos.passed()))
        }
        val base by lazy { worth(own) }
        fun best(l: List<ChessMove>, gain: Float) = l.map { it to worth(it) }.maxByOrNull { it.second }?.takeIf { it.second >= base + gain }?.first
        if (CardType.RESURRECT in cards && raise.isNotEmpty()) {
            val top = raise.maxOf { Tactics.value(it.piece) }
            best(raise.filter { Tactics.value(it.piece) == top }.take(4), -0.02f)?.let { return BattleBot.Plan(CardType.RESURRECT, it) }
        }
        if (CardType.HASTE in cards) {
            val l = a.haste.map { it to sharp(pos, it, need) }.filter { it.second > 0.4 }.sortedByDescending { it.second }.take(5).map { it.first }
            best(l, 0.08f)?.let { return BattleBot.Plan(CardType.HASTE, it) }
        }
        // Nearly always worth it: 60 % for a whole piece.
        if (CardType.SECOND_CHANCE in cards) a.options(CardType.SECOND_CHANCE).firstOrNull()?.let { return BattleBot.Plan(CardType.SECOND_CHANCE, it) }
        more(pos, own, cards, a, need, value, base)?.let { return it }
        for (card in cards) if (card.mark != null && card != CardType.FREEZE) guard(pos, own, armoured, if (full) null else 2)?.takeIf { card == CardType.ARMOUR || pos.board[BoardFen.index(it)].lowercaseChar() != 'q' }?.let { return BattleBot.Plan(card, own, it) }
        if (CardType.FREEZE in cards) freeze(pos, own)?.takeIf { it !in armoured }?.let { sq -> if (own in BattleCards.beforeFreeze(pos, a.marks, sq)) return BattleBot.Plan(CardType.FREEZE, own, sq) }
        return null
    }

    /**
     * The cards of 0.7. Each card's options are first ranked at sight (what is taken, what hangs after it), then the best few are weighed
     * with [value]: a throw by its chance, a card before the move by the position it leaves her. The dearer the card, the more it has to give.
     */
    private fun more(pos: ChessPosition, own: ChessMove, cards: List<CardType>, a: CardAnswers, need: (ChessMove) -> Int, value: (ChessPosition) -> Float, base: Float): BattleBot.Plan? {
        var best: BattleBot.Plan? = null; var gain = 0f; val me = pos.sideToMove
        fun at(fen: String) = ChessPosition.fromFen(fen)
        fun offer(p: BattleBot.Plan, worth: Float) { val g = worth - base - 0.03f - 0.015f * COST.getOrDefault(p.card, 2); if (g > gain) { gain = g; best = p } }
        fun sight(m: ChessMove): Double {
            val b = at(m.fenAfter).board; val lost = (0 until 64).filter { b[it] != ' ' && pieceColor(b[it]) == me && b[it].lowercaseChar() != 'k' }.maxOfOrNull { Tactics.exchange(b, it, me.opposite) } ?: 0
            return (m.captured?.takeIf { m.back == null }?.let(Tactics::value) ?: 0) * (if (m.miss != null) Battle.chance(need(m)) / 100.0 else 1.0) - lost
        }
        for (card in cards) if (card.moves && card != CardType.HASTE && card != CardType.RESURRECT) {
            val l = a.options(card).let { l -> if (l.size > 60) l.shuffled(Random(pos.fen.hashCode())).take(60) else l }.sortedByDescending(::sight)
            when (card) {
                CardType.WOLVERINE -> for (m in l.take(3)) {
                    val mid = at(m.fenAfter); val stop = 1 - value(mid.passed())
                    val bite = BattleCards.bites(mid, m.to).maxOfOrNull { x -> val p = Battle.chance(need(x)) / 100f; p * (1 - value(at(x.fenAfter))) + (1 - p) * stop } ?: stop
                    offer(BattleBot.Plan(card, m), maxOf(bite, stop))
                }
                CardType.DUEL -> for (m in l.filter { Tactics.value(it.piece) >= 3 }.take(2)) offer(BattleBot.Plan(card, m), 0.545f * (1 - value(at(m.fenAfter))) + 0.045f * (1 - value(at(m.miss!!))) + 0.41f * (1 - value(at(m.lose!!))))
                CardType.HAWK -> for (m in l.take(3)) { val p = Battle.chance(need(m)) / 100f; offer(BattleBot.Plan(card, m), p * (1 - value(at(m.fenAfter))) + (1 - p) * (1 - value(at(m.miss!!)))) }
                CardType.RAM, CardType.BODYGUARD, CardType.RESCUE -> for (m in l.take(4)) offer(BattleBot.Plan(card, m), value(at(m.fenAfter)))
                else -> for (m in l.take(4)) offer(BattleBot.Plan(card, m), 1 - value(at(m.fenAfter)))
            }
        }
        return best
    }
    private val COST = mapOf(CardType.WOLVERINE to 4, CardType.BODYGUARD to 4, CardType.HAWK to 3, CardType.TELEPORT to 3, CardType.SPEAR to 1)

    /** Freeze: the piece that takes one of hers next, when nothing else can. */
    fun freeze(pos: ChessPosition, own: ChessMove): String? {
        val sq = guard(pos, own, emptySet(), 3) ?: return null; val b = pos.board
        return Threats.attackers(b, BoardFen.index(sq), pos.sideToMove.opposite).singleOrNull()?.takeIf { b[it].lowercaseChar() != 'k' }?.let(BoardFen::square)
    }

    /** Her piece that needs an armour most after [own], where it stands now: it loses at least [loss] when it is taken (null: any attacked piece will do). */
    fun guard(pos: ChessPosition, own: ChessMove, armoured: Set<String>, loss: Int?): String? {
        val b = pos.play(own).board
        val i = (0 until 64).filter { b[it] != ' ' && pieceColor(b[it]) == pos.sideToMove && Tactics.value(b[it]) >= 3 && Threats.attackers(b, it, pos.sideToMove.opposite).isNotEmpty() }
            .filter { loss == null || Tactics.exchange(b, it, pos.sideToMove.opposite) >= loss }.maxByOrNull { Tactics.exchange(b, it, pos.sideToMove.opposite) * 10 + Tactics.value(b[it]) }
        val sq = i?.let(BoardFen::square)?.let { if (it == own.to) own.from else it } ?: return null
        return sq.takeIf { it !in armoured && pos.board[BoardFen.index(it)].let { p -> p != ' ' && p.lowercaseChar() != 'k' } }
    }

    /** What a haste move does at first sight, in pawns: what it takes, a fork, a queen, less what it leaves to be taken. */
    private fun sharp(pos: ChessPosition, m: ChessMove, need: (ChessMove) -> Int): Double {
        val after = pos.play(m); if (after.isCheckmate) return 100.0
        val lost = Tactics.exchange(after.board, BoardFen.index(m.to), pos.sideToMove.opposite)
        val fork = CardSense.forkVictims(pos, m).let { if (it.size >= 2) 2.5 else 0.0 }
        return (m.captured?.let { Tactics.value(it) * Battle.chance(need(m)) / 100.0 } ?: 0.0) + fork + (if (m.promotion?.lowercaseChar() == 'q') 8.0 else 0.0) + (if (after.inCheck) 0.5 else 0.0) - lost
    }
}
