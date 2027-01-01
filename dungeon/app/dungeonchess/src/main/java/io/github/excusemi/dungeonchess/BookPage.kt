package io.github.excusemi.dungeonchess

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.fx.ui21.ChoiceRow
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.MoveLine
import io.github.excusemi.dungeonchess.fx.ui21.MoveLineView
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.PieceColor

/** One opening of the book page: the ten have an [id] with an explanation, the others only their name and moves. */
data class BookEntry(val id: String?, val name: String, val english: String, val moves: List<String>, val kinds: Set<String> = emptySet()) {
    /** Whose opening it is: of the ten the book knows it, of another the side that makes the last move of its name. */
    val side get() = id?.let { Book.book?.side(it) } ?: if (moves.size % 2 == 1) PieceColor.WHITE else PieceColor.BLACK
    /** As it is kept when it is chosen: the id, or the name with its moves. */
    val want get() = id ?: "line:$english|${moves.joinToString(" ")}"
    companion object {
        fun line(want: String): List<String>? = if (want.startsWith("line:")) want.substringAfter('|').split(' ') else null
        /** What a chosen opening is called for the player. */
        fun nameOf(want: String, word: (String) -> String, own: (String) -> String) = if (want.startsWith("line:")) named(want.drop(5).substringBefore('|'), word) else own(want)
        private fun named(english: String, word: (String) -> String): String { val f = Opening("", english).family; return word(f) + english.removePrefix(f) }
        private fun e(id: String, name: String, moves: String, vararg kinds: String) = BookEntry(id, "", name, moves.split(' '), kinds.toSet())
        /** The ten of [Book]: a name of the list, the moves that make it, and what kind it is. */
        val TEN = listOf(e("italian", "Italian Game", "e2e4 e7e5 g1f3 b8c6 f1c4", "easy", "attack"), e("scotch", "Scotch Game", "e2e4 e7e5 g1f3 b8c6 d2d4", "attack"), e("vienna", "Vienna Game", "e2e4 e7e5 b1c3", "attack", "surprise"),
            e("london", "London System", "d2d4 d7d5 c1f4", "easy", "solid"), e("queens_gambit", "Queen's Gambit", "d2d4 d7d5 c2c4", "solid"), e("open", "King's Pawn Game", "e2e4 e7e5", "easy"), e("caro", "Caro-Kann Defence", "e2e4 c7c6 d2d4 d7d5", "solid"),
            e("scandinavian", "Scandinavian Defence", "e2e4 d7d5 e4d5 d8d5", "attack", "surprise"), e("queens_declined", "Queen's Gambit Declined", "d2d4 d7d5 c2c4 e7e6", "easy", "solid"), e("kings_indian", "King's Indian Defence", "d2d4 g8f6 c2c4 g7g6 b1c3 f8g7", "attack", "surprise"))
        val KINDS = listOf("solid", "attack", "surprise", "easy")
        /** Everything there is to find, the ten first, what somebody met before the rest. */
        fun all(book: Openings?, met: Set<String>, word: (String) -> String, own: (String) -> String): List<BookEntry> =
            TEN.map { it.copy(name = own(it.id!!)) }.sortedByDescending { it.english in met } + (book?.lines.orEmpty()).filter { l -> TEN.none { it.english == l.name } }.map { l -> BookEntry(null, named(l.name, word), l.name, l.moves) }.sortedWith(compareByDescending<BookEntry> { e -> e.english.substringBefore(':') in met }.thenBy { it.moves.size }.thenBy { it.name })
        private fun plain(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() || it == ' ' }
        /** What fits the words, the moves so far and the kind. */
        fun find(all: List<BookEntry>, words: String, moves: List<String>, kind: String?): List<BookEntry> { val w = plain(words).split(' ').filter { it.isNotEmpty() }
            return all.filter { e -> (kind == null || kind in e.kinds) && (moves.isEmpty() || e.moves.size >= moves.size && e.moves.subList(0, moves.size) == moves) && (w.isEmpty() || (plain(e.name) + " " + plain(e.english)).let { t -> w.all { it in t } }) } }
        /** The moves with which what is left goes on, the most common first. */
        fun next(left: List<BookEntry>, moves: List<String>): List<String> = left.mapNotNull { it.moves.getOrNull(moves.size) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        fun position(moves: List<String>): ChessPosition = moves.fold(ChessPosition.START) { p, m -> p.play(m) }
    }
}

/**
 * Where the parts of the book page are, all in the same measure: under the title the painted book, then the head (search, kinds, first moves),
 * then the list. The list moves the head up over the book until it is under the title; from there only the list goes on, below the head.
 * [typing]: with the keyboard there is no painted book and no board, so that what is found stays in sight.
 */
class BookFold(private val title: Int, private val rest: Int, private val full: Int, private val lean: Int, private val gap: Int) {
    fun head(typing: Boolean) = if (typing) lean else full
    /** How far the list moves before the head stands still. */
    fun fold(typing: Boolean) = if (typing) 0 else rest - title
    fun headTop(scroll: Int, typing: Boolean) = title + (fold(typing) - scroll).coerceAtLeast(0)
    /** The list is cut off here: always below the head. */
    fun listTop(typing: Boolean) = title + head(typing) + gap
    /** Where [scroll] goes when the list begins again: the head stays where it is. */
    fun begin(scroll: Int, typing: Boolean) = minOf(scroll, fold(typing))
    /** 0 at rest, 1 folded away. */
    fun folded(scroll: Int, typing: Boolean) = if (typing) 1f else (scroll / fold(false).toFloat()).coerceIn(0f, 1f)
    companion object { fun of(px: (Int) -> Int) = BookFold(px(150), px(REST), px(528), px(192), px(12)); const val REST = 744 }
}

/** What stands still above the list; a finger that moves up or down on it moves the list. */
private class BookHead(a: Activity, private val scroll: android.widget.ScrollView) : LinearLayout(a) {
    private var x0 = 0f; private var y0 = 0f; private val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
    init { orientation = VERTICAL; contentDescription = "book_head" }
    private fun pass(e: android.view.MotionEvent, action: Int = e.action, x: Float = e.rawX, y: Float = e.rawY) { val m = android.view.MotionEvent.obtain(e.downTime, e.eventTime, action, x, y, 0); scroll.onTouchEvent(m); m.recycle() }
    override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) { x0 = e.rawX; y0 = e.rawY; return false }
        if (e.actionMasked != android.view.MotionEvent.ACTION_MOVE || kotlin.math.abs(e.rawY - y0) < maxOf(slop.toFloat(), kotlin.math.abs(e.rawX - x0))) return false
        pass(e, android.view.MotionEvent.ACTION_DOWN, x0, y0); return true
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: android.view.MotionEvent): Boolean { pass(e); return true }
}

