// Transport boundary, written for this project. chesscore itself knows no transport: it takes
// placements and gives LED frames. An Evo (WebSocket / AIDL) or Chessnut Air (BLE) transport implements [Board].
package io.github.excusemi.evo.chesscore

enum class LedColors { NONE, SINGLE, RGB }

data class BoardCapabilities(
    val name: String,
    val ledColors: LedColors,
    /** Most LED frames per second the board takes without dropping commands. */
    val maxFrameRate: Double,
    /** True when the board may stream the position rotated (let [BoardOrientationResolver] decide). */
    val mayBeReversed: Boolean = true,
) {
    val hasLeds: Boolean get() = ledColors != LedColors.NONE
}

/** A physical board: placement updates in, LED frames out. */
interface Board {
    val capabilities: BoardCapabilities

    /** [listener] gets every placement reading (first FEN field, a8 first) with a millisecond timestamp. */
    fun setPlacementListener(listener: ((placement: String, nowMs: Long) -> Unit)?)

    /** Show [frame] (index 0 = a8). Implementations send only what changed and apply their own brightness. */
    fun setLeds(frame: LedFrame)

    fun clearLeds() = setLeds(LedFrame())
}

/** Wires a [Board] to an [OtbGame]: readings go in, frames go out at most [BoardCapabilities.maxFrameRate]. */
class OtbSession(val board: Board, val game: OtbGame, private val onEvents: (List<OtbEvent>) -> Unit = {}) {
    private var lastFrame: LedFrame? = null
    private var lastSentAt = Long.MIN_VALUE / 2

    fun start() = board.setPlacementListener { p, now -> onEvents(game.onBoardFen(p, now).also { pushLeds(now) }) }
    fun stop() { board.setPlacementListener(null); board.clearLeds(); lastFrame = null }

    /** Call a few times a second for timers and flashing. */
    fun tick(nowMs: Long) { onEvents(game.tick(nowMs)); pushLeds(nowMs) }

    private fun pushLeds(now: Long) {
        val caps = board.capabilities
        if (!caps.hasLeds) return
        if (now - lastSentAt < (1000 / caps.maxFrameRate).toLong()) return
        var f = game.frame(now)
        if (caps.ledColors == LedColors.SINGLE) f = f.monochrome()
        if (f == lastFrame) return
        board.setLeds(f)
        lastFrame = f
        lastSentAt = now
    }
}

/** Evo WebSocket text protocol helper (`led <i> <on> <r> <g> <b>`), for an Evo [Board] implementation. */
object EvoProtocol {
    val CAPABILITIES = BoardCapabilities("Chessnut Evo", LedColors.RGB, maxFrameRate = 10.0)

    /** Commands for the LEDs that changed from [previous] (all lit ones when null), scaled by [brightness]. */
    fun ledCommands(frame: LedFrame, previous: LedFrame?, brightness: Double = 0.35): List<String> = frame.changedFrom(previous).map { i ->
        val c = frame[i]
        val r = ((c shr 16 and 255) * brightness).toInt()
        val g = ((c shr 8 and 255) * brightness).toInt()
        val b = ((c and 255) * brightness).toInt()
        "led $i ${r + g + b > 0} $r $g $b"
    }
}
