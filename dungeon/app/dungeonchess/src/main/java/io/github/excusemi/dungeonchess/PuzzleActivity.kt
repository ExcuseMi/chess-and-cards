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
import io.github.excusemi.dungeonchess.fx.ui21.Scene
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.PieceColor

/**
 * One puzzle after another, on the drawn board (owner 2027-01-02; nothing to set up). What kind it is comes after the answer, unless one kind is practised.
 * Wrong once is missed, but one may go on trying.
 */
class PuzzleActivity : AppCompatActivity(), Look.Broad {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.fixedScale(base))
    override val broad get() = Look.low(this)
    private val hand = Handler(Looper.getMainLooper()); private val thinker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var root: FrameLayout; private lateinit var sheets: Sheets; private lateinit var board: BoardView
    private lateinit var title: Words; private lateinit var line: android.widget.TextView; private lateinit var more: android.widget.TextView; private lateinit var left: Key; private lateinit var right: Key; private lateinit var ask: Key; private lateinit var askArea: View
    private lateinit var who: String; private lateinit var state: PuzzleState; private var kind: Kind? = null
    private var run: PuzzleRun? = null; private var finger: TryHand? = null; private var idea: Idea? = null; private var counted = false; private var gone = false
    private val black get() = run?.me == PieceColor.BLACK
    private val swipe by lazy { BackSwipe(U.px(70), U.px(150)) { sheets.back() } }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = swipe.touch(e, { ::sheets.isInitialized && !(::board.isInitialized && swipe.on(board, it)) }) { super.dispatchTouchEvent(it) }

    private class Words(c: Context) : View(c) { var text = ""; var ink = U.BONE; override fun onDraw(c: Canvas) = U.display(c, context, text, width / 2f, height / 2f, U.fit(context, text, U.px(50), width.toFloat()), ink) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Look.immersive(this); U.init(this); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { addView(Scene(this@PuzzleActivity, "bg_library", 0.4f), FrameLayout.LayoutParams(-1, -1)) }
        setContentView(root); sheets = Sheets(this) { finish() }
        who = intent.getStringExtra(WHO).orEmpty(); kind = intent.getStringExtra(KIND)?.let { k -> Kind.entries.firstOrNull { it.name == k } }; state = PuzzleState.load(this, who)
        val head = Engraved(this, (kind?.let { str("kind_" + it.key) } ?: getString(R.string.puzzle)).uppercase(), 56f, Painted.CREAM)
        board = BoardView(this).apply { contentDescription = "puzzle_board" }
        val said = FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "puzzle_said" }
        fun words(size: Int, lines: Int, ink: Int, desc: String) = kitText(this, U.px(size), ink, true).apply { gravity = Gravity.CENTER; maxLines = lines; contentDescription = desc; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(24), U.ipx(size), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
        title = Words(this).apply { contentDescription = "puzzle_title" }; line = words(33, 3, U.BONE, "puzzle_line"); more = words(30, 1, U.LIT, "puzzle_more")
        put(title, 112, 18, 456, 62, said); put(line, 30, 84, 620, 122, said); put(more, 30, 210, 620, 46, said)
        // A finger needs more room than the sign.
        ask = Key(this, Key.Kind.SLATE, "?", labelSize = 34f).apply { plain = true; contentDescription = "puzzle_hint"; setOnClickListener { hint() } }; askArea = View(this).apply { setOnClickListener { hint() } }
        put(askArea, 560, 0, 120, 92, said); put(ask, 594, 13, 64, 50, said); asking(false)
        fun key(desc: String) = Key(this, Key.Kind.SLATE, labelSize = 36f).apply { plain = true; contentDescription = desc }
        left = key("puzzle_left"); right = key("puzzle_right")
        if (broad) { put(board, 118, 10, 700, 700); put(head, 836, 20, 680, 84); put(said, 836, 130, 680, 274); put(left, 836, 424, 332, 110); put(right, 1184, 424, 332, 110) }
        else { val low = PhoneTable.page(this); val size = if (low == null) 690 else (low - 560).coerceIn(300, 690)
            put(head, 136, 26, 520, 80); put(board, 350 - size / 2, 126, size, size); put(said, 20, 138 + size, 680, 274); put(left, 20, 426 + size, 332, 108); put(right, 368, 426 + size, 332, 108) }
        BackKey.add(root) { sheets.back() }
        (b?.getString("id") ?: intent.getStringExtra(ID))?.let { id -> load(id, if (b?.getString("id") != null) b.getInt("band") else intent.getIntExtra(BAND, 0)) } ?: load()
    }
    private fun put(v: View, x: Int, y: Int, w: Int, h: Int, into: FrameLayout = root) = into.addView(v, FrameLayout.LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); Look.refit(this) }
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) Look.immersive(this) }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); run?.takeIf { !counted }?.puzzle?.let { out.putString("id", it.id); out.putInt("band", PuzzleState.band(it.level)) } }
    override fun onDestroy() { gone = true; hand.removeCallbacksAndMessages(null); thinker.shutdown(); super.onDestroy() }

    /** [id]: the one that was there before the screen was made again. */
    private fun load(id: String? = null, band: Int = 0) {
        val now = run?.puzzle?.id; hand.removeCallbacksAndMessages(null); rest()
        thinker.execute {
            val book = { n: Int -> PuzzleState.book(applicationContext, n) }; var r: PuzzleRun? = null
            for (i in 1..5) { val p = id?.let { x -> book(band).firstOrNull { it.id == x } } ?: state.next(book, kind, kotlin.random.Random.Default, now) ?: break; r = runCatching { PuzzleRun(p) }.getOrNull(); if (r != null) break }
            hand.post { if (!gone && r != null) begin(r) }
        }
    }
    private fun begin(r: PuzzleRun) {
        run = r; idea = null; counted = false; board.show(r.start.fen, black); say(getString(R.string.puzzle_find), U.BONE, getString(if (black) R.string.puzzle_black else R.string.puzzle_white), "")
        keys(R.string.ask_show to ::reveal, R.string.puzzle_other to ::other)
        hand.postDelayed({ stand(r.opening, r.start.play(r.opening).fen, Status.LAST_MOVE.color); ready() }, LOOK)
    }
    /** The move that was just made, on the board. */
    private fun stand(m: ChessMove, fen: String, color: Int, slide: Boolean = true) { board.show(fen, black, listOf(Triple(m.from, m.to, color))); if (slide) board.slide(listOf(m.from to m.to)) }
    private fun asking(on: Boolean) { for (v in listOf(ask, askArea)) v.visibility = if (on) View.VISIBLE else View.GONE }
    /** What to look at; the second time the piece that has to move too. */
    private fun hint() { val r = run ?: return; val said = r.hint(); line.text = str(said); val m = r.best ?: return; if (r.hints < 2) return
        finger = TryHand(r.now); board.show(r.now.fen, black, emptyList(), listOf(Mark(null, m.from, Meaning.GOOD.led))); asking(false) }
    private fun ready() { val r = run ?: return; asking(true); finger = TryHand(r.now); board.fingers = touch }
    private fun rest() { asking(false); finger = null; board.fingers = null }
    private val touch = object : BoardView.Fingers {
        override fun down(sq: String): Boolean { val h = finger ?: return false; val on = h.down(sq); board.placement = h.board; board.invalidate(); return on }
        override fun up(sq: String?, dragged: Boolean) { val h = finger ?: return; val m = h.up(sq, dragged); board.placement = h.board; board.invalidate(); if (m != null) tried(m, dragged) }
        override val held get() = finger?.let { h -> h.held?.let { it to h.piece } }
    }
    private fun tried(m: ChessMove, dragged: Boolean) {
        val r = run ?: return; rest()
        if (!r.right(m)) {
            r.missed = true; stand(m, r.now.play(m).fen, Meaning.DANGER.led, !dragged); say(getString(R.string.ask_no), ROSE, getString(R.string.puzzle_wrong), "")
            keys(R.string.ask_show to ::reveal, R.string.ask_again to ::again); return
        }
        val fen = r.now.play(m).fen; stand(m, fen, Meaning.GOOD.led, !dragged); go(r, m)
        if (r.best != null) say(getString(R.string.puzzle_good), GREEN, getString(R.string.puzzle_on), "")
    }
    /** After a right move: the answer, or the end. */
    private fun go(r: PuzzleRun, m: ChessMove, then: () -> Unit = ::ready) { val reply = r.play(m)
        if (reply == null) { hand.postDelayed({ ended(r) }, END); return }
        hand.postDelayed({ stand(reply, r.now.fen, Status.LAST_MOVE.color); then() }, ANSWER) }
    private fun again() { val r = run ?: return; val last = r.played.lastOrNull(); hand.removeCallbacksAndMessages(null)
        board.show(r.now.fen, black, if (last == null) listOf(Triple(r.opening.from, r.opening.to, Status.LAST_MOVE.color)) else emptyList()); say(getString(R.string.puzzle_find), U.BONE, getString(if (black) R.string.puzzle_black else R.string.puzzle_white), "")
        keys(R.string.ask_show to ::reveal, R.string.puzzle_other to ::other); ready() }
    /** Another one. Skipping without a try costs nothing; after a wrong move it is missed. */
    private fun other() { run?.let { if (it.missed) count(it) }; load() }
    /** The rest of it is played for him. */
    private fun reveal() { val r = run ?: return; r.missed = true; rest(); hand.removeCallbacksAndMessages(null); keys(null, null); say(getString(R.string.puzzle_look), U.BONE, "", ""); board.show(r.now.fen, black); hand.postDelayed(::shown, LOOK) }
    private fun shown() { val r = run ?: return; val m = r.best ?: return; stand(m, r.now.play(m).fen, Meaning.GOOD.led); go(r, m) { hand.postDelayed(::shown, ANSWER) } }

    private fun count(r: PuzzleRun): Int { if (counted) return 0; counted = true; return state.ended(r.puzzle, !r.missed, kind, r.hinted, System.currentTimeMillis()).also { PuzzleState.save(this, who, state) } }
    private fun ended(r: PuzzleRun) {
        val fresh = kind == null && !state.back(r.puzzle) && (r.missed || !r.hinted); val by = count(r); val k = kind ?: r.puzzle.kind
        say(getString(if (r.missed) R.string.puzzle_was else R.string.puzzle_great), if (r.missed) U.BONE else GREEN, str("kind_says_" + (k?.key ?: "none")),
            if (fresh) getString(R.string.puzzle_level_now, state.level, (if (by < 0) "\u2212" else "+") + kotlin.math.abs(by)) else if (r.missed) getString(R.string.puzzle_back) else if (kind == null && r.hinted) getString(R.string.puzzle_hinted) else "")
        keys(null, R.string.puzzle_next to { load() }); right.kind = Key.Kind.GOLD; right.invalidate()
        thinker.execute { val i = r.idea(); if (i != null) hand.post { if (!gone && run === r) { idea = i; keys(R.string.puzzle_see to ::see, R.string.puzzle_next to { load() }); right.kind = Key.Kind.GOLD } } }
    }
    /** The fork or the pin itself, in its own position, in the colours of the sentence. */
    private fun see() { val i = idea ?: return
        board.show(i.fen, black, i.on.take(if (i.name == "fork") 2 else 1).mapIndexed { k, sq -> Triple(i.from, sq, if (k == 0) Meaning.A.led else Meaning.B.led) }, i.on.drop(1).map { Mark(null, it, Meaning.B.led) } + Mark(null, i.from, Status.LAST_MOVE.color))
        title.text = str("learn_title_" + i.name).uppercase(); title.ink = U.BONE; title.invalidate(); line.text = Dots.icons(str(i.text)) }

    private fun say(head: String, ink: Int, said: String, under: String) { title.text = head.uppercase(); title.ink = ink; title.invalidate(); line.text = said; more.text = under }
    private fun keys(a: Pair<Int, () -> Unit>?, b: Pair<Int, () -> Unit>?) { for ((k, p) in listOf(left to a, right to b)) { k.kind = Key.Kind.SLATE; k.visibility = if (p == null) View.INVISIBLE else View.VISIBLE; if (p == null) continue; k.label = getString(p.first); k.setOnClickListener { p.second() }; k.invalidate() } }

    companion object {
        private const val WHO = "who"; private const val KIND = "kind"; private const val ID = "id"; private const val BAND = "band"; private const val LOOK = 700L; private const val ANSWER = 900L; private const val END = 700L
        private val GREEN = 0xFFA9D8B0.toInt(); private val ROSE = 0xFFF0A898.toInt()
        fun open(c: Context, who: String, kind: Kind?) = c.startActivity(Intent(c, PuzzleActivity::class.java).putExtra(WHO, who).putExtra(KIND, kind?.name))
        /** One from his history, once more. */
        fun again(c: Context, who: String, p: PuzzleState.Past) = c.startActivity(Intent(c, PuzzleActivity::class.java).putExtra(WHO, who).putExtra(ID, p.id).putExtra(BAND, PuzzleState.band(p.of)))
    }
}

