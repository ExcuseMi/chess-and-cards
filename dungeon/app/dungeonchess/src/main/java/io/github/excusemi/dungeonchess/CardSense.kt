package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.Mark
import io.github.excusemi.evo.chesscore.CardMoves
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/** An enemy [piece] on [square] and the [squares] next to a king it aims at. */
data class Aim(val piece: Char, val square: String, val squares: List<String>)
/** Attackers as the lines of a list, each with the dot of its light. */
data class Aims(val list: List<Aim>)

/**
 * What a card can point at in a position: used to deal only useful cards, to refuse a card that has nothing to say, and
 * for its answer. Every move named here is checked: it loses no piece and allows no mate.
 */
object CardSense {
    /** A card's answer: a [move], squares and pieces to light. */
    data class Plan(val move: ChessMove?, val squares: List<String> = emptyList(), val targets: List<String> = emptyList())

    fun safe(pos: ChessPosition, m: ChessMove) = runCatching { Tactics.blunderLoss(pos, m, 2) == 0 }.getOrDefault(false)

    /** Free Lunch: the best capture that wins something and is safe. */
    fun lunch(pos: ChessPosition, ok: (ChessMove) -> Boolean = { safe(pos, it) }): ChessMove? = Threats.analyze(pos).freeCaptures.map { it.move }.take(6).firstOrNull(ok)

    /** Enemy pieces the moved piece attacks at once: the king, a dearer piece or one without a guard. */
    fun forkVictims(pos: ChessPosition, m: ChessMove): List<String> {
        val me = pos.sideToMove
        val b = runCatching { pos.play(m).board }.getOrNull() ?: return emptyList()
        val to = BoardFen.index(m.to)
        val mine = Tactics.value(b[to])
        return (0 until 64).filter { i ->
            b[i] != ' ' && pieceColor(b[i]) != me && b[i].lowercaseChar() != 'p' && to in Threats.attackers(b, i, me) &&
                (b[i].lowercaseChar() == 'k' || Tactics.value(b[i]) > mine || Threats.attackers(b, i, me.opposite).isEmpty())
        }.map(BoardFen::square)
    }

    /** Pitchfork: a safe move that attacks two at once, the biggest catch first. Not when a whole piece can simply be taken. */
    fun fork(pos: ChessPosition, ok: (ChessMove) -> Boolean = { safe(pos, it) }): Plan? {
        val m = pos.legalMoves.map { it to forkVictims(pos, it) }.filter { it.second.size >= 2 }
            .sortedByDescending { (_, v) -> v.sumOf { s -> val p = pos.board[BoardFen.index(s)]; if (p.lowercaseChar() == 'k') 10 else Tactics.value(p) } }
            .take(6).filter { ok(it.first) }.ifEmpty { return null }.let { l ->
                // Of two forks the one that wins the most for sure, as the Fox counts it.
                val stop = System.nanoTime() + 300_000_000L; val base = Tactics.material(pos.board, pos.sideToMove)
                if (l.size == 1) l[0] else l.maxByOrNull { (x, _) -> runCatching { Tactics.sureGain(pos, x, base, Hunt.NEED, stop) }.getOrNull() ?: 0 }!! }
        val free = lunch(pos, ok)
        if (free != null && free.uci != m.first.uci && Tactics.value(pos.board[BoardFen.index(free.to)]) >= 3) return null
        return Plan(m.first, listOf(m.first.from), m.second)
    }

    /** Stable Boy: knights and bishops still on their first square that can go somewhere safe. */
    fun sleepers(pos: ChessPosition, ok: (ChessMove) -> Boolean = { safe(pos, it) }): List<String> {
        val white = pos.sideToMove == PieceColor.WHITE
        val home = if (white) mapOf("b1" to 'N', "g1" to 'N', "c1" to 'B', "f1" to 'B') else mapOf("b8" to 'n', "g8" to 'n', "c8" to 'b', "f8" to 'b')
        return home.filter { (sq, p) -> pos.board[BoardFen.index(sq)] == p && pos.legalMoves.any { it.from == sq && ok(it) } }.keys.toList()
    }

    /** Knights, bishops, rooks and the queen of [side] that still stand on their first square. */
    fun atHome(pos: ChessPosition, side: PieceColor, /** The first rank of this game: Freestyle has its own. */ row: String = ROW): Int {
        val r = if (side == PieceColor.WHITE) 1 else 8
        return row.lowercase().withIndex().count { (i, p) -> p != 'k' && pos.board[BoardFen.index("${'a' + i}$r")] == (if (side == PieceColor.WHITE) p.uppercaseChar() else p) }
    }

