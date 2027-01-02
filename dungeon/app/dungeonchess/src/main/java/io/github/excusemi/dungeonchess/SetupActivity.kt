package io.github.excusemi.dungeonchess

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.EditText
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.Choose
import io.github.excusemi.dungeonchess.fx.ui21.ChoiceRow
import io.github.excusemi.dungeonchess.fx.ui21.Enamel
import io.github.excusemi.dungeonchess.fx.ui21.Engraved
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.LogoLetters
import io.github.excusemi.dungeonchess.fx.ui21.Spaced
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.Picture
import io.github.excusemi.dungeonchess.fx.ui21.Scene
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.evo.chesscore.PieceColor
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

const val EXTRA_SETUP = "setup"
const val EXTRA_AUTOPLAY = "autoplay"

fun Context.prefs() = getSharedPreferences("dungeon", Context.MODE_PRIVATE)
fun Context.rules(): Rules = Rules.parse(runCatching { assets.open("rules.json").use { it.readBytes().decodeToString() } }.getOrNull())

/**
 * Home and setup, v2.1 (art/mockups/v21_6_home.png, v21_4_setup.png, v21_4b_setup_more.png; UX-FLOW 3).
 * Home: PLAY opens the "Nieuw spel" dialog: everything about this one game, filled in with the last choices ([NewGame]),
 * and one Start key. "Meer" holds every value on its own page. Sound, legend and settings are pages too.
 */
class SetupActivity : AppCompatActivity() {
    private val ASK_BLUETOOTH = 7
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(io.github.excusemi.dungeonchess.Look.fixedScale(base))

    /** The choices of the "Nieuw spel" dialog; a game is made from them at Start. */
    private lateinit var ng: NewGame
    private lateinit var rules: Rules
    private var updateBox: FrameLayout? = null
    private lateinit var content: FrameLayout
    private lateinit var scene: FrameLayout
    private lateinit var root: FrameLayout; private var lowBack: View? = null
    private lateinit var sheets: Sheets
    private lateinit var update: UpdateDialog
    private var page = Page.HOME
    /** Opened from the menu of a running game: the same pages, from Settings, without starting another game. */
    private val inGame by lazy { intent.getBooleanExtra("in_game", false) }
    /** Opened from Look back: the same pages to choose who plays on from there. Nothing of it is remembered for the next new game. */
    private val from: PlayOn? get() = fromNow ?: PlayOn.parse(intent.getStringExtra(PLAY_ON)).also { fromNow = it }
    private var fromNow: PlayOn? = null
    private fun loaded() = if (from == null) NewGame.load(this) else Players.load(this).resolve(ng)
    /** The questions one after another, from PLAY; else the overview is open and one of them is asked again. */
    private var asking = false
    private val steps get() = listOf(Page.MODE, Page.OPPONENT, Page.SETUP)
    /** So many cards begin upgraded, by the slider. */
    private val ups get() = if (from != null || inGame || !ng.helping) 0 else rules.helpCount(ng.edge(Known.load(this), Pairs.load(this), rules).step, ng.hourglass)
    private fun backOf(p: Page): Page? = when {
        p in listOf(Page.MODE, Page.OPPONENT, Page.UPGRADES) && !asking -> if (from != null) Page.PLAY_ON else Page.SETUP
        p == Page.SETUP && asking -> steps[steps.size - 2]
        p == Page.PLAYERS -> playersBack
        !inGame -> p.back
        p == Page.SETTINGS || p == Page.BOOK -> null
        else -> if (p.back == Page.HOME) Page.SETTINGS else p.back
    }
    /** After an answer: the next question, or back to the overview. */
    private fun next(p: Page) = show(if (from != null) Page.PLAY_ON else if (asking) steps[steps.indexOf(p) + 1] else Page.SETUP)
    /** The page of the players: for whom a choice is made (1 or 2), where back leads to and where a choice goes on. */
    private var picking = 1
    private var playersBack = Page.HOME
    private var playersNext: () -> Unit = { show(Page.HOME) }
    private fun askPlayer(n: Int, back: Page, next: () -> Unit = { show(back) }) { picking = n; playersBack = back; playersNext = next; show(Page.PLAYERS) }
    private var board: AidlBoard? = null
    private var boardUp = false
    /** Looking for the board since then; the first seconds nothing is said, unless a tap asked for it. */
    private var lookFrom = 0L; private var askedBoard = false
    private var boardKey: BoardKey? = null; private var boardPlate: FrameLayout? = null; private var toldUp = 0L
    private val faces by lazy { io.github.excusemi.dungeonchess.fx.hand.CardFaces(this) }

    companion object {
        private const val PLAY_ON = "play_on"; private const val TO_FIND = "mistakes_to_find"
        /** From Look back: who plays on from there? */
        fun playOn(c: Context, p: PlayOn) = c.startActivity(Intent(c, SetupActivity::class.java).putExtra(PLAY_ON, p.json().toString()))
    }

