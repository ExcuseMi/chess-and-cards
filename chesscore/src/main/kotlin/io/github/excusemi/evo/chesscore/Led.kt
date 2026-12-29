// Written for this project. Colour roles follow ChessnutNext game_room_screen.dart
// _sendMoveComposedLeds (difference = red, hint/opponent move = blue, legal targets = green).
package io.github.excusemi.evo.chesscore

object Led {
    const val OFF = 0x000000
    const val RED = 0xFF0000
    const val GREEN = 0x00FF00
    const val BLUE = 0x0000FF
    fun rgb(r: Int, g: Int, b: Int) = (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}

/** Colours used by [OtbGame.frame], at full intensity; the transport scales brightness. */
data class LedPalette(
    val setupMissing: Int = Led.BLUE,
    val setupWrong: Int = Led.RED,
    val startSignal: Int = Led.GREEN,
    val lastMove: Int = Led.rgb(255, 160, 0),
    val liftSource: Int = Led.rgb(255, 255, 255),
    val legalTarget: Int = Led.GREEN,
    val check: Int = Led.RED,
    val illegal: Int = Led.RED,
    val coachThreat: Int = Led.rgb(255, 60, 0),
    val winnerKing: Int = Led.GREEN,
    val loserKing: Int = Led.RED,
    val drawKing: Int = Led.rgb(255, 160, 0),
)

/** 64 colours 0xRRGGBB in board order: index 0 = a8 ... 63 = h1, (the Evo numbers its LEDs the same way). */
class LedFrame(val colors: IntArray = IntArray(64)) {
    init { require(colors.size == 64) }
    operator fun get(i: Int) = colors[i]
    operator fun get(square: String) = colors[BoardFen.index(square)]
    val lit: Set<Int> get() = (0 until 64).filter { colors[it] != Led.OFF }.toSet()
    fun litSquares(): Map<String, Int> = lit.associate { BoardFen.square(it) to colors[it] }

    /** Indices whose colour differs from [previous] (all lit ones when null). */
    fun changedFrom(previous: LedFrame?): List<Int> =
        (0 until 64).filter { if (previous == null) colors[it] != Led.OFF else colors[it] != previous.colors[it] }

    /** For single-colour boards (Chessnut Air): every lit LED on, as [color]. */
    fun monochrome(color: Int = Led.RED): LedFrame = LedFrame(IntArray(64) { if (colors[it] != Led.OFF) color else Led.OFF })

    override fun equals(other: Any?) = other is LedFrame && other.colors.contentEquals(colors)
    override fun hashCode() = colors.contentHashCode()
    override fun toString() = (0 until 8).joinToString("\n") { r ->
        (0 until 8).joinToString("") { f -> if (colors[r * 8 + f] == Led.OFF) "." else "#" }
    }
}
