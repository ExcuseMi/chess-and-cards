package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import io.github.excusemi.dungeonchess.fx.ui21.*
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor

/**
 * "Your position" (owner 2027-01-02): put up any position, then play on from it against one of the opponents, or try out moves for both sides.
 * While trying, the glass shows who is better; the best move only comes with "?". Stockfish judges, it is never the opponent.
 */
class PositionActivity : AppCompatActivity(), Look.Broad {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.fixedScale(base))
    override val broad get() = Look.low(this)
    private val hand = Handler(Looper.getMainLooper()); private val thinker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var root: FrameLayout; private lateinit var sheets: Sheets; private lateinit var board: BoardView
    private var gone = false; private var judge: Judge? = null; private var real: AidlBoard? = null
    private val up = PutUp(); private var black = false
    /** Trying out moves: every position from the first one on, the move that led to it, and which one is shown. Null: putting up. */
    private var tries: ArrayList<Pair<ChessPosition, ChessMove?>>? = null; private var at = 0
    /** Opened from Review: back goes there, and there is nothing to put up first. */
    private val given by lazy { intent.getStringExtra(FEN) }
    private val now get() = tries?.get(at)?.first
    private val parts = ArrayList<View>()

    private val swipe by lazy { BackSwipe(U.px(70), U.px(150)) { sheets.back() } }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = swipe.touch(e, { ::sheets.isInitialized && !(::board.isInitialized && swipe.on(board, it)) }) { super.dispatchTouchEvent(it) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Look.immersive(this); U.init(this); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { addView(Scene(this@PositionActivity, "bg_library", 0.4f), FrameLayout.LayoutParams(-1, -1)) }
        setContentView(root); sheets = Sheets(this) { if (tries != null && given == null) { tries = null; page() } else finish() }
        board = BoardView(this).apply { contentDescription = "position_board" }
        val s = if (broad) 700 else size
        if (broad) put(board, 118, 10, s, s) else put(board, 360 - s / 2, 126, s, s)
        black = b?.getBoolean("black") ?: intent.getBooleanExtra(BLACK, false)
        val kept = (b?.getString("up") ?: getPreferences(MODE_PRIVATE).getString("up", null))?.split(' ')
        if (kept != null && up.take(kept[0])) up.turn = if (kept.getOrNull(1) == "b") PieceColor.BLACK else PieceColor.WHITE
        val line = b?.getStringArrayList("line") ?: given?.let { arrayListOf(it) }
        if (line != null) runCatching { begin(ChessPosition.fromFen(line[0])); for (u in line.drop(1)) now!!.let { p -> val m = p.move(u)!!; tries!!.add(p.play(m) to m); at++ }; at = (b?.getInt("at") ?: at).coerceIn(0, tries!!.lastIndex) }
        page(); BackKey.add(root) { sheets.back() }
    }
    private val size by lazy { PhoneTable.page(this)?.let { (it - 850).coerceIn(300, 690) } ?: 690 }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); Look.refit(this) }
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) Look.immersive(this) }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("up", kept()); out.putBoolean("black", black)
        tries?.let { l -> out.putStringArrayList("line", ArrayList(listOf(l[0].first.fen) + l.drop(1).map { it.second!!.uci })); out.putInt("at", at) } }
    override fun onStop() { closeBoard(); if (given == null) getPreferences(MODE_PRIVATE).edit().putString("up", kept()).apply(); super.onStop() }
    override fun onDestroy() { gone = true; hand.removeCallbacksAndMessages(null); thinker.execute { judge?.close(); judge = null }; thinker.shutdown(); super.onDestroy() }
    private fun kept() = up.placement + if (up.turn == PieceColor.WHITE) " w" else " b"

    private fun put(v: View, x: Int, y: Int, w: Int, h: Int, into: FrameLayout = root) = into.addView(v, FrameLayout.LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    /** In the column under the board, or beside it on a low screen; [y] from its top. */
    private fun low(v: View, x: Int, y: Int, w: Int, h: Int) { put(v, if (broad) 816 + x else x, if (broad) 110 + y else 138 + size + y, w, h); parts += v }
    private fun key(word: Int, desc: String, size: Float = 36f, kind: Key.Kind = Key.Kind.SLATE, go: () -> Unit) = Key(this, kind, getString(word), labelSize = size).apply { plain = kind == Key.Kind.SLATE; contentDescription = desc; setOnClickListener { go() } }
    private fun words(size: Int, lines: Int, desc: String) = kitText(this, U.px(size), U.BONE, true).apply { gravity = Gravity.CENTER; maxLines = lines; contentDescription = desc
        setAutoSizeTextTypeUniformWithConfiguration(U.ipx(24), U.ipx(size), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }

    private fun page() {
        for (v in parts) root.removeView(v); parts.clear(); closeBoard()
        val head = Engraved(this, getString(if (tries == null) R.string.position_title else R.string.position_try).uppercase(), 56f, Painted.CREAM)
        if (broad) put(head, 836, 20, 680, 84) else put(head, 124, 26, 472, 80); parts += head
        if (tries == null) putUp() else trying()
    }

    // ---------- putting up ----------
    /** The piece that is put down with every tap; null: pieces are moved. */
    private var chosen: Char? = null; private var held: Int? = null
    private lateinit var said: android.widget.TextView; private val tiles = ArrayList<Tile>(); private var play: Key? = null; private var look: Key? = null
    private inner class Tile(val piece: Char) : View(this@PositionActivity) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        init { background = PanelDrawable(corner = 0.5f); contentDescription = "piece_$piece"; isClickable = true; setOnClickListener { chosen = piece.takeIf { chosen != it }; shown() } }
        override fun onDraw(c: Canvas) {
            // A light ground: the black pieces are lost on iron.
            val g = U.px(9); p.color = if (chosen == piece) 0xFFE3A65A.toInt() else 0xFF9A9CA2.toInt(); c.drawRoundRect(g, g, width - g, height - g, g, g, p)
            val s = height - 2 * g; PieceArt.onSquare(c, context, piece, width / 2f, height / 2f, s) }
    }
    private val fingers = object : BoardView.Fingers {
        override val held get() = this@PositionActivity.held?.let { it to up.board[it] }
        override fun down(sq: String): Boolean { if (chosen != null) return true
            val i = BoardFen.index(sq); if (this@PositionActivity.held == null) { if (up.board[i] == ' ') return false; lift(i) }; return true }
        private fun lift(i: Int) { this@PositionActivity.held = i; fresh = true; board.placement = up.board.copyOf().also { it[i] = ' ' }; board.invalidate() }
        private var fresh = false
        override fun up(sq: String?, dragged: Boolean) {
            chosen?.let { c -> if (sq != null) up.put(sq, if (up.board[BoardFen.index(sq)] == c) ' ' else c); shown(); return }
            val h = this@PositionActivity.held ?: return; val from = BoardFen.square(h); val was = fresh; fresh = false
            // Tapped: it stays in the hand until the next tap. Dragged off the board: it is gone.
            if (sq == from && !dragged && was) return
            this@PositionActivity.held = null; up.move(from, sq); shown()
        }
    }
    private fun putUp() {
        tiles.clear(); held = null
        for ((i, p) in "KQRBNPkqrbnp".withIndex()) low(Tile(p).also { tiles += it }, 20 + i % 6 * 115, i / 6 * 100, 105, 94)
        low(FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "turn_row"
            addView(words(31, 1, "turn_label").apply { text = getString(R.string.position_turn); gravity = Gravity.CENTER_VERTICAL }, FrameLayout.LayoutParams(U.ipx(210), -1).apply { leftMargin = U.ipx(24) })
            put(ChoiceRow(this@PositionActivity, listOf(getString(R.string.white), getString(R.string.black)), up.turn.ordinal, 30f, listOf("turn_white", "turn_black")) { i -> up.turn = PieceColor.entries[i]; shown() }, 244, 7, 424, 80, this) }, 20, 204, 680, 94)
        // The pieces of a real board, when there is one to play on.
        val take = AidlBoard.evo(this) || !AidlBoard.touch(this)
        low(key(R.string.position_empty, "position_empty", 32f) { up.empty(); shown() }, 20, 306, 332, 84)
        low(key(R.string.position_start, "position_start", 32f) { up.start(); page() }, 368, 306, 332, 84)
        if (take) low(key(R.string.position_take, "position_take", 32f) { takeOver() }, 20, 396, 680, 84)
        val y = if (take) 486 else 396
        said = words(30, if (broad) 5 else 2, "position_said"); if (broad) low(said, 716, 0, 372, 190) else low(said, 24, y, 672, 76)
        val y2 = y + 82
        look = key(R.string.position_analyse, "position_analyse", 42f) { up.position?.let { begin(it); page() } }.also { if (broad) low(it, 716, 204, 372, 94) else low(it, 20, y2, 254, 112) }
        play = key(R.string.play_on, "position_play", 38f, Key.Kind.GOLD) { up.position?.let(::playFrom) }.also { it.plain = true; if (broad) low(it, 716, 306, 372, 112) else low(it, 290, y2, 410, 112) }
        board.fingers = fingers; shown()
    }
    private fun shown() {
        board.show(up.placement, black); for (t in tiles) t.invalidate(); val w = up.wrong
        said.text = getString(when (w) { PutUp.Wrong.WHITE_KING -> R.string.position_no_white; PutUp.Wrong.BLACK_KING -> R.string.position_no_black; PutUp.Wrong.PAWN -> R.string.position_pawn
            PutUp.Wrong.CHECK -> if (up.turn == PieceColor.WHITE) R.string.position_check_black else R.string.position_check_white; PutUp.Wrong.OVER -> R.string.position_over
            null -> if (chosen != null) R.string.position_put else R.string.position_drag })
        for (k in listOf(play, look)) k?.off = w != null
    }
    private fun takeOver() {
        closeBoard(); said.text = getString(R.string.position_reading)
        real = AidlBoard.real(this) { }.also { r -> r.setPlacementListener { p, _ -> runOnUiThread { if (real === r && !gone) { closeBoard(); if (up.take(p)) { chosen = null; held = null }; shown() } } }; r.open() }
        hand.postDelayed(late, WAIT)
    }
    private val late = Runnable { if (real != null) { closeBoard(); said.text = getString(R.string.position_no_board) } }
    private fun closeBoard() { hand.removeCallbacks(late); real?.let { it.setPlacementListener(null); it.close() }; real = null }

    /** Who plays there is chosen on the page that "Play on from here" has too. */
    private fun playFrom(p: ChessPosition) { if (p.legalMoves.isEmpty()) return; SetupActivity.playOn(this, PlayOn.own(p.fen, p.sideToMove, NewGame.load(this), rules())) }

    // ---------- trying out moves ----------
    private var finger: TryHand? = null; private lateinit var glass: Gauge; private lateinit var best: android.widget.TextView; private var ask: Key? = null; private var back: Key? = null; private var next: Key? = null; private var on: Key? = null
    private var seen: Pair<String, Judge.Look>? = null
    private fun begin(p: ChessPosition) { tries = arrayListOf(p to null); at = 0; seen = null }
    private fun trying() {
        val box = FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "try_said" }; low(box, 20, 0, 680, 312)
        glass = Gauge(this, true).apply { showNumber = false; contentDescription = "try_glass" }; put(glass, 14, 10, 92, 292, box)
        said = words(40, 2, "try_line"); put(said, 120, 24, 530, 110, box); best = words(32, 2, "try_best"); put(best, 120, 140, 530, 84, box)
        ask = Key(this, Key.Kind.SLATE, getString(R.string.position_best), labelSize = 32f).apply { plain = true; contentDescription = "try_ask"; setOnClickListener { tell() } }; put(ask!!, 200, 228, 370, 70, box)
        fun step(icon: String, desc: String, by: Int) = Key(this, Key.Kind.SLATE, icon = icon, iconSize = 70f).apply { contentDescription = desc; setOnClickListener { at = (at + by).coerceIn(0, tries!!.lastIndex); stand() } }
        back = step("step_back", "try_back", -1).also { low(it, 20, 322, 216, 104) }
        low(Key(this, Key.Kind.SLATE, icon = "swap", iconSize = 56f).apply { contentDescription = "try_turn"; setOnClickListener { black = !black; stand(false) } }, 252, 322, 216, 104)
        next = step("step_next", "try_next", 1).also { low(it, 484, 322, 216, 104) }
        on = key(R.string.play_on, "try_play", 46f, Key.Kind.GOLD) { now?.let(::playFrom) }.also { low(it, 20, 438, 680, 120) }
        stand(false)
    }
    private val touch = object : BoardView.Fingers {
        override fun down(sq: String): Boolean { val h = finger ?: return false; val on = h.down(sq); board.placement = h.board; board.invalidate(); return on }
        override fun up(sq: String?, dragged: Boolean) { val h = finger ?: return; val m = h.up(sq, dragged); board.placement = h.board; board.invalidate()
            if (m != null) { val l = tries!!; val p = now!!; while (l.size > at + 1) l.removeAt(l.lastIndex); l += p.play(m) to m; at++; stand(!dragged) } }
        override val held get() = finger?.let { h -> h.held?.let { it to h.piece } }
    }
    private fun stand(slide: Boolean = true) {
        val (p, m) = tries!![at]; finger = TryHand(p); board.fingers = touch
        board.show(p.fen, black, listOfNotNull(m?.let { Triple(it.from, it.to, Status.LAST_MOVE.color) })); if (slide && m != null) board.slide(listOf(m.from to m.to))
        back?.off = at == 0; next?.off = at == tries!!.lastIndex; on?.off = p.legalMoves.isEmpty() || p.isInsufficientMaterial; best.text = getString(if (p.sideToMove == PieceColor.WHITE) R.string.try_white else R.string.try_black)
        val over = if (p.isCheckmate) R.string.try_mate else if (p.isStalemate || p.isInsufficientMaterial) R.string.try_draw else null
        ask?.visibility = if (over == null) View.VISIBLE else View.INVISIBLE
        if (over != null) { said.text = getString(over); best.text = ""; glass.setScore(if (!p.isCheckmate) .5f else if (p.sideToMove == PieceColor.WHITE) 0f else 1f); return }
        seen?.takeIf { it.first == p.fen }?.let { tellScore(p, it.second); return }
        said.text = getString(R.string.try_wait)
        thinker.execute {
            // Only the last one that was asked for.
            if (gone || now?.fen != p.fen) return@execute
            val look = runCatching { (judge ?: Stockfish.open(applicationContext)?.also { judge = it })?.look(p, Replay.LONG) }.getOrNull()
            hand.post { if (!gone && tries != null && now?.fen == p.fen) { if (look == null) said.text = getString(R.string.try_none) else { seen = p.fen to look; tellScore(p, look) } } }
        }
    }
    private fun tellScore(p: ChessPosition, l: Judge.Look) { val w = whiteScore(p, l); glass.setScore(w); said.text = getString(STANDING.getValue(standing(w))) }
    private fun tell() { val p = now ?: return; val m = seen?.takeIf { it.first == p.fen }?.second?.line?.firstOrNull() ?: return
        board.show(p.fen, black, listOf(Triple(m.from, m.to, Meaning.GOOD.led))); best.text = getString(R.string.try_best_is, (m.from + " \u2192 " + m.to).uppercase()); ask?.visibility = View.INVISIBLE }

    companion object {
        private const val FEN = "fen"; private const val BLACK = "black"; private const val WAIT = 8000L
        private val STANDING = mapOf(-2 to R.string.try_black_wins, -1 to R.string.try_black_better, 0 to R.string.try_even, 1 to R.string.try_white_better, 2 to R.string.try_white_wins)
        internal fun whiteScore(p: ChessPosition, l: Judge.Look) = if (p.sideToMove == PieceColor.WHITE) l.score else 1 - l.score
        /** From -2, Black is winning, to 2, White is winning. */
        internal fun standing(white: Float) = when { white >= .9f -> 2; white >= .6f -> 1; white > .4f -> 0; white > .1f -> -1; else -> -2 }
        fun open(c: Context) = c.startActivity(Intent(c, PositionActivity::class.java))
        /** Trying out moves from [fen], seen from the side of [black]. */
        fun from(c: Context, fen: String, black: Boolean) = c.startActivity(Intent(c, PositionActivity::class.java).putExtra(FEN, fen).putExtra(BLACK, black))
    }
}
