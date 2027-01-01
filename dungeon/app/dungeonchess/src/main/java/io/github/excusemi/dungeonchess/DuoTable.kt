package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.PhoneTable.Box

/**
 * Two players on one phone that lies between them, with the pieces moved on the screen (dungeon/TWO-PLAYERS.md). The board lies in the middle and never
 * turns; each player has the half at his own edge, the far one turned round. Everything here is in 1/720 of the width. [high] is the height of the
 * screen, [top] what a camera takes there: the page begins under it, so that both halves are the same.
 * The boxes of a half are as its own player sees them: 0 is the edge of the board. Who is to move has his cards; who waits has his name and the keys.
 */
class DuoTable(val high: Int, val top: Int = 0) {
    /** The page without the camera, and one half of it. */
    val page = high - top
    val half = (page - BOARD) / 2
    /** On the page. */
    val frame = Box(4, half, BOARD, page - 2 * half)

    // Always there, in the same place: nothing of it moves when the hand changes.
    fun clock() = Box(8, 4, 154, 76)
    /** Beside a clock: one stone with their number. */
    fun gems(clock: Boolean) = if (clock) Box(GEMS, 4, 80, 76) else Box(10, 2, 236, 84)
    val lying = Box(252, 2, 140, 84)

    // Who is to move: one row, and under it the cards.
    val resign = Box(396, 8, 72, 72)
    val draw = Box(472, 8, 72, 72)
    val pile = Box(550, 0, 72, 86)
    val fire = Box(626, 0, 90, 88)
    /** One card; three lie beside each other. */
    val card = minOf(224, (half - ROW - UNDER - 6) * 2 / 3)
    val cards = Box(0, half - UNDER - card * 3 / 2, 720, card * 3 / 2)
    /** The view they are drawn in: it goes under the edge. */
    val hand = Box(0, cards.y - 20, 720, half - cards.y + 20)
    /** Signs of the book, words and lights take the row for a moment; the gems stay in sight. */
    val said = Box(252, 2, 464, 84)
    /** More than fits there: under the row, over the cards, which go down for it. */
    val wide = Box(8, 92, 704, 84)
    val lower = 90
    /** One light has the place of the pile, more of them that of resign and draw too. */
    fun lights(n: Int) = if (n < 2) pile.copy(y = 2, h = 84) else Box(resign.x, 2, pile.right - resign.x, 84)

    // Who waits.
    private val keys = half - 110
    val back = Box(14, keys, 96, 104)
    val name = Box(122, keys, 330, 112)
    val help = Box(506, keys, 200, 104)
    val taken = Box(10, 94, 340, 42)
    val bar = Box(640, 2, 74, keys - 8)
    val told = Box(10, 140, 620, keys - 144)

    // Who is asked something: his cards or keys make room.
    val answers = Box(14, half - 112, 692, 100)
    val question = Box(14, 94, 692, half - 112 - 98)

    /** How far a label stays from his own edge: over the rim of the board, or for who waits where he reads other words. */
    fun tipFoot(waits: Boolean) = if (waits) half - told.bottom else half + 2
    /** The middle of the board, for a card that is played. */
    val slot = Box(360 - 100, frame.h / 2 - 150, 200, 300)

    companion object {
        const val BOARD = 712; private const val ROW = 88; /** Where the gems begin beside a clock. */ const val GEMS = 168; private const val UNDER = 24
        /** For this screen, when the pieces are moved on it; else null. */
        fun of(a: android.app.Activity) = if (!AidlBoard.touch(a)) null else PhoneTable.of(a, true, two = true)?.let { DuoTable(it.high, it.top) }
    }
}