/** A kind of puzzle: a corner of a board that shows it, and its name. */
@SuppressLint("ViewConstructor")
class KindTile(c: Context, kind: Kind, /** Under the name. */ under: String? = null) : FrameLayout(c) {
    init {
        background = PanelDrawable(); isClickable = true; contentDescription = "kind_" + kind.key; val cell = 43
        val small = FrameLayout(c).apply { clipChildren = true }; val b = BoardView(c).apply { show(kind.fen, false, kind.arrows.map { Triple(it.take(2), it.drop(2), Meaning.GOOD.led) }, listOfNotNull(kind.red?.let { Mark(null, it, Meaning.DANGER.led) })); edge = false; isEnabled = false }
        small.addView(b, LayoutParams(U.ipx(8 * cell), U.ipx(8 * cell)).apply { leftMargin = -U.ipx(kind.left * cell); topMargin = -U.ipx(kind.top * cell) })
        addView(small, LayoutParams(U.ipx(4 * cell), U.ipx(4 * cell)).apply { leftMargin = U.ipx(22); topMargin = U.ipx(24) })
        addView(kitText(c, U.px(31), U.BONE, true).apply { text = c.str("kind_" + kind.key); gravity = Gravity.CENTER; maxLines = 2; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(24), U.ipx(31), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }, LayoutParams(U.ipx(196), U.ipx(if (under == null) 74 else 66)).apply { leftMargin = U.ipx(10); topMargin = U.ipx(204) })
        if (under != null) addView(kitText(c, U.px(38), U.LIT, true).apply { text = under; gravity = Gravity.CENTER; maxLines = 1 }, LayoutParams(U.ipx(196), U.ipx(50)).apply { leftMargin = U.ipx(10); topMargin = U.ipx(268) })
        // The small board is a picture, not something to tap.
        addView(View(c).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setOnClickListener { this@KindTile.performClick() } }, LayoutParams(-1, -1))
    }
}