    /** Moat: enemy pieces that aim at the squares next to [side]'s king, and those squares. */
    fun kingAim(pos: ChessPosition, side: PieceColor = pos.sideToMove): Plan {
        val k = pos.kingSquare(side)?.let(BoardFen::index) ?: return Plan(null)
        val zone = (-1..1).flatMap { dr -> (-1..1).map { df -> k % 8 + df to k / 8 + dr } }.filter { (f, r) -> f in 0..7 && r in 0..7 }.map { (f, r) -> r * 8 + f }
        val hit = zone.associateWith { Threats.attackers(pos.board, it, side.opposite) }.filterValues { it.isNotEmpty() }
        return Plan(null, hit.keys.map(BoardFen::square), hit.values.flatten().distinct().map(BoardFen::square))
    }

    /** Moat, attacker by attacker, the most dangerous first: who aims at the most squares, then the dearest piece. */
    fun aims(pos: ChessPosition, side: PieceColor = pos.sideToMove): List<Aim> {
        val p = kingAim(pos, side); val near = p.squares.associateWith { Threats.attackers(pos.board, BoardFen.index(it), side.opposite).map(BoardFen::square) }
        return p.targets.map { t -> Aim(pos.board[BoardFen.index(t)], t, near.filterValues { t in it }.keys.sorted()) }
            .sortedWith(compareByDescending<Aim> { it.squares.size }.thenByDescending { Tactics.value(it.piece) }.thenBy { it.square })
    }

    /** The position as if it were [side]'s turn (null when that is not a legal position). */
    fun forSide(pos: ChessPosition, side: PieceColor): ChessPosition? {
        if (pos.sideToMove == side) return pos
        if (pos.inCheck) return null
        val f = pos.fen.split(' ').toMutableList()
        f[1] = if (side == PieceColor.WHITE) "w" else "b"; f[3] = "-"
        return runCatching { ChessPosition.fromFen(f.joinToString(" ")) }.getOrNull()
    }

    const val ROW = "rnbqkbnr"

    /** Whether [card] can say or do something for the side to move in [pos]. */
    fun useful(card: CardType, pos: ChessPosition): Boolean = CardAnswers(pos, pos.sideToMove).useful(card)
}

/**
 * What the cards of [side] can say in the position [at]. Everything is worked out once and remembered, "no" as well as
 * "yes". Never on the screen's thread: [work] runs in the background, and the screen reads it when [ready].
 */