/** The opening book as a place of its own (dungeon/OPENINGS.md): search by name, by the first moves on the screen or on the board, or by kind. */
class BookPage(private val a: Activity, private val rows: LinearLayout, met: Set<String>, private val only: PieceColor?, private val open: (BookEntry) -> Unit) {
    private val all = BookEntry.all(Openings.book, met, { Openings.word(a, it) }, { a.str("book_name_$it") }).let { l -> if (only == null) l else l.filter { it.side == only } }
    private val met = met
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; contentDescription = "book_list" }
    private val nexts = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val small = BoardView(a)
    private val undo = Key(a, Key.Kind.SLATE, null, "undo", iconSize = 44f).apply { contentDescription = "book_undo"; setOnClickListener { if (moves.isNotEmpty()) { moves = moves.dropLast(1); again() } } }
    private var kinds: View? = null; private var first: View? = null
    /** What was looked for stays while the page is left for one opening. */
    companion object { private var words = ""; private var moves: List<String> = emptyList(); private var kind: String? = null; private var place = 0; private const val SHOWN = 30
        fun forget() { words = ""; moves = emptyList(); kind = null; place = 0 } }
    private val scroll = rows.parent as android.widget.ScrollView
    private val head = BookHead(a, scroll)
    /** The room behind the plates, darker when the list lies over it. */
    private val shade = View(a).apply { setBackgroundColor(0xFF07080A.toInt()); alpha = 0f }
    private val fold = BookFold.of { U.ipx(it) }
    private var typing = false; private var before = 0; private var ready = false
    private fun put(v: View, h: Int, into: LinearLayout = head, top: Int = 12) = into.addView(v, LinearLayout.LayoutParams(U.ipx(680), if (h > 0) U.ipx(h) else h).apply { leftMargin = U.ipx(20); topMargin = U.ipx(top) })

    fun build() {
        put(EditText(a).apply {
            setText(words); hint = a.getString(R.string.book_find); setHintTextColor(U.DIM); setSingleLine(); contentDescription = "book_search"; background = PanelDrawable(); setPadding(U.ipx(28), 0, U.ipx(28), U.ipx(6))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; filters = arrayOf(android.text.InputFilter.LengthFilter(30))
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(38)); typeface = U.atk(a, true); setTextColor(U.LIT)
            addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}; override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { if (words != "$s") { words = "$s"; if (words.isNotEmpty()) { if (kind != null) (kinds as? ChoiceRow)?.set(0); kind = null; moves = emptyList() }; again() } } })
        }, 96, top = 0)
        kinds = ChoiceRow(a, listOf(a.getString(R.string.book_all)) + BookEntry.KINDS.map { a.str("book_kind_$it") }, BookEntry.KINDS.indexOf(kind) + 1, 28f, listOf("kind_all") + BookEntry.KINDS.map { "kind_$it" }, byWord = true) { i -> kind = BookEntry.KINDS.getOrNull(i - 1); again() }.also { put(it, 84) }
        first = FrameLayout(a).apply { background = PanelDrawable()
            addView(small, FrameLayout.LayoutParams(U.ipx(280), U.ipx(280)).apply { leftMargin = U.ipx(18); topMargin = U.ipx(18) })
            addView(nexts, FrameLayout.LayoutParams(U.ipx(350), -1).apply { leftMargin = U.ipx(314); topMargin = U.ipx(14) }) }.also { put(it, 324) }
        small.onTap = { sq -> val left = BookEntry.find(all, words, moves, kind); val n = BookEntry.next(left, moves); (n.firstOrNull { it.substring(2, 4) == sq } ?: n.firstOrNull { it.startsWith(sq) })?.let { moves = moves + it; again() } }
        put(list, -2, rows, 0); fill()
        val host = scroll.parent as FrameLayout; val at = host.indexOfChild(scroll)
        host.addView(shade, at, FrameLayout.LayoutParams(-1, -1)); host.addView(head, at + 2, FrameLayout.LayoutParams(-1, -2))
        scroll.setFadingEdgeLength(U.ipx(20)); arrange(0)
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> lay(y); if (ready && !typing) place = y }
        // Always long enough to stay folded, however little is found.
        scroll.addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ -> val h = b - t + fold.fold(typing); if (rows.minimumHeight != h) rows.post { rows.minimumHeight = h } }
        rows.post { rows.post { scroll.scrollTo(0, place); ready = true } }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(head) { _, i -> val ime = androidx.core.view.WindowInsetsCompat.Type.ime(); keyboard(if (i.isVisible(ime)) i.getInsets(ime).bottom else 0); i }
        head.requestApplyInsets()
    }
    private fun keyboard(high: Int) {
        if (typing == high > 0) { if (typing) arrange(high); return }
        val y = scroll.scrollY; val on = y - fold.fold(typing)
        if (high > 0) before = y
        typing = high > 0; first?.visibility = if (typing) View.GONE else View.VISIBLE; arrange(high)
        rows.post { rows.post { scroll.scrollTo(0, if (on > 0) on + fold.fold(typing) else if (typing) 0 else fold.begin(before, false)); lay(scroll.scrollY) } }
    }
    private fun arrange(under: Int) {
        rows.setPadding(0, fold.fold(typing), 0, U.ipx(60)); scroll.clipToPadding = false
        scroll.layoutParams = (scroll.layoutParams as FrameLayout.LayoutParams).apply { topMargin = fold.listTop(typing); bottomMargin = under }
        lay(scroll.scrollY)
    }
    private fun lay(y: Int) { head.translationY = fold.headTop(y, typing).toFloat(); shade.alpha = 0.88f * fold.folded(y, typing) }
    /** Something else was asked for: the list from its beginning, the head where it is. */
    private fun again() { fill(); scroll.scrollTo(0, fold.begin(scroll.scrollY, typing)) }
    private fun fill() {
        val left = BookEntry.find(all, words, moves, kind); val p = BookEntry.position(moves); val last = moves.lastOrNull()
        small.show(p.fen, only == PieceColor.BLACK, lit = last?.let { listOf(Mark(null, it.substring(0, 2), Meaning.YOURS.led), Mark(null, it.substring(2, 4), Meaning.YOURS.led)) } ?: emptyList())
        nexts.removeAllViews()
        nexts.addView(LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL
            addView(kitText(a, U.px(28), U.BONE, true).apply { text = a.getString(if (moves.isEmpty()) R.string.book_first else R.string.book_then) }, LinearLayout.LayoutParams(0, -2, 1f))
            if (moves.isNotEmpty()) { (undo.parent as? android.view.ViewGroup)?.removeView(undo); addView(undo, LinearLayout.LayoutParams(U.ipx(84), U.ipx(64))) } }, LinearLayout.LayoutParams(-1, U.ipx(72)))
        for (pair in BookEntry.next(left, moves).take(4).chunked(2)) nexts.addView(LinearLayout(a).apply { for (u in pair) p.move(u)?.let { m ->
            addView(MoveLineView(a, 62f).apply { set(MoveLine.of(m, secret = true), "book_move_$u"); background = PanelDrawable(corner = 0.6f); setPadding(U.ipx(18), U.ipx(4), U.ipx(18), U.ipx(6)); setOnClickListener { moves = moves + u; again() } }, LinearLayout.LayoutParams(U.ipx(164), U.ipx(88)).apply { marginEnd = U.ipx(10) }) } }, LinearLayout.LayoutParams(-1, U.ipx(96)).apply { topMargin = U.ipx(6) })
        list.removeAllViews()
        for (e in left.take(SHOWN)) list.addView(line(e).apply { minimumHeight = U.ipx(if (e.id != null) 122 else 84) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(8) })
        val more = left.size - SHOWN
        if (more > 0 || left.isEmpty()) list.addView(kitText(a, U.px(28), U.BONE).apply { text = if (left.isEmpty()) a.getString(R.string.book_none) else a.getString(R.string.book_more, more); gravity = Gravity.CENTER; contentDescription = "book_more"
            background = GradientDrawable().apply { cornerRadius = U.px(8); setColor(0xA6100C0A.toInt()) }; setPadding(U.ipx(18), U.ipx(8), U.ipx(18), U.ipx(10)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(12) })
    }
    private fun line(e: BookEntry) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; background = PanelDrawable(); setPadding(U.ipx(24), U.ipx(12), U.ipx(24), U.ipx(18)); contentDescription = "book_open_" + (e.id ?: e.english)
        val known = if (e.english.substringBefore(':') in met) "  ✓" else ""
        addView(kitText(a, U.px(if (e.id != null) 34 else 29), if (e.id != null) U.LIT else U.BONE, true).apply { text = e.name + known; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (e.id != null) addView(kitText(a, U.px(27), U.BONE).apply { text = a.str("book_why_${e.id}"); maxLines = 2 })
        setOnClickListener { open(e) } }

    /** The pieces on the board beside the screen: a move there is a move here, the start position begins again. */
    private var stood: String? = null
    fun board(placement: String) {
        // Pieces that just stand there do not undo what was picked on the screen; set up again, they do.
        val first = stood == null; if (placement == stood) return; stood = placement
        if (placement == BoardFen.START_PLACEMENT) { if (!first && moves.isNotEmpty()) { moves = emptyList(); again() }; return }
        val p = BookEntry.position(moves); if (placement == p.placement) return
        p.legalMoves.firstOrNull { ChessPosition.fromFen(it.fenAfter).placement == placement }?.let { m -> if (BookEntry.find(all, words, moves + m.uci, kind).isNotEmpty()) { moves = moves + m.uci; again() } }
    }
}

