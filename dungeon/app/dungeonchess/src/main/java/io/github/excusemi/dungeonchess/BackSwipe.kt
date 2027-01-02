package io.github.excusemi.dungeonchess

import android.view.MotionEvent
import kotlin.math.abs

/**
 * One finger from the left edge to the right goes back one step, as the key at the top left (owner, 2027-01-02).
 * In the menus and Review only: in a game it could leave the game by accident.
 */
class BackSwipe(private val edge: Float, private val far: Float, private val back: () -> Unit) {
    enum class Now { NO, MAYBE, OURS }
    var now = Now.NO; private set
    private var x0 = 0f; private var y0 = 0f

    fun down(x: Float, y: Float, may: Boolean) { x0 = x; y0 = y; now = if (may && x <= edge) Now.MAYBE else Now.NO }

    /** True from the moment it is a swipe: what lies under the finger hears no more of it. */
    fun move(x: Float, y: Float): Boolean {
        val dx = x - x0; val dy = abs(y - y0)
        if (now == Now.MAYBE) { if (dy > far / 5 && dy > dx) now = Now.NO else if (dx > far / 3 && dx > 2 * dy) now = Now.OURS }
        return now == Now.OURS
    }

    fun up(x: Float): Boolean { val ours = now == Now.OURS; now = Now.NO; if (ours && x - x0 >= far) back(); return ours }
    fun stop() { now = Now.NO }
    /** On [v], where a finger moves the pieces. */
    fun on(v: android.view.View, e: MotionEvent): Boolean { val r = android.graphics.Rect(); return v.getGlobalVisibleRect(r) && r.contains(e.x.toInt(), e.y.toInt()) }

    /** For dispatchTouchEvent: [pass] gives the touch to the screen. */
    fun touch(e: MotionEvent, may: (MotionEvent) -> Boolean, pass: (MotionEvent) -> Boolean): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e.x, e.y, may(e))
            MotionEvent.ACTION_POINTER_DOWN -> if (now == Now.MAYBE) stop()
            MotionEvent.ACTION_MOVE -> { val was = now
                if (move(e.x, e.y)) { if (was == Now.MAYBE) MotionEvent.obtain(e).let { it.action = MotionEvent.ACTION_CANCEL; pass(it); it.recycle() }; return true } }
            MotionEvent.ACTION_UP -> if (up(e.x)) return true
            MotionEvent.ACTION_CANCEL -> if (now == Now.OURS) { stop(); return true } else stop()
        }
        return now == Now.OURS || pass(e)
    }
}
