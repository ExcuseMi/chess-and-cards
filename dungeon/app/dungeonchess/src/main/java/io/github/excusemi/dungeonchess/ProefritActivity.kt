package io.github.excusemi.dungeonchess

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.OtbConfig
import io.github.excusemi.evo.chesscore.OtbEvent
import io.github.excusemi.evo.chesscore.OtbGame
import io.github.excusemi.evo.chesscore.OtbPhase

/**
 * Proefrit (DESIGN 3, BUILD-SPEC 8.13): a short board check, step by step. Setup, castling both ways, en passant,
 * promotion, an illegal move, a take back, and per seat "Kan je dit lezen?" turned to that player. Each move to make
 * is lit in blue (lift) and blue (put); a step goes green when the board did it. Every step can be skipped.
 */
class ProefritActivity : androidx.appcompat.app.AppCompatActivity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(io.github.excusemi.dungeonchess.Look.fixedScale(base))

    private class Step(val title: Int, val moves: List<String> = emptyList(), val kind: String = "moves")

    private val steps = listOf(
        Step(R.string.proef_setup, kind = "setup"),
        Step(R.string.proef_castle_short, "e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 e1g1".split(' ')),
        Step(R.string.proef_castle_long, "d2d4 d7d5 b1c3 b8c6 c1f4 c8f5 d1d2 d8d7 e1c1".split(' ')),
        Step(R.string.proef_en_passant, "e2e4 a7a6 e4e5 d7d5 e5d6".split(' ')),
        Step(R.string.proef_promotion, "a2a4 b7b5 a4b5 a7a6 b5a6 c8b7 a6b7 b8c6 b7a8q".split(' ')),
        Step(R.string.proef_illegal, kind = "illegal"),
        Step(R.string.proef_takeback, listOf("e2e4"), kind = "takeback"),
        Step(R.string.proef_seat_white, kind = "seat_white"),
        Step(R.string.proef_seat_black, kind = "seat_black"),
    )
    private val done = BooleanArray(steps.size)
    private var index = 0
    private var next = 0
    private var game = newOtb()
    private lateinit var board: AidlBoard
    private lateinit var list: LinearLayout
    private lateinit var info: TextView
    private lateinit var overlay: FrameLayout
    private val main = Handler(Looper.getMainLooper())
    private val dp get() = resources.displayMetrics.density
    private val ticker = object : Runnable {
        override fun run() { handle(game.tick(SystemClock.uptimeMillis())); pushLeds(); main.postDelayed(this, if (light >= 0) 25 else 100) }
    }

    private fun newOtb() = OtbGame(OtbConfig(allowFlip = false, autoFlip = false, showLastMove = false, coach = false, flashPeriodMs = Long.MAX_VALUE, palette = Status.palette))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Look.immersive(this)
        overlay = FrameLayout(this)
        overlay.addView(io.github.excusemi.dungeonchess.fx.ui21.Scene(this, "bg_library", 0.45f), FrameLayout.LayoutParams(-1, -1))
        // v2.1 look: a dark panel, engraved title, Atkinson text, kit keys (ART-DIRECTION).
        val U = io.github.excusemi.dungeonchess.fx.ui21.U.also { it.init(this) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable()
            setPadding(U.ipx(30), U.ipx(28), U.ipx(30), U.ipx(30))
        }
        col.addView(io.github.excusemi.dungeonchess.fx.ui21.Engraved(this, (Texts.pick(this@ProefritActivity, "ui.settings.board_check") ?: getString(R.string.proef_title)).uppercase(), 56f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), LinearLayout.LayoutParams(-1, U.ipx(80)))
        info = io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U.px(32), U.BONE, bold = true).apply { setPadding(0, U.ipx(12), 0, U.ipx(16)) }
        col.addView(info)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        val keys = LinearLayout(this)
        keys.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.proef_skip), labelSize = 30f).apply { contentDescription = "proef_skip"; setOnClickListener { if (light >= 0) showLight(light + 1) else advance(false) } }, LinearLayout.LayoutParams(0, U.ipx(100), 1f))
        keys.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.close), labelSize = 30f).apply { setOnClickListener { finish() } }, LinearLayout.LayoutParams(0, U.ipx(100), 1f).apply { marginStart = U.ipx(16) })
        col.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.light_test), labelSize = 30f).apply { contentDescription = "light_test"; setOnClickListener { showLight(0) } },
            LinearLayout.LayoutParams(-1, U.ipx(100)).apply { topMargin = U.ipx(24) })
        col.addView(keys, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(24) })
        overlay.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(U.ipx(16), U.ipx(134), U.ipx(16), 0) })
        // Out of the light test first, then off the page.
        val sheets = Sheets(this) { if (light >= 0) showLight(LightTest.COUNT) else finish() }
        BackKey.add(overlay) { sheets.back() }
        setContentView(overlay)
        board = AidlBoard.create(this) { }
        board.brightness = getSharedPreferences("settings", MODE_PRIVATE).getFloat(Bright.KEY, Bright.DEFAULT).toDouble()
        render()
    }

    override fun onStart() {
        super.onStart()
        board.open()
        board.setPlacementListener { p, now -> main.post { handle(game.onBoardFen(p, now)); pushLeds() } }
        main.post(ticker)
    }

    override fun onStop() {
        main.removeCallbacks(ticker)
        board.setPlacementListener(null); board.leave()
        super.onStop()
    }

    override fun onDestroy() { board.close(); super.onDestroy() }

    private fun handle(events: List<OtbEvent>) {
        if (light >= 0) return
        val s = steps.getOrNull(index) ?: return
        for (e in events) when {
            e is OtbEvent.GameStarted && s.kind == "setup" -> advance(true)
            e is OtbEvent.GameStarted || e is OtbEvent.BoardSynced -> render()
            e is OtbEvent.MovePlayed && s.kind == "moves" -> {
                if (e.move.move.uci == s.moves.getOrNull(next)) { next++; if (next >= s.moves.size) advance(true) else render() }
                else { info.text = getString(R.string.proef_wrong, s.moves[next].take(2), s.moves[next].substring(2, 4)); game.takeBack(SystemClock.uptimeMillis()) }
            }
            e is OtbEvent.Illegal && s.kind == "illegal" -> { next = 1; info.text = getString(R.string.proef_put_back) }
            e is OtbEvent.IllegalCleared && s.kind == "illegal" && next == 1 -> advance(true)
            e is OtbEvent.MovePlayed && s.kind == "takeback" -> { next = 1; info.text = getString(R.string.proef_takeback_now) }
            e is OtbEvent.TakeBack && s.kind == "takeback" -> advance(true)
        }
        android.util.Log.i("DungeonQA", "proef step=$index next=$next events=${events.joinToString { it::class.simpleName ?: "" }}")
    }

    /** The light test ([LightTest]): one light at a time, so somebody can say which one is clean on the real board. */
    private var light = -1
    private var lightAt = 0L
    private fun showLight(n: Int) {
        light = if (n < LightTest.COUNT) n else -1; lightAt = SystemClock.uptimeMillis()
        android.util.Log.i("DungeonQA", "light_test $light")
        render()
        if (light >= 0) info.text = getString(R.string.light_ask, light + 1, LightTest.COUNT, resources.getStringArray(R.array.light_names)[light])
    }

    /** Next step; a new game for the move steps (the board goes back to the start position first). */
    private fun advance(ok: Boolean) {
        if (index < steps.size) done[index] = ok
        android.util.Log.i("DungeonQA", "proef done=$index ok=$ok")
        index++; next = 0
        val s = steps.getOrNull(index)
        if (s != null && s.kind != "setup" && !s.kind.startsWith("seat")) { game = newOtb(); game.newGame() }
        render()
    }

    private fun render() {
        list.removeAllViews()
        val U = io.github.excusemi.dungeonchess.fx.ui21.U
        for ((i, s) in steps.withIndex()) list.addView(io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U.px(30), if (done[i]) Meaning.GOOD.screen else if (i == index) U.LIT else U.DIM, bold = i == index).apply {
            text = (if (done[i]) "\u2714 " else if (i < index) "\u2013 " else if (i == index) "\u25B6 " else "   ") + getString(s.title)
            setPadding(0, U.ipx(4), 0, U.ipx(4))
        })
        overlay.findViewWithTag<View>("seat")?.let { overlay.removeView(it) }
        val s = steps.getOrNull(index)
        info.text = when {
            s == null -> getString(R.string.proef_all, done.count { it }, steps.size)
            s.kind == "setup" || game.phase == OtbPhase.SETUP || game.setupDifferences.isNotEmpty() -> getString(R.string.proef_set_start)
            s.kind == "moves" -> getString(R.string.proef_play, s.moves[next].take(2), s.moves[next].substring(2, 4))
            s.kind == "illegal" -> getString(R.string.proef_illegal_do)
            s.kind == "takeback" -> getString(if (next == 0) R.string.proef_takeback_play else R.string.proef_takeback_now)
            else -> getString(R.string.proef_seat_do)
        }
        if (s != null && s.kind.startsWith("seat")) {
            // "Kan je dit lezen?" turned to that seat (BUILD-SPEC 2: seats 0 and 180 are unverified on the Evo).
            val white = s.kind == "seat_white"
            val seat = if (white) 0 else NewGame.load(this).blackSeat
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable()
                setPadding(U.ipx(24), U.ipx(20), U.ipx(24), U.ipx(24))
            }
            card.addView(io.github.excusemi.dungeonchess.fx.ui21.Engraved(this, getString(R.string.proef_can_read).uppercase(), 48f, U.BONE), LinearLayout.LayoutParams(-1, U.ipx(80)))
            card.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD, getString(R.string.yes), labelSize = 48f).apply { contentDescription = "proef_yes"; setOnClickListener { advance(true) } },
                LinearLayout.LayoutParams(-1, U.ipx(110)).apply { topMargin = U.ipx(12) })
            val holder = RotateLayout(this, seat).apply { tag = "seat"; addView(card) }
            holder.post { val b = card.getChildAt(1); val pt = Look.toWindow(b, b.width / 2f, b.height / 2f); android.util.Log.i("DungeonQA", "proef yes ${pt.x.toInt()},${pt.y.toInt()}") }
            overlay.addView(holder, FrameLayout.LayoutParams(-1, -2, if (white) Gravity.BOTTOM else Gravity.TOP).apply { setMargins((40 * dp).toInt(), (40 * dp).toInt(), (40 * dp).toInt(), (40 * dp).toInt()) })
        }
    }

    /** The move to make: blue blink where to lift, blue steady where to put; else the game's own lights (setup). */
    private fun pushLeds() {
        val now = SystemClock.uptimeMillis()
        if (light >= 0) { board.show(LightTest.frame(light, now - lightAt), LightTest.quick(light)); return }
        val s = steps.getOrNull(index)
        val f = game.frame(now).colors.copyOf()
        val m = s?.moves?.getOrNull(next)
        if (s?.kind == "moves" && m != null && game.phase == OtbPhase.PLAYING && game.setupDifferences.isEmpty() && game.liftedPiece == null && game.illegal == null) {
            java.util.Arrays.fill(f, 0)
            if (LedTiming.on(now)) f[BoardFen.index(m.take(2))] = Status.BOT_TO.color
            f[BoardFen.index(m.substring(2, 4))] = Status.BOT_TO.color
        }
        board.setLeds(LedFrame(Status.animate(f, now)))
    }
}