/** One opening: what it is for, its moves one after another on the screen and on the board. */
class OpeningPage(private val a: Activity, private val rows: LinearLayout, val entry: BookEntry, private val onBoard: Boolean, private val play: ((BookEntry) -> Unit)?) {
    private val positions = entry.moves.runningFold(ChessPosition.START) { p, m -> p.play(m) }
    private val steps: List<ChessMove> = entry.moves.mapIndexed { i, u -> positions[i].move(u)!! }
    private var at = 0; private var seen: String? = null; private var since = 0L
    private val black = entry.side == PieceColor.BLACK
    private val view = BoardView(a); private val told = MoveLineView(a, 84f).apply { contentDescription = "opening_move" }
    private fun put(v: View, h: Int, top: Int = 14, w: Int = 680) = rows.addView(v, LinearLayout.LayoutParams(U.ipx(w), if (h > 0) U.ipx(h) else h).apply { leftMargin = U.ipx((720 - w) / 2); topMargin = U.ipx(top) })
    private fun text(t: String, desc: String) = kitText(a, U.px(33), U.BONE).apply { text = t; gravity = Gravity.CENTER; contentDescription = desc; background = PanelDrawable(); setPadding(U.ipx(28), U.ipx(14), U.ipx(28), U.ipx(20)) }

