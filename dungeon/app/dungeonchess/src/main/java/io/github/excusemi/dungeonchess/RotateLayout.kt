package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Turns its content by 0, 90, 180 or 270 degrees, with layout and touch (Two-sided screen: each player's half
 * faces that player). At 90/270 the child gets the swapped width and height.
 */
class RotateLayout(context: Context, var angle: Int = 0) : FrameLayout(context) {
    private val swapped get() = angle % 180 != 0
    private val toChild = Matrix()

    override fun onMeasure(w: Int, h: Int) {
        if (!swapped) { super.onMeasure(w, h); return }
        val child = getChildAt(0) ?: return super.onMeasure(w, h)
        val ws = MeasureSpec.getSize(w); val hs = MeasureSpec.getSize(h)
        child.measure(MeasureSpec.makeMeasureSpec(hs, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ws, MeasureSpec.EXACTLY))
        setMeasuredDimension(ws, hs)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = getChildAt(0) ?: return
        val w = r - l; val h = b - t
        if (swapped) child.layout(0, 0, h, w) else child.layout(0, 0, w, h)
    }

    /** Child coordinates to this layout's coordinates. */
    fun contentMatrix(): Matrix = matrix()

    private fun matrix(): Matrix {
        val m = Matrix()
        val w = width.toFloat(); val h = height.toFloat()
        when ((angle % 360 + 360) % 360) {
            90 -> { m.postRotate(90f); m.postTranslate(w, 0f) }
            180 -> { m.postRotate(180f); m.postTranslate(w, h) }
            270 -> { m.postRotate(270f); m.postTranslate(0f, h) }
        }
        return m
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.concat(matrix())
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (angle % 360 == 0) return super.dispatchTouchEvent(e)
        matrix().invert(toChild)
        val c = MotionEvent.obtain(e)
        c.transform(toChild)
        val r = super.dispatchTouchEvent(c)
        c.recycle()
        return r
    }
}