/** How his puzzle level went: the hill under the line as in Review, and the player himself at its end. */
@SuppressLint("ViewConstructor")
class PuzzleLine(c: Context, private val l: List<Int>, private val face: android.graphics.Bitmap) : View(c) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val t = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(c, true); color = U.DIM; textAlign = android.graphics.Paint.Align.RIGHT }
    init { background = PanelDrawable(); contentDescription = "puzzle_course" }
    override fun onDraw(c: Canvas) {
        val x0 = U.px(104); val x1 = width - U.px(84); val y0 = U.px(44); val y1 = height - U.px(44); val low = l.min() / 50 * 50; val high = maxOf(low + 100, (l.max() + 49) / 50 * 50)
        fun x(i: Int) = x0 + (x1 - x0) * i / maxOf(1, l.size - 1)
        fun y(v: Int) = y1 - (y1 - y0) * (v - low) / (high - low)
        t.textSize = U.px(26); for (v in listOf(low, (low + high) / 2, high)) { p.color = 0x40C8B48C; p.strokeWidth = U.px(2); c.drawLine(x0, y(v), x1, y(v), p); c.drawText("$v", x0 - U.px(14), y(v) + U.px(9), t) }
        val path = android.graphics.Path().apply { l.forEachIndexed { i, v -> if (i == 0) moveTo(x(0), y(v)) else lineTo(x(i), y(v)) } }
        val hill = android.graphics.Path(path).apply { lineTo(x(l.size - 1), y1); lineTo(x0, y1); close() }
        p.shader = android.graphics.LinearGradient(0f, y0, 0f, y1, 0x80D9974A.toInt(), 0x10D9974A, android.graphics.Shader.TileMode.CLAMP); c.drawPath(hill, p); p.shader = null
        p.style = android.graphics.Paint.Style.STROKE; p.strokeJoin = android.graphics.Paint.Join.ROUND; p.strokeCap = android.graphics.Paint.Cap.ROUND
        for ((w, ink) in listOf(11f to 0xC0100A06.toInt(), 6f to 0xFFD9974A.toInt())) { p.strokeWidth = U.px(w); p.color = ink; c.drawPath(path, p) }
        p.style = android.graphics.Paint.Style.FILL; p.color = -1; val r = U.px(34); val ex = x(l.size - 1); val ey = y(l.last()); c.drawBitmap(face, null, android.graphics.RectF(ex - r, ey - r, ex + r, ey + r), p)
    }
}
