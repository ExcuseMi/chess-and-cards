package io.github.excusemi.dungeonchess

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a colour says (dungeon/COLORS.md, the table on top): one colour, one meaning, on the LEDs and on the screen. Every light and every
 * view takes its colour from here. Gold, bronze, iron and cream are material, never a message; Battle keeps its own colours for now.
 */
enum class Meaning(val led: Int, screen: Int, calm: Int = 0, deep: Int = 0) {
    /** Danger, or wrong. */
    DANGER(0xFF0000, 0xCE543C, 0xAE4D40, 0xD03A28),
    GOOD(0x00DC00, 0x60BE6E, 0x69A97B, 0x1E9A4C),
    /** The other side's move, castling, a piece that is missing: put this piece here. */
    HIS_MOVE(0x0014FF, 0x4A7CE0, deep = 0x2C62D8),
    /** Your piece in your hand, your own move; [dim]: where it may go. Also a draw. */
    YOURS(0xFFFFFF, 0xFFF4DC, 0xEEE2C6),
    GEM(0xFF30A0, 0xFF30A0),
    /** Which is which, neither good nor bad; never without words in the same colour. */
    A(0x6C00FF, 0xA060FF), B(0x00C8FF, 0x00C8FF), C(0xFFD200, 0xFFD200),
    /** Between good and danger: protected, but a trade there loses. Only on Loose Pieces (owner, 12-29) and True Colors (12-30), where the words say which. */
    WARN(0xFF6A00, 0xE8923A, 0xC47E3C, 0xD9761E),
    /** Nearly as good as green. Only on True Colors, which runs from green over yellow and orange to red (owner, 12-30: more shades). */
    LIME(0x80E000, 0xB4D455, 0xA3B765, 0x7FA820);

    val screen: Int = 0xFF000000.toInt() or screen
    /** The same, calmer: enamel, for charts and small signs. */
    val calm: Int = 0xFF000000.toInt() or if (calm == 0) screen else calm
    /** The same, deeper: for marks on the light board of the Evo set. */
    val deep: Int = 0xFF000000.toInt() or if (deep == 0) screen else deep

    /** The same colour to the eye, [n] less in its strongest part: so that a light can be traced back to its [Status]. */
    fun nuance(n: Int): Int { val top = parts(led).max(); return parts(led).map { if (it == top) it - n else it }.let { rgb(it) } }
    fun dim(k: Float): Int = rgb(parts(led).map { (it * k).roundToInt() })

    companion object {
        /** How a text asks for a square in a colour: "[blue]". */
        val WORDS = mapOf("red" to DANGER, "green" to GOOD, "blue" to HIS_MOVE, "white" to YOURS, "purple" to A, "cyan" to B, "yellow" to C, "orange" to WARN, "lime" to LIME)
        /** Everything side by side, to judge on the real board (Options, About, a long press on the version): all eight two high; below, red beside orange, purple beside blue, and yellow. */
        val picture: IntArray get() = IntArray(64) { i -> val f = i % 8; when (i / 8) { 1, 2 -> entries[f].led; 4, 5 -> if (f == 0) DANGER.led else if (f == 1) WARN.led else if (f == 6) C.led else if (f in 2..3) A.led else if (f in 4..5) HIS_MOVE.led else LIME.led; else -> 0 } }
        private fun parts(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)
        private fun rgb(p: List<Int>) = (p[0] shl 16) or (p[1] shl 8) or p[2]
        /** Rounding of a dimmed light, at full strength again. */
        private const val NEAR = 18
        /** What the light [rgb] says, however dim it is; null: nothing in the table. */
        fun of(rgb: Int): Meaning? {
            val p = parts(rgb); val top = p.max(); if (top == 0) return null
            return entries.minByOrNull { far(it, p, top) }?.takeIf { far(it, p, top) <= maxOf(NEAR, 255 / top) }
        }
        private fun far(m: Meaning, p: List<Int>, top: Int): Int { val q = parts(m.led); val t = q.max(); return (0..2).maxOf { abs(p[it] * 255 / top - q[it] * 255 / t) } }
        /** The light [rgb] as the screen shows it; a colour of Battle at full strength. */
        fun screen(rgb: Int): Int = of(rgb)?.screen ?: parts(rgb).let { p -> val top = maxOf(1, p.max()); 0xFF000000.toInt() or rgb(p.map { it * 255 / top }) }
    }
}
