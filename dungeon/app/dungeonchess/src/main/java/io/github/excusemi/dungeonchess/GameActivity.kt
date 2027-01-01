package io.github.excusemi.dungeonchess

import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.PieceColor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.random.Random

/** The engine is loaded on the worker thread before its first use. */
object Engines {
    @Volatile private var engine: Engine? = null
    fun get(context: android.content.Context): Engine = engine ?: synchronized(this) {
        engine ?: runCatching { Maia(OrtMaiaNet(context.assets.open("maia3-5m.onnx").use { it.readBytes() })) as Engine }
            .onFailure { Log.e("Dungeon", "Maia failed to load, using the fallback", it) }
            .getOrElse { FallbackEngine() }.also { engine = it }
    }
    @Volatile private var foe: Engine? = null
    /** The opponent's own network; the small one if it does not load. */
    fun foe(context: android.content.Context): Engine = foe ?: synchronized(this) {
        foe ?: (runCatching { Maia(OrtMaiaNet(context.assets.open("maia3-23m-int8.onnx").use { it.readBytes() })) as Engine }
            .onFailure { Log.e("Dungeon", "The medium network failed to load, using the small one", it) }.getOrNull() ?: get(context)).also { foe = it }
    }
    /** Which one the opponent plays with, for the log. */
    val foeName get() = foe.let { f -> if (f == null) "not loaded" else if (f is FallbackEngine) "no network" else if (f === engine) "small network" else "medium network" }
    private var warmed = false
    /** Loaded, and used once: the first question takes much longer than the next ones. On the start screen already, so the first turn does not wait for it. */
    fun warm(context: android.content.Context) = synchronized(this) {
        if (!warmed) { warmed = true; val took = ArrayList<Long>(); val t = SystemClock.uptimeMillis(); val p = io.github.excusemi.evo.chesscore.ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"); for (e in listOf(::get, ::foe)) { val from = SystemClock.uptimeMillis(); runCatching { e(context).analyze(p, 600) }; took += SystemClock.uptimeMillis() - from }
            Log.i("DungeonQA", "engine_warm ${SystemClock.uptimeMillis() - t} ms"); StartLog.add(context.applicationContext, "networks ready: small ${took[0]} ms, the opponent's ($foeName) ${took[1]} ms") }
    }
}

private typealias Lying = io.github.excusemi.dungeonchess.fx.table.LyingRow

class GameActivity : AppCompatActivity(), Host, Boss.Table, Look.Broad {
    private companion object {
        /** One tone for a lost and one for a found board in this time. */
        const val TONE_MS = 30_000L
        /** How long the card that lasts several turns says what it wants. */
        private const val ASK_BLUETOOTH = 7
        /** A card lying on the table of a phone, mockup pixels, at most. */
        const val LOW_CARD = 144
        const val TASK_MS = 4000L
        /** One small card of a hint with its room, on a phone. */
        const val HINT_W = 67
        /** The paw over her cards, picture pixels. */
        const val PAW_W = 125; const val PAW_H = 90
        /** Two players: from the first status chip to the second, the eye lies between them. */
        const val CHIP_GAP = 180
    }
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(io.github.excusemi.dungeonchess.Look.fixedScale(base))

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val checker = Executors.newSingleThreadExecutor()
    private lateinit var dg: DungeonGame
    private lateinit var board: AidlBoard
    private var fxOrNull: GameFx? = null
    private var fx: GameFx
        get() = fxOrNull!!
        set(v) { fxOrNull = v }
    private lateinit var boardView: BoardView
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var clocks: TextView
    private lateinit var missions: TextView
    private lateinit var activeBox: LinearLayout
    private lateinit var liftCard: TextView
    private var railFrame: FrameLayout? = null
    private var builtSplit = false
    private var builtFor: GameSetup? = null
    private var builtYouBlack = false
    /** One player as Black: the bottom of the v2.1 table is Black's. */
    /** One human against Maia: Maia's mission is hers alone. */
    private fun secretMission(c: PieceColor) = dg.isBot(c) && !dg.isBot(c.opposite)

    private fun youBlackOf(s: GameSetup) = s.white.kind == PlayerKind.MAIA && s.black.kind == PlayerKind.HUMAN
    private var missionsBlack: TextView? = null
    private var liftCardBlack: TextView? = null
    private var activeKey = ""
    private var legendCard: View? = null
    /** Where the token tray sits (one per human seat in the two-sided layout). */
    private lateinit var buttons: FrameLayout
    private val trays = mutableMapOf<PieceColor, TokenTray>()
    private var playZone: View? = null
    private lateinit var stage: FrameLayout
    /** Everything that lies over the table; the back key and Android's back close the top one. */
    private lateinit var sheets: Sheets

    /** Back on the table itself asks first while a game is under way; the game stays saved either way. */
    private fun leave(c: PieceColor) {
        // Battle: back takes the card that waits for the board to the hand first.
        if (dg.inPlay?.side == c && dg.cancelCard()) { refresh(); return }
        if (dg.ended != null || dg.game.moves.isEmpty()) { finish(); return }
        dg.paused = true
        sheets.dialog(stage, getString(R.string.leave_title), getString(R.string.leave_game), listOf(
            Sheets.Choice(getString(R.string.leave_stay), "leave_stay", io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD) {},
            Sheets.Choice(getString(R.string.leave_go), "leave_go") { savedPly = -1; saveProgress(); goHome() }),
            angle = seatOf(c), onClose = { dg.paused = false; refresh() })
    }
    /** How far a sheet turns so that [c] can read it. */
    private fun seatOf(c: PieceColor) = if (setup.twoHumans) setup.seat(c == PieceColor.WHITE) else 0
    private var reviewPanel: View? = null
    /** Repaints the end screen's lesson button and light line when [DungeonGame.lesson] changes. */
    private val lessonUi = mutableListOf<() -> Unit>()
    private var lessonShown: Mistake? = null
    /** "A bit stronger next time?" was tapped: the setup for the next game. */
    private var nextSetup: GameSetup? = null
    /** The settings were changed from this game: what the next one is made of. */
    private var later: GameSetup? = null
    /** The choices as they were when the settings were opened from the menu; null while they are closed. */
    private var settingsWas: NewGame? = null
    private var menuClose: (() -> Unit)? = null
    private var settingsFor: PieceColor? = null
    private var autoplay = false
    private var connected: Boolean? = null
    private val rnd = Random(System.nanoTime())
    private lateinit var setup: GameSetup
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StartLog.started(applicationContext, savedInstanceState != null, applicationContext.resources.configuration)
        sheets = Sheets(this) { leave(humanSide()) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Look.immersive(this, upright = runCatching { GameSetup.parse(intent.getStringExtra(EXTRA_SETUP)).twoHumans }.getOrDefault(false))
        // The picture of a phone's game goes on behind the camera; its places keep clear of it ([PhoneTable]).
        if (android.os.Build.VERSION.SDK_INT >= 28 && phoneTable() != null) window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        // After the process was killed: the game as it was saved, not the one it started as.
        // The same after a change of language. Only its own save: what is there can be an older game.
        val kept = savedInstanceState?.let { b -> gameId = b.getString("id") ?: gameId; Saved.byId(this, gameId) }
        if (kept != null) intent.putExtra(EXTRA_SETUP, kept.getJSONObject("setup").toString()).putExtra("resume_fen", kept.getString("fen")).putExtra("resume_state", kept.optJSONObject("state")?.toString())
        else savedInstanceState?.getString("setup")?.let { intent.putExtra(EXTRA_SETUP, it) }
        // A practice game that was still being set up: nothing is saved of it yet.
        if (kept == null) savedInstanceState?.getString("play_fen")?.let { playFrom(it, savedInstanceState.getString("play_state").orEmpty()) }
        settingsWas = NewGame.parse(savedInstanceState?.getString("settings_was")); settingsFor = savedInstanceState?.getString("settings_for")?.let(PieceColor::valueOf)
        setup = Players.load(this).resolve(GameSetup.parse(intent.getStringExtra(EXTRA_SETUP)))
        autoplay = intent.getBooleanExtra(EXTRA_AUTOPLAY, false)
        buildUi()
        makeBoard()
        newGame(setup)
        worker.execute { Openings.load(applicationContext); OpeningsNext.load(applicationContext); Book.load(applicationContext) }
        worker.execute { Engines.warm(applicationContext) }
        if (BuildConfig.DEBUG) Tactics.onSearch = { if (Looper.myLooper() == Looper.getMainLooper()) Log.e("DungeonQA", "search on the screen's thread", Throwable()) }
    }

    /** The board this game is played on: a real one, or on a phone the drawn one. */
    private fun makeBoard() {
        board = (if (setup.twoHumans && duo == null) AidlBoard::real else { c, on -> AidlBoard.create(c, on) })(this) { up ->
            if (board !is TouchBoard && (up || connected == true)) boardTone(up)
            connected = up; if (up) found = true
            if (::dg.isInitialized) SystemClock.uptimeMillis().let { if (up) dg.boardBack(it) else dg.boardLost(it) }
            if (up && ::dg.isInitialized) { if (switched) { switched = false; dg.otherBoard(SystemClock.uptimeMillis()) }; handOn() }
            refresh()
        }
        board.brightness = getSharedPreferences("settings", MODE_PRIVATE).getFloat(Bright.KEY, Bright.DEFAULT).toDouble()
        // Not found at once: a phone says so, with a way to connect.
        val b = board; lookFrom = SystemClock.uptimeMillis(); found = false; lookedLongEnough(b)
        if (phone != null) main.postDelayed({ if (connected == null && board === b && !isDestroyed) { connected = false; if (::dg.isInitialized) dg.boardLost(SystemClock.uptimeMillis()); refresh() } }, 4000)
    }

    private fun lookedLongEnough(b: AidlBoard) { if (phone != null) main.postDelayed({ if (board === b && !isDestroyed && ::dg.isInitialized) refresh() }, BoardCheck.PATIENCE_MS + 50) }
    /** A first connection to an Air takes a while: so long as nothing is in its way it is still being looked for. */
    private var lookFrom = 0L; private var found = false
    private val looksForBoard get() = !found && BoardCheck.step(false, true, AirWire.allowed(this), AirWire.on(this), true, false, SystemClock.uptimeMillis() - lookFrom) == BoardCheck.Step.LOOKING

    /** The pieces are moved on the screen ([TouchHand]), or stand on a real board. */
    private val touchHand = TouchHand { (board as? TouchBoard)?.pieces(it) }
    private val fingers = object : BoardView.Fingers {
        override fun down(sq: String): Boolean { use(); return touchHand.down(sq, dg).also { refresh() } }
        override fun up(sq: String?, dragged: Boolean) { touchHand.up(sq, dragged, dg); refresh() }
        override val held get() = touchHand.up?.let { it to touchHand.piece }
    }
    /** On the screen the other side moves by itself: where it came from and went to stays marked until a piece is picked up. */
    private var hisMove: Pair<String, String>? = null
    private fun handOn() {
        hisMove = null
        val on = board is TouchBoard && (phone != null || duo != null); boardView.fingers = if (on) fingers else null; dg.game.sure = on; Log.i("DungeonQA", "touch $on")
        if (on) touchHand.start(dg)
    }
    /** Goes on with this game on the screen, or on a real board: there the lights say where the pieces go. */
    private var switched = false
    private fun playOn(touch: Boolean) {
        val was = AidlBoard.touch(this); AidlBoard.touch(this, touch)
        if (touch != was) {
            // Another page, with another size of board: the game goes on from its save, as after a change of language.
            if (canChoose && ::dg.isInitialized) { savedPly = -1; saveProgress(); StartLog.asked = true; recreate(); return }
            switched = !touch; newBoard()
        }
        if (!touch) findBoard()
        refresh()
    }
    private fun newBoard() { driver.stop(); board.setPlacementListener(null); board.close(); connected = null; boardView.fingers = null; dg.game.sure = false; makeBoard(); board.setPlacementListener(onBoard); board.open() }
    /** [BoardCheck] had the connection for a moment: this game has its own board again. */
    private fun ownBoard() { if (isDestroyed || isFinishing || away) return; if (AidlBoard.touch(this)) newBoard() else { board.leave(); board.open() } }
    /** A phone, with one player or with two: the pieces can be moved on the screen or on a real board. */
    private val canChoose get() = AidlBoard.choice(this) && (phone != null || setup.twoHumans && phoneTable() != null)
    private fun askBoard(c: PieceColor = PieceColor.WHITE) { if (AidlBoard.choice(this) && (!setup.twoHumans || canChoose)) BoardChoice.ask(sheets, stage, this, connected, seatOf(c), ::ownBoard, ::playOn) else findBoard() }

