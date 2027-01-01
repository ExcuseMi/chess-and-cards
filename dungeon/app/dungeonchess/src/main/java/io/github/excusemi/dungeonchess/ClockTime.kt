package io.github.excusemi.dungeonchess

/** The time of a game as chess apps write it: minutes for the whole game + seconds back after every own move (owner, 12-31). [other]: the minutes of the second player, 0: the same. */
data class ClockTime(val minutes: Int, val bonus: Int = 0, val other: Int = 0) {
    override fun toString() = if (other == 0 || other == minutes) "$minutes+$bonus" else "$minutes+$bonus / $other+$bonus"
    companion object {
        val BLITZ = listOf(ClockTime(3, 2), ClockTime(5, 0), ClockTime(5, 3))
        val RAPID = listOf(ClockTime(10, 0), ClockTime(10, 5), ClockTime(15, 10))
        val LONG = listOf(ClockTime(30, 0), ClockTime(30, 20))
        const val MOST = 90; const val BONUS = 60
        /** From here on minutes from an Hourglass still are a help and not the whole game. */
        const val HOURGLASS = 10
    }
}
