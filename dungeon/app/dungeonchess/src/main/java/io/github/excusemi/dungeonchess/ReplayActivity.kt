package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.MoveLine
import io.github.excusemi.dungeonchess.fx.ui21.MoveLineView
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.Scene
import io.github.excusemi.dungeonchess.fx.ui21.Enamel
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.PieceColor
import java.io.File

/**
 * Looking back at a game ([Replay]): your own big mistakes first, each with what was better; the board, the line across the whole game and the moves.
 * It holds the real board, dark, so that it stays calm; only the key at the bottom lets the lights help ([ReplayBoard]).
 */
class ReplayActivity : AppCompatActivity(), Look.Broad {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Look.fixedScale(base))
    private val hand = Handler(Looper.getMainLooper())
    private lateinit var sheets: Sheets; private lateinit var root: FrameLayout
    /** What the cards did or could have done; [tips]: said at a mistake, worked out beside the rest. */
    private var use: CardUse? = null; private val tips = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private var game: Replay? = null; private var at = 0; private var playing = false
    /** A mistake is looked at twice: first from the position before it, as in the lesson, with what was better; then the move is made. */
    private var before = false
    @Volatile private var gone = false
    private lateinit var board: BoardView; private lateinit var line: GameLine; private lateinit var story: android.widget.TextView
    private lateinit var move: MoveLineView; private lateinit var note: android.widget.TextView; private lateinit var plate: FaultPlate; private lateinit var count: android.widget.TextView
    private lateinit var back: Key; private lateinit var play: Key; private lateinit var next: Key; private lateinit var before1: Key; private lateinit var after1: Key; private lateinit var which: Engraved
    private lateinit var setUp: Key; private lateinit var onward: Key; private lateinit var tryOut: Key; private var leaving = false; private lateinit var guide: SetPiecesView; private lateinit var guideBox: FrameLayout
    /** Whose page it is, the others' mistakes too ([BOTH], kept), and whether somebody went anywhere yet. */
    private var me = PieceColor.WHITE; private var both = false; private var moved = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Look.immersive(this); U.init(this)
        awake()
        root = FrameLayout(this).apply { addView(Scene(this@ReplayActivity, "bg_library", 0.4f), FrameLayout.LayoutParams(-1, -1)) }
        setContentView(root); sheets = Sheets(this) { finish() }
        list = intent.getStringArrayListExtra(LIST)?.takeIf { it.isNotEmpty() }; place = b?.getInt("place", -1)?.takeIf { it >= 0 } ?: intent.getIntExtra(PLACE, 0)
        title = Engraved(this, getString(if (list == null) R.string.look_back else R.string.mistakes_title).uppercase(), 56f, Painted.CREAM); put(title!!, if (list == null) 130 else 124, 26, if (list == null) 460 else 472, 80)
        BackKey.add(root) { sheets.back() }
        at = b?.getInt("at", -1) ?: intent.getIntExtra(AT, -1)
        val dir = File(filesDir, "replays"); val id = intent.getStringExtra(ID).orEmpty()
        // The game that just ended may still be on its way to the disk.
        Tape.writer.execute { val r = Replay.open(dir, id, Stockfish.which(this))?.let { Replay.same(dir, id, it) }; val u = r?.let { x -> runCatching { CardUse(x, Tape.read(dir, id)) }.getOrNull() }; hand.post { if (!gone) if (r == null) lost() else { use = u; show(r, dir, id) } } }
    }
    // ---------- one of "Your mistakes" ([OpenMistakes]): only the question, and then the next one ----------
    /** "game n" of every one in the list, and the place in it; null: Review of a whole game. */
    private var list: List<String>? = null; private var place = 0
    /** Shown in this page: no question any more until the next time. */
    private val given = HashSet<Int>(); private var further: Key? = null
    private val more get() = list?.let { place + 1 < it.size } == true
    /** The next one of the list; after the last one the list itself. */
    private fun following() {
        if (leaving) return; leaving = true
        if (more) { startActivity(Intent(this, ReplayActivity::class.java).putExtras(intent).putExtra(PLACE, place + 1).also { i -> list!![place + 1].let { k -> i.putExtra(ID, k.substringBeforeLast(' ')).putExtra(AT, k.substringAfterLast(' ').toInt()) } }) }
        finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); Look.refit(this) }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("at", at); out.putInt("place", place) }
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) Look.immersive(this) }
    /** The screen stays on while somebody reads, as long as the table does. */
    private val rest = Runnable { playing(false); asleep = true; window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); lit = false; Look.immersive(this) }
    private var lit = false; private var asleep = false; private val look by lazy { rules() }
    private val dusk by lazy { View(this).apply { setBackgroundColor(0xFF000000.toInt()); contentDescription = "dusk" } }
    /** Darker in the last minute, as the table after a game, and so it stays until a touch. */
    private var dimming = 0L
    private val dim = Runnable { if (dusk.parent == null) { dusk.alpha = 0f; root.addView(dusk, FrameLayout.LayoutParams(-1, -1)); dusk.animate().alpha(look.readDim.toFloat()).setDuration(dimming).start() } }
    /** The touch that wakes does nothing else. */
    private var swallow = false
    private val swipe by lazy { BackSwipe(U.px(70), U.px(150)) { sheets.back() } }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { swallow = asleep || dusk.parent != null; awake() }
        return swallow || swipe.touch(e, { ::sheets.isInitialized && !(::board.isInitialized && board.fingers != null && swipe.on(board, it)) }) { super.dispatchTouchEvent(it) }
    }
    private fun awake() { val s = intent.getIntExtra("demo_sleep", 0).takeIf { it > 0 } ?: look.readSeconds; val d = minOf(look.drowseSeconds, s / 2); dimming = d * 1000L
        hand.removeCallbacks(rest); hand.removeCallbacks(dim); dusk.animate().cancel(); (dusk.parent as? FrameLayout)?.removeView(dusk); asleep = false; hand.postDelayed(rest, s * 1000L); hand.postDelayed(dim, (s - d) * 1000L); if (!lit) { lit = true; window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); Look.immersive(this) } }
    override fun onUserInteraction() { super.onUserInteraction(); awake() }
    override fun onStart() {
        super.onStart(); leaving = false
        open()
        hand.post(lights)
    }
    /** "Your mistakes" has a choice of its own ([RealHand]). */
    private val training get() = list != null && RealHand.chosen(this)
    private fun open() {
        real?.close(); pieces.stop(); val touch = if (list != null) !training else AidlBoard.touch(this); boardUp = false; where?.set(if (training) false else null); where?.contentDescription = BoardChoice.line(this, false, touch)
        val told = { up: Boolean -> runOnUiThread { boardUp = up && !touch; if (!up) help.stop(); if (training) { where?.set(up); where?.contentDescription = BoardChoice.line(this, up, false); asked() }; helping() } }
        real = (if (training) AidlBoard.real(this, told) else AidlBoard.create(this, told)).also {
            it.brightness = getSharedPreferences("settings", MODE_PRIVATE).getFloat(Bright.KEY, Bright.DEFAULT).toDouble()
            it.setPlacementListener { p, now -> runOnUiThread { help.read(p, now); pieces.read(p, now) } }; it.open(); it.setLeds(LedFrame()) }
        if (game != null) asked()
    }
    override fun onStop() { hand.removeCallbacks(lights); help.stop(); pieces.stop(); if (game != null) helping(); real?.close(); real = null; boardUp = false; super.onStop(); if (playing) playing(false); endShown(); rest(false) }

    // ---------- the real board: dark, unless asked ----------
    private var real: AidlBoard? = null; private var boardUp = false; private val help = ReplayBoard(); private var helpWas: Any? = null
    private val lights = object : Runnable { override fun run() { val now = SystemClock.uptimeMillis(); if (training) { pieces.tick(now)?.let { m -> moved = true; tried(m, m.from to m.to) }; real?.setLeds(LedFrame(pieces.lights(now))); guiding() } else real?.setLeds(LedFrame(help.lights(now, better?.let { it.first.getOrNull(it.second) }))); helping(); hand.postDelayed(this, 100) } }
    private val pieces = RealHand(); private var where: SetupActivity.BoardKey? = null; private var guideList: Pair<FrameLayout, SetPiecesView>? = null
    private fun guiding() { val s = pieces.step.takeIf { pieces.asks && boardUp }; guideList?.let { (b, v) -> b.visibility = if (s == null) View.GONE else View.VISIBLE; s?.let { v.show(it) } } }
    /** The question is put to the finger, or to the real board. */
    private fun asked() { if (list == null) return; val a = ask?.takeIf { answer == null && !looking }; val on = a != null && training && boardUp
        if (on) { finger = null; board.fingers = null; pieces.ask(a!!.before, null, SystemClock.uptimeMillis()); judging { a.ready(it) } } else { pieces.rest(); if (a != null && finger == null) { finger = TryHand(a.before); board.fingers = touch } }; guiding() }
    private fun choose() { real?.close(); real = null; pieces.stop(); BoardChoice.ask(sheets, root, this, null, touch = !training, back = ::open) { touch -> RealHand.choose(this, !touch); open() } }
    /** The key, and what to do on the plate of the move. */
    private fun helping() {
        if (game == null || list != null) return; val step = help.step; val now = listOf(help.now, step?.key, step?.left, boardUp); if (now == helpWas) return; helpWas = now
        setUp.visibility = if (boardUp) View.VISIBLE else View.INVISIBLE; setUp.held = help.on; setUp.label = getString(if (help.on) R.string.replay_board_stop else R.string.replay_board); setUp.invalidate()
        // Two keys beside each other; without a board one.
        (onward.layoutParams as FrameLayout.LayoutParams).let { if (broad) return@let; val n = if (boardUp) 3 else 2; val w = (690 - 10 * n) / n; if (it.width != U.ipx(w)) { it.width = U.ipx(w); it.leftMargin = U.ipx(20 + (n - 2) * (w + 10)); onward.layoutParams = it
            (tryOut.layoutParams as FrameLayout.LayoutParams).let { l -> l.width = U.ipx(w); l.leftMargin = U.ipx(20 + (n - 1) * (w + 10)); tryOut.layoutParams = l }; (setUp.layoutParams as FrameLayout.LayoutParams).let { l -> l.width = U.ipx(w); setUp.layoutParams = l } } }
        guideBox.visibility = if (step == null) View.GONE else View.VISIBLE; step?.let(guide::show)
    }
    /** From the position in sight, at a mistake the one before it. */
    private fun playOn(r: Replay, dir: File) {
        if (leaving || !PlayOn.can(r, shownAt)) return
        moved = true; playing(false); if (better != null) go(at, before); help.stop(); helping(); leaving = true; val n = shownAt
        Tape.writer.execute { val p = PlayOn.open(dir, r, n, me); hand.post { if (!gone) SetupActivity.playOn(this, p) } }
    }
    private val shownAt get() = if (before) at - 1 else at

    // ---------- your own mistake is a question first: a better move, on the drawn board ----------
    private var ask: SecondTry? = null; private var finger: TryHand? = null; private var answer: SecondTry.Answer? = null; private var looking = false
    private lateinit var askPlate: AskPlate; private lateinit var gameDir: File; private lateinit var gameId: String
    private val thinker = java.util.concurrent.Executors.newSingleThreadExecutor(); private var judge: Judge? = null
    private fun judging(what: (Judge) -> Unit) = thinker.execute { if (!gone) runCatching {
        if (judge == null) judge = Stockfish.open(applicationContext)
        try { what(judge ?: error("no judge")) } catch (e: Exception) { judge?.close(); judge = null; what(SecondTry.guess(Engines.get(applicationContext), rules())) } }.onFailure { android.util.Log.w("Dungeon", "second try", it) } }
    /** The program that calculates stops with the page. */
    private fun rest(forGood: Boolean) { thinker.execute { judge?.close(); judge = null }; if (forGood) thinker.shutdown() }
    /** Mistake [n] still is a question. */
    private fun open(n: Int) = game!!.let { r -> n > 0 && fault(n) && r.mover(n) == me && if (list != null) n !in r.solved && n !in given else n !in r.known }
    private val touch = object : BoardView.Fingers {
        override fun down(sq: String): Boolean { val h = finger ?: return false; moved = true; if (playing) playing(false); val on = h.down(sq); board.placement = h.board
            // It gets ready while somebody still thinks.
            if (on) ask?.let { a -> judging { a.ready(it) } }; return on }
        override fun up(sq: String?, dragged: Boolean) { val h = finger ?: return; val m = h.up(sq, dragged); board.placement = h.board; if (m != null) tried(m, if (dragged) null else m.from to m.to) }
        override val held get() = finger?.let { h -> h.held?.let { it to h.piece } }
    }
    private fun tried(m: ChessMove, slide: Pair<String, String>?) {
        val a = ask ?: return; finger = null; looking = true; pieces.rest(); learnPlate.visibility = View.GONE; board.fingers = null
        board.show(m.fenAfter, me == PieceColor.BLACK, listOf(Triple(m.from, m.to, Status.LAST_MOVE.color))); slide?.let { board.slide(listOf(it)) }; say()
        val t = SystemClock.uptimeMillis()
        judging { j -> val x = a.answer(m, j); android.util.Log.i("Dungeon", "second try: ${m.uci} good ${x.good} ${x.why} ${SystemClock.uptimeMillis() - t} ms"); hand.post { if (!gone && ask === a && looking) told(x) } }
    }
    private fun told(x: SecondTry.Answer) {
        looking = false; answer = x; if (x.good) learnt(at, true); shown(x); say()
    }
    private fun shown(x: SecondTry.Answer) {
        board.show(x.move.fenAfter, me == PieceColor.BLACK, listOfNotNull(Triple(x.move.from, x.move.to, if (x.good) Meaning.GOOD.led else if (x.reply == null) Meaning.DANGER.led else Status.LAST_MOVE.color), x.reply?.let { Triple(it.from, it.to, Meaning.DANGER.led) }))
    }
    // ---------- "?": what a word means, shown in the position itself; at a question what to look for ----------
    private lateinit var learnPlate: LearnPlate; private lateinit var learnKey: Key; /** A finger needs more room than the sign. */ private lateinit var learnArea: View; private var idea: Idea? = null; private val ideas = java.util.concurrent.ConcurrentHashMap<Int, java.util.Optional<Idea>>(); private val goals = java.util.concurrent.ConcurrentHashMap<Int, String>()
    /** The word of what is said now; worked out beside the screen for a mistake that is told. */
    private fun ideaNow(full: Boolean) {
        val r = game ?: return; val n = at; val x = answer
        idea = if (x != null) x.idea else if (full && r.mover(n) == me) ideas[n]?.orElse(null) else null
        if (full && r.mover(n) == me && !ideas.containsKey(n)) { val b = synchronized(r.faults) { r.faults[n] }; if (b != null) judgeless { val p = r.positions[n - 1]; ideas[n] = java.util.Optional.ofNullable(Idea.of(p, b, Why.strong(Why.of(p, b, r.moves.getOrNull(n - 2)?.captureSquare)))); hand.post { if (!gone && at == n && better == null && learnPlate.visibility != View.VISIBLE) say() } } }
        learnKey.visibility = if (idea != null || ask != null && x == null && !looking) View.VISIBLE else View.GONE; learnArea.visibility = learnKey.visibility
    }
    private fun judgeless(what: () -> Unit) = thinker.execute { if (!gone) runCatching(what).onFailure { android.util.Log.w("Dungeon", "idea", it) } }
    private fun learn() {
        moved = true; playing(false); val a = ask; val i = idea; val n = at
        if (i != null) { endShown(); board.fingers = null
            board.show(i.fen, me == PieceColor.BLACK, i.on.take(if (i.name == "fork") 2 else 1).mapIndexed { k, sq -> Triple(i.from, sq, if (k == 0) Meaning.A.led else Meaning.B.led) }, i.on.drop(1).map { Mark(null, it, Meaning.B.led) } + Mark(null, i.from, Status.LAST_MOVE.color))
            learnPlate.show(getString(resources.getIdentifier("learn_title_" + i.name, "string", packageName)), Dots.icons(str(i.text)))
        } else if (a != null) { fun goal() = goals[n]?.let { Dots.icons(str("learn_goal_$it")) } ?: "\u2026"
            learnPlate.show(getString(R.string.learn_title_goal), goal())
            if (goals[n] == null) judging { j -> goals[n] = a.goal(j); hand.post { if (!gone && at == n && ask === a && idea == null && learnPlate.visibility == View.VISIBLE) learnPlate.show(getString(R.string.learn_title_goal), goal()) } }
        } else return
        learnPlate.visibility = View.VISIBLE; learnKey.visibility = View.GONE; learnArea.visibility = View.GONE
    }
    /** Back to what was said; the board too. */
    private fun understood() { val x = answer; learnPlate.visibility = View.GONE; if (idea == null) say() else if (x != null) { shown(x); say() } else go(at) }

    private fun learnt(n: Int, found: Boolean = false) { val r = game ?: return; r.known += n; if (found) r.solved += n else given += n; seen += "$gameId $n"; if (r.done) Tape.writer.execute { if (Replay.evals(gameDir, gameId).exists()) Replay.keep(gameDir, gameId, r) } }
    /** The keys on the plate of the question. */
    private fun asked(what: AskPlate.Go) { moved = true; playing(false); when (what) {
        AskPlate.Go.SHOW -> { learnt(at); go(at) }
        AskPlate.Go.AGAIN -> go(at)
        AskPlate.Go.MORE -> answer?.let { tryBetter(it.line) }
        AskPlate.Go.LATER, AskPlate.Go.DONE -> following()
        AskPlate.Go.NEXT -> if (list != null) following() else near(1)?.let { go(it) } } }

    // ---------- the better move, played on the drawn board ----------
    private var better: Pair<List<ChessMove>, Int>? = null
    private val on = object : Runnable { override fun run() {
        val r = game ?: return; val (l, k) = better ?: return; if (k + 1 >= l.size) { endShown(); go(at); return }
        better = l to k + 1; showBetter(r); hand.postDelayed(this, STEP) } }
    private fun showBetter(r: Replay) { val (l, k) = better ?: return; var p = r.positions[at - 1]; for (m in l.take(k + 1)) p = p.play(m); board.show(p.fen, me == PieceColor.BLACK, listOf(Triple(l[k].from, l[k].to, if (k == 0) Meaning.GOOD.led else Status.LAST_MOVE.color))) }
    private fun endShown() { better = null; hand.removeCallbacks(on) }
    private fun tryBetter(own: List<ChessMove>? = null) { val r = game ?: return; if (better != null) { go(at); return }; val b = synchronized(r.faults) { r.faults[at] } ?: return; playing(false); go(at); better = (own ?: r.told[at]?.line ?: listOf(b)) to -1; hand.postDelayed(on, 150) }

    override fun onDestroy() { gone = true; rest(true); hand.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun put(v: View, x: Int, y: Int, w: Int, h: Int, into: FrameLayout = root) = into.addView(v, FrameLayout.LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    private fun words(size: Int, bold: Boolean = true, color: Int = U.BONE) = kitText(this, U.px(size), color, bold).apply { gravity = Gravity.CENTER }
    /** On a low screen the page is as wide as the screen: the board, beside it what is told, and then the keys. */
    override val broad get() = Look.low(this)
    private var title: View? = null; private var share: View? = null
    private fun spread(summary: View, said: View) {
        fun put(v: View?, x: Int, y: Int, w: Int, h: Int) { v?.layoutParams = FrameLayout.LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) } }
        put(board, 118, 10, 700, 700); put(summary, 836, 14, 680, 186); put(said, 836, 208, 680, 262); put(guideBox, 836, 208, 680, 262); put(line, 836, 478, 680, 228)
        put(title, SIDE, 14, 372, 64); put(which, SIDE, 88, 372, 72)
        for ((k, x) in listOf(before1 to SIDE, after1 to SIDE + 192)) { put(k, x, 168, 180, 84); put(k.tag as? View, x, 168, 180, 80) }
        for ((i, k) in listOf(back, play, next).withIndex()) put(k, SIDE + i * 127, 268, 118, 104)
        put(setUp, SIDE, 392, 372, 92); put(onward, SIDE, 494, 372, 92); put(share, SIDE, 596, 180, 92); put(tryOut, SIDE + 192, 596, 180, 92)
    }
    private fun lost() = put(words(34).apply { text = getString(R.string.replay_lost); background = PanelDrawable(); contentDescription = "replay_lost" }, 40, 600, 640, 180)

    /** [n]: who of two brothers made this move. */
    private fun name(c: PieceColor, n: Int? = null) = game!!.setup.let { x -> val w = c == PieceColor.WHITE; x.boss(w)?.let { b -> str(if (n == null) b.key else b.keyOf(x.turn(n - 1))) } ?: x.nameOf(this, w, true) }
    private fun seen(n: Int) = game!!.mover(n) == me || both
    /** The mistakes to look at, in the order of the game. */
    private fun faults(): List<Int> = game?.let { r -> synchronized(r.faults) { r.faults.keys.toList() }.filter(::seen) } ?: emptyList()

    private fun show(r: Replay, dir: File, id: String) {
        game = r; gameDir = dir; gameId = id; val who = intent.getStringExtra(WHO); val prefs = getSharedPreferences("settings", MODE_PRIVATE); both = list == null && prefs.getBoolean(BOTH, false)
        me = Replay.side(r.setup, who)
        val black = me == PieceColor.BLACK
        // How it went, in facts; and whose mistakes.
        // A phone has less height: the board gives most of it, then the line of the game and the keys.
        val low = PhoneTable.page(this); val size = if (low == null) 660 else (low - 1088).coerceIn(300, 660); val y1 = if (low == null) 978 else 308 + size; val saidHigh = if (low == null) 302 else 262; val y2 = y1 + saidHigh + if (low == null) 10 else 6
        val y3 = y2 + if (low == null) 94 else 90; val lineHigh = if (low == null) 262 else 190; val y4 = y3 + lineHigh + if (low == null) 10 else 8; val keyHigh = if (low == null) 124 else 104
        val top = FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "summary" }; put(top, 20, 116, 680, 186)
        fun fits(v: android.widget.TextView, small: Int, large: Int) = v.apply { maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(small), U.ipx(large), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
        story = fits(words(34).apply { contentDescription = "story" }, 26, 34); put(story, 34, 10, 612, 54, top)
        count = fits(words(30).apply { contentDescription = "count" }, 22, 30); put(count, 34, 64, 612, 42, top)
        put(Tick(this, getString(R.string.replay_also, name(me.opposite)), both) { on -> both = on; prefs.edit().putBoolean(BOTH, on).apply(); line.both = on; endShown(); if (!moved && r.done) first() else go(at, before); facts() }.apply { contentDescription = "both" }, 24, 106, 632, 66, top)
        board = BoardView(this).apply { contentDescription = "replay_board"; onTap = { if (answer?.good == false) go(at) } }; put(board, 355 - size / 2, if (low == null) 312 else 305, size, size)
        val said = FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "said" }; put(said, 20, y1, 680, saidHigh)
        move = MoveLineView(this, 74f, "", Painted.CREAM, 34f); note = words(32)
        put(move, 16, 60, 648, 90, said); put(note, 16, 154, 648, 60, said)
        plate = FaultPlate(this, low == null) { tryBetter() }; put(plate, 0, 0, 680, saidHigh, said)
        askPlate = AskPlate(this, saidHigh, ::asked); put(askPlate, 0, 0, 680, saidHigh, said)
        learnPlate = LearnPlate(this, saidHigh, ::understood).apply { visibility = View.GONE }; learnKey = Key(this, Key.Kind.SLATE, "?", labelSize = 34f).apply { plain = true; contentDescription = "learn"; visibility = View.GONE; setOnClickListener { learn() } }
        learnArea = View(this).apply { visibility = View.GONE; setOnClickListener { learn() } }; put(learnArea, 560, 0, 120, 92, said); put(learnKey, 594, 13, 64, 50, said); put(learnPlate, 0, 0, 680, saidHigh, said)
        guide = SetPiecesView(this, 116, 34, wide = true); guideBox = FrameLayout(this).apply { background = PanelDrawable(); isClickable = true; visibility = View.GONE; contentDescription = "replay_guide"; addView(guide, FrameLayout.LayoutParams(-1, -1).apply { setMargins(U.ipx(20), 0, U.ipx(26), 0) }) }; put(guideBox, 20, y1, 680, 262)
        // From mistake to mistake.
        which = Engraved(this, "", 36f, Painted.CREAM).apply { contentDescription = "which" }; put(which, 186, y2, 348, 84)
        fun jump(way: Int) = Key(this, Key.Kind.SLATE).apply { contentDescription = if (way < 0) "fault_prev" else "fault_next"; setOnClickListener { val to = near(way); if (to != null) { moved = true; playing(false); go(to) } } }
        before1 = jump(-1); after1 = jump(1); for ((k, x) in listOf(before1 to 20, after1 to 552)) { put(k, x, y2, 148, 84); put(FaultArrow(this, if (x == 20) -1 else 1).also { k.tag = it }, x, y2, 148, 80) }
        line = GameLine(this, r, black).apply { contentDescription = "game_line"; both = this@ReplayActivity.both; seek = { n, dot -> moved = true; playing(false); go(n, dot) } }; put(line, 20, y3, 680, lineHigh)
        fun key(icon: String, desc: String, go: () -> Unit) = Key(this, Key.Kind.SLATE, icon = icon, iconSize = 76f).apply { contentDescription = desc; setOnClickListener { moved = true; go() } }
        back = key("step_back", "replay_back") { playing(false); step(-1) }; next = key("step_next", "replay_next") { playing(false); step(1) }
        play = key("step_play", "replay_play") { if (!playing && at == r.last && !before) go(0); playing(!playing) }
        put(back, 20, y4, 216, keyHigh); put(play, 252, y4, 216, keyHigh); put(next, 484, y4, 216, keyHigh)
        setUp = Key(this, Key.Kind.SLATE, getString(R.string.replay_board), labelSize = 38f).apply { plain = true; contentDescription = "replay_set_up"; setOnClickListener { moved = true; playing(false); if (help.on) help.stop() else { if (better != null) go(at); help.help(r.positions[shownAt].fen, SystemClock.uptimeMillis()) }; helping() } }; put(setUp, 20, y4 + keyHigh + if (low == null) 10 else 8, 335, if (low == null) 100 else 92)
        onward = Key(this, Key.Kind.SLATE, getString(R.string.play_on), labelSize = 38f).apply { plain = true; contentDescription = "play_on"; visibility = if (r.setup.battle) View.GONE else View.VISIBLE; setOnClickListener { playOn(r, dir) } }; put(onward, 20, y4 + keyHigh + if (low == null) 10 else 8, 680, if (low == null) 100 else 92)
        tryOut = Key(this, Key.Kind.SLATE, getString(R.string.position_analyse), labelSize = 38f).apply { plain = true; contentDescription = "replay_try"; visibility = onward.visibility; setOnClickListener { playing(false); PositionActivity.from(this@ReplayActivity, r.positions[shownAt].fen, me == PieceColor.BLACK) } }; put(tryOut, 365, y4 + keyHigh + if (low == null) 10 else 8, 335, if (low == null) 100 else 92)
        if (GameShare.can(r)) put(Key(this, Key.Kind.SLATE, getString(R.string.log_share), labelSize = 32f).apply { plain = true; contentDescription = "replay_share"; setOnClickListener { playing(false); sharing(r) } }.also { share = it }, 566, 26, 134, 80)
        if (broad) spread(top, said)
        list?.let { single(it, r, top, said) }
        helpWas = null; helping()
        // Judged again since, and no mistake any more.
        if (list != null && r.done && !fault(at)) { following(); return }
        if (at < 0) { if (r.done) first() else go(0) } else { moved = true; go(at) }; facts()
        if (!r.done || !r.setup.battle && r.untold() || use != null) kotlin.concurrent.thread(name = "look back", priority = Thread.MIN_PRIORITY + 1) {
            val t = SystemClock.uptimeMillis(); val had = r.line.count { it != null }; var told = 0L; val was = r.done
            val e = Engines.get(applicationContext); val j = if (r.setup.battle || was && !r.untold()) null else Stockfish.open(applicationContext); val ok = runCatching { r.work(e, rules(), { gone }, judge = j) { SystemClock.uptimeMillis().let { n -> if (n - told > 80) { told = n; hand.post { if (!gone) line.invalidate() } } } } }.onFailure { android.util.Log.w("Dungeon", "look back", it) }.getOrDefault(false); r.broken?.let { android.util.Log.w("Dungeon", "judge", it) }
            if (ok) android.util.Log.i("Dungeon", "looked back by ${r.by}: ${r.last} moves, $had known, ${SystemClock.uptimeMillis() - t} ms")
            if (!was) hand.post { if (!gone) { facts(); if (!moved) first() else if (better == null && finger?.held == null && !looking && answer == null) go(at, before) } }
            try { runCatching { r.explain(e, rules(), { gone }, j) { hand.post { if (!gone && better == null) { say(); if (ask != null && answer == null && !looking && finger?.held == null) go(at, before) } } } } } finally { j?.close() }
            use?.let { u -> for (n in synchronized(r.faults) { r.faults.keys.toList() }) if (!gone) runCatching { u.at(n, e, rules()) { Stockfish.steady(applicationContext) } }.getOrNull()?.let { tips[n] = it; hand.post { if (!gone && better == null && at == n) say() } } }
            // The simple engine's numbers are not worth keeping.
            if (e is Maia && !gone) Tape.writer.execute { Replay.keep(dir, id, r) }
        }
    }
    /** What a whole game needs is away; what is left moves up. */
    private fun single(l: List<String>, r: Replay, top: FrameLayout, said: FrameLayout) {
        for (v in listOf(line, back, play, next, setUp, onward, tryOut, before1, after1, before1.tag as View, after1.tag as View, share, guideBox, which)) (v?.parent as? FrameLayout)?.removeView(v)
        for (i in 0 until top.childCount) top.getChildAt(i).let { if (it !== story && it !== count) it.visibility = View.GONE }
        story.text = getString(R.string.mistakes_against, r.setupAt(at).nameOf(this, me != PieceColor.WHITE)); count.text = getString(R.string.mistakes_place, place + 1, l.size) + " \u00B7 " + getString(R.string.mistakes_move, r.number(at))
        further = Key(this, Key.Kind.SLATE, labelSize = 38f).apply { plain = true; label = getString(if (more) R.string.ask_next else R.string.done); contentDescription = "mistake_further"; visibility = View.GONE; setOnClickListener { following() } }
        fun put(v: View, x: Int, y: Int, w: Int, h: Int) { v.layoutParams = FrameLayout.LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) } }
        root.addView(further)
        where = SetupActivity.BoardKey(this).apply { setOnClickListener { choose() } }; root.addView(where); put(where!!, if (broad) 1420 else 720 - BackKey.X - BackKey.W, BackKey.Y, BackKey.W, BackKey.H)
        val g = SetPiecesView(this, 116, 34, wide = true); val gb = FrameLayout(this).apply { background = PanelDrawable(); isClickable = true; visibility = View.GONE; contentDescription = "mistake_guide"; addView(g, FrameLayout.LayoutParams(-1, -1).apply { setMargins(U.ipx(16), 0, U.ipx(16), 0) }) }
        root.addView(gb); guideList = gb to g; if (broad) put(gb, 836, 144, 680, 262)
        open()
        if (broad) { put(top, 836, 14, 680, 118); put(said, 836, 144, 680, 262); put(further!!, 836, 418, 680, 92); return }
        val low = PhoneTable.page(this); val size = if (low == null) 660 else (low - 640).coerceIn(300, 660); val high = if (low == null) 302 else 262
        put(top, 20, 122, 680, 118); put(board, 355 - size / 2, 256, size, size); put(said, 20, 264 + size, 680, high); put(gb, 20, 264 + size, 680, high); put(further!!, 20, 276 + size + high, 680, 100)
    }
    private fun sharing(r: Replay) {
        val text = GameShare.pgn(r) { GameShare.name(this, r, it) }
        sheets.dialog(root, getString(R.string.share_title), getString(R.string.share_line), listOf(
            Sheets.Choice(getString(R.string.log_share), "share_send", Key.Kind.GOLD) { if (!GameShare.share(this, text)) shared(false) },
            Sheets.Choice(getString(R.string.log_copy), "share_copy") { shared(GameShare.copy(this, text)) }))
    }
    private fun shared(ok: Boolean) { android.widget.Toast.makeText(this, getString(if (ok) R.string.log_copied else R.string.share_failed), android.widget.Toast.LENGTH_LONG).show() }
    /** Where Look back begins: at the first big mistake, else at the start of the game. */
    private fun first() = go(faults().firstOrNull() ?: 0)
    /** The mistake before or after the one in sight; from any other move the nearest one that way. */
    private fun near(way: Int): Int? = faults().let { l -> if (way > 0) l.firstOrNull { it > at || it == at && !before && at !in l } else l.lastOrNull { it < at } }

    /** The summary: only what is known for sure; until then dots. */
    private fun facts() {
        val r = game ?: return; if (list != null) return
        fun who(c: PieceColor, you: Int, other: Int, n: Int) = r.setup[c == PieceColor.WHITE].let { p ->
            if (p.kind == PlayerKind.HUMAN && p.name.isEmpty() && !r.setup.twoHumans) getString(you, n) else getString(forTwo(other, r.setup.boss(c == PieceColor.WHITE)?.pair == true), r.setup.nameOf(this, c == PieceColor.WHITE, true), n) }
        val how = if (!r.done) getString(R.string.replay_working) else when (val s = r.story()) {
            is Replay.Story.Ahead -> who(s.who, R.string.replay_ahead_you, R.string.replay_ahead, s.move)
            is Replay.Story.Turned -> who(s.who, R.string.replay_turned_you, R.string.replay_turned, s.move)
            is Replay.Story.Close -> getString(R.string.replay_close, s.move)
            is Replay.Story.Better -> who(s.who, R.string.replay_better_you, R.string.replay_better, 0)
            Replay.Story.Even, null -> getString(R.string.replay_even)
        }
        // How it ended first; a game that slipped away says so instead of "no mistakes".
        val end = r.winner?.opposite?.takeIf { r.reason == Ev.RESIGN }?.let { who(it, R.string.replay_gave_up_you, R.string.replay_gave_up, 0) } ?: ended(r)
        val slipped = r.done && !r.setup.battle && r.winner == me.opposite && r.faultsOf(me) == 0
        story.text = end + " \u00B7 " + getString(R.string.replay_points, r.points(me), r.points(me.opposite))
        val stopped = use?.savedOf(me) ?: 0; val plain = if (slipped) getString(R.string.replay_slipped) else how
        // Both on one line when they can be read there; else what the Shield did, the graph shows the rest.
        count.text = if (stopped == 0) plain else resources.getQuantityString(R.plurals.use_stopped, stopped, stopped).let { s -> "$plain \u00B7 $s".takeIf { t -> android.text.TextPaint(count.paint).apply { textSize = U.px(23) }.measureText(t) <= U.px(612) } ?: s }
        line.invalidate()
    }

    private fun fault(n: Int) = n in faults()
    private fun step(by: Int) { if (by > 0) { if (before) go(at, false) else go(at + 1) } else if (!before && fault(at)) go(at) else go(at - 1, false) }
    /** To the position after move [n]; [first]: at a mistake the position before it. */
    private fun go(n: Int, first: Boolean = true) {
        val r = game ?: return; val was = if (at < 0) 0 else shownAt; endShown(); learnPlate.visibility = View.GONE; at = n.coerceIn(0, r.last); before = first && fault(at)
        val m = if (at > 0) r.moves[at - 1] else null; val better = synchronized(r.faults) { r.faults[at] }?.takeIf { seen(at) }
        looking = false; answer = null; ask = if (before && open(at)) r.second(at) else null; finger = ask?.let { TryHand(it.before) }; board.fingers = if (ask == null) null else touch
        help.shown(r.positions[shownAt].fen, if (shownAt == was + 1 && !playing) r.moves[was] else null)
        board.show(r.positions[shownAt].fen, me == PieceColor.BLACK, listOfNotNull(m?.let { Triple(it.from, it.to, if (better != null) Meaning.DANGER.led else Status.LAST_MOVE.color) }, better?.takeIf { before && ask == null }?.let { Triple(it.from, it.to, Meaning.GOOD.led) }, if (ask == null) null else r.told[at]?.harm?.answer?.let { Triple(it.from, it.to, Meaning.HIS_MOVE.led) }))
        asked(); onward.off = !PlayOn.can(r, shownAt); tryOut.off = r.positions[shownAt].legalMoves.isEmpty(); back.off = at == 0; next.off = at == r.last && !before; line.at = at; line.invalidate(); say(); helping()
    }
    /** The words and the moves on the plate. */
    private fun say() {
        val r = game ?: return; val m = if (at > 0) r.moves[at - 1] else null; val better = synchronized(r.faults) { r.faults[at] }?.takeIf { seen(at) }; val l = faults(); val k = l.indexOf(at)
        which.text = if (!r.done) "\u2026" else if (l.isEmpty()) getString(R.string.replay_none) else if (k < 0) resources.getQuantityString(if (l.all { it in r.costly }) R.plurals.replay_costly_n else R.plurals.replay_faults_n, l.size, l.size) else getString(if (at in r.costly) R.string.replay_costly_which else R.string.replay_which, k + 1, l.size); which.invalidate()
        for ((key, w) in listOf(before1 to -1, after1 to 1)) { key.off = near(w) == null; val v = if (l.isEmpty()) View.INVISIBLE else View.VISIBLE; key.visibility = v; (key.tag as FaultArrow).let { it.visibility = v; it.alpha = if (key.off) 0.4f else 1f } }
        val a = ask; askPlate.visibility = if (a == null) View.GONE else View.VISIBLE
        // Gone past the question: the answer stays a secret.
        val secret = better != null && a == null && open(at); val full = better != null && a == null && !secret
        further?.visibility = if (full) View.VISIBLE else View.GONE
        if (learnPlate.visibility != View.VISIBLE) ideaNow(full)
        plate.visibility = if (full) View.VISIBLE else View.GONE; move.visibility = if (m == null || a != null || full) View.INVISIBLE else View.VISIBLE; note.visibility = if (a == null && !full) View.VISIBLE else View.INVISIBLE
        if (a != null) { val x = answer
            when {
                looking -> askPlate.show(getString(R.string.ask_title), Painted.CREAM, null, null, false, getString(R.string.ask_looking))
                x == null -> askPlate.show(getString(R.string.ask_title), Painted.CREAM, getString(R.string.end_played, "").trim(), a.played, false, r.told[at]?.harm?.let { MsgText.of(this, it.said) } ?: getString(if (training && boardUp) R.string.ask_board else R.string.ask_touch), AskPlate.Go.SHOW, AskPlate.Go.LATER.takeIf { list != null })
                x.good -> askPlate.show(getString(if (at in r.costly || x.more) R.string.ask_good else R.string.ask_great), GREEN, getString(R.string.ask_yours), x.move, true, x.why?.let(::reason).orEmpty(), AskPlate.Go.MORE, if (list != null) (if (more) AskPlate.Go.NEXT else AskPlate.Go.DONE) else AskPlate.Go.NEXT.takeIf { near(1) != null }, GREEN)
                else -> askPlate.show(getString(if (x.nearly) R.string.ask_nearly else R.string.ask_no), if (x.nearly) Painted.CREAM else ROSE, getString(if (x.reply == null) R.string.ask_yours else R.string.ask_then), x.reply ?: x.move, false, x.why?.let(::reason) ?: getString(R.string.ask_other), AskPlate.Go.AGAIN, AskPlate.Go.SHOW)
            }
            return
        }
        if (full) {
            val mine = r.mover(at) == me; val t = r.told[at]
            // The sentences speak to the player: at the other's mistake they would be wrong.
            plate.show(r.number(at), if (at in r.costly) getString(R.string.replay_costly) else if (mine) getString(R.string.replay_yours) else getString(R.string.replay_theirs, name(r.mover(at), at)).start(), if (mine) t?.lesson?.let { MsgText.of(this, it).substringAfter(": ").start() } ?: t?.harm?.let { MsgText.of(this, it.said) } else null,
                m!!, getString(if (mine) R.string.end_played else R.string.replay_played, "").trim(), better!!, if (!mine) "" else if (t == null) "\u2026" else t.why?.let(::reason).orEmpty(), if (mine) tips[at]?.let(::str) else null)
            return
        }
        if (m != null) { move.lead = "${r.number(at)}."; move.set(MoveLine.of(m), "move ${r.number(at)} ${m.uci}") }
        val cards = if (at < r.last) r.cards[at + 1] else null
        note.text = if (secret) getString(if (at in r.costly) R.string.replay_costly else R.string.replay_yours) else if (cards != null) getString(R.string.replay_card, cards.joinToString(", ") { (_, c) -> c.trimEnd('+').let { str("card_" + it) + c.drop(it.length) } }) else if (m == null) getString(R.string.replay_start) else if (use?.saved?.contains(at) == true) getString(R.string.use_saved) else if (at in r.good) getString(R.string.replay_good) else if (at == r.last) ended(r) else ""
        note.translationY = if (m == null) -U.px(52) else 0f; move.translationY = if (m != null && note.text.isEmpty()) U.px(24) else 0f
    }
    /** "why:fork" of [Why] or "bad:take:q" of [SecondTry] as a sentence. */
    private fun reason(s: String) = s.split(':').let { a -> MsgText.of(this, Msg(a[0] + "_" + a[1], a.drop(2).map { p -> "piece_the_$p" })) }
    private fun ended(r: Replay): String = str("replay_end_" + (r.reason.ifEmpty { "open" }))

    private val tick = object : Runnable { override fun run() { val r = game ?: return; if (!playing) return; if (at >= r.last && !before) { playing(false); return }; step(1); hand.postDelayed(this, if (before || fault(at) || r.cards[at + 1] != null) 2400 else 1200) } }
    private fun playing(on: Boolean) { if (game == null) return; playing = on; play.held = on; play.icon = if (on) null else "step_play"; play.label = if (on) getString(R.string.replay_stop) else null; play.labelSize = 46f; play.invalidate(); hand.removeCallbacks(tick); if (on) hand.postDelayed(tick, 500) }

    companion object {
        /** A low screen: where the keys begin. */
        private const val SIDE = 1534
        private const val ID = "id"; private const val WHO = "who"; private const val BOTH = "look_both"
        /** Between two moves of the better line. */
        private const val STEP = 1000L
        private const val AT = "at"; private const val LIST = "list"; private const val PLACE = "place"; private val GREEN = 0xFFA9D8B0.toInt(); private val ROSE = 0xFFF0A898.toInt()
        /** "game n": mistakes that are no question any more, for the end screen under this page. */
        val seen: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        /** [who]: the player whose page it was opened from; else the first of the people who played. */
        /** [at]: begins at this mistake. */
        fun open(c: Context, id: String, who: String? = null, at: Int = -1) = c.startActivity(Intent(c, ReplayActivity::class.java).putExtra(ID, id).putExtra(WHO, who).putExtra(AT, at))
        /** Number [place] of "Your mistakes" of [who], and the others after it. */
        fun one(c: Context, l: List<OpenMistakes.One>, place: Int, who: String) = c.startActivity(Intent(c, ReplayActivity::class.java).putExtra(ID, l[place].id).putExtra(WHO, who).putExtra(AT, l[place].n).putExtra(PLACE, place).putStringArrayListExtra(LIST, ArrayList(l.map { it.key })))
    }
}