    // Lost: one soft tone, only when it lasts. Back: one, only when the loss was heard. A loose plug: one of each in 30 s (V062).
    private var toldLost = false; private var lostToneAt = -TONE_MS; private var backToneAt = -TONE_MS
    private val tellLost = Runnable { SystemClock.uptimeMillis().let { if (!away && it - lostToneAt >= TONE_MS) { lostToneAt = it; toldLost = true; io.github.excusemi.dungeonchess.fx.sound.SoundEngine.boardTone(false) } } }
    private fun boardTone(up: Boolean) {
        main.removeCallbacks(tellLost)
        if (up && connected == null && !cameBack) return
        (fxOrNull as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.comeBack()
        if (!up) { main.postDelayed(tellLost, 2000); return }
        val now = SystemClock.uptimeMillis()
        if (toldLost && now - backToneAt >= TONE_MS) { backToneAt = now; io.github.excusemi.dungeonchess.fx.sound.SoundEngine.boardTone(true) }
        toldLost = false
    }
    /** Phone, no board: a tap on the plate that says so looks again, and asks for Bluetooth when that is what is missing. */
    private fun findBoard() {
        if (connected == true || !AidlBoard.air(this)) return
        if (!AirWire.allowed(this)) { BoardCheck.asked(this, true); requestPermissions(AirWire.needed, ASK_BLUETOOTH); return }
        if (!AirWire.on(this)) runCatching { @Suppress("DEPRECATION", "MissingPermission") startActivityForResult(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), ASK_BLUETOOTH) }
        board.leave(); board.open()
    }
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) { super.onRequestPermissionsResult(code, names, results); if (code == ASK_BLUETOOTH && AirWire.allowed(this)) findBoard() }
    /** This screen continues a saved game: everything stands there at once, silently. */
    private var cameBack = false

    /** The next game after [s]: never a Battle while it is hidden. */
    private fun offer(s: GameSetup) = s.offered(rules(), NewGame.load(this)).stronger(this)

    /** This game, written down for watching it again. */
    private var tape: Tape? = null

    private fun newGame(next: GameSetup) {
        // Another game: which of the two brothers begins is drawn again.
        val s = if (::dg.isInitialized && !next.practice && next.joined < 0) next.drawn(rnd) else next
        tape?.leave(); tape = null
        if (::dg.isInitialized) dg.close()
        setup = s
        // The two-sided layout only for two humans: rebuild when that changes.
        // Everything on the table that shows the setup (Maia's level, the die, the seats) is built for this one.
        if (s != builtFor) { fxOrNull?.release(); fxOrNull = null; buildUi() }
        reviewPanel?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; reviewPanel = null; lessonUi.clear(); endGuides.clear(); lessonShown = null; nextSetup = null; later = null
        hidden21.forEach { it.visibility = View.VISIBLE }; hidden21.clear(); endScene?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; endScene = null
        io.github.excusemi.dungeonchess.fx.hand.CardInfo.let { i -> i.costs = CardType.entries.map { rules().cost(it) }.toIntArray(); i.rules = rules() }
        // A fresh effects layer per game (hands, graveyards, eval bar).
        fxOrNull?.release()
        listOf(slots.handWhite, slots.handBlack, slots.evalBar, slots.background, slots.banner, slots.dm, slots.graveyardWhite, slots.graveyardBlack).forEach { it.removeAllViews() }
        listOfNotNull(slots.dm2, slots.banner2, slots.dmOrb).forEach { it.removeAllViews() }
        fx = io.github.excusemi.dungeonchess.fx.DungeonFx(this)
        fx.attach(slots)
        (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.let { it.phone = phone?.high ?: 0; it.wide = broad }; phone?.let { t -> fx.handView(humanSide21())?.let { h -> h.cardWide = U21.px(t.card); handUp = false; if (t.big) h.onStand = { up -> standUp(h, up) } }; seatPhone() }
        duo?.let { d -> duoSide = null; for (c in PieceColor.entries) fx.handView(c)?.cardWide = U21.px(d.card) }
        (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.let { f ->
            f.botSpeed = if (s.botSpeed == "fast") 0.5f else 1f
            f.moments = io.github.excusemi.dungeonchess.fx.Moments(rules().rhymeEveryMoves)
            // Leerling: the gauge only, no numbers on her side (BUILD-SPEC 8.4).
            f.gaugeOnly = s.tutored
            intent.getStringExtra("demo_rolls")?.split(',')?.mapNotNull { it.trim().toIntOrNull()?.takeIf { r -> r in 1..20 } }?.let { f.forcedRolls.addAll(it) }
        }
        activeKey = ""
        dg = DungeonGame(s, rules(), EngineProxy(), this, rnd)
        dg.missionPool = Mission.load(Texts.get(this)); dg.bookFor = bookShown()
        // A practice game counts for nothing here either: not the opening somebody wants to play next, not the openings met.
        if (!s.practice) {
            dg.onBook = ::booked
            dg.bookWant = prefs().getString("book_want", null)
            dg.onWanted = { prefs().edit().remove("book_want").apply() }
            dg.openingNew = { side, o -> OpeningsMet.add(this, setup[side == PieceColor.WHITE].who, o) }
        }
        if (!autoplay && !s.practice) main.postDelayed({ if (!isDestroyed && !cameBack) askBook() }, 900)
        dg.botDemo = intent.getBooleanExtra("demo_bot_card", false)
        intent.getStringExtra("demo_hand_black")?.let { h -> dg.forcedHandBlack = h.split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id.trim() } } }
        intent.getStringExtra("demo_hand")?.let { h -> dg.forcedHand = h.split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id.trim() } } }
        // Once: a rematch after a continued game starts from the start position.
        val on = intent.hasExtra("play_on"); intent.removeExtra("play_on"); playFen = if (on) intent.getStringExtra("resume_fen") else null; playState = if (on) intent.getStringExtra("resume_state") else null
        if (on || !intent.hasExtra("resume_state")) gameId = java.util.UUID.randomUUID().toString() else intent.getStringExtra("resume_id")?.takeIf { it.isNotEmpty() }?.let { gameId = it }
        intent.removeExtra("resume_id")
        intent.getStringExtra("resume_fen")?.let { fen -> runCatching { dg.game.newGame(fen) } }
        // Played on from Look back: the pieces are put up first, then it begins like any game.
        if (intent.hasExtra("resume_state") && !on) { cameBack = true; (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.comeBack() } else { cameBack = false; io.github.excusemi.dungeonchess.fx.sound.SoundEngine.release(true) }
        intent.getStringExtra("resume_state")?.let { t -> runCatching { dg.restore(org.json.JSONObject(t)) } }
        intent.removeExtra("resume_fen"); intent.removeExtra("resume_state")
        if (!autoplay) tape = Tape.open(File(filesDir, "replays"), gameId, s, dg, clock = SystemClock::uptimeMillis, app = BuildConfig.VERSION_CODE).also { Tape.on = it }
        savedPly = -1
        // Black against Maia sits at Black's end: the screen turns to that side (the Evo's own seat setting can switch it off).
        Log.i("DungeonQA", "setup " + s.toJson())
        if (!s.practice && s.joined < 0) setupFirstAdventure(s)
        board.setPlacementListener(onBoard)
        if (cameBack) dg.goOn(SystemClock.uptimeMillis())
        if (connected == true) handOn()
        refresh()
        intent.getStringExtra("demo_mood")?.let { m -> main.postDelayed({ (fxOrNull as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.feel(m) }, 1500) }
    }

    /** Waits for the model on the worker thread. */
    private inner class EngineProxy : Engine {
        override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int, oppoElo: Int) =
            Engines.get(applicationContext).analyze(position, elo, oppoElo)
        override fun opponent(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int) = Engines.foe(applicationContext).analyze(position, elo, elo)
    }

    /** The moment a practice game begins with ([PlayOn.start]), for as long as nothing of it is saved. */
    private var playFen: String? = null; private var playState: String? = null
    private fun playFrom(fen: String, state: String) { intent.putExtra("resume_fen", fen).putExtra("resume_state", state).putExtra("play_on", true) }
    /** Once more: a practice game from the same moment, any other one from the start. */
    private fun again(next: GameSetup) {
        if (!setup.practice) { newGame(next); return }
        val id = gameId; val dir = File(filesDir, "replays"); val same = setup
        // After its tape is written.
        Tape.writer.execute { val p = PlayOn.again(dir, id); main.post { if (!isDestroyed && gameId == id) { if (p == null) newGame(next.copy(practice = false)) else { playFrom(p.fen, p.start(p.choices()).toString()); newGame(same) } } } }
    }

    private lateinit var slots: FxSlots

    private fun buildUi() {
        // On a phone between two players they always sit opposite each other (owner, 12-29).
        if (setup.twoHumans && DuoTable.of(this) != null && (setup.whiteSeat != 0 || setup.blackSeat != 180)) setup = setup.copy(whiteSeat = 0, blackSeat = 180)
        builtFor = setup
        phone = if (setup.twoHumans) null else phoneTable(); duo = if (setup.twoHumans) DuoTable.of(this) else null; duos.clear(); duoSide = null; frame21 = null; phoneBoss = null; handSlot = null; talkSlot = null
        railFrame = null; missionsBlack = null; liftCardBlack = null; activeKey = ""; buttonState = ""
        stage = FrameLayout(this)
        val background = FrameLayout(this)
        stage.addView(background, FrameLayout.LayoutParams(if (broad) io.github.excusemi.dungeonchess.fx.ui21.U.let { it.init(this); it.ipx(WideTable.PANE) } else -1, -1))
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val pad = (8 * dp).toInt()
        val content = LinearLayout(this).apply { orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        stage.addView(content, FrameLayout.LayoutParams(-1, -1))
        val fxLayer = FrameLayout(this)
        stage.addView(fxLayer, FrameLayout.LayoutParams(-1, -1))
        // Question state: purple light along the screen edge.
        io.github.excusemi.dungeonchess.fx.ui21.U.init(this)
        qEdge = io.github.excusemi.dungeonchess.fx.ui21.AskLight(this).apply { visibility = View.GONE }
        stage.addView(qEdge, FrameLayout.LayoutParams(-1, -1))
        // "Overslaan" sits small in the top right while the first adventure guides (UX 2).
        skipKey = DungeonButton(this, Texts.pick(this, "ui.first.skip") ?: "Skip", sizeSp = 14f).apply {
            visibility = View.GONE; contentDescription = "skip_first"; setOnClickListener { skipFirst() }
        }
        stage.addView(skipKey, FrameLayout.LayoutParams(-2, (48 * dp).toInt(), Gravity.TOP or Gravity.END).apply { setMargins(0, (104 * dp).toInt(), (8 * dp).toInt(), 0) })

        status = TextView(this).apply { textSize = 19f; setTextColor(0xFFFFE6A8.toInt()); typeface = resources.getFont(R.font.cinzel); gravity = Gravity.CENTER; setShadowLayer(6f, 0f, 2f, 0xFF000000.toInt()) }
        detail = TextView(this).apply { textSize = 15f; setTextColor(0xFFE8DCF4.toInt()); gravity = Gravity.CENTER; minLines = 2; setShadowLayer(6f, 0f, 2f, 0xFF000000.toInt()) }
        clocks = TextView(this).apply { textSize = 16f; setTextColor(0xFFD8CCE8.toInt()); gravity = Gravity.CENTER }
        missions = TextView(this).apply { textSize = 12f; setTextColor(0xFFB8A8D0.toInt()); gravity = Gravity.CENTER }
        val handBlack = FrameLayout(this); val handWhite = FrameLayout(this)
        val graveWhite = FrameLayout(this); val graveBlack = FrameLayout(this)
        val evalSlot = FrameLayout(this)
        val bannerSlot = FrameLayout(this)
        val dmSlot = FrameLayout(this)
        boardView = BoardView(this).apply { onTap = { sq -> dg.tap(sq) } }
        // No button row: each player has a token tray; tokens are dragged into the play area (ART-DIRECTION.md).
        trays.clear()
        buttons = FrameLayout(this)
        val trayWhite = TokenTray(this, stage) { playZone }
        trays[PieceColor.WHITE] = trayWhite
        buttons.addView(trayWhite, FrameLayout.LayoutParams(-1, -2))
        activeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        liftCard = TextView(this).apply {
            textSize = 15f; setTextColor(0xFF2B1D12.toInt()); visibility = View.GONE; setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
            setBackground(android.graphics.drawable.GradientDrawable().apply { cornerRadius = 4 * dp; setColor(0xFFC9AA78.toInt()); setStroke((2 * dp).toInt(), 0xFF5A3C1C.toInt()) })
        }

        val boardRow = LinearLayout(this).apply { gravity = Gravity.CENTER }
        // DESIGN.md "No board on the screen": on the Evo's tall screen the real board is right beside it, so the screen
        // is the card table; "Mini" shows a small map in the score strip.
        val mini = !landscape && setup.board == "mini"
        if (landscape) boardRow.addView(boardView, LinearLayout.LayoutParams(-2, -1))
        else if (mini) boardRow.addView(boardView, LinearLayout.LayoutParams((200 * dp).toInt(), (200 * dp).toInt()))
        if (!landscape) {
            // Score strip: mini map (optional), eval bar, captured pieces.
            val graves = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            graves.addView(graveWhite, LinearLayout.LayoutParams(-1, (34 * dp).toInt()))
            graves.addView(graveBlack, LinearLayout.LayoutParams(-1, (34 * dp).toInt()))
            boardRow.addView(evalSlot, LinearLayout.LayoutParams((28 * dp).toInt(), ((if (mini) 200 else 90) * dp).toInt()).apply { marginStart = (6 * dp).toInt() })
            boardRow.addView(graves, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = (8 * dp).toInt() })
        } else boardRow.addView(evalSlot, LinearLayout.LayoutParams((28 * dp).toInt(), -1).apply { marginStart = (4 * dp).toInt() })

        val split = setup.twoHumans
        builtSplit = split
        holds.clear(); maiaLabel = null; plate21 = null; herGems = null; chips21 = null; task21 = null; doors21 = null; book21 = null; lift21 = null; liftOf = null; banner21 = null; tray21 = null; slotView21 = null; midSlot21 = null; manaRow21 = null; missionChip = null; fires.clear(); deck21 = null; lying21.clear(); plaques.clear(); sideClocks.clear(); keyBoxes.clear(); setupBox = null; midPieces = null; question21 = null; q21On = false; hintRow = null
        manaWhite21 = null; manaBlack21 = null; turnLights.clear(); halves21.clear(); marks21.clear(); marksFor = null; outNow.clear(); places21.clear(); darkNow.clear()
        val table = FrameLayout(this).apply { clipChildren = false }
        table21 = table
        val youBlack = youBlackOf(setup)
        builtYouBlack = youBlack
        var dm2: FrameLayout? = null; var banner2: FrameLayout? = null; var orbSlot: FrameLayout? = null; var arena: FrameLayout? = null
        val flat = duo
        if (flat != null) {
            content.setPadding(0, 0, 0, 0); content.addView(table, LinearLayout.LayoutParams(-1, -1)); U21.init(this)
            dm2 = FrameLayout(this); banner2 = FrameLayout(this); missionsBlack = kitText(U21.px(24), U21.DIM); liftCardBlack = TextView(this).apply { visibility = View.GONE }
            arena = buildDuo(flat, evalSlot, mapOf(PieceColor.WHITE to listOf(handWhite, dmSlot, bannerSlot), PieceColor.BLACK to listOf(handBlack, dm2!!, banner2!!)))
        } else if (split && !landscape) {
            // Two players, v2.1 (art/mockups/v21_2_two_players.png): Black's half on top turned to Black, the shared middle
            // (orb, the small tray with a ladder on each side, a standing gauge, no text), White's half at the bottom.
            // Each half, upright: plaque, mana row, its own "?" and Menu, the hand. The side not to move is dimmed.
            content.setPadding(0, 0, 0, 0)
            val U = io.github.excusemi.dungeonchess.fx.ui21.U
            U.init(this)
            fun at(host: FrameLayout, v: View, x: Number, y: Number, w: Int, h: Int) =
                host.addView(v, FrameLayout.LayoutParams(w, h).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
            dm2 = FrameLayout(this); banner2 = FrameLayout(this)
            missionsBlack = kitText(U.px(24), U.DIM)
            liftCardBlack = TextView(this).apply { visibility = View.GONE }
            missions.apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(24)); typeface = U.atk(this@GameActivity); setTextColor(U.DIM); setShadowLayer(U.px(4), 0f, U.px(2), 0xCC000000.toInt()) }
            content.addView(table, LinearLayout.LayoutParams(-1, -1))
            boardRow.visibility = View.INVISIBLE
            at(table, boardRow, 0, 0, U.ipx(200), U.ipx(200))
            val hh = 700
            fun halfV(white: Boolean, hand: FrameLayout, dmS: FrameLayout, banS: FrameLayout, mis: TextView, lift: TextView): View {
                val side = if (white) PieceColor.WHITE else PieceColor.BLACK
                val f = FrameLayout(this).apply { clipChildren = false }
                val bub = io.github.excusemi.dungeonchess.fx.ui21.Bubble(this).apply { setKeyWord(null); setLine(dmS); low() }
                plaques[if (white) PieceColor.WHITE else PieceColor.BLACK] = bub
                // Right of the back key.
                at(f, bub, 92, 8, U.ipx(624), FrameLayout.LayoutParams.WRAP_CONTENT)
                val mana = io.github.excusemi.dungeonchess.fx.ui21.ManaRow(this).apply { scale = 60f / 84f; room = 296f }
                if (white) manaWhite21 = mana else manaBlack21 = mana
                at(f, takenRow(side), 14, 140, U.ipx(330), U.ipx(42))
                at(f, mana, 14, 190, U.ipx(340), U.ipx(104))
                mana.contentDescription = "gems"; mana.setOnClickListener { gemTip(mana, side) }
                if (setup.clock) at(f, clockPlate(side), 516, 300, U.ipx(190), U.ipx(76))  // under his keys, across from his name
                val mark = io.github.excusemi.dungeonchess.fx.ui21.PlayerMark(this); marks21[side] = mark; if (setup.practice) at(f, practicePlate(), if (setup.clock) 122 else 404, if (setup.clock) 44 else 328, U.ipx(304), U.ipx(60)); at(f, mark, 12, 286, U.ipx(io.github.excusemi.dungeonchess.fx.ui21.PlayerMark.W), U.ipx(io.github.excusemi.dungeonchess.fx.ui21.PlayerMark.H))
                tableKeys(f, side, HoldSpot.TWO)
                at(f, fireBowl(side), 344, 134, U.ipx(150), U.ipx(190))
                val keys = FrameLayout(this)
                fun key(icon: String, tag: String, x: Int, go: () -> Unit) = keys.addView(
                    io.github.excusemi.dungeonchess.fx.ui21.Key(this, icon = icon, iconSize = 64f).apply { contentDescription = tag; setOnClickListener { go() } },
                    FrameLayout.LayoutParams(U.ipx(96), U.ipx(104)).apply { leftMargin = U.ipx(x) })
                key("question", "legend", 0) { showHelp(side) }
                key("gear", "menu", 104) { showMenu(side) }
                keys.post { qaLog("keys ${side.name.lowercase()}", keys) }
                at(f, keys, 506, 186, U.ipx(200), U.ipx(104))
                // Offers (accept / decline) sit under the keys.
                val tray = if (white) buttons else FrameLayout(this).also { fr -> TokenTray(this, stage) { playZone }.also { trays[PieceColor.BLACK] = it; fr.addView(it, FrameLayout.LayoutParams(-1, -2)) } }
                at(f, hand, 0, 330, U.ipx(720), U.ipx(hh - 330))
                at(f, tray, 14, 296, U.ipx(692), FrameLayout.LayoutParams.WRAP_CONTENT)
                f.addView(banS, FrameLayout.LayoutParams(-1, -1))
                lift.visibility = View.GONE
                // Whose turn it is: a warm light on the wood around the hand and the gems, under everything.
                turnLights[side] = io.github.excusemi.dungeonchess.fx.table.TurnLight(this).apply { alpha = 0f }.also { l -> f.addView(l, 0, FrameLayout.LayoutParams(U.ipx(760), U.ipx(560)).apply { leftMargin = -U.ipx(20); topMargin = U.ipx(140) }) }
                return RotateLayout(this, setup.seat(white)).apply { clipChildren = false; addView(f); halves21[side] = this }
            }
            table.addView(halfV(false, handBlack, dm2, banner2, missionsBlack!!, liftCardBlack!!), FrameLayout.LayoutParams(-1, U.ipx(hh)))
            table.addView(halfV(true, handWhite, dmSlot, bannerSlot, missions, liftCard), FrameLayout.LayoutParams(-1, U.ipx(hh)).apply { topMargin = U.ipx(1920 - hh) })
            // The shared middle: 520 px.
            val mid = FrameLayout(this).apply { clipChildren = false }
            table.addView(mid, FrameLayout.LayoutParams(-1, U.ipx(520)).apply { topMargin = U.ipx(hh) })
            // Each player's own place for a card, on the free wood of his side: right of the pile, seen from him. Under everything.
            for (c in PieceColor.entries) { val low = setup.seat(c == PieceColor.WHITE) == 0
                val p = io.github.excusemi.dungeonchess.fx.table.CardPlace(this, PLACE_ROOM); places21[c] = p; val w = 160 + 2 * PLACE_ROOM; val h = 240 + 2 * PLACE_ROOM
                at(mid, RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { clipChildren = false; addView(p, FrameLayout.LayoutParams(-1, -1)) }, if (low) 452 - PLACE_ROOM else 720 - 612 - PLACE_ROOM, if (low) 274 - PLACE_ROOM else 6 - PLACE_ROOM, U.ipx(w), U.ipx(h)) }
            val tr = io.github.excusemi.dungeonchess.fx.ui21.Tray(this, small = true)
            tray21 = tr
            at(mid, tr, 101, 1, tr.widthPx(), tr.heightPx())
            val ar = FrameLayout(this); arena = ar
            tr.floor.addView(ar, FrameLayout.LayoutParams(-1, -1))
            val dieV = object : View(this) {
                override fun onDraw(c: android.graphics.Canvas) {}
            }
            // The middle is the place where a played card is shown.
            tr.floor.addView(dieV, FrameLayout.LayoutParams(U.ipx(225), U.ipx(294), Gravity.CENTER))
            midSlot21 = dieV
            // Setting up: the piece to place, each colour turned to its player.
            midPieces = FrameLayout(this).apply {
                visibility = View.GONE
                for (w in listOf(true, false)) addView(android.widget.ImageView(context).apply { rotation = setup.seat(w).toFloat() }, FrameLayout.LayoutParams(U.ipx(170), U.ipx(170), Gravity.CENTER_HORIZONTAL or (if (setup.seat(w) == 0) Gravity.BOTTOM else Gravity.TOP)))
            }
            tr.floor.addView(midPieces, FrameLayout.LayoutParams(-1, -1))
            status.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(24)); status.setTextColor(U.LIT); status.typeface = U.cinzel(this)
            // Cards that stay on the table: each at the left of its player, along the middle.
            for (c in PieceColor.entries) {
                val row = lyingRow(c, 76); val lw = Lying.widthOf(76); val lh = Lying.heightOf(76); val low = setup.seat(c == PieceColor.WHITE) == 0
                val r = RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { clipChildren = false; addView(row, FrameLayout.LayoutParams(-1, -1)) }
                at(mid, r, if (low) 8 else 712 - lw, if (low) 512 - lh else 8, U.ipx(lw), U.ipx(lh))
            }
            evalSlot.tag = "gauge_v"
            (evalSlot.parent as? android.view.ViewGroup)?.removeView(evalSlot)
            // Each player's own bar at the right hand, from the own side.
            at(mid, evalSlot, 618, 152, U.ipx(100), U.ipx(238))
            if (setup.battle) evalSlot2 = null else evalSlot2 = FrameLayout(this).also { at(mid, RotateLayout(this, setup.seat(false)).apply { addView(it, FrameLayout.LayoutParams(-1, -1)) }, 2, 158, U.ipx(100), U.ipx(238)) }
            clocks.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(24)); clocks.setTextColor(U.LIT); clocks.typeface = U.cinzel(this)
            activeBox.orientation = LinearLayout.VERTICAL
            at(mid, activeBox, if (setup.battle) 8 else 108, 134, U.ipx(132), U.ipx(104 + CHIP_GAP + 104 + 42))
            // In the middle, where a played card is shown: one deck for both.
            at(mid, deck(true), 272, 128, U.ipx(176), U.ipx(264))
            // What is said or shown in the middle lies on the pile, never under it.
            tr.bringToFront()
            playZone = mid
            trays.values.forEach { it.kit = true }
            detail.visibility = View.GONE
            boardView.turn = setup.whiteSeat
            boardView.seat = { white -> setup.seat(white) }
        } else if (split) {
            // Two-sided screen: each player's half of the rail turns to face them; shared things in the middle.
            content.addView(boardRow, LinearLayout.LayoutParams(-2, -1))
            val rail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val rf = FrameLayout(this); railFrame = rf
            rf.addView(rail, FrameLayout.LayoutParams(-1, -1))
            content.addView(rf, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = (10 * dp).toInt() })
            dm2 = FrameLayout(this); banner2 = FrameLayout(this); orbSlot = FrameLayout(this)
            fun half(white: Boolean, hand: FrameLayout, grave: FrameLayout, dmS: FrameLayout, banS: FrameLayout, mis: TextView, lift: TextView): View {
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val tray = if (white) buttons else FrameLayout(this).also { f -> TokenTray(this, stage) { playZone }.also { trays[PieceColor.BLACK] = it; f.addView(it, FrameLayout.LayoutParams(-1, -2)) } }
                col.addView(tray, LinearLayout.LayoutParams(-1, -2))
                col.addView(hand, LinearLayout.LayoutParams(-1, 0, 1f))
                col.addView(lift, LinearLayout.LayoutParams(-1, -2))
                col.addView(dmS, LinearLayout.LayoutParams(-1, (52 * dp).toInt()))
                col.addView(banS, LinearLayout.LayoutParams(-1, (56 * dp).toInt()))
                col.addView(mis)
                col.addView(grave, LinearLayout.LayoutParams(-1, (28 * dp).toInt()))
                return RotateLayout(this, setup.seat(white)).apply { addView(col) }
            }
            missionsBlack = TextView(this).apply { textSize = 12f; setTextColor(0xFFB8A8D0.toInt()); gravity = Gravity.CENTER }
            liftCardBlack = TextView(this).apply {
                textSize = 15f; setTextColor(0xFF2B1D12.toInt()); visibility = View.GONE; setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
                setBackground(android.graphics.drawable.GradientDrawable().apply { cornerRadius = 4 * dp; setColor(0xFFC9AA78.toInt()); setStroke((2 * dp).toInt(), 0xFF5A3C1C.toInt()) })
            }
            rail.addView(half(false, handBlack, graveWhite, dm2, banner2, missionsBlack!!, liftCardBlack!!), LinearLayout.LayoutParams(-1, 0, 1f))
            val mid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val midText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            midText.addView(status); midText.addView(clocks)
            mid.addView(orbSlot, LinearLayout.LayoutParams((64 * dp).toInt(), (64 * dp).toInt()))
            mid.addView(midText, LinearLayout.LayoutParams(0, -2, 1f))
            rail.addView(mid)
            playZone = mid
            rail.addView(activeBox)
            rail.addView(half(true, handWhite, graveBlack, dmSlot, bannerSlot, missions, liftCard), LinearLayout.LayoutParams(-1, 0, 1f))
            detail.visibility = View.GONE
            // The screen board lies like the real one: rank 1 toward White's half, each piece facing its owner.
            boardView.turn = setup.whiteSeat
            boardView.seat = { white -> setup.seat(white) }
        } else if (landscape) {
            // Board square at full height on the left; a rail on the right (review fx feel, item 1).
            content.addView(boardRow, LinearLayout.LayoutParams(-2, -1))
            val rail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val rf = FrameLayout(this); railFrame = rf
            rf.addView(rail, FrameLayout.LayoutParams(-1, -1))
            content.addView(rf, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = (10 * dp).toInt() })
            rail.addView(graveWhite, LinearLayout.LayoutParams(-1, (34 * dp).toInt()))
            rail.addView(handBlack, LinearLayout.LayoutParams(-1, 0, 1f))
            rail.addView(status); rail.addView(clocks); rail.addView(detail); rail.addView(missions)
            rail.addView(liftCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (4 * dp).toInt() })
            rail.addView(activeBox)
            rail.addView(dmSlot, LinearLayout.LayoutParams(-1, (76 * dp).toInt()))
            rail.addView(bannerSlot, LinearLayout.LayoutParams(-1, (80 * dp).toInt()))
            rail.addView(buttons)
            rail.addView(cornerKeys(null))
            playZone = bannerSlot
            rail.addView(handWhite, LinearLayout.LayoutParams(-1, 0, 1f))
            rail.addView(graveBlack, LinearLayout.LayoutParams(-1, (34 * dp).toInt()))
        } else {
            // The Evo's tall screen, one player: the v2.1 card table (art/mockups/v21_1_single_player.png, BUILD-SPEC).
            // Absolute places in mockup pixels (720 wide): DM and bubble, "?" and Menu, the octagon tray with the gauge beside it,
            // card slot, resting d20 and roll ladder, mana row and chips, the hand. The top padding is not used here.
            content.setPadding(0, 0, 0, 0)
            val U = io.github.excusemi.dungeonchess.fx.ui21.U
            U.init(this)
            fun at(v: View, x: Number, y: Number, w: Int, h: Int, host: FrameLayout = table) =
                host.addView(v, FrameLayout.LayoutParams(w, h).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
            content.addView(table, LinearLayout.LayoutParams(-1, -1))
            // Hidden but laid out: the screen board (bot pointer squares), graves and the opponent's hand.
            boardRow.visibility = View.INVISIBLE
            at(boardRow, 0, 0, U.ipx(200), U.ipx(200))
            val oppHand = if (youBlack) handWhite else handBlack
            // Her cards stand open before the boss: you see what there is to burn.
            val herCards = setup[youBlack].let { it.kind == PlayerKind.MAIA && it.help.cards }
            oppHand.visibility = if (herCards) View.VISIBLE else View.INVISIBLE
            // Her row: gems, hand, and apart from it, down the right side, what lies on the table.
            at(oppHand, 80, 800, U.ipx(560), U.ipx(246))
            if (herCards && !seated().behind) at(android.widget.ImageView(this).apply { setImageResource(R.drawable.rat_paw_over); scaleType = android.widget.ImageView.ScaleType.FIT_XY }, 425, 785, U.ipx(PAW_W), U.ipx(PAW_H))
            // The tray: the stage of the game (d20, card slot, status card, offers, trouble).
            val tr = io.github.excusemi.dungeonchess.fx.ui21.Tray(this)
            tray21 = tr
            // Between her cards and yours, on the wood.
            at(tr, 16, 891, tr.widthPx(), tr.heightPx())
            val floor = tr.floor
            val slotV = io.github.excusemi.dungeonchess.fx.table.CardPlace(this, 30)
            for (c in PieceColor.entries) places21[c] = slotV
            floor.addView(slotV, FrameLayout.LayoutParams(U.ipx(250), U.ipx(345)).apply { leftMargin = U.ipx(159); topMargin = U.ipx(133) })
            slotView21 = slotV
            // Status and detail sit on the tray floor (BUILD-SPEC: the tray is a stage); offers at its foot.
            val cap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            // What to do now, big in the middle: the tray shows one thing at a time (see calm21).
            status.typeface = U.atk(this, bold = true); status.setTextColor(U.LIT); status.maxLines = 7
            status.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(36))
            detail.visibility = View.GONE
            // Never loose letters on the wood: an instruction stands on iron.
            status.background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(); status.setPadding(U.ipx(30), U.ipx(20), U.ipx(30), U.ipx(28)); status.gravity = Gravity.CENTER
            cap.addView(status, LinearLayout.LayoutParams(-2, -2))
            // More than four lines would touch the keys below: then the words are a little smaller.
            status.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable?) { if (phone == null) for (sz in intArrayOf(36, 32, 30)) { status.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(sz)); if (android.text.StaticLayout.Builder.obtain(status.text, 0, status.text.length, status.paint, U.ipx(352)).build().lineCount <= 4) break } }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
            // Narrower than the floor: the pile stands at its right edge.
            floor.addView(cap, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = U.ipx(138); leftMargin = U.ipx(56); rightMargin = U.ipx(56) })
            task21 = io.github.excusemi.dungeonchess.fx.ui21.TaskView(this).also { v -> v.visibility = View.GONE; floor.addView(v, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = U.ipx(66); leftMargin = -U.ipx(74); rightMargin = U.ipx(42) }) }  // left of the pile
            task21!!.background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(); task21!!.setPadding(U.ipx(22), U.ipx(18), U.ipx(22), U.ipx(26))
            table.addView(io.github.excusemi.dungeonchess.fx.ui21.MovePlate(this).also { plate21 = it; it.visibility = View.GONE }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = U.ipx(if (herCards) 1078 else 1022) })
            // Before the game: only what has to be done.
            val sb = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE; contentDescription = "setup_box"
                setBackground(io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable()); setPadding(U.ipx(20), U.ipx(18), U.ipx(20), U.ipx(26)) }
            sb.addView(SetPiecesView(this, 170, 44), LinearLayout.LayoutParams(-1, -2))
            floor.addView(sb, FrameLayout.LayoutParams(U.ipx(480), -2, Gravity.CENTER))
            setupBox = sb
            tr.caption = cap
            liftCard.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(30)); liftCard.typeface = U.atk(this); liftCard.setTextColor(U.BONE)
            liftCard.setBackground(io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable())
            liftCard.setPadding(U.ipx(28), U.ipx(20), U.ipx(28), U.ipx(26))
            floor.addView(liftCard, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(U.ipx(30), 0, U.ipx(130), 0) })
            val ar = FrameLayout(this); arena = ar
            floor.addView(ar, FrameLayout.LayoutParams(-1, -1))
            banner21 = bannerSlot
            // The strip under the middle: the answers when something is asked, else your cards on the table and the lights.
            at(buttons, 14, 1376, U.ipx(692), U.ipx(100))
            trays.values.forEach { it.kit = true }
            playZone = slotV
            // What the boss says, over his head.
            val bub = io.github.excusemi.dungeonchess.fx.ui21.Bubble(this)
            bub.setKeyWord(null)
            bub.setLine(dmSlot); bub.tailDown = true
            plaques[if (youBlack) PieceColor.BLACK else PieceColor.WHITE] = bub
            // The question state: a big "?" on the tray, the hand dimmed.
            val qm = io.github.excusemi.dungeonchess.fx.ui21.QuestionMark(this).apply { visibility = View.GONE }
            floor.addView(qm, FrameLayout.LayoutParams(-1, -1))
            question21 = qm
            // Between the back key and the two others, over his crown.
            bub.tailAt = 0.64f; at(bub, 122, 12, U.ipx(374), FrameLayout.LayoutParams.WRAP_CONTENT)
            // The only fixed keys: "?" and Menu, 96x96, top right.
            val keys = FrameLayout(this)
            fun key(icon: String, tag: String, x: Int, go: () -> Unit) = keys.addView(
                io.github.excusemi.dungeonchess.fx.ui21.Key(this, icon = icon, iconSize = 64f).apply { contentDescription = tag; setOnClickListener { go() } },
                FrameLayout.LayoutParams(U.ipx(96), U.ipx(104)).apply { leftMargin = U.ipx(x) })
            key("question", "legend", 0) { showHelp(humanSide()) }
            key("gear", "menu", 104) { showMenu(humanSide()) }
            keys.post { qaLog("keys single", keys) }
            at(keys, 506, 14, U.ipx(200), U.ipx(104))
            // Who she plays: Maia's level, small, between the orb and the keys.
            val maia = if (youBlack) setup.white else setup.black
            if (herCards) at(HerGems(this).apply { contentDescription = "maia_gems"; herGems = this; setOnClickListener { tip("maia_gems", this, herTip()) } }, 566, 846, U.ipx(60), U.ipx(97))
            else if (maia.kind == PlayerKind.MAIA) at(io.github.excusemi.dungeonchess.fx.table.NamePlate(this).apply {
                text = bossLine(maia.elo); contentDescription = "maia_level"; maiaLabel = this; explains("level", R.string.tip_level)
            }, 360 - nameWide() / 2, 862, U.ipx(nameWide()), U.ipx(92))
            // Who is better, on the wall beside the boss: you from below.
            evalSlot.tag = "gauge_you"
            (evalSlot.parent as? android.view.ViewGroup)?.removeView(evalSlot)
            at(evalSlot, 616, 556, U.ipx(100), U.ipx(292))
            // What was taken: on the wall under the torch, across from the bar; hers first.
            val you = if (youBlack) PieceColor.BLACK else PieceColor.WHITE
            // His clock on the wall over his torch, close under the back key: clear of the horns of the Bull and the Dragon; yours before you, between your gems and the fire.
            if (setup.clock) { at(clockPlate(you.opposite), HoldSpot.ONE.clockX, 120, U.ipx(156), U.ipx(64)); at(clockPlate(you), 368, 1480, U.ipx(178), U.ipx(76)) }
            at(takenRow(you.opposite, true), 10, 545, U.ipx(46), U.ipx(280)); at(takenRow(you, true), 64, 545, U.ipx(46), U.ipx(280))
            // Mana row and the chips (Active statuses, mission).
            val mana = io.github.excusemi.dungeonchess.fx.ui21.ManaRow(this).apply { scale = 0.80f; room = 336f }
            manaRow21 = mana
            at(mana, 14, 1482, U.ipx(350), U.ipx(110))
            // The cards that stay on the table: yours above your gems on the left, hers down the right side under her hand.
            at(lyingRow(you, 136), 14, 1478 - Lying.heightOf(136), U.ipx(Lying.widthOf(136)), U.ipx(Lying.heightOf(136)))
            at(lyingRow(you.opposite, 96, down = true), 30, 886, U.ipx(Lying.widthOf(96)), U.ipx(Lying.heightOf(96)))
            mana.contentDescription = "gems"; mana.setOnClickListener { gemTip(mana, humanSide()) }
            val chips = LinearLayout(this).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            activeBox.orientation = LinearLayout.HORIZONTAL
            // The lights on the board: right of the cards on the table.
            activeBox.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            at(activeBox, 206, 1372, U.ipx(500), U.ipx(104))
            missionChip = io.github.excusemi.dungeonchess.fx.ui21.Chip(this, "scroll").apply {
                contentDescription = "mission"
                setOnLongClickListener { tip("mission", this, getString(R.string.tip_mission)); true }
                setOnClickListener { missionUntil = if (missionUntil > now()) 0L else now() + 8000; refresh() }
            }
            at(missionChip!!, 372, 1480, U.ipx(88), U.ipx(100))
            // On the right between the two of you, above the fire.
            at(deck(false), 590, 1238, U.ipx(116), U.ipx(130))
            chips.clipChildren = false; at(fireBowl(you), 560, 1472, U.ipx(150), U.ipx(140))
            table.addView(chips, FrameLayout.LayoutParams(-2, U.ipx(104), Gravity.END or Gravity.TOP).apply { topMargin = U.ipx(1520); rightMargin = U.ipx(10) })
            chips21 = chips
            tableKeys(table, null, HoldSpot.ONE)
            // The mission plaque: shown at the start and when the scroll is tapped.
            missions.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(28)); missions.typeface = U.atk(this); missions.setTextColor(U.BONE)
            missions.setBackground(io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable())
            missions.setPadding(U.ipx(26), U.ipx(14), U.ipx(26), U.ipx(18)); missions.gravity = Gravity.START
            // Above the gems: it never lies over the cards.
            table.addView(missions, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = U.ipx(1920 - 1276); leftMargin = U.ipx(24); rightMargin = U.ipx(24) })
            // The hand: four side by side along the bottom.
            val myHand = if (youBlack) handBlack else handWhite
            at(myHand, 0, 1612, U.ipx(720), U.ipx(320))
            // "Overslaan": a real small key between the back key and the "?", in the place of Maia's level.
            (skipKey?.parent as? android.view.ViewGroup)?.removeView(skipKey)
            skipKey = io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, Texts.pick(this, "ui.first.skip") ?: "Skip", labelSize = 24f / 0.85f).apply {
                visibility = View.GONE; contentDescription = "skip_first"; setOnClickListener { skipFirst() }
            }
            at(skipKey!!, 520, 124, U.ipx(186), U.ipx(72))
            // Over the tray: her card flies from here to the table.
            oppHand.bringToFront()
            // Banners and rhymes in their own band before the boss: never over the slot, the die or a dialog.
            // Between the taken pieces on the left and the bar on the right: it covers no number.
            at(bannerSlot, 118, 600, U.ipx(490), U.ipx(260))
            phone?.let { placePhone(it, bub, keys, mana, myHand, bannerSlot, slotV, cap, sb, qm, evalSlot, you) }
        }
        val strong = rules().learnerStrongSide(setup)?.let { if (it) PieceColor.WHITE else PieceColor.BLACK }
            ?: if (setup.twoHumans && setup.white.elo != setup.black.elo) (if (setup.white.elo > setup.black.elo) PieceColor.WHITE else PieceColor.BLACK) else null
        // The back key lies above the table and the die, under every sheet; in each half for two players.
        if (tray21 != null && duo == null) for (c in if (split) PieceColor.entries else listOf(null)) {
            val corner = FrameLayout(this).also { f -> BackKey.add(f) { if (c == null) sheets.back() else tableBack(c) } }
            if (c == null) backCorner = corner
            val h = io.github.excusemi.dungeonchess.fx.ui21.U.ipx(if (c == null) 130 else 700)
            stage.addView(if (c == null) corner else RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { addView(corner, FrameLayout.LayoutParams(-1, -1)) },
                FrameLayout.LayoutParams(-1, h, if (c == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP).apply { topMargin = U21.ipx((phone?.keys ?: 14) - 14) })
        }
        evalSlot21 = evalSlot; placeWall()
        if (tray21 != null) {
            // Everything on the table says what it is when it is tapped.
            evalSlot.contentDescription = "bar"; evalSlot.setOnClickListener { barTip(if (split21) PieceColor.WHITE else humanSide()) }; evalSlot2?.let { it.contentDescription = "bar"; it.setOnClickListener { barTip(PieceColor.BLACK) } }
            orbSlot?.let { it.contentDescription = "eye"; it.explains("eye", R.string.tip_eye) }
            for ((c, b) in plaques) b.setOnClickListener { if (dg.stopTour()) refresh() else tip("eye", b, getString(R.string.tip_eye), c) }
            tray21?.let { t -> t.contentDescription = "tray"
                // With two players it lies over the whole middle: the wood under it listens, so that the pile, the lights, the bars and the lying cards can be tapped too.
                ((t.parent as? View)?.takeIf { split21 } ?: t).setOnClickListener { nowTip(t) } }
            table21?.let { t -> onLayout(t) { if (sheets.any.not() || tip != null) qaTable(t) } }
        }
        slots = FxSlots(fxLayer, handWhite, handBlack, evalSlot, background, bannerSlot, dmSlot, graveWhite, graveBlack,
            words = { c, v, r, t, gone -> if (roomForWords() && (!split21 || plaques[c]?.silent != false)) tip("first", v, t, c, r, null, gone) }, clear = ::clearFor, deck = deck21, deals = { if (dg.continued) 0 else PieceColor.entries.count { dg.hands.getValue(it).enabled } }, seat = { c -> if (split) setup.seat(c == PieceColor.WHITE) else 0 }, parentSide = strong, dm2 = dm2, banner2 = banner2, dmOrb = orbSlot, lying = lying21.toMap(), arena = arena,
            bannerStarts = { if (opponent?.pair == true && tip?.tag?.toString()?.let { it.startsWith("bar") || it.startsWith("taken") } == true) closeTip() },
            boss = ::seated, evalBar2 = evalSlot2.takeIf { split }, barStep = ::barStep,
            squarePoint = { sq -> boardView.squarePoint(sq) },
            rolls = { c -> val p = setup[c == PieceColor.WHITE]; val o = setup[c != PieceColor.WHITE]; Device.rolls(this, p, o.kind != PlayerKind.HUMAN || p.slot < o.slot) },
            tray = tray21, cardSlot = slotView21, places = places21.toMap(), cardOut = ::cardOut, manaRow = manaRow21, menuOpen = { ::dg.isInitialized && dg.paused },
            cardLines = { c, k -> (dg.cardLines(c, k).map { l -> /* The card itself lies beside it: its name again would make a third line. */ msg(l).let { if (l.key.startsWith("gems_short")) it.substringAfter(": ").replaceFirstChar(Char::uppercase) else it } } + listOfNotNull(getString(R.string.card_bot_only).takeIf { k.botOnly }?.plus("."))).joinToString(" ") }, cardHelp = { k, bot, v -> if (bot) str("bot_help_" + k.id) else CardSteps.full(CardText.help(this, k, v), k, ::getString) }, fires = fires.toMap(), burn = { c, k -> dg.fireWhy(c)?.let { why -> fires[c]?.let { f -> closeTip(); tip("fire_no", f, msg(why), c) }; false } ?: dg.swapCard(c, dg.hands.getValue(c).cards.indexOf(k)).also { savedPly = -1; refresh() } }, fireKey = { c, _ -> fireKey(c) }, label = { c, v, r, t, play, gone -> tip("card", v, t, c, r, play, gone) }, unlabel = { closeTip() }, order = { c, l -> dg.orderCards(c, l); savedPly = -1 }, herLine = ::herTip, paw = if (tray21 != null && !split21) ({ if (broad) Look.toWindow(stage, U21.px(WideTable.PANE / 2), U21.px(600)) else if (seated().behind) Look.toWindow(stage, seated().chest.x * U21.u, 790 * U21.u) else Look.toWindow(stage, 487 * U21.u, 814 * U21.u) }) else null, whyNot = { c, k -> (dg.price(c, k) ?: dg.whyNot(c, k))?.let { msg(it) } ?: "" },
            manaRows = listOfNotNull(manaWhite21?.let { PieceColor.WHITE to it }, manaBlack21?.let { PieceColor.BLACK to it }).toMap(),
            you = if (tray21 != null && !split21) (if (youBlack) PieceColor.BLACK else PieceColor.WHITE) else null,
            opened = { v, shut -> sheets.opened(v, shut) }, secretMission = { c -> secretMission(c) }, isBot = { c -> setup[c == PieceColor.WHITE].kind == PlayerKind.MAIA })
        // Cards and tokens are dragged out of their slots toward the play area: no clipping on the way.
        fun unclip(v: View) { (v as? android.view.ViewGroup)?.let { g -> g.clipChildren = false; g.clipToPadding = false; for (i in 0 until g.childCount) unclip(g.getChildAt(i)) } }
        unclip(stage)
        // Black against Maia sits at the other end: the whole screen turns (the display itself cannot be asked to, large
        // screens ignore that).
        val whole = if (setup.flipScreen && phone == null) RotateLayout(this, 180).apply { addView(stage, FrameLayout.LayoutParams(-1, -1)) } else stage
        // Two players on a phone: the whole table of the Evo, smaller, on the same wood.
        // On its screen they have a page of their own, under the camera.
        duo?.let { d -> setContentView(FrameLayout(this).apply { setBackgroundColor(0xFF0A0706.toInt()); clipChildren = false; addView(stage, FrameLayout.LayoutParams(-1, U21.ipx(d.page)).apply { topMargin = U21.ipx(d.top) }) }); return }
        val small = if (setup.twoHumans) phoneTable() else null
        setContentView(if (small == null) whole.also { it.post { Look.walls(this) } } else FrameLayout(this).apply {
            val k = (small.high - small.top) / 1920f
            this.background = io.github.excusemi.dungeonchess.fx.table.TableView.load(context, "table_two")?.let { b -> /* only the planks, no second row of candles */ android.graphics.drawable.BitmapDrawable(resources, android.graphics.Bitmap.createBitmap(b, b.width * 3 / 10, 0, b.width * 2 / 5, b.height)).apply { gravity = Gravity.FILL; setColorFilter(0xFF8A8480.toInt(), android.graphics.PorterDuff.Mode.MULTIPLY) } }
            addView(whole, FrameLayout.LayoutParams(U21.ipx(720), U21.ipx(1920)).apply { leftMargin = ((1 - k) * U21.px(360)).toInt(); topMargin = U21.ipx(small.top) })
            whole.pivotX = 0f; whole.pivotY = 0f; whole.scaleX = k; whole.scaleY = k
        })
    }

    /** Left with Home (not screen off): LEDs off and the board not read until we are back (code review 23). */
    private var away = false
    private var qEdge: io.github.excusemi.dungeonchess.fx.ui21.AskLight? = null
    // v2.1 single table (null in other layouts).
    private var evalSlot21: View? = null
    private var evalSlot2: FrameLayout? = null
    private val barSteps = mutableMapOf<PieceColor, Int>()
    private fun nameOf(c: PieceColor) = if (setup.boss(c == PieceColor.WHITE) != null) player?.let { str(it).start() } ?: "" else setup.nameOf(this, c == PieceColor.WHITE, start = true)
    /** Who is winning, in words: from [side]'s own view. */
    private fun barLine(side: PieceColor): String { val n = barSteps[side] ?: 0; return str(io.github.excusemi.dungeonchess.fx.ui21.Standing.key(n)).format(nameOf(side.opposite)) }
    private fun barTip(side: PieceColor, ms: Long = 6000) { (if (split21 && side == PieceColor.BLACK) evalSlot2 else evalSlot21)?.takeIf { it.isShown }?.let { tip("bar", it, barLine(side), side, ms = ms) } }
    private fun barStep(side: PieceColor, n: Int, first: Boolean) {
        barSteps[side] = n; Log.i("DungeonQA", "score_step ${side.name.lowercase()} $n")
        // By itself only when nothing else is said; with two players on the side that is ahead.
        if (!first && quiet() && (!split21 || n > 0 || n == 0 && side == PieceColor.WHITE) && (duo == null || side != dg.sideToMove) /* it would lie over the pieces of who is to move */) barTip(side, 3000)
    }
    private val taken21 = mutableMapOf<PieceColor, TakenView>()
    private fun takenRow(by: PieceColor, down: Boolean = false) = TakenView(this, white = by == PieceColor.BLACK, down = down).also { v -> taken21[by] = v; v.setOnClickListener { takenTip(v, by) } }
    private fun takenTip(v: View, by: PieceColor) {
        val t = dg.taken(by); val o = dg.taken(by.opposite); val who = str(if (by == PieceColor.WHITE) "white" else "black")
        val ahead = if (t.lead > 0) by else if (o.lead > 0) by.opposite else null; val n = maxOf(t.lead, o.lead)
        val line = when { ahead == null -> getString(R.string.tip_lead_none); !dg.isBot(ahead) && (!split21 && ahead == humanSide() || split21 && ahead == by) -> getString(if (n == 1) R.string.tip_lead_you_one else R.string.tip_lead_you, n); else -> getString(forTwo(if (n == 1) R.string.tip_lead_other_one else R.string.tip_lead_other, setup.boss(ahead == PieceColor.WHITE)?.pair == true), setup.nameOf(this, ahead == PieceColor.WHITE, true), n) }
        tip("taken", v, line, if (split21) by else humanSide())
    }
    private val split21 get() = manaWhite21 != null
    private var tray21: io.github.excusemi.dungeonchess.fx.ui21.Tray? = null
    private var slotView21: View? = null
    private var midSlot21: View? = null
    private var manaRow21: io.github.excusemi.dungeonchess.fx.ui21.ManaRow? = null
    private var missionChip: io.github.excusemi.dungeonchess.fx.ui21.Chip? = null
    /** The fire each player throws a card in for a gem and another card: high when it is ready, else in how many moves. */
    private val fires = mutableMapOf<PieceColor, io.github.excusemi.dungeonchess.fx.ui21.FireBowl>()
    private fun fireBowl(side: PieceColor) = io.github.excusemi.dungeonchess.fx.ui21.FireBowl(this).apply {
        contentDescription = "fire_bowl"; visibility = View.GONE; fires[side] = this
        setOnClickListener { if (burning) { onSkip?.invoke(); return@setOnClickListener }; tip("fire", this, getString(R.string.tip_fire), side) }
    }
    /** Every card comes from here: the number is how many of your turns until the next one. */
    private var deck21: io.github.excusemi.dungeonchess.fx.table.Deck? = null
    private fun deck(flat: Boolean) = io.github.excusemi.dungeonchess.fx.table.Deck(this, faces.cardBack(U21.ipx(160)), flat).apply {
        deck21 = this; contentDescription = "card_pile"; visibility = View.GONE
        setOnClickListener { val side = if (split21) dg.sideToMove else humanSide(); tip("pile", this, dg.nextCard(side).let { if (it == null || it == 1) getString(R.string.tip_pile_one) else getString(R.string.tip_pile, it) }, side) }
    }
    private fun refreshFire() { deck21?.let { v ->
            val low = if (duo != null) duoSide ?: dg.sideToMove else if (split21) PieceColor.entries.first { setup.seat(it == PieceColor.WHITE) == 0 } else humanSide()
            val n = dg.nextCard(low); val f = if (split21 && duo == null) dg.nextCard(low.opposite) else null
            v.show((n != null || f != null || !split21 && dg.nextCard(low.opposite) != null) && dg.ended == null && dg.game.phase != OtbPhase.SETUP, View.GONE); v.turns = n ?: 0; v.far = f ?: 0 }
        for ((c, v) in fires) {
        v.show(dg.hands.getValue(c).enabled && dg.ended == null && dg.game.phase != OtbPhase.SETUP && dg.firstRun?.guided != true, View.GONE)
        v.ready = dg.maySwap(c)
    } }
    private fun fireKey(c: PieceColor): Pair<String, Boolean>? = if (dg.maySwap(c)) (getString(R.string.fire_key) + "\n" + getString(if (split21) R.string.fire_key_half else R.string.fire_key_small)) to true else null
    /** The cards that stay on the table, per side (V062). */
    private val lying21 = mutableMapOf<PieceColor, Lying>()
    private fun handOf(side: PieceColor) = fxOrNull?.handView(side)
    private fun lyingRow(side: PieceColor, w: Int, down: Boolean = false, stack: Boolean = false) = Lying(this, w, down, mine = !down, stack = stack).also { v ->
        lying21[side] = v
        v.middle = { (slotView21 ?: midSlot21)?.takeIf { it.width > 0 }?.let { m -> Look.toWindow(m, m.width / 2f, m.height / 2f).let { Look.fromWindow(v, it.x, it.y) } } }
        v.onHold = { l -> closeTip(); lookAt(l) }
        // The fox leaps over the pile, and no line of the score lies on it.
        v.onLeap = { if (v.leaping && tip?.tag?.toString()?.startsWith("bar") == true) closeTip(); refresh() }
        v.covered = { v.alpha == 0f || !v.isShown || sheets.any || tray21?.rolling == true || choiceView != null || dg.question != null || dg.rolling != null }
        v.gems = { herGems?.takeIf { it.isShown && side != humanSide() }?.let { g -> Look.toWindow(g, g.width / 2f, g.height / 2f).let { Look.fromWindow(v, it.x, it.y) } } }
        v.onTouch = { l, r -> dg.touch(side, l.card); tip("lying", v, lyingLine(l), if (split21) side else humanSide(), r, gone = { dg.touch(side, null) }) }
    }
    /** What a card on the table is doing now. */
    private fun lyingLine(l: DungeonGame.Lying): String {
        val hers = dg.isBot(l.side); val key = (if (hers) "lying_bot_" else "lying_") + l.card.id
        if (!hers) dg.task()?.takeIf { it.card == l.card && it.side == l.side }?.let { return msg(it.msg) }
        if (l.card == CardType.AMBUSH) return str(key) + (l.left?.let { " " + getString(if (it == 1) R.string.lying_left_one else R.string.lying_left, it) } ?: "")
        if (l.card == CardType.TREASURE_CHEST && !hers) return str(key, dg.coming(l.side))
        return if (l.left == 1) str(key + "_one") else l.left?.let { str(key, it) } ?: str(key)
    }
    /** A card on the table, large: what it does and what it waits for. The other's fox is only two eyes in the grass. */
    private fun lookAt(l: DungeonGame.Lying) {
        if (sheets.any || tray21?.rolling == true) return
        val mine = !dg.isBot(l.side); val viewer = if (split21) l.side else humanSide(); val hidden = l.card == CardType.AMBUSH && l.side != viewer
        val face = if (hidden) faces.asleep() else if (l.card == CardType.AMBUSH) faces.waiting(l.version, !halfPage) else faces.large(l.card.ordinal, l.version, !halfPage)
        val help = if (hidden) getString(R.string.lying_hidden) else if (mine) CardText.help(this, l.card, l.version) else str("bot_help_" + l.card.id)
        val line = l.left?.let { getString(if (it == 1) R.string.lying_left_one else R.string.lying_left, it) } ?: if (hidden || l.card != CardType.AMBUSH) "" else getString(R.string.card_waits)
        lateinit var v: View
        val close = { (v.parent as? android.view.ViewGroup)?.removeView(v); Unit }
        val z = io.github.excusemi.dungeonchess.fx.ui21.Zoom(this, if (hidden) "?" else "", face, 0, 0, false, "", help, line, halfPage, null, 0, null, {}, close, phone?.high ?: 0)
        v = if (split21) RotateLayout(this, setup.seat(viewer == PieceColor.WHITE)).apply { addView(z, FrameLayout.LayoutParams(-1, -1)) } else z
        if (broad) cover(v) else stage.addView(v, FrameLayout.LayoutParams(-1, if (split21) U21.ipx(700) else -1, if (viewer == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP)); sheets.opened(v) { close() }
        Log.i("DungeonQA", "lying_open ${l.side.name.lowercase()} ${l.card.id} ${l.left ?: "-"}")
    }
    /** What a card asks its player: gems to stake, which card burns or changes hands. */
    /** A pawn that became a piece: the whole screen, or with two players the half of whose pawn it is, turned to him. */
    private var promoView: Triple<PieceColor, io.github.excusemi.dungeonchess.fx.table.PromotionView, View>? = null
    private fun refreshPromotion() {
        val p = dg.promotionNow?.takeIf { !elsewhere() }
        if (p == null || promoView?.let { it.first != p.side } == true) { promoView?.let { sheets.close(it.third) }; promoView = null; if (p == null) return }
        val v = promoView?.second ?: io.github.excusemi.dungeonchess.fx.table.PromotionView(this, seated(), if (p.side == PieceColor.WHITE) 'P' else 'p', p.mine, halfPage,
            { io.github.excusemi.dungeonchess.fx.sound.SoundEngine.lead(listOf(Ev.PROMOTION_QUEEN)) }, { dg.becomes(it); refresh() }, { dg.closePromotion(); refresh() }, phone?.high ?: 1920).also { v ->
            val w = if (split21) RotateLayout(this, setup.seat(p.side == PieceColor.WHITE)).apply { addView(v, FrameLayout.LayoutParams(-1, -1)) } else v
            promoView = Triple(p.side, v, w); if (broad) cover(w) else stage.addView(w, FrameLayout.LayoutParams(-1, if (split21) U21.ipx(700) else -1, if (split21 && setup.seat(p.side == PieceColor.WHITE) == 0) Gravity.BOTTOM else Gravity.TOP)); sheets.opened(w) { dg.closePromotion(); refresh() } }
        val kind = when (p.piece.lowercaseChar()) { 'r' -> "rook"; 'b' -> "bishop"; 'n' -> "knight"; else -> "queen" }; val k = p.piece.lowercaseChar(); val name = str("piece_$k").lowercase(); val at = Squares.show(p.to)
        val step = dg.pawnStep(p); val whose = if (p.mine) "" else "his_"
        v.set(p.piece, str("promo_new_$kind"), when {
            p.draw -> getString(if (split21) R.string.promo_draw_half else R.string.promo_draw, name)
            // On the screen there is no pawn to swap.
            p.last -> null
            // The four pieces to choose from come with this line: without one they are gone.
            boardView.fingers != null && p.mine -> getString(R.string.promo_tap)
            step == DungeonGame.PawnStep.OTHER -> getString(R.string.promo_other, name, at)
            step == DungeonGame.PawnStep.STANDS -> str("promo_${whose}stands_$kind").format(at)
            else -> str("promo_$whose${step.name.lowercase()}_$kind")
        }, if (p.draw) getString(R.string.promo_draw_or, str("piece_the_$k")) else if (boardView.fingers != null) "" else getString(R.string.promo_or, at), closes = !p.last)
    }
    private var choiceView: Pair<DungeonGame.Choice, View>? = null
    private fun refreshChoice() {
        val c = dg.choice?.takeIf { !dg.isBot(it.side) && dg.ended == null }
        if (c === choiceView?.first) return
        choiceView?.let { sheets.close(it.second) }; choiceView = null
        c ?: return
        val cards = c.options.filterIsInstance<CardType>(); val v: View
        if (cards.isEmpty()) {
            val back = { dg.dropChoice(); refresh() }
            val z = io.github.excusemi.dungeonchess.fx.ui21.ChoiceView(this, getString(R.string.msg_choose_stake), CardSteps.of(str("card_help_" + c.card.id)).last().text, c.options.filterIsInstance<Int>(), halfPage, { i -> dg.choose(i); refresh() }, back, phone?.high ?: 1920)
            v = if (split21) RotateLayout(this, setup.seat(c.side == PieceColor.WHITE)).apply { addView(z, FrameLayout.LayoutParams(-1, -1)) } else z
            if (broad) cover(v) else stage.addView(v, FrameLayout.LayoutParams(-1, if (split21) U21.ipx(700) else -1, if (c.side == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP)); sheets.opened(v) { back() }
            z.postDelayed({ Log.i("DungeonQA", "choice ${c.card.id} " + z.points().joinToString(" ") { (x, y) -> Look.toWindow(z, x, y).let { "${it.x.toInt()},${it.y.toInt()}" } }) }, 400)
        } else if (c.card == CardType.UPGRADE) {
            // The cards of the hand as they would become; Back keeps the card.
            val h = dg.hands.getValue(c.side); faces.pouch = h.manaMax; val back = { dg.dropChoice(); refresh() }
            lateinit var z: io.github.excusemi.dungeonchess.fx.table.PickView
            z = io.github.excusemi.dungeonchess.fx.table.PickView(this, getString(R.string.msg_choose_upgrade), cards.map { val up = h.version(it) + 1; io.github.excusemi.dungeonchess.fx.table.PickView.Lies(faces.whole(it.ordinal, U21.ipx(300), up), CardText.name(this, it, up), CardText.lit(this, it, up)) }, halfPage, phone?.high ?: 1920) { i -> dg.choose(i); refresh() }
            v = if (split21) RotateLayout(this, setup.seat(c.side == PieceColor.WHITE)).apply { addView(z, FrameLayout.LayoutParams(-1, -1)) } else z
            if (broad) cover(v) else stage.addView(v, FrameLayout.LayoutParams(-1, if (split21) U21.ipx(700) else -1, if (c.side == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP)); sheets.opened(v) { back() }
            z.postDelayed({ Log.i("DungeonQA", "choice ${c.card.id} " + z.points().joinToString(" ") { (x, y) -> Look.toWindow(z, x, y).let { "${it.x.toInt()},${it.y.toInt()}" } } + " " + cards.joinToString(",") { it.id }) }, 900)
        } else if (c.card == CardType.PICK_A_CARD) {
            if (dg.rolling != null || tray21?.rolling == true) { stage.postDelayed({ refresh() }, 200); return }
            faces.pouch = dg.hands.getValue(c.side).manaMax; val strong = { k: CardType -> dg.hands.getValue(c.side).version(k) }
            lateinit var z: io.github.excusemi.dungeonchess.fx.table.PickView
            z = io.github.excusemi.dungeonchess.fx.table.PickView(this, getString(R.string.msg_now_pick), cards.map { io.github.excusemi.dungeonchess.fx.table.PickView.Lies(faces.whole(it.ordinal, U21.ipx(300), strong(it)), CardText.name(this, it, strong(it)), CardText.lit(this, it, strong(it))) }, halfPage, phone?.high ?: 1920) { i ->
                Look.toWindow(z, z.place(i).centerX(), z.place(i).centerY()).let { p -> (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.comesFrom(c.side, p.x, p.y) }; dg.choose(i); refresh() }
            v = if (split21) RotateLayout(this, setup.seat(c.side == PieceColor.WHITE)).apply { addView(z, FrameLayout.LayoutParams(-1, -1)) } else z
            // Back does nothing: it waits until one is chosen, or the next move is made.
            if (broad) cover(v) else stage.addView(v, FrameLayout.LayoutParams(-1, if (split21) U21.ipx(700) else -1, if (c.side == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP)); sheets.opened(v) {}
            z.postDelayed({ Log.i("DungeonQA", "choice ${c.card.id} " + z.points().joinToString(" ") { (x, y) -> Look.toWindow(z, x, y).let { "${it.x.toInt()},${it.y.toInt()}" } } + " " + cards.joinToString(",") { it.id }) }, 900)
        } else {
            // After the words of the throw. Back: a dragon does not leave without a card, then chance picks.
            if (dg.rolling != null || tray21?.rolling == true) { stage.postDelayed({ refresh() }, 200); return }
            v = (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.dragon(c.side, c.side.opposite, cards, -1, c.steal) { i -> dg.choose(i); refresh() } ?: return
            sheets.opened(v) { dg.choose(rnd.nextInt(cards.size)); refresh() }
        }
        choiceView = c to v
    }
    private var missionUntil = 0L
    /** The plaque on which each player on the screen reads his or her own lines. */
    private val plaques = mutableMapOf<PieceColor, io.github.excusemi.dungeonchess.fx.ui21.Bubble>()
    private val sideClocks = mutableMapOf<PieceColor, io.github.excusemi.dungeonchess.fx.ui21.ClockPlate>()
    /** On a phone against the computer both lie beside each other: there a king says whose it is. */
    private fun clockPlate(c: PieceColor) = io.github.excusemi.dungeonchess.fx.ui21.ClockPlate(this, (if (c == PieceColor.WHITE) 'K' else 'k').takeIf { phone != null && !split21 }).apply { contentDescription = "clock_${c.name.lowercase()}"; explains("clock", R.string.tip_clock, c); sideClocks[c] = this }
    /** v2.1: what can be answered now, as keys with words (keep or take back, accept or not). */
    private val keyBoxes = mutableMapOf<PieceColor, LinearLayout>()
    /** Before the game: "Zet de stukken klaar, nog 32" in the middle of the tray. */
    private var setupBox: LinearLayout? = null
    private var midPieces: FrameLayout? = null
    private var question21: View? = null
    private var q21On = false
    private val hidden21 = mutableListOf<View>()
    /** The place behind the end of a game. */
    private var endScene: View? = null; set(v) { field = v; torches() }
    /** The torches of the table stand still under the scene of the end and in the dark. */
    private fun torches() { (fxOrNull as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.rest(endScene != null || asleep) }
    private val endGuides = mutableListOf<() -> Unit>()
    private var chips21: View? = null
    private var doors21: io.github.excusemi.dungeonchess.fx.table.FrogsRow? = null
    private var taskKey = ""; private var taskAt = 0L; private var tucking = false
    /** The big task card shrinks into the small one that lies on the table. */
    private fun tuckTask() {
        val v = task21 ?: return; val to = lying21[humanSide()]
        if (tucking || v.visibility != View.VISIBLE) return
        if (to == null || v.width == 0 || io.github.excusemi.dungeonchess.fx.fire.Fire.calm) { v.visibility = View.GONE; return }
        tucking = true; val a = Look.toWindow(v, v.width * 0.2f, v.height / 2f); val b = Look.toWindow(to, if (phone != null) to.width / 2f else U21.px(68), to.height / 2f); val turned = if (setup.flipScreen && phone == null) -1 else 1
        v.pivotX = v.width * 0.2f; v.pivotY = v.height / 2f
        v.animate().translationX((b.x - a.x) * turned).translationY((b.y - a.y) * turned).scaleX(0.4f).scaleY(0.4f).alpha(0f).setDuration(450).withEndAction { if (tucking) { tucking = false; v.visibility = View.GONE } }.start()
    }
    private var task21: io.github.excusemi.dungeonchess.fx.ui21.TaskView? = null
    private var banner21: View? = null
    private var plate21: io.github.excusemi.dungeonchess.fx.ui21.MovePlate? = null
    /** The screen has something else to say than the game: no board, or an offer. */
    /** A phone without its board: that is all there is to say. */
    private val boardless get() = phone != null && connected == false
    private fun elsewhere() = connected == false || dg.boardAway(SystemClock.uptimeMillis()) || offerText() != null
    /** What the boss says with the card whose move stands on the plate, in his own words. */
    private fun bossSays(): String? = if (split21 || elsewhere()) null else dg.carry?.first?.let { m -> val c = m.card ?: return@let null
        val id = resources.getIdentifier("boss_says_$c", "string", packageName); if (id == 0) null else getString(id, str("piece_" + m.piece.lowercaseChar()).lowercase(), Squares.show(m.to)) }
    private var pauseLine21: String? = null
    private var table21: FrameLayout? = null
    private var manaWhite21: io.github.excusemi.dungeonchess.fx.ui21.ManaRow? = null
    private var manaBlack21: io.github.excusemi.dungeonchess.fx.ui21.ManaRow? = null
    /** Two players: the light of the turn, the half and the place for a card of each. */
    private val turnLights = mutableMapOf<PieceColor, View>()
    private val halves21 = mutableMapOf<PieceColor, View>()
    private val marks21 = mutableMapOf<PieceColor, io.github.excusemi.dungeonchess.fx.ui21.PlayerMark>()
    private var marksFor: GameSetup? = null
    private val outNow = mutableSetOf<PieceColor>()
    /** The names go with the players when they change sides. */
    private fun whoSits() { if (marks21.isEmpty()) return
        if (marksFor !== setup) { marksFor = setup; val people = Players.load(this); for ((c, m) in marks21) setup[c == PieceColor.WHITE].let { p -> m.set(setup.nameOf(this, c == PieceColor.WHITE), PlayerPics.of(this, people.of(p.who)?.pic)) } }
        for ((c, m) in marks21) { val h = fx.handView(c); h?.onFocus = ::whoSits
            m.light(io.github.excusemi.dungeonchess.fx.ui21.PlayerMark.bright(c, turnOf(), dg.ended != null)); val away = c in outNow || h?.focused == true || (keyBoxes[c]?.childCount ?: 0) > 0; m.away(away)
            // His clock lies across from it, and goes only for the keys of an answer.
            if (duo == null) sideClocks[c]?.let { k -> val a = if ((keyBoxes[c]?.childCount ?: 0) > 0) 0f else 1f; if (k.alpha != a) k.alpha = a } } }
    private val places21 = mutableMapOf<PieceColor, io.github.excusemi.dungeonchess.fx.table.CardPlace>()
    private val PLACE_ROOM = 26
    private val darkNow = HashMap<PieceColor, Boolean>()
    private var darkMove: android.animation.ValueAnimator? = null
    /** Who is not to move, or is asked something, has his cards and gems in the dark: the things themselves, never the wood. In 0.3 s. */
    private fun lights21() {
        if (tray21 == null) return
        val live = dg.ended == null; val q = dg.question?.takeIf { live && dg.rolling == null }
        val want = PieceColor.entries.associateWith { c -> if (split21) live && turnOf() != c || q != null && q.side == c else q != null && c == humanSide() }
        val light = PieceColor.entries.associateWith { c -> if (live && turnOf() == c && dg.game.phase != OtbPhase.SETUP) 1f else 0f }
        if (want == darkNow && turnLights.all { (c, v) -> v.tag == light[c] }) return
        val first = darkNow.isEmpty(); darkNow.clear(); darkNow.putAll(want)
        fun rows(c: PieceColor) = if (split21) (if (c == PieceColor.WHITE) manaWhite21 else manaBlack21) else manaRow21.takeIf { c == humanSide() }
        val from = PieceColor.entries.associateWith { c -> fx.handView(c)?.dark ?: 0f }; val was = turnLights.mapValues { it.value.alpha }
        turnLights.forEach { (c, v) -> v.tag = light[c] }
        fun put(k: Float) { for (c in PieceColor.entries) { val d = from.getValue(c).let { a -> a + ((if (want.getValue(c)) 1f else 0f) - a) * k }; fx.handView(c)?.dark = d; rows(c)?.dark = d; turnLights[c]?.let { v -> v.alpha = was.getValue(c).let { a -> a + (light.getValue(c) - a) * k } } } }
        darkMove?.cancel()
        if (first || !android.animation.ValueAnimator.areAnimatorsEnabled()) put(1f)
        else darkMove = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = 300; addUpdateListener { put(it.animatedValue as Float) }; start() }
    }
    /** A held or played card is above everything on the table, the pile and the bars too; the chips of the lights make room for it. */
    private fun cardOut(c: PieceColor, out: Boolean) {
        if (out) outNow += c else outNow -= c; whoSits()
        val h = halves21[c] ?: return; val z = if (out) 1f else 0f
        if (h.translationZ != z) h.translationZ = z
        val covered = duo == null && setup.seat(c == PieceColor.WHITE) != 0 && out; val a = if (covered) 0f else 1f; if (activeBox.alpha != a) activeBox.alpha = a
    }
    private fun kitText(px: Float, color: Int, bold: Boolean = false) = io.github.excusemi.dungeonchess.fx.ui21.kitText(this, px, color, bold)
    private val v21 get() = tray21 != null
    private var skipKey: View? = null
    private var maiaLabel: View? = null
    /** Who sits at the far end: the boss of Maia's level. */
    private fun seated(): io.github.excusemi.dungeonchess.fx.table.Boss {
        val b = io.github.excusemi.dungeonchess.fx.table.Boss.of((opponent ?: Boss.of(setup.black.elo)).id); val t = phone ?: return b
        return phoneBoss?.takeIf { it.id == b.id } ?: t.seat(b).also { phoneBoss = it }
    }
    override val player: String? get() = opponent?.let { it.keyOf(if (::dg.isInitialized) dg.turn else setup.turn(0)) }
    override val opponent get() = if (!::setup.isInitialized || setup.twoHumans) null else setup.boss
    /** Two brothers: the bar and what was taken hang beside them as beside everybody, the banner goes over their heads and the name under the one who plays. */
    private var phone: PhoneTable? = null
    private var phoneBoss: io.github.excusemi.dungeonchess.fx.table.Boss? = null
    /** Phone: the board in its iron, the place of the hand, and the place of what is said. */
    private var frame21: FrameLayout? = null; private var handSlot: View? = null; private var talkSlot: FrameLayout? = null
    /** The shape of the screen decides, not the board: null on the Evo and on anything as high as that. */
    private fun phoneTable() = PhoneTable.of(this, AidlBoard.choice(this) && AidlBoard.touch(this), !::setup.isInitialized || setup.clock || listOf(true, false).any { setup.boss(it)?.id in PhoneTable.LOW_HEAD }, two = ::setup.isInitialized && setup.twoHumans)
    /** The whole width of a low screen ([WideTable]). */
    override val broad get() = phone?.wide == true
    /** What takes one half of two players fits on a low screen too: a column in the middle, the rest dark. */
    private fun cover(v: View) = io.github.excusemi.dungeonchess.fx.table.Cover.over(stage, v) { sheets.back() }
    private val halfPage get() = split21 || broad
    /** Phone: under the hand, so that a card that is dragged goes over everything on the table. */
    private fun onTable(v: View, l: FrameLayout.LayoutParams) { val t = table21!!; val at = handSlot?.let { t.indexOfChild(it) } ?: -1; if (at < 0) t.addView(v, l) else t.addView(v, at, l) }
    /** Everything the Evo's table has, in its place on a phone ([PhoneTable]). */
    private fun placePhone(t: PhoneTable, bub: io.github.excusemi.dungeonchess.fx.ui21.Bubble, keys: View, mana: io.github.excusemi.dungeonchess.fx.ui21.ManaRow, hand: FrameLayout, banner: FrameLayout,
                           slot: View, cap: View, setBox: View, ask: View, bar: View, you: PieceColor) {
        val U = U21; val table = table21!!; handSlot = hand
        fun params(b: PhoneTable.Box) = FrameLayout.LayoutParams(U.ipx(b.w), U.ipx(b.h)).apply { leftMargin = U.ipx(b.x); topMargin = U.ipx(b.y) }
        fun put(v: View?, b: PhoneTable.Box) { v?.layoutParams = params(b) }
        // The board: under everything else on the table.
        (boardView.parent as? android.view.ViewGroup)?.removeView(boardView)
        // No board yet: a tap on the drawn one asks where to play, as the line under it does.
        boardView.edge = true; boardView.black = builtYouBlack; boardView.turn = 0; boardView.onTap = { if (connected != true && dg.ended == null) askBoard() }; boardView.contentDescription = "board"
        frame21 = FrameLayout(this).apply { background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(corner = 0.5f); contentDescription = "board_frame"
            addView(boardView, FrameLayout.LayoutParams(U.ipx(t.board.w), U.ipx(t.board.h), Gravity.CENTER)) }
        table.addView(io.github.excusemi.dungeonchess.fx.table.TableTop(this), 0, params(t.wood)); table.addView(frame21, 1, params(t.frame)); (t as? WideTable)?.let { table.addView(io.github.excusemi.dungeonchess.fx.table.TableTop(this), 1, params(it.ledge)) }
        (maiaLabel?.parent as? android.view.ViewGroup)?.let { p -> p.removeView(maiaLabel)
            maiaLabel = io.github.excusemi.dungeonchess.fx.table.NamePlate(this, flat = true).apply { text = bossLine(setup[builtYouBlack].elo); contentDescription = "maia_level"; explains("level", R.string.tip_level) }.also { onTable(it, params(t.name)) } }
        for (side in listOf(you.opposite, you)) { (taken21[side]?.parent as? android.view.ViewGroup)?.removeView(taken21[side])
            taken21[side] = TakenView(this, white = side == PieceColor.BLACK, brief = true, roomy = t.wide).also { v -> v.setOnClickListener { takenTip(v, side) }; onTable(v, params(if (side == you) t.takenYours else t.takenHis)) } }
        put(bar, t.bar); t.clocks().let { (w, b) -> put(sideClocks[PieceColor.WHITE], w); put(sideClocks[PieceColor.BLACK], b) }; put(mana, t.gems); mana.room = t.gems.w.toFloat(); mana.free = 16f
        put(fires[you], t.fire); put(hand, t.hand); hand.translationY = U.px(t.rest); hand.pivotX = U.px(t.hand.w / 2); hand.pivotY = U.px(20); hand.scaleX = t.restScale; hand.scaleY = t.restScale
        holds.forEach { h -> put(h.resign, t.resign); put(h.draw, t.draw) }
        // The pile is drawn in its own size: made smaller around its corner.
        deck21?.let { d -> d.layoutParams = FrameLayout.LayoutParams(U.ipx(116), U.ipx(130)).apply { leftMargin = U.ipx(t.pile.x); topMargin = U.ipx(t.pile.y) }; d.pivotX = 0f; d.pivotY = 0f; val k = minOf(t.pile.w / 116f, t.pile.h / 130f); d.scaleX = k; d.scaleY = k }
        (lying21[you]?.parent as? android.view.ViewGroup)?.removeView(lying21[you]); onTable(lyingRow(you, LOW_CARD, stack = true), params(t.lyingAt(seated().id)))
        put(activeBox, t.lights); put(missionChip, t.lights.copy(x = t.lights.right - 88, w = 88)); put(chips21, t.lights)
        (missions.layoutParams as FrameLayout.LayoutParams).let { it.gravity = Gravity.TOP; it.topMargin = U.ipx(t.strip.y); it.bottomMargin = 0; it.width = U.ipx(t.strip.w); it.leftMargin = U.ipx(t.strip.x); it.rightMargin = 0 }
        put(skipKey, PhoneTable.Box(118, 14 + t.top, 186, 72)); put(buttons, t.answers)
        status.setOnClickListener { if (boardless) askBoard() }
        tray21?.let(::toPieces)
        // The name and what was taken lie where words come: they make room.
        table.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener { override fun onPreDraw(): Boolean {
            if (table21 !== table) { table.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this); return true }
            val s = talkSlot ?: return true; val high = t.talkOf(seated().id) === t.talkHigh; val told = ((0 until s.childCount).any { s.getChildAt(it).let { v -> v.isShown && v.alpha > 0.05f && v.height > 0 && (v as? io.github.excusemi.dungeonchess.fx.ui21.Bubble)?.silent != true } } || banner.isShown && (banner.getChildAt(0) as? io.github.excusemi.dungeonchess.fx.RiddleBanner)?.up == true)
            for (v in listOfNotNull(maiaLabel, taken21[you], taken21[you.opposite]) + sideClocks.values) { val a = if (told && high == (v is io.github.excusemi.dungeonchess.fx.ui21.ClockPlate)) 0f else 1f; if (v.alpha != a) v.alpha = a }
            return true } })
        // The stage: from the upper edge of the board down.
        put(tray21, t.tray); tray21!!.bare(); val y0 = t.tray.y; val low = t.strip.y - y0
        put(slot, t.slot.copy(x = t.slot.x - t.tray.x, y = t.slot.y - y0)); ask.alpha = 0f
        fun strip(v: View?) { v?.layoutParams = FrameLayout.LayoutParams(U.ipx(t.strip.w), -2, Gravity.TOP).apply { topMargin = U.ipx(low); leftMargin = U.ipx(t.strip.x - t.tray.x) } }
        strip(cap); strip(task21); strip(liftCard); strip(setBox)
        status.layoutParams = LinearLayout.LayoutParams(-1, -2); for (v in listOf(status, liftCard)) { v.setPadding(U.ipx(22), U.ipx(10), U.ipx(22), U.ipx(16)); v.minHeight = U.ipx(if (t.wide) 150 else t.strip.h); v.gravity = Gravity.CENTER; v.maxLines = 7; v.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { fitStrip(v, t.strip.w - 22 - U21.run { v.paddingLeft / px(1) }.toInt()) } }) }
        // Beside each other: under each other the pieces reach over the letters of the board.
        (setBox as LinearLayout).let { it.removeAllViews(); it.addView(SetPiecesView(this, 112, 36, wide = true), LinearLayout.LayoutParams(-1, U.ipx(200))) }
        setBox.setPadding(U.ipx(20), U.ipx(6), U.ipx(20), U.ipx(14)); if (!t.wide) task21!!.low(t.strip.h, t.strip.w)
        (plate21?.layoutParams as? FrameLayout.LayoutParams)?.let { it.topMargin = U.ipx(t.strip.y); if (t.wide) it.leftMargin = U.ipx(t.stripOff) }
        // What is said, and every label: grows up from the upper edge of the board.
        (bub.parent as? android.view.ViewGroup)?.removeView(bub); talkSlot = FrameLayout(this).apply { clipChildren = false; addView(bub) }; table.addView(talkSlot, FrameLayout.LayoutParams(-1, -1))
        holds.forEach { h -> table.removeView(h.word); talkSlot!!.addView(h.word) }
        table.removeView(banner); table.addView(banner); seatPhone(); (keys.layoutParams as FrameLayout.LayoutParams).let { it.topMargin = U.ipx(t.keys); it.leftMargin = U.ipx(t.keysAt) }; keys.bringToFront()
    }
    /** [over] reaches over the board: what a finger does there is for the pieces. */
    private fun toPieces(over: View) {
        var onPieces = false
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        fun pass(tray: View, e: android.view.MotionEvent): Boolean {
            val p = IntArray(2); val q = IntArray(2); tray.getLocationInWindow(p); boardView.getLocationInWindow(q); val x = e.x + p[0] - q[0]; val y = e.y + p[1] - q[1]
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) onPieces = boardView.fingers != null && x >= 0 && y >= 0 && x < boardView.width && y < boardView.height
            if (!onPieces) return false
            val m = android.view.MotionEvent.obtain(e); m.setLocation(x, y); boardView.dispatchTouchEvent(m); m.recycle(); return true
        }
        over.setOnTouchListener(::pass)
    }
    // ------------------------------------------------------------------ two players on a phone ([DuoTable])

    private var duo: DuoTable? = null
    /** One player's half: what is there on his turn, what is there while he waits, and the signs that come over it. */
    private class DuoHalf(val hand: View, val row: FrameLayout, val rest: FrameLayout, val sign: FrameLayout, val words: io.github.excusemi.dungeonchess.fx.ui21.Bubble, val gems: View, val keys: View, val banner: FrameLayout) { var key = "" }
    private val duos = mutableMapOf<PieceColor, DuoHalf>()
    /** Whose cards are on the page. */
    private var duoSide: PieceColor? = null
    private fun duoAt(b: PhoneTable.Box) = FrameLayout.LayoutParams(U21.ipx(b.w), U21.ipx(b.h)).apply { leftMargin = U21.ipx(b.x); topMargin = U21.ipx(b.y) }

    private fun duoHalf(d: DuoTable, side: PieceColor, hand: FrameLayout, dmS: FrameLayout, banner: FrameLayout, bar: FrameLayout): View {
        val U = U21; val f = FrameLayout(this).apply { clipChildren = false }
        fun layer() = FrameLayout(this).apply { clipChildren = false; f.addView(this, FrameLayout.LayoutParams(-1, -1)) }
        turnLights[side] = io.github.excusemi.dungeonchess.fx.table.TurnLight(this).apply { alpha = 0f }.also { f.addView(it, FrameLayout.LayoutParams(U.ipx(760), U.ipx(d.half + 60)).apply { leftMargin = -U.ipx(20) }) }
        // Who waits: his name, what he took, how he stands, and the keys.
        val rest = layer()
        rest.addView(takenRow(side), duoAt(d.taken)); rest.addView(bar, duoAt(d.bar)); if (setup.practice) rest.addView(practicePlate(), duoAt(PhoneTable.Box(356, 90, 276, 54)))
        val mark = io.github.excusemi.dungeonchess.fx.ui21.PlayerMark(this); marks21[side] = mark; rest.addView(mark, duoAt(d.name))
        val keys = FrameLayout(this)
        fun key(icon: String, tag: String, x: Int, go: () -> Unit) = keys.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, icon = icon, iconSize = 64f).apply { contentDescription = tag; setOnClickListener { go() } }, duoAt(PhoneTable.Box(x, 0, 96, 104)))
        key("question", "legend", 0) { showHelp(side) }; key("gear", "menu", 104) { showMenu(side) }; rest.addView(keys, duoAt(d.help))
        rest.addView(BackKey.make(this) { tableBack(side) }, duoAt(d.back))
        // Always there.
        lyingRow(side, 50).let { v -> v.pivotX = 0f; v.pivotY = U.px(84); f.addView(v, FrameLayout.LayoutParams(U.ipx(Lying.widthOf(50)), U.ipx(84)).apply { leftMargin = U.ipx(d.lying.x); topMargin = U.ipx(d.lying.y) }) }
        val gems = d.gems(setup.clock); val mana = io.github.excusemi.dungeonchess.fx.ui21.ManaRow(this).apply { scale = 0.80f; room = gems.w.toFloat(); free = 10f; if (setup.clock) one = gems.w to gems.h; contentDescription = "gems"; setOnClickListener { gemTip(this, side) } }
        if (side == PieceColor.WHITE) manaWhite21 = mana else manaBlack21 = mana
        f.addView(mana, duoAt(gems))
        if (setup.clock) f.addView(clockPlate(side), duoAt(d.clock()))
        // Who is to move.
        val row = layer(); val was = holds.size; tableKeys(row, side, HoldSpot.TWO)
        holds.drop(was).forEach { h -> h.resign.layoutParams = duoAt(d.resign); h.draw.layoutParams = duoAt(d.draw); h.word.layoutParams = FrameLayout.LayoutParams(-2, U.ipx(68), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = -U.ipx(72) } }
        row.addView(fireBowl(side), duoAt(d.fire))
        f.addView(hand, duoAt(d.hand))
        val sign = layer(); f.addView(banner, duoAt(d.said))
        val tray = if (side == PieceColor.WHITE) buttons else FrameLayout(this).also { fr -> TokenTray(this, stage) { playZone }.also { trays[side] = it; fr.addView(it, FrameLayout.LayoutParams(-1, -2)) } }
        f.addView(tray, duoAt(d.answers))
        val words = io.github.excusemi.dungeonchess.fx.ui21.Bubble(this).apply { setKeyWord(null); setLine(dmS); low(); setPadding(U.ipx(66), U.ipx(6), U.ipx(18), U.ipx(14)); pivotX = 0f; pivotY = 0f }
        plaques[side] = words; f.addView(words, duoAt(d.said).apply { height = -2 })
        words.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> main.post { if (duos[side]?.words === words) { duos[side]!!.key = ""; duoLook() } } }
        duos[side] = DuoHalf(hand, row, rest, sign, words, mana, tray, banner)
        return RotateLayout(this, setup.seat(side == PieceColor.WHITE)).apply { clipChildren = false; addView(f); halves21[side] = this }
    }

    /** The whole page: the board in the middle, that never turns, and a half for each. Gives the place where the die comes. */
    private fun buildDuo(d: DuoTable, bar: FrameLayout, own: Map<PieceColor, List<FrameLayout>>): FrameLayout {
        val U = U21; val table = table21!!
        (boardView.parent as? android.view.ViewGroup)?.removeView(boardView); (bar.parent as? android.view.ViewGroup)?.removeView(bar)
        boardView.edge = true; boardView.black = false; boardView.turn = 0; boardView.onTap = null; boardView.contentDescription = "board"; boardView.seat = { white -> setup.seat(white) }
        frame21 = FrameLayout(this).apply { background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(corner = 0.5f); contentDescription = "board_frame"; addView(boardView, FrameLayout.LayoutParams(U.ipx(DuoTable.BOARD - 16), U.ipx(DuoTable.BOARD - 16), Gravity.CENTER)) }
        table.addView(frame21, duoAt(d.frame))
        // Over the board, for a moment only: the card that is played, the die. The rest of the time fingers go through to the pieces.
        val mid = FrameLayout(this).apply { clipChildren = false }; table.addView(mid, duoAt(d.frame.copy(x = 0, w = 720)))
        for (c in PieceColor.entries) { val p = io.github.excusemi.dungeonchess.fx.table.CardPlace(this, PLACE_ROOM); places21[c] = p; val s = d.slot
            mid.addView(RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { clipChildren = false; addView(p, FrameLayout.LayoutParams(-1, -1)) }, duoAt(PhoneTable.Box(s.x - PLACE_ROOM, s.y - PLACE_ROOM, s.w + 2 * PLACE_ROOM, s.h + 2 * PLACE_ROOM))) }
        val tr = io.github.excusemi.dungeonchess.fx.ui21.Tray(this, small = true); tr.bare(); tray21 = tr; mid.addView(tr, FrameLayout.LayoutParams(-1, -1))
        val arena = FrameLayout(this); tr.floor.addView(arena, FrameLayout.LayoutParams(-1, -1))
        midSlot21 = View(this).also { tr.floor.addView(it, FrameLayout.LayoutParams(U.ipx(d.slot.w), U.ipx(d.slot.h), Gravity.CENTER)) }
        toPieces(tr); toPieces(mid); playZone = mid
        bar.tag = "gauge_v"; evalSlot2 = if (setup.battle) null else FrameLayout(this)
        for ((side, v) in own) table.addView(duoHalf(d, side, v[0], v[1], v[2], if (side == PieceColor.WHITE) bar else evalSlot2 ?: FrameLayout(this)),
            FrameLayout.LayoutParams(-1, U.ipx(d.half), if (setup.seat(side == PieceColor.WHITE) == 0) Gravity.BOTTOM else Gravity.TOP))
        deck(false).let { v -> v.pivotX = 0f; v.pivotY = 0f; val k = minOf(d.pile.w / 116f, d.pile.h / 130f); v.scaleX = k; v.scaleY = k }
        activeBox.orientation = LinearLayout.HORIZONTAL; activeBox.gravity = Gravity.CENTER_VERTICAL
        trays.values.forEach { it.kit = true }; detail.visibility = View.GONE
        return arena
    }

    /** Something to read or to choose comes in the half of [side]: in the row ([DuoTable.said]) or under it ([DuoTable.wide]). */
    private fun duoSign(side: PieceColor, v: View, b: PhoneTable.Box, left: Boolean = false) {
        val into = duos[side]?.sign ?: return; if (v.parent === into) return
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        into.addView(v, FrameLayout.LayoutParams(if (left) -2 else U21.ipx(b.w), -2).apply { leftMargin = U21.ipx(b.x); topMargin = U21.ipx(b.y) })
    }

    /** The cards go to who is to move, but never while something is on its way or waits for an answer. */
    private fun duoTurn() {
        val was = duoSide; val now = dg.sideToMove; if (was == now || was != null && dg.ended != null) return
        if (was != null && (dg.looking || dg.answers != null || offer != null || dg.rolling != null || tray21?.rolling == true || dg.choice != null || dg.promotionNow != null || dg.inPlay != null || touchHand.up != null ||
                tip == null && sheets.any || fx.handView(was)?.moving == true)) return
        if (was != null) closeTip()
        duoSide = now; Log.i("DungeonQA", "duo ${now.name.lowercase()}")
        val row = duos[now]?.row ?: return
        for ((v, w, h) in listOf(Triple(deck21, 116, 130), Triple(activeBox, -2, 84))) v?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); row.addView(it, FrameLayout.LayoutParams(if (w < 0) w else U21.ipx(w), U21.ipx(h)).apply { leftMargin = U21.ipx(duo!!.pile.x); topMargin = U21.ipx(duo!!.pile.y) }) }
    }

    /** What each half shows now. Looked at all the time; only what changes moves, and all of it together. */
    private fun duoLook() {
        val d = duo ?: return; if (duos.isEmpty() || !::dg.isInitialized) return
        val first = duoSide == null; duoTurn(); val U = U21
        table21?.show(reviewPanel == null)
        val ms = if (first || io.github.excusemi.dungeonchess.fx.fire.Fire.calm) 0L else 280L
        fun fade(v: View, on: Boolean) { if (v.getTag(R.id.duo_on) == on) return; v.setTag(R.id.duo_on, on); v.animate().cancel()
            if (on) v.visibility = View.VISIBLE
            v.animate().alpha(if (on) 1f else 0f).setDuration(ms).withEndAction { if (v.getTag(R.id.duo_on) == false) v.visibility = View.INVISIBLE }.start() }
        for ((side, h) in duos) {
            val moves = side == duoSide; val asked = (keyBoxes[side]?.childCount ?: 0) > 0 && dg.ended == null; 
            // Three Choices beside another hint: the signs say it all, their place is that of the words.
            val aside = moves && !asked && hintRow?.isShown == true && doors21?.parent === h.sign; val speaks = !h.words.silent && !aside; h.words.translationX = if (aside) U.px(1500) else 0f
            val signs = (0 until h.sign.childCount).map { h.sign.getChildAt(it) }.filter { it.visibility == View.VISIBLE }; val told = doors21?.takeIf { it.parent === h.sign } != null && dg.doorAnswer != null
            // Without words there is nothing to tap there: the keys under it are free.
            h.words.asks = asked
            if (h.words.isClickable != speaks) h.words.isClickable = speaks
            // The words: in the row if they fit there, else under it.
            var under = false
            if (speaks) { val spots = if (asked) listOf(d.question) else if (!moves) listOf(d.told) else if (hintRow?.isShown == true) listOf(d.wide) else listOf(d.said, d.wide)
                val key = "$moves $asked ${spots.size} ${h.words.height}"
                if (h.key != key) {
                    var set = spots.last() to 0.8f
                    search@ for (b in spots) for (k in floatArrayOf(1f, 0.9f, 0.8f)) { h.words.measure(View.MeasureSpec.makeMeasureSpec((U.px(b.w) / k).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); if (h.words.measuredHeight * k <= U.px(b.h) + 1) { set = b to k; break@search } }
                    val (b, k) = set; val l = h.words.layoutParams as FrameLayout.LayoutParams; val w = (U.px(b.w) / k).toInt()
                    h.words.scaleX = k; h.words.scaleY = k
                    if (l.width != w || l.leftMargin != U.ipx(b.x) || l.topMargin != U.ipx(b.y)) { l.width = w; l.leftMargin = U.ipx(b.x); l.topMargin = U.ipx(b.y) }
                    h.words.requestLayout(); h.key = "$moves $asked ${spots.size} ${h.words.measuredHeight}"
                }
                under = moves && !asked && (h.words.layoutParams as FrameLayout.LayoutParams).topMargin == U.ipx(d.wide.y)
            }
            val inRow = moves && !asked && (speaks && !under || h.banner.let { b -> (b.getChildAt(0) as? io.github.excusemi.dungeonchess.fx.RiddleBanner)?.up == true } || signs.any { (it.layoutParams as FrameLayout.LayoutParams).topMargin < U.ipx(d.wide.y) })
            val lower = under || signs.any { (it.layoutParams as FrameLayout.LayoutParams).topMargin >= U.ipx(d.wide.y) }
            // The answer of Three Choices comes when the other one is to move already: what he took and the bar make room, on a low screen the keys too.
            val long = told && U.px(d.wide.y) + doors21!!.height > U.px(d.back.y); for (i in 0..1) h.rest.getChildAt(i).let { v -> val a = if (!moves && signs.isNotEmpty()) 0f else 1f; if (v.alpha != a) v.alpha = a }
            fade(h.row, moves && !inRow); fade(h.rest, !moves && !asked && !long); lying21[side]?.let { v -> fade(v, !inRow); val n = v.wide; val room = U.px(if (moves) d.lying.w else 240); val k = if (n > room) room / n else 1f; if (v.scaleX != k) { v.scaleX = k; v.scaleY = k } }
            // A card that is tapped stands up whole, in the place of the signs.
            val stands = fx.handView(side)?.standing == true; fade(h.sign, !(lower && stands))
            val y = if (!moves || asked || told) U.px(d.half - d.hand.y + d.top + 40) else if (lower && !stands) U.px(d.lower) else 0f
            if (h.hand.tag != y) { h.hand.tag = y; h.hand.animate().translationY(y).setDuration(ms).start() }
        }
        // The lights have the place of the pile, two of them that of resign and draw too.
        val n = activeBox.childCount; val on = n > 0 && activeBox.isShown; val b = d.lights(n)
        val need = (0 until n).sumOf { val l = activeBox.getChildAt(it).layoutParams as LinearLayout.LayoutParams; l.width + l.marginStart }.coerceAtLeast(1); val k = minOf(1f, U.px(b.w) / need)
        (activeBox.layoutParams as? FrameLayout.LayoutParams)?.let { l -> val x = (U.px(b.right) - need * k).toInt(); val y = (U.px(b.y) + U.px(b.h) * (1 - k) / 2).toInt(); if (l.leftMargin != x || l.topMargin != y) { l.leftMargin = x; l.topMargin = y; activeBox.requestLayout() } }
        activeBox.pivotX = 0f; activeBox.pivotY = 0f; activeBox.scaleX = k; activeBox.scaleY = k
        deck21?.translationX = if (on) U.px(1500) else 0f; holds.forEach { h -> for (v in listOf(h.resign, h.draw)) v.translationX = if (on && n > 1) U.px(1500) else 0f }
    }

    /** What depends on who sits there: where his words are. */
    private fun seatPhone() {
        val t = phone ?: return; val U = U21; val b = plaques[humanSide21()] ?: return; val id = seated().id; val box = t.talkOf(id); val high = box === t.talkHigh
        fun at() = FrameLayout.LayoutParams(U.ipx(box.w), -2, if (high) Gravity.TOP else Gravity.BOTTOM).apply { leftMargin = U.ipx(box.x); if (high) topMargin = U.ipx(box.y) else bottomMargin = U.ipx(t.high - box.bottom) }
        b.layoutParams = at(); b.wide = box.w; b.tailUp = !high; if (high) { b.tailDown = false; b.tailDown = true; b.tailAt = 0.6f } else b.tailAt = (seated().halves.getOrNull(if (::dg.isInitialized) dg.turn ?: 0 else 0)?.chest ?: 360f).let { (t.onScreen(it) - box.x) / box.w }
        for (h in holds) h.word.layoutParams = at().apply { width = -2; height = U.ipx(68); gravity = (if (high) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL; leftMargin = 0; rightMargin = U.ipx(-t.talkOff) }
        banner21?.layoutParams = FrameLayout.LayoutParams(U.ipx(box.w), U.ipx(if (high) box.h else box.h + 16)).apply { leftMargin = U.ipx(box.x); topMargin = U.ipx(if (high) box.y else box.y - 16) }
        (fxOrNull as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.talkWide(box.w, !high)
        Log.i("DungeonQA", "phone ${t.high} top=${t.top} $id")
    }
    private fun humanSide21() = if (builtYouBlack) PieceColor.BLACK else PieceColor.WHITE
    /** One large line, or two smaller ones: that is as high as the gems it lies over. */
    private fun fitStrip(v: TextView, room: Int) {
        for (sz in intArrayOf(36, 34, 32, 29)) { v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U21.px(sz)); if (android.text.StaticLayout.Builder.obtain(v.text, 0, v.text.length, v.paint, U21.ipx(room)).build().lineCount <= (if (broad) 4 else if (sz > 30) 1 else 2)) break }
    }
    private var gemsAside = false
    /** The board as wide as the phone: a tapped card brings the whole hand up; it goes down when that card does, and never under a card on its way. */
    private var handUp = false
    private fun standUp(h: io.github.excusemi.dungeonchess.fx.hand.HandView, up: Boolean) {
        if (up) { if (h.standing && !handUp) { handUp = true; calm21() }; return }
        if (!handUp) return
        main.postDelayed({ if (h.standing) return@postDelayed; if (h.moving && h.isAttachedToWindow) standUp(h, false) else if (handUp) { handUp = false; calm21() } }, 90)
    }
    private var backCorner: View? = null
    /** Phone: what is told lies over the gems; when it needs more, the hand goes down under the edge until it is gone. */
    private fun makeRoom(told: List<Pair<View, android.graphics.Rect>>) {
        val t = phone ?: return; val hand = handSlot ?: return; val U = U21
        // The whole plate counts here, not only its words.
        val seen = told.map { (v, r) -> v to Look.toWindow(v, 0f, 0f).let { a -> android.graphics.Rect(minOf(a.x.toInt() - U.ipx(16), r.left), minOf(a.y.toInt(), r.top), maxOf(a.x.toInt() + v.width + U.ipx(16), r.right), maxOf(a.y.toInt() + v.height, r.bottom)) } }
        val gems = android.graphics.Rect(U.ipx(t.gems.x), U.ipx(t.gems.y), U.ipx(minOf(t.gems.right, t.lights.x - 18)), U.ipx(t.gems.bottom)); gemsAside = seen.any { android.graphics.Rect.intersects(it.second, gems) }
        // A few cards leave room for the gems beside them, more go down.
        val down = dg.ended == null && seen.any { it.second.bottom > U.px(t.cards.y + 14) } || gemsAside && t.big && !t.besideCards(fx.handView(humanSide())?.count ?: 0); val up = handUp && !down; val y = if (down) U.px(t.high - t.hand.y + 60) else if (up) 0f else U.px(t.rest); val k = if (up) 1f else t.restScale
        if (hand.tag != y) { hand.tag = y; hand.animate().translationY(y).scaleX(k).scaleY(k).setDuration(if (io.github.excusemi.dungeonchess.fx.fire.Fire.calm) 0 else 220).start() }
        val fire = android.graphics.Rect(U.ipx(t.fire.x + 4), U.ipx(t.fire.y + 4), U.ipx(t.fire.right), U.ipx(t.fire.bottom))
        manaRow21?.let { v -> val to = if (!gemsAside || t.gemsAside == t.gems) null else {
                // Under what is told when it is high, and at the wall when answers lie there too.
                val low = seen.maxOf { it.second.bottom } / U.px(1); val at = t.gemsAside; val spots = listOf(at, at.copy(y = low.toInt() + 12)).filter { it.bottom <= t.high - 12 }
                if (!t.big) at else spots.firstOrNull { b -> seen.none { android.graphics.Rect.intersects(it.second, android.graphics.Rect(U.ipx(b.x), U.ipx(b.y), U.ipx(b.right), U.ipx(b.bottom))) } } ?: t.gemsHigh }
            v.one = to?.let { it.w to it.h }; v.translationX = to?.let { U.px(it.x - t.gems.x) } ?: 0f; v.translationY = to?.let { U.px(it.y - t.gems.y) } ?: 0f }
        if (gemsAside) deck21?.alpha = 0f else if (!pileAway && midSlot21?.visibility == View.VISIBLE) deck21?.alpha = 1f
        if (t.big) { val row = android.graphics.Rect(U.ipx(t.aside.x), U.ipx(t.aside.y), U.ipx(t.aside.right), U.ipx(t.aside.bottom))
            val away = seen.any { android.graphics.Rect.intersects(it.second, row) } || activeBox.isShown && activeBox.childCount > 1 || missionChip?.isShown == true || chips21?.let { it.isShown && (it as android.view.ViewGroup).childCount > 0 } == true
            for (v in holds.flatMap { listOf<View>(it.resign, it.draw) }) v.translationX = if (away) U.px(720) else 0f
            // One light takes only the place of the pile.
            deck21?.translationX = if (away || activeBox.isShown && activeBox.childCount > 0) U.px(720) else 0f }
        // Beside the board only resign, draw and the lights lie where something is told.
        if (t.wide) { fun under(b: PhoneTable.Box) = seen.any { android.graphics.Rect.intersects(it.second, android.graphics.Rect(U.ipx(b.x), U.ipx(b.y), U.ipx(b.right), U.ipx(b.bottom))) }
            for (h in holds) for ((v, b) in listOf<Pair<View, PhoneTable.Box>>(h.resign to t.resign, h.draw to t.draw)) v.translationX = if (under(b)) U.px(720) else 0f
            activeBox.translationX = if (under(t.lights)) U.px(720) else 0f }
        fires.values.forEach { it.translationX = if (seen.any { p -> android.graphics.Rect.intersects(p.second, fire) }) U.px(720) else 0f }
    }
    private fun placeWall() {
        val U = io.github.excusemi.dungeonchess.fx.ui21.U; val two = opponent?.pair == true; if (split21 || taken21.isEmpty()) return
        if (phone != null) { seatPhone(); if (::dg.isInitialized) placeName(); return }
        fun put(v: View?, x: Int, y: Int, w: Int, h: Int) { val l = v?.layoutParams as? FrameLayout.LayoutParams ?: return; l.leftMargin = U.ipx(x); l.topMargin = U.ipx(y); l.width = U.ipx(w); l.height = U.ipx(h); v.layoutParams = l }
        val you = if (setup.white.kind == PlayerKind.MAIA) PieceColor.BLACK else PieceColor.WHITE; put(taken21[you.opposite], 10, 545, 46, 280); put(taken21[you], 64, 545, 46, 280)
        put(evalSlot21, 616, 556, 100, 292); if (two) put(banner21, 172, 148, 334, 172) else put(banner21, 118, 600, 490, 260)
        if (::dg.isInitialized) placeName(); Log.i("DungeonQA", "wall two=$two")
    }
    /** The name plate lies between the paws; these three keep them close together. */
    private fun nameWide() = when (opponent?.id) { "toad", "bear" -> 166; "tiger" -> 184; else -> 224 }
    private fun placeName() { val v = maiaLabel as? TextView ?: return; val U = io.github.excusemi.dungeonchess.fx.ui21.U; val n = if (opponent?.pair == true) dg.turn else null
        val s = bossLine(setup[dg.isBot(PieceColor.WHITE)].elo); if (v.text.toString() != s) v.text = s
        if (phone != null) return
        val l = v.layoutParams as FrameLayout.LayoutParams; val wide = nameWide(); val x = U.ipx(when (n) { null -> 360; 0 -> 270; else -> 475 } - wide / 2); val w = U.ipx(wide); if (l.leftMargin != x || l.width != w) { l.leftMargin = x; l.width = w; v.layoutParams = l }
        // What is said comes from him.
        plaques[humanSide()]?.let { b -> val at = when (n) { null -> 0.64f; 0 -> 0.4f; else -> 0.9f }; if (b.tailAt != at) { b.tailAt = at; b.invalidate() } } }
    private fun bossLine(elo: Int) = str(player!!).let { if (opponent!!.pair) it else it.substringAfter(' ') } + "\n" + (if (setup.practice) getString(R.string.practice) else getString(R.string.maia_strength, elo))
    /** "Practice game", on a small bronze plate. */
    private fun practicePlate() = io.github.excusemi.dungeonchess.fx.table.NamePlate(this, flat = true).apply { text = getString(R.string.practice); contentDescription = "practice_plate" }
    /** What she holds: how many cards and gems. */
    private fun herTip(): String {
        fun n(one: Int, more: Int, k: Int) = if (k == 1) getString(one) else getString(more, k)
        val h = dg.hands.getValue(humanSide().opposite)
        return say(R.string.maia_has, n(R.string.cards_one, R.string.cards_n, h.cards.size), n(R.string.gems_one, R.string.gems_n, h.mana))
    }
    /** Maia's gems beside her cards: one gem with their number. */
    private var herGems: HerGems? = null
    private class HerGems(c: android.content.Context) : View(c) {
        private val faces = io.github.excusemi.dungeonchess.fx.hand.CardFaces(c)
        var mana = -1; set(v) { if (v != field) { field = v; invalidate() } }
        var coming = 0; set(v) { if (v != field) { field = v; invalidate() } }
        override fun onDraw(cv: android.graphics.Canvas) {
            if (mana < 0) return
            val U = io.github.excusemi.dungeonchess.fx.ui21.U
            // The same stone as the costs on the cards.
            faces.gem(cv, width / 2f, width * 0.56f, width * 0.44f, mana)
            if (coming > 0) U.display(cv, context, "+$coming", width / 2f, width * 1.28f, U.px(30), U.LIT, android.graphics.Paint.Align.CENTER)
        }
    }
    /** The back key in [c]'s half: a card held up there goes back first. */
    private fun tableBack(c: PieceColor) { if (sheets.any) sheets.back() else leave(c) }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); StartLog.changed(applicationContext, applicationContext.resources.configuration); Look.refit(this) }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (!dg.boardOnSetup) saveProgress(); out.putString("id", gameId); out.putString("setup", setup.toJson().toString()); if (dg.boardOnSetup) playFen?.let { out.putString("play_fen", it); out.putString("play_state", playState) }
        settingsWas?.let { out.putString("settings_was", it.toJson().toString()); out.putString("settings_for", settingsFor?.name) }
    }

    /** Every setting there is, over the game. The menu stays open behind it, so the game waits, clock and all. */
    private fun openSettings(c: PieceColor) {
        savedPly = -1; saveProgress(); settingsWas = NewGame.load(this); settingsFor = c
        startActivity(android.content.Intent(this, SetupActivity::class.java).putExtra("in_game", true).putExtra("page", "settings"))
    }

    /** Back from them: what can change now does so in front of the player, the rest waits for the next game. */
    private fun settingsClosed() {
        val was = settingsWas ?: return; settingsWas = null
        menuClose?.invoke()
        board.brightness = getSharedPreferences("settings", MODE_PRIVATE).getFloat(Bright.KEY, Bright.DEFAULT).toDouble()
        if (::dg.isInitialized) dg.bookFor = bookShown()
        val now = NewGame.load(this); val next = setup.live(was, now, rules())
        if (now != was) later = now.build(rules())
        if (next != setup) {
            setup = next; dg.change(next)
            (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.botSpeed = if (next.botSpeed == "fast") 0.5f else 1f
            placeWall(); (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.sit()
        }
        Log.i("DungeonQA", "settings closed changed=${now != was} at_once=${next.toJson()}")
        savedPly = -1; saveProgress(); refresh()
        settingsFor?.let { c -> if (reviewPanel == null) showMenu(c) }; settingsFor = null
    }

    override fun onStart() {
        super.onStart()
        board.open(); lessonUi.forEach { it() }
        if (away) {
            away = false; (fxOrNull as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.comeBack()
            board.setPlacementListener(onBoard)
            SystemClock.uptimeMillis().let { dg.skipTime(it, it - awaySince); used = it }
        }
        settingsClosed(); if (::dg.isInitialized) { prefs().getString("book_want", null)?.let { dg.bookWant = it }; dg.bookFor = bookShown() }
        main.removeCallbacks(ticker)
        if (asleep) wakeUp() else main.post(ticker)
    }

    // ------------------------------------------------------------------ sleep

    /** The last time somebody did something: a touch, a piece, a key. Maia and the pictures do not count. */
    private var used = SystemClock.uptimeMillis()
    private var awaySince = 0L; private var sleptAt = 0L; private var asleep = false
    private var lastPlacement: String? = null; private var swallow = false
    private var dusk: View? = null
    private val driver = Driver({ board.drive(it) }, { LedLog.note(System.currentTimeMillis(), it) })
    private val onBoard: (String, Long) -> Unit = { p, now ->
        val moved = lastPlacement != null && lastPlacement != p; lastPlacement = p
        if (moved && !driver.busy) { if (asleep) wakeUp() else use(now) }
        if (!asleep) { val to = if (board.drives) dg.drivesTo else null; if (!board.drives || !driver.read(p, to?.first, to?.second == true, now)) dg.onPlacement(p, now); pushLeds(now) }
    }
    private fun use(now: Long = SystemClock.uptimeMillis()) {
        used = now
        dusk?.let { v -> dusk = null; v.animate().alpha(0f).setDuration(250).withEndAction { (v.parent as? android.view.ViewGroup)?.removeView(v) }.start(); (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.drowse(false) }
    }
    /** Darker in the last minute, then asleep: true when the app stops now. */
    private fun drowsy(now: Long): Boolean {
        if (autoplay) return false
        val r = rules(); val all = (intent.getIntExtra("demo_sleep", 0).takeIf { it > 0 } ?: if (dg.ended != null) r.readSeconds else r.sleepSeconds) * 1000L; val dim = minOf(r.drowseSeconds * 1000L, all / 2)
        val left = used + all - now
        if (left > dim) return false
        val v = dusk ?: View(this).apply { setBackgroundColor(0xFF000000.toInt()); alpha = 0f; contentDescription = "dusk" }.also { dusk = it; stage.addView(it, FrameLayout.LayoutParams(-1, -1)); (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.drowse(true); Log.i("DungeonFx", "drowsy") }
        v.bringToFront(); v.alpha = (if (dg.ended != null) r.readDim.toFloat() else 0.8f) * (1f - left.coerceAtLeast(0) / dim.toFloat())
        if (left > 0) return false
        saveProgress(); asleep = true; sleptAt = now; torches()
        main.removeCallbacks(ticker); main.removeCallbacks(pump); pumping = false
        io.github.excusemi.dungeonchess.fx.sound.SoundEngine.leave()
        board.clearLeds(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); Look.immersive(this)
        Log.i("DungeonFx", "asleep")
        return true
    }
    private fun wakeUp() {
        if (!asleep) return
        val now = SystemClock.uptimeMillis(); asleep = false; torches(); dg.skipTime(now, now - sleptAt)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); Look.immersive(this)
        val power = getSystemService(POWER_SERVICE) as android.os.PowerManager
        @Suppress("DEPRECATION")
        if (!power.isInteractive) power.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "dungeonchess:piece").acquire(3000)
        use(now); main.removeCallbacks(ticker); main.post(ticker)
        Log.i("DungeonFx", "awake after ${now - sleptAt}")
    }
    /** The touch that wakes does nothing else. */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) swallow = asleep || dusk != null
        if (asleep) wakeUp() else use()
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) io.github.excusemi.dungeonchess.fx.sound.SoundEngine.release(true)
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) (fxOrNull as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.skipDeal()
        if (!swallow && e.actionMasked == android.view.MotionEvent.ACTION_DOWN && ::dg.isInitialized && dg.doorPicked != null) dg.pickDoor(null)
        // A label goes when you let go and touch something else.
        if (!swallow && e.actionMasked == android.view.MotionEvent.ACTION_DOWN) tip?.let { t ->
            val a = Look.toWindow(t, 0f, 0f); val b = Look.toWindow(t, t.width.toFloat(), t.height.toFloat())
            if (t is RotateLayout || e.x !in minOf(a.x, b.x)..maxOf(a.x, b.x) || e.y !in minOf(a.y, b.y)..maxOf(a.y, b.y)) t.postDelayed({ if (tip === t) closeTip() }, 260)
        }
        if (!swallow) return super.dispatchTouchEvent(e)
        if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) swallow = false
        return true
    }
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        val dark = asleep || dusk != null
        if (asleep) wakeUp() else use()
        return dark || super.dispatchKeyEvent(e)
    }

    override fun onStop() {
        io.github.excusemi.dungeonchess.fx.hand.HandLog.save(applicationContext)
        // Screen off keeps the game running on the Evo (clock, timers, LEDs); leaving the app pauses it.
        val interactive = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        // Elsewhere that would keep a phone awake and its line to an Air open.
        if (!AidlBoard.playsOn(interactive, AidlBoard.installed(this, AidlBoard.EVO_PACKAGE))) {
            Took.write(applicationContext)
            io.github.excusemi.dungeonchess.fx.sound.SoundEngine.leave()
            main.removeCallbacks(ticker); levelRest(false)
            away = true; awaySince = SystemClock.uptimeMillis()
            board.setPlacementListener(null); board.leave()
        }
        super.onStop()
    }

    /** The game in progress, saved after every move so it can be continued from the setup screen (code review 22). */
    /** Which game the saved one is. */
    private var gameId = java.util.UUID.randomUUID().toString()
    private var savedPly = -1
    private var savedWon: String? = null
    private fun saveProgress() {
        val n = dg.game.moves.size
        if (dg.ended != null) { if (savedPly != -2) { Saved.remove(this, setup, gameId); savedPly = -2 }; return }
        // A capture that was won is saved before it is made on the board: leaving gives no new throw.
        val won = dg.saveKey()
        if (dg.boardOnSetup || n == savedPly && won == savedWon || n == 0 && won == null) return
        savedPly = n; savedWon = won
        // His moves are looked at while the opponent waits or thinks about his own, so that "Make it even" knows at once.
        if (setup.canEven) dg.game.moves.lastOrNull()?.takeIf { !dg.isBot(it.color) && dg.pliesPlayed > LevelFit.SKIP }?.let { runCatching { LevelFinder.watch(this, io.github.excusemi.evo.chesscore.ChessPosition.fromFen(it.fenBefore), it.move) } }
        val fen = dg.saveFen; val state = dg.saveState()
        Saved.put(this, setup, org.json.JSONObject().put("setup", setup.toJson()).put("id", gameId).put("fen", fen).put("moves", dg.pliesPlayed).put("state", state))
        tape?.state(fen, state, dg)
    }

    /** For the QA driver, only while [v] is on the screen: Android keeps the window's list of listeners when it makes the screen anew, and with it every old screen (35 MB each). */
    private fun onLayout(v: View, f: () -> Unit) {
        if (!BuildConfig.DEBUG) return
        val l = android.view.ViewTreeObserver.OnGlobalLayoutListener { f() }
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) = x.viewTreeObserver.addOnGlobalLayoutListener(l)
            override fun onViewDetachedFromWindow(x: View) = x.viewTreeObserver.removeOnGlobalLayoutListener(l)
        })
        if (v.isAttachedToWindow) v.viewTreeObserver.addOnGlobalLayoutListener(l)
    }

    override fun onDestroy() {
        levelRest(false); tape?.leave(); if (LevelFinder.found === hearLevel) LevelFinder.found = null
        dg.close()
        board.close()
        fx.release()
        worker.shutdownNow(); checker.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (drowsy(now)) return
            if (boardView.fingers != null && connected == true) touchHand.follow(dg, now)?.let { boardView.slide(it); hisMove = it.firstOrNull() }
            dg.tick(now)
            calm21()
            pushLeds(now)
            saveProgress()
            main.postDelayed(this, 100)
        }
    }

    /** While a light runs along a move its steps are looked at more often than the ticker does. */
    private var pumping = false
    private val pump = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            pushLeds(now)
            if (dg.trailing(now)) main.postDelayed(this, 25) else pumping = false
        }
    }

    private fun pushLeds(now: Long) {
        if (asleep) return
        if (dg.trailing(now) && !pumping) { pumping = true; main.post(pump) }
        val f = dg.frame(now)
        if (phone == null && duo == null) boardView.leds = f.colors
        else {
            // The arrow is the way: without it the squares along it would look like more pieces to put down.
            val way = if (boardView.arrows.isEmpty()) emptySet<Int>() else dg.carry?.first?.let { m -> (if (m.castle) (0 until 64).toSet() else Trail.path(m).drop(1).dropLast(1).toSet()) - boardView.arrows.flatMap { listOf(BoardFen.index(it.first), BoardFen.index(it.second)) }.toSet() }.orEmpty()
            // On the screen nobody has to carry his move: it goes by itself, so no lights for the hands.
            val l = IntArray(64) { i -> if ((i in way || boardView.fingers != null) && Meaning.of(f.colors[i]) == Meaning.HIS_MOVE) 0 else f.colors[i] }
            if (!boardView.leds.contentEquals(l)) { boardView.leds = l; boardView.invalidate() }
        }
        board.show(f, quick = dg.trailing(now))
    }

    // ------------------------------------------------------------------ Host

    override fun now() = SystemClock.uptimeMillis()
    override fun post(delayMs: Long, block: () -> Unit) { main.postDelayed({ if (!isDestroyed) block() }, delayMs) }
    override fun check(block: () -> Unit) {
        if (!checker.isShutdown) checker.execute { runCatching(block).onFailure { Log.e("Dungeon", "checker", it) } }
    }
    override fun background(block: () -> Unit) {
        if (worker.isShutdown) return
        worker.execute { runCatching(block).onFailure { Log.e("Dungeon", "worker", it) } }
    }
    override fun worth(p: io.github.excusemi.evo.chesscore.ChessPosition, nodes: Int): Map<String, Float>? = Stockfish.first { Stockfish.quick(applicationContext)?.use { j -> runCatching { j.each(p, nodes) }.onFailure { Log.w("Dungeon", "stockfish", it) }.getOrNull() } }
    override fun compare(p: io.github.excusemi.evo.chesscore.ChessPosition, m: io.github.excusemi.evo.chesscore.ChessMove, nodes: Int): Pair<Float, Float>? = runCatching { Stockfish.first { Judge.compare(p, m, nodes) { Stockfish.steady(applicationContext) } } }.onFailure { Log.w("Dungeon", "shield", it) }.getOrNull()
    override fun loose(p: io.github.excusemi.evo.chesscore.ChessPosition, side: PieceColor): Loose.Seen? = Stockfish.first { Stockfish.quick(applicationContext)?.use { j -> runCatching { Loose.of(j, p, side) }.onFailure { Log.w("Dungeon", "loose pieces", it) }.getOrNull() } }
    override fun took(what: String, ms: Long) = Took.add(if (what == "opponent") "opponent, ${Engines.foeName}" else what, ms)
    override fun fx() = fx
    override fun keep() { if (::dg.isInitialized) saveProgress() }
    override fun prompting() = offer != null || dg.paused
    override fun event(e: GameEvent) { tape?.event(e) }
    override fun opponent(elo: Int) = "${(opponent ?: Boss.of(elo)).label(this)} ($elo)"
    override val appName get() = getString(R.string.app_name)
    /** The network belongs to the opponent while he thinks. */
    private fun levelRest(on: Boolean = ::dg.isInitialized && dg.ended == null && dg.game.phase == OtbPhase.PLAYING && dg.isBot(dg.sideToMove)) { LevelFinder.busy = on }
    override fun changed() { levelRest(); refresh(); if (::dg.isInitialized) tape?.look(dg, now()); if (::dg.isInitialized && dg.trailing(now())) pushLeds(now()) }

    override fun botMoveShown(uci: String) {
        if (!autoplay) return
        val b = board as? EmuBoard ?: return
        // Mostly plain hands, now and then the awkward ones.
        val style = listOf("hands", "hands", "hands", "slide", "victim_first", "attacker_first", "rook_first", "knock").random(rnd)
        main.postDelayed({ b.play(this, uci, style) }, 400)
    }

    override fun saveGame(pgn: String, log: String) {
        val dir = File(filesDir, "games").apply { mkdirs() }
        val name = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        File(dir, "$name.pgn").writeText(pgn)
        File(dir, "$name.log").writeText(log)
        Log.i("Dungeon", "saved ${dir.absolutePath}/$name.pgn\n$pgn")
    }

    override fun gameOver(review: Review) {
        if (!setup.battle && !setup.practice) PieceColor.entries.firstOrNull { dg.isHelped(it) && !dg.isBot(it) }?.let { c ->
            val k = "games_" + firstKey(c); firstPrefs().edit().putInt(k, firstPrefs().getInt(k, 0) + 1).apply()
        }
        rated = emptyMap(); uncounted = null; foundLevel.clear(); LevelFinder.found = hearLevel
        if (dg.firstRun?.guided != true && !autoplay) {
            val played = Ratings.played(review.reason, dg.pliesPlayed)
            rated = Ratings.load(this).let { r -> r.count(gameId, setup, review.winner, dg.level, dg.tookBack, played).also { Ratings.save(this, r) } }
            if (rated.isEmpty()) uncounted = Ratings.whyNot(setup.counted(review.winner), dg.tookBack, played)
        }
        if (!autoplay) runCatching {
            // In the same kind of game as its number.
            val s = setup.counted(review.winner)
            val before = Ratings.load(this); val why = if (dg.firstRun?.guided == true) "first" else uncounted.orEmpty()
            // A player's own number before this game: what the other one counted as.
            fun level(c: PieceColor) = s[c == PieceColor.WHITE].let { p -> if (p.kind == PlayerKind.MAIA) dg.level else if (p.who.isEmpty()) 0 else rated[c]?.let { it.value - it.by } ?: before.of(p.who)?.get(s.kind)?.value ?: 0 }
            val book = PastBook.open(this)
            for ((who, p) in Past.of(gameId, System.currentTimeMillis(), s, review.winner, review.reason, dg.pliesPlayed, rated, why, ::level)) book.add(who, p)
        }.onFailure { Log.w("Dungeon", "the record", it) }
        tape?.end(review, dg); Took.write(applicationContext)
        main.postDelayed({ showReview(dg.ended ?: review); hearLevel() }, 1500)
        if (tape != null && !setup.battle) judge()
        if (tape != null && dg.firstRun?.guided != true && PieceColor.entries.any { LevelFit.tells(setup, it) }) LevelFinder.after(this, gameId)
    }

    /** The big mistakes for the end screen, by the rule of Look back and kept for it. The screen waits for it with what it says about them. */
    private fun judge() {
        val id = gameId; val dir = File(filesDir, "replays"); val known = dg.scores(); val people = PieceColor.entries.filter { !dg.isBot(it) }; val app = applicationContext; val rules = dg.rules
        val stop = { gameId != id || isDestroyed }
        // After the tape itself is written.
        Tape.writer.execute { kotlin.concurrent.thread(name = "judge", priority = Thread.MIN_PRIORITY + 1) { runCatching {
            val t = SystemClock.uptimeMillis(); val e = Engines.get(app); val r = runCatching { (Stockfish.open(app)).let { j -> try { Replay.judge(dir, id, e, rules, known, j, stop) } finally { j?.close() } } }.onFailure { Log.w("Dungeon", "judge", it) }.getOrNull() ?: return@runCatching
            if (e is Maia) Tape.writer.execute { Replay.keep(dir, id, r); FactBook.gather(app) }
            val l = people.flatMap { r.mistakes(it) }; Log.i("Dungeon", "judged by ${r.by}: ${r.last} moves, ${l.size} to remember, ${SystemClock.uptimeMillis() - t} ms")
            main.post { if (!stop() && dg.ended != null) { dg.judged(l); if (reviewPanel != null) showReview(dg.ended!!) } }
        }.onFailure { Log.w("Dungeon", "judge", it) } } }
    }

    // ------------------------------------------------------------------ screen

    private fun msg(m: Msg?) = m?.let { MsgText.of(this, it) } ?: ""

    /** Three Choices in the middle: a frog with each move (LEARN-WHY.md). */
    private fun showDoors(on: Boolean) {
        val d = dg.doors?.takeIf { on }; val a = dg.doorAnswer?.takeIf { on }; val which: Any? = d ?: a?.moves
        // The answer comes on the same three signs; other moves are another row.
        if (doors21 != null && (which == null || (d?.moves ?: a?.moves) !== doorsOf)) { (doors21?.parent as? android.view.ViewGroup)?.removeView(doors21); doors21 = null }
        if (which == null) return
        val v = doors21 ?: io.github.excusemi.dungeonchess.fx.table.FrogsRow(this, signsOnly = phone != null || duo != null).also { v -> doors21 = v; v.onPick = { dg.pickDoor(it) }; v.onSeen = { dg.closeAnswer() }; doorsOf = d?.moves ?: a?.moves
            // Two players: in the middle, turned to whose card it is. One: under the name of the boss, over your own cards on the table.
            if (duo != null) duoSign(a?.side ?: dg.sideToMove, v, duo!!.wide)
            else if (split21) { v.rotation = setup.seat((a?.side ?: dg.sideToMove) == PieceColor.WHITE).toFloat(); stage.addView(v, FrameLayout.LayoutParams(U21.ipx(620), -2, Gravity.CENTER)) }
            else onTable(v, FrameLayout.LayoutParams(U21.ipx(phone?.strip?.w ?: 704), -2).apply { leftMargin = U21.ipx(phone?.strip?.x ?: 8); topMargin = U21.ipx(phone?.strip?.y ?: 1052) }) } // clear of the claws on the table (owner photo 12-29)
        v.away = d?.away ?: a?.away
        if (d != null) v.set(d.moves.map { io.github.excusemi.dungeonchess.fx.ui21.MoveLine.of(it, secret = true) }, d.moves.map(::doorText), dg.doorNow(now()), dg.doorPicked)
        else if (a != null) { val bot = dg.isBot(a.side)
            v.set(a.moves.map { io.github.excusemi.dungeonchess.fx.ui21.MoveLine.of(it, secret = true) }, a.moves.map(::doorText), null, null)
            v.answer((if (a.good) say(if (bot) R.string.msg_bot_door_right else R.string.msg_door_right) else say(if (bot) R.string.msg_bot_door_wrong else R.string.msg_door_wrong)) + (a.why?.let { " " + msg(Msg("why_only", it)) } ?: ""), a.best) }
    }
    private var doorsOf: Any? = null

    /** The opening book in the middle: up to three answers, or the next move (OPENINGS.md). */
    private var book21: io.github.excusemi.dungeonchess.fx.table.BookRow? = null; private var bookOf: DungeonGame.Page? = null
    private var liftOf: DungeonGame.Lifted? = null; private var lift21: io.github.excusemi.dungeonchess.fx.table.BookRow? = null
    private fun bookRow(side: PieceColor, one: Boolean, n: Int = 1, find: Boolean = false, name: String = "") = phone?.let { t ->
        // One sign beside the gems; more of them, and the key to the book, take the whole strip.
        // A long name alone has the strip for itself: the gems step aside.
        val small = n == 1 && !find && io.github.excusemi.dungeonchess.fx.table.BookRow.oneLine(this, name, t.lights.w)
        val wide = if (small) t.lights.w else if (t.wide) t.strip.w else (t.strip.w - (if (find) 82 else 0) - (n - 1) * 4) / n
        io.github.excusemi.dungeonchess.fx.table.BookRow(this, wide, signs = true, column = t.wide).also { v -> onTable(v, FrameLayout.LayoutParams(-2, -2).apply { topMargin = U21.ipx(t.strip.y); leftMargin = U21.ipx(if (small) t.lights.x else t.strip.x) }) }
    } ?: duo?.let { d -> val small = n == 1 && !find && io.github.excusemi.dungeonchess.fx.table.BookRow.oneLine(this, name, d.said.w)
        io.github.excusemi.dungeonchess.fx.table.BookRow(this, if (small) d.said.w else (d.wide.w - (if (find) 82 else 0) - (n - 1) * 4) / n, signs = true).also { v -> duoSign(side, v, if (small) d.said else d.wide) }
    } ?: io.github.excusemi.dungeonchess.fx.table.BookRow(this, if (split21) io.github.excusemi.dungeonchess.fx.table.BookRow.NARROW else io.github.excusemi.dungeonchess.fx.table.BookRow.WIDE).also { v ->
        if (split21) { v.rotation = setup.seat(side == PieceColor.WHITE).toFloat(); stage.addView(v, FrameLayout.LayoutParams(U21.ipx(io.github.excusemi.dungeonchess.fx.table.BookRow.NARROW), -2, Gravity.CENTER)); if (one) v.translationY = U21.px(184) * (if (v.rotation == 0f) 1 else -1) }
        else table21!!.addView(v, FrameLayout.LayoutParams(U21.ipx(704), -2).apply { leftMargin = U21.ipx(8); topMargin = U21.ipx(if (herGems != null) 1052 else 952) }) }
    /** A piece in the hand: only the openings that go on with it, with their names. */
    private fun showLift(l: DungeonGame.Lifted?) {
        if (l === liftOf) return
        liftOf = l; (lift21?.parent as? android.view.ViewGroup)?.removeView(lift21); lift21 = null
        if (l == null) return
        // One of its kinds is told with the opening it belongs to.
        val word = { n: String -> if (n[0] == ':') n.drop(1) else Openings.word(this, n) }; val was = dg.opening?.family
        // A move of the small book keeps the name it had there.
        val known = dg.pageNow()?.takeIf { it.question }?.answers.orEmpty().associate { (m, a) -> m.uci to a.text }
        // Short, as our own book has them: "French", "Scotch".
        val brief = { n: String -> word(n).removeSuffix(" Defence").removeSuffix(" Game") }
        val title = { m: io.github.excusemi.evo.chesscore.ChessMove, s: OpeningsNext.Step -> val name = s.name ?: s.then.firstOrNull()
            known[m.uci]?.let { str("book_name_$it") } ?: if (s.name == null && was != null) fullOpening()!! else if (name == null) getString(R.string.book_title) else (if (name[0] == ':' && was != null) word(was) + ": " else "") + word(name) }
        val steps = if (phone == null && duo == null) l.steps else if (broad) l.steps.take(3) else l.steps.take(io.github.excusemi.dungeonchess.fx.table.BookRow.full(this, l.steps.map { (m, s) -> title(m, s) }, phone?.strip?.w ?: duo!!.wide.w))
        lift21 = bookRow(l.side, steps.size == 1, steps.size, name = steps[0].let { (m, s) -> title(m, s) }).also { v -> v.set(steps.map { (m, s) -> val name = s.name ?: was ?: s.then.firstOrNull(); val title = title(m, s)
            val then = s.then.filter { it != name }.map(brief).filter { it !in title }
            io.github.excusemi.dungeonchess.fx.table.BookRow.Line(io.github.excusemi.dungeonchess.fx.ui21.MoveLine.of(m, secret = true), doorText(m), title, known[m.uci]?.let { str("book_why_$it") }.orEmpty(), (then.size downTo 1).map { n -> getString(R.string.book_then_names, then.take(n).joinToString(", ")) }) }, null, null, "", high = io.github.excusemi.dungeonchess.fx.table.BookRow.HIGH) }
    }
    /** "Sicilian Defence: McDonnell Attack": what stands on the board, with its kind. */
    private fun fullOpening(): String? = dg.opening?.let { o -> val kind = o.name.substringAfter(':', "").substringBefore(',').trim(); Openings.word(this, o.family) + if (kind.isEmpty()) "" else ": $kind" }
    private fun showBook(on: Boolean) {
        val lift = if (on) dg.bookLift else null; showLift(lift)
        val p = if (on && lift == null) dg.pageNow() else null
        if (book21 != null && p !== bookOf) { (book21?.parent as? android.view.ViewGroup)?.removeView(book21); book21 = null }
        if (p == null) return
        // The one that was chosen keeps its name, whatever the position is called so far.
        val wanted = dg.bookWant?.takeIf { w -> p.answers.singleOrNull()?.second?.ids?.contains(w) == true }?.let { w -> BookEntry.nameOf(w, { Openings.word(this, it) }, { str("book_name_$it") }) }
        val family = wanted ?: dg.openingOf(p.side)?.let { o -> if (dg.opening?.family == o) fullOpening() else Openings.word(this, o) } ?: p.answers.singleOrNull()?.second?.ids?.singleOrNull()?.let { str("book_name_$it") } ?: getString(R.string.book_title)
        val v = book21 ?: bookRow(p.side, !p.question, p.answers.size, p.ply == 0, p.answers.firstOrNull()?.second?.text?.let { str("book_name_$it") } ?: family).also { v -> book21 = v; bookOf = p; v.onPick = { i -> dg.pickPage(i); if (phone != null || duo != null) closeTip(); if ((phone != null || duo != null) && i != null) p.answers.getOrNull(i)?.second?.text?.let { a -> tip("book", v, str("book_why_$a")) } }; v.onFind = { findOpening(p.side) } }
        v.set(p.answers.map { (m, a) -> io.github.excusemi.dungeonchess.fx.table.BookRow.Line(io.github.excusemi.dungeonchess.fx.ui21.MoveLine.of(m, secret = true), doorText(m), a.text?.let { str("book_name_$it") } ?: family, a.text?.let { str("book_why_$it") } ?: getString(R.string.book_next)) },
            dg.pageTurn(now()), dg.pagePicked, getString(R.string.book_own), if (p.ply == 0) getString(R.string.book_find) else null)
    }
    /** The whole book, from the first move: what is chosen there is played now. */
    private fun findOpening(side: PieceColor) {
        savedPly = -1; saveProgress(); BookPage.forget()
        startActivity(android.content.Intent(this, SetupActivity::class.java).putExtra("in_game", true).putExtra("page", "book").putExtra("book_side", side.name).putExtra("book_who", setup[side == PieceColor.WHITE].who))
    }
    private fun bookSet() = getSharedPreferences("settings", MODE_PRIVATE)
    private fun bookShown() = if (dg.setup.twoHumans) Book.sides(bookSet(), dg.setup.mode) else if (Book.shown(bookSet(), dg.setup.mode)) PieceColor.entries.toSet() else emptySet()
    /** Which game the first question of the book was answered in: only that one counts. */
    private var bookGame = ""
    private fun booked(byBook: Boolean) { if (bookGame == gameId) return; bookGame = gameId; bookSet().let { it.edit().putInt("book_own", if (byBook) 0 else it.getInt("book_own", 0) + 1).apply() } }
    /** The first game of Card Chess asks whether to show openings, and so does every next one until it is chosen (owner, 12-29). Later, after three games in a row an own way: once whether the book may stay. */
    private fun askBook() {
        val sp = bookSet()
        if (!Book.chosen(sp, Mode.ALLIES, setup.twoHumans) && setup.mode == Mode.ALLIES && dg.ended == null && dg.pliesPlayed == 0 && !sheets.open) {
            fun set(on: Boolean) { sp.edit().putBoolean("book", on).apply(); dg.bookOn = on; refresh() }
            dg.paused = true
            sheets.dialog(stage, getString(R.string.book_want_title), getString(R.string.book_want_line), listOf(
                // Thinking for yourself comes first: shown moves can feel like cheating (owner, 12-29).
                Sheets.Choice(getString(R.string.book_want_no), "book_no", io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD) { set(false) },
                Sheets.Choice(getString(R.string.book_want_yes), "book_yes") { set(true) }), onClose = { dg.paused = false; refresh() })
            return
        }
        if (!dg.bookOn || setup.mode != Mode.ALLIES || sp.getBoolean("book_asked", false) || sp.getInt("book_own", 0) < 3 || dg.ended != null || dg.pliesPlayed > 0 || sheets.open) return
        sp.edit().putBoolean("book_asked", true).apply(); dg.paused = true
        sheets.dialog(stage, getString(R.string.book_title), getString(R.string.book_ask), listOf(
            Sheets.Choice(getString(R.string.book_keep), "book_keep", io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD) {},
            Sheets.Choice(getString(R.string.book_stop), "book_stop") { Book.choose(sp, setup.mode, setup.twoHumans, 0); dg.bookOn = false }), onClose = { dg.paused = false; refresh() })
    }
    private fun doorText(m: io.github.excusemi.evo.chesscore.ChessMove) = str("piece_" + m.piece.lowercaseChar()).let { piece -> if (m.castle) getString(R.string.door_castle) else getString(if (m.captured != null) R.string.door_takes else R.string.door_to, piece, Squares.show(m.to)) }

    /** A note or the three frogs need the middle: the pile steps aside. */
    private val pileAway get() = troubleView != null || doors21 != null || bookOf?.question == true && book21 != null || lift21 != null && liftOf!!.steps.size > 1 || lying21.values.any { it.leaping }
    /** A card that lasts, of which only the small one is left. */
    private fun taskSmall(t: DungeonGame.Task) = (t.card == CardType.MARCHING_ORDERS || t.card == CardType.PAYDAY || t.card == CardType.SHIELD || t.msg.key == "task_ambush") && (if (duo != null) t.side.name else "") + t.card.id + t.msg.key.removeSuffix("_one") == taskKey && now() - taskAt >= TASK_MS
    private fun View.show(on: Boolean, off: Int = View.INVISIBLE) { val v = if (on) View.VISIBLE else off; if (visibility != v) visibility = v }

    /**
     * v2.1: one thing on the tray at a time (reviews-ui-app 1 to 4, 9). A roll closes the question look and hides the
     * status card; a question shows only the big "?" with the purple edge; a lifted piece's card hides slot and die.
     */
    /** Resign and draw of one player ([side]; null: the only one here), and the word beside them. */
    /** Where resign and draw are, in one place: the first key, its size, from key to key, and the clock that makes room. The word is at their left. */
    private enum class HoldSpot(val x: Int, val y: Int, val size: Int, val step: Int, val clockX: Int) {
        /** On the wall under "?" and the gear. */
        WALL(512, 124, 84, 104, 14),
        /** On the opponent's edge of the table: over the hands of most. */
        TABLE(532, 862, 84, 92, 556),
        /** Two players: in each half above "?" and the gear. */
        TWO(556, 112, 72, 80, 444);
        companion object { val ONE = WALL }
    }
    private class Holds(val side: PieceColor?, val resign: HoldKey, val draw: HoldKey, val word: TextView)
    private val holds = ArrayList<Holds>()
    /** A draw was refused: not again before this many moves were made. */
    private var drawAgain = 0; private var refusedUntil = 0L
    /** Resign and draw: held, never tapped ([HoldKey]). See [HoldSpot]. */
    private fun tableKeys(host: FrameLayout, side: PieceColor?, spot: HoldSpot) {
        if (setup.battle) return
        val x = spot.x; val y = spot.y; val size = spot.size
        val word = io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U21.px(28), U21.BONE, true).apply { gravity = Gravity.CENTER; background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(); maxLines = 1; contentDescription = "hold_word"; visibility = View.GONE; setPadding(U21.ipx(26), 0, U21.ipx(26), U21.ipx(4)) }
        fun key(icon: String, tag: String, label: Int, hint: Int, at: Int, go: () -> Unit) = HoldKey(this, icon, { on ->
            word.show(on != null, View.GONE); if (side == null && spot == HoldSpot.TABLE) maiaLabel?.show(on == null)
            // One message at a time: what the opponent says waits for the word.
            if (spot == HoldSpot.WALL) plaques.values.forEach { it.show(on == null) }
            if (on != null) { word.text = getString(if (on) label else hint); word.bringToFront() }
            // A long hint reaches the clock on the other side.
            if (spot == HoldSpot.WALL) for (v in sideClocks.values) { v.alpha = 1f; if (on != null) word.post { if (word.isShown && word.left < v.right && word.right > v.left && word.top < v.bottom && word.bottom > v.top) v.alpha = 0f } }
        }, go).also { it.contentDescription = tag; it.visibility = View.INVISIBLE; host.addView(it, FrameLayout.LayoutParams(U21.ipx(size), U21.ipx(size)).apply { leftMargin = U21.ipx(at); topMargin = U21.ipx(y) }) }
        val draw = key("half", "hold_draw", R.string.menu_draw, R.string.hold_draw, x) { if (side == null) askDraw(humanSide()) else { drawAgain = dg.game.moves.size + 8; sendOffer("draw", side); refresh() } }
        val resign = key("flag", "hold_resign", R.string.menu_resign, R.string.hold_resign, x + spot.step) { dg.resign(side ?: humanSide()) }
        host.addView(word, FrameLayout.LayoutParams(-2, U21.ipx(68), Gravity.END or Gravity.TOP).apply { topMargin = U21.ipx(y + (size - 68) / 2); rightMargin = U21.ipx(720 - x + 8) })
        holds += Holds(side, resign, draw, word); drawAgain = 0; refusedUntil = 0
    }
    /** The opponent plays on when he stands clearly better; then the question waits a few moves. */
    private fun askDraw(c: PieceColor) {
        val his = c.opposite; val e = dg.evalWhite?.let { if (his == PieceColor.WHITE) it else 1 - it }
        if (e == null || Score.pawns(e) < 1.0) dg.agreeDraw()
        else { drawAgain = dg.game.moves.size + 8; refusedUntil = now() + 5000; fx.onEvent(GameEvent("offer_declined", his)); refresh() }
    }
    /** "Make it even" lies where the gems would be: a plain game has none. */
    private val evenKeys = HashMap<View, View>()
    private fun evenKeys(on: Boolean) {
        val rows = if (setup.canEven) listOf(null to manaRow21, PieceColor.WHITE to manaWhite21, PieceColor.BLACK to manaBlack21) else emptyList(); val here = rows.mapNotNull { it.second }
        evenKeys.keys.filter { it !in here }.forEach { k -> evenKeys.remove(k)?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) } }
        for ((side, v) in rows) { if (v == null) continue; val host = v.parent as? FrameLayout ?: continue; val l = v.layoutParams as? FrameLayout.LayoutParams ?: continue
            val k = evenKeys.getOrPut(v) { io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.even_key), labelSize = 34f).apply { contentDescription = "make_even"; visibility = View.INVISIBLE; setOnClickListener { showEven(side ?: humanSide()) }
                host.addView(this, host.indexOfChild(v) + 1, FrameLayout.LayoutParams(l).apply { if (duo != null && setup.clock) width = U21.ipx(390 - DuoTable.GEMS) }) } }
            // On a phone what is told lies there.
            k.show(on && (side == null || side == dg.sideToMove) && !gemsAside) }
    }
    /** How strong both are, from what is known of them or else from this game: what the slider advises. */
    private fun evenAdvice(): Edge? {
        val known = Known.load(this); val moves = dg.game.moves; val from = dg.pliesPlayed - moves.size
        fun level(white: Boolean): Int? { val p = setup[white]; if (p.kind == PlayerKind.MAIA) return p.elo
            return known.chess(p.who, setup.kind) ?: LevelFit.now(LevelFit.own(moves, { it.color }, if (white) PieceColor.WHITE else PieceColor.BLACK, from = from) { true }.mapNotNull { m -> runCatching { LevelFinder.known(io.github.excusemi.evo.chesscore.ChessPosition.fromFen(m.fenBefore), m.move) }.getOrNull() }) }
        return setup.evenAdvice(rules(), level(true), level(false))
    }
    /** The page: who gets help and how much. One key, and the game goes on from the same moment. */
    private fun showEven(c: PieceColor) {
        val U = U21; dg.paused = true
        val dim = FrameLayout(this).apply { setBackgroundColor(0xF20A0710.toInt()); isClickable = true; contentDescription = "even" }
        val root: View = if (seatOf(c) != 0) RotateLayout(this, seatOf(c)).apply { addView(dim, FrameLayout.LayoutParams(-1, -1)) } else dim
        fun close() { dg.paused = false; sheets.close(root); refresh() }
        fun at(v: View, x: Int, y: Int, w: Int, h: Int) = dim.addView(v, FrameLayout.LayoutParams(U.ipx(w), if (h < 0) h else U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
        val advice = evenAdvice(); val one = !setup.twoHumans
        // Alone: not all at the top of the high screen. Two players: in the half of who asked.
        val y0 = if (halfPage) 130 else 160 + ((phone?.high ?: 1920) - 700) / 4
        val go = io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD, getString(R.string.even_go), labelSize = 60f).apply { contentDescription = "even_go" }
        fun can(e: Edge) { go.isEnabled = e.step != Helping.NONE; go.alpha = if (go.isEnabled) 1f else 0.35f }
        fun name(n: Int) = setup.nameOf(this, setup.white.slot == n)
        val row = HelpRow(this, rules(), setup.hourglass, if (one) null else listOf(name(1), name(2)), advice ?: Edge(if (one) humanSlot() else 2, Helping.NONE), advice, getString(R.string.slider_none)) { can(it) }; can(row.now)
        go.setOnClickListener { if (go.isEnabled) { dg.paused = false; sheets.close(root); makeEven(row.now, advice) } }
        at(io.github.excusemi.dungeonchess.fx.ui21.Engraved(this, getString(R.string.even_key).uppercase(), 60f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), 120, BackKey.Y, 580, 104)
        at(row, 20, y0, 680, row.high)
        at(io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U.px(30), U.BONE, true).apply { text = getString(if (setup.twoHumans) R.string.even_line_two else R.string.even_line); gravity = Gravity.CENTER; contentDescription = "even_line" }, 40, y0 + 12 + row.high, 640, 88)
        at(go, 20, y0 + 114 + row.high, 680, 130)
        BackKey.add(dim) { sheets.back() }
        if (broad) cover(root) else stage.addView(root, FrameLayout.LayoutParams(-1, if (split21) U.ipx(700) else -1, if (c == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP))
        sheets.opened(root) { close() }
        onLayout(dim) { qaLog("even", dim) }
    }
    private fun humanSlot() = setup[setup.white.kind == PlayerKind.HUMAN].slot
    /** The same game, the same position, clock and moves; from now on with help. */
    private fun makeEven(e: Edge, advice: Edge?) {
        val s = setup.madeEven(rules(), e, advice, dg.pliesPlayed); val fen = dg.saveFen; val state = setup.evenState(dg.saveState(), s); val id = gameId
        savedPly = -1; saveProgress(); tape?.leave(); tape = null
        // Leaving right now must not lose it.
        Saved.put(this, s, org.json.JSONObject().put("setup", s.toJson()).put("id", id).put("fen", fen).put("moves", dg.pliesPlayed).put("state", state))
        if (setup.twoHumans) NewGame.load(this).let { n -> if (n.two) Pairs.load(this).let { p -> p.put(n, e, n.advice(Known.load(this), rules())); Pairs.save(this, p) } }
        // After its tape is written.
        Tape.writer.execute { main.post { if (!isDestroyed && gameId == id) { intent.putExtra("resume_fen", fen).putExtra("resume_state", state.toString()).putExtra("resume_id", id); newGame(s) } } }
    }
    private fun calm21() {
        val tr = tray21 ?: return
        if (!::dg.isInitialized) return
        val rolling = tr.rolling || dg.rolling != null
        for (h in holds) {
            val on = dg.ended == null && dg.game.phase == OtbPhase.PLAYING && dg.pliesPlayed > 0 && !rolling && dg.question == null && !dg.guardPrompt && dg.firstRun?.guided != true && offer == null && !(split21 && duo == null && tip != null) && (h.side == null || h.side == dg.sideToMove)
            h.resign.show(on); h.draw.show(on && dg.game.moves.size >= drawAgain)
        }
        evenKeys(dg.ended == null && dg.game.phase == OtbPhase.PLAYING && dg.pliesPlayed > 0 && dg.question == null && !dg.guardPrompt && !dg.expecting && offer == null && !dg.isBot(dg.sideToMove))
        val q = dg.question != null && dg.ended == null && !rolling
        val single = slotView21 != null
        // Before the game only the setup shows; mana, chips, bar and clock come with the first move.
        val placing = dg.game.phase == OtbPhase.SETUP && dg.ended == null && !boardless && duo == null
        if (dg.ended == null) for (v in listOf(manaRow21, chips21, evalSlot21, evalSlot2, manaWhite21, manaBlack21)) v?.show(!placing)
        if (split21 && tray21 != null) { activeBox.show(!placing); midSlot21?.show(!placing) }
        if (dg.ended == null || split21) sideClocks.values.forEach { it.show(!placing && (split21 || dg.game.phase != OtbPhase.SETUP)) }
        if (dg.ended == null) talkSlot?.show(!(boardless && dg.game.phase == OtbPhase.SETUP))
        setupBox?.let { b ->
            b.show(placing, View.GONE)
            dg.guide?.let { g -> (b.getChildAt(0) as SetPiecesView).show(g.step) }
        }
        midPieces?.let { m ->
            m.show(placing, View.GONE)
            val k = dg.guide?.step?.kind
            if (placing && k != m.tag) { m.tag = k; for (i in 0..1) (m.getChildAt(i) as android.widget.ImageView).setImageDrawable(k?.let { PieceArt.drawable(this, if (i == 0) it.uppercaseChar() else it) }) }
            if (placing) midSlot21?.show(false)
        }
        if (rolling || q) liftCard.show(false, View.GONE)
        val lifted = single && liftCard.visibility == View.VISIBLE
        dg.question?.let { x -> qEdge?.far = split21 && setup.seat(x.side == PieceColor.WHITE) != 0 }; qEdge?.show(q, View.GONE)
        question21?.show(q, View.GONE)
        if (single) {
            val answered = dg.doorAnswer != null && !(placing || q || rolling || lifted || troubleView != null || offer != null)
            val carry = dg.carry.takeIf { !(answered || placing || q || rolling || lifted || troubleView != null || offer != null || dg.trying || elsewhere()) }
            plate21?.let { v -> carry?.let { (m, b) -> v.set(io.github.excusemi.dungeonchess.fx.ui21.MovePlate.rows(m, b, dg.checked(m)), msg(dg.status)) }; v.show(carry != null && (phone == null || carry.first.let { m -> m.promotion != null || m.from == m.to || m.card != null }), View.GONE) }
            // While he thinks his face says so.
            val says = carry == null && (dg.status.key != "bot_thinking" || elsewhere()) && !answered && !placing && !dg.trying && !(q || rolling || lifted || troubleView != null) && status.text.isNotBlank()
            tr.caption?.show(says)
            val todo = if (placing || q || rolling || lifted || says || troubleView != null || offer != null || legendCard?.parent != null) null else if (answered || carry != null) null else dg.task()
            showDoors(answered || todo?.card == CardType.THREE_DOORS)
            showBook(!(placing || q || rolling || lifted || says || answered || carry != null || troubleView != null || offer != null || legendCard?.parent != null || liftCardBlack?.isShown == true) && (todo == null || taskSmall(todo)))
            // A label of a card on the table lies over it for a moment.
            val name = todo.takeIf { tip?.tag?.toString()?.startsWith("lying") != true && (it?.card != CardType.THREE_DOORS || doors21 == null) }
            // A card that lasts several turns says once what it wants, then only the small one stays; touch that for the text.
            val lasts = todo?.takeIf { it.card == CardType.MARCHING_ORDERS || it.card == CardType.PAYDAY || it.card == CardType.SHIELD || it.msg.key == "task_ambush" }
            if (lasts != null) { val k = lasts.card.id + lasts.msg.key.removeSuffix("_one"); if (k != taskKey) { taskKey = k; taskAt = now(); window.decorView.postDelayed({ if (tray21 != null) calm21() }, TASK_MS + 50) } }
            else if (dg.lying(humanSide()).isEmpty()) taskKey = ""
            val small = lasts != null && now() - taskAt >= TASK_MS
            if (small && name != null) tuckTask() else task21?.let { v -> tucking = false; v.animate().cancel(); v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f; v.translationX = 0f; v.translationY = 0f; v.show(name != null, View.GONE); todo?.let { if (it.card == CardType.BIGGER_POUCH) faces.pouch = dg.hands.getValue(it.side).manaMax - 1; val strong = dg.laid(it.side, it.card); v.set(it.card.ordinal * 4 + strong, { faces.front(it.card.ordinal, strong) }, CardText.name(this, it.card, strong), msg(it.msg)) } }
            midSlot21?.let { m -> m.show(!(q || rolling || lifted || says || placing)); deck21?.alpha = if (m.visibility == View.VISIBLE) 1f else 0f }
            slotView21?.show(!(q || lifted || says || placing))
            if (says || lifted || q || rolling || placing || legendCard?.parent != null || todo != null && !small) missions.show(false, View.GONE)
        } else if (tray21 != null) { showDoors(!rolling && !q && !placing && offer == null && (dg.doorAnswer != null || dg.task()?.card == CardType.THREE_DOORS))
            showBook(!rolling && !q && !placing && offer == null && troubleView == null && dg.doorAnswer == null) }
        if (split21) dg.task()?.takeIf { duo != null && (it.card == CardType.MARCHING_ORDERS || it.card == CardType.PAYDAY || it.card == CardType.SHIELD || it.msg.key == "task_ambush") }.let { t -> val k = t?.let { it.side.name + it.card.id + it.msg.key.removeSuffix("_one") } ?: ""; if (t != null && k != taskKey) { taskKey = k; taskAt = now(); main.postDelayed({ refresh() }, TASK_MS + 50) } }
        if (duo != null) deck21?.alpha = 1f else if (split21) deck21?.alpha = if (pileAway || q || rolling) 0f else 1f
        refreshHints(tr, !(placing || rolling || q || lifted || troubleView != null || offer != null) && dg.ended == null && dg.fight == null && !dg.expecting)
        // No banner over the question "?" or the roll (one message at a time).
        banner21?.show(!(q || rolling || dg.guardPrompt || offer != null))
        duoLook()
        if ((q || rolling) && legendCard != null) { (legendCard?.parent as? android.view.ViewGroup)?.removeView(legendCard); legendCard = null }
    }
    /**
     * Nothing lies over what is asked or told in the middle: cards on the table and light chips in the way step aside until it is gone
     * (owner, 27 December: the fox and the tortoise lay on the texts of the doors). Debug builds say what is covered all the same.
     */
    private fun uncover() {
        val root = table21 ?: return
        fun rect(v: View, w: Int = v.width, h: Int = v.height): android.graphics.Rect? = if (!v.isShown || w == 0 || h == 0 || !v.isAttachedToWindow) null else {
            // The visible words of a text, not its box.
            val r = (v as? TextView)?.layout?.takeIf { v.text.isNotBlank() }?.let { l -> val y = v.totalPaddingTop + (if (v.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.CENTER_VERTICAL) (v.height - v.totalPaddingTop - v.totalPaddingBottom - l.height).coerceAtLeast(0) / 2 else 0)
                android.graphics.Rect((0 until l.lineCount).minOf { l.getLineLeft(it) }.toInt() + v.totalPaddingLeft, y, (0 until l.lineCount).maxOf { l.getLineRight(it) }.toInt() + v.totalPaddingLeft, y + l.height) } ?: android.graphics.Rect(0, 0, w, h)
            val a = Look.toWindow(v, r.left.toFloat(), r.top.toFloat()); val b = Look.toWindow(v, r.right.toFloat(), r.bottom.toFloat())
            android.graphics.Rect(minOf(a.x, b.x).toInt(), minOf(a.y, b.y).toInt(), maxOf(a.x, b.x).toInt(), maxOf(a.y, b.y).toInt())
        }
        val told = (listOfNotNull(doors21, book21, lift21.takeIf { phone != null }, plate21, *(task21?.takeIf { it.isShown }?.parts().orEmpty().toTypedArray()), status, liftCard, liftCardBlack, hintRow, troubleView, missions, setupBox) + keyBoxes.values.filter { it.childCount > 0 }).filter { it.isShown && it.alpha > 0f }.mapNotNull { v -> rect(v)?.let { v to it } }
        fun hit(o: android.graphics.Rect) = told.firstOrNull { android.graphics.Rect.intersects(it.second, o) }?.first
        if (phone != null) makeRoom(told + listOfNotNull(legendCard?.takeIf { it.parent != null }).mapNotNull { v -> rect(v)?.let { v to it } })
        // What came by itself makes room for what is told now.
        legendCard?.takeIf { it.parent != null }?.let { v -> rect(v)?.let { o -> if (hit(o) != null || dg.guardPrompt || doors21 != null) v.post { (v.parent as? android.view.ViewGroup)?.removeView(v) } } }
        tip?.takeIf { it.tag?.toString()?.startsWith("bar") == true }?.let { v -> val inner = (v as? RotateLayout)?.let { (it.getChildAt(0) as? FrameLayout)?.getChildAt(0) } ?: v; rect(inner)?.let { o -> if (hit(o) != null || doors21 != null) v.post { if (tip === v) closeTip() } } }
        for (v in lying21.values) { v.visibility = View.VISIBLE; rect(v, v.wide)?.let { if (hit(it) != null) v.visibility = View.INVISIBLE } }
        for (i in 0 until activeBox.childCount) activeBox.getChildAt(i).let { v -> v.visibility = View.VISIBLE; rect(v)?.let { if (hit(it) != null) v.visibility = View.INVISIBLE } }
        if (BuildConfig.DEBUG) {
            val over = listOfNotNull(deck21?.takeIf { it.alpha > 0f }, manaRow21, maiaLabel, herGems).plus(fires.values).mapNotNull { v -> rect(v)?.let(::hit)?.let { "${it.contentDescription ?: it.javaClass.simpleName} by ${v.contentDescription ?: v.javaClass.simpleName}" } }.joinToString("; ")
            if (over != covered) { covered = over; if (over.isNotEmpty()) Log.e("DungeonQA", "covered $over") }
        }
    }
    private var covered = ""
    /** The cards of this turn that showed something, small on the table: the lights are of one of them, a tap brings back another. */
    private var hintRow: LinearLayout? = null
    private var hintKey: Any? = null
    private val faces by lazy { io.github.excusemi.dungeonchess.fx.hand.CardFaces(this) }
    private fun refreshHints(tr: io.github.excusemi.dungeonchess.fx.ui21.Tray, may: Boolean) {
        val l = dg.hintsNow(); val on = may && (l.size > 1 || l.size == 1 && dg.hintNow == null)
        val row = hintRow ?: if (!on) return else LinearLayout(this).apply { contentDescription = "hint_row"; gravity = Gravity.CENTER; hintRow = this
            tr.floor.addView(this, FrameLayout.LayoutParams(-2, -2, if (slotView21 != null) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.CENTER).apply { if (slotView21 != null) bottomMargin = U21.ipx(34); phone?.let { gravity = Gravity.TOP or Gravity.START; bottomMargin = 0; leftMargin = U21.ipx(it.lights.x - it.tray.x); topMargin = U21.ipx(it.lights.y - it.tray.y) } }); hintKey = null }
        row.show(on, View.GONE)
        phone?.let { besideHints(it, if (on) l.size * HINT_W else 0) }
        if (!on) return
        if (duo != null) duoSign(l[0].side, row, duo!!.said, true)
        val key = l to dg.hintNow
        if (key == hintKey) return
        hintKey = key; row.removeAllViews(); row.rotation = if (split21 && duo == null) setup.seat(l[0].side == PieceColor.WHITE).toFloat() else 0f
        for (h in l) row.addView(android.widget.ImageView(this).apply {
            setImageBitmap(faces.front(h.card.ordinal, dg.laid(h.side, h.card))); contentDescription = "hint_" + h.card.id; alpha = if (h === dg.hintNow) 1f else 0.6f
            setBackground(android.graphics.drawable.GradientDrawable().apply { cornerRadius = U21.px(12); setStroke(U21.ipx(4), if (h === dg.hintNow) 0xFFE8B54A.toInt() else 0) }); setPadding(U21.ipx(3), U21.ipx(3), U21.ipx(3), U21.ipx(3))
            setOnClickListener { dg.showHint(h); refresh() }
        }, LinearLayout.LayoutParams(U21.ipx(if (phone != null || duo != null) 57 else 94), U21.ipx(if (phone != null || duo != null) 84 else 136)).apply { marginStart = U21.ipx(5); marginEnd = U21.ipx(5) })
    }
    /** On a phone the small cards lie on the plate with the words, left of them; without a plate they have the place of the lights. */
    private fun besideHints(t: PhoneTable, wide: Int) {
        val said = status.isShown && status.text.isNotBlank(); val on = task21?.isShown == true || said || doors21 != null
        task21?.beside(wide); val left = U21.ipx(22 + wide); if (status.paddingLeft != left) { status.setPadding(left, status.paddingTop, status.paddingRight, status.paddingBottom); fitStrip(status, t.strip.w - 44 - wide) }
        (hintRow?.layoutParams as? FrameLayout.LayoutParams)?.let { l -> val b = if (on) t.strip else t.lights; val x = U21.ipx(b.x - t.tray.x + if (on) 10 else 0); val y = U21.ipx(b.y - t.tray.y + if (on) (if (t.wide) 24 else 4) else 0)
            if (l.leftMargin != x || l.topMargin != y) { l.leftMargin = x; l.topMargin = y; hintRow?.requestLayout() } }
        // The signs of Three Choices hang under the small cards.
        doors21?.let { v -> (v.layoutParams as? FrameLayout.LayoutParams)?.let { l -> val y = U21.ipx(t.strip.y + if (wide > 0) 90 else 0); if (l.topMargin != y) { l.topMargin = y; v.requestLayout() } } }
    }
    private val U21 get() = io.github.excusemi.dungeonchess.fx.ui21.U

    private fun refresh() {
        if (opponent?.pair == true) { dg.turn?.let { (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.turn(it) }; placeName() }
        if (!::dg.isInitialized) return
        val now = now()
        status.setIfChanged(if (connected == false || dg.boardAway(SystemClock.uptimeMillis())) getString(if (phone == null) R.string.msg_board_lost else if (AidlBoard.air(this)) (if (looksForBoard) R.string.board_looking else R.string.msg_no_board) else R.string.msg_board_lost) else offerText() ?: Dots.plain(msg(dg.status)))
        refreshTrouble()
        skipKey?.let { v -> val on = dg.firstRun?.guided == true && dg.ended == null; if ((v.visibility == View.VISIBLE) != on) v.visibility = if (on) View.VISIBLE else View.GONE; maiaLabel?.show(!on && (HoldSpot.ONE != HoldSpot.TABLE || holds.none { it.word.visibility == View.VISIBLE })) }
        activeBox.visibility = if (dg.firstHidesMission && dg.ended == null) View.GONE else View.VISIBLE
        if (tray21 == null) qEdge?.let { v -> val on = dg.question != null && dg.ended == null; if ((v.visibility == View.VISIBLE) != on) v.visibility = if (on) View.VISIBLE else View.GONE }
        lights21(); whoSits()
        for ((side, b) in plaques) {
            // Each player's own plaque: the question, the throw, the warning, then what a card said; else the Dungeon Master.
            if (duo != null && dg.ended == null && dg.game.phase == OtbPhase.SETUP) { b.setKeyWord(null); b.setOverride(null); continue }
            val q = dg.question?.takeIf { dg.ended == null && it.side == side }
            val placing = dg.ended == null && dg.game.phase == OtbPhase.SETUP && setupBox == null
            b.setKeyWord(if (placing) dg.guide?.step?.let { if (it.left == 0) "" else getString(R.string.setup_left, it.left).uppercase() } else if (q == null) null else getString(R.string.q_key_danger), io.github.excusemi.dungeonchess.fx.ui21.Bubble.INKRED)
            val note = msg(dg.noteFor(side, now)).ifEmpty { null }
            b.setOverride(when {
                pauseLine21 != null -> pauseLine21
                dg.ended == null && dg.game.phase == OtbPhase.SETUP -> if (setupBox != null) getString(R.string.setup_dm) else str("msg_" + (dg.guide?.step?.key ?: "setup"))
                offer != null -> offerText()
                setupBox == null && dg.ended == null && dg.game.setupDifferences.isNotEmpty() -> msg(dg.status)
                q != null -> msg(dg.status)
                dg.ended != null -> null
                plaques.size > 1 && dg.guardPrompt && dg.sideToMove != side -> msg(dg.status)
                now < refusedUntil -> say(R.string.msg_draw_refused_bot)
                else -> bossSays() ?: note ?: if (split21) dg.task()?.takeIf { it.side == side && !(duo != null && taskSmall(it)) }?.let { msg(it.msg) } else null
            })
        }
        if (dg.ended != null) endGuides.forEach { it() }
        detail.setIfChanged(Dots.plain(msg(dg.detail)))
        val focus = dg.lesson
        if (focus != null) {
            boardView.placement = BoardFen.expand(BoardFen.boardOnly(focus.fenBefore))!!
            boardView.marks = listOf(Mark(focus.better.from, focus.better.to, Colors.HINT_TO))
        } else {
            val g = dg.game
            boardView.placement = if (g.phase == OtbPhase.SETUP) (g.boardPlacement?.let { BoardFen.expand(it) } ?: CharArray(64) { ' ' }) else g.position.board
            boardView.marks = dg.marks + dg.screenThreats() + dg.blockedMarks() +
                (g.liftedPiece?.let { l -> dg.shades().let { sh -> l.targetSquares.map { Mark(null, it, sh[it] ?: Status.LEGAL.color) } } + Mark(null, l.sourceSquare, Status.LIFTED.color) } ?: emptyList())
            boardView.check = if (g.position.inCheck) g.position.kingSquare(g.sideToMove) else null
            boardView.lastMove = g.lastMove?.let { it.takeUnless { m -> m.missed }?.let { m -> m.move.from to m.move.to } }
        }
        if (phone != null || duo != null) showLive()
        boardView.invalidate()
        for (c in PieceColor.entries) (when { split21 -> if (c == PieceColor.WHITE) manaWhite21 else manaBlack21; c == humanSide() -> manaRow21; else -> null })?.coming = dg.coming(c)
        herGems?.coming = dg.coming(humanSide().opposite)
        herGems?.let { g -> g.mana = dg.hands.getValue(humanSide().opposite).mana; g.show(dg.game.phase == OtbPhase.PLAYING && dg.firstRun?.guided != true) }
        val rows = Taken.shown(this) && dg.game.phase == OtbPhase.PLAYING && dg.ended == null
        for ((c, v) in taken21) { v.set(dg.taken(c)); v.show(rows && !v.empty) }
        fx.showEval(if (dg.evalVisible(now)) dg.evalWhite ?: 0.5f else null)
        clocks.visibility = if (setup.clock && dg.game.phase != OtbPhase.SETUP) View.VISIBLE else View.GONE
        for ((c, v) in sideClocks) v.set(clock(dg.clockMs.getValue(c)), dg.ended == null && dg.game.phase == OtbPhase.PLAYING && c == dg.sideToMove, dg.clockMs.getValue(c) <= LAST_MS)
        if (setup.clock) clocks.setIfChanged("♔ ${clock(dg.clockMs.getValue(PieceColor.WHITE))}${if (slotView21 != null && phone == null) "\n" else "    "}♚ ${clock(dg.clockMs.getValue(PieceColor.BLACK))}")
        if (lessonShown !== dg.lesson) { lessonShown = dg.lesson; lessonUi.forEach { it() } }
        refreshPromotion()
        refreshLift()
        refreshActive(now)
        calm21()
        // Single player: Maia's mission stays hidden, at most a hint that she has one.
        fun missionText(list: List<Map.Entry<PieceColor, Mission>>) = list.joinToString("   ") { (c, m) ->
            val mark = if (m.done) " ✔" else if (m.failed) " ✘" else ""
            if (secretMission(c)) say(R.string.maia_has_mission)
            else getString(R.string.mission_line, sideName(c), m.def.title + if (m.open) ": " + m.def.text else "") + mark
        }
        val mb = missionsBlack
        if (mb != null) {
            missions.setIfChanged(missionText(dg.missions.entries.filter { it.key == PieceColor.WHITE }))
            mb.setIfChanged(missionText(dg.missions.entries.filter { it.key == PieceColor.BLACK }))
        } else if (v21) {
            // v2.1: the mission text shows on the plaque (start, or the scroll tapped).
            val text = missionText(dg.missions.entries.toList())
            missions.setIfChanged(text)
            val hide = dg.firstHidesMission && dg.ended == null
            missionChip?.visibility = if (hide || dg.missions.isEmpty()) View.GONE else View.VISIBLE
            val show = !hide && text.isNotBlank() && missionUntil > now && dg.ended == null
            missions.visibility = if (show) View.VISIBLE else View.GONE
        } else missions.setIfChanged(missionText(dg.missions.entries.toList()))
        refreshFire()
        for ((c, v) in lying21) { v.set(dg.lying(c));  }
        // The keys to answer with stand where your waiting cards, the light chips and the taken pieces are: those wait.
        if (!split21) {
            val asking = keyBoxes.values.any { it.isShown && it.childCount > 0 }
            for (v in listOf(activeBox, lying21[humanSide()].takeIf { phone == null })) v?.let { it.alpha = if (asking) 0f else 1f }
            deck21?.alpha = if (asking && phone == null || pileAway) 0f else 1f
            if (asking) buttons.bringToFront()
            fires.values.forEach { it.modest = asking }
            // The lights share the strip with your cards on the table.
            val room = phone?.let { it.lights.w.toFloat() } ?: (692f - dg.lying(humanSide()).size.coerceAtMost(3) * 136 * 1.12f - 8); val need = (0 until activeBox.childCount).sumOf { activeBox.getChildAt(it).layoutParams.width } / U21.u
            val k = (room / need.coerceAtLeast(1f)).coerceAtMost(1f); activeBox.pivotX = activeBox.width.toFloat(); activeBox.pivotY = activeBox.height / 2f; activeBox.scaleX = k; activeBox.scaleY = k
        }
        refreshChoice()
        dg.showHands()
        refreshButtons()
        uncover()
    }

    /** Phone: the pieces as they stand on the real board, the lights an Evo would show there, and the opponent's move as an arrow. */
    private fun showLive() {
        val g = dg.game; val live = g.boardPlacement?.takeIf { connected == true && dg.trouble == null }?.let { BoardFen.expand(it) }
        boardView.placement = (if (boardView.fingers != null) touchHand.board else live) ?: if (g.phase == OtbPhase.SETUP && !boardless) CharArray(64) { ' ' } else g.position.board
        if (touchHand.up != null || dg.ended != null || boardView.fingers == null) hisMove = null
        boardView.marks = hisMove?.let { (a, b) -> listOf(Mark(null, a, Meaning.HIS_MOVE.dim(0.5f)), Mark(null, b, Meaning.HIS_MOVE.led)) }.orEmpty(); boardView.check = null; boardView.lastMove = null
        boardView.arrows = dg.carry?.first?.takeIf { (it.from != it.to || it.castle) && !elsewhere() && boardView.fingers == null }?.let { m ->
            val blue = Meaning.HIS_MOVE.led
            // Castling: first the king, and when it stands there the rook.
            val rook = if (!m.castle || live == null || live[BoardFen.index(m.to)].lowercaseChar() != 'k') null else Triple(m.rookFrom!!, m.rookTo!!, blue).takeIf { it.first != it.second }
            listOf(rook ?: Triple(m.from, m.to, blue))
        } ?: emptyList()
    }

    /** So near the end a clock is red: by colour, not by blinking, which means that a piece has to come off. */
    private val LAST_MS = 20_000L
    private fun clock(ms: Long): String { val s = (ms.coerceAtLeast(0) + 999) / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private var buttonState = ""
    /** Two players: a draw or take-back is an offer ("draw"/"takeback", from whom) the other accepts on their half. */
    private var offer: Pair<String, PieceColor>? = null
    private var offerPly = -1

    /** Two players: who has something to do or to answer now; that half is lit and gets the keys. */
    private fun turnOf(): PieceColor = dg.answers ?: offer?.second?.opposite ?: dg.sideToMove

    private fun offerText(): String? = offer?.let { (k, from) ->
        getString(if (k == "draw") R.string.offer_draw else R.string.offer_takeback, getString(if (from == PieceColor.WHITE) R.string.white else R.string.black))
    }

    /** The Shield's question: the keys lie over the card, so they come when it has shaken. The message is there at once. */
    private val SHAKEN = 700L
    private var askedAt = 0L
    private fun keysWait(): Boolean {
        if (!dg.guardPrompt) { askedAt = 0; return false }
        val now = android.os.SystemClock.uptimeMillis()
        if (askedAt == 0L) { askedAt = now; if (dg.lying(turnOf()).any { it.card == CardType.SHIELD }) window.decorView.postDelayed({ if (!isDestroyed) refreshButtons() }, SHAKEN) else askedAt = now - SHAKEN }
        return now - askedAt < SHAKEN
    }
    private fun refreshButtons() {
        if (keysWait()) return
        // An offer lapses when a move is made or the game ends.
        if (offer != null && (dg.game.moves.size != offerPly || dg.ended != null)) offer = null
        val state = "${dg.guardPrompt}${dg.ended != null}${reviewPanel != null}${dg.game.phase}${dg.game.moves.size > 0}$offer${dg.inPlay?.let { "${it.card}${it.spent}${dg.isBot(it.side)}" }}${dg.fight != null}${dg.chance != null}${dg.biting}"
        if (state == buttonState) return
        buttonState = state
        val list = mutableListOf<TokenTray.Token>()
        fun t(icon: String, res: Int, danger: Boolean = false, hold: Long = 0, tap: Boolean = false, hand: Int? = null, go: () -> Unit) { list += TokenTray.Token(icon, getString(res), danger, hold, tap, hand?.let(::getString), go) }
        when {
            // The end screen has the same keys; these would shine through it.
            dg.ended != null && reviewPanel != null -> {}
            dg.ended != null -> { t(TokenTray.REVIEW, R.string.review, tap = true) { dg.ended?.let(::showReview) }; t(TokenTray.PLAY, R.string.new_game, tap = true) { again(offer(setup)) } }
            dg.guardPrompt && dg.trying -> { t(TokenTray.TAKE_BACK, R.string.try_back, tap = true, hand = R.string.try_back_hand) { dg.takeBackButton(1) }; t(TokenTray.KEEP, R.string.try_keep, tap = true, hand = R.string.try_keep_hand) { dg.keepMove() } }
            dg.guardPrompt -> { t(TokenTray.TAKE_BACK, R.string.take_back, tap = true) { dg.takeBackButton(1) }; t(TokenTray.KEEP, R.string.keep_move, tap = true) { dg.keepMove() } }
            dg.game.phase == OtbPhase.PLAYING -> {}
            else -> {}
        }
        // Battle cards: a second chance is a question; a card that waits for the board can go back to the hand.
        val asks = dg.chance?.let { if (it.move.piece.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK }?.takeIf { !dg.isBot(it) }
        val waits = dg.inPlay?.takeIf { !it.spent && dg.fight == null && !dg.isBot(it.side) }?.side ?: dg.biting
        val mineOnly = mutableListOf<TokenTray.Token>()
        if (asks != null) { mineOnly += TokenTray.Token(TokenTray.KEEP, getString(R.string.chance_yes), false, 0, true) { dg.takeChance(); refresh() }; mineOnly += TokenTray.Token(TokenTray.DECLINE, getString(R.string.chance_no), false, 0, true) { dg.leaveChance(); refresh() } }
        else if (waits != null) mineOnly += TokenTray.Token(TokenTray.DECLINE, getString(R.string.card_not_now), false, 0, true) { dg.cancelCard(); refresh() }
        val o = offer
        val twoUp = setup.twoHumans && dg.ended == null && dg.game.phase == OtbPhase.PLAYING && !dg.guardPrompt
        for ((c, tray) in trays) {
            val mine = list.toMutableList()
            if (twoUp) {
                mine.clear()
                fun tk(icon: String, res: Int, tap: Boolean, go: () -> Unit) { mine += TokenTray.Token(icon, getString(res), false, 0, tap, commit = go) }
                when {
                    o == null -> {}
                    o.second == c -> tk(TokenTray.DECLINE, R.string.offer_withdraw, true) { offer = null; refreshButtons() }
                    else -> {
                        tk(TokenTray.KEEP, R.string.offer_accept, true) {
                            offer = null
                            if (o.first == "draw") dg.agreeDraw() else dg.takeBackButton(1)
                            refreshButtons()
                        }
                        tk(TokenTray.DECLINE, R.string.offer_decline, true) { offer = null; fx.onEvent(GameEvent("offer_declined", c)); refreshButtons() }
                    }
                }
            }
            if (offer == null && c == (asks ?: waits) || !setup.twoHumans && mineOnly.isNotEmpty()) { mine.clear(); mine += mineOnly }
            // "Are you sure?" is for who made the move.
            if (setup.twoHumans && dg.guardPrompt && c != turnOf()) mine.clear()
            tray.tokens = mine
            if (v21) { answerKeys(c, tray, mine); continue }
            // The tray is a stage: it shows only when it holds something.
            if (!setup.twoHumans || v21) tray.visibility = if (mine.isEmpty()) View.INVISIBLE else View.VISIBLE
        }
        // For the QA driver (tools/emu-qa): where each token and the play zone are on screen.
        stage.post {
            for ((c, tray) in trays) android.util.Log.i("DungeonQA", "tray ${c.name.lowercase()} " + (keyBoxes[c]?.let { b -> (0 until b.childCount).map { b.getChildAt(it) }.map { it.contentDescription to Look.toWindow(it, it.width / 2f, it.height / 2f) } } ?: tray.tokenPoints()).joinToString(";") { (l, p) -> "$l@${p.x.toInt()},${p.y.toInt()}" })
            playZone?.let { z -> val p = Look.toWindow(z, z.width / 2f, z.height / 2f); android.util.Log.i("DungeonQA", "zone ${p.x.toInt()},${p.y.toInt()}") }
        }

    }

    private fun answerKeys(c: PieceColor, tray: TokenTray, list: List<TokenTray.Token>) {
        val U = U21; val K = io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.entries; val letters = if (broad) 36f else 40f
        tray.visibility = View.GONE
        val stacked = false
        val box = keyBoxes.getOrPut(c) { LinearLayout(this).apply { orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; (tray.parent as FrameLayout).addView(this, FrameLayout.LayoutParams(-1, -2)) } }
        box.removeAllViews()
        // With a second line it grows up, away from the gems below it.
        val high = if (list.any { it.hand != null }) 108 else 92; box.translationY = U.px(92 - high)
        for ((i, t) in list.withIndex()) box.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, K[0], t.label, labelSize = letters).apply {
            contentDescription = t.label; caption = t.hand; setOnClickListener { t.commit() }
        }, if (stacked) LinearLayout.LayoutParams(-1, U.ipx(high)).apply { topMargin = if (i > 0) U.ipx(10) else 0 }
            else LinearLayout.LayoutParams(0, U.ipx(high), 1f).apply { marginStart = if (i > 0) U.ipx(14) else 0 })
        whoSits()
    }

    // ------------------------------------------------------------------ Eerste avontuur

    private fun firstPrefs() = First.prefs(this)
    private fun firstKey(c: PieceColor) = First.key(setup, c == PieceColor.WHITE)
    private var firstForce = false

    /**
     * Stage 0: the first adventure; 1: game 2 (the gauge appears); 2: done or skipped. Her first
     * [Rules.startHandFixedGames] games use the fixed start hand.
     */
    private fun setupFirstAdventure(s: GameSetup) {
        val helped = PieceColor.entries.firstOrNull { dg.isHelped(it) && !dg.isBot(it) } ?: return
        val key = firstKey(helped)
        val p = firstPrefs()
        if (firstForce || intent.getBooleanExtra("first_adventure", false)) { p.edit().putInt("stage_$key", 0).apply(); firstForce = false; intent.removeExtra("first_adventure") }
        val stage = p.getInt("stage_$key", 2)
        val learner = s.tutored
        dg.startHandFixed = if (learner && p.getInt("games_$key", 0) < dg.rules.startHandFixedGames) true else null
        if (learner && stage < 2) {
            dg.firstRun = DungeonGame.FirstRun(helped, game2 = stage == 1)
            dg.onFirstMove = { p.edit().putInt("stage_$key", stage + 1).apply() }
        }
        dg.onFirstLine = { k, side ->
            First.line(k, board is TouchBoard)?.let { Texts.pick(this, "ui.first.$it") }?.let { t -> fx.say(t, side); if (k == "eval") main.postDelayed({ (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.unsay(t) }, 4500) }
            // The first throw comes out high.
            if (k == "throw") (fx as? io.github.excusemi.dungeonchess.fx.DungeonFx)?.forcedRolls?.add(dg.rules.firstThrowMin + rnd.nextInt(21 - dg.rules.firstThrowMin))
        }
    }

    private fun skipFirst() {
        val f = dg.firstRun ?: return
        firstPrefs().edit().putInt("stage_" + firstKey(f.side), 2).apply()
        dg.skipFirst()
        refresh()
    }

    /** The Trouble card (UX 6): it takes the tray area, a picture, one line, no key needed. */
    private var troubleView: View? = null
    private var troubleKey = ""
    private fun refreshTrouble() {
        val t = dg.trouble?.takeIf { it.kind != DungeonGame.TroubleKind.BOT_WAIT }
        val turned = split21 && tray21 != null && setup.seat(dg.sideToMove == PieceColor.WHITE) != 0
        val key = t?.let { "${it.kind}${it.squares}$turned" } ?: ""
        if (key == troubleKey) return
        troubleKey = key
        troubleView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; troubleView = null
        if (t == null) return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(io.github.excusemi.dungeonchess.fx.ui21.Painted.Face.PARCHMENT)
            setPadding(U21.ipx(36), U21.ipx(22), U21.ipx(36), U21.ipx(30))
        }
        val sq = Squares.show(t.squares.firstOrNull() ?: "")
        // What belongs where: the pieces as they look on the board, each with its square.
        if (t.pieces.isNotEmpty()) card.addView(LinearLayout(this).apply {
            // Two beside each other at most: a square's name never breaks in two.
            orientation = LinearLayout.VERTICAL; val many = t.pieces.size > 1; val h = if (many) 92 else 120
            for (two in t.squares.zip(t.pieces).chunked(2)) addView(LinearLayout(this@GameActivity).apply {
                gravity = Gravity.CENTER
                for ((q, k) in two) {
                    addView(android.widget.ImageView(this@GameActivity).apply { setImageDrawable(PieceArt.drawable(this@GameActivity, k)) }, LinearLayout.LayoutParams(U21.ipx(h), U21.ipx(h)))
                    addView(TextView(this@GameActivity).apply { text = Squares.show(q); maxLines = 1; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U21.px(if (many) 54 else 76)); setTextColor(io.github.excusemi.dungeonchess.fx.ui21.Painted.DARK); typeface = U21.atk(this@GameActivity, true); setPadding(0, 0, U21.ipx(if (many) 10 else 24), 0) })
                }
            })
        }) else card.addView(TextView(this).apply { text = "\u265F?"; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U21.px(100)); setTextColor(io.github.excusemi.dungeonchess.fx.ui21.Painted.DARK); gravity = Gravity.CENTER; typeface = U21.atk(this@GameActivity, true) })
        val line = if (t.pieces.size > 1) Texts.pick(this, "ui.game.pieces_knocked") else if (t.kind == DungeonGame.TroubleKind.KNOCKED) Texts.pick(this, "ui.game.piece_knocked", "square" to t.squares.joinToString(", ") { Squares.show(it) }) else Texts.pick(this, "ui.errors.position_mismatch")
        card.addView(TextView(this).apply { text = line ?: ""; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U21.px(36)); setTextColor(io.github.excusemi.dungeonchess.fx.ui21.Painted.DARK); gravity = Gravity.CENTER; typeface = U21.atk(this@GameActivity, true) })
        android.util.Log.i("DungeonQA", "trouble ${t.kind.name.lowercase()} ${t.squares.joinToString(",")}")
        troubleView = card
        if (tray21 != null) {
            // As high as its text, turned to who has to put the pieces right. Two players: the whole middle between the two bars.
            card.contentDescription = "trouble"; card.rotation = if (turned) 180f else 0f
            val middle = playZone as? FrameLayout
            if (split21 && middle != null) middle.addView(card, FrameLayout.LayoutParams(U21.ipx(490), -2, Gravity.CENTER))
            else if (phone != null) { card.setPadding(U21.ipx(36), U21.ipx(8), U21.ipx(36), U21.ipx(20)); val p = phone!!; tray21!!.floor.addView(card, FrameLayout.LayoutParams(U21.ipx(p.strip.w), -2, Gravity.TOP).apply { setMargins(U21.ipx(p.strip.x - p.tray.x), U21.ipx(p.strip.y - p.tray.y), 0, 0) }) }
            else tray21!!.floor.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(U21.ipx(10), 0, U21.ipx(10), 0) })
            return
        }
        val host = slots.arena ?: (playZone as? FrameLayout) ?: stage
        host.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins((24 * dp).toInt(), 0, (24 * dp).toInt(), 0) })
    }

    private fun pieceGlyph(p: Char) = when (p) { 'K' -> "\u2654"; 'Q' -> "\u2655"; 'R' -> "\u2656"; 'B' -> "\u2657"; 'N' -> "\u2658"; 'P' -> "\u2659"
        'k' -> "\u265A"; 'q' -> "\u265B"; 'r' -> "\u265C"; 'b' -> "\u265D"; 'n' -> "\u265E"; else -> "\u265F" }

    private fun won(c: PieceColor) = setup.boss(c == PieceColor.WHITE).let { b -> if (b?.pair == true) getString(R.string.end_win_two, str(b.key)) else getString(R.string.end_win, sideName(c)) }
    /** The player's name in the app's language, at the start of a sentence. */
    private fun sideName(c: PieceColor) = if (dg.isBot(c)) nameOf(c) else getString(if (c == PieceColor.WHITE) R.string.white else R.string.black)

    /** Sends a two-player offer from [c] (the other half answers on its Offer card). */
    private fun sendOffer(kind: String, c: PieceColor) {
        offer = kind to c; offerPly = dg.game.moves.size; fx.onEvent(GameEvent("offer_$kind", c)); refreshButtons()
    }

    /** The two corner keys: "?" (legend) and Menu. [side] is the half's player in two-player, else null. */
    private fun cornerKeys(side: PieceColor?): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fun key(label: String, tag: String, go: () -> Unit) = row.addView(DungeonButton(this, label, sizeSp = 24f).apply { contentDescription = tag; setOnClickListener { go() } },
            LinearLayout.LayoutParams((84 * dp).toInt(), (84 * dp).toInt()).apply { marginStart = (6 * dp).toInt() })
        key("?", "legend") { showLegend() }
        key("\u2630", "menu") { showMenu(side ?: humanSide()) }
        row.post { qaLog("keys ${side?.name?.lowercase() ?: "single"}", row) }
        return row
    }

    /** Take back means one's own last move, so against Maia hers as well. */
    private fun backPlies() = if (dg.isBot(dg.sideToMove.opposite) && dg.game.moves.size >= 2) 2 else 1

    /** Leerling: the helped side has no free take back (Time Traveller and the guard are hers). */
    private fun mayTakeBack(c: PieceColor) = dg.game.moves.isNotEmpty() && !dg.thrown(backPlies()) && !(setup.preset == Preset.LEARNER && (if (c == PieceColor.WHITE) setup.white else setup.black).help.cards)

    /**
     * The in-game Menu (UX 4): pauses the clock and dims the board LEDs. Verder, Terugnemen, Remise, Opgeven (asks once
     * in the same sheet), sound, brightness, moves, stop and save. In two-player it turns to the player who opened it.
     */
    /** Pause menu, v2.1 (art/mockups/v21_11_menu.png): a sheet from the bottom with Verder, the rare keys, sound and brightness sliders, and the quiet rest. */
    private fun showMenu21(c: PieceColor) {
        val U = io.github.excusemi.dungeonchess.fx.ui21.U
        val K = io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.entries
        val dim = FrameLayout(this).apply { setBackgroundColor(0x96000000.toInt()); isClickable = true }
        val sheet = object : LinearLayout(this) {
            /** The framed panel; [wide]: rows that need the whole width, on plain iron. */
            var wide = false; set(v) { field = v; setPadding(U.ipx(if (v) 14 else 42), U.ipx(if (v) 36 else 48), U.ipx(if (v) 14 else 42), U.ipx(40)) }
            init { orientation = VERTICAL; setWillNotDraw(false); isClickable = true; wide = false }
            override fun onDraw(cv: android.graphics.Canvas) {
                val r = android.graphics.RectF(0f, 0f, width.toFloat(), height + U.px(60))
                U.shadow(cv, r, U.px(8)); if (wide) U.plate(cv, r) else U.panel(cv, r)
            }
        }
        val bright = board.brightness
        var chosen = bright
        dg.paused = true; board.brightness = bright * 0.4
        android.util.Log.i("DungeonQA", "menu open ${c.name.lowercase()}")
        lastQa = ""
        pauseLine21 = getString(R.string.pause_line); plaques.values.forEach { it.setOverride(pauseLine21) }
        var menuRoot: View = dim
        fun close() { menuClose = null; sheets.close(menuRoot); dg.paused = false; board.brightness = chosen; pauseLine21 = null; plaques.values.forEach { it.setOverride(null) }; refresh(); refreshButtons() }
        val playing = dg.ended == null && dg.game.phase == OtbPhase.PLAYING
        // What back does now: close the menu, or one step up from a page inside it.
        var up: () -> Unit = { close() }
        fun fill() {
            up = { close() }
            sheet.removeAllViews(); sheet.wide = false
            fun add(v: View, h: Int, top: Int = 16) = sheet.addView(v, LinearLayout.LayoutParams(-1, if (h > 0) U.ipx(h) else h).apply { topMargin = U.ipx(top) })
            fun item(text: String, kind: io.github.excusemi.dungeonchess.fx.ui21.Key.Kind, icon: String?, size: Float = 36f, go: () -> Unit) =
                add(io.github.excusemi.dungeonchess.fx.ui21.Key(this, kind, text, icon, labelSize = if (text.length > 20) 30f else size, iconSize = 52f).apply {
                    leftAligned = true; contentDescription = text; setOnClickListener { go() }
                }, 100)
            fun rule() = add(object : View(this) {
                override fun onDraw(cv: android.graphics.Canvas) {
                    val p = android.graphics.Paint().apply { color = 0xFF070605.toInt() }; val y = height / 2f
                    cv.drawRect(U.px(24), y - U.px(2), width - U.px(24), y, p); p.color = 0xFF5C5042.toInt(); cv.drawRect(U.px(24), y, width - U.px(24), y + U.px(1), p)
                }
            }, 20, 10)
            add(io.github.excusemi.dungeonchess.fx.ui21.Engraved(this, getString(R.string.menu_pause).uppercase(), 64f), 84, 0)
            add(kitText(U.px(28), U.DIM).apply { text = setup.line(this@GameActivity); gravity = Gravity.CENTER; contentDescription = "setup_line" }, LinearLayout.LayoutParams.WRAP_CONTENT, 4)
            add(io.github.excusemi.dungeonchess.fx.ui21.Key(this, K[1], getString(R.string.menu_continue), labelSize = 64f).apply {
                contentDescription = getString(R.string.menu_continue); setOnClickListener { close() }
            }, 132, 20)
            if (playing && mayTakeBack(c) && offer == null) item(getString(R.string.menu_takeback), K[0], "undo") {
                close()
                if (setup.twoHumans) sendOffer("takeback", c)
                else dg.takeBackButton(backPlies())
            }
            else if (playing && setup.battle && offer == null && dg.game.moves.isNotEmpty()) add(kitText(U.px(30), U.DIM).apply { text = getString(R.string.no_takeback_thrown); gravity = Gravity.CENTER; contentDescription = "no_takeback" }, LinearLayout.LayoutParams.WRAP_CONTENT, 12)
            rule()
            item(getString(R.string.home_settings), K[0], "gear", 34f) { openSettings(c) }
            // Which board this is, and the way to another.
            if (canChoose) item(getString(R.string.menu_board, if (board is TouchBoard) getString(R.string.menu_board_screen) else if (connected == true) AidlBoard.name(this) else getString(R.string.menu_board_none)), K[0], null, 34f) { close(); askBoard(c) }
            if (AidlBoard.dims(this)) add(LightRow(this, 622, getString(R.string.row_brightness)) { b -> chosen = b.toDouble(); board.brightness = chosen }, LightRow.NAMED, 14)
            fun pick(label: Int, labels: List<Int>, sel: Int, w: Int, tag: String, go: (Int) -> Unit) {
                val row = FrameLayout(this)
                row.addView(kitText(U.px(30), U.BONE, true).apply { text = getString(label); gravity = Gravity.CENTER_VERTICAL; maxLines = 2 }, FrameLayout.LayoutParams(U.ipx(604 - labels.size * (w + 8)), U.ipx(88)).apply { leftMargin = U.ipx(10) })
                row.addView(io.github.excusemi.dungeonchess.fx.ui21.ChoiceRow(this, labels.map { getString(it) }, sel, 30f, labels.indices.map { tag + it }) { go(it); refresh() }, FrameLayout.LayoutParams(U.ipx(labels.size * (w + 8)), U.ipx(88)).apply { leftMargin = U.ipx(622 - labels.size * (w + 8)) })
                add(row, 88, 12)
            }
            pick(R.string.row_taken, listOf(R.string.off, R.string.on), if (Taken.shown(this)) 1 else 0, 130, "menu_taken_") { Taken.show(this, it == 1) }
            val bars = listOf(EvalMode.OFF, EvalMode.AFTER_MOVE, EvalMode.ALWAYS)
            if (!setup.battle) pick(R.string.row_eval, listOf(R.string.off, R.string.row_eval_after, R.string.row_eval_always), bars.indexOf(setup.white.help.eval), 126, "menu_bar_") {
                // In this game, and for the next ones.
                setup = setup.withBar(bars[it]); dg.setBar(bars[it]); NewGame.save(this, NewGame.load(this).copy(bar = bars[it])); savedPly = -1; saveProgress()
            }
            rule()
            item(getString(R.string.menu_moves), K[0], "list", 34f) { showMoves(c) }
            if (setup.tutored && !setup.practice) item(getString(R.string.menu_first_again), K[0], "scroll", 34f) { close(); firstForce = true; newGame(setup) }
            if (StartLog.unexpected) {
                val row = FrameLayout(this); val send = getString(R.string.log_send)
                val said = kitText(U.px(30), U.BONE, true).apply { text = getString(R.string.log_restarted); gravity = Gravity.CENTER_VERTICAL; maxLines = 2; contentDescription = "log_restarted" }
                val key = io.github.excusemi.dungeonchess.fx.ui21.Key(this, K[0], send, labelSize = 32f).apply { contentDescription = "log_send" }
                var busy = false
                key.setOnClickListener { if (!busy) { busy = true; said.text = getString(R.string.log_sending)
                    LogBox.send(this) { k -> busy = false; if (k != null) StartLog.unexpected = false; said.text = if (k == null) getString(R.string.log_not_sent) else getString(R.string.log_sent, k) } } }
                row.addView(said, FrameLayout.LayoutParams(U.ipx(384), U.ipx(92)).apply { leftMargin = U.ipx(4) })
                row.addView(key, FrameLayout.LayoutParams(U.ipx(228), U.ipx(88)).apply { leftMargin = U.ipx(394) })
                add(row, 92, 14)
            }
            item(getString(R.string.menu_quit), K[0], "door", 34f) { close(); savedPly = -1; saveProgress(); goHome() }
        }
        fill(); menuClose = { close() }
        onLayout(sheet) { qaLog("menu", sheet) }
        dim.setOnClickListener { close() }
        // With every row there is (first game, a move to take back, a log to send) it is taller than the screen: then it scrolls.
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(sheet, FrameLayout.LayoutParams(-1, -2)) }
        dim.addView(scroll, FrameLayout.LayoutParams(U.ipx(708), -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        BackKey.add(dim) { sheets.back() }
        menuRoot = if (setup.twoHumans) RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { addView(dim) } else dim
        stage.addView(menuRoot, FrameLayout.LayoutParams(-1, -1))
        sheets.opened(menuRoot) { up() }
    }

    private fun showMenu(c: PieceColor) {
        if (v21) { showMenu21(c); return }
        val dim = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()); isClickable = true }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Look.cardstock(this@GameActivity, radiusDp = 14f)
            setPadding((24 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt(), (20 * dp).toInt())
        }
        val bright = board.brightness
        dg.paused = true; board.brightness = bright * 0.4
        android.util.Log.i("DungeonQA", "menu open ${c.name.lowercase()}")
        lastQa = ""
        fun close() { stage.removeView(dim); dg.paused = false; board.brightness = bright; refreshButtons() }
        val playing = dg.ended == null && dg.game.phase == OtbPhase.PLAYING
        fun fill() {
            sheet.removeAllViews()
            fun item(text: String, kind: DungeonButton.Kind = DungeonButton.Kind.SECONDARY, go: () -> Unit) = sheet.addView(
                DungeonButton(this, text, kind, sizeSp = 20f).apply { setOnClickListener { go() }; contentDescription = text },
                LinearLayout.LayoutParams(-1, (64 * dp).toInt()).apply { topMargin = (8 * dp).toInt() })
            item(getString(R.string.menu_continue), DungeonButton.Kind.PRIMARY) { close() }
            if (playing && mayTakeBack(c) && offer == null) item(getString(R.string.menu_takeback)) {
                close()
                if (setup.twoHumans) sendOffer("takeback", c)
                else dg.takeBackButton(backPlies())
            }
            if (playing && offer == null) item(getString(R.string.menu_draw)) {
                close()
                if (setup.twoHumans) sendOffer("draw", c)
                else {
                    // Maia answers by the eval: she accepts unless she is better by 1 pawn or more.
                    val maia = c.opposite
                    val e = dg.evalWhite?.let { if (maia == PieceColor.WHITE) it else 1 - it }
                    if (e == null || Score.pawns(e) < 1.0) dg.agreeDraw()
                    else { fx.onEvent(GameEvent("offer_declined", maia)); status.text = say(R.string.msg_draw_refused_bot) }
                }
            }
            if (playing && !dg.isBot(c)) item(getString(R.string.menu_resign), DungeonButton.Kind.DANGER) {
                sheet.removeAllViews()
                sheet.addView(TextView(this).apply { text = getString(R.string.menu_resign_confirm); textSize = 22f; setTextColor(Look.INK); gravity = Gravity.CENTER; setPadding(0, 0, 0, (8 * dp).toInt()) })
                item(getString(R.string.yes), DungeonButton.Kind.DANGER) { close(); dg.resign(c) }
                item(getString(R.string.no)) { fill() }
            }
            if (AidlBoard.dims(this)) item(getString(R.string.menu_brightness, Math.round(bright * 100).toInt())) {
                val b = Bright.light(Bright.step(bright.toFloat()) % Bright.STEPS + 1).toDouble()
                getSharedPreferences("settings", MODE_PRIVATE).edit().putFloat(Bright.KEY, b.toFloat()).apply()
                close(); board.brightness = b; showMenu(c)
            }
            item(getString(R.string.menu_moves)) { showMoves(c) }
            if (setup.tutored && !setup.practice) item(getString(R.string.menu_first_again)) { close(); firstForce = true; newGame(setup) }
            item(getString(R.string.menu_quit)) { close(); saveProgress(); goHome() }
        }
        fill()
        onLayout(sheet) { qaLog("menu", sheet) }
        dim.setOnClickListener { close() }
        val box: View = if (setup.twoHumans) RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { addView(sheet) } else sheet
        dim.addView(box, FrameLayout.LayoutParams((420 * dp).toInt(), -2, Gravity.CENTER))
        stage.addView(dim, FrameLayout.LayoutParams(-1, -1))
    }

    /** For the QA driver: each child's content description and its window centre. */
    private var lastQa = ""
    private var lastTable = ""
    private fun qaTable(t: android.view.ViewGroup) { val keep = lastQa; lastQa = lastTable; qaLog("table", t); lastTable = lastQa; lastQa = keep }
    /** Something was tapped: what it is, in a small panel right beside it. Gone after a while, with a tap or with back. */
    private var tip: View? = null
    private var tipGone: () -> Unit = {}
    private fun closeTip() { val t = tip ?: return; tip = null; val g = tipGone; tipGone = {}; sheets.close(t); if (phone != null) plaques.values.forEach { it.alpha = 1f }; g(); if (split21) calm21() }
    /** The one small label (V062): what this is, or what it does now, above or below the thing you touch ([at]: which part of [anchor]); [play]: with the key to play the card. */
    private fun tip(id: String, anchor: View, text: String, side: PieceColor = humanSide(), at: android.graphics.RectF? = null, play: (() -> Unit)? = null, gone: () -> Unit = {}, ms: Long = 6000) {
        val key = "$id $side ${at?.left?.toInt() ?: ""}"; val same = tip?.tag == key
        closeTip()
        if (same && at == null) return
        val U = U21; val line = kitText(U.px(36), io.github.excusemi.dungeonchess.fx.ui21.Painted.DARK, true).apply { setShadowLayer(0f, 0f, 0f, 0); this.text = Dots.show(text); contentDescription = if (id == "gems") "gem_tip" else "tip_$id"; gravity = Gravity.CENTER_VERTICAL }
        // One player: what stands above the gems ends before the deck, so its number stays in sight; more lines rather than smaller letters.
        val beside = !split21 && id in setOf("card", "first", "gems", "lying", "fire")
        // Over the heads of the two brothers, between the clock and the draw sign: beside them there is no room.
        val arch = !split21 && (id == "bar" || id == "taken") && opponent?.pair == true
        // The table, or the half or the middle of the two-player table the thing lies in (not the small turned box around a bar or a row of cards).
        val host = generateSequence(anchor.parent) { it.parent }.firstOrNull { it === table21 || it is RotateLayout && it.width >= U.ipx(660) || it === playZone } as? android.view.ViewGroup ?: if (duo != null) stage else return
        // Two players: the shared middle has a score bar at both edges, the label stays between them.
        val middle = host === playZone && builtSplit && duo == null
        val room = U.ipx(if (middle) 486 else if (arch) 280 else if (beside) (if (play == null) 500 else 290) else if (id == "first") 310 else if (id == "card" && play == null) 600 else if (id == "card" && split21) 310 else if (play == null) 590 else 390)
        for (sz in intArrayOf(36, 32, 28)) { line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(sz)); line.measure(View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED); if (line.lineCount <= (if (arch) 3 else if (!beside) 2 else if (play == null) 3 else 4)) break }
        val v = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; isClickable = true; addView(line, LinearLayout.LayoutParams(line.measuredWidth, -2))
            background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(io.github.excusemi.dungeonchess.fx.ui21.Painted.Face.PARCHMENT); setPadding(U.ipx(24), U.ipx(16), U.ipx(24), U.ipx(20))
            if (play != null) addView(io.github.excusemi.dungeonchess.fx.ui21.Key(context, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD, getString(R.string.zoom_play), labelSize = 42f).apply { contentDescription = "zoom_play"; setOnClickListener { closeTip(); play() } }, LinearLayout.LayoutParams(U.ipx(204), U.ipx(96)).apply { marginStart = U.ipx(18) })
        }
        val into = (if (host is RotateLayout) host.getChildAt(0) else host) as FrameLayout
        val shown: View; val t = phone
        if (t != null && talkSlot != null) {
            // Always in the one place where nothing is covered: before the opponent's chest.
            val box = t.talkOf(seated().id); val high = box === t.talkHigh; val key = if (play != null) v.getChildAt(1) else null
            v.setPadding(U.ipx(22), U.ipx(10), U.ipx(22), U.ipx(14)); v.gravity = Gravity.CENTER
            val wide = box.w - 48 - (if (key != null && !high) 194 else 0)
            for (sz in intArrayOf(36, 32, 28)) { line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(sz)); line.measure(View.MeasureSpec.makeMeasureSpec(U.ipx(wide), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED); if (line.lineCount <= (if (high || sz == 28) 3 else 2) && line.measuredHeight <= U.px(80) || high && line.lineCount <= 3) break }
            line.layoutParams = LinearLayout.LayoutParams(line.measuredWidth, -2)
            if (high) v.orientation = LinearLayout.VERTICAL
            key?.layoutParams = LinearLayout.LayoutParams(U.ipx(180), U.ipx(80)).apply { if (high) topMargin = U.ipx(4) else marginStart = U.ipx(14) }
            shown = v; plaques.values.forEach { it.alpha = 0f }
            talkSlot!!.addView(v, FrameLayout.LayoutParams(-2, -2, (if (high) Gravity.TOP or Gravity.START else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)).apply { if (high) { leftMargin = U.ipx(box.x); topMargin = U.ipx(box.y) } else { bottomMargin = U.ipx(t.high - box.bottom); rightMargin = U.ipx(-t.talkOff) } })
        } else if (duo != null) {
            // Two on a phone: always in one place, turned to him: over the rim of the board, or for who waits among his own things.
            shown = RotateLayout(this, seatOf(side)).apply { addView(FrameLayout(context).apply { addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = U.ipx(duo!!.tipFoot(side != duoSide)) }) }, FrameLayout.LayoutParams(-1, -1)) }
            stage.addView(shown, FrameLayout.LayoutParams(-1, -1))
        } else if (middle) {
            // The shared middle: turned to who is to move.
            shown = RotateLayout(this, seatOf(side)).apply { addView(FrameLayout(context).apply { addView(v, FrameLayout.LayoutParams(U.ipx(536), -2, Gravity.CENTER)) }, FrameLayout.LayoutParams(-1, -1)) }
            into.addView(shown, FrameLayout.LayoutParams(-1, -1))
        } else {
            shown = v
            v.measure(View.MeasureSpec.makeMeasureSpec(U.ipx(660), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
            val r = at?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) } ?: android.graphics.Rect(0, 0, anchor.width, anchor.height); into.offsetDescendantRectToMyCoords(anchor, r)
            val above = r.top - v.measuredHeight - U.ipx(6)
            val left = U.ipx(if ((id == "card" || id == "first") && split21) 108 else 14); val x = (r.centerX() - v.measuredWidth / 2).coerceIn(left, (U.ipx(if (beside) 574 else 706) - v.measuredWidth).coerceAtLeast(left))
            var free = above
            // A card's label is there while you choose: the gems, the pile, the fire, what lies on the table and what to do stay in sight. It goes above whatever it would cover.
            if (id == "card" && !split21) {
                val own = lying21[humanSide()]
                val rects = listOfNotNull(manaRow21, own?.takeIf { it.count > 0 }, task21?.takeIf { it.visibility == View.VISIBLE }, doors21?.takeIf { it.visibility == View.VISIBLE }, book21).filter { it.isAttachedToWindow && generateSequence(it.parent) { p -> p.parent }.any { p -> p === into } }
                    .map { o -> android.graphics.Rect(0, 0, if (o === own) U.ipx(14 + 152 * own!!.count) else o.width, o.height).also { into.offsetDescendantRectToMyCoords(o, it) } }.sortedByDescending { it.top }
                for ((n, o) in rects.withIndex()) if (free + v.measuredHeight > o.top - U.ipx(10) && free < o.bottom && (n == 0 || x < o.right && x + v.measuredWidth > o.left)) free = o.top - U.ipx(10) - v.measuredHeight
                if (free < 0) free = above
            }
            // Never over the status keys at the right.
            if (id != "card" && !split21 && activeBox.childCount > 0 && activeBox.isShown) {
                val o = android.graphics.Rect(); val c = activeBox.getChildAt(0); val e = activeBox.getChildAt(activeBox.childCount - 1)
                o.set(0, 0, c.width, c.height); into.offsetDescendantRectToMyCoords(c, o); val o2 = android.graphics.Rect(0, 0, e.width, e.height); into.offsetDescendantRectToMyCoords(e, o2); o.union(o2)
                if (anchor !== activeBox && x < o.right && x + v.measuredWidth > o.left && free < o.bottom && free + v.measuredHeight > o.top && !android.graphics.Rect.intersects(o, r)) free = o.top - U.ipx(6) - v.measuredHeight
            }
            // Two players: right of the back key, over what the boss says, so the gems and the fire stay in sight.
            if (id == "card" && split21) free = (U.ipx(132) - v.measuredHeight).coerceAtLeast(0)
            if (id == "first" && split21) free = (U.ipx(112) - v.measuredHeight).coerceAtLeast(-U.ipx(12))
            into.addView(v, FrameLayout.LayoutParams(v.measuredWidth, v.measuredHeight).apply {
                leftMargin = x
                var low = r.bottom + U.ipx(6)
                // Not over the name of the boss or her gems either.
                if (id != "card" && !split21) for (o in listOf(maiaLabel, herGems)) if (o != null && o !== anchor && o.isShown) { val b = android.graphics.Rect(0, 0, o.width, o.height); into.offsetDescendantRectToMyCoords(o, b)
                    if (x < b.right && x + v.measuredWidth > b.left && low < b.bottom && low + v.measuredHeight > b.top) low = b.bottom + U.ipx(4) }
                if (arch) { leftMargin = U.ipx(338) - v.measuredWidth / 2; topMargin = U.ipx(150) } else topMargin = if (above >= 0 && (r.top > (if (host is RotateLayout) into.height / 2 else U.ipx(1100)) || low + v.measuredHeight > into.height)) free else low
            })
        }
        shown.tag = key; tip = shown; tipGone = gone; if (split21) calm21()
        v.setOnClickListener { closeTip() }; shown.postDelayed({ if (tip === shown) closeTip() }, ms)
        sheets.opened(shown) { if (tip === shown) closeTip() }
        Log.i("DungeonQA", if (id == "gems") "gem_tip ${side.name.lowercase()}" else "tip $id")
    }
    private fun gemTip(row: View, side: PieceColor) = tip("gems", row, msg(dg.gemsLine(side)), side)
    private fun nowTip(anchor: View) = tip("now", anchor, dg.nowLines(humanSide()).joinToString(" ") { msg(it) })
    /** [this] explains itself when tapped. */
    private fun View.explains(id: String, text: Int, side: PieceColor? = null) = setOnClickListener { tip(id, this, say(text), side ?: humanSide()) }

    private fun views(g: android.view.ViewGroup): List<View> = (0 until g.childCount).map { g.getChildAt(it) }.flatMap { v -> listOf(v) + ((v as? android.view.ViewGroup)?.let { views(it) } ?: emptyList()) }

    private fun qaLog(tag: String, g: android.view.ViewGroup) {
        val line = "$tag " + views(g).filter { it.contentDescription != null && it.width > 0 }
            .joinToString(";") { v -> val p = Look.toWindow(v, v.width / 2f, v.height / 2f); "${v.contentDescription}@${p.x.toInt()},${p.y.toInt()}" }
        if (line != lastQa) { lastQa = line; android.util.Log.i("DungeonQA", line) }
    }

    private fun showMoves(c: PieceColor) {
        val sans = dg.game.moves.mapIndexed { i, m -> (if (i % 2 == 0) "${i / 2 + 1}. " else "") + m.san + if (m.missed) " " + getString(R.string.fight_missed) else "" }
        val text = sans.chunked(2).joinToString("\n") { it.joinToString("  ") }.ifEmpty { "-" }
        val U = U21; val rows = (sans.size + 1) / 2
        val list = ScrollView(this).apply { addView(kitText(U.px(34), U.BONE).apply { this.text = text; gravity = Gravity.CENTER; setLineSpacing(U.px(6), 1f) }); post { fullScroll(View.FOCUS_DOWN) } }
        sheets.dialog(stage, getString(R.string.menu_moves), null, emptyList(), angle = seatOf(c), body = list, bodyHeight = if (rows > 20) 1000 else 0)
    }

    private fun humanSide() = if (!dg.isBot(dg.sideToMove)) dg.sideToMove else dg.sideToMove.opposite

    /** setText only when it changed: an equal setText still relayouts the whole screen 10 times a second. */
    private fun TextView.setIfChanged(raw: CharSequence) { val t = if (raw is String) Dots.show(raw) else raw; if (text.toString() != t.toString()) text = t }

    private fun pieceName(p: Char) = str("piece_" + p.lowercaseChar())

    /** The lifted piece's card: piece, square, legal targets, attackers and defenders (with threat help), shield. */
    private fun refreshLift() {
        val l = dg.game.liftedPiece
        val info = l?.let { dg.liftInfo(it.sourceSquare) }
        liftCardBlack?.visibility = View.GONE
        if (l == null || info == null || dg.ended != null || dg.chance != null) { liftCard.visibility = View.GONE; return }
        // The plates of the openings say more, and stay in its place.
        if (dg.bookLift != null || dg.liftSoon || dg.pageNow() != null || dg.shades().isNotEmpty()) { liftCard.visibility = View.GONE; return }
        val card = if (liftCardBlack != null && io.github.excusemi.evo.chesscore.pieceColor(info.first) == PieceColor.BLACK) liftCardBlack!!.also { liftCard.visibility = View.GONE } else liftCard
        val (p, att, def) = info
        val lines = mutableListOf(getString(R.string.lift_title, pieceName(p), l.sourceSquare.uppercase()), getString(R.string.lift_targets, l.targetSquares.size))
        if (setup.battle) {
            // What it can take, the best chance first, with the number where one is thrown (a Duel's comes from the other's die).
            lines.removeAt(1)
            val caught = dg.game.options.filter { it.from == l.sourceSquare && it.captured != null }.distinctBy { it.to }
            if (setup.dice && dg.game.position.inCheck && caught.isNotEmpty()) lines += getString(R.string.lift_fight_check)
            else caught.sortedBy(dg::need).take(3).forEach { dg.need(it).let { n -> lines += if (n <= Battle.SURE || it.card == io.github.excusemi.evo.chesscore.BattleCards.DUEL) getString(R.string.lift_take, pieceName(it.captured!!), it.captureSquare) else getString(R.string.lift_fight, pieceName(it.captured!!), it.captureSquare, n) } }
        }
        dg.armour()[l.sourceSquare]?.let { lines += getString(R.string.lift_armour, it) }
        if (att >= 0 && dg.firstRun?.guided != true) lines += getString(R.string.lift_threats, att, def)
        val c = io.github.excusemi.evo.chesscore.pieceColor(p)
        dg.shieldTurns(c).takeIf { it > 0 }?.let { lines += resources.getQuantityString(R.plurals.lift_shield, it, it) }
        card.setIfChanged(if (phone != null) lines.joinToString(". ") else lines.joinToString("\n"))
        card.visibility = View.VISIBLE
    }

    private fun statusIcon(st: Status): android.graphics.drawable.Drawable {
        val id = (if (st == Status.DANGER_PULSE) "ui_danger" else st.icon)?.let { resources.getIdentifier(it, "drawable", packageName) } ?: 0
        if (id != 0) return androidx.core.content.ContextCompat.getDrawable(this, id)!!
        // Placeholder: the colour swatch as the LEDs show it.
        return android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Meaning.screen(st.color)); setSize((20 * dp).toInt(), (20 * dp).toInt()) }
    }

    private fun statusRow(st: Status, text: String, sub: String? = null) = TextView(this).apply {
        this.text = if (sub == null) text else "$text\n$sub"
        textSize = 13f; setTextColor(0xFFE8DCF4.toInt()); gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = (8 * dp).toInt()
        val d = statusIcon(st); d.setBounds(0, 0, (22 * dp).toInt(), (22 * dp).toInt())
        setCompoundDrawables(d, null, null, null)
        setPadding(0, (2 * dp).toInt(), 0, (2 * dp).toInt())
    }

    /** "Active": the statuses now on the board; tap one to highlight its squares here and light it on the board. */
    private fun refreshActive(now: Long) {
        val list = dg.active(now).filter { it.status != Status.LIFTED && it.status != Status.LEGAL && !(dg.scalesSaid && it.status == Status.HINT_MOVE) }
        val key = list.joinToString { "${it.status}${it.squares}${it.count}${it.turnsLeft}" }
        if (key == activeKey) return
        activeKey = key
        activeBox.removeAllViews()
        if (v21) { activeChips(list); return }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply { setText(R.string.active); textSize = 14f; setTextColor(0xFFE8B54A.toInt()); typeface = resources.getFont(R.font.cinzel) }, LinearLayout.LayoutParams(0, -2, 1f))
        activeBox.addView(head)
        if (list.isEmpty()) activeBox.addView(TextView(this).apply { setText(R.string.active_none); textSize = 12f; setTextColor(0xFF9A8CB0.toInt()) })
        val seen = prefs().getStringSet("legend_seen", emptySet())!!.toMutableSet()
        for (a in list.distinctBy { it.status }.take(5)) {
            val name = str("status_" + a.status.id)
            val text = when {
                a.turnsLeft != null -> resources.getQuantityString(R.plurals.active_turns, a.turnsLeft, name, a.turnsLeft)
                a.count != null -> getString(R.string.active_count, name, a.count)
                a.squares.isNotEmpty() -> getString(R.string.active_at, name, a.squares.joinToString(" "))
                else -> name
            }
            activeBox.addView(statusRow(a.status, text).apply {
                if (a.status == Status.DANGER_PULSE) post {
                    val p = Look.toWindow(this, width / 2f, height / 2f)
                    android.util.Log.i("DungeonQA", "chip danger ${p.x.toInt()},${p.y.toInt()}")
                }
                setOnClickListener {
                    // The sense chip opens the question (BUILD-SPEC 3); nothing is forced.
                    if (a.status == Status.DANGER_PULSE && dg.openSenseQuestion()) { refresh(); return@setOnClickListener }
                    a.squares.firstOrNull()?.let { dg.showSquare(it) }
                    boardView.flash = a.squares; boardView.flashUntil = now() + 2000; boardView.invalidate()
                }
            })
            if (seen.add(a.status.id)) showLegendCard(a.status)
        }
        prefs().edit().putStringSet("legend_seen", seen).apply()
    }

    /** v2.1: the Active statuses as chips beside the mission scroll (icon, count or turns, ring in the status colour). */
    private fun activeChips(list: List<ActiveStatus>) {
        val U = io.github.excusemi.dungeonchess.fx.ui21.U
        val seen = prefs().getStringSet("legend_seen", emptySet())!!.toMutableSet()
        // What the table already says in words needs no chip, and no card that explains the light over those words.
        val said = setOf(Status.SETUP_MISSING, Status.BOT_MOVE, Status.GUARD, Status.ILLEGAL, Status.BACK_WHITE, Status.FIGHT_LAND)
        // The Shield on the table already shows its turns.
        val chips = list.filter { it.status !in said && !(it.status == Status.SHIELD && lying21.isNotEmpty()) }.distinctBy { it.status }
        val small = activeBox.orientation == LinearLayout.VERTICAL; val most = if (small || phone != null || duo != null) 2 else 4
        for (a in chips.take(most)) {
            // "All game" needs no number.
            val value = (a.turnsLeft?.takeIf { it <= 50 } ?: a.count)?.toString()
            val chip = io.github.excusemi.dungeonchess.fx.ui21.Chip(this, "", value, a.status.color, statusIcon(a.status)).apply {
                contentDescription = "chip_" + a.status.id
                if (a.status == Status.DANGER_PULSE) post {
                    val p = Look.toWindow(this, width / 2f, height / 2f)
                    android.util.Log.i("DungeonQA", "chip danger ${p.x.toInt()},${p.y.toInt()}")
                }
                val info = str("status_" + a.status.id) + ". " + str("status_" + a.status.id + "_info")
                setOnLongClickListener { tip("chip_" + a.status.id, this, info); true }
                setOnClickListener {
                    if (a.status == Status.DANGER_PULSE && dg.openSenseQuestion()) { refresh(); return@setOnClickListener }
                    a.squares.firstOrNull()?.let { dg.showSquare(it) }
                    boardView.flash = a.squares; boardView.flashUntil = now() + 2000; boardView.invalidate()
                    tip("chip_" + a.status.id, this, info)
                }
            }
            val rest = if (small && activeBox.childCount > 0 && chips.size > 2) kitText(U.px(30), U.BONE, true).apply { text = "+${chips.size - 2}"; gravity = Gravity.CENTER; contentDescription = "chips_more" } else null
            activeBox.addView(chip, LinearLayout.LayoutParams(U.ipx(if (value == null) 88 else 120), U.ipx(phone?.lights?.h ?: duo?.said?.h ?: 104)).apply {
                if (activeBox.childCount > 0) { if (small) topMargin = U.ipx(CHIP_GAP) else marginStart = U.ipx(8) }
            })
            // More than two: only how many. The "?" page lists every light that is on.
            if (small) rest?.let { activeBox.addView(it, LinearLayout.LayoutParams(U.ipx(88), U.ipx(42))) }
            if (seen.add(a.status.id)) showLegendCard(a.status)
        }
        prefs().edit().putStringSet("legend_seen", seen).apply()
    }

    /**
     * Nothing is being told or asked in the middle: only then what comes by itself and can be missed (the score line, "Nieuw op het bord").
     * One message at a time, and never one over another.
     */
    private fun quiet(): Boolean = ::dg.isInitialized && !(opponent?.pair == true && ((banner21 as? android.view.ViewGroup)?.getChildAt(0) as? io.github.excusemi.dungeonchess.fx.RiddleBanner)?.busy == true) && dg.ended == null && tip == null && legendCard?.parent == null && doors21 == null && book21 == null && dg.doorAnswer == null && !dg.guardPrompt && dg.question == null &&
        dg.rolling == null && tray21?.rolling != true && troubleView == null && offer == null && lying21.values.none { it.leaping } && plaques.values.all { it.silent } && keyBoxes.values.none { it.isShown && it.childCount > 0 } &&
        listOf(plate21, task21, liftCard, liftCardBlack).none { it?.isShown == true } && !(status.isShown && status.text.isNotBlank())
    /** While the first card is read large, the gems and the fire under it are away: nothing lies half under a card. */
    private fun clearFor(side: PieceColor, on: Boolean) {
        if (split21) return
        for (v in listOfNotNull(manaRow21, fires[side])) { v.animate().cancel(); v.animate().alpha(if (on) 0f else 1f).setStartDelay(if (on) 250 else 0).setDuration(250).start() }
    }
    /** The first card is read: may its words stand above it? A plate of the opening book higher up may stay. */
    private fun roomForWords(): Boolean = ::dg.isInitialized && dg.ended == null && tip == null && doors21 == null && !dg.guardPrompt && dg.question == null && dg.rolling == null && troubleView == null && offer == null &&
        listOf(plate21, task21, liftCard, liftCardBlack).none { it?.isShown == true } && !(status.isShown && status.text.isNotBlank()) &&
        (book21?.let { b -> generateSequence(b as View) { it.parent as? View }.takeWhile { it !== stage }.sumOf { it.top } + b.height < U21.px(1190) } ?: true)
    /** Lights that are new and wait to be explained. */
    private val legendWaits = ArrayDeque<Status>()
    private val legendNext = object : Runnable { override fun run() {
        main.removeCallbacks(this); if (isDestroyed || !::dg.isInitialized) return
        // Gone meanwhile: explained the next time it comes.
        val on = dg.active(now()).map { it.status }
        val gone = legendWaits.filter { it !in on }; if (gone.isNotEmpty()) { legendWaits.removeAll(gone); prefs().edit().putStringSet("legend_seen", prefs().getStringSet("legend_seen", emptySet())!! - gone.map { it.id }.toSet()).apply() }
        if (legendWaits.isEmpty()) return
        if (quiet()) putLegendCard(legendWaits.removeFirst())
        if (legendWaits.isNotEmpty()) main.postDelayed(this, 400)
    } }

    /** First time a status appears: its legend card, for a few seconds, when nothing else is told. */
    private fun showLegendCard(st: Status) {
        if (tray21 != null) { if (st !in legendWaits) legendWaits += st; main.removeCallbacks(legendNext); main.postDelayed(legendNext, 400); return }
        putLegendCard(st)
    }
    private fun putLegendCard(st: Status) {
        legendCard?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        if (tray21 != null) {
            val U = U21
            val name = str("status_" + st.id).replace(": ", " ")
            val card = io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U.px(28), U.BONE, bold = true).apply {
                text = getString(R.string.legend_new) + ": " + name
                background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable()
                setPadding(U.ipx(24), U.ipx(14), U.ipx(24), U.ipx(18))
                val d = statusIcon(st); d.setBounds(0, 0, U.ipx(40), U.ipx(40)); setCompoundDrawables(d, null, null, null); compoundDrawablePadding = U.ipx(14)
                setOnClickListener { (parent as? android.view.ViewGroup)?.removeView(this) }
            }
            legendCard = card
            val host = table21 ?: stage
            if (duo != null) { card.maxLines = 2; duoSign(turnOf(), card, duo!!.said) }
            else if (setup.twoHumans && host.height > 0) {
                // Two players: beside the chips and clear of the pile, on the side of whoever made it, turned to them.
                val top = IntArray(2).also(host::getLocationInWindow)[1]; val far = turnOf() == PieceColor.BLACK; val edge = U.ipx(1116)
                if (far) card.rotation = 180f
                host.addView(card, FrameLayout.LayoutParams(U.ipx(560), -2, if (far) Gravity.BOTTOM or Gravity.START else Gravity.TOP or Gravity.END).apply { if (far) { bottomMargin = host.height + top - (U.ipx(1920) - edge); marginStart = U.ipx(24) } else { topMargin = edge - top; marginEnd = U.ipx(24) } })
            } else
                host.addView(card, phone?.let { t -> FrameLayout.LayoutParams(U.ipx(t.strip.w), U.ipx(if (t.wide) 150 else t.strip.h), Gravity.TOP).apply { topMargin = U.ipx(t.strip.y); leftMargin = U.ipx(t.strip.x) } }
                    ?: FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = U.ipx(if (slotView21 != null) 1920 - 1126 else 960); leftMargin = U.ipx(24); rightMargin = U.ipx(24) })
            main.postDelayed({ (card.parent as? android.view.ViewGroup)?.removeView(card) }, 4000)
            return
        }
        val card = statusRow(st, getString(R.string.legend_new) + ": " + str("status_" + st.id), str("status_" + st.id + "_info")).apply {
            textSize = 14f; setTextColor(0xFF2B1D12.toInt())
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 4 * dp; setColor(0xFFC9AA78.toInt()); setStroke((2 * dp).toInt(), 0xFF5A3C1C.toInt()) }
            setOnClickListener { (parent as? android.view.ViewGroup)?.removeView(this) }
        }
        legendCard = card
        val host = railFrame ?: stage
        host.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins((8 * dp).toInt(), 0, (8 * dp).toInt(), (8 * dp).toInt()) })
        main.postDelayed({ (card.parent as? android.view.ViewGroup)?.removeView(card) }, 5000)
    }

    /** The "?" page (0.5): what to do now, how gems and cards come, and behind two keys every light and every card. Turned to [c]. */
    private fun showHelp(c: PieceColor) {
        val U = U21
        val dim = FrameLayout(this).apply { setBackgroundColor(0xF20A0710.toInt()); isClickable = true; contentDescription = "help" }
        val root: View = if (seatOf(c) != 0) RotateLayout(this, seatOf(c)).apply { addView(dim, FrameLayout.LayoutParams(-1, -1)) } else dim
        val title = FrameLayout(this); val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, U.ipx(60)) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        val help = setup[c == PieceColor.WHITE].help; val pages = HelpPages(this, list)
        var up: () -> Unit = {}
        fun page(name: Int, back: () -> Unit, fill: () -> Unit) {
            title.removeAllViews(); title.addView(io.github.excusemi.dungeonchess.fx.ui21.Engraved(this, getString(name).uppercase(), 60f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), FrameLayout.LayoutParams(-1, -1))
            list.removeAllViews(); scroll.scrollTo(0, 0); up = back; fill()
            Log.i("DungeonQA", "help ${resources.getResourceEntryName(name)}")
        }
        fun main() { page(R.string.help_title, { sheets.close(root) }) {
            pages.answer(getString(R.string.help_now), dg.nowLines(c).joinToString(" ") { msg(it) }, "help_now")
            if (help.cards) pages.gemsAndCards(rules(), help)
            if (setup.battle) { pages.battle(setup.dice); if (help.cards) pages.battleCards() }
            if (help.cards) pages.link(getString(R.string.help_cards_key), "scroll", "help_cards_page") { page(R.string.help_cards_title, { main() }) { pages.cards(rules(), setup.hourglass, setup.battle) } }
            pages.link(getString(R.string.help_lights_key), "sun", "help_lights_page") { page(R.string.help_lights_title, { main() }) {
                pages.lights(dg.active(now()).map { it.status }.filter { it.onLeds && it != Status.LIFTED && it != Status.LEGAL }.distinct(), setup.battle, help.cards)
            } }
            pages.head(getString(R.string.help_tap))
        } }
        dim.addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { topMargin = U.ipx(128) })
        dim.addView(title, FrameLayout.LayoutParams(U.ipx(480), U.ipx(104)).apply { leftMargin = U.ipx(120); topMargin = U.ipx(BackKey.Y) })
        BackKey.add(dim) { sheets.back() }
        main()
        if (broad) cover(root) else stage.addView(root, FrameLayout.LayoutParams(-1, -1))
        sheets.opened(root) { up() }
        onLayout(list) { qaLog("help", dim) }
    }

    private fun showLegend() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0) }
        for (st in Status.entries) box.addView(statusRow(st, str("status_" + st.id), str("status_" + st.id + "_info")))
        MaterialAlertDialogBuilder(this).setTitle(R.string.legend).setView(ScrollView(this).apply { addView(box) }).setPositiveButton(R.string.close, null).show()
    }

    /** The player's name as in the dialog: "Jij" or the chosen name, Maia for the bot. */
    /**
     * End of game, v2.1 (art/mockups/v21_5_end_of_game.png): ribbon with the reason, who won, her two counters, one lesson
     * card per side, the rhyme, three keys. Two players: a compact copy in each half, turned to its player.
     */
    private fun showReview21(r: Review) {
        val U = U21
        val host: View
        if (manaRow21 != null) {
            // Won: the throne; lost or drawn: the quiet hall, in the place of the boss.
            val won = r.winner?.let { !dg.isBot(it) } == true
            endScene?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
            val under = table21 ?: stage
            under.addView(io.github.excusemi.dungeonchess.fx.ui21.Scene(this, if (won) "bg_won" else "bg_quiet", if (won) 0.62f else 0.7f).also { endScene = it }, FrameLayout.LayoutParams(-1, U.ipx(phone?.high ?: 1920)))
            host = endPanel(r, null, false).apply {
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x00060504, 0x40060504, 0x60060504, 0x90060504.toInt()))
            }
            // The table under it goes quiet: everything below the DM strip is hidden until the next game.
            val table = table21 ?: stage
            for (i in 0 until table.childCount) table.getChildAt(i).let { v -> if (v !== endScene && (v.top >= U.px(if (phone != null) 120 else 280) || v === talkSlot || v is io.github.excusemi.dungeonchess.fx.ui21.ClockPlate || broad || v is io.github.excusemi.dungeonchess.fx.ui21.Bubble) && v.visibility == View.VISIBLE) { v.visibility = View.INVISIBLE; hidden21 += v } }
            // With moments to show it starts higher: the board needs the room.
            stage.addView(host, FrameLayout.LayoutParams(-1, -1).apply { topMargin = if (broad) 0 else U.ipx(phone?.endTop ?: if (r.mistakes.isEmpty()) 290 else HIGH) })
            // On a phone the page begins above the back key and took its touches (owner, 12-29).
            if (phone != null) backCorner?.bringToFront()
        } else {
            host = FrameLayout(this).apply { setBackgroundColor(0xF0080706.toInt()); isClickable = true }
            for (c in listOf(PieceColor.BLACK, PieceColor.WHITE)) {
                val half = RotateLayout(this, setup.seat(c == PieceColor.WHITE)).apply { addView(duo?.let { d -> FrameLayout(context).apply { val k = d.page / 1920f; addView(endPanel(r, c, true).apply { pivotX = U.px(360); pivotY = 0f; scaleX = k; scaleY = k }, FrameLayout.LayoutParams(U.ipx(720), U.ipx(960))) } } ?: endPanel(r, c, true)) }
                host.addView(half, FrameLayout.LayoutParams(-1, duo?.let { U.ipx(it.page) / 2 } ?: U.ipx(960), if (c == PieceColor.WHITE) Gravity.BOTTOM else Gravity.TOP))
            }
            stage.addView(host, FrameLayout.LayoutParams(-1, -1))
        }
        reviewPanel = host
        refresh()
    }

    /** Where the end screen starts when it shows moments, mockup pixels. */
    private val HIGH = 60
    /** What the game that ended did to the numbers of the players. */
    private var rated: Map<PieceColor, Ratings.Change> = emptyMap()
    /** A level that was found from the moves for the first time: the number just told moves there, so that is said instead ([LevelFinder.news]). */
    private val foundLevel = HashMap<PieceColor, Int>()
    private val hearLevel: () -> Unit = { if (!isDestroyed && reviewPanel != null) {
        for (c in rated.keys) setup[c == PieceColor.WHITE].who.let { w -> if (LevelFinder.news(this, w)) Ratings.load(this).of(w)?.get(setup.kind)?.let { foundLevel[c] = it.value } }
        if (foundLevel.isNotEmpty()) dg.ended?.let(::showReview) } }
    /** Why this game does not count ([Ratings.whyNot]). */
    private var uncounted: String? = null
    private fun ratedLine(c: PieceColor?) = rated[c]?.let { r -> foundLevel[c]?.let { getString(R.string.rating_found, it) } ?: getString(R.string.rating_line, r.value, if (r.by > 0) "+${r.by}" else if (r.by < 0) "\u2212${-r.by}" else "0") } ?: uncounted?.let { str("rating_not_$it") }

    /** The main menu itself, not the page this game was started from (owner 2026-12-29: "it's like 3 steps in the menu"). */
    private fun goHome() {
        startActivity(android.content.Intent(this, SetupActivity::class.java).putExtra("page", "home").addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    /** "Aanpassen": the "Nieuw spel" dialog with this game's choices. */
    private fun changeSetup() {
        if (!setup.practice && (later == null || nextSetup != null)) NewGame.save(this, NewGame.from(nextSetup ?: setup, NewGame.load(this)))
        startActivity(android.content.Intent(this, SetupActivity::class.java).putExtra("page", "setup").addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    /** What the lights on the board mean, when a moment is shown there. */
    private fun lightsLine(short: Boolean = false) = dg.lesson?.let { Squares.show(getString(if (short) R.string.end_lights_short else R.string.end_lights_lesson, it.better.from, it.better.to, str("piece_the_" + it.better.piece.lowercaseChar()))) }
    private fun noLesson(r: Review, me: PieceColor?) = getString(if (setup.battle) R.string.end_no_lesson_battle else if (!r.judged) R.string.replay_working
        else if (r.winner != null && r.winner != me) R.string.replay_slipped else R.string.end_no_lesson)
    /** "Paard D5 slaat paard E7". */
    private fun moveText(m: io.github.excusemi.evo.chesscore.ChessMove): String { fun p(c: Char) = str("piece_" + c.lowercaseChar())
        return if (m.castle) getString(R.string.door_castle) else Squares.show(m.captured?.let { getString(R.string.move_takes, p(m.piece), m.from, p(it).lowercase(), m.captureSquare ?: m.to) } ?: getString(R.string.move_to, p(m.piece), m.from, m.to)) }
    private fun betterLine(m: Mistake) = getString(R.string.end_better, moveText(m.better))
    private inner class MomentWords : MomentsView.Words {
        override fun lesson(m: Mistake) = msg(m.lesson)
        override fun better(m: Mistake) = betterLine(m)
        override fun leads() = getString(R.string.end_better, "").trim() to getString(R.string.end_played, "").trim()
        override fun played(m: Mistake) = getString(R.string.end_played, moveText(m.move))
        override fun title(n: Int, of: Int) = (if (of == 1) getString(R.string.end_lesson_title) else getString(R.string.end_lesson_title_n, n, of)).uppercase()
        override fun lights(short: Boolean) = lightsLine(short)
        override fun on(m: Mistake) = dg.lesson === m
        override fun toggle(m: Mistake) { dg.showLesson(if (dg.lesson === m) null else m); refresh() }
    }
    /** No danger seen and no help used: then only the second, or it says two things at once; and "all by yourself" only after a win. Null: nothing to say. */
    private fun sumLines(r: Review, c: PieceColor): String? { val none = r.helped[c].isNullOrEmpty()
        return listOfNotNull(foundLine(r, c).takeUnless { none && r.found[c].isNullOrEmpty() }, helpedLine(r, c).takeIf { !none || r.winner == c }).ifEmpty { null }?.joinToString("\n") }
    private fun foundLine(r: Review, c: PieceColor) = r.found[c].orEmpty().size.let { n -> if (n == 0) getString(R.string.end_found_0) else resources.getQuantityString(R.plurals.end_found_n, n, n) }
    private fun helpedLine(r: Review, c: PieceColor) = r.helped[c].orEmpty().size.let { n -> if (n == 0) getString(R.string.end_helped_0) else resources.getQuantityString(R.plurals.end_helped_n, n, n) }

    /**
     * One end-of-game panel in mockup px (720 wide): how it ended, who won, plain sentences, and at most one lesson from
     * the player's own game. [viewer] in single player is the human; [compact]: one half of the two-player screen.
     */
    private fun endPanel(r: Review, viewer: PieceColor?, compact: Boolean): FrameLayout {
        val U = U21
        val me = viewer ?: PieceColor.entries.firstOrNull { !dg.isBot(it) }
        val moments = r.mistakes.filter { it.color == me }.sortedBy { it.at }; val any = moments.isNotEmpty()
        val beside = !compact && broad; var ox = if (beside) 150 else 0; val dy = if (compact || beside) -296 else if (any) -256 else -230; val low = if (any && !compact) 290 - HIGH + 26 else 0
        // A phone has less height: its rows are counted from the lower edge ([PhoneTable]), and the board gets what is left.
        val ph = if (compact || beside) null else phone
        val host = FrameLayout(this).apply { isClickable = true }
        fun at(v: View, x: Int, y: Int, w: Int, h: Int, into: FrameLayout = host, off: Int = dy) =
            into.addView(v, FrameLayout.LayoutParams(if (w > 0) U.ipx(w) else w, if (h > 0) U.ipx(h) else h).apply { leftMargin = U.ipx(x + if (into === host) ox else 0); topMargin = U.ipx(y + off) })
        fun line(t: String, size: Int, color: Int = U.BONE, bold: Boolean = false) =
            io.github.excusemi.dungeonchess.fx.ui21.kitText(this, U.px(size), color, bold).apply { text = t; gravity = Gravity.CENTER }
        val reason = when (r.reason) {
            Ev.CHECKMATE -> R.string.end_r_checkmate; Ev.RESIGN -> R.string.end_r_resign; Ev.TIMEOUT -> R.string.end_r_timeout; Ev.STALEMATE -> R.string.end_r_stalemate
            else -> R.string.end_r_draw
        }.let { if (r.winner == null) R.string.end_r_draw else it }
        // A draw: why, as large as a winner's name, and what that means in one line.
        val why = if (r.winner != null) null else when (r.reason) {
            Ev.STALEMATE -> R.string.end_d_stalemate to R.string.end_d_stalemate_why; Ev.DRAW_REPETITION -> R.string.end_d_repetition to R.string.end_d_repetition_why
            Ev.DRAW_50 -> R.string.end_d_50 to R.string.end_d_50_why; Ev.DRAW_MATERIAL -> R.string.end_d_material to R.string.end_d_material_why
            Ev.DRAW_AGREED -> R.string.end_d_agreed to R.string.end_d_agreed_why; else -> null
        }
        at(object : View(this) {
            override fun onDraw(c: android.graphics.Canvas) { U.ribbon(c, context, U.px(170), U.px(16), U.px(380), getString(reason).uppercase(), 44f) }
        }, 0, 316, 720, 96)
        val rate = if (setup.practice) "" else ratedLine(me)
        var said = rate
        dg.opening?.takeUnless { setup.practice && (compact || ph != null || beside) }?.let { o -> val t = getString(R.string.msg_opening, Openings.word(this, if (o.plain) o.name else o.family))
            if (!compact && !beside && ph == null) at(line(t, 30, U.BONE, bold = true).apply { contentDescription = "end_opening" }, 40, -dy + 18, 640, 40) else if (rate != null) said = "$t. $rate" else at(line(t, 28, U.BONE, bold = true).apply { contentDescription = "end_opening" }, 40, 500, 640, 40) }
        val who = r.winner?.let { setup.winsLine(it == PieceColor.WHITE) { k -> str(k) } } ?: getString(why?.first ?: R.string.end_draw_big)
        at(io.github.excusemi.dungeonchess.fx.ui21.Engraved(this, who.uppercase(), 80f, io.github.excusemi.dungeonchess.fx.ui21.Painted.CREAM), 40, if (why != null) 398 else if (rate == null) 424 else 398, 640, 100)
        why?.let { at(line(getString(it.second), if (rate == null) 32 else 28, U.BONE, bold = true).apply { contentDescription = "draw_why" }, 20, if (rate == null) 492 else 476, 680, if (rate == null) 46 else 36) }
        val counted = me in rated
        if (setup.practice) at(practicePlate(), 200, (if (why == null) 496 else 512) - (if (compact) 14 else 0), 320, if (compact) 54 else 60)
        said?.takeIf { it.isNotEmpty() }?.let { at(line(it, if (it != rate) 24 else if (!counted) 30 else if (me in foundLevel) 34 else if (why == null) 44 else 36, U.BONE, bold = true).apply { contentDescription = "rating" }, 20, if (why == null) 490 else 510, 680, if (why == null) 60 else 44) }
        val help = me != null && setup[me == PieceColor.WHITE].help.let { it.cards || it.threats != ThreatHelp.OFF }
        // Beat Maia: an offer, never automatic.
        val up = if (compact || setup.practice) null else me?.takeIf { it == r.winner && dg.isBot(it.opposite) }?.let { c -> setup[c.opposite == PieceColor.WHITE].elo }?.let { MaiaLevel.step(it, 1) }

        // The moments to remember, each on a small board; or one sentence that there are none.
        val board = if (compact || beside) MomentsView.COMPACT else minOf(if (up != null) 524 else 640, ph?.endBoard(up != null) ?: 640)
        val card: FrameLayout = if (any) MomentsView(this, moments, moments.indexOf(moments.maxByOrNull { it.drop }), me == PieceColor.BLACK, compact || beside, board, MomentWords(), if (compact || setup.twoHumans) null else object : MomentsView.Ask {
            override fun open(m: Mistake) = m.n > 0 && "$gameId ${m.n}" !in ReplayActivity.seen
            override fun go(m: Mistake) = ReplayActivity.open(this@GameActivity, gameId, at = m.n) }).also { v ->
            lessonUi += { v.refresh() }
            v.post { qaLog(if (viewer == null || !compact) "review" else "review ${viewer.name.lowercase()}", v) }
        } else FrameLayout(this).apply { background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable() }
        if (!any) at(line(noLesson(r, me), if (compact) 32 else 40, U.BONE, bold = true), 24, 20, (if (compact) 330 else 680) - 48, if (compact) 200 else 110, card, 0)

        // Setting up for the next game, over the lesson: from the button, or as soon as the pieces go back.
        val help21 = FrameLayout(this).apply { background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(); isClickable = true; visibility = View.GONE }
        val pieces = SetPiecesView(this, if (compact || beside) 130 else 250, if (compact) 30 else if (beside) 40 else 48)
        help21.addView(pieces, FrameLayout.LayoutParams(U.ipx(if (compact) 300 else 620), -1, Gravity.CENTER_HORIZONTAL).apply { bottomMargin = U.ipx(if (compact || beside) 110 else 130) })
        help21.addView(io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.set_pieces_back), labelSize = if (compact) 33f else 38f).apply {
            plain = true; contentDescription = "set_pieces_back"; setOnClickListener { dg.setPieces(on = false); refresh() }
        }, FrameLayout.LayoutParams(-1, U.ipx(if (compact || beside) 84 else 100), Gravity.BOTTOM).apply { setMargins(U.ipx(16), 0, U.ipx(16), U.ipx(16)) })
        endGuides += { val g = dg.guide; help21.show(g != null, View.GONE); if (g != null) pieces.show(g.step) }
        fun key(kind: io.github.excusemi.dungeonchess.fx.ui21.Key.Kind, label: Int, size: Float, desc: String, go: () -> Unit) =
            io.github.excusemi.dungeonchess.fx.ui21.Key(this, kind, getString(label), labelSize = size).apply { plain = kind != io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD; contentDescription = desc; setOnClickListener { go() } }
        val hides = (nextSetup ?: later ?: setup).let { it.battle && offer(it) != it }
        val again = key(io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.GOLD, if (hides) R.string.end_rematch_allies else R.string.end_rematch, if (!compact) 72f else if (any) 46f else 38f, "rematch") { fx.onEvent(GameEvent(Ev.REMATCH)); offer(nextSetup ?: later ?: setup).let { s -> again(if (s.twoHumans) s.swapped() else s.rematch(rnd)) } }
        // Two players change sides by themselves, and the key says so.
        (nextSetup ?: later ?: setup).let { s -> if (s.twoHumans && !setup.practice) again.caption = getString(R.string.end_sides, s.nameOf(this, false, true)) }
        val change = key(io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, R.string.end_new, 30f / 0.85f, "change") { changeSetup() }
        val home = key(io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, R.string.end_home, 30f / 0.85f, "home") { goHome() }
        // Part of the lesson, not of what comes next.
        val look = io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.look_back), "graph", labelSize = if (compact) 33f else 38f, iconSize = if (compact) 46f else 60f).apply { this.beside = true; plain = true; contentDescription = "look_back"; setOnClickListener { ReplayActivity.open(this@GameActivity, gameId) } }
        if (compact) BackKey.add(host) { sheets.back() }
        val sums = if (me != null && help) sumLines(r, me) else null
        fun stronger(up: Int) = io.github.excusemi.dungeonchess.fx.ui21.Key(this, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, getString(R.string.end_stronger), labelSize = 36f).apply {
            contentDescription = "stronger"
            setOnClickListener {
                val on = nextSetup == null
                nextSetup = if (!on) null else (later ?: setup).let { n -> if (n.white.kind == PlayerKind.MAIA) n.copy(white = n.white.copy(elo = up)) else if (n.black.kind == PlayerKind.MAIA) n.copy(black = n.black.copy(elo = up)) else n }
                // Remembered for the dialog as well.
                NewGame.save(this@GameActivity, NewGame.load(this@GameActivity).copy(level = if (on) up else setup[!dg.isBot(PieceColor.BLACK)].elo))
                label = if (on) getString(R.string.end_stronger_set, MaiaLevel.label(this@GameActivity, up)) else getString(R.string.end_stronger)
                held = on; invalidate()
            }
        }
        if (compact) {
            if (any) {
                at(card, 20, 552, 680, MomentsView.COMPACT_HEIGHT)
                at(look, 20, 1004, 680, 66); at(again, 20, 1076, 680, 102); at(change, 20, 1184, 335, 66); at(home, 365, 1184, 335, 66)
                at(help21, 20, 552, 680, MomentsView.COMPACT_HEIGHT); return host
            }
            at(card, 20, 540, 330, 240)
            at(look, 20, 796, 330, 84); at(again, 370, 540, 330, 110); at(change, 370, 658, 330, 84); at(home, 370, 748, 330, 84)
            if (sums != null) at(line(sums, 28), 370, 850, 330, 136)
            at(help21, 20, 540, 330, 564)
        } else if (beside) {
            // Left how it ended and what comes next, right the moments.
            if (sums != null) at(line(sums, 30, bold = true), 20, 280, 680, 120, off = 0)
            up?.let { at(stronger(it), 60, 412, 600, 80, off = 0) }
            at(again, 20, 504, 680, 112, off = 0); at(change, 20, 626, 335, 80, off = 0); at(home, 365, 626, 335, 80, off = 0)
            ox = 990
            if (any) at(card, 20, 90, 680, MomentsView.COMPACT_HEIGHT, off = 0) else at(card, 20, 230, 680, 150, off = 0)
            at(look, 20, if (any) 550 else 394, 680, 92, off = 0); at(help21, 20, 90, 680, MomentsView.COMPACT_HEIGHT, off = 0)
        } else {
            if (sums != null && !any) at(FrameLayout(this).apply {
                background = io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable(); addView(line(sums, 31, bold = true).apply { setPadding(U.ipx(16), 0, U.ipx(16), 0) }, FrameLayout.LayoutParams(-1, -1))
            }, 20, 548, 680, 140)
            if (any) at(card, 20, 556, 680, MomentsView.height(board)) else at(card, 20, if (sums != null) 706 else 560, 680, 150)
            /** [v] in row [n] from the lower edge on a phone, else at [y]. */
            fun row(v: View, x: Int, y: Int, w: Int, h: Int, n: Int) = if (ph == null) at(v, x, y, w, h) else ph.endRow(n).let { b -> at(v, x, b.y - ph.endTop, w, b.h, off = 0) }
            if (up != null) row(stronger(up), 60, 1446 + low, 600, 92, if (any) 3 else 2)
            (if (any) row(look, 20, (if (up != null) 1300 else 1420) + low, 680, 96, 2) else at(look, 20, if (sums != null) 874 else 728, 680, 96)); row(again, 20, 1552 + low, 680, 150, 1); row(change, 20, 1724 + low, 330, 104, 0); row(home, 370, 1724 + low, 330, 104, 0)
            if (any) at(help21, 20, 556, 680, MomentsView.height(board)) else at(help21, 20, 548, 680, if (ph == null) 836 else ph.endRow(1).y - ph.endTop - 548 - dy - 10)
        }
        return host
    }

    private fun showReview(r: Review) {
        lessonUi.clear(); endGuides.clear()
        reviewPanel?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        if (tray21 != null) { showReview21(r); return }
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding((20 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt())
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 16 * dp; setColor(0xF0211D26.toInt()); setStroke((2 * dp).toInt(), 0xFFE8B54A.toInt()) }
        }
        scroll.addView(box)
        fun tx(path: String, vararg a: Pair<String, String>) = Texts.pick(this, path, *a)
        fun t(text: String, size: Float, color: Int = 0xFFF2EEE6.toInt(), font: Boolean = false, into: LinearLayout = box) = into.addView(TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
            if (font) typeface = resources.getFont(R.font.cinzel)
        })
        // 1. Result line: who and how ("Wit wint met schaakmat").
        val who = when (r.winner) { null -> tx("ui.review.result_draw") ?: getString(R.string.end_draw)
            PieceColor.WHITE -> tx("ui.review.result_white_wins") ?: won(PieceColor.WHITE)
            PieceColor.BLACK -> tx("ui.review.result_black_wins") ?: won(PieceColor.BLACK) }
        val how = when (r.reason) {
            Ev.CHECKMATE -> tx("ui.review.result_by_checkmate"); Ev.RESIGN -> tx("ui.review.result_by_resign"); Ev.TIMEOUT -> tx("ui.review.result_by_timeout")
            Ev.STALEMATE -> tx("ui.review.result_stalemate"); Ev.DRAW_REPETITION -> tx("ui.review.result_repetition"); Ev.DRAW_50 -> tx("ui.review.result_50")
            Ev.DRAW_MATERIAL -> tx("ui.review.result_material"); Ev.DRAW_AGREED -> tx("ui.review.result_agreed");
            else -> null } ?: str("msg_end_" + r.reason)
        t("$who, $how", 26f, 0xFFE8B54A.toInt(), font = true)
        // 2. Plain sentences and one lesson per human, from that player's own game.
        for (c in PieceColor.entries.filter { !dg.isBot(it) }) {
            if (setup.twoHumans) t(sideName(c), 18f, 0xFFFFE6A8.toInt(), font = true)
            if (setup[c == PieceColor.WHITE].help.let { it.cards || it.threats != ThreatHelp.OFF }) sumLines(r, c)?.let { t(it, 17f) }
            val m = r.mistakes.firstOrNull { it.color == c }
            if (m == null) { t(noLesson(r, c), 17f); continue }
            t(msg(m.lesson) + "\n" + betterLine(m), 17f)
            box.addView(DungeonButton(this, getString(R.string.end_show), sizeSp = 15f).apply { contentDescription = "show_on_board"; setOnClickListener { dg.showLesson(if (dg.lesson === m) null else m); refresh() } },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * dp).toInt() })
        }
        // 3. What the lights on the board mean now.
        val lights = TextView(this).apply { text = lightsLine() ?: ""; textSize = 15f; setTextColor(0xFFB8A8D0.toInt()); setPadding(0, (8 * dp).toInt(), 0, 0) }
        lessonUi += { lights.text = lightsLine() ?: "" }
        box.addView(lights)
        // 5. Keys: gold "Nog een keer" full width; "Kleuren wisselen" and "Naar het begin" half width.
        box.addView(DungeonButton(this, tx("ui.review.rematch") ?: getString(R.string.rematch), DungeonButton.Kind.PRIMARY, DungeonButton.ICON_PLAY, 18f).apply {
            contentDescription = "rematch"; setOnClickListener { fx.onEvent(GameEvent(Ev.REMATCH)); again(offer(setup)) }
        }, LinearLayout.LayoutParams(-1, (64 * dp).toInt()).apply { topMargin = (8 * dp).toInt() })
        val row = LinearLayout(this)
        row.addView(DungeonButton(this, tx("ui.review.rematch_swap") ?: getString(R.string.rematch), sizeSp = 15f).apply {
            contentDescription = "swap"; setOnClickListener { fx.onEvent(GameEvent(Ev.REMATCH)); again(offer(setup).swapped()) }
        }, LinearLayout.LayoutParams(0, (56 * dp).toInt(), 1f))
        row.addView(DungeonButton(this, tx("ui.review.home") ?: getString(R.string.close), sizeSp = 15f).apply { contentDescription = "home"; setOnClickListener { goHome() } },
            LinearLayout.LayoutParams(0, (56 * dp).toInt(), 1f).apply { marginStart = (8 * dp).toInt() })
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * dp).toInt() })
        reviewPanel = scroll
        // In the rail when there is one: the board stays free to show the mistake.
        val rf = railFrame
        if (rf != null) rf.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        else stage.addView(scroll, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins((12 * dp).toInt(), 0, (12 * dp).toInt(), (12 * dp).toInt()) })
        refresh()
    }
}