    /** Every page, the page back leads to, and its key there: home shows a key for each page that names an icon. */
    enum class Page(val back: Page?, val icon: String? = null, val label: Int = 0) {
        HOME(null), MODE(HOME), OPPONENT(MODE), SETUP(HOME), UPGRADES(SETUP), MORE(SETUP), CLOCK(SETUP), LEGEND(HOME, "question", R.string.home_legend), LEGEND_CARDS(LEGEND), LEGEND_LIGHTS(LEGEND), SETTINGS(HOME, "gear", R.string.home_settings), PLAYERS(HOME),
        ABOUT(SETTINGS), LICENCES(ABOUT), BOOK(HOME), OPENING(BOOK), GAMES(HOME), IMPROVING(GAMES), PUZZLES(HOME), PUZZLE_KINDS(PUZZLES), PUZZLE_PAST(PUZZLES), MISTAKES(PUZZLES), PLAY_ON(null)
    }

    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); Look.refit(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        androidx.core.splashscreen.SplashScreen.Companion.run { installSplashScreen() }
        super.onCreate(savedInstanceState)
        rules = rules()
        io.github.excusemi.dungeonchess.fx.hand.CardInfo.let { i -> i.costs = CardType.entries.map { rules.cost(it) }.toIntArray(); i.rules = rules }
        val firstEver = !prefs().contains("newgame") && !prefs().contains("setup")
        ng = NewGame.load(this)
        from?.let { p -> ng = NewGame.parse(savedInstanceState?.getString("ng")) ?: Players.load(this).resolve(p.choices()); page = Page.PLAY_ON }
        // Automation: the setup as base64 JSON (adb cannot pass quotes easily).
        // Only in a debug build: this page can be opened by any app, and none of them may choose a game, its cards or its dice.
        if (BuildConfig.DEBUG) intent.getStringExtra("setup64")?.let { intent.putExtra(EXTRA_SETUP, String(android.util.Base64.decode(it, 0))) }
        val given = intent.takeIf { BuildConfig.DEBUG && savedInstanceState == null }?.getStringExtra(EXTRA_SETUP)?.let { GameSetup.parse(it).let { s -> s.preset?.let { p -> rules.apply(p, s) } ?: rules.quick(it, s) } }
        if (given != null) { ng = NewGame.from(given, ng).modern(); save() }
        if (given != null && intent.getBooleanExtra("start", false)) start(intent.getBooleanExtra(EXTRA_AUTOPLAY, false), given)
        else if (firstEver && given == null && savedInstanceState == null) {
            // Somebody new begins on the start page, with an easy opponent chosen (no guided game any more: owner, 2027-01-02).
            ng = NewGame.FIRST; save()
            // On a phone nobody knows yet whether there is a board: that comes first ([askWhere]).
            if (AidlBoard.air(this)) First.waits(this, true)
        }
        // Before the page is built: the home screen looks for an update at once.
        Updater.skipLan = intent.getBooleanExtra("skip_lan", false); Updater.testUrl = intent.getStringExtra("update_url")
        intent.getStringExtra("page")?.let { p -> runCatching { page = Page.valueOf(p.uppercase()) } }
        // After a change of language: the page it was made on.
        savedInstanceState?.let { b -> b.getString("page")?.let { p -> runCatching { page = Page.valueOf(p) } }; asking = b.getBoolean("asking"); picking = b.getInt("picking", 1)
            b.getString("back")?.let { p -> runCatching { playersBack = Page.valueOf(p) }; playersNext = { show(playersBack) } } }
        sheets = Sheets(this) { backOf(page)?.let(::show) ?: finish() }
        build()
        if (First.waits(this) && given == null && from == null && !inGame && page == Page.HOME) root.post { if (!isDestroyed) askWhere() }
    }
    /** The first start on a phone: where do you play? Closed without an answer it is asked again the next time. */
    private fun askWhere() { BoardChoice.ask(sheets, root, this, upNow(), back = { findBoard() }) { touch -> AidlBoard.touch(this, touch); First.waits(this, false); askedBoard = true; look() } }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("page", page.name); if (from != null) out.putString("ng", ng.toJson().toString()); out.putBoolean("asking", asking); out.putInt("picking", picking); out.putString("back", playersBack.name) }

    /** "Aanpassen" on the end screen comes back here with the dialog. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ng = NewGame.load(this)
        intent.getStringExtra("page")?.let { p -> runCatching { Page.valueOf(p.uppercase()).let { if (it == Page.HOME) asking = false; show(it) } } }
    }

    override fun onStart() {
        super.onStart()
        Updater.listener = { runOnUiThread { showUpdate() } }
        if (!inGame && from == null) Updater.check(applicationContext, manual = false)
        // The boss's first turn does not have to wait for the network then.
        content.postDelayed({ kotlin.concurrent.thread(name = "warm") { Engines.warm(applicationContext) } }, 500)
        update.resumed()
        askedBoard = false; findBoard()
        hand.post(guideTick)
        // Back from a game: the level may have been chosen there.
        ng = loaded()
        if (::content.isInitialized && (page == Page.HOME || page == Page.MISTAKES || page == Page.PUZZLES || page == Page.PUZZLE_PAST)) show(page)
    }

    /** Connects to the board, again after a tap on "no board found". */
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) { super.onRequestPermissionsResult(code, names, results); if (code == ASK_BLUETOOTH && AirWire.allowed(this)) findBoard() }
    private fun findBoard() {
        // Never the question of Android by itself: "Chessnut board" says what it is for ([BoardCheck]).
        board?.close(); boardUp = false; lookFrom = android.os.SystemClock.uptimeMillis()
        board = AidlBoard.create(this) { up -> runOnUiThread { if (boardUp && !up) { lookFrom = android.os.SystemClock.uptimeMillis(); askedBoard = false }; boardUp = up; showBoard() } }.also {
            it.brightness = getSharedPreferences("settings", MODE_PRIVATE).getFloat(Bright.KEY, Bright.DEFAULT).toDouble()
            it.setPlacementListener { p, now -> runOnUiThread { readBoard(p, now) } }; it.open()
        }
        showBoard()
    }

    // ---------- the board while the dialog is open: help with setting up ----------
    private val setUp = SetupLights()
    private var guideBox: FrameLayout? = null
    private var titleView: View? = null
    private val hand = android.os.Handler(android.os.Looper.getMainLooper())
    private val guideTick = object : Runnable { override fun run() { showGuide(); hand.postDelayed(this, 100) } }

    /** The brightness was changed: the board shows it for a moment. */
    private var brightAt = -10_000L
    private val sample = io.github.excusemi.evo.chesscore.LedFrame(IntArray(64).also { a -> listOf(Meaning.YOURS, Meaning.DANGER, Meaning.GOOD, Meaning.HIS_MOVE).forEachIndexed { i, c -> a[26 + i] = c.led; a[34 + i] = c.led } })

    /** The hidden picture of all colours is on ([Meaning.picture]); it ends with the page. */
    private var colours = false

    private fun showGuide() {
        val now = android.os.SystemClock.uptimeMillis()
        if (colours && page == Page.ABOUT) { board?.setLeds(io.github.excusemi.evo.chesscore.LedFrame(Meaning.picture)); return }
        openingPage?.takeIf { !inGame }?.let { board?.setLeds(it.lights(now)); return }
        if (now - brightAt < 4000) { board?.setLeds(sample); return }
        val here = page == Page.SETUP && !inGame && boardUp && board !is TouchBoard && !ng.freestyle; val c = setUp.lights(now)
        val s = setUp.step?.takeIf { here }
        val on = s != null && !s.done
        guideBox?.let { b -> b.visibility = if (on) View.VISIBLE else View.GONE; if (on) (b.getChildAt(0) as SetPiecesView).show(s!!, setUp.on) }
        titleView?.visibility = if (on) View.INVISIBLE else View.VISIBLE
        board?.setLeds(io.github.excusemi.evo.chesscore.LedFrame(if (on) c else IntArray(64)))
    }

    private fun readBoard(p: String, now: Long) {
        // On the screen there is nothing to set up: the drawn board still holds the last game (owner, 2027-01-02).
        if (inGame || board is TouchBoard) return
        bookPage?.board(p); openingPage?.board(p)
        if (setUp.read(p, now, page == Page.SETUP)) io.github.excusemi.dungeonchess.fx.sound.SoundEngine.event(Ev.SETUP_DONE)
    }

    override fun onStop() { hand.removeCallbacks(guideTick); setUp.forget(); Updater.listener = null; board?.close(); board = null; boardUp = false; super.onStop() }

    private fun save() { if (from == null) NewGame.save(this, ng) }

    private fun resume(r: org.json.JSONObject) {
        val i = Intent(this, GameActivity::class.java).putExtra(EXTRA_SETUP, r.getJSONObject("setup").toString()).putExtra("resume_fen", r.getString("fen"))
            .putExtra("resume_state", r.optJSONObject("state")?.toString()).putExtra("resume_id", r.optString("id"))
        startActivity(i)
    }

    private fun start(autoplay: Boolean, setup: GameSetup = ng.build(rules).stronger(this, ng)) {
        save(); First.waits(this, false)
        val i = Intent(this, GameActivity::class.java).putExtra(EXTRA_SETUP, (if (setup.foe.isEmpty()) setup.drawn(kotlin.random.Random.Default) else setup).toJson().toString()).putExtra(EXTRA_AUTOPLAY, autoplay)
        // Test and demo hooks pass through (emulator runs).
        if (BuildConfig.DEBUG) {
            for (k in listOf("demo_hand", "demo_hand_black", "demo_rolls", "demo_mood", "resume_fen")) intent.getStringExtra(k)?.let { i.putExtra(k, it) }
            intent.getIntExtra("demo_sleep", 0).let { if (it > 0) i.putExtra("demo_sleep", it) }
            for (k in listOf("demo_bot_card", "placeholder_fx")) if (intent.getBooleanExtra(k, false)) i.putExtra(k, true)
        }
        startActivity(i)
    }

    private fun build() {
        Look.immersive(this)
        U.init(this)
        root = FrameLayout(this)
        scene = FrameLayout(this); root.addView(scene, FrameLayout.LayoutParams(-1, -1))
        sparks = io.github.excusemi.dungeonchess.fx.fire.Sparks(this, "bg_start")
        content = PullDown(this, { page == Page.HOME && !inGame && !sheets.open }) { update.check() }.apply { clipChildren = false }
        root.addView(Look.page(this, content), FrameLayout.LayoutParams(-1, -1)); lowBack = if (Look.low(this)) BackKey.add(root) { sheets.back() } else null
        setContentView(root)
        // Before the first page: home shows whether there is a newer version.
        update = UpdateDialog(this, sheets, root)
        show(page)
    }

    private val swipe by lazy { BackSwipe(U.px(70), U.px(150)) { sheets.back() } }
    private lateinit var sparks: io.github.excusemi.dungeonchess.fx.fire.Sparks
    /** Only on the main page, with nothing over it, and not where there is something to tap. */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (::sparks.isInitialized) { val o = IntArray(2); sparks.getLocationInWindow(o); val m = android.view.MotionEvent.obtain(e); m.offsetLocation(-o[0].toFloat(), -o[1].toFloat())
            sparks.touch(m, page == Page.HOME && !inGame && !sheets.open && !taps(content, e.x.toInt(), e.y.toInt())); m.recycle() }
        return swipe.touch(e, { ::sheets.isInitialized && (inGame || sheets.open || backOf(page) != null) }) { super.dispatchTouchEvent(it) }
    }
    private fun taps(v: View, x: Int, y: Int): Boolean { val r = android.graphics.Rect(); if (v.visibility != View.VISIBLE || !v.getGlobalVisibleRect(r) || !r.contains(x, y)) return false
        return v.isClickable || v is android.view.ViewGroup && (0 until v.childCount).any { taps(v.getChildAt(it), x, y) } }

    private fun show(p: Page) {
        if (p == Page.SETUP && page != p) setUp.arrive()
        if (p != Page.HOME) sparks.gone(); page = p; peopleNow = null; colours = false; LedLog.note(System.currentTimeMillis(), "page ${p.name.lowercase()}")
        content.removeAllViews()
        // One painted place per kind of page: the gate, the corridor to choose, the library for the rest.
        val (place, light) = when (p) { Page.HOME -> "bg_start" to 0.95f; Page.MODE, Page.OPPONENT, Page.UPGRADES -> "bg_choose" to 0.62f; Page.SETUP, Page.MORE, Page.CLOCK, Page.IMPROVING, Page.PLAY_ON -> "bg_choose" to 0.45f; Page.BOOK, Page.OPENING -> "bg_book" to 0.95f; else -> "bg_library" to 0.55f }
        if (scene.tag != "$place$light") { scene.tag = "$place$light"; scene.removeAllViews(); scene.addView(Scene(this, place, light), FrameLayout.LayoutParams(-1, -1)) }
        bookPage = null; openingPage = null; updateBox = null; boardKey = null; boardPlate = null; guideBox = null; titleView = null
        when (p) {
            Page.HOME -> home()
            Page.MODE -> modePage()
            Page.OPPONENT -> opponentPage()
            Page.UPGRADES -> upgradesPage()
            Page.SETUP -> setupSheet()
            Page.MORE -> more()
            Page.CLOCK -> clockPage()
            Page.SETTINGS -> settingsPage()
            Page.LEGEND, Page.LEGEND_CARDS, Page.LEGEND_LIGHTS -> legendPage(p)
            Page.PLAYERS -> playersPage()
            Page.ABOUT -> aboutPage()
            Page.LICENCES -> licencePage()
            Page.BOOK -> bookPage()
            Page.OPENING -> openingPage()
            Page.GAMES -> gamesPage()
            Page.IMPROVING -> improvingPage()
            Page.MISTAKES -> mistakesPage()
            Page.PUZZLES -> puzzlesPage()
            Page.PUZZLE_KINDS -> kindsPage()
            Page.PUZZLE_PAST -> puzzlePastPage()
            Page.PLAY_ON -> playOnPage()
        }
        // The same place on every page, also on home (there it leaves the app).
        // On a low screen the page scrolls under it.
        if (lowBack == null) BackKey.add(content) { sheets.back() } else generateSequence(content.parent) { it.parent }.firstNotNullOfOrNull { it as? ScrollView }?.scrollTo(0, 0)
    }

    // ---------- small layout helpers (mockup px: 1 px = 1 dp on the Evo) ----------
    private fun lp(w: Int, h: Int) = FrameLayout.LayoutParams(if (w > 0) U.ipx(w) else w, if (h > 0) U.ipx(h) else h)
    private fun at(host: FrameLayout, v: View, x: Int, y: Int, w: Int, h: Int) = host.addView(v, lp(w, h).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    private fun text(size: Int, color: Int = U.BONE, bold: Boolean = false) = io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U.px(size), color, bold)
    private fun s(id: String) = str(id)

    // ---------- the choices ----------
    /** A choice in the dialog: remembered at once, and the page shows it. */
    private fun choose(n: NewGame) { ng = n; save(); show(page) }
    private fun foe() = from?.boss(ng) ?: Boss.of(ng.level)
    private fun nameOf(player: Int): String = when {
        player == 2 && !ng.two -> foe().label(this)
        else -> (if (player == 1) ng.name1 else ng.name2).ifEmpty { if (ng.two) getString(R.string.player_n, player) else getString(R.string.you) }
    }
    private fun modeName(m: Mode) = s("mode_" + m.name.lowercase())

    // ---------- Home (v21_6) ----------
    private fun home() {
        // A phone: the same page, closer together, so that the plate about the board and the newer version still fit.
        val host = content; val ph = PhoneTable.page(this); val less = ph?.let { ((1560 - it).coerceAtLeast(0) + 6) / 7 } ?: 0; val row = if (ph == null) 116 else 100 - less; val gap = if (ph == null) 12 else 8
        // The line under the name needs its own room; a short phone does without it.
        val under = getString(R.string.app_line); val drop = if (ph != null && ph >= 1500 && under.isNotEmpty()) 34 else 0
        // The stone floor as dark as the rest.
        at(host, View(this).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0xB0060810.toInt(), 0xD8060810.toInt())) }, 0, 1480, 720, 440)
        // Over the dark floor, under every key and letter.
        (sparks.parent as? ViewGroup)?.removeView(sparks); host.addView(sparks, FrameLayout.LayoutParams(-1, -1))
        at(host, android.widget.ImageView(this).apply { setImageResource(R.drawable.logo_fan); contentDescription = "logo" }, 50, 90, 620, 388)
        at(host, LogoLetters(this).apply { contentDescription = "title" }, 0, 440, 720, 280)
        // In English it would only say the name again.
        if (under.isNotEmpty() && (ph == null || drop > 0)) at(host, Spaced(this, under.uppercase(), 24f, 0xFFD9A866.toInt(), 420f), 60, 702, 600, 40)
        val play = Key(this, Key.Kind.GOLD, getString(R.string.zoom_play), labelSize = 80f).apply {
            contentDescription = "play"; setOnClickListener { asking = true; show(Page.MODE) }
        }
        at(host, play, 60, if (ph == null) 966 else 862 - less + drop, 600, if (ph == null) 190 else 148 - less)
        val me = people.of(ng.who1)
        at(host, plate(me, if (me == null && people.list.isEmpty()) getString(R.string.who_plays) else null, getString(if (me == null && people.list.isEmpty()) R.string.player_first else R.string.player_change)).apply {
            contentDescription = "player"; setOnClickListener { askPlayer(1, Page.HOME) } }, 60, if (ph == null) 798 else 714 + drop, 600, if (ph == null) 146 else 140 - less)
        // Four keys alike: one width, the signs under each other and the words too, in one size.
        val four = Page.entries.filter { it.back == Page.HOME && it.icon != null }.map { getString(it.label) } + getString(R.string.games_short) + getString(R.string.book_short)
        val letters = four.minOf { U.fit(this, it.uppercase(), U.px(36), U.px(294 - Key.SIGN - 44 - Key.GAP - 16)) } / U.px(1)
        fun small(t: String, sign: String?) = Key(this, Key.Kind.SLATE, t, sign, labelSize = letters, iconSize = 42f).apply { leftAligned = true; slot = 44 }
        var y = if (ph == null) 1178 else 1020 - 2 * less + drop
        // A game to go on with and the puzzles share one row: below them there is no room for another.
        val open = Saved.of(this, ng.who1)
        open?.let { r -> at(host, Key(this, Key.Kind.SLATE, getString(R.string.resume_short), labelSize = 32f).apply { contentDescription = "resume"; setOnClickListener { resume(r) } }, 60, y, 294, if (ph == null) 108 else row) }
        at(host, Key(this, Key.Kind.SLATE, getString(R.string.puzzles_title), labelSize = 36f).apply { contentDescription = "puzzles"; setOnClickListener { show(Page.PUZZLES) } }, if (open != null) 366 else 60, y, if (open != null) 294 else 600, if (ph == null) 108 else row)
        y += if (ph == null) 126 else row + gap
        // The other pages, side by side.
        for ((i, p) in Page.entries.filter { it.back == Page.HOME && it.icon != null }.withIndex()) at(host, small(getString(p.label), p.icon).apply {
            contentDescription = p.name.lowercase(); setOnClickListener { show(p) }
        }, 60 + i * 306, y, 294, row)
        y += row + gap
        at(host, small(getString(R.string.games_short), "list").apply { contentDescription = "games"; setOnClickListener { show(Page.GAMES) } }, 60, y, 294, row)
        at(host, small(getString(R.string.book_short), "book").apply { contentDescription = "opening_book"; setOnClickListener { BookPage.forget(); show(Page.BOOK) } }, 366, y, 294, row)
        y += row + gap
        // The board: a key as large as "back" on the other side; only when it is not there a plate says so.
        val find = { BoardChoice.ask(sheets, root, this, upNow(), back = { findBoard() }) { touch -> AidlBoard.touch(this, touch); askedBoard = true; look() } }
        boardKey = BoardKey(this).also { k -> k.setOnClickListener { find() }; at(host, k, 720 - BackKey.X - BackKey.W, BackKey.Y, BackKey.W, BackKey.H) }
        boardPlate = FrameLayout(this).also { p -> p.background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(); p.setOnClickListener { find() }; at(host, p, 60, y, 600, if (ph == null) 108 else row) }
        showBoard()
        // As wide as PLAY, to be tapped anywhere.
        val ub = FrameLayout(this); updateBox = ub
        at(host, ub, 60, y + (if (ph == null) 108 else row) + gap, 600, if (ph == null) 108 else row); showUpdate()
        Updater.check(applicationContext, manual = false)
        // A low screen: the name and PLAY at one look, without the cards above it.
        if (Look.low(this)) for (i in 0 until host.childCount) host.getChildAt(i).let { v -> if (v.contentDescription == "logo") v.visibility = View.GONE else if (v !== boardKey && v !== sparks) (v.layoutParams as FrameLayout.LayoutParams).topMargin -= U.ipx(436) }
        // Numbers from before there were players: asked once, by itself; after that they wait on the page of the players.
        if (!people.asked && old() != null && !sheets.open) { people.asked = true; Players.save(this, people); askOld() }
    }

    /** The player, how it went ([CourseView]) and his games, the last one first; a tap looks back at one. */
    private fun gamesPage() {
        pageFrame(getString(R.string.games_title), null, top = 150)
        val into = rows; val who = ng.who1; val dir = java.io.File(filesDir, "replays")
        Tape.writer.execute {
            val l = Replay.games(dir, who); val past = PastBook.open(this).of(who).filter { it.real }
            runOnUiThread { if (!isDestroyed && page == Page.GAMES && rows === into) gamesOf(who, l, past) }
        }
    }
    /** How many of "Your mistakes" are left, by player, as last counted; kept, so that home does not jump when it opens. */
    private val toFind: MutableMap<String, Int> by lazy { HashMap<String, Int>().also { m -> runCatching { org.json.JSONObject(prefs().getString(TO_FIND, "{}")!!).let { o -> for (k in o.keys()) m[k] = o.getInt(k) } } } }
    private fun counted(who: String, n: Int): Boolean { if ((toFind[who] ?: 0) == n) return false; toFind[who] = n; prefs().edit().putString(TO_FIND, org.json.JSONObject(toFind.toMap()).toString()).apply(); return true }
    private fun countMistakes() {
        val who = ng.who1; val dir = java.io.File(filesDir, "replays")
        Tape.writer.execute { val n = OpenMistakes.of(dir, who, Stockfish.which(this)).size; runOnUiThread { if (!isDestroyed && counted(who, n) && page == Page.PUZZLES && ng.who1 == who && !sheets.open) show(Page.PUZZLES) } }
    }
    /** Puzzles (owner 2027-01-02): one at his level, his own mistakes, or one kind to practise. */
    private fun puzzlesPage() {
        pageFrame(getString(R.string.puzzles_title), null, top = 130)
        val into = rows; val who = ng.who1; val state = PuzzleState.load(this, who); countMistakes()
        fun add(v: View, h: Int, top: Int = 14) = into.addView(v, LinearLayout.LayoutParams(U.ipx(680), U.ipx(h)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(top) })
        add(FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "puzzle_level"; isClickable = true; setOnClickListener { show(Page.PUZZLE_PAST) }
            at(this, text(32, U.BONE, bold = true).apply { text = getString(R.string.puzzle_level); maxLines = 1 }, 32, 18, 440, 46)
            at(this, text(27, U.DIM).apply { text = if (who.isEmpty()) getString(R.string.puzzle_guest) else if (state.solved == 0) getString(R.string.puzzle_follows) else resources.getQuantityString(R.plurals.puzzle_solved, state.solved, state.solved); maxLines = 1 }, 32, 64, 440, 42)
            at(this, Engraved(this@SetupActivity, "${state.level}", 56f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), 456, 20, 160, 84)
            at(this, object : View(context) { override fun onDraw(c: Canvas) = Enamel.step(c, "step_next", width / 2f, height / 2f, U.px(34)) }, 618, 31, 50, 60) }, 122, 8)
        add(Key(this, Key.Kind.GOLD, getString(R.string.puzzle_solve), labelSize = 60f).apply { contentDescription = "puzzle_solve"; setOnClickListener { PuzzleActivity.open(this@SetupActivity, who, null) } }, 150)
        val left = toFind[who] ?: 0
        add(Key(this, Key.Kind.SLATE, getString(R.string.mistakes_title) + if (left > 0) " \u00B7 " + getString(R.string.mistakes_to_find, left) else "", labelSize = 36f).apply { plain = true; leftAligned = true; rightIcon = "next"; contentDescription = "mistakes"; setOnClickListener { show(Page.MISTAKES) } }, 104)
        into.addView(text(32, U.LIT, bold = true).apply { text = getString(R.string.puzzle_practise) }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(U.ipx(32), U.ipx(26), U.ipx(20), U.ipx(2)) })
        tiles(into, Kind.PAGE)
        add(Key(this, Key.Kind.SLATE, getString(R.string.puzzle_more_kinds), labelSize = 36f).apply { plain = true; leftAligned = true; rightIcon = "next"; contentDescription = "more_kinds"; setOnClickListener { show(Page.PUZZLE_KINDS) } }, 104)
        into.addView(text(27, U.DIM).apply { text = getString(R.string.puzzle_from); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(U.ipx(30), U.ipx(24), U.ipx(30), 0) })
    }
    private fun kindsPage() { pageFrame(getString(R.string.puzzle_more_kinds), null, top = 130); tiles(rows, Kind.MORE) }
    /** How the puzzles went (owner 2027-01-02): his level, what he is good at, everybody of this device and his last ones. */
    private fun puzzlePastPage() {
        pageFrame(getString(R.string.puzzles_past), null, top = 130)
        val into = rows; val who = ng.who1; val state = PuzzleState.load(this, who)
        fun add(v: View, h: Int, top: Int = 14) = into.addView(v, LinearLayout.LayoutParams(U.ipx(680), U.ipx(h)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(top) })
        fun head(id: Int) = into.addView(text(32, U.LIT, bold = true).apply { text = getString(id) }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(U.ipx(32), U.ipx(26), U.ipx(20), U.ipx(2)) })
        fun say(id: Int) = into.addView(text(30, U.BONE).apply { text = getString(id); gravity = Gravity.CENTER; contentDescription = "hint" }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(U.ipx(40), U.ipx(20), U.ipx(40), U.ipx(6)) })
        if (state.log.isEmpty()) { say(R.string.puzzles_past_none); return }
        add(PuzzleLine(this, state.line(), PlayerPics.of(this, people.of(who)?.pic)), 330, 8)
        add(FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "puzzle_counts"
            for ((i, x) in listOf(R.string.puzzles_level to state.level, R.string.puzzles_solved to state.solved, R.string.puzzles_missed to state.wrong).withIndex()) {
                at(this, Engraved(this@SetupActivity, "${x.second}", 52f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), 16 + i * 216, 14, 216, 70)
                at(this, text(27, U.DIM).apply { text = getString(x.first); gravity = Gravity.CENTER; maxLines = 1 }, 16 + i * 216, 82, 216, 40) } }, 138)
        val all = PuzzleState.board(this)
        if (all.size > 1) { head(R.string.puzzles_board); for ((i, x) in all.withIndex()) add(FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "puzzle_rank_$i"
            at(this, text(36, if (x.first.id == who) U.LIT else U.DIM, bold = true).apply { text = "${i + 1}"; gravity = Gravity.CENTER }, 16, 0, 60, 100)
            at(this, android.widget.ImageView(context).apply { setImageBitmap(PlayerPics.of(context, x.first.pic)) }, 84, 14, 72, 72)
            at(this, text(34, U.BONE, bold = true).apply { text = x.first.name; gravity = Gravity.CENTER_VERTICAL; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, 176, 0, 300, 100)
            at(this, Engraved(this@SetupActivity, "${x.second.level}", 46f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), 490, 12, 170, 76) }, 100, if (i == 0) 10 else 8) }
        head(R.string.puzzles_kinds); val l = state.strength()
        if (l.isEmpty()) say(R.string.puzzles_kinds_none) else { say(R.string.puzzles_kinds_line); tiles(into, l.map { it.first }, l.toMap()) }
        head(R.string.puzzles_last)
        val last = state.log.asReversed().take(20)
        Tape.writer.execute { val found = last.map { x -> x to PuzzleState.book(this, PuzzleState.band(x.of)).firstOrNull { it.id == x.id }?.let { runCatching { PuzzleRun(it) }.getOrNull() } }
            runOnUiThread { if (!isDestroyed && page == Page.PUZZLE_PAST && rows === into) found.forEachIndexed { i, (x, r) -> if (r != null) add(puzzleRow(x, r).apply { contentDescription = "puzzle_$i"; setOnClickListener { PuzzleActivity.again(this@SetupActivity, who, x) } }, 190, 12) } } }
    }
    /** What kind a missed one was stays a secret: it comes back. */
    private fun puzzleRow(x: PuzzleState.Past, r: PuzzleRun) = FrameLayout(this).apply row@{
        background = PanelDrawable(); isClickable = true
        at(this, BoardView(context).apply { show(r.now.fen, r.me == io.github.excusemi.evo.chesscore.PieceColor.BLACK); edge = false }, 20, 15, 160, 160)
        at(this, text(36, U.BONE, bold = true).apply { text = if (x.good) s("kind_" + (r.puzzle.kind?.key ?: "none")).replace("-\n", "") else getString(R.string.puzzles_try); maxLines = 1; gravity = Gravity.BOTTOM; ellipsize = android.text.TextUtils.TruncateAt.END }, 206, 20, 330, 66)
        at(this, text(29, U.DIM).apply { text = getString(R.string.puzzles_of, x.of) + " \u00B7 " + day(x.time); maxLines = 1 }, 206, 94, 340, 44)
        at(this, object : View(context) { override fun onDraw(c: Canvas) = Enamel.sign(c, width / 2f, height / 2f, U.px(70), (if (x.good) Meaning.GOOD else Meaning.DANGER).calm, cut = if (x.good) Enamel.Cut.CHECK else Enamel.Cut.CROSS) }, 556, 45, 100, 100)
        addView(View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setOnClickListener { this@row.performClick() } }, FrameLayout.LayoutParams(-1, -1))
    }
    private fun tiles(into: LinearLayout, l: List<Kind>, per: Map<Kind, Int> = emptyMap()) { for (three in l.chunked(3)) into.addView(LinearLayout(this).apply { for ((i, k) in three.withIndex()) addView(KindTile(this@SetupActivity, k, per[k]?.let { "$it %" }).apply { setOnClickListener { PuzzleActivity.open(this@SetupActivity, ng.who1, k) } }, LinearLayout.LayoutParams(U.ipx(216), U.ipx(if (per.isEmpty()) 288 else 328)).apply { leftMargin = U.ipx(if (i == 0) 20 else 16) }) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(14) }) }
    /** "Your mistakes" ([OpenMistakes]): each with its board and the game it was in, but not what was wrong. */
    private fun mistakesPage() {
        pageFrame(getString(R.string.mistakes_title), null, top = 150)
        val into = rows; val who = ng.who1; val dir = java.io.File(filesDir, "replays")
        Tape.writer.execute { val l = OpenMistakes.of(dir, who, Stockfish.which(this)); runOnUiThread { if (!isDestroyed && page == Page.MISTAKES && rows === into) { counted(who, l.size)
            into.addView(text(32, U.BONE, bold = true).apply { text = if (l.isEmpty()) getString(R.string.mistakes_none) else getString(R.string.mistakes_line); gravity = Gravity.CENTER; contentDescription = "hint" }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(U.ipx(40), U.ipx(if (l.isEmpty()) 60 else 12), U.ipx(40), U.ipx(8)) })
            l.forEachIndexed { i, m -> into.addView(mistakeRow(m).apply { contentDescription = "mistake_$i"; setOnClickListener { ReplayActivity.one(this@SetupActivity, l, i, who) } }, LinearLayout.LayoutParams(U.ipx(680), U.ipx(272)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(12) }) }
        } } }
    }
    private fun mistakeRow(m: OpenMistakes.One) = FrameLayout(this).apply row@{
        background = PanelDrawable(); isClickable = true
        at(this, BoardView(context).apply { show(m.fen, !m.white, listOf(Triple(m.from, m.to, Meaning.DANGER.led))); edge = false }, 24, 21, 230, 230)
        at(this, text(38, U.BONE, bold = true).apply { text = getString(R.string.mistakes_against, m.setup.nameOf(context, !m.white)); maxLines = 2; gravity = Gravity.BOTTOM; ellipsize = android.text.TextUtils.TruncateAt.END }, 284, 24, 320, 106)
        at(this, text(32, U.DIM, bold = true).apply { text = getString(R.string.mistakes_move, m.number) }, 284, 140, 320, 48)
        at(this, object : View(context) { override fun onDraw(c: Canvas) = Enamel.step(c, "step_next", width / 2f, height / 2f, U.px(34)) }, 610, 106, 50, 60)
        // The small board is a picture here, not something to tap.
        addView(View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setOnClickListener { this@row.performClick() } }, FrameLayout.LayoutParams(-1, -1))
    }
    /** The kind of game chosen on the page of the games; null: the last one played. */
    private var improvingOf: Mode? = null
    /** "Am I improving?" ([ImprovingView]). */
    private fun improvingPage() {
        pageFrame(getString(R.string.improving), null)
        val into = rows; val who = ng.who1
        Tape.writer.execute {
            FactBook.gather(this); val past = PastBook.open(this).of(who).filter { it.real }; val m = improvingOf ?: past.lastOrNull()?.mode ?: Mode.ALLIES
            val stats = Stats(FactBook.open(this).of(who).filter { it.mode == m })
            runOnUiThread { if (!isDestroyed && page == Page.IMPROVING && rows === into) {
                val p = Ratings.load(this).of(who); val now = p?.get(m)?.takeIf { it.games > 0 }
                into.addView(ImprovingView(this, now?.let { Climb(it.value, p.begun(m).value) }, PlayerPics.of(this, people.of(who)?.pic), stats) { k ->
                    sheets.dialog(root, null, str("stats_what_$k"), listOf(Sheets.Choice(getString(R.string.done), "stats_done", Key.Kind.GOLD) {})) }, LinearLayout.LayoutParams(-1, -2))
            } }
        }
    }
    private fun gamesOf(who: String, tapes: List<Pair<org.json.JSONObject, GameSetup>>, past: List<Past>) {
        val me = people.of(who); val into = rows
        val modes = past.asReversed().map { it.mode }.distinct(); var mode = modes.firstOrNull(); var zoom = Course.Zoom.GAMES
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        into.addView(top, LinearLayout.LayoutParams(-1, -2)); into.addView(list, LinearLayout.LayoutParams(-1, -2))
        // Every game once, also one whose tape has gone.
        val taped = tapes.map { it.first.optString("id") }.toSet()
        val every: List<Triple<Long, String, () -> View>> = (tapes.map { (o, s) -> Triple(o.optLong("started"), o.optString("id")) { gameRow(o, s, who) } } + past.filter { it.id !in taped }.map { g -> Triple(g.time, g.id) { pastRow(g) } }).sortedByDescending { it.first }
        fun fill(only: Set<String>?) {
            list.removeAllViews(); val l = if (only == null) every else every.filter { it.second in only }; var n = 0
            fun more() {
                val from = n; n = minOf(l.size, n + 30)
                for (i in from until n) runCatching { l[i].third() }.getOrNull()?.let { v -> v.contentDescription = "game_$i"; list.addView(v, LinearLayout.LayoutParams(U.ipx(680), U.ipx(186)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(if (i == 0) 20 else 12) }) }
                if (n < l.size) list.addView(Key(this, Key.Kind.SLATE, getString(R.string.games_more), labelSize = 36f).apply { contentDescription = "games_more"; setOnClickListener { list.removeView(this); more() } }, LinearLayout.LayoutParams(U.ipx(420), U.ipx(100)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = U.ipx(16) })
            }
            more()
        }
        fun chart() {
            top.removeAllViews(); val m = mode; val mine = past.filter { it.mode == m }
            val p = if (m == null) null else Ratings.load(this).of(who)?.takeIf { it.get(m).games > 0 }; val now = p?.get(m!!)
            val line = if (now == null) "" else getString(R.string.rating_seat, now.value)
            top.addView(PlayerPlate(this, PlayerPics.of(this, me?.pic), me?.name ?: getString(R.string.guest), line, false).apply { contentDescription = "course_player" }, LinearLayout.LayoutParams(U.ipx(440), U.ipx(116)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = U.ipx(12) })
            fun row(v: View, h: Int, y: Int) = top.addView(v, LinearLayout.LayoutParams(U.ipx(680), if (h < 0) h else U.ipx(h)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(y) })
            if (m == null) { if (every.isEmpty()) row(text(30, U.BONE).apply { text = getString(R.string.games_none); gravity = Gravity.CENTER; contentDescription = "hint" }, -2, 60); return }
            if (modes.size > 1) row(ChoiceRow(this, modes.sorted().map(::modeName), modes.sorted().indexOf(m), 30f, modes.sorted().map { "course_" + it.name.lowercase() }) { mode = modes.sorted()[it]; fill(null); chart() }, 92, 14)
            row(Key(this, Key.Kind.SLATE, getString(R.string.improving), "graph", labelSize = 38f, iconSize = 52f).apply { leftAligned = true; rightIcon = "next"; contentDescription = "improving_open"; setOnClickListener { improvingOf = m; show(Page.IMPROVING) } }, 104, 14)
            val c = Course(mine, zoom, start = p?.begun(m)?.value); val said = text(30, U.BONE, bold = true).apply { gravity = Gravity.CENTER; contentDescription = "course_said"; maxLines = 1; background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = U.px(8); setColor(0xA6100C0A.toInt()) }; setAutoSizeTextTypeUniformWithConfiguration(U.ipx(22), U.ipx(30), 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
            lateinit var view: CourseView
            view = CourseView(this, c) { k -> said.text = view.said(); fill(k?.games?.map { it.id }?.toSet()) }
            row(view, if (c.columns.any { it.level != null }) 470 else 270, 14); said.text = view.said(); row(said, 52, 8)
            if (now != null) row(text(26, U.BONE).apply { text = getString(if (m == Mode.CLASSIC) R.string.level_classic else if (m == Mode.FREESTYLE) R.string.level_freestyle else R.string.level_cards); gravity = Gravity.CENTER; contentDescription = "course_note"; setPadding(U.ipx(12), U.ipx(4), U.ipx(12), U.ipx(6)); background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = U.px(8); setColor(0xA6100C0A.toInt()) } }, -2, 6)
            // With a handful of games there is nothing to look at from further away.
            if (mine.size >= 5) row(ChoiceRow(this, listOf(R.string.games_short, R.string.course_weeks, R.string.course_months).map(::getString), zoom.ordinal, 30f, listOf("zoom_games", "zoom_weeks", "zoom_months")) { zoom = Course.Zoom.entries[it]; fill(null); chart() }, 92, 8)
        }
        chart(); fill(null)
    }
    private fun day(t: Long) = android.text.format.DateFormat.format(android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], if (System.currentTimeMillis() - t > 300 * 86_400_000L) "d MMM y" else "d MMM"), t)
    /** A game of which only the record is left: not to be looked back at. */
    private fun pastRow(g: Past): View {
        val boss = g.foe; val p = g.other?.let(people::of); val n = (g.plies + 1) / 2
        val row = Choose(this, boss?.medal, boss?.let { it.label(this) + " " + g.level } ?: p?.name ?: getString(R.string.guest), day(g.time).toString() + " \u00B7 " + resources.getQuantityString(R.plurals.game_moves, n, n) + "\n" + modeName(g.mode), size = 134, letters = 40, small = 28).apply { margin = 158; if (boss == null) pic = PlayerPics.of(context, p?.pic); isClickable = false }
        return FrameLayout(this).apply { addView(row, FrameLayout.LayoutParams(-1, -1)); addView(ResultMark(this@SetupActivity, if (g.result > 0) GameMark.WON else if (g.result < 0) GameMark.LOST else GameMark.DRAW), FrameLayout.LayoutParams(U.ipx(150), -1, Gravity.END)) }
    }
    private fun gameRow(o: org.json.JSONObject, s: GameSetup, who: String): View {
        val white = s.white.kind == PlayerKind.HUMAN && s.white.who == who; val other = s[!white]; val won = o.optString("winner")
        val how = when { !o.has("result") -> GameMark.OPEN; won.isEmpty() -> GameMark.DRAW; (won == "WHITE") == white -> GameMark.WON; else -> GameMark.LOST }
        val date = day(o.optLong("started"))
        val n = (Tape.own(o) + 1) / 2; val opening = o.optString("opening").ifEmpty { null }?.let { Openings.word(this, it.substringBefore(":")) }
        val boss = s.boss(!white); val row = Choose(this, boss?.medal, boss?.let { it.label(this) + " " + other.elo } ?: s.nameOf(this, !white, true),
            "$date \u00B7 " + resources.getQuantityString(R.plurals.game_moves, n, n) + "\n" + listOfNotNull(modeName(s.mode) + (if (s.freestyle) " \u00B7 " + getString(R.string.freestyle) else ""), if (s.practice) getString(R.string.practice) else opening).joinToString("\n"), size = 134, letters = 40, small = 28).apply {
            margin = 158; if (other.kind != PlayerKind.MAIA) pic = PlayerPics.of(context, people.of(other.who)?.pic); setOnClickListener { ReplayActivity.open(this@SetupActivity, o.optString("id"), who) } }
        return FrameLayout(this).apply { addView(row, FrameLayout.LayoutParams(-1, -1)); addView(ResultMark(this@SetupActivity, how), FrameLayout.LayoutParams(U.ipx(150), -1, Gravity.END)) }
    }
    enum class GameMark(val word: Int, val color: Int, val cut: Enamel.Cut) { WON(R.string.game_won, Meaning.GOOD.calm, Enamel.Cut.CHECK), LOST(R.string.game_lost, Meaning.DANGER.calm, Enamel.Cut.CROSS), DRAW(R.string.game_draw, Meaning.YOURS.calm, Enamel.Cut.EQUAL), OPEN(R.string.game_open, 0xFF6E6A64.toInt(), Enamel.Cut.DOTS) }
    /** How a game ended, to be found at a glance: a check, a cross, two equal lines or dots, in enamel of the colour that says so, and the word. */
    private class ResultMark(c: Context, private val how: GameMark) : View(c) {
        private val t = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(c, true); textAlign = Paint.Align.CENTER; color = U.BONE }
        override fun onDraw(c: Canvas) {
            val x = width / 2f - U.px(6); Enamel.sign(c, x, height * 0.41f, U.px(78), how.color, cut = how.cut)
            val w = context.getString(how.word); t.textSize = U.px(28); if (t.measureText(w) > width - U.px(16)) t.textSize *= (width - U.px(16)) / t.measureText(w)
            c.drawText(w, x, height * 0.82f, t)
        }
    }

    private fun showBoard() {
        val k = boardKey ?: return; val p = boardPlate ?: return; val now = android.os.SystemClock.uptimeMillis(); hand.removeCallbacks(boardAgain)
        val left = (if (boardUp) toldUp else lookFrom) + 3000 - now; val fresh = left > 0
        if (fresh) hand.postDelayed(boardAgain, left + 20)
        val choice = !AidlBoard.evo(this) || AidlBoard.touch(this); val touch = AidlBoard.touch(this)
        k.set(if (touch) null else if (boardUp) true else if (fresh) null else false)
        k.contentDescription = if (choice && (touch || boardUp)) BoardChoice.line(this, true) else getString(if (boardUp) R.string.board_connected else if (fresh) R.string.board_looking else R.string.board_missing)
        // A phone always says which board it is; on the Evo that is no question, so only what is wrong or new.
        p.visibility = if (choice || (if (boardUp) fresh && toldUp > 0 else !fresh || askedBoard)) View.VISIBLE else View.GONE
        p.removeAllViews()
        p.addView(text(28, bold = true).apply { text = k.contentDescription; maxLines = 1; gravity = Gravity.CENTER; contentDescription = "board_plate"
            val lamp = !touch && (choice && boardUp || !boardUp && !fresh)
            if (lamp) { setCompoundDrawables(android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(if (boardUp) BoardKey.THERE else BoardKey.NONE); setBounds(0, 0, U.ipx(22), U.ipx(22)) }, null, null, null); compoundDrawablePadding = U.ipx(16) }
            // The longest line keeps clear of the frame.
            val room = (if (p.width > 0) p.width.toFloat() else U.px(600)) - U.px(56) - (if (lamp) U.px(38) else 0f); val w = paint.measureText(text.toString()); if (w > room) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSize * room / w)
        }, FrameLayout.LayoutParams(-2, -1, Gravity.CENTER))
    }
    private val boardAgain = Runnable { showBoard() }
    private fun upNow(): Boolean? = if (boardUp) true else if (lookFrom + 3000 > android.os.SystemClock.uptimeMillis()) null else false
    /** Looks for the board (again), and asks for Bluetooth when that is what is missing. */
    private fun look() {
        if (AidlBoard.air(this) && AirWire.allowed(this) && !AirWire.on(this)) runCatching { @Suppress("DEPRECATION", "MissingPermission") startActivityForResult(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), ASK_BLUETOOTH) }
        findBoard()
    }

    /** The key to the board: a small chessboard, and under it a lamp: green when it is there, out when it is not; none while looking. */
    internal class BoardKey(context: Context) : FrameLayout(context) {
        private var there: Boolean? = null; private val edge = Paint().apply { color = 0xFF0C0A0A.toInt() }
        fun set(v: Boolean?) { there = v; invalidate() }
        private val key = Key(context, Key.Kind.SLATE).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setOnClickListener { this@BoardKey.performClick() } }
        init { addView(key, LayoutParams(-1, -1)) }
        override fun dispatchDraw(c: Canvas) {
            super.dispatchDraw(c)
            // A corner of the real painted board in the chosen set (owner 12-30: the blue squares meant nothing, and it stood too high). With its lamp under it both are in the middle together.
            val lamp = there != null; val s = U.px(if (lamp) 22 else 27); val all = 2 * s + (if (lamp) U.px(26) else 0f); val x = width / 2f - s; val y = (height - U.px(4) - all) / 2; val e = U.px(3)
            c.save(); c.translate(x, y); c.drawRect(-e, -e, 2 * s + e, 2 * s + e, edge); c.clipRect(0f, 0f, 2 * s, 2 * s); PieceArt.board(c, context, 8 * s)
            PieceArt.onSquare(c, context, 'n', s * 1.5f, s * 0.5f, s); PieceArt.onSquare(c, context, 'P', s * 0.5f, s * 1.5f, s); c.restore()
            there?.let { Enamel.lamp(c, width / 2f, y + 2 * s + U.px(18), U.px(16), if (it) THERE else null) }
        }
        companion object { val THERE = Color.rgb(104, 176, 112); val NONE = Color.rgb(206, 84, 60) }
    }

    // ---------- "Nieuw spel": one question on a page, then everything about this one game ----------
    private fun question(title: String, y: Int = 172) {
        at(content, Engraved(this, title.uppercase(), 62f, Painted.CREAM), 130 - (if (y > 130) 100 else 0), y, if (y > 130) 660 else 560, 80)
    }

    private fun modePage() {
        question(getString(R.string.choose_mode))
        val two = rules.modes.size == 2
        for ((i, m) in rules.modes.withIndex()) at(content, Choose(this, "medal_" + m.name.lowercase(), modeName(m), s("mode_" + m.name.lowercase() + "_line"), chosen = ng.mode == m).apply {
            contentDescription = "mode_" + m.name.lowercase(); setOnClickListener { ng = ng.with(m); save(); next(Page.MODE) }
        }, 24, if (two) 480 + i * 500 else 450 + i * 420, 672, if (two) 450 else 380)
        // More than one player: who it is stands at the start of every new game.
        if (people.list.size > 1 && !inGame) at(content, plate(people.of(ng.who1), null, getString(R.string.player_change)).apply { contentDescription = "player"; setOnClickListener { askPlayer(1, Page.MODE) } }, 60, 284, 600, 146)
    }

    private fun opponentPage() {
        question(getString(R.string.choose_opponent), 36)
        // Who plays, with the number for this kind of game; without any players there is nothing to say yet.
        val mine = Ratings.load(this).told(ng.who1, ng.kind); /* Two numbers: they need the room. */ val two = (mine?.games ?: 0) > 0 && Known.load(this).hand(ng.who1) != null; val top = if (people.list.isEmpty()) 150 else 268
        if (people.list.isNotEmpty()) at(content, PlayerPlate(this, PlayerPics.of(this, people.of(ng.who1)?.pic), people.of(ng.who1)?.name ?: getString(R.string.guest),
            handLine(ng.who1, mine) ?: mine?.let { if (it.games == 0) getString(R.string.rating_no_games) else getString(R.string.rating_seat, it.value) }.orEmpty(), pencil = !inGame).apply {
            contentDescription = "player"; if (!inGame) setOnClickListener { askPlayer(1, Page.OPPONENT) } }, if (two) 40 else 130, 134, if (two) 640 else 460, 112)
        // All of them in sight, also with the player on top.
        val step = minOf(190, (1884 - top) / (Boss.ALL.size + 1)); val h = step - 14
        // A phone is less high: they scroll under who plays.
        val low = PhoneTable.page(this) != null; val y0 = if (low) 6 else top; val list = if (low) FrameLayout(this).apply { setPadding(0, 0, 0, U.ipx(20)) } else content
        if (low) content.addView(cutOff(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }), FrameLayout.LayoutParams(-1, -1).apply { topMargin = U.ipx(top - 6) })
        // From the first game that counted on: the level that is as strong as you. Each animal has a few levels; the exact one is set on the next page.
        val fits = fits(mine)
        for ((i, b) in Boss.ALL.withIndex()) { val best = fits != null && Boss.of(fits) == b; val mineNow = !ng.two && Boss.of(ng.level) == b
            at(list, Choose(this, b.medal, b.label(this), (if (best) getString(R.string.recommended, fits) + "\n" else "") + MaiaLevel.range(this, b), chosen = mineNow, size = 150, letters = 44, small = 32).apply {
                contentDescription = "level_${b.level}"; glow = best; setOnClickListener { ng = ng.copy(two = false, level = if (best) fits!! else if (mineNow) ng.level else b.level); save(); next(Page.OPPONENT) }
            }, 24, y0 + i * step, 672, h) }
        at(list, Choose(this, "medal_two", getString(R.string.mode_two), getString(R.string.two_line), chosen = ng.two, size = 150, letters = 44, small = 32).apply {
            contentDescription = "mode_two"; setOnClickListener { ng = ng.copy(two = true); save()
                val second = { askPlayer(2, Page.OPPONENT) { next(Page.OPPONENT) } }
                // Nobody has a name here yet: both are asked. The choices a player brings along never undo "2 players".
                if (inGame) next(Page.OPPONENT) else if (people.list.isEmpty()) askPlayer(1, Page.OPPONENT) { ng = ng.copy(two = true); save(); second() } else second() }
        }, 24, y0 + Boss.ALL.size * step + 40, 672, h)
    }

    /** How much help, and with two players for whom. Kept for these two at once. */
    private fun helpRow(pairs: Pairs): HelpRow { val k = Known.load(this); val a = ng.advice(k, rules)
        return HelpRow(this, rules, ng.hourglass, if (ng.two) listOf(nameOf(1), nameOf(2)) else null, ng.edge(k, pairs, rules), a, getString(if (!ng.two) R.string.slider_no_cards else if (ng.mode == Mode.ALLIES) R.string.slider_both else R.string.slider_none), which = { show(Page.UPGRADES) }, cardsIn = !ng.two && ng.kind == Mode.ALLIES) { e -> pairs.put(ng, e, a); Pairs.save(this, pairs) } }

    /** Which cards begin upgraded, reached from the line under the slider. The ones of the last time are chosen already. */
    private fun upgradesPage() {
        question(getString(R.string.choose_upgrades)); val n = ups; val high = PhoneTable.page(this) ?: 1920; val low = high - (if (high < 1800) 156 else 214)
        at(content, text(32, bold = true).apply { text = getString(R.string.choose_upgrades_line, n); gravity = Gravity.CENTER; background = PanelDrawable(); setPadding(U.ipx(20), 0, U.ipx(20), 0); contentDescription = "upgrades_line" }, 24, 134, 672, 104)
        val told = text(36, U.LIT, bold = true).apply { gravity = Gravity.CENTER; contentDescription = "upgrades_count" }
        val done = Key(this, Key.Kind.GOLD, getString(R.string.next), labelSize = 64f).apply { contentDescription = "next"; setOnClickListener { show(Page.SETUP) } }
        fun count(k: Int) { told.text = getString(R.string.choose_upgrades_count, k, n); done.isEnabled = k == n; done.alpha = if (k == n) 1f else 0.35f }
        val all = rules.upgradable(ng.hourglass); val pairs = Pairs.load(this); val mine = pairs.cards(ng).filter { it in all }.take(n)
        at(content, io.github.excusemi.dungeonchess.fx.table.UpgradeGrid(this, faces, all, mine, n) { l -> if (ng.two) { val k = Known.load(this); pairs.cards(ng, ng.edge(k, pairs, rules), ng.advice(k, rules), l); Pairs.save(this, pairs) } else { ng = ng.copy(ups = l); save() }; count(l.size) }, 0, 252, 720, low - 252 - 66)
        at(content, told, 24, low - 60, 672, 52); at(content, done, 24, low, 672, 140); count(mine.size)
    }

    /** The opponent on the page of a new game: a tap asks for another one, minus and plus are a level less and more, past the edge of his levels the next animal. */
    private fun opponent(y: Int) {
        val b = foe(); val best = fits(Ratings.load(this).told(ng.who1, ng.kind)) == ng.level
        at(content, Choose(this, b.medal, b.label(this), getString(R.string.rating_seat, ng.level) + (if (best) "\n" + getString(R.string.recommended_short) else ""), size = 134, letters = 42, small = 31).apply {
            margin = 220; glow = best; contentDescription = "change_opponent"; setOnClickListener { asking = false; show(Page.OPPONENT) } }, 20, y, 680, 160)
        for ((i, by) in listOf(-1, 1).withIndex()) { val to = MaiaLevel.step(ng.level, by)
            at(content, Key(this, Key.Kind.SLATE, icon = if (by < 0) "minus" else "plus", iconSize = 44f).apply { contentDescription = if (by < 0) "level_down" else "level_up"
                if (to == null) { isEnabled = false; alpha = 0.35f } else setOnClickListener { choose(ng.copy(level = to)) } }, 488 + i * 102, y + 34, 92, 92) }
    }

    /** What was chosen, the names and sides, and START. */
    private fun setupSheet() {
        val host = content
        titleView = Engraved(this, getString(if (inGame) R.string.game_settings else R.string.new_game_title).uppercase(), 60f, Painted.CREAM).also { at(host, it, 130, 32, 560, 80) }
        // The pieces are not ready yet: the title makes room for what to put where.
        guideBox = FrameLayout(this).apply { visibility = View.GONE; background = PanelDrawable(); setPadding(U.ipx(8), 0, U.ipx(12), 0)
            addView(SetPiecesView(this@SetupActivity, 76, 28, wide = true), FrameLayout.LayoutParams(-1, -1)) }.also { at(host, it, 130, 14, 570, 112) }
        var y = 146
        fun panel(h: Int, desc: String) = FrameLayout(this).apply { background = PanelDrawable(); contentDescription = desc }.also { at(host, it, 20, y, 680, h); y += h + if (ng.helping && !inGame && PhoneTable.page(this) != null) 12 else 22 }
        fun label(r: FrameLayout, t: String, w: Int) = r.addView(text(30, bold = true).apply { text = t; gravity = Gravity.CENTER_VERTICAL; maxLines = 2; if ('\n' in t) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(28)); hyphenationFrequency = 0; ellipsize = android.text.TextUtils.TruncateAt.END }, FrameLayout.LayoutParams(U.ipx(w), -1).apply { leftMargin = U.ipx(24) })
        // The answers so far; a tap asks that question again.
        // The slider for two needs the room on a phone.
        val thin = ng.helping && !inGame && PhoneTable.page(this) != null; val plate = if (thin) 128 else 160
        fun answer(medal: String, title: String, line: String, p: Page) {
            at(host, Choose(this, medal, title, line, size = if (thin) 112 else 134, letters = 42, small = 31).apply { margin = 84; contentDescription = "change_" + p.name.lowercase(); setOnClickListener { asking = false; show(p) } }, 20, y, 680, plate)
            at(host, Picture(this, "ic_next", 0.62f), 630, y + plate / 2 - 24, 50, 50); y += plate + 16
        }
        answer("medal_" + ng.mode.name.lowercase(), modeName(ng.mode), "", Page.MODE)
        if (ng.two) answer("medal_two", getString(R.string.mode_two), "", Page.OPPONENT) else opponent(y).also { y += 176 }
        if (ng.helping && !inGame) { val v = helpRow(Pairs.load(this)); at(host, v, 20, y, 680, v.high); y += v.high + 16 }
        y += 6

        // Who plays which side: the two seats, then the side of player 1.
        val oneWhite = ng.side != Side.BLACK
        val seats = FrameLayout(this); at(host, seats, 0, y, 720, 160); y += 170
        for (white in listOf(true, false)) {
            val player = if (white == oneWhite) 1 else 2
            at(seats, SeatChip(this, white, nameOf(player), getString(if (ng.side == Side.RANDOM) R.string.side_drawn else if (white) R.string.white else R.string.black), null, pencil = !inGame && (player == 1 || ng.two)).apply {
                // Everybody who can have a number sees it, also before the first game.
                // Against an animal the other seat is his: his level stands on his own plate above, once is enough.
                val who = if (player == 1) ng.who1 else if (ng.two) ng.who2 else ""
                // His real number as soon as he has one: "level" is one thing on this page and after the game.
                if (who.isNotEmpty()) rating = (Ratings.load(context).of(who)?.get(ng.kind) ?: Ratings.Rating()).let { r -> Known.load(context).hand(who)?.takeIf { r.games == 0 }?.let { getString(R.string.rating_about_short, it) } ?: getString(R.string.rating_seat, r.value) }
                contentDescription = if (white) "seat_white" else "seat_black"
                if (!inGame && (player == 1 || ng.two)) setOnClickListener { askPlayer(player, Page.SETUP) }
            }, if (white) 20 else 404, 0, 296, 150)
        }
        at(seats, Key(this, Key.Kind.SLATE, icon = "swap", iconSize = 56f).apply {
            contentDescription = "swap"; setOnClickListener { choose(ng.copy(side = if (ng.side == Side.BLACK) Side.WHITE else Side.BLACK)) }
        }, 322, 24, 76, 96)
        dragSeats(seats)
        val sr = panel(100, "side_row")
        // A name needs more room than "You play".
        val wide = if (ng.two) 76 else 0
        label(sr, if (ng.two) nameOf(1) + "\n" + getString(R.string.side_plays) else getString(R.string.side_you), 170 + wide - 12)
        at(sr, ChoiceRow(this, listOf(getString(R.string.white), getString(R.string.black), "?"), ng.side.ordinal, 30f, Side.entries.map { "side_" + it.name.lowercase() }, byWord = true) { i -> choose(ng.copy(side = Side.entries[i])) }, 192 + wide, 8, 476 - wide, 86)
        if (ng.battle && ng.dice) {
            // The one handicap of Battle.
            val br = panel(100, "bonus_row"); label(br, getString(R.string.bonus_to), 170)
            val names = listOf(getString(R.string.nobody), nameOf(1)) + (if (ng.two) listOf(nameOf(2)) else emptyList())
            at(br, ChoiceRow(this, names, if (ng.bonusTo < names.size) ng.bonusTo else 0, 30f, names.indices.map { "bonus_$it" }) { i -> choose(ng.copy(bonusTo = i)) }, 192, 8, 476, 86)
        }

        // Good first moves shown or not, for this kind of game (owner, 12-30: chosen with the game, not in the options).
        if (!ng.battle && !inGame) { val fr = panel(100, "start_row"); label(fr, getString(R.string.start_row), 170)
            at(fr, ChoiceRow(this, listOf(getString(R.string.start_normal), getString(R.string.freestyle), getString(R.string.start_own)), if (ng.freestyle) 1 else 0, 30f, listOf("start_normal", "start_freestyle", "start_own"), byWord = true) { i -> choose(if (i == 2) ng else ng.copy(freestyle = i == 1)); if (i == 2) PositionActivity.open(this) }, 192, 8, 476, 86) }
        // Openings belong to the normal start.
        if (!ng.battle && !ng.freestyle) {
            val sp = getSharedPreferences("settings", MODE_PRIVATE); val br = panel(100, "openings_row"); label(br, getString(R.string.book_short), 170)
            if (ng.two) at(br, ChoiceRow(this, listOf(getString(R.string.off), getString(R.string.white), getString(R.string.black), getString(R.string.both)), Book.SIDES.indexOf(Book.sides(sp, ng.mode)), 30f, listOf("openings_off", "openings_white", "openings_black", "openings_both"), byWord = true) { i -> Book.choose(sp, ng.mode, true, i) }, 192, 8, 476, 86)
            else at(br, ChoiceRow(this, listOf(getString(R.string.off), getString(R.string.on)), if (Book.shown(sp, ng.mode)) 1 else 0, 30f, listOf("openings_off", "openings_on")) { i -> Book.choose(sp, ng.mode, false, i) }, 192, 8, 476, 86)
        }

        // The clock has its own key, with the time on it; the rest is under "More".
        at(host, Key(this, Key.Kind.SLATE, if (ng.clock) ng.time.toString() else getString(R.string.clock_none), "clock", labelSize = 34f, iconSize = 52f).apply {
            leftAligned = true; contentDescription = "clock"; if (ng.clock) { labelColor = U.LIT; plain = true }; setOnClickListener { show(Page.CLOCK) }
        }, 20, y, 366, 92)
        at(host, Key(this, Key.Kind.SLATE, getString(R.string.more), "gear", labelSize = 34f, iconSize = 52f).apply {
            leftAligned = true; rightIcon = "next"; contentDescription = "more"; setOnClickListener { show(Page.MORE) }
        }, 402, y, 298, 92)
        val low = PhoneTable.page(this)
        if (inGame) {
            at(host, text(30, U.LIT).apply { setText(R.string.in_game_note); gravity = Gravity.CENTER; contentDescription = "in_game_note" }, 20, low?.let { it - 220 } ?: 1690, 680, 88)
            at(host, Key(this, Key.Kind.GOLD, getString(R.string.done), labelSize = 60f).apply { contentDescription = "done"; setOnClickListener { sheets.back() } }, 20, low?.let { it - 126 } ?: 1790, 680, 110)
        } else at(host, Key(this, Key.Kind.GOLD, getString(R.string.start_game), labelSize = 80f).apply { contentDescription = "start"; setOnClickListener { start(false) } }, 20, low?.let { it - 170 } ?: 1706, 680, if (low == null) 180 else 154)
    }


    /** A player dragged to the other seat plays that side; the other one slides the opposite way. A tap still asks who it is. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun dragSeats(host: ViewGroup) {
        val chips = (0 until host.childCount).mapNotNull { host.getChildAt(it) as? SeatChip }; if (chips.size != 2) return
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        for ((i, chip) in chips.withIndex()) {
            val other = chips[1 - i]; val white = chip.white; val mine = chip.sub; val his = other.sub; var x0 = 0f; var moving = false
            fun way() = (other.left - chip.left).toFloat()
            fun move(t: Float) {
                chip.translationX = way() * t; other.translationX = -way() * t
                val over = t > 0.5f; chip.white = white != over; other.white = !chip.white; chip.sub = if (over) his else mine; other.sub = if (over) mine else his
            }
            chip.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { x0 = e.rawX; moving = false; false }
                    MotionEvent.ACTION_MOVE -> {
                        if (!moving && kotlin.math.abs(e.rawX - x0) > slop) {
                            moving = true; v.isPressed = false; v.cancelLongPress(); v.parent.requestDisallowInterceptTouchEvent(true); chip.translationZ = 2f; other.translationZ = 1f }
                        if (moving && way() != 0f) move(((e.rawX - x0) / way()).coerceIn(0f, 1f)); moving
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!moving) false else {
                        moving = false
                        val over = e.actionMasked == MotionEvent.ACTION_UP && chip.white != white
                        val from = if (way() == 0f) 0f else chip.translationX / way()
                        android.animation.ValueAnimator.ofFloat(from, if (over) 1f else 0f).apply { duration = 140; addUpdateListener { move(it.animatedValue as Float) }
                            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) {
                                chip.translationZ = 0f; other.translationZ = 0f
                                // Player 1 now sits where he was not; that also ends "random".
                                if (over && chip.isAttachedToWindow) choose(ng.copy(side = if (ng.side == Side.BLACK) Side.WHITE else Side.BLACK)) } }) }.start()
                        true
                    }
                    else -> moving
                }
            }
        }
    }

    // ---------- "Play on from here" ----------
    /** The position it begins with, who plays White and Black, and START. The pieces are put up after that, at the table. */
    private fun playOnPage() {
        val p = from ?: return; val low = PhoneTable.page(this); val host = content
        at(host, Engraved(this, getString(R.string.play_on_title).uppercase(), 60f, Painted.CREAM), 130, 32, 560, 80)
        val size = if (low == null) 680 else (low - 880).coerceIn(300, 680); var y = 136
        at(host, FrameLayout(this).apply { background = PanelDrawable(corner = 0.5f)
            addView(BoardView(this@SetupActivity).apply { contentDescription = "play_on_board"; show(p.fen, ng.side == Side.BLACK) }, FrameLayout.LayoutParams(U.ipx(size - 16), U.ipx(size - 16), Gravity.CENTER)) }, 360 - size / 2, y, size, size); y += size + 12
        val f = p.fen.split(' ')
        at(host, text(32, bold = true).apply { text = getString(if (f[1] == "w") R.string.play_on_white else R.string.play_on_black, f.getOrNull(5)?.toIntOrNull() ?: 1); gravity = Gravity.CENTER; background = PanelDrawable(); contentDescription = "play_on_turn" }, 20, y, 680, 68); y += 84
        for (white in listOf(true, false)) { val player = if (white == (ng.side != Side.BLACK)) 1 else 2
            at(host, SeatChip(this, white, nameOf(player), getString(if (white) R.string.white else R.string.black), null, pencil = player == 1 || ng.two).apply {
                contentDescription = if (white) "seat_white" else "seat_black"
                setOnClickListener { if (player == 1 || ng.two) askPlayer(player, Page.PLAY_ON) else show(Page.OPPONENT) } }, if (white) 20 else 404, y, 296, 150) }
        at(host, Key(this, Key.Kind.SLATE, icon = "swap", iconSize = 56f).apply { contentDescription = "swap"; setOnClickListener { choose(ng.copy(side = if (ng.side == Side.BLACK) Side.WHITE else Side.BLACK)) } }, 322, y + 24, 76, 96); dragSeats(host); y += 164
        if (!ng.two) opponent(y) else {
            at(host, Choose(this, "medal_two", getString(R.string.mode_two), "", size = 134, letters = 42, small = 31).apply { margin = 84; contentDescription = "change_opponent"; setOnClickListener { show(Page.OPPONENT) } }, 20, y, 680, 160)
            at(host, Picture(this, "ic_next", 0.62f), 630, y + 56, 50, 50) }
        y += 174
        val said = listOfNotNull(getString(R.string.play_on_counts), p.missing?.let { s("play_on_new_$it") }).joinToString("\n")
        if (p.own) { val fr = FrameLayout(this).apply { background = PanelDrawable(); contentDescription = "play_on_cards" }; at(host, fr, 20, y, 680, 104)
            at(fr, text(30, bold = true).apply { text = getString(R.string.position_cards); gravity = Gravity.CENTER_VERTICAL }, 24, 0, 200, 104)
            at(fr, ChoiceRow(this, listOf(getString(R.string.off), getString(R.string.on)), if (ng.mode == Mode.ALLIES) 1 else 0, 30f, listOf("cards_off", "cards_on")) { i -> val m = if (i == 1) Mode.ALLIES else Mode.CLASSIC
                fromNow = PlayOn.own(p, ng, m, rules).also { intent.putExtra(PLAY_ON, it.json().toString()) }; choose(ng.with(m)) }, 244, 9, 424, 86) }
        else at(host, text(if (p.missing == null) 32 else 27, bold = true).apply { text = said; gravity = Gravity.CENTER; background = PanelDrawable(); setPadding(U.ipx(20), 0, U.ipx(20), 0); contentDescription = "play_on_note" }, 20, y, 680, 104)
        at(host, Key(this, Key.Kind.GOLD, getString(R.string.start_game), labelSize = 80f).apply { contentDescription = "start"; setOnClickListener { playOn(p) } }, 20, low?.let { it - 170 } ?: 1706, 680, if (low == null) 180 else 154)
    }
    /** A game that waits is never thrown away without asking: the new one takes its place at the first move. */
    private fun playOn(p: PlayOn) {
        val s = Players.load(this).resolve(p.setup(ng, rules)); val waits = Saved.at(this, s) ?: return playOn(p, s)
        val was = GameSetup.parse(waits.optJSONObject("setup")?.toString()); val other = was.nameOf(this, was[true].let { it.kind == PlayerKind.MAIA || was.twoHumans && it.slot == 2 })
        sheets.dialog(root, getString(R.string.play_on_waits), getString(R.string.play_on_waits_line, other), listOf(
            Sheets.Choice(getString(R.string.play_on_that), "play_on_that", Key.Kind.GOLD) { resume(waits); finish() },
            Sheets.Choice(getString(R.string.play_on_this), "play_on_this", Key.Kind.RED) { playOn(p, s) }))
    }
    private fun playOn(p: PlayOn, s: GameSetup) {
        startActivity(Intent(this, GameActivity::class.java).putExtra(EXTRA_SETUP, s.toJson().toString()).putExtra("resume_fen", p.fen).putExtra("resume_state", p.start(ng).toString()).putExtra("play_on", true)); finish()
    }

    // ---------- pages with rows (v21_4b) ----------
    private lateinit var rows: LinearLayout

    /** For every list below something that stands still. The page does not clip its parts (shadows, a lifted key), so the list is cut off here: else it goes on over the title, which then shows between two rows. */
    private fun cutOff(scroll: ScrollView) = scroll.apply { isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(U.ipx(40)); outlineProvider = android.view.ViewOutlineProvider.BOUNDS; clipToOutline = true }

    /** [top]: what is above it in the room stays free, the rest scrolls below it and fades out there. */
    private fun pageFrame(title: String, sub: String?, top: Int = 0) {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, U.ipx(60)) }
        scroll.addView(rows)
        content.addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { topMargin = U.ipx(top) })
        if (top > 0) cutOff(scroll)
        val head = FrameLayout(this)
        // "Sicilian Defence: Dragon Variation": the family large, the rest readable under it.
        val name = title.substringBefore(": "); val rest = title.substringAfter(": ", "").ifEmpty { null }
        at(head, Engraved(this, name.uppercase(), 56f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), 136, if (rest == null) 24 else 8, 520, if (rest == null) 76 else 66)
        if (rest != null) at(head, text(30, U.DIM).apply { text = rest; gravity = Gravity.CENTER; maxLines = 2; setLineSpacing(0f, .9f) }, 136, 74, 520, 76)
        if (sub != null) at(head, text(30, U.DIM).apply { text = sub; gravity = Gravity.CENTER }, 136, 100, 520, 44)
        if (top == 0) at(head, object : View(this) {
            override fun onDraw(c: Canvas) { c.drawLine(U.px(20), U.px(1), width - U.px(20), U.px(1), Paint().apply { color = 0xFF5A4A2A.toInt(); strokeWidth = U.px(2) }) }
        }, 0, 158, 720, 4)
        if (top > 0) at(content, head, 0, 0, 720, 150) else rows.addView(head, LinearLayout.LayoutParams(-1, U.ipx(172)))
    }

    private fun row(label: String, controls: List<View>, widths: List<Int>, h: Int = 84) {
        val r = FrameLayout(this).apply { background = PanelDrawable() }
        val total = widths.sum() + (widths.size - 1) * 10
        r.addView(text(32, bold = true).apply { text = label; gravity = Gravity.CENTER_VERTICAL; maxLines = 2 }, FrameLayout.LayoutParams(U.ipx(680 - total - 60), -1).apply { leftMargin = U.ipx(24) })
        var x = 664 - total
        for ((i, v) in controls.withIndex()) { at(r, v, x, 18, widths[i], h); x += widths[i] + 10 }
        rows.addView(r, LinearLayout.LayoutParams(U.ipx(680), U.ipx(124)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(14) })
    }

    private fun choiceRow(label: String, labels: List<String>, sel: Int, w: Int, pick: (Int) -> Unit) =
        row(label, listOf(ChoiceRow(this, labels, sel, 30f, labels.map { "choice_" + it.lowercase() }, pick = pick)), listOf(labels.size * (w + 10) - 10))

    private fun stepRow(label: String, value: Int, min: Int, max: Int, change: (Int) -> Unit) {
        var v = value
        val shown = Engraved(this, v.toString(), 48f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM)
        val well = FrameLayout(this).apply {
            background = io.github.excusemi.dungeonchess.fx.ui21.SlotDrawable()
            addView(shown, FrameLayout.LayoutParams(-1, -1))
        }
        fun step(d: Int) { v = (v + d).coerceIn(min, max); shown.text = v.toString(); shown.invalidate(); change(v) }
        row(label, listOf(Key(this, Key.Kind.SLATE, icon = "minus", iconSize = 40f).apply { setOnClickListener { step(-1) } }, well,
            Key(this, Key.Kind.SLATE, icon = "plus", iconSize = 40f).apply { setOnClickListener { step(1) } }), listOf(84, 96, 84))
    }

    /** The height of a line in the list of languages, with the space under it. */
    private val LANGUAGE = 112
    private fun linkRow(label: String, icon: String?, desc: String, go: () -> Unit) = rows.addView(Key(this, Key.Kind.SLATE, label, icon, labelSize = 32f).apply {
        leftAligned = true; rightIcon = "next"; contentDescription = desc; setOnClickListener { go() }
    }, LinearLayout.LayoutParams(U.ipx(680), U.ipx(104)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(14) })

    /** What a choice does, in one line under its row. */
    private fun hint(t: String) = rows.addView(text(28, U.BONE).apply { text = t; contentDescription = "hint"; setPadding(U.ipx(12), U.ipx(6), U.ipx(12), U.ipx(8))
        // Not straight on the flames of the room.
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = U.px(8); setColor(0xA6100C0A.toInt()) } }, LinearLayout.LayoutParams(U.ipx(640), -2).apply { leftMargin = U.ipx(40); topMargin = U.ipx(8) })

    /** The bar and the taken pieces as they will be on the table. */
    private fun tablePreview() {
        val r = FrameLayout(this).apply { contentDescription = "preview_table" }
        val g = io.github.excusemi.dungeonchess.fx.ui21.Gauge(this, true).apply { setScore(0.66f) }
        if (ng.bar != EvalMode.OFF) at(r, g, 40, 0, 100, 240)
        // After a move only: it comes and goes.
        if (ng.bar == EvalMode.AFTER_MOVE) android.animation.ObjectAnimator.ofFloat(g, "alpha", 1f, 1f, 1f, 0f, 0f).apply { duration = 3500; repeatCount = -1 }.also { a ->
            g.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) = a.start(); override fun onViewDetachedFromWindow(v: View) = a.cancel() })
        }
        if (Taken.shown(this)) at(r, TakenView(this, white = false).apply { set(Taken("pppnbr", 3)) }, if (ng.bar != EvalMode.OFF) 200 else 40, if (ng.bar != EvalMode.OFF) 99 else 20, 300, 42)
        if (ng.bar != EvalMode.OFF || Taken.shown(this)) rows.addView(r, LinearLayout.LayoutParams(U.ipx(680), U.ipx(if (ng.bar != EvalMode.OFF) 244 else 82)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(8) })
    }

    // ---------- the clock ----------
    /** The times of chess apps, or your own; with two people each his own minutes. */
    private fun clockPage() {
        pageFrame(getString(R.string.clock), null)
        fun set(n: NewGame) { ng = n; save() }
        fun again() { val y = (rows.parent as? ScrollView)?.scrollY ?: 0; show(Page.CLOCK); (rows.parent as? ScrollView)?.post { (rows.parent as? ScrollView)?.scrollTo(0, y) } }
        choiceRow(getString(R.string.clock_use), listOf(getString(R.string.off), getString(R.string.on)), if (ng.clock) 1 else 0, 144) { i -> set(ng.copy(clock = i == 1)); again() }
        for ((name, l) in listOf(R.string.clock_blitz to ClockTime.BLITZ, R.string.clock_rapid to ClockTime.RAPID, R.string.clock_long to ClockTime.LONG))
            choiceRow(getString(name), l.map { it.toString() }, if (ng.clock) l.indexOf(ng.time) else -1, 144) { i -> set(ng.copy(clock = true, clockMinutes = l[i].minutes, clockBonus = l[i].bonus, clockOther = 0)); again() }
        if (ng.clock) {
            val other = if (ng.clockOther > 0) ng.clockOther else ng.clockMinutes
            if (ng.two) {
                stepRow(getString(R.string.clock_of, nameOf(1)), ng.clockMinutes, 1, ClockTime.MOST) { v -> val o = if (ng.clockOther > 0) ng.clockOther else ng.clockMinutes; set(ng.copy(clockMinutes = v, clockOther = if (o == v) 0 else o)); told() }
                stepRow(getString(R.string.clock_of, nameOf(2)), other, 1, ClockTime.MOST) { v -> set(ng.copy(clockOther = if (v == ng.clockMinutes) 0 else v)); told() }
            } else stepRow(getString(R.string.clock_minutes_own), ng.clockMinutes, 1, ClockTime.MOST) { v -> set(ng.copy(clockMinutes = v)); told() }
            stepRow(getString(R.string.clock_bonus), ng.clockBonus, 0, ClockTime.BONUS) { v -> set(ng.copy(clockBonus = v)); told() }
            hint(""); timeLine = rows.getChildAt(rows.childCount - 1) as? TextView; told()
        }
        rows.setPadding(0, 0, 0, U.ipx(200))
        content.addView(Key(this, Key.Kind.GOLD, getString(R.string.done), labelSize = 64f).apply { contentDescription = "done"; setOnClickListener { show(Page.SETUP) } },
            FrameLayout.LayoutParams(U.ipx(680), U.ipx(130), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = U.ipx(30) })
    }
    private var timeLine: TextView? = null
    /** What the chosen time means, in words. */
    private fun told() { val t = ng.time
        timeLine?.text = (if (t.bonus > 0) getString(R.string.clock_told_bonus, t.toString(), t.bonus) else getString(R.string.clock_told, t.toString())) + (if (ng.helping && !ng.hourglass) " " + getString(R.string.clock_no_hourglass) else "") }

    // ---------- Meer (v21_4b) ----------
    private fun more() {
        val two = ng.two
        pageFrame(getString(R.string.more), getString(R.string.vs, nameOf(1), if (ng.two) nameOf(2) else str(Boss.of(ng.level).key)))
        fun set(n: NewGame) { ng = n; save() }
        fun redraw() { val y = (rows.parent as? ScrollView)?.scrollY ?: 0; show(Page.MORE); (rows.parent as? ScrollView)?.post { (rows.parent as? ScrollView)?.scrollTo(0, y) } }
        // In a running game the rows that work at once come first, then those for the next game.
        val all = ArrayList<Pair<Boolean, () -> Unit>>()
        fun later(row: () -> Unit) { all += false to row }
        fun atOnce(row: () -> Unit) { all += true to row }
        val onOff = listOf(getString(R.string.off), getString(R.string.on))
        if (ng.battle) later { choiceRow(getString(R.string.row_dice), onOff, if (ng.dice) 1 else 0, 110) { i -> set(ng.copy(dice = i == 1)) } }
        val evals = listOf(EvalMode.OFF, EvalMode.AFTER_MOVE, EvalMode.ALWAYS)
        if (!ng.battle) atOnce {
            choiceRow(getString(R.string.row_eval), listOf(getString(R.string.off), getString(R.string.row_eval_after), getString(R.string.row_eval_always)), evals.indexOf(ng.bar), 134) { i -> set(ng.copy(bar = evals[i])); redraw() }
            choiceRow(getString(R.string.row_taken), onOff, if (Taken.shown(this)) 1 else 0, 110) { i -> Taken.show(this, i == 1); redraw() }
            tablePreview()
        }
        // Two players: the halves face each other or not. Against Maia: the screen turns for a player at Black's end or not.
        later { choiceRow(getString(if (two) R.string.row_seats else R.string.row_black_seat), listOf(getString(if (two) R.string.seats_side else R.string.seat_white_end), getString(if (two) R.string.seats_opposite else R.string.seat_black_end)), if (ng.blackSeat == 0) 0 else 1, 190) { i -> set(ng.copy(blackSeat = if (i == 0) 0 else 180)) } }
        if (!two) atOnce {
            val speeds = listOf("normal", "fast")
            choiceRow(getString(R.string.row_speed), listOf(getString(R.string.bot_speed_normal), getString(R.string.bot_speed_fast)), speeds.indexOf(ng.botSpeed).coerceAtLeast(0), 150) { i -> set(ng.copy(botSpeed = speeds[i])) }
        }
        val boards = listOf("off", "mini")
        later { choiceRow(getString(R.string.row_board), listOf(getString(R.string.off), getString(R.string.board_mini)), boards.indexOf(ng.board).coerceAtLeast(0), 110) { i -> set(ng.copy(board = boards[i])) } }
        if (inGame) {
            val pages = HelpPages(this, rows)
            pages.head(getString(R.string.works_now)); all.filter { it.first }.forEach { it.second() }
            pages.head(getString(R.string.works_later)); all.filter { !it.first }.forEach { it.second() }
        } else all.forEach { it.second() }
        // SPEEL is pinned to the bottom; the list scrolls under it.
        rows.setPadding(0, 0, 0, U.ipx(200))
        content.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x000A0710, 0xF00A0710.toInt(), 0xF00A0710.toInt()))
        }, FrameLayout.LayoutParams(-1, U.ipx(200), Gravity.BOTTOM))
        content.addView(Key(this, Key.Kind.GOLD, getString(R.string.done), labelSize = 64f).apply { contentDescription = "done"; setOnClickListener { show(Page.SETUP) } },
            FrameLayout.LayoutParams(U.ipx(680), U.ipx(130), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = U.ipx(30) })
    }

    // ---------- Instellingen, Legende ----------
    // ---------- the opening book ----------
    /** Below the painted book on its stand. */
    private val BOOK_TOP = BookFold.REST
    private var bookPage: BookPage? = null; private var openingPage: OpeningPage? = null; private var entry: BookEntry? = null
    /** Asked for at the first move of a running game: only what this side can still play. */
    private val bookSide by lazy { intent.getStringExtra("book_side")?.let { enumOr(it, PieceColor.WHITE) } }
    private fun bookPage() {
        pageFrame(getString(R.string.book_title), if (inGame) getString(R.string.game_waits) else null, BOOK_TOP)
        if (Openings.book == null || Book.book == null) { val c = applicationContext; kotlin.concurrent.thread { Openings.load(c); Book.load(c); runOnUiThread { if (page == Page.BOOK && !isDestroyed && Openings.book != null) show(Page.BOOK) } }; return }
        val who = if (inGame) intent.getStringExtra("book_who") ?: "" else ng.who1
        bookPage = BookPage(this, rows, OpeningsMet.of(this, who), bookSide) { e -> entry = e; show(Page.OPENING) }.also { it.build() }
    }
    private fun openingPage() {
        val e = entry ?: return show(Page.BOOK)
        pageFrame(e.name, null, BOOK_TOP)
        openingPage = OpeningPage(this, rows, e, !inGame) { x -> prefs().edit().putString("book_want", x.want).apply()
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("book", true).apply()
            if (inGame) finish() else { ng = ng.with(Mode.ALLIES).copy(two = false, side = if (x.side == PieceColor.WHITE) Side.WHITE else Side.BLACK); save(); asking = true; show(Page.OPPONENT) } }.also { it.build() }
    }

    private fun settingsPage() {
        pageFrame(getString(R.string.home_settings), if (inGame) getString(R.string.game_waits) else null)
        if (inGame) {
            linkRow(getString(R.string.game_settings), "gear", "game_settings") { show(Page.SETUP) }
            linkRow(getString(R.string.home_legend), "question", "legend") { show(Page.LEGEND) }
        }
        languageRow()
        val sp = AppPrefs.of(this)
        if (AidlBoard.dims(this)) {
            rows.addView(FrameLayout(this).apply {
                background = PanelDrawable()
                at(this, text(32, bold = true).apply { text = getString(R.string.row_brightness); gravity = Gravity.CENTER_VERTICAL }, 24, 10, 600, 48)
                at(this, LightRow(this@SetupActivity, 632) { b -> board?.brightness = b.toDouble(); brightAt = android.os.SystemClock.uptimeMillis() }, 24, 62, 632, LightRow.HIGH)
            }, LinearLayout.LayoutParams(U.ipx(680), U.ipx(168)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(14) })
            hint(getString(R.string.brightness_hint))
        }
        rows.addView(FrameLayout(this).apply {
            background = PanelDrawable()
            at(this, text(32, bold = true).apply { text = getString(R.string.row_set); gravity = Gravity.CENTER_VERTICAL }, 24, 10, 600, 48)
            val keys = PieceArt.Look.entries.map { l -> SetKey(this@SetupActivity, l, getString(if (l == PieceArt.Look.EVO) R.string.set_evo else R.string.set_wood)) }
            for ((i, k) in keys.withIndex()) { k.on = k.of == PieceArt.look; at(this, k, 20 + i * 324, 62, 316, 160)
                k.setOnClickListener { sp.edit().putBoolean(Device.EVO, k.of == PieceArt.Look.EVO).apply(); PieceArt.choose(context); for (x in keys) x.on = x === k } }
        }, LinearLayout.LayoutParams(U.ipx(680), U.ipx(242)).apply { leftMargin = U.ipx(20); topMargin = U.ipx(14) })
        choiceRow(getString(R.string.row_dice_auto), listOf(getString(R.string.music_off), getString(R.string.pictures_on)), if (sp.getBoolean(Device.DICE, false)) 1 else 0, 110) { i -> sp.edit().putBoolean(Device.DICE, i == 1).apply() }
        if (!inGame && BigFish.fits()) bigFish()
        if (inGame) hint(getString(R.string.update_later)) else linkRow(getString(R.string.check_update), "download", "check_update") { update.check() }
        linkRow(getString(R.string.about), "book", "about") { show(Page.ABOUT) }
        rows.addView(text(28, U.DIM).apply { text = getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(24) })
    }

    private fun automatic(all: List<Languages.Language>) = getString(R.string.language_auto, Languages.ofDevice(all, Languages.device(this)).name)
    /** The language there is now; a tap opens the list. */
    private fun languageRow() {
        val all = Languages.all(this)
        linkRow(getString(R.string.row_language), null, "language") { languages(all) }
        val key = rows.getChildAt(rows.childCount - 1); val at = key.layoutParams; rows.removeView(key)
        rows.addView(FrameLayout(this).apply {
            addView(key, FrameLayout.LayoutParams(-1, -1))
            at(this, text(32, U.BONE).apply { text = Languages.chosen(all)?.name ?: automatic(all); gravity = Gravity.END or Gravity.CENTER_VERTICAL; maxLines = 1; contentDescription = "language_now" }, 200, 0, 396, 100)
        }, at)
    }
    /** Every language by its own name. A tap chooses, closes the list and Android draws this page again in that language. */
    private fun languages(all: List<Languages.Language>) {
        val now = Languages.chosen(all); val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; val scroll = ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }
        lateinit var sheet: View
        fun line(name: String, tag: String?) = list.addView(Key(this, Key.Kind.SLATE, name, labelSize = 36f).apply {
            leftAligned = true; held = tag == now?.tag; if (held) rightIcon = "check"; contentDescription = "language_" + (tag ?: "auto")
            setOnClickListener { sheets.close(sheet); if (tag != now?.tag) Languages.choose(tag) }
        }, LinearLayout.LayoutParams(-1, U.ipx(LANGUAGE - 12)).apply { bottomMargin = U.ipx(12) })
        line(automatic(all), null); for (l in all) line(l.name, l.tag)
        // A long list ends with half a row: there is more.
        val n = list.childCount; sheet = sheets.dialog(root, getString(R.string.row_language), null, emptyList(), body = scroll, bodyHeight = if (n > 11) LANGUAGE * 21 / 2 else LANGUAGE * n)
        val k = (0 until n).first { (list.getChildAt(it) as Key).held }; if (n > 11) scroll.post { scroll.scrollTo(0, U.ipx(LANGUAGE * (k - 5))) }
    }

    private fun legendPage(p: Page) {
        pageFrame(getString(when (p) { Page.LEGEND_CARDS -> R.string.help_cards_title; Page.LEGEND_LIGHTS -> R.string.help_lights_title; else -> R.string.home_legend }), null)
        val pages = HelpPages(this, rows)
        if (p == Page.LEGEND_LIGHTS) { pages.lights(); return }
        if (p == Page.LEGEND_CARDS) { legendCards(pages); return }
        for (m in rules.modes) pages.answer(modeName(m), s("mode_" + m.name.lowercase() + "_line"), "help_mode_" + m.name.lowercase())
        pages.gemsAndCards(rules, rules.allies(Amount.ON))
        // As in a game: the answers first, every card and every light behind a key.
        pages.link(getString(R.string.help_cards_key), "scroll", "help_cards_page") { show(Page.LEGEND_CARDS) }
        pages.link(getString(R.string.help_lights_key), "sun", "help_lights_page") { show(Page.LEGEND_LIGHTS) }
    }
    private fun legendCards(pages: HelpPages) {
        pages.head(getString(R.string.row_cards) + ": " + modeName(Mode.ALLIES)); pages.cards(rules, clock = true)
        if (rules.battleShown) { pages.head(modeName(Mode.BATTLE)); pages.battle(false); pages.battleCards(); pages.cards(rules, clock = false, battle = true); pages.battleLights() }
    }

    private fun asset(path: String) = runCatching { assets.open(path).use { it.readBytes().decodeToString() } }.getOrDefault("")

    /** About: what the game is, a newer version, and who made what is in it (from the LICENSES files). */
    /** The newest Stockfish for Review: its large file comes only when somebody asks, once. */
    private fun bigFish() {
        BigFish.look(this)
        fun title() = when (BigFish.state) {
            BigFish.State.DOWNLOADING -> getString(R.string.big_fish_busy, BigFish.percent); BigFish.State.READY -> getString(R.string.big_fish_ready)
            else -> getString(R.string.big_fish) }
        // One painted plate for all of it: the sign, the name, the bar while it comes in and the line (owner 2026-12-30: no loose text under a key).
        val sign = object : View(this) { override fun onDraw(c: android.graphics.Canvas) { val s = U.px(64); val x = width / 2f; val y = height / 2f
            if (BigFish.state == BigFish.State.READY) Enamel.sign(c, x, y, s, Meaning.GOOD.calm, cut = Enamel.Cut.CHECK) else U.bmp(context, "ic_download")?.let { b -> val z = U.px(48); U.draw(c, b, x - z / 2, y - z / 2, scale = z / b.width) } } }
        val name = text(32, bold = true).apply { gravity = Gravity.CENTER_VERTICAL; contentDescription = "big_fish_name" }
        val line = text(28, U.BONE).apply { contentDescription = "big_fish_line" }
        val bar = io.github.excusemi.dungeonchess.fx.ui21.Slider(this, 0f, knob = false) {}.apply { isEnabled = false }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
            addView(name, LinearLayout.LayoutParams(-1, -2)); addView(bar, LinearLayout.LayoutParams(-1, U.ipx(80))); addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(4) }) }
        val key = object : FrameLayout(this) { override fun onInterceptTouchEvent(e: MotionEvent) = true }.apply { background = PanelDrawable(); contentDescription = "big_fish"; isClickable = true
            addView(sign, FrameLayout.LayoutParams(U.ipx(80), U.ipx(80), Gravity.CENTER_VERTICAL).apply { leftMargin = U.ipx(22) })
            addView(words, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = U.ipx(120); rightMargin = U.ipx(26); topMargin = U.ipx(16); bottomMargin = U.ipx(18) }); minimumHeight = U.ipx(124)
            setOnClickListener {
            when (BigFish.state) {
                BigFish.State.DOWNLOADING -> BigFish.stop()
                BigFish.State.READY -> sheets.dialog(root, getString(R.string.big_fish_ready), getString(R.string.big_fish_remove_line), listOf(Sheets.Choice(getString(R.string.big_fish_remove), "big_fish_remove", Key.Kind.RED) { BigFish.remove(this@SetupActivity) }))
                else -> BigFish.fetch(this@SetupActivity)
            } } }
        rows.addView(key, LinearLayout.LayoutParams(U.ipx(680), -2).apply { leftMargin = U.ipx(20); topMargin = U.ipx(14) })
        fun say() { name.text = title(); sign.invalidate(); bar.visibility = if (BigFish.state == BigFish.State.DOWNLOADING) View.VISIBLE else View.GONE; bar.value = BigFish.percent / 100f; bar.invalidate()
            // Ready: the green check mark says it, no words (owner 2026-12-30).
            line.visibility = if (BigFish.state == BigFish.State.READY) View.GONE else View.VISIBLE
            line.text = getString(when (BigFish.state) { BigFish.State.DOWNLOADING -> R.string.big_fish_stop; BigFish.State.FAILED -> R.string.big_fish_failed; BigFish.State.NO_ROOM -> R.string.big_fish_room; else -> R.string.big_fish_line }) }
        say(); BigFish.listener = { runOnUiThread { if (!isDestroyed && key.isAttachedToWindow) say() } }
    }

    private val KOFI = "ko-fi.com/excusemi"
    private fun aboutPage() {
        pageFrame(getString(R.string.about), null)
        fun line(size: Int, color: Int, t: String, top: Int, desc: String? = null) = text(size, color).apply { text = t; gravity = Gravity.CENTER; contentDescription = desc }.also { rows.addView(it, LinearLayout.LayoutParams(U.ipx(640), -2).apply { leftMargin = U.ipx(40); topMargin = U.ipx(top) }) }
        rows.addView(Engraved(this, "CHESS & CARDS", 66f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), LinearLayout.LayoutParams(-1, U.ipx(96)))
        // Five taps on the version: what happened to the cards (for finding a problem on the Evo itself).
        var taps = 0
        line(34, U.LIT, getString(R.string.about_version, BuildConfig.VERSION_NAME), 4, "about_version").apply {
            setOnClickListener { if (++taps == 5) { taps = 0; showHandLog() } }
            // A long press: all colours of the lights on the board, and the same picture here.
            val at = rows.childCount; var seen: View? = null
            setOnLongClickListener { colours = !colours; seen?.let { rows.removeView(it) }; seen = null
                if (colours) seen = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; contentDescription = "colours"
                    addView(BoardView(context).apply { show("8/8/8/8/8/8/8/8", false, lit = Meaning.picture.withIndex().filter { it.value != 0 }.map { Mark(null, io.github.excusemi.evo.chesscore.BoardFen.square(it.index), it.value) }) }, LinearLayout.LayoutParams(U.ipx(520), U.ipx(520)).apply { gravity = Gravity.CENTER_HORIZONTAL })
                    addView(text(30, U.BONE).apply { text = getString(R.string.about_colours); gravity = Gravity.CENTER }) }
                    .also { rows.addView(it, at, LinearLayout.LayoutParams(U.ipx(640), -2).apply { leftMargin = U.ipx(40); topMargin = U.ipx(14) }) }
                true }
        }
        line(34, U.BONE, getString(R.string.about_what), 18)
        line(32, U.DIM, getString(R.string.about_made), 10)
        if (inGame) hint(getString(R.string.update_later)) else linkRow(getString(R.string.check_update), "download", "check_update") { update.check() }
        // Support for the maker (owner, 2026-12-30): only here, never during or after a game. The Evo may have no browser: then the address itself is what helps.
        line(32, U.BONE, getString(R.string.support_line), 22)
        var address: TextView? = null
        linkRow(getString(R.string.support_kofi), "user", "support") { if (!AidlBoard.evo(this)) runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://$KOFI"))) }.onFailure { address?.setTextColor(U.LIT) } else address?.setTextColor(U.LIT) }
        address = text(32, U.DIM).apply { text = KOFI; gravity = Gravity.CENTER; contentDescription = "support_address" }.also { rows.addView(it, LinearLayout.LayoutParams(U.ipx(640), -2).apply { leftMargin = U.ipx(40); topMargin = U.ipx(6) }) }
        val pages = HelpPages(this, rows)
        val names = mapOf(Credits.Group.MAIA to R.string.thanks_maia, Credits.Group.ENGINE to R.string.thanks_engine, Credits.Group.SOUNDS to R.string.thanks_sounds, Credits.Group.FONTS to R.string.thanks_fonts)
        rows.addView(Engraved(this, getString(R.string.thanks).uppercase(), 46f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), LinearLayout.LayoutParams(-1, U.ipx(80)).apply { topMargin = U.ipx(26) })
        for ((g, list) in Credits.groups(asset(Credits.FILES[0]), asset(Credits.FILES[1]) + "\n\n" + asset(Credits.FILES[2]))) {
            pages.head(getString(names.getValue(g)))
            for (x in list) pages.answer(x.short, x.maker + "\n" + Credits.plain(x.licence), "thanks_" + g.name.lowercase())
        }
        line(32, U.DIM, getString(R.string.about_gpl, getString(R.string.app_name)), 26)
        linkRow(getString(R.string.licences_full), "book", "licences") { show(Page.LICENCES) }
        StartLog.text(this).takeIf { it.isNotEmpty() }?.let { pages.answer(getString(R.string.about_tech), it, "about_tech")
            line(30, U.DIM, getString(R.string.log_game), 14); val said = text(30, U.LIT).apply { gravity = Gravity.CENTER; contentDescription = "log_said" }
            var busy = false
            linkRow(getString(R.string.log_send), "scroll", "log_send") { if (!busy) { busy = true; said.text = getString(R.string.log_sending)
                LogBox.send(this) { k -> busy = false; said.text = if (k == null) getString(R.string.log_not_sent) else getString(R.string.log_sent, k) } } }
            linkRow(getString(R.string.log_copy), "scroll", "log_copy") { said.text = getString(if (LogBox.copy(this)) R.string.log_copied else R.string.log_failed) }
            linkRow(getString(R.string.log_share), "scroll", "log_share") { if (!LogBox.share(this)) said.text = getString(R.string.log_failed) }
            rows.addView(said, LinearLayout.LayoutParams(U.ipx(640), -2).apply { leftMargin = U.ipx(40); topMargin = U.ipx(8) }) }
    }

    // ---------- the players of this device ----------
    private val people get() = peopleNow ?: Players.load(this).also { peopleNow = it }
    /** Read again for every page: a game changes the numbers and the choices. */
    private var peopleNow: Players? = null
    private fun plate(p: Person?, title: String?, line: String) = Choose(this, null, title ?: p?.name ?: getString(R.string.guest), line, size = 122, letters = 44, small = 30).apply { pic = PlayerPics.of(this@SetupActivity, p?.pic) }
    /** The recommended opponent: as strong as he was said to be, in Card Chess with his cards as in the numbers there, else by his number. */
    private fun fits(r: Ratings.Rating?): Int? = Known.load(this).hand(ng.who1)?.let { rules.withCards(it, ng.kind) }?.let { l -> MaiaLevel.STEPS.minByOrNull { kotlin.math.abs(it - l) } } ?: Ratings.fits(r)
    /** What was said by hand, beside the number his games gave him; null: nothing was said. */
    private fun handLine(who: String, r: Ratings.Rating?): String? = Known.load(this).hand(who)?.let { h -> if (r == null || r.games == 0) getString(R.string.rating_about, h) else getString(R.string.rating_both, r.value, h) }
    private fun number(m: Mode, r: Ratings.Rating) = modeName(m) + " " + r.value
    /** "Kaartschaak 640", "Klassiek 598" under each other, the first [most] of them (two lines fit on a plate). */
    private fun levels(p: Person, most: Int): String {
        val r = Ratings.load(this).of(p.id); val played = (listOf(ng.kind) + rules.modes + Mode.FREESTYLE).distinct().filter { (r?.get(it)?.games ?: 0) > 0 }
        return (listOfNotNull(p.level?.let { getString(R.string.rating_chess, it) }) + played.map { number(it, r!!.get(it)) }).take(most).joinToString("\n").ifEmpty { getString(R.string.rating_no_games) }
    }
    private fun old() = Ratings.load(this).of(Ratings.OLD)?.takeIf { it.games > 0 }
    private fun counted(m: Mode, r: Ratings.Rating) = number(m, r) + " (" + resources.getQuantityString(R.plurals.rating_games, r.games, r.games) + ")"

    /** "Wie speelt er?": everybody who plays here, a guest and a new one. Holding a plate or its pencil changes a player. */
    private fun playersPage() {
        question(getString(if (picking == 2) R.string.who_plays_2 else R.string.who_plays), 36)
        val h = 146; var y = 150; val list = people.list
        val now = if (picking == 1) ng.who1 else ng.who2; val other = if (picking == 2) ng.who1 else ""
        for ((i, p) in list.withIndex()) {
            val taken = p.id == other
            val waits = if (Saved.of(this, p.id) != null) getString(R.string.player_waits) else null
            at(content, Choose(this, null, p.name, if (taken) getString(R.string.player_taken) else listOfNotNull(levels(p, if (waits == null) 2 else 1).ifEmpty { null }, waits).joinToString("\n"), chosen = p.id == now, size = 122, letters = 42, small = 29).apply {
                pic = PlayerPics.of(context, p.pic); margin = 116; contentDescription = "player_$i"; if (taken) alpha = 0.5f
                setOnClickListener { if (!taken) { pick(p); playersNext() } }; setOnLongClickListener { edit(p); true }
            }, 24, y, 672, h)
            at(content, Key(this, Key.Kind.SLATE, icon = "gear", iconSize = 48f).apply { contentDescription = "edit_$i"; setOnClickListener { edit(p) } }, 590, y + 28, 90, 90)
            y += h + 12
        }
        at(content, plate(null, null, getString(R.string.guest_line)).apply { contentDescription = "player_guest"; setOnClickListener { pick(null); playersNext() } }, 24, y, 672, h); y += h + 12
        if (!people.full) { at(content, Key(this, Key.Kind.GOLD, getString(R.string.player_new), labelSize = 46f).apply { contentDescription = "player_new"; setOnClickListener { edit(null) { pick(it); playersNext() } } }, 24, y + 8, 672, 120); y += 140 }
        // Numbers nobody has claimed yet stay in sight.
        old()?.let { o -> at(content, Key(this, Key.Kind.SLATE, getString(R.string.old_key), labelSize = 32f).apply { plain = true; contentDescription = "old"; setOnClickListener { askOld() } }, 24, y + 8, 672, 96); y += 112 }
        at(content, text(28, U.DIM).apply { text = getString(R.string.players_what) + " " + getString(R.string.level_cards); gravity = Gravity.CENTER; contentDescription = "hint" }, 40, y + 10, 640, 160)
    }

    /** Player [picking] is [p] from now on (null: a guest). The first player brings his own opponent, side, help, language, light and sound. */
    private fun pick(p: Person?) {
        if (picking == 2) { ng = ng.copy(who2 = p?.id ?: "", name2 = p?.name ?: ""); save(); return }
        // Playing on: only who sits there. His own choices, language and light stay as they are.
        if (from != null) { val swap = p != null && p.id == ng.who2; ng = ng.copy(who1 = p?.id ?: "", name1 = p?.name ?: "", who2 = if (swap) ng.who1 else ng.who2, name2 = if (swap) ng.name1 else ng.name2); return }
        save()
        if (p?.id.orEmpty() == ng.who1) return
        val all = Players.load(this); val now = Device.now(this)
        all.of(ng.who1)?.let { all.put(it.copy(device = now)); Players.save(this, all) }
        // Who was player 2 becomes player 1: they change places.
        val swap = p != null && p.id == ng.who2
        val mode = ng.mode
        ng = ng.own(p?.choices).let { if (playersBack == Page.OPPONENT) it.with(mode) else it }.copy(who1 = p?.id ?: "", name1 = p?.name ?: "", who2 = if (swap) ng.who1 else ng.who2, name2 = if (swap) ng.name1 else ng.name2); save()
        (p?.device ?: now).let { Device.use(this, it) }
        board?.brightness = getSharedPreferences("settings", MODE_PRIVATE).getFloat(Bright.KEY, Bright.DEFAULT).toDouble()
    }

    /** Name and picture of [p], or of a new player; [wrong]: what was not right with the name just given. */
    private fun edit(p: Person?, text: String = p?.name ?: "", pic: String = p?.pic ?: people.freePic(), wrong: String? = null, level: Int? = p?.level, then: (Person) -> Unit = { show(page) }) {
        var chosen = pic; var hand = level
        val e = EditText(this).apply {
            setText(text); hint = getString(R.string.name_title); setHintTextColor(U.DIM); setSingleLine(); selectAll(); contentDescription = "name"; gravity = Gravity.CENTER; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; filters = arrayOf(android.text.InputFilter.LengthFilter(12))
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(48)); typeface = U.atk(this@SetupActivity, true); setTextColor(U.LIT)
        }
        val ime = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        val body = FrameLayout(this); at(body, e, 0, 0, 588, 104)
        // His level: found from his own moves, or said here. Minus and plus are by hand.
        val found = p?.let { Known.load(this).found(it.id, ng.kind) }?.let(Known::about); val near = Known.BY_HAND.minByOrNull { kotlin.math.abs(it - (level ?: p?.let { x -> Known.load(this).chess(x.id, ng.kind) } ?: 800)) }!!; var last = near
        at(body, text(32, U.BONE, bold = true).apply { setText(if (found == null) getString(R.string.level_title) else getString(R.string.level_so_far, found)); gravity = Gravity.CENTER; maxLines = 1; contentDescription = "level_said" }, 0, 112, 588, 44)
        val lv = FrameLayout(this); at(body, lv, 0, 160, 588, 88)
        fun levelRow() { lv.removeAllViews()
            at(lv, ChoiceRow(this, listOf(getString(R.string.level_find), last.toString()), if (hand == null) 0 else 1, 30f, listOf("level_find", "level_hand")) { i -> hand = if (i == 0) null else last; levelRow() }, 0, 0, 384, 88)
            for ((i, by) in listOf(-100, 100).withIndex()) { val to = last + by
                at(lv, Key(this, Key.Kind.SLATE, icon = if (by < 0) "minus" else "plus", iconSize = 40f).apply { contentDescription = if (by < 0) "level_less" else "level_more"
                    if (to !in Known.BY_HAND) { isEnabled = false; alpha = 0.35f } else setOnClickListener { last = to; hand = to; levelRow() } }, 398 + i * 98, 0, 88, 88) } }
        levelRow()
        val faces = PlayerPics.ALL.keys.toList(); val views = ArrayList<View>()
        for ((i, f) in faces.withIndex()) at(body, object : View(this) {
            override fun onDraw(c: Canvas) {
                val on = f == chosen; val w = width.toFloat(); val b = PlayerPics.of(context, f); val m = if (on) 0f else U.px(9)
                c.drawBitmap(b, null, RectF(m, m, w - m, w - m), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = if (on) 255 else 150 })
                if (on) c.drawCircle(w / 2, w / 2, w / 2 - U.px(4), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(7); color = U.LIT })
            }
        }.apply { contentDescription = "pic_$f"; setOnClickListener { chosen = f; views.forEach { it.invalidate() } } }.also { views += it }, 14 + i % 4 * 144, 264 + i / 4 * 138, 128, 128)
        fun done() {
            val n = e.text.toString().trim(); val all = Players.load(this)
            all.wrong(n, p?.id)?.let { w -> edit(p, n, chosen, w, hand, then); return }
            val x = if (p == null) all.add(n, chosen).copy(level = hand).also(all::put).let { x -> if (all.list.size > 1) x else { x.copy(choices = if (from == null) ng.own() else null).also(all::put) } } else (all.of(p.id) ?: return).copy(name = n, pic = chosen, level = hand).also(all::put)
            Players.save(this, all)
            // What was said is where his numbers begin; those of somebody who has played more stay as they are.
            hand?.let { h -> Ratings.load(this).let { it.start(x.id, h, rules.helpWorth(Helping.CARDS, h)); Ratings.save(this, it) } }
                ?: p?.level?.let { Known.load(this).found(x.id, ng.kind) }?.let { f -> Ratings.load(this).let { it.again(x.id, f, rules.helpWorth(Helping.CARDS, f)); Ratings.save(this, it) } }
            ng = loaded(); then(x)
        }
        val keys = listOfNotNull(Sheets.Choice(getString(R.string.done), "name_done", Key.Kind.GOLD, ::done), p?.let { Sheets.Choice(getString(R.string.player_remove), "player_remove", Key.Kind.SLATE) { askRemove(it) } })
        val d = sheets.dialog(root, getString(if (p == null) R.string.player_new else R.string.player_one), wrong?.let { str("player_$it") }, keys, body = body, bodyHeight = 678, high = true, onClose = { ime.hideSoftInputFromWindow(root.windowToken, 0); Look.immersive(this) })
        e.setOnEditorActionListener { _, _, _ -> d.findDesc("name_done")?.performClick(); true }
        if (p == null || wrong != null) { e.requestFocus(); e.post { ime.showSoftInput(e, 0) } }
    }

    private fun askRemove(p: Person) {
        val waits = Saved.of(this, p.id) != null; val games = Ratings.load(this).of(p.id)?.games ?: 0
        val gone = listOfNotNull(if (games > 0) resources.getQuantityString(R.plurals.remove_games, games, games) else null, if (waits) getString(R.string.remove_waits) else null).joinToString("\n").ifEmpty { getString(R.string.remove_nothing) }
        sheets.dialog(root, getString(R.string.player_remove_ask, p.name), gone, listOf(
            Sheets.Choice(getString(R.string.player_remove), "remove_yes", Key.Kind.RED) { Players.drop(this, p.id); ng = loaded(); save(); show(page) },
            Sheets.Choice(getString(R.string.no), "remove_no") {}))
    }

    /** Whose are the numbers from before there were players? */
    private fun askOld() {
        val o = old() ?: return; val line = Mode.entries.filter { o.get(it).games > 0 }.joinToString("\n") { counted(it, o.get(it)) }
        val all = people
        sheets.dialog(root, getString(R.string.old_title), line, all.list.map { p -> Sheets.Choice(p.name, "old_" + all.list.indexOf(p)) { claim(p) } } +
            listOfNotNull(if (all.full) null else Sheets.Choice(getString(R.string.player_new), "old_new", Key.Kind.GOLD) { edit(null) { claim(it) } }, Sheets.Choice(getString(R.string.old_nobody), "old_nobody") {
                sheets.dialog(root, getString(R.string.rating_reset_ask_old), line, listOf(
                    Sheets.Choice(getString(R.string.rating_reset_yes), "reset_yes", Key.Kind.RED) { Ratings.load(this).let { it.reset(Ratings.OLD); Ratings.save(this, it) }; show(page) },
                    Sheets.Choice(getString(R.string.no), "reset_no") {}))
            }))
    }
    /** For a kind of game where [p] has a number already he says which one stays. */
    private fun claim(p: Person, old: Set<Mode> = emptySet(), left: List<Mode> = Ratings.load(this).clash(p.id)) {
        val m = left.firstOrNull()
        if (m == null) {
            Players.claim(this, p.id, old); peopleNow = null
            // Who claims them is who played here last.
            if (ng.who1.isEmpty()) { ng = ng.copy(who1 = p.id, name1 = p.name); save() }
            show(page); return
        }
        val r = Ratings.load(this); val rest = left.drop(1); fun number(x: Ratings.Rating) = getString(R.string.old_number, x.value, resources.getQuantityString(R.plurals.rating_games, x.games, x.games))
        sheets.dialog(root, modeName(m), getString(R.string.old_which, p.name), listOf(
            Sheets.Choice(number(r.of(p.id)!!.get(m)), "keep_own") { claim(p, old, rest) }, Sheets.Choice(number(r.of(Ratings.OLD)!!.get(m)), "keep_old") { claim(p, old + m, rest) }))
    }

    /** Everything the licences ask for: the LICENSES files row by row, then the complete texts. */
    private fun licencePage() {
        pageFrame(getString(R.string.licences), null)
        val pages = HelpPages(this, rows)
        fun para(t: String, size: Int = 30, color: Int = U.BONE) = rows.addView(text(size, color).apply { text = t; setLineSpacing(U.px(6), 1f) }, LinearLayout.LayoutParams(U.ipx(648), -2).apply { leftMargin = U.ipx(36); topMargin = U.ipx(16) })
        for (f in Credits.FILES) for (b in Credits.parse(asset(f))) when (b) {
            is Credits.Head -> pages.head(b.text)
            is Credits.Para -> para(b.text)
            is Credits.Code -> para(b.text, 28, U.DIM)
            is Credits.Row -> pages.answer(b.title, b.cells.filter { it.second.isNotEmpty() }.joinToString("\n") { (k, v) -> "$k: $v" }, "licence_row")
        }
        for ((path, title) in Credits.TEXTS) { pages.head(title); para(Credits.reflow(asset(path)), 28) }
    }

    private fun showHandLog() {
        val tv = text(28).apply { text = io.github.excusemi.dungeonchess.fx.hand.HandLog.text(this@SetupActivity); setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(20)); setTextIsSelectable(true) }
        sheets.dialog(root, null, null, emptyList(), body = ScrollView(this).apply { addView(tv) }, bodyHeight = 1300)
    }

    /** The button on the home screen, only when there is a newer version; and the dialog, wherever it is open. */
    private fun showUpdate() {
        update.refresh()
        val box = updateBox ?: return
        box.removeAllViews()
        val info = Updater.available(this) ?: return
        box.addView(Key(this, Key.Kind.GOLD, Updater.progress?.let { getString(R.string.update_downloading) } ?: getString(R.string.update_to, info.versionName), "download", labelSize = 40f, iconSize = 52f).apply {
            leftAligned = true; contentDescription = "update"; setOnClickListener { Updater.settle(); update.show() }
        }, FrameLayout.LayoutParams(-1, -1))
    }

}

