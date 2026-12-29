package io.github.excusemi.evo.chesscore

import kotlin.math.abs
import kotlin.math.sign

/** What a card can put on a piece. */
enum class Mark { ARMOUR, NINE_LIVES, PORCUPINE, FREEZE }

/**
 * The cards of Battle as rules only (dungeon/BUILD-14.md): for a position the things a card allows, each as a [ChessMove] whose
 * [ChessMove.fenAfter] is the board after it. The same side is to move after a card that comes before the own move ([ChessMove.before]).
 * With a throw: [ChessMove.fenAfter] when it hits, [ChessMove.miss] when it does not, [ChessMove.lose] when a duel is lost.
 * No card gives check (Wolverine's second bite may), the own king is always safe, and the side to move always has a move left.
 */
object BattleCards {
    const val DUEL = "duel"; const val WOLVERINE = "wolverine"; const val RAM = "ram"; const val HAWK = "hawk"; const val TELEPORT = "teleport"
    const val BUNNY = "bunny_hop"; const val SPEAR = "spear"; const val BODYGUARD = "bodyguard"; const val RESCUE = "rescue"; const val PEGASUS = "pegasus"
    const val SECOND = "second_chance"
    /** Cards that change the board and leave the own move. */
    val BEFORE = setOf(RAM, BODYGUARD, RESCUE, SECOND)

    /** [marks]: square to mark. [lost]: for Second Chance the piece that was just taken (its letter) and where it stood. */
    fun options(card: String, pos: ChessPosition, marks: Map<String, Mark> = emptyMap(), lost: Pair<Char, String>? = null): List<ChessMove> {
        if (pos.inCheck) return emptyList()
        val t = Table(pos, marks.mapKeys { BoardFen.index(it.key) })
        return when (card) {
            DUEL -> t.duel(); WOLVERINE -> t.wolverine(); RAM -> t.ram(); HAWK -> t.hawk(); TELEPORT -> t.teleport(); BUNNY -> t.bunny()
            SPEAR -> t.spear(); BODYGUARD -> t.bodyguard(); RESCUE -> t.rescue(); PEGASUS -> t.pegasus(); SECOND -> lost?.let(t::second).orEmpty()
            else -> emptyList()
        }
    }

    /** Wolverine's second bite: [pos] is the board after the first one, with the same side to move again. */
    fun bites(pos: ChessPosition, at: String, marks: Map<String, Mark> = emptyMap()): List<ChessMove> = Table(pos, marks.mapKeys { BoardFen.index(it.key) }).bites(BoardFen.index(at))

    /** The usual moves with the marks on the board: a frozen piece stays, Porcupine and Nine Lives change what a capture does. */
    fun marked(pos: ChessPosition, marks: Map<String, Mark>): List<ChessMove> {
        if (marks.isEmpty()) return pos.legalMoves
        val at = marks.mapKeys { BoardFen.index(it.key) }; val me = pos.sideToMove
        val frozen = at.filter { (i, m) -> m == Mark.FREEZE && pos.board[i] != ' ' && pieceColor(pos.board[i]) == me }.keys.map(BoardFen::square)
        val seen = HashSet<String>()
        val out = pos.legalMoves.mapNotNull { m ->
            if (m.from in frozen || m.castle && frozen.any { it[1] == m.from[1] && it[0] == (if (m.to[0] == 'g') 'h' else 'a') }) return@mapNotNull null
            val sq = m.captureSquare?.let(BoardFen::index) ?: return@mapNotNull m
            val k = at[sq]?.takeIf { it == Mark.PORCUPINE || it == Mark.NINE_LIVES } ?: return@mapNotNull m
            val b = BoardFen.expand(m.placementAfter)!!
            fun with(x: CharArray): String? = m.fenAfter.split(' ').toMutableList().let { f -> f[0] = BoardFen.compress(x); f[3] = "-"; runCatching { ChessPosition.fromFen(f.joinToString(" ")).fen }.getOrNull() }
            if (k == Mark.PORCUPINE) {
                if (m.piece.lowercaseChar() == 'k') return@mapNotNull m
                b[BoardFen.index(m.to)] = ' '
                if (m.promotion != null && !seen.add(m.from + m.to)) null else with(b)?.let { m.copy(fenAfter = it, gone = true) }
            } else home(b, m.captured!!, sq)?.let { h -> b[h] = m.captured; with(b)?.let { m.copy(fenAfter = it, back = BoardFen.square(h)) } } ?: m
        }
        return out.ifEmpty { pos.legalMoves.filter { it.from !in frozen }.ifEmpty { pos.legalMoves } }
    }

