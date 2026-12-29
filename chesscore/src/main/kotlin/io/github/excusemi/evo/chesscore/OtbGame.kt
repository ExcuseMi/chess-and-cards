// Over-the-board game from a streamed piece placement. Ported in structure from ChessnutNext (GPL-3.0),
// lib/screens/game_room_screen.dart: _applyPhysicalBoardFen (setup gate, board match, lift selection,
// _resolvePhysicalBoardFenMove, _schedulePhysicalBoardMove with fenDelay, restore after
// fenDelay + moveRestoreDelay), _refreshPhysicalLedStates / _sendMoveComposedLeds (LED layers),
// _updateGameOver and _takeBackOtbMove. Additions for real hands on the Evo (written here): default-queen
// promotion with a pawn standing in for the queen, amending the last move (castling either order,
// pauses mid-slide, promotion piece swap), physical take-back, and illegal flashing against the
// closest legal result so a knocked piece is pointed out on its own.
package io.github.excusemi.evo.chesscore

import java.time.LocalDate

data class OtbConfig(
    /** Position to set up and play from (full FEN). */
    val startFen: String = STANDARD_START_FEN,
    /** BoardFenStabilityBuffer: equal readings in a row before a placement counts. */
    val stableReadings: Int = 2,
    /** BoardSettingsState.fenDelayMs: a matching placement must hold this long before the move counts. */
    val fenDelayMs: Long = 800,
    /** BoardSettingsState.moveRestoreDelayMs: added to fenDelay before a wrong placement is flagged illegal. */
    val moveRestoreDelayMs: Long = 2000,
    val allowFlip: Boolean = true,
    val autoFlip: Boolean = true,
    val showLegalTargets: Boolean = true,
    val showLastMove: Boolean = true,
    val showCheck: Boolean = true,
    /** Coach mode: light the side to move's threatened pieces while nothing is lifted. */
    val coach: Boolean = false,
    val allowTakeback: Boolean = true,
    val palette: LedPalette = LedPalette(),
    val flashPeriodMs: Long = 500,
    val startSignalMs: Long = 1200,
    /** A capture is a fight: it stands or falls with [OtbGame.resolveFight] (not while in check). */
    val battle: Boolean = false,
    /** Both pieces off the board this long: that is a fight. */
    val fightDelayMs: Long = 400,
    /** A piece that takes back on the square of the last capture: that can only be meant, so it holds this long. */
    val recaptureDelayMs: Long = 400,
    /** Halfway a move and its answer in one go nothing is wrong yet, as long as the hands can be busy with it. */
    val handsBusyMs: Long = 8000,
)

enum class OtbPhase { SETUP, PLAYING, GAME_OVER }

data class PlayedMove(
    val ply: Int,
    val move: ChessMove,
    val san: String,
    val fenBefore: String,
    /** True when a pawn was put on the last rank and queen was assumed. */
    val promotionAssumed: Boolean = false,
    /** Battle: decided by a throw, so it can not be taken back. */
    val rolled: Boolean = false,
    /** Battle: the capture failed. Nothing moved, only the turn passed. */
    val missed: Boolean = false,
) {
    val color: PieceColor get() = pieceColor(move.piece)
    val fenAfter: String get() = move.fenAfter
    /** It can not be taken back: a throw decided it, or a card was the move. */
    val fixed: Boolean get() = rolled || move.card != null
    /** For a PGN: a miss is a null move with a note, and so is a card, with the position after it. */
    val pgn: String get() = if (missed) "-- {$san missed}" else if (move.card != null) "-- {${move.card} $san, $fenAfter}" else san
}

sealed interface OtbEvent {
    data class PieceLifted(val square: String, val piece: Char) : OtbEvent { val kind get() = PieceKind.of(piece) }
    data class PiecePlaced(val square: String, val piece: Char) : OtbEvent { val kind get() = PieceKind.of(piece) }
    data class OrientationChanged(val mapping: BoardMapping) : OtbEvent
    /** The board matches the start position: the game begins. */
    data object GameStarted : OtbEvent
    /** The board matches the app again after [OtbGame.takeBack] or similar. */
    data object BoardSynced : OtbEvent
    data class MovePlayed(val move: PlayedMove) : OtbEvent
    data class Capture(val square: String, val captured: Char) : OtbEvent { val kind get() = PieceKind.of(captured) }
    data class Check(val kingSquare: String, val color: PieceColor) : OtbEvent
    data class Illegal(val squares: Set<String>) : OtbEvent
    data object IllegalCleared : OtbEvent
    data class TakeBack(val move: PlayedMove) : OtbEvent
    data class MoveCorrected(val old: PlayedMove, val new: PlayedMove) : OtbEvent
    /** Battle: the hands are capturing with [move] (of a promotion: the queen); waits for [OtbGame.resolveFight]. */
    data class FightStarted(val move: ChessMove) : OtbEvent
    /** The pieces went back before the throw. */
    data class FightCancelled(val move: ChessMove) : OtbEvent
    data class FightMissed(val move: PlayedMove) : OtbEvent
    /** A card changed the board in the middle of a turn ([OtbGame.change]). */
    data class Changed(val move: ChessMove) : OtbEvent
    data class GameEnded(val result: GameResult) : OtbEvent
}

/**
 * Feed every streamed FEN to [onBoardFen] and call [tick] a few times a second (timers: debounce, flashing).
 * Read [frame] after either and send the LEDs that changed. Not thread-safe: call from one thread.
 */
class OtbGame(val config: OtbConfig = OtbConfig()) {
    private inner class Entry(val position: ChessPosition, val played: PlayedMove?, private val stands: Set<Int>, /** Battle: the moves of the card that is on, instead of the usual ones. */ var card: List<ChessMove>? = null) {
        val moves get() = card ?: position.legalMoves
        /** After the choice any piece on that square is only a stand-in. */
        val aliases: Set<Int> get() = if (promotionFixed && played?.move?.promotion != null) stands + BoardFen.index(played.move.to) else stands
    }
    private enum class Kind { MOVE, TAKEBACK, AMEND }
    private class Pending(val kind: Kind, val placement: String, val dueAt: Long, val move: ChessMove?, val aliases: Set<Int>, val assumed: Boolean,
        /** The answer to a move that was only just counted. */ var quick: Boolean = false, /** After it its answer, which stands there too. */ val pair: Boolean = false)

