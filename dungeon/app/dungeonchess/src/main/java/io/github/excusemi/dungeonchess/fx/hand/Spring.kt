package io.github.excusemi.dungeonchess.fx.hand

import kotlin.math.sqrt

/**
 * A damped spring toward [target]: stiffness [k] (1/s^2) and damping ratio [zeta] (below 1 overshoots).
 * Fixed 240 Hz substeps, so it behaves the same at any frame rate.
 */
class Spring(var value: Float = 0f, var k: Float = 170f, var zeta: Float = 0.6f) {
    var v = 0f
    var target = value

    fun step(dt: Float) {
        var left = dt
        val c = 2f * zeta * sqrt(k)
        while (left > 0f) {
            val h = if (left > STEP) STEP else left
            v += (k * (target - value) - c * v) * h
            value += v * h
            left -= h
        }
    }

    fun snap(x: Float) { value = x; target = x; v = 0f }
    fun kick(dv: Float) { v += dv }
    val resting get() = kotlin.math.abs(v) < 0.5f && kotlin.math.abs(target - value) < 0.5f

    private companion object { const val STEP = 1f / 240f }
}
