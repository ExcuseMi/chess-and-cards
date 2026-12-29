package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.CardMoves
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PlayedMove
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor
import kotlin.random.Random

/** Battle, dungeon/BUILD-14.md: chess with cards; the d20 comes out for a card, or for every capture when that is set ([GameSetup.dice]). */
object Battle {
    private val ATTACK = mapOf('p' to 2, 'n' to 3, 'b' to 3, 'r' to 4, 'q' to 5, 'k' to 4)
    private val ARMOUR = mapOf('p' to 6, 'n' to 8, 'b' to 8, 'r' to 9, 'q' to 10)

    /** The lowest number on the die that hits: a 1 always misses, a 20 always hits. */
    fun need(attacker: Char, target: Char, bonus: Int = 0, more: Int = 0) =
        (ARMOUR.getValue(target.lowercaseChar()) + more - ATTACK.getValue(attacker.lowercaseChar()) - bonus).coerceIn(2, 20)

    /** What needs no throw. */
    const val SURE = 1
    fun hits(roll: Int, need: Int) = roll != 1 && (roll == 20 || roll >= need)
    /** In percent. */
    fun chance(need: Int) = (21 - need) * 5
    fun light(need: Int): Status = chance(need).let { if (it >= 80) Status.FIGHT_GOOD else if (it >= 65) Status.FIGHT_FAIR else Status.FIGHT_POOR }

    /**
     * Maia's move: drawn like in a normal game, so her level stays her level. Only a capture that needs a throw is weighed first
     * (MODES.md 5): hit and miss by their chance against her other likely moves; a clearly bad gamble becomes one of the good moves.
     * [value]: the expected score of the side to move.
     */
    fun choose(pos: ChessPosition, moves: List<Pair<ChessMove, Float>>, need: (ChessMove) -> Int, rnd: Random, value: (ChessPosition) -> Float): ChessMove? {
        fun draw(l: List<Pair<ChessMove, Float>>): ChessMove? { var r = rnd.nextFloat() * l.map { it.second }.sum(); for ((m, p) in l) { r -= p; if (r <= 0) return m }; return l.lastOrNull()?.first }
        val first = draw(moves) ?: return null
        if (first.captured == null || pos.inCheck || moves.size < 2) return first
        val top = (moves.take(TOP) + moves.first { it.first == first }).distinct()
        if (top.all { it.first.captured == null || need(it.first) <= SURE }) return first
        val missed by lazy { 1 - value(pos.passed()) }
        val worth = top.map { (m, _) ->
            val hit = 1 - value(pos.play(m))
            if (m.captured == null || need(m) <= SURE) hit else (chance(need(m)) / 100f).let { p -> p * hit + (1 - p) * missed }
        }
        val good = top.filterIndexed { i, _ -> worth[i] >= worth.max() - SLACK }
        return if (good.any { it.first == first }) first else draw(good)
    }

    /** Where the piece on [sq] stands after [m], or null when it was taken. */
    fun follow(sq: String, m: PlayedMove): String? = m.move.let { v -> when {
        m.missed || v.card == CardMoves.RAISE -> sq
        v.captureSquare == sq -> null
        v.from == sq && v.gone -> null
        // These two stay where they are.
        v.card == BattleCards.DUEL || v.card == BattleCards.HAWK -> sq
        v.from == sq -> v.to
        v.castle && sq[1] == v.from[1] && sq[0] == (if (v.to[0] == 'g') 'h' else 'a') -> (if (v.to[0] == 'g') "f" else "d") + sq[1]
        else -> sq
    } }

    private const val TOP = 5
    private const val SLACK = 0.15f
}

/**
 * A capture that waits for its throw: who, whom, and the number to throw, [armour] counted in. [rolls]: what the dice will show, fixed
 * before they roll; the best counts. [again]: from before 0.7, a second throw. [duel]: what the other throws in a Duel,
 * [mine] and [theirs]: what is added to each throw; the highest total wins, [need] says nothing then.
 */
