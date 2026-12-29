// Ported from ChessnutNext (GPL-3.0), lib/services/physical_board_orientation.dart,
// lib/services/board_editor_led_feedback.dart and the board-FEN helpers of
// lib/screens/game_room_screen.dart (_expandBoardFen, _differentSquares, _boardOnlyFen).
package io.github.excusemi.evo.chesscore

/** Piece placement helpers. Index 0 = a8, 7 = h8, 56 = a1, 63 = h1 (FEN order). Empty square = ' '. */
object BoardFen {
    const val START_PLACEMENT = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
    private const val PIECES = "prnbqkPRNBQK"

    /** First FEN field only (physicalBoardOnlyFen / _boardOnlyFen). */
    fun boardOnly(fen: String): String = fen.trim().split(Regex("\\s+")).first()

    /** 64 chars, or null when the placement is malformed (expandPhysicalBoardFen). */
    fun expand(fen: String): CharArray? {
        val ranks = boardOnly(fen).split('/')
        if (ranks.size != 8) return null
        val out = CharArray(64) { ' ' }
        var i = 0
        for (rank in ranks) {
            var len = 0
            for (c in rank) {
                if (c in '1'..'8') { len += c - '0'; i += c - '0' }
                else if (c in PIECES) { if (i >= 64) return null; out[i++] = c; len++ }
                else return null
                if (len > 8) return null
            }
            if (len != 8) return null
        }
        return if (i == 64) out else null
    }

    /** compressPhysicalBoardFen. */
    fun compress(board: CharArray): String {
        require(board.size == 64)
        val sb = StringBuilder()
        for (r in 0 until 8) {
            var empty = 0
            for (f in 0 until 8) {
                val p = board[r * 8 + f]
                if (p == ' ') empty++ else { if (empty > 0) sb.append(empty); empty = 0; sb.append(p) }
            }
            if (empty > 0) sb.append(empty)
            if (r < 7) sb.append('/')
        }
        return sb.toString()
    }

    fun index(square: String): Int {
        require(square.length == 2 && square[0] in 'a'..'h' && square[1] in '1'..'8') { "bad square $square" }
        return (7 - (square[1] - '1')) * 8 + (square[0] - 'a')
    }

    fun square(index: Int): String = "${'a' + index % 8}${8 - index / 8}"

    /** _differentSquares: squares whose content differs. */
    fun differentSquares(a: String, b: String): Set<String> {
        val x = expand(a) ?: return emptySet()
        val y = expand(b) ?: return emptySet()
        return (0 until 64).filter { x[it] != y[it] }.map(::square).toSet()
    }

    /** physicalBoardFenDifferenceCount. */
    fun differenceCount(a: String, b: String): Int? {
        val x = expand(a) ?: return null
        val y = expand(b) ?: return null
        return (0 until 64).count { x[it] != y[it] }
    }

    /** boardEditorOccupiedSquares. */
    fun occupiedSquares(fen: String): Set<String>? =
        expand(fen)?.let { b -> (0 until 64).filter { b[it] != ' ' }.map(::square).toSet() }
}

/** PhysicalBoardFenMapping: the board may stream the position rotated by 180 degrees. */
enum class BoardMapping { IDENTITY, REVERSED }

/** mapPhysicalBoardFen. */
fun mapBoardFen(fen: String, mapping: BoardMapping): String {
    val b = BoardFen.expand(fen) ?: return BoardFen.boardOnly(fen)
    return BoardFen.compress(if (mapping == BoardMapping.IDENTITY) b else b.reversedArray())
}

/** mapPhysicalBoardSquare. */
fun mapBoardSquare(square: String, mapping: BoardMapping): String {
    if (mapping == BoardMapping.IDENTITY || !Regex("^[a-h][1-8]$").matches(square)) return square
    return "${'h' - (square[0] - 'a')}${9 - (square[1] - '0')}"
}