/** A box to tick and its words. */
@SuppressLint("ViewConstructor")
private class Tick(c: Context, private val words: String, private var on: Boolean, private val set: (Boolean) -> Unit) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }; private val box = RectF(); private val path = Path()
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(c, true); color = U.BONE }
    init { isClickable = true; setOnClickListener { on = !on; invalidate(); set(on) } }
    override fun onDraw(c: Canvas) {
        val s = U.px(40); t.textSize = U.px(30); val room = width - s - U.px(30); val w = t.measureText(words); if (w > room) t.textSize *= room / w
        val x = (width - s - U.px(18) - t.measureText(words)) / 2; val y = height / 2f; box.set(x, y - s / 2, x + s, y + s / 2)
        p.style = Paint.Style.FILL; p.color = 0xFF14100C.toInt(); c.drawRoundRect(box, U.px(6), U.px(6), p); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(3); p.color = 0xFF9A7238.toInt(); c.drawRoundRect(box, U.px(6), U.px(6), p)
        if (on) { path.rewind(); path.moveTo(x + s * 0.24f, y + s * 0.02f); path.lineTo(x + s * 0.43f, y + s * 0.22f); path.lineTo(x + s * 0.77f, y - s * 0.2f); p.strokeWidth = U.px(6); p.color = Enamel.CREAM; c.drawPath(path, p) }
        c.drawText(words, x + s + U.px(18), y - (t.ascent() + t.descent()) / 2, t)
    }
}