data class Fight(val move: ChessMove, val need: Int, val armour: Int = 0, val rolls: List<Int> = emptyList(), val again: Boolean = false, val duel: Int? = null, val mine: List<Int> = emptyList(), val theirs: List<Int> = emptyList()) {
    /** Duel: the totals of the challenger and of the other. */
    val total get() = best + mine.sum()
    val otherTotal get() = (duel ?: 0) + theirs.sum()
    val attacker get() = move.piece
    val target get() = move.captured ?: move.piece
    val best get() = rolls.max()
    val hit get() = good(best)
    fun good(roll: Int) = if (duel != null) roll + mine.sum() > otherTotal else Battle.hits(roll, need)
    /** Duel: both the same, both stay. */
    val tie get() = duel != null && total == otherTotal
}

/**
 * Which of her Battle cards Maia plays before her move, and on what. Every card is weighed on one scale, in pawns: what it gives above
 * the move she would make, by her own judgement at her level and by what hangs at sight. It has to give more the more gems it costs, and
 * less when her gems are full or it has waited for some turns, but never nothing. A weak Maia looks less often and misjudges by a pawn or so.
 */
object BattleBot {
    /** [move]: the move the card is, or her own move after it. [square]: the piece that gets the card. */
    data class Plan(val card: CardType, val move: ChessMove, val square: String? = null)

    /** For the measurements: per look the worth of doing nothing (card null), and what each card would give above what it has to. */
    @Volatile var trace: ((CardType?, Float) -> Unit)? = null

    /** How often she thinks of her cards. */
    fun notices(elo: Int) = (0.6f + (elo - 600) / 2600f).coerceIn(0.6f, 0.95f)
    /** In pawns, how far she is off when she judges a card. */
    fun misses(elo: Int) = ((1800 - elo) / 600f).coerceIn(0f, 2f)

