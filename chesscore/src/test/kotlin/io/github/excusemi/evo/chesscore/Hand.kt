package io.github.excusemi.evo.chesscore

/** Simulates the Evo stream: a reading every 170 ms (about 6 a second), and a player's hand. */
class Hand(val game: OtbGame = OtbGame(), var placement: String = BoardFen.START_PLACEMENT) {
    var t = 0L
    val events = mutableListOf<OtbEvent>()

    /** Stream the current placement for [ms]. */
    fun hold(ms: Long = 340): Hand {
        val end = t + ms
        while (t < end) { events += game.onBoardFen(placement, t); t += 170 }
        return this
    }

    /** Apply edits like "-e2 +e4P" (lift from e2, put a white pawn on e4), then stream it for [ms]. */
    fun step(edits: String, ms: Long = 340): Hand {
        val b = BoardFen.expand(placement)!!
        for (e in edits.trim().split(Regex("\\s+"))) {
            val sq = BoardFen.index(e.substring(1, 3))
            when (e[0]) {
                '-' -> b[sq] = ' '
                '+' -> b[sq] = e[3]
                else -> error(e)
            }
        }
        placement = BoardFen.compress(b)
        return hold(ms)
    }

    /** A whole move by hand: lift, (pause), place, then wait until the move counts. */
    fun settle(ms: Long = 1200) = hold(ms)

    fun setup(): Hand { placement = BoardFen.compress(game.startPosition.board); return hold(400) }

    /** Raw stream of one placement string (for rotated boards). */
    fun raw(fen: String, ms: Long = 340): Hand { placement = fen; return hold(ms) }

    inline fun <reified T : OtbEvent> of(): List<T> = events.filterIsInstance<T>()
    fun sans() = game.moves.map { it.san }
    fun clear() = events.clear()
}