/** closestPhysicalBoardFenMapping: the mapping that brings [physicalFen] strictly closer to a reference, else null. */
fun closestBoardMapping(physicalFen: String, referenceFens: Iterable<String>): BoardMapping? {
    val refs = referenceFens.map(BoardFen::boardOnly).filter { it.isNotEmpty() }
    if (refs.isEmpty()) return null
    val id = mapBoardFen(physicalFen, BoardMapping.IDENTITY)
    val rev = mapBoardFen(physicalFen, BoardMapping.REVERSED)
    var bestId: Int? = null
    var bestRev: Int? = null
    for (r in refs) {
        BoardFen.differenceCount(id, r)?.let { if (bestId == null || it < bestId!!) bestId = it }
        BoardFen.differenceCount(rev, r)?.let { if (bestRev == null || it < bestRev!!) bestRev = it }
    }
    val i = bestId ?: return null
    val v = bestRev ?: return null
    return when { i < v -> BoardMapping.IDENTITY; v < i -> BoardMapping.REVERSED; else -> null }
}

/** PhysicalBoardOrientationResolver (settings reduced to allowFlip and autoFlip). */
class BoardOrientationResolver(allowFlip: Boolean = true, autoFlip: Boolean = true) {
    var allowFlip = allowFlip; private set
    var autoFlip = autoFlip; private set
    var mapping = BoardMapping.IDENTITY; private set
    private var resolved = false
    val isReversed get() = mapping == BoardMapping.REVERSED

    fun updateSettings(allowFlip: Boolean, autoFlip: Boolean): Boolean {
        val previous = mapping
        this.allowFlip = allowFlip
        this.autoFlip = autoFlip
        if (!allowFlip) { mapping = BoardMapping.IDENTITY; resolved = true }
        return previous != mapping
    }

    fun reset() { mapping = BoardMapping.IDENTITY; resolved = false }

    fun setManualMapping(m: BoardMapping): Boolean {
        val changed = mapping != m
        mapping = m
        resolved = true
        return changed
    }

    fun normalize(physicalFen: String, referenceFens: Iterable<String>): String {
        val boardFen = BoardFen.boardOnly(physicalFen)
        if (boardFen.isEmpty() || (!allowFlip && !resolved)) return boardFen
        val refs = referenceFens.map(BoardFen::boardOnly).filter { it.isNotEmpty() }
        if (allowFlip && autoFlip && refs.isNotEmpty()) {
            closestBoardMapping(boardFen, refs)?.let { mapping = it; resolved = true }
        }
        if (resolved && isReversed && boardFen in refs) return boardFen
        return mapBoardFen(boardFen, mapping)
    }

    fun normalizeWithLockedMapping(physicalFen: String, referenceFens: Iterable<String>): String {
        val boardFen = BoardFen.boardOnly(physicalFen)
        if (boardFen.isEmpty()) return boardFen
        val refs = referenceFens.map(BoardFen::boardOnly).filter { it.isNotEmpty() }
        if (resolved && isReversed && boardFen in refs) return boardFen
        return mapBoardFen(boardFen, mapping)
    }

    fun toPhysicalFen(logicalFen: String): String = mapBoardFen(logicalFen, mapping)
    fun toPhysicalSquares(squares: Iterable<String>): Set<String> = squares.map { mapBoardSquare(it, mapping) }.toSet()
    fun toPhysicalIndex(logicalIndex: Int): Int = if (isReversed) 63 - logicalIndex else logicalIndex
}

/**
 * BoardFenStabilityBuffer (lib/services/board_settings_service.dart): a placement counts once it was
 * read [readings] times in a row, and is reported once per change.
 */
class BoardFenStabilityBuffer(private val readings: Int = 2) {
    private var candidate: String? = null
    private var lastStable: String? = null
    private var count = 0

    /** Returns the placement when it just became stable, else null. */
    fun add(fen: String): String? {
        if (candidate == fen) count++ else { candidate = fen; count = 1 }
        if (count >= readings && lastStable != fen) { lastStable = fen; return fen }
        return null
    }

    fun cancelPending() { candidate = null; count = 0 }
    fun reset() { cancelPending(); lastStable = null }
}