    /**
     * [own]: the move she would make. [armoured]: squares with a card. [raise]: the fallen pieces she can pay for. [waited]: her turns with a card
     * she could pay and did not play. [foeCards]: what a dragon could burn, 0: it cannot. [off]: [misses]. [picky]: what a card has to give, times this. [late]: no time left to ask more.
     */
    fun choose(pos: ChessPosition, own: ChessMove, cards: List<CardType>, a: CardAnswers, armoured: Set<String>, full: Boolean, need: (ChessMove) -> Int, value: (ChessPosition) -> Float, raise: List<ChessMove> = a.raise,
               waited: (CardType) -> Int = { 0 }, foeCards: Int = 0, off: Float = 0f, picky: Float = 1f, rnd: Random = Random(pos.fen.hashCode()), late: () -> Boolean = { false }): Plan? {
        val me = pos.sideToMove
        fun at(fen: String) = ChessPosition.fromFen(fen)
        // The network takes most of her turn, so it is asked about the best few at sight only, and never twice about one position.
        val known = HashMap<String, Float>()
        fun ask(p: ChessPosition) = known.getOrPut(p.fen) { value(p) }
        /** Her expected score after the move [m] with the board of [fen]. */
        fun after(fen: String) = 1 - ask(at(fen))
        fun worth(m: ChessMove): Float {
            val hit = after(m.fenAfter)
            if (m.captured == null || pos.inCheck || need(m) <= Battle.SURE) return hit
            val p = Battle.chance(need(m)) / 100f
            return p * hit + (1 - p) * (1 - ask(pos.passed()))
        }
        /** The most she can lose on this board when the other side takes. */
        fun hangs(b: CharArray) = (0 until 64).filter { b[it] != ' ' && pieceColor(b[it]) == me && b[it].lowercaseChar() != 'k' }.maxOfOrNull { Tactics.exchange(b, it, me.opposite) } ?: 0
        /** At sight, in pawns: what it takes, less what hangs after it. */
        fun sight(m: ChessMove): Double =
            (m.captured?.takeIf { m.back == null }?.let(Tactics::value) ?: 0) * (if (m.miss != null || need(m) > Battle.SURE && m.captured != null) Battle.chance(need(m)) / 100.0 else 1.0) + (if (m.promotion?.lowercaseChar() == 'q') 8 else 0) - hangs(at(m.fenAfter).board)
        val base by lazy { worth(own) }; val seen = sight(own)
        trace?.invoke(null, base)
        // Nearly always worth it: a whole piece, or 60 % for one.
        if (CardType.RESURRECT in cards && raise.isNotEmpty()) {
            val top = raise.maxOf { Tactics.value(it.piece) }
            raise.filter { Tactics.value(it.piece) == top }.take(4).map { it to worth(it) }.maxBy { it.second }.takeIf { it.second >= base - 0.02f }?.let { return Plan(CardType.RESURRECT, it.first) }
        }
        if (CardType.SECOND_CHANCE in cards) a.options(CardType.SECOND_CHANCE).firstOrNull()?.let { return Plan(CardType.SECOND_CHANCE, it) }

        val good = ArrayList<Pair<Plan, Float>>()
        /** [gain] in pawns above her own move. */
        fun offer(p: Plan, gain: Float) {
            val ask = picky * (0.5f + 0.25f * COST.getOrDefault(p.card, 2)) * (if (full) 0.6f else 1f) * (if (waited(p.card) >= 3) 0.6f else 1f)
            // Wrong by [off] at most both ways, but what clearly hurts she sees too: the weakest lets a pawn slip.
            val seems = gain + off * (rnd.nextFloat() + rnd.nextFloat() - 1f)
            trace?.invoke(p.card, gain - ask); if (seems > ask && gain > -0.2f - 0.55f * off) good += p to seems - ask
        }
        /** Both judgements: her own says little when the game is nearly decided, what hangs says it still. */
        fun both(worth: Float, sight: Double, than: Double = seen) = 0.65f * (pawns(worth) - pawns(base)) + 0.35f * (sight - than).toFloat()
        /** What a card could do: at sight in pawns above her own move, and the whole judgement. */
        class Option(val at: Double, val judge: () -> Unit)
        val options = ArrayList<Option>()
        for (card in cards) if (card.moves && card != CardType.RESURRECT) {
            // A pawn that gets to the end becomes a queen: the screen does not say another piece.
            val l = (if (card == CardType.HASTE) a.haste else a.options(card)).filter { (it.promotion?.lowercaseChar() ?: 'q') == 'q' }.let { l -> if (l.size > 60) l.shuffled(Random(pos.fen.hashCode())).take(60) else l }.map { it to (if (card == CardType.HASTE) sharp(pos, it, need) else sight(it)) }.sortedByDescending { it.second }
            fun add(m: ChessMove, sight: Double, than: Double = seen, worth: () -> Float) { options += Option(sight - than) { offer(Plan(card, m), both(worth(), sight, than)) } }
            when (card) {
                CardType.WOLVERINE -> for ((m, s) in l.take(3)) {
                    fun best(p: ChessPosition, sq: String, on: Map<String, io.github.excusemi.evo.chesscore.Mark>) = BattleCards.bites(p, sq, on).maxByOrNull { Battle.chance(need(it)) * (Tactics.value(it.captured!!) - 0.5 * hangs(at(it.fenAfter).board)) }
                    fun gives(b: ChessMove?) = b?.let { Tactics.value(it.captured!!) * Battle.chance(need(it)) / 100.0 } ?: 0.0
                    fun then(p: ChessPosition, b: ChessMove?): Float { val stop = 1 - ask(p.passed()); return if (b == null) stop else (Battle.chance(need(b)) / 100f).let { c -> maxOf(stop, c * after(b.fenAfter) + (1 - c) * stop) } }
                    val mid = at(m.fenAfter); val bite = best(mid, m.to, a.marks - m.to - m.from)
                    if (need(m) <= Battle.SURE) add(m, s + gives(bite)) { then(mid, bite) }
                    // At an armour: the hit and what follows, or the second try.
                    else { val p = Battle.chance(need(m)) / 100f; val retry = best(pos, m.from, a.marks); add(m, s + p * gives(bite) + (1 - p) * gives(retry)) { p * then(mid, bite) + (1 - p) * then(pos, retry) } }
                }
                CardType.DUEL -> for ((m, _) in l.filter { Tactics.value(it.first.piece) >= 3 }.take(3)) {
                    val v = Tactics.value(m.piece)
                    add(m, 0.545 * (v - hangs(at(m.fenAfter).board)) - 0.41 * (v + hangs(at(m.lose!!).board)) - 0.045 * hangs(at(m.miss!!).board)) { 0.545f * after(m.fenAfter) + 0.045f * after(m.miss!!) + 0.41f * after(m.lose!!) }
                }
                CardType.HAWK -> for ((m, s) in l.take(3)) add(m, s) { val p = Battle.chance(need(m)) / 100f; p * after(m.fenAfter) + (1 - p) * after(m.miss!!) }
                // Before her move: the board it leaves, with her to move, against the board as it is.
                CardType.RAM, CardType.BODYGUARD, CardType.RESCUE -> { val now = -hangs(pos.board).toDouble(); for ((m, s) in l.take(4)) add(m, s, now) { ask(at(m.fenAfter)) } }
                CardType.HASTE -> for ((m, s) in l.take(4)) options += Option(s - seen) { offer(Plan(card, m), both(after(m.fenAfter), sight(m))) }
                else -> for ((m, s) in l.take(4)) add(m, s) { after(m.fenAfter) }
            }
        }
        for (o in options.sortedByDescending { it.at }) { if (known.size >= ASKS || late()) break; if (o.at > -2) o.judge() }
        val b = pos.play(own).board
        for (card in cards) if (card.mark != null && card != CardType.FREEZE) guard(pos, own, armoured, if (full && waited(card) >= 3) null else 2)?.takeIf { card == CardType.ARMOUR || pos.board[BoardFen.index(it)].lowercaseChar() != 'q' }
            ?.let { sq -> offer(Plan(card, own, sq), 0.3f + 0.5f * Tactics.exchange(b, BoardFen.index(if (sq == own.from) own.to else sq), me.opposite)) }
        if (CardType.FREEZE in cards) freezes(pos, own).filter { it.first !in armoured }.sortedByDescending { it.second }.take(3).firstOrNull { (sq, _) -> own in BattleCards.beforeFreeze(pos, a.marks, sq) }?.let { (sq, g) -> offer(Plan(CardType.FREEZE, own, sq), g) }
        if (CardType.FIRE_DRAGON in cards && foeCards > 0) offer(Plan(CardType.FIRE_DRAGON, own), 0.38f)

        return good.maxByOrNull { it.second }?.first
    }