class CardAnswers(private val at: ChessPosition, val side: PieceColor, /** Battle: what [side] has lost, small letters. */ private val lost: String? = null, private val behind: Int = 3,
    /** Battle: what lies on the pieces, and the piece [side] has just lost with the square it stood on. */ val marks: Map<String, Mark> = emptyMap(), private val fell: Pair<Char, String>? = null, private val row: String = CardSense.ROW) {
    val fen: String = at.fen
    @Volatile var ready = false; private set
    private val stop = System.nanoTime() + LIMIT_NS
    private val pos by lazy { CardSense.forSide(at, side) }
    private val checked = HashMap<String, Boolean>()
    /** One check per move; out of time: not called safe. */
    private fun ok(m: ChessMove): Boolean = synchronized(checked) { checked.getOrPut(m.uci) { (ready || System.nanoTime() < stop) && CardSense.safe(pos!!, m) } }
    private fun <T> answer(card: CardType, f: (ChessPosition) -> T?): Lazy<T?> = lazy { onAnswer?.invoke(fen, side, card); pos?.let { p -> runCatching { f(p) }.getOrNull() } }

    val lunch: ChessMove? by answer(CardType.FREE_LUNCH) { CardSense.lunch(it, ::ok) }
    val fork: CardSense.Plan? by answer(CardType.PITCHFORK) { CardSense.fork(it, ::ok) }
    /** Knights and bishops at home that can go somewhere safe. */
    val sleepers: List<String>? by answer(CardType.STABLE_BOY) { CardSense.sleepers(it, ::ok) }
    /** Each of them with its own safe squares, in the order of the board. */
    val wakes: List<Pair<String, List<String>>> by lazy {
        sleepers.orEmpty().sorted().map { s -> s to pos!!.legalMoves.filter { it.from == s && ok(it) }.map { it.to }.distinct() }
    }
    val aim: CardSense.Plan? by answer(CardType.MOAT) { CardSense.kingAim(it) }
    /** Any check, capture or real attack. */
    private val scent by lazy { pos?.let { p -> runCatching { Tracks.any(p) }.getOrNull() } != false }
    private val danger: Boolean? by answer(CardType.DANGER_SENSE) { Tactics.dangers(it, side).isNotEmpty() }

    /** Whether [card] can say or do something. */
    fun useful(card: CardType): Boolean = when (card) {
        CardType.SEER, CardType.ADVISOR, CardType.HOURGLASS, CardType.SHIELD, CardType.TIME_TRAVELLER, CardType.TREASURE_CHEST,
        CardType.AMBUSH, CardType.CRYSTAL_BALL, CardType.FIRE_DRAGON, CardType.DOUBLE_OR_NOTHING, CardType.SECOND_OPINION, CardType.PAYDAY, CardType.LOOSE_PIECES, CardType.PICK_A_CARD, CardType.BIGGER_POUCH, CardType.TRUE_COLORS, CardType.UPGRADE -> true
        CardType.TRACKER -> scent
        // In check there is no "if you do nothing".
        CardType.SPY -> !(at.inCheck && at.sideToMove == side)
        CardType.THREE_DOORS -> (pos?.legalMoves?.size ?: 9) >= 3
        // It has to be able to earn back more than it costs.
        CardType.MARCHING_ORDERS -> CardSense.atHome(at, side, row) >= 2
        CardType.DANGER_SENSE -> danger == true
        CardType.FREE_LUNCH -> lunch != null
        CardType.STABLE_BOY -> !sleepers.isNullOrEmpty()
        CardType.PITCHFORK -> fork != null
        CardType.MOAT -> (aim?.targets?.size ?: 0) >= 2
        CardType.ARMOUR -> free && pos!!.board.any { it != ' ' && pieceColor(it) == side && it.lowercaseChar() != 'k' }
        CardType.NINE_LIVES, CardType.PORCUPINE -> free && pos!!.board.any { it != ' ' && pieceColor(it) == side && it.lowercaseChar() !in "kq" }
        CardType.FREEZE -> free && pos!!.board.any { it != ' ' && pieceColor(it) != side && it.lowercaseChar() != 'k' }
        // Nearly always, and hundreds of ways: worked out when it is played.
        CardType.TELEPORT -> free && pos!!.board.any { it != ' ' && pieceColor(it) == side && it.lowercaseChar() != 'k' }
        CardType.DUEL, CardType.WOLVERINE, CardType.RAM, CardType.HAWK, CardType.BUNNY_HOP, CardType.SPEAR, CardType.BODYGUARD, CardType.RESCUE, CardType.PEGASUS -> options(card).isNotEmpty()
        CardType.HASTE -> haste.isNotEmpty()
        CardType.RESURRECT -> raise.isNotEmpty()
        CardType.LUCKY_THROW -> false
        CardType.SECOND_CHANCE -> fell != null && options(card).isNotEmpty()
    }
    private val opts = HashMap<CardType, List<ChessMove>>()
    /** What [card] allows here, each a move or a change of the board. */
    fun options(card: CardType): List<ChessMove> = synchronized(opts) { opts.getOrPut(card) { when (card) { CardType.HASTE -> haste; CardType.RESURRECT -> raise; else -> pos?.let { p -> runCatching { BattleCards.options(card.id, p, marks, fell) }.getOrNull() }.orEmpty() } } }
    /** Not in check: no Battle card is played then. */
    private val free by lazy { pos?.inCheck == false }
    val haste: List<ChessMove> by lazy { pos?.let(CardMoves::haste).orEmpty() }
    val raise: List<ChessMove> by lazy { pos?.takeIf { Tactics.material(it.board, side) <= -behind }?.let { CardMoves.raise(it, lost ?: "") }.orEmpty() }

    fun work(): CardAnswers { CardType.entries.filter { it.battle == (lost != null) || it == CardType.FIRE_DRAGON }.forEach(::useful); if (lost == null) wakes; ready = true; return this }

    /** The move that does what [card] says, for Maia; null when there is none (or the card has no move of its own). [ranked]: her moves in order. */
    fun moveFor(card: CardType, ranked: List<ChessMove>): ChessMove? = pos?.let { p ->
        when (card) {
            CardType.FREE_LUNCH -> lunch
            CardType.PITCHFORK -> fork?.move
            CardType.STABLE_BOY -> sleepers.orEmpty().let { s -> (ranked + p.legalMoves).firstOrNull { it.from in s && ok(it) } }
            CardType.MOAT -> (aim?.targets?.size ?: 0).let { n ->
                ranked.take(12).firstOrNull { m -> ok(m) && (m.castle || runCatching { CardSense.kingAim(p.play(m), side).targets.size < n }.getOrDefault(false)) }
            }
            else -> null
        }
    }

    companion object {
        /** All cards of one position together. */
        private const val LIMIT_NS = 1_500_000_000L
        /** For the tests: every answer that is worked out. */
        @Volatile var onAnswer: ((String, PieceColor, CardType) -> Unit)? = null
    }
}