/** On a key: to the mistake before or after this one. */
@SuppressLint("ViewConstructor")
private class FaultArrow(c: Context, private val way: Int) : View(c) {
    override fun onDraw(c: Canvas) { val y = height / 2f; val x = width / 2f; Enamel.step(c, if (way < 0) "step_back" else "step_next", x + way * U.px(32), y, U.px(38)); Enamel.sign(c, x - way * U.px(20), y, U.px(48), Meaning.DANGER.calm, cut = Enamel.Cut.CROSS) }
}

/** A big mistake in words and pictures: whose, why, the move that was played in red and the better one in green; a tap on that one plays it. */
@SuppressLint("ViewConstructor")
private class FaultPlate(context: Context, private val room: Boolean, private val tryIt: () -> Unit) : FrameLayout(context) {
    private fun words(size: Int, color: Int) = kitText(context, U.px(size), color, true).apply { gravity = Gravity.CENTER; maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(22), U.ipx(size), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
    private val sign = object : View(context) { override fun onDraw(c: Canvas) = Enamel.sign(c, width / 2f, height / 2f, U.px(46), Meaning.DANGER.calm, cut = Enamel.Cut.CROSS) }
    private val title = kitText(context, U.px(36), 0xFFF0A898.toInt(), true).apply { gravity = Gravity.CENTER_VERTICAL; maxLines = 1; contentDescription = "fault_title" }
    private val lesson = words(29, U.BONE).apply { contentDescription = "fault_lesson" }; private val why = words(28, 0xFFA9D8B0.toInt()).apply { contentDescription = "fault_why" }
    /** A card that spoke, or could have: gold, as the names of cards. */
    private val card = words(28, U.LIT).apply { contentDescription = "fault_card" }
    private val played = MoveLineView(context, 50f, "", Painted.CREAM, 31f, sign = Meaning.DANGER.screen); private val better = MoveLineView(context, 50f, context.getString(R.string.end_better, "").trim(), Painted.CREAM, 31f, sign = Meaning.GOOD.screen)
    private val key = FrameLayout(context).apply { background = PanelDrawable(corner = 0.6f); isClickable = true; contentDescription = "try_better"; setOnClickListener { tryIt() }
        addView(better, LayoutParams(-1, -1).apply { marginEnd = U.ipx(64) }); addView(object : View(context) { override fun onDraw(c: Canvas) = Enamel.step(c, "step_play", width / 2f, height / 2f, U.px(30)) }, LayoutParams(U.ipx(64), -1, Gravity.END)) }
    init {
        fun put(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
        val head = android.widget.LinearLayout(context).apply { gravity = Gravity.CENTER; addView(sign, android.widget.LinearLayout.LayoutParams(U.ipx(60), U.ipx(54))); addView(title, android.widget.LinearLayout.LayoutParams(-2, -1).apply { marginStart = U.ipx(8) }) }
        put(head, 16, 6, 648, 54); put(lesson, 38, 62, 604, 36); put(played, 16, 96, 648, 52); put(key, 40, 150, 600, 64); put(why, 38, 214, 604, 36); put(card, 38, if (room) 254 else 214, 604, 38)
    }
    fun show(n: Int, whose: String, said: String?, m: ChessMove, lead: String, b: ChessMove, reason: String, use: String?) {
        title.text = "$n. $whose"; lesson.text = Dots.show(said.orEmpty()); played.lead = lead; played.set(MoveLine.of(m), "move $n ${m.uci}"); better.set(MoveLine.of(b), "better ${b.uci}"); why.text = Dots.show(reason)
        // Without a line of its own it waits for the reason: to see the fork is the lesson, not to spend a card.
        card.text = use.orEmpty(); card.visibility = if (use == null || !room && reason.isNotEmpty()) View.GONE else View.VISIBLE
    }
}

/** The question at your own mistake, and what is said about an answer: a title, a move in pictures, one sentence and at most two keys. */
@SuppressLint("ViewConstructor")
private class AskPlate(context: Context, high: Int, private val go: (Go) -> Unit) : FrameLayout(context) {
    enum class Go(val text: Int, val desc: String) { SHOW(R.string.ask_show, "ask_show"), AGAIN(R.string.ask_again, "ask_again"), MORE(R.string.ask_more, "ask_more"), NEXT(R.string.ask_next, "ask_next"), LATER(R.string.ask_later, "ask_later"), DONE(R.string.done, "ask_done") }
    private class Title(c: Context) : View(c) { var text = ""; var ink = U.BONE; override fun onDraw(c: Canvas) = U.display(c, context, text, width / 2f, height / 2f, U.fit(context, text, U.px(44), width.toFloat()), ink) }
    private val title = Title(context); private val red = MoveLineView(context, 56f, "", Painted.CREAM, 33f, sign = Meaning.DANGER.screen); private val green = MoveLineView(context, 56f, "", Painted.CREAM, 33f, sign = Meaning.GOOD.screen)
    private val words = kitText(context, U.px(32), U.BONE, true).apply { gravity = Gravity.CENTER; maxLines = 1; contentDescription = "ask_words"; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(22), U.ipx(32), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
    private val keys = List(2) { Key(context, Key.Kind.SLATE, labelSize = 34f).apply { plain = true } }
    init {
        isClickable = true; contentDescription = "ask"; val gap = (high - 262) / 4
        fun put(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
        put(title, 104, 8 + gap, 472, 52); for (v in listOf(red, green)) put(v, 16, 62 + 2 * gap, 648, 58); put(words, 24, 122 + 2 * gap, 632, 44); for (k in keys) put(k, 0, 172 + 3 * gap, 300, 78)
    }
    fun show(head: String, ink: Int, lead: String?, m: ChessMove?, good: Boolean, said: String, one: Go? = null, two: Go? = null, tone: Int = U.BONE) {
        title.text = head.uppercase(); title.ink = ink; title.contentDescription = head; title.invalidate(); words.text = Dots.show(said); words.setTextColor(tone)
        for ((v, on) in listOf(red to !good, green to good)) { v.visibility = if (on && m != null) View.VISIBLE else View.INVISIBLE; if (on && m != null) { v.lead = lead.orEmpty(); v.set(MoveLine.of(m), "ask ${m.uci}") } }
        for ((k, g) in keys.zip(listOf(one, two))) { k.visibility = if (g == null) View.GONE else View.VISIBLE; if (g == null) continue; k.label = context.getString(g.text); k.contentDescription = g.desc; k.setOnClickListener { go(g) }; k.invalidate()
            (k.layoutParams as LayoutParams).let { it.leftMargin = U.ipx(if (two == null) 190 else if (g == one) 32 else 348); k.layoutParams = it } }
    }
}

/** What a word means, or what to look for: a title, one or two sentences with the colours of the board, and a key. It lies over the other plates. */
@SuppressLint("ViewConstructor")
private class LearnPlate(context: Context, high: Int, done: () -> Unit) : FrameLayout(context) {
    private var head = ""
    private val title = object : View(context) { override fun onDraw(c: Canvas) = U.display(c, context, head, width / 2f, height / 2f, U.fit(context, head, U.px(44), width.toFloat()), Painted.CREAM) }
    private val words = kitText(context, U.px(32), U.BONE, true).apply { gravity = Gravity.CENTER; maxLines = 3; contentDescription = "learn_words"; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(24), U.ipx(32), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
    init {
        background = PanelDrawable(); isClickable = true; contentDescription = "learn_plate"
        fun put(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
        put(title, 24, 10, 632, 52); put(words, 34, 62, 612, high - 152)
        put(Key(context, Key.Kind.SLATE, context.getString(R.string.learn_got_it), labelSize = 34f).apply { plain = true; contentDescription = "learn_done"; setOnClickListener { done() } }, 190, high - 90, 300, 78)
    }
    fun show(name: String, said: String) { head = name.uppercase(); title.contentDescription = name; title.invalidate(); words.text = Dots.show(said) }
}

/**
 * Who was better at every moment: the light part belongs to White, the dark part to Black, your own from below, as on the bar beside the opponent.
 * Your big mistakes are the numbered dots below it, the other's above it when he is asked for ([both]). Tap a dot, or drag along the line.
 */
@SuppressLint("ViewConstructor")
class GameLine(context: Context, private val r: Replay, private val black: Boolean) : View(context) {
    var at = 0; var both = false; /** The place, and whether a dot was tapped. */ var seek: (Int, Boolean) -> Unit = { _, _ -> }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val area = Path(); private val box = RectF()
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textSize = U.px(26); color = U.BONE }
    private val me = if (black) PieceColor.BLACK else PieceColor.WHITE
    /** Who each row of marks belongs to: his picture, as in the list of games; a guest is the king of his colour. */
    private fun face(c: PieceColor): android.graphics.Bitmap = r.setup[c == PieceColor.WHITE].let { s ->
        if (s.kind == PlayerKind.MAIA) U.raw(context, r.setup.boss(c == PieceColor.WHITE)!!.medal)!!
        else Players.load(context).of(s.who)?.let { PlayerPics.of(context, it.pic) } ?: android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888).also { b -> PieceArt.draw(Canvas(b), context, if (c == PieceColor.WHITE) 'K' else 'k', 60f, 60f, 104f) } }
    private val his = face(me.opposite); private val mine = face(me); private val whole = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    init { background = PanelDrawable(io.github.excusemi.dungeonchess.fx.ui21.Painted.Face.SOFT) }
    private val left get() = U.px(92); private val right get() = width - U.px(34)
    /** The middle of a row of dots, from the graph; a dot is as large as a finger can hit. */
    private val ROW = 36; private val DOT = 46
    private fun x(n: Int) = left + (right - left) * n / r.last.coerceAtLeast(1)
    private fun faults(c: PieceColor) = if (c != me && !both) emptyList() else synchronized(r.faults) { r.faults.keys.toList() }.filter { r.mover(it) == c }
    private val top get() = U.px(if (both) 78 else 22); private val bottom get() = height - U.px(82)
    private fun rowOf(c: PieceColor) = if (c == me) bottom + U.px(ROW) + U.px(4) else top - U.px(ROW) - U.px(4)
    /** Where the dots of [c] lie: under their moves, but never on each other. */
    private fun dots(c: PieceColor): List<Pair<Int, Float>> { val l = faults(c); if (l.isEmpty()) return emptyList()
        return l.zip(apart(l.map(::x), minOf(U.px(DOT + 12), (right - left) / l.size), left, right)) }

    /** Everything but the line of the moment, drawn once: while a finger drags, only that moves. Drawn afresh when more of the game is known. */
    private var still: android.graphics.Bitmap? = null; private var drawn: Any? = null
    override fun onDraw(c: Canvas) {
        val now = listOf(width, height, both, r.done, r.line.count { it != null }, synchronized(r.faults) { r.faults.size })
        if (now != drawn) { drawn = now; val b = still?.takeIf { it.width == width && it.height == height }?.apply { eraseColor(0) } ?: android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888); still = b; still(Canvas(b)) }
        c.drawBitmap(still!!, 0f, 0f, null)
        // Here we are.
        area.rewind(); area.moveTo(x(at), top - U.px(6)); area.lineTo(x(at), bottom + U.px(6)); Enamel.line(c, area, U.px(4.5f))
        for (s in listOf(me, me.opposite)) dots(s).firstOrNull { it.first == at }?.let { (_, px) -> p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = U.px(4); p.color = Enamel.CREAM; c.drawCircle(px, rowOf(s), U.px(DOT / 2f + 5), p) }
    }
    private fun still(c: Canvas) {
        val top = top; val bottom = bottom; val mid = (top + bottom) / 2
        fun y(n: Int): Float = bottom - (bottom - top) * r.side(n, me)!!.coerceIn(0.02f, 0.98f)
        val light = 0xFFE4DCC8.toInt(); val dark = 0xFF14161E.toInt()
        box.set(left, top, right, bottom); p.style = Paint.Style.FILL; p.color = -1; p.shader = shaded(if (black) light else dark, top, bottom); c.drawRect(box, p); p.shader = null
        val known = r.line.indexOfFirst { it == null }.let { if (it < 0) r.last else it - 1 }
        if (known >= 0) { area.rewind(); area.moveTo(x(0), bottom); for (n in 0..known) area.lineTo(x(n), y(n)); area.lineTo(x(known), bottom); area.close(); p.color = -1; p.shader = shaded(if (black) dark else light, top, bottom); c.drawPath(area, p); p.shader = null }
        if (known < r.last) { p.color = 0xFF3A3630.toInt(); c.drawRect(x(known.coerceAtLeast(0)), top, right, bottom, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0x708C7A58; c.drawLine(left, mid, right, mid, p); p.color = 0xFF8C7A58.toInt(); c.drawRect(box, p)
        // A row for each side that is looked at, there also when it is empty.
        for ((b, who) in listOf(his to me.opposite, mine to me)) { if (who != me && !both) continue
            val y = rowOf(who); val h = U.px(27); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0x8C000000.toInt(); c.drawLine(left, y, right, y, p); box.set(U.px(50) - h, y - h, U.px(50) + h, y + h); c.drawBitmap(b, null, box, whole)
            for ((n, px) in dots(who)) {
                // From its own place on the line to the dot.
                p.style = Paint.Style.STROKE; p.strokeWidth = U.px(3); p.color = Enamel.shade(Meaning.DANGER.calm, 0.1f); val edge = if (who == me) bottom else top; c.drawLine(x(n), edge, px, y, p)
                Enamel.sign(c, px, y, U.px(DOT), Meaning.DANGER.calm); val s = "${r.number(n)}"; t.textSize = U.px(if (s.length > 2) 19 else 25); t.color = Enamel.CREAM; t.textAlign = Paint.Align.CENTER; c.drawText(s, px, y - (t.ascent() + t.descent()) / 2, t) } }
    }
    /** One colour, a little lighter above than below. */
    private fun shaded(c: Int, top: Float, bottom: Float) = android.graphics.LinearGradient(0f, top, 0f, bottom, Enamel.shade(c, 0.05f), Enamel.shade(c, -0.12f), android.graphics.Shader.TileMode.CLAMP)

    private var onDot = false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            val hit = listOf(me, me.opposite).filter { if (it == me) e.y > bottom else e.y < top }.flatMap(::dots).minByOrNull { kotlin.math.abs(it.second - e.x) }?.takeIf { kotlin.math.abs(it.second - e.x) < U.px(36) }
            onDot = hit != null; if (hit != null) { seek(hit.first, true); return true }
        }
        if (!onDot && (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE)) (((e.x - left) / (right - left)).coerceIn(0f, 1f) * r.last + 0.5f).toInt().let { if (it != at) seek(it, false) }
        return true
    }

    companion object {
        /** [xs] (rising) moved as little as needed so that no two are nearer than [gap], within [lo] and [hi]. */
        fun apart(xs: List<Float>, gap: Float, lo: Float, hi: Float): List<Float> {
            val o = xs.toFloatArray(); for (i in 1 until o.size) o[i] = maxOf(o[i], o[i - 1] + gap)
            if (o.isNotEmpty() && o.last() > hi) { o[o.size - 1] = hi; for (i in o.size - 2 downTo 0) o[i] = minOf(o[i], o[i + 1] - gap) }
            if (o.isNotEmpty() && o[0] < lo) o[0] = lo
            return o.toList()
        }
    }
}