    /** Wolverine's second capture: the best of [l], or null when stopping is better. */
    fun bite(pos: ChessPosition, l: List<ChessMove>, need: (ChessMove) -> Int, value: (ChessPosition) -> Float): ChessMove? {
        val stop = 1 - value(pos.passed())
        fun worth(m: ChessMove) = (Battle.chance(need(m)) / 100f).let { p -> p * (1 - value(ChessPosition.fromFen(m.fenAfter))) + (1 - p) * stop }
        return l.sortedByDescending { Battle.chance(need(it)) * Tactics.value(it.captured!!) }.take(3).map { it to worth(it) }.maxByOrNull { it.second }?.takeIf { it.second > stop }?.first
    }

    /** So many positions she asks the network about, with her own move; the last card may take three more. */
    private const val ASKS = 5

    private fun pawns(expected: Float) = Score.pawns(expected.coerceIn(0.02f, 0.98f)).toFloat()
    private val COST = mapOf(CardType.WOLVERINE to 4, CardType.BODYGUARD to 4, CardType.HAWK to 3, CardType.TELEPORT to 3, CardType.FREEZE to 3, CardType.NINE_LIVES to 3, CardType.SPEAR to 1)

    /** Freeze after [own], with what it gives in pawns: the only piece that takes one of hers next, or a piece she wins when it cannot run. */
    private fun freezes(pos: ChessPosition, own: ChessMove): List<Pair<String, Float>> {
        val b = pos.play(own).board; val me = pos.sideToMove; val l = ArrayList<Pair<String, Float>>()
        for (i in 0 until 64) if (b[i] != ' ' && b[i].lowercaseChar() != 'k') {
            if (pieceColor(b[i]) == me) { val loss = Tactics.exchange(b, i, me.opposite); if (loss >= 2) Threats.attackers(b, i, me.opposite).singleOrNull()?.takeIf { b[it].lowercaseChar() != 'k' }?.let { l += BoardFen.square(it) to 0.6f * loss } }
            else if (Tactics.value(b[i]) >= 3) { val win = Tactics.exchange(b, i, me); if (win >= 2) l += BoardFen.square(i) to 0.45f * win }
        }
        return l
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
