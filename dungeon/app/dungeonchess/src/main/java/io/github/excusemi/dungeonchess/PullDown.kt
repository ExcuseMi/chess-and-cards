package io.github.excusemi.dungeonchess

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** The page of the home screen: pulled down it looks for a newer version (owner, 2026-12-30). It follows the finger, heavier the further it goes; a plate above it says what letting go does. */
class PullDown(context: Context, private val may: () -> Boolean, private val go: () -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x0 = 0f; private var y0 = 0f; private var ready = false; private var pulling = false
    private val sign = kitText(context, U.px(32), U.BONE, true).apply { gravity = Gravity.CENTER; background = PanelDrawable(); contentDescription = "pull_down" }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y + translationY; pulling = false; ready = may() }
            // A second finger is no pull.
            MotionEvent.ACTION_POINTER_DOWN -> ready = false
            MotionEvent.ACTION_MOVE -> { val d = e.y + translationY - y0; if (ready && d > 2 * slop && d > 2 * Math.abs(e.x - x0)) { pulling = true; y0 += 2 * slop; begin(); return true } }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            // Nothing else was under the finger: the moves come here.
            MotionEvent.ACTION_DOWN -> return ready
            MotionEvent.ACTION_MOVE -> { if (!pulling && !onInterceptTouchEvent(e)) return true; pull(e.y + translationY - y0) }
            MotionEvent.ACTION_UP -> if (pulling) end(translationY >= U.px(FAR))
            MotionEvent.ACTION_CANCEL -> if (pulling) end(false)
        }
        return true
    }
    private fun begin() { animate().cancel(); (sign.parent as? android.view.ViewGroup)?.removeView(sign); (parent as android.view.ViewGroup).addView(sign, LayoutParams(U.ipx(600), U.ipx(HIGH)).apply { gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP }); follow() }
    /** The plate hangs above the page, in its parent: outside its own edge a page is cut off. */
    private fun follow() { sign.translationY = translationY - U.px(HIGH + 8) }
    private fun pull(d: Float) {
        translationY = far(d, U.px(MOST)); follow()
        sign.setText(if (translationY >= U.px(FAR)) R.string.pull_let_go else R.string.check_update)
    }
    private fun end(yes: Boolean) { pulling = false; animate().translationY(0f).setDuration(220).setUpdateListener { follow() }.withEndAction { (sign.parent as? android.view.ViewGroup)?.removeView(sign) }.start(); if (yes) go() }

    companion object {
        /** Mockup pixels: this far down it counts, and further than [MOST] it never goes. */
        const val FAR = 120; const val MOST = 220; const val HIGH = 92
        fun far(d: Float, most: Float) = if (d <= 0f) 0f else most * (1f - 1f / (1f + d / most))
    }
}
