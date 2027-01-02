package io.github.excusemi.dungeonchess

import android.content.Context
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** The one back key: a slate key with an arrow in the top left corner of every screen, sheet and dialog. */
object BackKey {
    const val X = 14; const val Y = 14; const val W = 96; const val H = 104
    fun make(c: Context, go: () -> Unit) = Key(c, Key.Kind.SLATE, icon = "back", iconSize = 60f).apply { contentDescription = "back"; setOnClickListener { go() } }
    fun add(host: FrameLayout, go: () -> Unit): View = make(host.context, go).also {
        host.addView(it, FrameLayout.LayoutParams(U.ipx(W), U.ipx(H)).apply { leftMargin = U.ipx(X); topMargin = U.ipx(Y) })
    }
}

/**
 * What lies over a screen, the newest on top. The back key and Android's own back do the same: the top one goes back one
 * step; with nothing open, [below] says what the screen itself does.
 */
class Sheets(private val a: AppCompatActivity, /** Android's own back with nothing open; null: as the back key. */ private val swiped: (() -> Unit)? = null, private val below: () -> Unit) {
    private class Open(val view: View, val back: () -> Unit)
    private val stack = ArrayList<Open>()

    init {
        a.onBackPressedDispatcher.addCallback(a, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (swiped != null && !any) swiped.invoke() else back() } })
    }

    val any get() = stack.any { it.view.parent != null }

    /** The one way back. A sheet that went away by itself (removed from the screen) no longer counts. */
    fun back() {
        stack.removeAll { it.view.parent == null }
        val top = stack.lastOrNull()
        Log.i("DungeonQA", "back ${if (top == null) "screen" else "sheet"} open=${stack.size}")
        if (top != null) top.back() else below()
    }

    /** [view] is on the screen now; [back] closes it, or goes one step up inside it. */
    val open get() = stack.isNotEmpty()
    fun opened(view: View, back: () -> Unit) { stack += Open(view, back) }

    fun close(view: View) { stack.removeAll { it.view === view }; (view.parent as? ViewGroup)?.removeView(view) }

    class Choice(val label: String, val desc: String, val kind: Key.Kind = Key.Kind.SLATE, val go: () -> Unit)

    /**
     * A dialog in the look of the table: a title, a line or [body], keys under each other, and back at the top left.
     * Every key closes it first. [angle]: turned to who asked. [onClose] also runs when it is closed without a choice.
     */
    fun dialog(host: FrameLayout, title: String?, line: String?, keys: List<Choice>, angle: Int = 0, body: View? = null, bodyHeight: Int = 0, high: Boolean = false, onClose: () -> Unit = {}): View {
        val low = Look.low(a)
        val dim = FrameLayout(a).apply { setBackgroundColor(0xD006040C.toInt()); isClickable = true }
        val root: View = if (angle != 0) RotateLayout(a, angle).apply { addView(dim, FrameLayout.LayoutParams(-1, -1)) } else dim
        fun shut() { close(root); onClose() }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; contentDescription = "dialog"
            background = PanelDrawable(io.github.excusemi.dungeonchess.fx.ui21.Painted.Face.PANEL); setPadding(U.ipx(46), U.ipx(44), U.ipx(46), U.ipx(50))
        }
        if (title != null) col.addView(Engraved(a, title.uppercase(), 50f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), LinearLayout.LayoutParams(-1, U.ipx(76)))
        if (line != null) col.addView(kitText(a, U.px(36), U.BONE, true).apply { text = line; gravity = Gravity.CENTER; setPadding(0, U.ipx(14), 0, U.ipx(10)) }, LinearLayout.LayoutParams(-1, -2))
        if (body != null) col.addView(body, LinearLayout.LayoutParams(-1, if (bodyHeight > 0) U.ipx(if (low && body is android.widget.ScrollView) minOf(bodyHeight, 400) else bodyHeight) else -2).apply { topMargin = U.ipx(12) })
        for (k in keys) col.addView(Key(a, k.kind, k.label, labelSize = 44f).apply { contentDescription = k.desc; setOnClickListener { shut(); k.go() } },
            LinearLayout.LayoutParams(-1, U.ipx(108)).apply { topMargin = U.ipx(18) })
        // Clear of the back key; higher when the keyboard comes.
        // Higher than a low screen: it scrolls.
        dim.addView(if (low) android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(col) } else col, FrameLayout.LayoutParams(U.ipx(680), -2, if (high) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER).apply { topMargin = U.ipx(if (high && !low) 150 else 0) })
        dim.setOnClickListener { shut() }
        BackKey.add(dim) { back() }
        host.addView(root, FrameLayout.LayoutParams(-1, -1))
        opened(root) { shut() }
        return root
    }
}