    private val buffer = BoardFenStabilityBuffer(config.stableReadings)
    val orientation = BoardOrientationResolver(config.allowFlip, config.autoFlip)
    private val history = mutableListOf<Entry>()
    private var setupTarget: ChessPosition? = null
    private var syncing = false
    private var stable: String? = null
    private var pending: Pending? = null
    private var mismatchSince: Long? = null
    private var illegalSquares: Set<String>? = null
    private var illegalSince = 0L
    private var lift: LiftedPieceTargets? = null
    private var startSignalUntil = -1L

    // A move and its answer in one go: the other side's piece never has to stand on the square where it is taken.
    /** The computer's move the board still has to show: its answer may stand there at once. Null: nothing, or not now. */
    var expecting: ChessMove? = null
    /** Two people: a capture and the one that takes back count together when only one pair fits the board. */
    var pairs = false
    /** What the last pawn became stands: another piece put on its square changes nothing any more. */
    var promotionFixed = false
    /** Not only a pawn: any piece may stand in for a promoted one. */
    var anyStandIn = false
    /** The piece on the square of the promotion that was overruled by [correctPromotion]. */
    private var overruled: Char? = null
    /** Squares where another piece may stand in for a promoted one, now and before the last move. */
    val standIns: Set<String> get() = history.last().aliases.map(BoardFen::square).toSet()
    val standInsBefore: Set<String> get() = history.getOrNull(history.size - 2)?.aliases.orEmpty().map(BoardFen::square).toSet()
    /** Before the first move of a game that goes on. */
    fun resumeStandIns(squares: Set<String>) { history[history.size - 1] = Entry(position, lastMove, squares.map(BoardFen::index).toSet(), history.last().card) }
    /** [boardPlacement] with every stand-in read as the piece it stands for. */
    val boardRead: String? get() = stable?.let(::read)
    private fun read(placement: String) = history.last().let { if (it.aliases.isEmpty()) placement else BoardFen.compress(plain(it.position.board, it.aliases, placement)) }
    private fun stand(i: Int, want: Char, have: Char): Boolean {
        if (want == ' ' || have == ' ' || want.isUpperCase() != have.isUpperCase()) return false
        if (have.lowercaseChar() == 'p') return true
        if (!anyStandIn || have.lowercaseChar() !in "qrbn") return false
        val open = lastMove?.move?.takeIf { it.promotion != null && !promotionFixed } ?: return true
        return i != BoardFen.index(open.to) || have == overruled
    }
    /** The app is not ready with the last move yet: the next one waits. */
    var busy = false
    /** The board already shows the answer to the last move. */
    val replying get() = pending?.quick == true
    /** Since when the hands are halfway a move and its answer in one go, or -1. */
    var midwaySince = -1L; private set
    /** Squares that did not show their own piece since the board last matched. */
    private val touched = HashSet<Int>()
    fun midway(now: Long) = midwaySince >= 0 && now - midwaySince < config.handsBusyMs

    private var fightDue: Pair<ChessMove, Long>? = null
    private var fightHeld = false
    /** The word of the throw first, then the capture. */
    private var landAfter = 0L

    /** Battle: the capture that waits for its throw. */
    var fight: ChessMove? = null; private set
    /** Battle: the capture that was won and still has to be made on the board; no other move is taken. */
    var landing: ChessMove? = null; private set

    var result: GameResult? = null; private set
    var phase: OtbPhase = OtbPhase.SETUP; private set

    init { newGame(config.startFen) }

    val position: ChessPosition get() = history.last().position
    val sideToMove: PieceColor get() = position.sideToMove
    val moves: List<PlayedMove> get() = history.mapNotNull { it.played }
    val plies: Int get() = history.size - 1
    val lastMove: PlayedMove? get() = history.last().played
    val startPosition: ChessPosition get() = history.first().position
    /** Latest stable placement in app orientation, or null before the first one. */
    val boardPlacement: String? get() = stable
    val illegal: Set<String>? get() = illegalSquares
    val liftedPiece: LiftedPieceTargets? get() = lift
    /** Squares still wrong during setup or re-sync (empty when matched). */
    val setupDifferences: Set<String> get() {
        val target = setupTarget ?: return emptySet()
        return BoardFen.differentSquares(stable ?: "8/8/8/8/8/8/8/8", target.placement)
    }

    /** Start over; the board must match [startFen] before the first move (_otbPhysicalSetupTargetFen). */
    fun newGame(startFen: String = config.startFen) {
        val start = ChessPosition.fromFen(startFen)
        history.clear()
        history.add(Entry(start, null, emptySet()))
        setupTarget = start
        syncing = false
        phase = OtbPhase.SETUP
        result = null
        pending = null
        clearIllegal()
        lift = null
        fight = null; fightDue = null; fightHeld = false; landing = null; choosing = false; halfway = null; expecting = null; midwaySince = -1
        orientation.reset()
        buffer.reset()
        stable = null
    }

