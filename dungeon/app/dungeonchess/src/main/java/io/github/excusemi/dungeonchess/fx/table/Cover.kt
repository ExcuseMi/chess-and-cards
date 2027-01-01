package io.github.excusemi.dungeonchess.fx.table

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.U

/** On a low screen: a page made for one half of two players, as a column in the middle; the rest of the table is dark, and a tap there is [back]. It goes when the page goes. */
object Cover {
    fun over(stage: ViewGroup, v: View, back: () -> Unit) {
        val dark = FrameLayout(stage.context).apply { setBackgroundColor(0xD0060408.toInt()); isClickable = true; setOnClickListener { back() }; addView(v, FrameLayout.LayoutParams(U.ipx(720), -1, Gravity.CENTER_HORIZONTAL)) }
        // Its back key stands where the back key always is.
        fun key(x: View): View? = if (x.contentDescription == "back") x else (x as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { key(g.getChildAt(it)) } }
        key(v)?.let { own -> own.alpha = 0f; val k = io.github.excusemi.dungeonchess.BackKey.add(dark) { own.performClick() }
            // A page that cannot be left hides its own.
            k.viewTreeObserver.addOnPreDrawListener { if (k.visibility != own.visibility) k.visibility = own.visibility; true } }
        dark.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(p: View?, c: View?) {}
            override fun onChildViewRemoved(p: View?, c: View?) { stage.post { if (v.parent !== dark) stage.removeView(dark) } }
        })
        stage.addView(dark, FrameLayout.LayoutParams(-1, -1))
    }
}