/** A small pencil, its top at the right at [x]. */
private fun pencil(c: Canvas, x: Float, y: Float) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = U.DIM; strokeWidth = U.px(6); strokeCap = Paint.Cap.ROUND }
    c.drawLine(x - U.px(18), y, x, y - U.px(18), p); p.strokeWidth = U.px(3); c.drawLine(x - U.px(24), y + U.px(6), x - U.px(16), y - U.px(2), p)
}

/** Who plays, over the opponents: a dark strip and not a plate of iron, so that it is not one of them. [level] empty: only the name. */
private class PlayerPlate(context: Context, private val pic: android.graphics.Bitmap, private val name: String, private val level: String, private val pencil: Boolean) : View(context) {
    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val r = RectF(U.px(2), U.px(2), width - U.px(2), h - U.px(2)); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = 0xB8100C0A.toInt(); c.drawRoundRect(r, h / 2, h / 2, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = U.px(3); p.color = 0x66ECE0C8; c.drawRoundRect(r, h / 2, h / 2, p); p.style = Paint.Style.FILL; p.color = Color.WHITE
        val s = h - U.px(16); c.drawBitmap(pic, null, RectF(U.px(8), U.px(8), U.px(8) + s, U.px(8) + s), p)
        val x = s + U.px(26); val room = width - x - U.px(if (pencil) 76 else 36)
        val t = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true) }
        fun line(text: String, size: Int, y: Float, ink: Int) { t.textSize = U.px(size); t.color = ink; val w = t.measureText(text); if (w > room) t.textSize *= room / w; c.drawText(text, x, y - (t.ascent() + t.descent()) / 2, t) }
        line(name, 38, if (level.isEmpty()) h / 2 else h * 0.32f, U.BONE); if (level.isNotEmpty()) line(level, 32, h * 0.70f, U.LIT)
        if (pencil) pencil(c, width - U.px(38), h / 2 + U.px(8))
    }
}

