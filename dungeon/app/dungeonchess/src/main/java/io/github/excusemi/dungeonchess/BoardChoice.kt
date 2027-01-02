package io.github.excusemi.dungeonchess

import android.app.Activity
import android.content.Context
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.Key

/** A phone: play on a real board or on the screen (owner, 12-29). Asked in one place, from the home page, from a game and from its menu. */
object BoardChoice {
    /** What is played on now, in a few words; [up]: the board is there, null: still looking. */
    fun line(c: Context, up: Boolean?, touch: Boolean = AidlBoard.touch(c)): String = if (touch) c.getString(R.string.board_screen_now) else if (up == true) c.getString(R.string.board_is_connected, AidlBoard.name(c))
        else c.getString(if (up == null) R.string.board_looking else R.string.board_none)

    /** [go]: what was chosen, the screen or the board, also when it was that already; a board only when it answers ([BoardCheck], which borrows the connection: [back]). */
    fun ask(sheets: Sheets, host: FrameLayout, c: Activity, up: Boolean?, /** Turned to who asked. */ angle: Int = 0, /** On the screen now. */ touch: Boolean = AidlBoard.touch(c), back: () -> Unit, go: (touch: Boolean) -> Unit) {
        // The very first time nothing was chosen: then nobody is looking for a board either.
        sheets.dialog(host, c.getString(R.string.board_where), if (First.waits(c)) c.getString(R.string.board_where_first) else line(c, up, touch), listOf(
            Sheets.Choice(c.getString(R.string.board_real), "play_board", if (touch) Key.Kind.SLATE else Key.Kind.GOLD) { BoardCheck(c, sheets, host, angle, touch, back, go) },
            Sheets.Choice(c.getString(R.string.board_screen), "play_screen", if (touch) Key.Kind.GOLD else Key.Kind.SLATE) { go(true) }), angle = angle)
    }
}