    fun build() {
        put(view, 540, 0, 540)
        put(LinearLayout(a).apply { gravity = Gravity.CENTER
            addView(Key(a, Key.Kind.SLATE, null, "step_back", iconSize = 48f).apply { contentDescription = "opening_back"; setOnClickListener { go(at - 1) } }, LinearLayout.LayoutParams(U.ipx(120), U.ipx(108)))
            addView(FrameLayout(a).apply { background = PanelDrawable(); addView(told, FrameLayout.LayoutParams(-1, -1).apply { setMargins(U.ipx(12), U.ipx(6), U.ipx(12), U.ipx(12)) }) }, LinearLayout.LayoutParams(0, U.ipx(108), 1f).apply { marginStart = U.ipx(12); marginEnd = U.ipx(12) })
            addView(Key(a, Key.Kind.SLATE, null, "step_next", iconSize = 48f).apply { contentDescription = "opening_next"; setOnClickListener { go(at + 1) } }, LinearLayout.LayoutParams(U.ipx(120), U.ipx(108))) }, 108)
        put(text(entry.id?.let { a.str("book_why_$it") } ?: a.getString(R.string.book_only_name), "opening_why"), -2)
        if (onBoard) put(text(a.getString(R.string.book_on_board), "opening_board"), -2)
        if (play != null) { put(Key(a, Key.Kind.GOLD, a.getString(R.string.book_play), labelSize = 52f).apply { contentDescription = "opening_play"; setOnClickListener { play.invoke(entry) } }, 130, 20)
            if (black) put(text(a.getString(R.string.book_black), "opening_black"), -2) }
        go(0)
    }
    private fun go(i: Int) {
        at = i.coerceIn(0, steps.size); val next = steps.getOrNull(at); since = android.os.SystemClock.uptimeMillis()
        view.show(positions[at].fen, black, arrows = next?.let { listOf(Triple(it.from, it.to, Meaning.YOURS.led)) } ?: emptyList())
        (next ?: steps.last()).let { told.set(MoveLine.of(it), if (next == null) "opening_done" else "opening_move") }; told.alpha = if (next == null) 0.5f else 1f
    }
    fun board(placement: String) {
        // Only what changes on the board leads: pieces that just stand there do not undo the keys.
        if (placement == seen) return
        seen = placement
        if (placement == positions.getOrNull(at + 1)?.placement) go(at + 1) else if (placement != positions[at].placement) positions.indexOfFirst { it.placement == placement }.let { if (it >= 0) go(it) }
    }
    /** The next move, when the pieces stand for it. */
    fun lights(now: Long): LedFrame = LedFrame(IntArray(64).also { c -> steps.getOrNull(at)?.takeIf { seen == positions[at].placement }?.let { m -> for ((i, v) in DoorLights.lights(listOf(m), listOf(0), now - since)) c[i] = v } })
}