    /** After Freeze: the own moves that give no check and leave the other side a move, with [square] standing still. */
    fun beforeFreeze(pos: ChessPosition, marks: Map<String, Mark>, square: String): List<ChessMove> = marked(pos, marks - square).filter { m ->
        val after = pos.play(m); !after.inCheck && after.legalMoves.any { it.from != square || m.captureSquare == square }
    }

    /** The own starting square for a [piece] that was taken on [from], or null when none is empty. */
    fun home(b: CharArray, piece: Char, from: Int): Int? {
        val white = piece.isUpperCase(); val row = if (white) 56 else 0
        return when (piece.lowercaseChar()) {
            'p' -> listOf((if (white) 48 else 8) + from % 8)
            'n' -> listOf(row + 1, row + 6)
            'b' -> listOf(row + 2, row + 5).filter { (it % 8 + it / 8) % 2 == (from % 8 + from / 8) % 2 }
            'r' -> listOf(row, row + 7)
            'q' -> listOf(row + 3)
            else -> emptyList()
        }.firstOrNull { b[it] == ' ' }
    }

    /** Wolverine missed the armour of its first capture [m]: the board stays, the same piece may try once more. */
    fun missed(pos: ChessPosition, m: ChessMove) = ChessMove("$WOLVERINE:miss", m.from, m.from, m.piece, null, null, castle = false, enPassant = false, fenAfter = pos.fen, card = WOLVERINE, before = true)

    private class Table(val pos: ChessPosition, val marks: Map<Int, Mark>) {
        val b = pos.board; val me = pos.sideToMove; val white = me == PieceColor.WHITE; val up = if (white) -1 else 1
        fun mine(i: Int) = b[i] != ' ' && pieceColor(b[i]) == me
        fun theirs(i: Int) = b[i] != ' ' && pieceColor(b[i]) != me
        fun k(i: Int) = b[i].lowercaseChar()
        /** The other side's piece on [i] can be taken by a card: not the king. */
        fun prey(i: Int) = theirs(i) && k(i) != 'k'
        fun last(i: Int) = i / 8 == (if (white) 0 else 7)
        fun edge(i: Int) = i / 8 == 0 || i / 8 == 7
        val all = 0 until 64

        /** The position with [board], or null when a king could be taken, somebody has no move, or [quiet] and it gives check. */
        fun after(board: CharArray, before: Boolean, still: Boolean, quiet: Boolean = true): String? {
            val black = !white; val clock = if (still) pos.halfmoveClock + (if (before) 0 else 1) else 0
            val fen = "${BoardFen.compress(board)} ${if (white == before) "w" else "b"} ${pos.castling} - $clock ${pos.fullmoveNumber + if (black && !before) 1 else 0}"
            val p = runCatching { ChessPosition.fromFen(fen) }.getOrNull() ?: return null
            return p.fen.takeUnless { p.inCheck && (quiet || before) || p.legalMoves.isEmpty() && !p.inCheck }
        }
        /** The board after [from] takes on [to], with the marks; [stay]: it does not step there. */
        fun take(from: Int, to: Int, stay: Boolean = false, on: CharArray = b, land: Int = to): CharArray {
            val x = on.copyOf(); val victim = x[to]; val p = x[from]
            x[to] = ' '
            if (marks[to] == Mark.PORCUPINE && p.lowercaseChar() != 'k') x[from] = ' ' else if (!stay) { x[from] = ' '; x[land] = p }
            if (marks[to] == Mark.NINE_LIVES) home(x, victim, to)?.let { h ->
                x[h] = victim
                // Not when that would give check.
                val king = x.indexOf(if (white) 'K' else 'k'); if (Threats.attackers(x, king, me.opposite).isNotEmpty()) x[h] = ' '
            }
            return x
        }
        fun move(card: String, from: Int, to: Int, board: CharArray, captured: Char? = null, still: Boolean = captured == null, via: Int? = null, quiet: Boolean = true, miss: String? = null, lose: String? = null, mark: String = ""): ChessMove? {
            val before = card in BEFORE; val fen = after(board, before, still, quiet) ?: return null; val a = BoardFen.square(from); val z = BoardFen.square(to)
            return ChessMove("$card:$a$z$mark", a, z, b[from], captured, null, castle = false, enPassant = false, fenAfter = fen, card = card, via = via?.let(BoardFen::square), miss = miss, lose = lose, before = before)
        }
        /** Nothing changed, the turn is over. */
        val nothing by lazy { pos.passed().fen }