    fun onBoardFen(fen: String, nowMs: Long): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>()
        val raw = BoardFen.boardOnly(fen)
        val seen = BoardFen.expand(raw) ?: return events
        // Every reading, also a short one: a square that was empty for a moment had a piece put on it.
        position.board.let { was -> if (seen.contentEquals(was)) touched.clear() else for (i in 0 until 64) if (seen[i] != was[i]) touched.add(i) }
        buffer.add(raw)?.let { applyStable(it, nowMs, events) }
        tickInto(nowMs, events)
        return events
    }

    fun tick(nowMs: Long): List<OtbEvent> = mutableListOf<OtbEvent>().also { tickInto(nowMs, it) }

    // ---------------------------------------------------------------- battle

    /** What can be played now: the legal moves, or those of the card that is on ([cardMoves]). */
    val options: List<ChessMove> get() = history.last().moves
    fun option(uci: String): ChessMove? = options.firstOrNull { it.uci == uci }

    /** A card is this turn's move: only [moves] count until one is played; null ends it. */
    fun cardMoves(moves: List<ChessMove>?, nowMs: Long = 0): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>()
        history.last().card = moves
        pending = null; lift = null; clearIllegal()
        stable?.let { evaluate(it, nowMs, events) }
        return events
    }

    /** A piece is being chosen by lifting it and putting it back: nothing on the board is a move meanwhile. */
    var choosing = false
        set(v) { field = v; pending = null; lift = null; clearIllegal() }

    /** Which captures need a throw. */
    var fights: (ChessMove) -> Boolean = { true }

    /** The hands are in a capture that will be a fight. */
    val capturing: Boolean get() = fight != null || fightDue != null

    /** The app starts a fight itself (the computer's capture): the board does not have to show anything yet. */
    fun startFight(uci: String): Boolean {
        val m = option(uci)?.takeIf { it.captured != null && fights(it) } ?: return false
        if (phase != OtbPhase.PLAYING || setupTarget != null || fight != null || landing != null) return false
        fight = m; fightHeld = true; fightDue = null; pending = null; mismatchSince = null; clearIllegal()
        return true
    }

    /** The die is rolling: putting the pieces back changes nothing any more. */
    fun holdFight() { if (fight != null) fightHeld = true }

    /** The throw is known. Hit: [landing] until the board shows the capture. Miss: the turn passes, and the board has to be as it was. */
    fun resolveFight(hit: Boolean, nowMs: Long): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>()
        val m = fight ?: return events
        fight = null; fightHeld = false; lift = null
        if (hit) { landing = m; landAfter = nowMs + 3 * config.fightDelayMs }
        else {
            val before = position
            val passed = m.copy(fenAfter = before.passed().fen, promotion = null)
            val played = PlayedMove(history.size, passed, before.san(m), before.fen, rolled = true, missed = true)
            history.add(Entry(before.play(passed), played, history.last().aliases))
            events.add(OtbEvent.FightMissed(played))
            announceStatus(events)
            startSync()
        }
        stable?.let { evaluate(it, nowMs, events) }
        return events
    }

    /**
     * The throw of a card that is no landing is known, or somebody stops: [m] with the position it gives counts as the move, and the
     * hands bring the board there.
     */
    fun settle(m: ChessMove, nowMs: Long): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>(); val before = position; val after = before.play(m)
        fight = null; fightHeld = false; lift = null
        val played = PlayedMove(history.size, m, before.san(m), before.fen, rolled = true, missed = m.captured == null && !m.gone)
        history.add(Entry(after, played, history.last().aliases.filter { before.board[it] == after.board[it] }.toSet()))
        events.add(OtbEvent.FightMissed(played))
        announceStatus(events); startSync()
        stable?.let { evaluate(it, nowMs, events) }
        return events
    }

    /** A card changes the board and the same side is still to move: no move of its own. [sync]: the hands still have to do it. */
    fun change(m: ChessMove, nowMs: Long, sync: Boolean = true): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>(); val top = history.last(); val was = top.position.board; val next = ChessPosition.fromFen(m.fenAfter)
        history[history.size - 1] = Entry(next, top.played, (top.aliases.filter { was[it] == next.board[it] } + (if (BoardFen.index(m.from) in top.aliases && next.board[BoardFen.index(m.to)] == m.piece) listOf(BoardFen.index(m.to)) else emptyList())).toSet())
        fight = null; fightHeld = false; landing = null; pending = null; lift = null; mismatchSince = null; clearIllegal()
        events.add(OtbEvent.Changed(m))
        if (sync) { startSync(); stable?.let { evaluate(it, nowMs, events) } }
        return events
    }

    /** The hands are halfway something a card allows: every square as it was, as it will be, or empty. */
    private fun underCard(placement: String): Boolean {
        val top = history.last(); if (top.card == null) return false
        val b = BoardFen.expand(placement) ?: return false; val was = top.position.board
        return top.moves.any { m -> (m.card != null || m.gone || m.back != null) && BoardFen.expand(m.placementAfter)!!.let { z -> (0 until 64).all { b[it] == was[it] || b[it] == z[it] || b[it] == ' ' && was[it] != z[it] || m.miss != null && b[it] == ' ' && (it == BoardFen.index(m.from) || it == BoardFen.index(m.to)) } } }
    }

    /** After [newGame] with the position before it: a capture that was won when the game was left. */
    fun resumeLanding(uci: String) { landing = option(uci)?.takeIf { it.captured != null } }

    /** After [newGame] with the position before it: [uci] was played already, but still waits for a word (keep it or take it back). The board has to show it. */
    fun resumeMove(uci: String): PlayedMove? {
        val m = option(uci) ?: return null
        val played = push(m, movedAliases(emptySet(), m) + if (m.promotion != null) setOf(BoardFen.index(m.to)) else emptySet(), assumed = false, events = mutableListOf())
        phase = OtbPhase.SETUP; setupTarget = position
        return played
    }

    /** A game that goes on while the hands were in the middle of a move: such a board is good enough to start from. */
    var halfway: ((String) -> Boolean)? = null
    /** A game that goes on: it plays at once, the board is read later ([follows], [askPieces]). */
    fun goOn(): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>()
        if (phase != OtbPhase.SETUP || syncing) return events
        setupTarget = null; phase = OtbPhase.PLAYING
        events.add(OtbEvent.GameStarted); announceStatus(events)
        return events
    }
    /** True when [placement] belongs to this moment: as it was, a move of now, a piece in the hand or a capture under way. */
    fun follows(placement: String): Boolean {
        val top = history.last(); val p = BoardFen.boardOnly(placement); val b = BoardFen.expand(p) ?: return false; val was = top.position.board
        return aliasMatch(p, top.position.placement, top.aliases) != null || halfway?.invoke(p) == true || resolve(p) != null || liftedOwnPiece(p) != null ||
            (landing ?: fight)?.let { fightOf(top.position, top.aliases, p, top.moves)?.uci == it.uci } == true || (0 until 64).filter { b[it] != was[it] }.let { d -> d.all { b[it] == ' ' } && top.moves.any { m -> m.captured != null && d.toSet() == setOf(BoardFen.index(m.from), BoardFen.index(m.captureSquare!!)) } }
    }
    /** The board shows something else after all: the pieces first, then [OtbEvent.GameStarted] again. */
    fun askPieces() { setupTarget = position; syncing = false; phase = OtbPhase.SETUP; pending = null; lift = null; clearIllegal(); buffer.reset() }

    /** What the board has to show before the first move. */
    val wanted: String get() = setupTarget?.placement ?: position.placement

    /** The same for a capture whose throw is not finished: no way back from it. */
    fun resumeFight(uci: String): ChessMove? = option(uci)?.takeIf { it.captured != null }?.also { fight = it; fightHeld = true }

    /** [placement] with the pawns that stand in for promoted pieces read as those pieces. */
    private fun plain(board: CharArray, aliases: Set<Int>, placement: String): CharArray {
        val b = BoardFen.expand(placement)!!
        for (i in aliases) if (stand(i, board[i], b[i])) b[i] = board[i]
        return b
    }

    /** A throw from a distance: who strikes stays where it stands. */
    private fun stays(m: ChessMove) = m.captured != null && m.card != null && BoardFen.expand(m.placementAfter)!![BoardFen.index(m.from)] == m.piece

    /** The capture the hands are making: attacker and target both off, or the attacker already down (en passant: also before the pawn is gone). */
    private fun fightOf(pos: ChessPosition, aliases: Set<Int>, placement: String, moves: List<ChessMove> = pos.legalMoves): ChessMove? {
        if (!config.battle || pos.inCheck) return null
        val was = pos.board
        val b = plain(was, aliases, placement)
        return moves.firstOrNull { m ->
            if (m.captured == null || !fights(m) || m.promotion != null && m.promotion.lowercaseChar() != 'q') return@firstOrNull false
            val from = BoardFen.index(m.from); val to = BoardFen.index(m.to); val sq = BoardFen.index(m.captureSquare!!)
            // Struck from where it stands: the target in the hand is enough, when only one piece can be meant.
            if (b[from] == was[from] && stays(m) && (0 until 64).all { b[it] == if (it == sq) ' ' else was[it] }) return@firstOrNull moves.count { it.captureSquare == m.captureSquare && stays(it) } == 1
            if (b[from] != ' ' || (0 until 64).any { it != from && it != to && it != sq && b[it] != was[it] }) return@firstOrNull false
            val pawn = if (m.piece.isUpperCase()) 'P' else 'p'
            val down = b[to] == m.piece || from in aliases && b[to] == pawn ||
                m.promotion != null && b[to] != ' ' && pieceColor(b[to]) == pieceColor(m.piece) && b[to].lowercaseChar() in "qrbn"
            if (m.enPassant) down && (b[sq] == ' ' || b[sq] == was[sq]) || b[to] == ' ' && b[sq] == ' ' else down || b[to] == ' '
        }
    }

    /** True when the battle rules dealt with [placement]. */
    private fun evaluateBattle(placement: String, now: Long, events: MutableList<OtbEvent>): Boolean {
        val top = history.last()
        landing?.let { m ->
            lift = null; mismatchSince = null
            for (p in top.moves.filter { it.from == m.from && it.to == m.to }.map { it.uci }.sortedByDescending { it.endsWith("q") }) {
                val hit = matchMove(top, placement, only = p) ?: continue
                if (pending == null) pending = Pending(Kind.MOVE, placement, maxOf(now + config.fightDelayMs, landAfter), hit.first, hit.second, hit.third)
                break
            }
            return true
        }
        val f = fightOf(top.position, top.aliases, placement, top.moves)
        fight?.let { m ->
            if (fightHeld || f?.uci == m.uci) return true
            val home = plain(top.position.board, top.aliases, placement)[BoardFen.index(m.from)] == m.piece
            val captured = BoardFen.expand(placement)!![BoardFen.index(m.captureSquare!!)] == m.captured
            if (f == null && !home && !captured && resolve(placement) == null) return true
            fight = null
            events.add(OtbEvent.FightCancelled(m))
        }
        if (f == null) { fightDue = null; return false }
        lift = liftedOwnPiece(placement)
        pending = null; mismatchSince = null
        if (fightDue?.first?.uci != f.uci) fightDue = f to now + config.fightDelayMs
        return true
    }

    /** App button: take back the last move; the board then has to be put back (guided like setup). */
    fun takeBack(nowMs: Long = 0): List<OtbEvent> {
        val events = mutableListOf<OtbEvent>()
        if (history.size <= 1 || lastMove!!.fixed || fight != null || landing != null) return events
        val undone = undo()
        events.add(OtbEvent.TakeBack(undone))
        startSync()
        stable?.let { evaluate(it, nowMs, events) }
        return events
    }

    /** App choice of promotion piece for the last move (q, r, b or n). The physical pawn may stay. */
    fun correctPromotion(piece: Char): List<OtbEvent> {
        val last = lastMove ?: return emptyList()
        if (last.move.promotion == null) return emptyList()
        val prev = history[history.size - 2]
        val uci = last.move.from + last.move.to + piece.lowercaseChar()
        val alt = prev.moves.firstOrNull { it.uci == uci } ?: return emptyList()
        if (alt.uci == last.move.uci) return emptyList()
        val events = mutableListOf<OtbEvent>()
        val at = BoardFen.index(last.move.to); val aliases = history.last().aliases + at
        val stood = stable?.let { BoardFen.expand(it)!![at] }?.takeIf { it.lowercaseChar() in "qrbn" }
        undo()
        val new = push(alt, aliases, assumed = false, events = events, corrected = true, rolled = last.rolled)
        if (anyStandIn) overruled = stood
        events.add(0, OtbEvent.MoveCorrected(last, new))
        return events
    }

    fun threats(): ThreatReport = Threats.analyze(position)

    fun pgn(
        white: String = "White", black: String = "Black", event: String = "Chessnut Evo",
        site: String = "Home", date: LocalDate = LocalDate.now(), timeControl: String = "-",
    ): String = GameNotation.buildPgn(
        sanMoves = moves.map { it.pgn }, event = event, site = site, white = white, black = black,
        result = result?.pgn ?: "*", timeControl = timeControl, startFen = startPosition.fen, date = date,
        extraHeaders = result?.let { mapOf("Termination" to it.reason.name.lowercase().replace('_', ' ')) } ?: emptyMap(),
    )

    // ---------------------------------------------------------------- input

    private fun applyStable(rawPlacement: String, now: Long, events: MutableList<OtbEvent>) {
        val before = orientation.mapping
        val refs = recentPlacements()
        val logical = if (phase == OtbPhase.SETUP && !syncing) orientation.normalize(rawPlacement, refs)
        else orientation.normalizeWithLockedMapping(rawPlacement, refs)
        if (orientation.mapping != before) events.add(OtbEvent.OrientationChanged(orientation.mapping))
        val previous = stable
        stable = logical
        liftPlaceEvents(previous, logical, events)
        evaluate(logical, now, events)
    }

    private fun recentPlacements(): List<String> =
        (listOf(setupTarget?.placement, landing?.placementAfter) + history.reversed().map { it.position.placement }).filterNotNull().distinct()

    private fun liftPlaceEvents(previous: String?, now: String, events: MutableList<OtbEvent>) {
        val a = previous?.let(BoardFen::expand) ?: return
        val b = BoardFen.expand(now)!!
        for (i in 0 until 64) if (a[i] != ' ' && a[i] != b[i]) events.add(OtbEvent.PieceLifted(BoardFen.square(i), a[i]))
        for (i in 0 until 64) if (b[i] != ' ' && a[i] != b[i]) events.add(OtbEvent.PiecePlaced(BoardFen.square(i), b[i]))
    }

    private fun evaluate(placement: String, now: Long, events: MutableList<OtbEvent>) {
        midwaySince = -1
        val dropped = pending?.takeIf { it.placement != placement }
        if (dropped != null) pending = null
        // A fast reply: the opponent touches a piece before the move's 800 ms are up. If the board is the pending
        // move's result with only the opponent's pieces changed (lifted, or already a legal reply), commit the move
        // now and read the board again from there, instead of dropping both moves as illegal.
        if (dropped != null && dropped.kind == Kind.MOVE && phase == OtbPhase.PLAYING && setupTarget == null &&
            isReplyTo(dropped, placement)) {
            commit(dropped, events)
            evaluate(placement, now, events)
            if (!config.battle) pending?.takeIf { it.kind == Kind.MOVE }?.quick = true
            return
        }

        // Setup gate (_otbPhysicalSetupReady): nothing is a move until the board matches.
        setupTarget?.let { target ->
            val begun = (landing ?: fight)?.takeIf { !syncing }; val won = begun?.let { fightOf(target, emptySet(), placement, history.last().moves) }
            val half = !syncing && halfway?.invoke(placement) == true
            if (aliasMatch(placement, target.placement, history.last().aliases) == null && (won == null || won.uci != begun!!.uci) && !half) return
            halfway = null
            setupTarget = null
            if (syncing) {
                syncing = false
                events.add(OtbEvent.BoardSynced)
            } else {
                phase = OtbPhase.PLAYING
                startSignalUntil = now + config.startSignalMs
                events.add(OtbEvent.GameStarted)
                announceStatus(events)
                if (landing != null) evaluateBattle(placement, now, events) else if (half) evaluate(placement, now, events)
            }
            return
        }

        if (choosing) return
        if (config.battle && phase == OtbPhase.PLAYING && (landing != null || fightHeld) && evaluateBattle(placement, now, events)) return
        val top = history.last()
        aliasMatch(placement, top.position.placement, top.aliases)?.let { kept ->
            history[history.size - 1] = Entry(top.position, top.played, kept, top.card)
            lift = null; fightDue = null
            fight?.let { fight = null; events.add(OtbEvent.FightCancelled(it)) }
            mismatchSince = null
            if (illegalSquares != null) { clearIllegal(); events.add(OtbEvent.IllegalCleared) }
            return
        }

        if (config.battle && phase == OtbPhase.PLAYING && evaluateBattle(placement, now, events)) {
            if (illegalSquares != null) { clearIllegal(); events.add(OtbEvent.IllegalCleared) }
            return
        }
        lift = if (phase == OtbPhase.PLAYING) liftedOwnPiece(placement) else null
        val candidate = resolve(placement)
        if (candidate != null) {
            if (pending == null) pending = candidate.copyDue(now + (if (takesBack(candidate)) config.recaptureDelayMs else config.fenDelayMs) * (if (candidate.move?.gone == true && onlyRemovals(top.position.placement, placement)) 3 else 1))
            mismatchSince = null
            return
        }
        if (inOneGo(placement, now, events)) return
        if (halfwayInOneGo(placement)) {
            midwaySince = now
            if (illegalSquares != null) { clearIllegal(); events.add(OtbEvent.IllegalCleared) }
            mismatchSince = if (onlyRemovals(top.position.placement, read(placement))) null else now + config.handsBusyMs - config.fenDelayMs - config.moveRestoreDelayMs
            return
        }
        // Already flagged: keep flashing, pointing at what is still wrong, until the board is restored.
        if (illegalSquares != null) { illegalSquares = closestDifference(placement); return }
        // Pieces only taken off (a piece in the hand, a capture under way): wait, never flag.
        // Otherwise the wrong placement must hold for fenDelay + moveRestoreDelay (timer restarts on change).
        mismatchSince = if (onlyRemovals(top.position.placement, read(placement)) || underCard(placement) || phase == OtbPhase.GAME_OVER) null else now
    }

    private fun takesBack(p: Pending): Boolean {
        val m = p.move ?: return false; val last = lastMove?.move ?: return false
        return !config.battle && p.kind == Kind.MOVE && m.captured != null && last.captured != null && m.card == null && last.card == null && m.promotion == null && m.to == last.to
    }

    /** The position after [m] of the side to move, as far as the pieces stand in for others. */
    private fun entryAfter(m: ChessMove, at: Entry = history.last(), answers: (ChessMove) -> Boolean = { true }): Entry {
        val after = at.position.play(m)
        return Entry(after, null, movedAliases(at.aliases, m) + if (m.promotion != null) setOf(BoardFen.index(m.to)) else emptySet(), after.legalMoves.filter(answers))
    }
    /** The computer's piece rested somewhere on its way and that counted as its move: the position before it, where [expecting] still has to be played. */
    private val owed: Entry? get() {
        val e = expecting ?: return null; val last = lastMove ?: return null; val prev = history.getOrNull(history.size - 2) ?: return null
        return prev.takeIf { !last.rolled && last.move.card == null && prev.card == null && last.move.uci != e.uci && prev.moves.any { it.uci == e.uci } }
    }
    private val oneGo get() = !config.battle && phase == OtbPhase.PLAYING && history.last().card == null
    /** The same kind of piece takes back as was taken: such a board also comes from only lifting both pieces. Then the square must have been empty. */
    private fun landed(answer: ChessMove, placement: String, at: Entry = history.last()) = BoardFen.index(answer.to) in touched || !onlyRemovals(at.position.placement, placement)
    private fun captures() = history.last().moves.filter { it.captured != null }

    /** The board shows the expected move and its answer, or (two people) one capture and what takes back: both count, one after the other. */
    private fun inOneGo(placement: String, now: Long, events: MutableList<OtbEvent>): Boolean {
        if (!oneGo) return false
        expecting?.let { e ->
            val back = owed; val at = back ?: history.last()
            val m = at.moves.firstOrNull { it.uci == e.uci } ?: return false; val next = entryAfter(m, at)
            matchMove(next, placement)?.takeIf { landed(it.first, placement, at) } ?: return false
            commit(Pending(if (back != null) Kind.AMEND else Kind.MOVE, placement, now, m, next.aliases, false), events)
            evaluate(placement, now, events)
            pending?.quick = true
            return true
        }
        if (!pairs) return false
        val fit = captures().mapNotNull { m -> entryAfter(m) { it.captured != null && it.to == m.to }.let { n -> matchMove(n, placement)?.takeIf { landed(it.first, placement) }?.let { m to n.aliases } } }
        val (m, aliases) = fit.singleOrNull() ?: return false
        if (pending == null) pending = Pending(Kind.MOVE, placement, now + config.recaptureDelayMs, m, aliases, false, pair = true)
        mismatchSince = null
        if (illegalSquares != null) { clearIllegal(); events.add(OtbEvent.IllegalCleared) }
        return true
    }

    /** Every square as it is, as after the first move, as after its answer, or empty meanwhile. */
    private fun halfwayInOneGo(placement: String): Boolean {
        if (!oneGo) return false
        val top = owed ?: history.last()
        val first = expecting?.let { e -> top.moves.firstOrNull { it.uci == e.uci }?.let(::listOf) } ?: if (pairs) captures() else return false
        val was = top.position.board; val b = plain(was, top.aliases, placement)
        fun stands(i: Int, m: ChessMove, z: CharArray) = b[i] == z[i] || m.promotion != null && i == BoardFen.index(m.to) && b[i] == (if (m.piece.isUpperCase()) 'P' else 'p')
        return first.any { m ->
            val next = entryAfter(m, top) { expecting != null || it.captured != null && it.to == m.to }; val a = next.position.board
            next.moves.any { r -> val z = BoardFen.expand(r.placementAfter)!!
                (0 until 64).all { b[it] == was[it] || (was[it] != a[it] || a[it] != z[it]) && (b[it] == ' ' || stands(it, m, a) || stands(it, r, z)) } }
        }
    }

    private fun isReplyTo(p: Pending, placement: String): Boolean {
        val after = history.last().position.play(p.move!!)
        val a = after.board
        val b = BoardFen.expand(placement) ?: return false
        val replier = after.sideToMove
        // Only squares of the replying side's pieces went empty...
        val onlyReplierLifted = (0 until 64).all { b[it] == a[it] || (b[it] == ' ' && a[it] != ' ' && pieceColor(a[it]) == replier) }
        if (onlyReplierLifted || fightOf(after, movedAliases(history.last().aliases, p.move), placement) != null) return true
        // ...or the board already shows a legal reply.
        return after.legalMoves.any { it.placementAfter == placement }
    }

    private fun Pending.copyDue(at: Long) = Pending(kind, placement, at, move, aliases, assumed, quick, pair)

    /** A legal move, a take-back or an amended last move that gives [placement]. */
    private fun resolve(placement: String): Pending? {
        val top = history.last()
        if (phase == OtbPhase.PLAYING) matchMove(top, placement)?.takeIf { (m, _, _) -> !(config.battle && landing == null && !top.position.inCheck && fights(m) && stays(m)) }?.let { (m, al, assumed) ->
            return Pending(Kind.MOVE, placement, 0, m, al, assumed)
        }
        // The hands take a piece as always; what a mark on it does (its taker goes too, or it goes home) comes after that.
        if (phase == OtbPhase.PLAYING) for (m in top.moves) if (m.captured != null && m.miss == null && (m.gone || m.back != null))
            aliasMatch(placement, asTaken(m), movedAliases(top.aliases, m))?.let { return Pending(Kind.MOVE, placement, 0, m, it, false) }
        if (history.size < 2 || top.card != null) return null
        val prev = history[history.size - 2]
        val last = top.played!!
        // A throw stands: only the promotion piece can still be changed.
        if (last.rolled) {
            if (last.move.promotion == null) return null
            for (m in prev.moves) if (m.from == last.move.from && m.to == last.move.to && m.uci != last.move.uci)
                matchMove(prev, placement, only = m.uci)?.takeIf { !it.third }?.let { (alt, al, _) -> return Pending(Kind.AMEND, placement, 0, alt, al, false) }
            return null
        }
        if (config.allowTakeback && last.move.card == null) aliasMatch(placement, prev.position.placement, prev.aliases)?.let {
            return Pending(Kind.TAKEBACK, placement, 0, null, it, false)
        }
        matchMove(prev, placement, exclude = last.move.uci)?.let { (m, al, assumed) ->
            return Pending(Kind.AMEND, placement, 0, m, al, assumed)
        }
        return null
    }

    /** The board after the capture [m] by itself. */
    private fun asTaken(m: ChessMove): String {
        val b = position.board.copyOf(); b[BoardFen.index(m.from)] = ' '; b[BoardFen.index(m.captureSquare!!)] = ' '
        b[BoardFen.index(m.to)] = m.promotion?.let { if (m.piece.isUpperCase()) it.uppercaseChar() else it.lowercaseChar() } ?: m.piece
        return BoardFen.compress(b)
    }

    /**
     * _resolveBoardFenMove: the legal move whose resulting placement is on the board. Aliases are squares
     * where a promoted piece is physically still a pawn; a pawn left on the last rank means queen.
     */
    private fun matchMove(at: Entry, placement: String, exclude: String? = null, only: String? = null): Triple<ChessMove, Set<Int>, Boolean>? {
        val aliases = at.aliases; val moves = at.moves
        for (m in moves) {
            if (m.uci == exclude || only != null && m.uci != only) continue
            val moved = movedAliases(aliases, m)
            aliasMatch(placement, m.placementAfter, moved)?.let { return Triple(m, it, false) }
        }
        for (m in moves) {
            if (m.uci == exclude || only != null && m.uci != only || m.promotion?.lowercaseChar() != 'q') continue
            // Only a pawn: a knight there is a knight.
            if (BoardFen.expand(placement)!![BoardFen.index(m.to)] != m.piece) continue
            val moved = movedAliases(aliases, m) + BoardFen.index(m.to)
            aliasMatch(placement, m.placementAfter, moved)?.let { if (BoardFen.index(m.to) in it) return Triple(m, it, true) }
        }
        return null
    }

    private fun movedAliases(aliases: Set<Int>, m: ChessMove): Set<Int> {
        val from = BoardFen.index(m.from)
        val to = BoardFen.index(m.to)
        return aliases.filter { it != to && it != from }.toSet() + (if (from in aliases) setOf(to) else emptySet())
    }

    /**
     * Null when [physical] differs from [logical]; else the alias squares that still hold a pawn.
     * An alias square may hold the logical piece or a pawn of the same colour, with [anyStandIn] any other piece too.
     */
    private fun aliasMatch(physical: String, logical: String, aliases: Set<Int>): Set<Int>? {
        if (physical == logical) return emptySet()
        if (aliases.isEmpty()) return null
        val p = BoardFen.expand(physical)!!
        val l = BoardFen.expand(logical)!!
        val kept = mutableSetOf<Int>()
        for (i in 0 until 64) {
            if (p[i] == l[i]) continue
            if (i in aliases && stand(i, l[i], p[i])) { kept.add(i); continue }
            return null
        }
        return kept
    }

    private fun onlyRemovals(logical: String, physical: String): Boolean {
        val l = BoardFen.expand(logical)!!
        val p = BoardFen.expand(physical)!!
        return (0 until 64).all { p[it] == l[it] || p[it] == ' ' }
    }

    /** _selectedSquareLiftedFromPhysicalFen, extended: one own piece lifted, opponent pieces may be off too. */
    private fun liftedOwnPiece(placement: String): LiftedPieceTargets? {
        val pos = position
        val l = pos.board
        val p = BoardFen.expand(read(placement))!!
        var own: Int? = null
        for (i in 0 until 64) {
            if (p[i] == l[i]) continue
            if (p[i] != ' ') return null
            if (pieceColor(l[i]) == pos.sideToMove) { if (own != null) return null; own = i }
        }
        val sq = BoardFen.square(own ?: return null)
        val targets = options.filter { it.from == sq && it.to != sq }.map { it.to }.toSet()
        return if (targets.isEmpty()) null else LiftedPieceTargets(sq, targets)
    }

    // ---------------------------------------------------------------- timers

    private fun tickInto(now: Long, events: MutableList<OtbEvent>) {
        pending?.let { p ->
            if (now >= p.dueAt && p.placement == stable && !(busy && p.kind == Kind.MOVE && !config.battle)) {
                pending = null
                commit(p, events)
                // Its answer stands there too, and it was held just as long.
                if (p.pair) { evaluate(p.placement, now, events); pending = pending?.copyDue(now)?.also { it.quick = true } }
            }
        }
        fightDue?.let { (m, at) ->
            if (now >= at && fight == null) { fightDue = null; fight = m; events.add(OtbEvent.FightStarted(m)) }
        }
        val since = mismatchSince
        if (since != null && illegalSquares == null && now - since >= config.fenDelayMs + config.moveRestoreDelayMs) {
            stable?.let { s ->
                illegalSquares = closestDifference(s)
                illegalSince = now
                events.add(OtbEvent.Illegal(illegalSquares!!))
            }
        }
    }

    /** Squares that differ from the nearest of: the current position, or any legal move's result. */
    private fun closestDifference(board: String): Set<String> {
        val placement = read(board)
        val top = history.last()
        var best = BoardFen.differentSquares(placement, top.position.placement)
        if (phase == OtbPhase.PLAYING) for (m in top.moves) {
            val d = BoardFen.differentSquares(placement, m.placementAfter)
            if (d.size < best.size) best = d
        }
        return best
    }

    private fun commit(p: Pending, events: MutableList<OtbEvent>) {
        when (p.kind) {
            Kind.MOVE -> if (p.move!!.before) events.addAll(change(p.move, p.dueAt, sync = false)) else { val rolled = landing != null; landing = null; push(p.move!!, p.aliases, p.assumed, events, rolled = rolled)
                if ((p.move.gone || p.move.back != null) && aliasMatch(p.placement, position.placement, p.aliases) == null) startSync() }
            Kind.TAKEBACK -> {
                val undone = undo()
                history[history.size - 1] = Entry(position, history.last().played, p.aliases, history.last().card)
                events.add(OtbEvent.TakeBack(undone))
            }
            // A quiet move that slid on into a capture: that still has to be fought.
            Kind.AMEND -> if (config.battle && !lastMove!!.rolled && p.move!!.captured != null && fights(p.move) && !history[history.size - 2].position.inCheck) {
                events.add(OtbEvent.TakeBack(undo()))
                stable?.let { evaluateBattle(it, p.dueAt, events) }
            } else {
                val old = undo()
                val idx = events.size
                val new = push(p.move!!, p.aliases, p.assumed, events, corrected = true, rolled = old.rolled)
                events.add(idx, OtbEvent.MoveCorrected(old, new))
            }
        }
        lift = null
        mismatchSince = null
        if (illegalSquares != null) { clearIllegal(); events.add(OtbEvent.IllegalCleared) }
    }

    private fun push(m: ChessMove, aliases: Set<Int>, assumed: Boolean, events: MutableList<OtbEvent>, corrected: Boolean = false, rolled: Boolean = false): PlayedMove {
        val before = position; touched.clear(); overruled = null
        val played = PlayedMove(history.size, m, before.san(m), before.fen, assumed, rolled)
        history.add(Entry(before.play(m), played, aliases))
        if (!corrected) events.add(OtbEvent.MovePlayed(played))
        m.captured?.let { events.add(OtbEvent.Capture(m.captureSquare!!, it)) }
        announceStatus(events)
        return played
    }

    private fun undo(): PlayedMove {
        val e = history.removeAt(history.size - 1); overruled = null
        if (phase == OtbPhase.GAME_OVER) { phase = OtbPhase.PLAYING; result = null }
        return e.played!!
    }

    private fun announceStatus(events: MutableList<OtbEvent>) {
        val pos = position
        if (pos.inCheck) pos.kingSquare(pos.sideToMove)?.let { events.add(OtbEvent.Check(it, pos.sideToMove)) }
        // A miss repeats nothing: only stalemate can follow from it.
        val end = if (lastMove?.missed == true) (if (pos.isStalemate) GameResult(GameEndReason.STALEMATE, null) else null)
            else gameEnd(history.filter { it.played?.missed != true }.map { it.position })
        if (end != null) {
            result = end
            phase = OtbPhase.GAME_OVER
            events.add(OtbEvent.GameEnded(end))
        } else if (phase == OtbPhase.GAME_OVER) {
            phase = OtbPhase.PLAYING
            result = null
        }
    }

    private fun startSync() {
        setupTarget = position
        syncing = true
        pending = null
        lift = null
        fightDue = null
        mismatchSince = null
        clearIllegal()
    }

    private fun clearIllegal() { illegalSquares = null; mismatchSince = null }

    // ---------------------------------------------------------------- LEDs

    /** LED colours in physical board order (orientation applied). */
    fun frame(nowMs: Long): LedFrame {
        val pal = config.palette
        val logical = IntArray(64)
        fun set(sq: String, c: Int) { logical[BoardFen.index(sq)] = c }
        val target = setupTarget
        if (target != null) {
            // Setup / re-sync guidance (_refreshFenDifferenceLeds): missing pieces and wrong squares.
            val board = stable?.let(BoardFen::expand) ?: target.board
            val aliases = if (syncing) history.last().aliases else emptySet()
            for (i in 0 until 64) {
                val want = target.board[i]
                val have = board[i]
                if (want == have) continue
                if (i in aliases && have == (if (want.isUpperCase()) 'P' else 'p')) continue
                logical[i] = if (have == ' ') pal.setupMissing else pal.setupWrong
            }
        } else {
            if (nowMs < startSignalUntil) {
                // Start signal: two pulses on the two middle ranks.
                val step = (startSignalUntil - nowMs) * 4 / config.startSignalMs.coerceAtLeast(1)
                if (step % 2 == 1L) for (i in 24 until 40) logical[i] = pal.startSignal
            }
            if (config.coach && phase == OtbPhase.PLAYING && lift == null) {
                threats()[sideToMove].squares.forEach { set(it, pal.coachThreat) }
            }
            if (config.showLastMove) lastMove?.let { set(it.move.from, pal.lastMove); set(it.move.to, pal.lastMove) }
            lift?.let { l ->
                if (config.showLegalTargets) { set(l.sourceSquare, pal.liftSource); l.targetSquares.forEach { set(it, pal.legalTarget) } }
            }
            val pos = position
            val res = result
            if (res != null) {
                for (c in PieceColor.entries) pos.kingSquare(c)?.let {
                    set(it, when (res.winner) { null -> pal.drawKing; c -> pal.winnerKing; else -> pal.loserKing })
                }
            } else if (config.showCheck && pos.inCheck) {
                pos.kingSquare(pos.sideToMove)?.let { set(it, pal.check) }
            }
            illegalSquares?.let { sq ->
                val on = ((nowMs - illegalSince) / (config.flashPeriodMs / 2).coerceAtLeast(1)) % 2 == 0L
                sq.forEach { set(it, if (on) pal.illegal else Led.OFF) }
            }
        }
        val out = IntArray(64)
        for (i in 0 until 64) out[orientation.toPhysicalIndex(i)] = logical[i]
        return LedFrame(out)
    }
}
