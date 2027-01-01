package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.LedFrame

/**
 * What a Chessnut Move understands on top of the Air's language (ChessnutNext, GPL-3.0, physical_board_protocol.dart): lights in seven fixed colours, and
 * a position it drives its pieces to. Not tried on a real Move yet (dungeon/AIR.md). Squares: 0 = a8, 63 = h1; it counts each row from h to a, two squares in a byte.
 */
object MoveCodec {
    private const val PIECES = ".qkbpnRPrBNQK"
    fun isMove(name: String?) = name != null && name.lowercase().let { "move" in it && "evo" !in it }

    private fun nibbles(v: (Int) -> Int) = ByteArray(32) { i -> val row = i / 4 * 8; val f = i % 4 * 2; (v(row + 7 - f) or (v(row + 6 - f) shl 4)).toByte() }
    /** The pieces go to [placement], the first field of a FEN; null when that is no position. The last byte: not strict, as the maker's own app does by default. */
    fun drive(placement: String): ByteArray? {
        val b = BoardFen.expand(BoardFen.boardOnly(placement)) ?: return null
        if (b.any { it != ' ' && it !in PIECES }) return null
        return AirCodec.bytes(0x42, 33) + nibbles { i -> if (b[i] == ' ') 0 else PIECES.indexOf(b[i]) } + 0.toByte()
    }
    fun leds(f: LedFrame): ByteArray = AirCodec.bytes(0x43, 0x20) + nibbles { code(f[it]) }

    /**
     * The board has no white, purple or light blue. White (your own piece and where it may go) is yellow; what only purple, light blue and yellow tell apart
     * stays on the screen, as beside an Air, so that no colour says two things at once.
     */
    fun code(c: Int): Int {
        if (c == 0 || !OneColour.strong(c)) return 0
        return when (Meaning.of(c)) {
            Meaning.DANGER -> 1; Meaning.GOOD -> 2; Meaning.HIS_MOVE -> 3; Meaning.LIME -> 5; Meaning.YOURS -> 6; Meaning.WARN -> 7
            Meaning.C -> if (Status.of(c) == Status.SHADE_3) 6 else 0
            else -> 0
        }
    }
}

/**
 * When the board may drive its pieces, and until when the game looks away: on the way they stand anywhere. Only when nothing moved for a while, so never under a hand; each
 * position once. Did it not get there, the hands finish it as on any other board. No Android in here.
 */
class Driver(private val go: (String) -> Boolean, private val note: (String) -> Unit = {}) {
    private var last: String? = null; private var stillSince = 0L; private var asked: String? = null; private var from = 0L
    var busy = false; private set

    /** The board shows [placement], the game would like [want] (null: nothing) and may ask for pieces that are not on the board ([fetch]). True: the game must not see this. */
    fun read(placement: String, want: String?, fetch: Boolean, now: Long): Boolean {
        val p = BoardFen.boardOnly(placement); if (p != last) { last = p; stillSince = now }
        if (busy) {
            val there = p == asked
            // Something else came up in the game: the board finishes, and the game looks again.
            if (there && now - stillSince >= SETTLE_MS || now - stillSince >= STUCK_MS || now - from >= MOST_MS) { busy = false; note(if (there) "the board is there after ${now - from} ms" else "the board stopped before it was there, the hands go on") }
            return busy
        }
        if (want == null) { asked = null; return false }
        if (want == p || want == asked || now - stillSince < STILL_MS) return false
        if (!fetch && !here(p, want)) return false
        asked = want; from = now; stillSince = now; busy = go(want); note(if (busy) "the board drives to $want" else "the board would not drive")
        return busy
    }
    fun stop() { busy = false; asked = null; last = null }

    companion object {
        /** Nothing moved for so long: no hand is over the board. */
        const val STILL_MS = 1500L
        const val SETTLE_MS = 400L
        const val STUCK_MS = 6000L
        const val MOST_MS = 90_000L
        /** Every piece that [want] needs stands on the board. */
        fun here(p: String, want: String): Boolean { val have = p.filter { it.isLetter() }.groupingBy { it }.eachCount(); return want.filter { it.isLetter() }.groupingBy { it }.eachCount().all { (k, n) -> (have[k] ?: 0) >= n } }
    }
}
