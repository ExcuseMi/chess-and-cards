package io.github.excusemi.dungeonchess

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.U

/** The page of the home screen: a finger that goes down over it looks for a newer version ([go]). The page itself stays where it is (owner, 2027-01-02). */
class PullDown(context: Context, private val may: () -> Boolean, private val go: () -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x0 = 0f; private var y0 = 0f; private var ready = false; private var pulling = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; pulling = false; ready = may() }
            // A second finger is no pull.
            MotionEvent.ACTION_POINTER_DOWN -> ready = false
            MotionEvent.ACTION_MOVE -> { val d = e.y - y0; if (ready && d > 2 * slop && d > 2 * Math.abs(e.x - x0)) { pulling = true; return true } }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            // Nothing else was under the finger: the moves come here.
            MotionEvent.ACTION_DOWN -> return ready
            MotionEvent.ACTION_MOVE -> if ((pulling || onInterceptTouchEvent(e)) && ready && e.y - y0 >= U.px(FAR)) { ready = false; go() }
        }
        return true
    }

    companion object { /** Mockup pixels: this far down it counts. */ const val FAR = 200 }
}