        fun duel() = all.filter { mine(it) && k(it) != 'k' }.flatMap { a -> all.filter { theirs(it) && k(it) == k(a) }.mapNotNull { z ->
            val won = b.copyOf().also { it[z] = ' ' }; val lost = b.copyOf().also { it[a] = ' ' }
            val lose = after(lost, before = false, still = false) ?: return@mapNotNull null
            move(DUEL, a, z, won, b[z], miss = nothing, lose = lose)
        } }

        /** Two captures in a row. An armoured piece is a throw, and a miss leaves the second one: enough by itself. Not first on spikes (who takes goes too) or an extra life. */
        fun wolverine() = pos.legalMoves.filter { it.captured != null && !it.enPassant && it.promotion == null && marks[BoardFen.index(it.to)].let { k -> k == null || k == Mark.ARMOUR } }.mapNotNull { m ->
            val f = BoardFen.index(m.from); val t = BoardFen.index(m.to)
            // The same side goes on after it: the second bite, or it stops.
            move(WOLVERINE, f, t, take(f, t), b[t])?.let { x -> x.copy(before = true, fenAfter = ChessPosition.fromFen(x.fenAfter).passed().fen.let { p -> p.split(' ').toMutableList().let { s -> s[5] = "${pos.fullmoveNumber}"; s.joinToString(" ") } }) }
                ?.takeIf { x -> marks[t] == Mark.ARMOUR || bites(ChessPosition.fromFen(x.fenAfter), x.to, marks.mapKeys { (i, _) -> BoardFen.square(i) }).isNotEmpty() }
        }
        fun bites(at: Int): List<ChessMove> {
            return pos.legalMoves.filter { it.from == BoardFen.square(at) && it.captured != null && !it.enPassant && (it.promotion == null || it.promotion.lowercaseChar() == 'q') }.mapNotNull { m ->
                val to = BoardFen.index(m.to); val x = take(at, to); if (m.promotion != null && x[to] == m.piece) x[to] = m.promotion
                val fen = after(x, before = false, still = false, quiet = false) ?: return@mapNotNull null
                m.copy(uci = "$WOLVERINE:${m.uci}", fenAfter = fen, card = WOLVERINE, miss = nothing)
            }
        }

        fun hawk() = pos.legalMoves.filter { it.captured != null && !it.enPassant && (it.promotion == null || it.promotion.lowercaseChar() == 'q') }.mapNotNull { m ->
            val f = BoardFen.index(m.from); val t = BoardFen.index(m.to); move(HAWK, f, t, take(f, t, stay = true), b[t], miss = nothing)
        }

        fun ram() = all.filter(::prey).flatMap { t -> around(t).filter { mine(it) && k(it) != 'k' }.mapNotNull { f ->
            val w = beyond(f, t) ?: return@mapNotNull null
            if (b[w] != ' ' || k(t) == 'p' && edge(w) || k(f) == 'p' && edge(t)) return@mapNotNull null
            val x = b.copyOf(); x[w] = x[t]; x[t] = x[f]; x[f] = ' '; move(RAM, f, t, x, via = w)
        } }

        fun teleport() = all.filter { mine(it) && k(it) != 'k' }.flatMap { f -> all.filter { b[it] == ' ' && (if (white) it / 8 >= 4 else it / 8 <= 3) && !(k(f) == 'p' && edge(it)) }.mapNotNull { t -> move(TELEPORT, f, t, moved(f, t)) } }

