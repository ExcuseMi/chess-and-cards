package io.github.excusemi.dungeonchess

import android.content.Context
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** The [SetupGuide]'s step on the screen: the white and the black piece large, what to do, and how many are left. [wide]: one line high, for the dialog's title. */
class SetPiecesView(context: Context, private val piece: Int, text: Int, private val wide: Boolean = false) : LinearLayout(context) {
    private val white = ImageView(context); private val black = ImageView(context)
    private val line: TextView = kitText(context, U.px(text), U.LIT, true).apply { gravity = if (wide) Gravity.CENTER_VERTICAL else Gravity.CENTER }
    private val left = Engraved(context, "", if (wide) 40f else piece * 0.5f)
    private var shown: String? = null

    init {
        orientation = if (wide) HORIZONTAL else VERTICAL; gravity = Gravity.CENTER; contentDescription = "set_pieces_view"
        val pair = LinearLayout(context).apply { gravity = Gravity.CENTER; addView(white, LayoutParams(U.ipx(piece), U.ipx(piece))); addView(black, LayoutParams(U.ipx(piece), U.ipx(piece))) }
        addView(pair, LayoutParams(-2, -2))
        if (wide) { addView(line, LayoutParams(0, -1, 1f).apply { leftMargin = U.ipx(12) }); addView(left, LayoutParams(U.ipx(130), -1)) }
        else { addView(line, LayoutParams(-1, -2).apply { topMargin = U.ipx(10) }); addView(left, LayoutParams(-1, U.ipx(piece * 3 / 4))) }
    }

    /** [lit]: the board shows its lights. */
    fun show(s: SetupGuide.Step, lit: Boolean = true) {
        val say = s.line(lit); val key = say + s.kind + s.left + s.done
        if (key == shown) return
        shown = key
        for (v in listOf(white, black)) {
            v.visibility = if (s.kind == null) GONE else VISIBLE
            s.kind?.let { k -> v.setImageDrawable(PieceArt.drawable(context, if (v === white) k.uppercaseChar() else k)) }
        }
        line.text = Dots.show(context.str("msg_$say"))
        left.text = if (s.left == 0) "" else context.getString(R.string.setup_left, s.left).uppercase(); left.invalidate()
    }
}