/** A set to choose: a corner of its board with its own pieces, and its name; the chosen one on bronze. */
class SetKey(context: Context, val of: PieceArt.Look, private val name: String) : View(context) {
    var on = false; set(v) { field = v; isSelected = v; invalidate() }
    init { isClickable = true; contentDescription = "set_" + of.name.lowercase() }
    override fun onDraw(c: Canvas) {
        val h = height - U.px(4); Painted.draw(c, context, if (on) Painted.Face.BRONZE else Painted.Face.IRON, RectF(0f, 0f, width.toFloat(), h))
        val s = U.px(48); val x = U.px(36); val y = (h - 2 * s) / 2; val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.save(); c.translate(x, y); p.color = 0xFF0C0A0A.toInt(); c.drawRect(-U.px(4), -U.px(4), 3 * s + U.px(4), 2 * s + U.px(4), p)
        c.clipRect(0f, 0f, 3 * s, 2 * s); PieceArt.board(c, context, 8 * s, of)
        for ((i, k) in "knqNPK".withIndex()) PieceArt.onSquare(c, context, k, (i % 3 + 0.5f) * s, (i / 3 + 0.5f) * s, s, of)
        c.restore(); val l = x + 3 * s + U.px(4)
        U.label(c, context, name, (l + width) / 2, h / 2, U.px(36), width - l - U.px(24), if (on) Painted.DARK else Painted.CREAM, Paint.Align.CENTER, plain = true)
    }
}