        fun bunny() = all.filter { mine(it) && k(it) != 'n' }.flatMap { f -> lines(f).mapNotNull { (over, w) ->
            if (k(over) == 'k' || mine(w) || theirs(w) && (k(w) == 'k' || marks[w] == Mark.ARMOUR) || k(f) == 'p' && last(w)) return@mapNotNull null
            move(BUNNY, f, w, if (b[w] == ' ') moved(f, w) else take(f, w), b[w].takeIf { it != ' ' }, still = b[w] == ' ' && k(f) != 'p', via = over)
        } }
        /** The first piece in every line of the piece on [f], and the square right behind it. */
        fun lines(f: Int): List<Pair<Int, Int>> = DIRS.filter { (dx, dy) -> when (k(f)) { 'p' -> dx != 0 && dy == up; 'b' -> dx != 0 && dy != 0; 'r' -> dx == 0 || dy == 0; else -> true } }.mapNotNull { (dx, dy) ->
            val far = if (k(f) == 'p' || k(f) == 'k') 1 else 7
            val over = (1..far).firstNotNullOfOrNull { n -> at(f % 8 + dx * n, f / 8 + dy * n).let { if (it == null) -1 else if (b[it] != ' ') it else null } }?.takeIf { it >= 0 } ?: return@mapNotNull null
            at(over % 8 + dx, over / 8 + dy)?.let { over to it }
        }

        fun spear() = all.filter { mine(it) && k(it) == 'p' }.mapNotNull { f -> val t = f + 8 * up
            if (t !in all || last(t) || !prey(t) || marks[t] == Mark.ARMOUR) null else move(SPEAR, f, t, take(f, t), b[t]) }

        fun pegasus() = all.filter { mine(it) && k(it) == 'n' }.flatMap { f -> all.filter { t -> val dx = abs(t % 8 - f % 8); val dy = abs(t / 8 - f / 8); dx * dy == 3 && (b[t] == ' ' || prey(t) && marks[t] != Mark.ARMOUR) }
            .mapNotNull { t -> move(PEGASUS, f, t, if (b[t] == ' ') moved(f, t) else take(f, t), b[t].takeIf { it != ' ' }) } }

        fun bodyguard() = all.filter { mine(it) && k(it) != 'k' && Threats.attackers(b, it, me.opposite).isNotEmpty() }.flatMap { a -> all.filter { mine(it) && it != a && k(it) != 'k' && k(it) != k(a) && reaches(it, a) }.mapNotNull { g ->
            if (k(a) == 'p' && edge(g) || k(g) == 'p' && edge(a)) return@mapNotNull null
            val x = b.copyOf(); x[a] = b[g]; x[g] = b[a]; move(BODYGUARD, g, a, x)
        } }
        /** Whether the piece on [f] could go to [t] in one move if that square were empty. */
        fun reaches(f: Int, t: Int): Boolean { val dx = t % 8 - f % 8; val dy = t / 8 - f / 8
            return when (k(f)) {
                'p' -> dx == 0 && (dy == up || dy == 2 * up && f / 8 == (if (white) 6 else 1) && b[f + 8 * up] == ' ')
                'n' -> abs(dx * dy) == 2
                'k' -> false
                else -> (if (k(f) == 'b') abs(dx) == abs(dy) else if (k(f) == 'r') dx == 0 || dy == 0 else dx == 0 || dy == 0 || abs(dx) == abs(dy)) &&
                    (1 until maxOf(abs(dx), abs(dy))).all { n -> b[f + n * (dx.sign + 8 * dy.sign)] == ' ' }
            }
        }

        fun rescue(): List<ChessMove> { val king = b.indexOf(if (white) 'K' else 'k'); return all.filter { mine(it) && k(it) == 'n' }.flatMap { f -> around(king).filter { b[it] == ' ' }.mapNotNull { t -> move(RESCUE, f, t, moved(f, t)) } } }

        fun second(lost: Pair<Char, String>): List<ChessMove> {
            if (lost.first.lowercaseChar() == 'k') return emptyList()
            val h = home(b, lost.first, BoardFen.index(lost.second)) ?: return emptyList(); val x = b.copyOf().also { it[h] = lost.first }
            val fen = after(x, before = true, still = false) ?: return emptyList(); val sq = BoardFen.square(h)
            return listOf(ChessMove("$SECOND:$sq", sq, sq, lost.first, null, null, castle = false, enPassant = false, fenAfter = fen, card = SECOND, before = true, miss = pos.fen))
        }

        fun moved(f: Int, t: Int) = b.copyOf().also { it[t] = it[f]; it[f] = ' ' }
        fun at(x: Int, y: Int) = if (x in 0..7 && y in 0..7) y * 8 + x else null
        fun around(i: Int) = DIRS.mapNotNull { (dx, dy) -> at(i % 8 + dx, i / 8 + dy) }
        /** The square right behind [t], seen from its neighbour [f]. */
        fun beyond(f: Int, t: Int) = at(2 * (t % 8) - f % 8, 2 * (t / 8) - f / 8)
    }
    private val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
}