/** A seat chip (seat()): the piece in a well, the name engraved, the colour or Maia's level under it, a "hulp" badge. */
class SeatChip(context: Context, white: Boolean, private val name: String, sub: String, private val badge: String?, private val pencil: Boolean = false) : View(context) {
    private val NAME = 120
    /** The number of this player in this kind of game. */
    var rating = ""
    /** Dragged past the middle it shows the other king already. */
    var white = white; set(v) { if (v != field) { field = v; invalidate() } }
    var sub = sub; set(v) { if (v != field) { field = v; invalidate() } }
    init { isClickable = true }
    override fun onDraw(c: Canvas) {
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        U.shadow(c, r, U.px(8)); U.plate(c, r)
        well(c, RectF(U.px(14), U.px(14), U.px(114), U.px(136)))
        PieceArt.draw(c, context, if (white) 'K' else 'k', U.px(18 + 92 / 2f), U.px(28 + 92 / 2f), U.px(92f))
        // A long name in ordinary letters: smaller, then on two lines, never cut and never too small to read.
        val room = width - U.px(NAME + 16); val mid = U.px(if (rating.isEmpty()) 50 else 38)
        if (!U.needsPlain(context, listOf(name), room)) U.label(c, context, name, U.px(NAME), mid, U.px(40), room, U.BONE, Paint.Align.LEFT)
        else android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); color = U.BONE }.let { p ->
            val (size, rows) = rows(name, room) { s, t -> p.textSize = U.px(s); p.measureText(t) }; p.textSize = U.px(size)
            rows.forEachIndexed { i, l -> c.drawText(l, U.px(NAME), mid + (i - (rows.size - 1) / 2f) * p.textSize * 1.08f - (p.ascent() + p.descent()) / 2, p) }
        }
        val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, bold = true); textSize = U.px(30); color = U.DIM }
        c.drawText(sub, U.px(NAME + 2), U.px(if (rating.isEmpty()) 106 else 82) - (tp.ascent() + tp.descent()) / 2, tp)
        if (rating.isNotEmpty()) { tp.color = U.LIT; tp.textSize = U.px(small(rating, room) { s, t -> tp.textSize = U.px(s); tp.measureText(t) }); c.drawText(rating, U.px(NAME + 2), U.px(120) - (tp.ascent() + tp.descent()) / 2, tp) }
        if (pencil) {
            // A small pencil: tap to change the name.
            pencil(c, width - U.px(24), U.px(if (rating.isEmpty()) 126 else 90))
        }
        if (badge != null) {
            // On the foot of the piece's well: there is always room, whatever the name or colour.
            val br = RectF(U.px(14), U.px(98), U.px(114), U.px(138))
            U.plate(c, br, Painted.Face.BRONZE)
            U.label(c, context, badge, br.centerX(), br.centerY(), U.px(28), U.px(88), 0xFF1A1208.toInt(), plain = true)
        }
    }

    companion object {
        /** The letters of the level: "Niveau 2200" is wider than "Level 2200" and ran off the plate. */
        fun small(t: String, room: Float, wide: (Int, String) -> Float) = (30 downTo 22).firstOrNull { wide(it, t) <= room } ?: 22
        /** The letters (28 down to 24) and lines of a long name in [room]; two lines at a space, else where the first is full. */
        fun rows(name: String, room: Float, wide: (Int, String) -> Float): Pair<Int, List<String>> {
            for (s in 28 downTo 24) if (wide(s, name) <= room) return s to listOf(name)
            for (s in 28 downTo 22) for (k in name.indices.reversed()) if (name[k] == ' ' && wide(s, name.substring(0, k)) <= room && wide(s, name.substring(k + 1)) <= room) return s to listOf(name.substring(0, k), name.substring(k + 1))
            for (s in 26 downTo 18) { val k = (name.length - 1 downTo 1).firstOrNull { wide(s, name.substring(0, it) + "-") <= room } ?: continue
                if (wide(s, name.substring(k)) <= room) return s to listOf(name.substring(0, k).trimEnd() + "-", name.substring(k).trimStart()) }
            return 18 to listOf(name)
        }
    }
}

internal fun well(c: Canvas, r: RectF, radius: Float = U.px(14)) {
    c.drawRoundRect(r, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0D0B12.toInt() })
    c.drawRoundRect(r, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(2); color = 0xFF4A3E26.toInt() })
}

/** The view under this one with that content description. */
internal fun View.findDesc(d: String): View? = if (contentDescription == d) this else (this as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { g.getChildAt(it).findDesc(d) } }
