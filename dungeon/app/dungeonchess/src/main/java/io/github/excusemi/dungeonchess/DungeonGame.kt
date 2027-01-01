package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.Mark as CardMark
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.CardMoves
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.Freestyle
import io.github.excusemi.evo.chesscore.STANDARD_START_FEN
import io.github.excusemi.evo.chesscore.GameEndReason
import io.github.excusemi.evo.chesscore.GameNotation
import io.github.excusemi.evo.chesscore.GameResult
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.OtbConfig
import io.github.excusemi.evo.chesscore.OtbEvent
import io.github.excusemi.evo.chesscore.OtbGame
import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.PieceKind
import io.github.excusemi.evo.chesscore.PlayedMove
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.gameEnd
import io.github.excusemi.evo.chesscore.pieceColor
import kotlin.math.abs
import kotlin.random.Random

/** A text for the screen: [key] names a string resource "msg_<key>", [args] fill it. */
data class Msg(val key: String, val args: List<Any>) {
    constructor(key: String, vararg a: Any) : this(key, a.toList())
    fun save(): org.json.JSONObject = org.json.JSONObject().put("key", key).put("args", org.json.JSONArray(args.map { a ->
        when (a) { is Int, is String -> a; is Pieces -> org.json.JSONObject().put("dots", a.dots).put("bare", a.bare).put("more", a.more).put("list", org.json.JSONArray(a.list.map { (p, sq) -> "$p$sq" })); is Msg -> a.save(); else -> a.toString() } }))
    companion object {
        fun of(o: org.json.JSONObject): Msg = Msg(o.getString("key"), o.optJSONArray("args")?.let { l -> (0 until l.length()).map { i ->
            when (val a = l.get(i)) { is org.json.JSONObject -> if (a.has("key")) of(a) else Pieces(a.getJSONArray("list").let { p -> (0 until p.length()).map { p.getString(it) } }.map { it[0] to it.drop(1) }, a.optBoolean("dots"), a.optBoolean("bare"), a.optInt("more")); else -> a } } } ?: emptyList())
    }
}

/** What the controller needs from the screen. All calls on the main thread. */
interface Host {
    /** The name of the app, for the PGN. */
    val appName: String
    fun now(): Long
    fun post(delayMs: Long, block: () -> Unit)
    fun background(block: () -> Unit)
    /** Short work off the screen's thread that must not wait for Maia: what the cards can say. */
    fun check(block: () -> Unit) = background(block)
    /** What the side to move may expect after each of its moves, by a program that calculates; not on the screen's thread. Null: there is none here. */
    fun worth(p: ChessPosition, nodes: Int = 400_000): Map<String, Float>? = null
    /** What the best move and [m] are worth; not on the screen's thread. Null: nobody here who can say it. */
    fun compare(p: ChessPosition, m: ChessMove, nodes: Int): Pair<Float, Float>? = worth(p, nodes)?.takeIf { it.size == p.legalMoves.size }?.let { w -> w[m.uci]?.let { w.values.max() to it } }
    /** What can be won and lost now, for [side]; not on the screen's thread. Null: nobody here who can say it. */
    fun loose(p: ChessPosition, side: PieceColor): Loose.Seen? = null
    /** How long the "opponent" or the "shield" thought, for the log. */
    fun took(what: String, ms: Long) {}
    fun changed()
    fun fx(): GameFx
    /** Maia's move is on the LEDs (the automation hook moves the emulator's pieces). */
    fun botMoveShown(uci: String) {}
    fun gameOver(review: Review) {}
    /** Every event, before the effects get it. */
    fun event(e: GameEvent) {}
    /** What the file of the game calls an opponent of this strength. */
    fun opponent(elo: Int): String = "Opponent ($elo)"
    fun saveGame(pgn: String, log: String) {}
    /** Something was decided that may not be done over: save the game now. */
    fun keep() {}
    /** An offer or a menu is open on the screen: no reactions now. */
    fun prompting(): Boolean = false
}

/** An arrow or highlight on the screen board (and the LEDs). */
data class Mark(val from: String?, val to: String, val color: Int)

/** One mistake with a [lesson] a child can read, and the [better] move the board can show on request. */
data class Mistake(val color: PieceColor, val move: ChessMove, val better: ChessMove, val drop: Float, val lesson: Msg, val fenBefore: String, /** Its place in the [Replay], 0: not from there. */ val n: Int = 0) {
    /** Where in the game, also when it was continued in between. */
    val at get() = fenBefore.split(' ').let { (it.getOrNull(5)?.toIntOrNull() ?: 1) * 2 + (if (it[1] == "b") 1 else 0) }
    /** The square the sentence is about, when it is not one of the two moves. */
    val about get() = if (lesson.key == "lesson_alone" || lesson.key == "lesson_cheap") (lesson.args.getOrNull(2) as? String)?.takeIf { it != move.to } else null
}

data class Review(val result: String, val reason: String, val winner: PieceColor?, val mistakes: List<Mistake>, val found: Map<PieceColor, List<String>>, val helped: Map<PieceColor, List<String>>, /** Whose fox still waited. */ val asleep: List<PieceColor> = emptyList(), /** [mistakes] is known; until then nothing is said about them. */ val judged: Boolean = false)

/** Colours for the LEDs and the screen, from the one [Status] table. */
object Colors {
    val BOT = Status.BOT_MOVE.color
    val ATTACKER = Status.ATTACKER.color
    val HANGING = Status.THREAT_RED.color
    val KING = Status.OWN_KING.color
    val LOWER = Status.THREAT_LOWER.color
    val HINT_FROM = Status.HINT_PIECE.color
    val HINT_TO = Status.HINT_MOVE.color
    val REGION = Status.DANGER_AREA.color
    val GUARD = Status.GUARD.color
    val BETTER = Status.REVIEW_BETTER.color
    /** Attackers in order, the most dangerous first: purple, cyan, yellow. */
    val ATTACKERS = listOf(Status.ATTACKER, Status.ATTACKER_2, Status.ATTACKER_3).map { it.color }
    fun attacker(n: Int) = ATTACKERS[n.coerceIn(0, 2)]
    /** Stable Boy: sleeping piece [n], and the squares it can go to: the attackers' colours. */
    fun sleeper(n: Int) = listOf(Status.SLEEPER, Status.SLEEPER_2, Status.SLEEPER_3)[n.coerceIn(0, 2)].color
    /** Three Choices: the colour of the [n]th move, on the board and on its sign. */
    fun door(n: Int) = listOf(Status.DOOR, Status.DOOR_2, Status.DOOR_3)[n.coerceIn(0, 2)].color
    fun wake(n: Int) = listOf(Status.WAKE, Status.WAKE_2, Status.WAKE_3)[n.coerceIn(0, 2)].color
    /** The dots before pieces in a text. */
    val DOTS get() = ATTACKERS
    /** The squares attacker [n] aims at. */
    fun area(n: Int) = listOf(Status.DANGER_AREA, Status.AREA_2, Status.AREA_3)[n.coerceIn(0, 2)].color
}

/**
 * Dungeon Chess over the board: chesscore's [OtbGame] plus players (human or Maia), help per side
 * (threat sense, blunder guard, hint cards, eval bar), missions and the event stream for [GameFx].
 */
/** Events emitted elsewhere that also count for missions. */
private val MISSION_EVENTS = setOf(Ev.FIRST_BLOOD, Ev.BLUNDER_GUARD_FIRE, Ev.THREAT_FOUND_SELF)

class DungeonGame(setup: GameSetup, val rules: Rules, private val engine: Engine, private val host: Host, private val rnd: Random = Random.Default) {
    var setup = setup; private set
    /** The bar can be changed while playing. */
    fun setBar(m: EvalMode) { setup = setup.withBar(m) }
    /** Settings that work at once in a running game ([GameSetup.live]). */
    fun change(s: GameSetup) { setup = s; level = minOf(level, maiaElo(s)) }
    private fun maiaElo(s: GameSetup) = (if (s.white.kind == PlayerKind.MAIA) s.white else s.black).elo
    /** What Maia counts as for the rating: the lowest level she had in this game. */
    var level = maiaElo(setup)
        private set
    /** A move was taken back with the key, not by a card: this game does not count for the rating. */
    var tookBack = false
        private set
    val game = OtbGame(OtbConfig(startFen = if (setup.freestyle) Freestyle.fen(setup.row) else STANDARD_START_FEN, allowFlip = false, autoFlip = false, showLastMove = false, coach = false, flashPeriodMs = Long.MAX_VALUE, startSignalMs = 0 /* the wave says it */, palette = Status.palette, battle = setup.battle))
    private val deck = Deck(rules, setup.hourglass, rnd, setup.battle, setup.twoHumans)
    val hands = PieceColor.entries.associateWith { c -> Hand(setup[c == PieceColor.WHITE].help, rules).also { it.versions += Hand.versions(setup[c == PieceColor.WHITE].versions) } }
    val missions = mutableMapOf<PieceColor, Mission>()
    /** Missions from the texts file (set by the screen before [start]). */
    var missionPool: List<MissionDef> = emptyList(); set(v) { field = if (rules.missions) v else emptyList() }
    /** Test/demo hook: White's starting hand instead of a random deal. */
    var forcedHand: List<CardType>? = null
    var forcedHandBlack: List<CardType>? = null
    /** Demo hook: Maia plays its first affordable card on its first move (to show the ghost hand). */
    var botDemo = false
    private val guardsUsed = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    private val shieldLeft = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    /** Marching Orders: own turns left, and the first squares that paid already. */
    /** Which moves (by ply) took a turn off a card that lies on the table: a move that is taken back gives it back. */
    private val spent = mutableSetOf<Pair<CardType, Int>>()
    private val marchLeft = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    /** The first square that paid, per move (by ply): taken back it has not paid. */
    private val marchPaid = mutableMapOf<Int, String>()
    private val marched = mutableMapOf(PieceColor.WHITE to mutableSetOf<String>(), PieceColor.BLACK to mutableSetOf())
    /** Payday: own turns left, what this one brought in so far, and per move (by ply) the gems it paid: a move that is taken back gives them back. */
    private val payLeft = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    private val payGot = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    private val paid = mutableMapOf<Int, Int>()
    /** Pick a Card: the three on the table for [Pick.side], until one is chosen; per side the two that stay away for some draws; what lay there, by ply. */
    private class Pick(val cards: List<CardType>, /** So many may still be chosen. */ val left: Int = 1)
    private val picks = mutableMapOf<PieceColor, Pick>()
    private val rest = mutableMapOf<PieceColor, Pair<List<CardType>, Int>>()
    private val offers = mutableMapOf<String, List<CardType>>()
    /** Bigger Pouch: own moves made when the first one was played; every second own turn from there brings one gem more. */
    private val pouched = mutableMapOf<PieceColor, Int>()
    private val captureStreak = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    /** Highest own-move number already rewarded per side. */
    private val rewarded = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    private var freshMove = true
    private val kingMoves = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    private val onceFlags = mutableSetOf<String>()
    private val favours = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    private val found = mutableMapOf(PieceColor.WHITE to mutableListOf<String>(), PieceColor.BLACK to mutableListOf())
    private val helped = mutableMapOf(PieceColor.WHITE to mutableListOf<String>(), PieceColor.BLACK to mutableListOf())
    /** Analysis at [Rules.evalElo] of the position after each ply; index 0 = start position. */
    private val evals = mutableListOf<Analysis?>()
    val clockMs = mutableMapOf(PieceColor.WHITE to setup.minutes(true) * 60_000L, PieceColor.BLACK to setup.minutes(false) * 60_000L)
    /** The moves that gave seconds back. */
    private val ticked = HashSet<Int>()
    private var clockAt = -1L
    private val log = StringBuilder(); private var logged: String? = null
    private var epoch = 0

    var status: Msg = Msg("setup")
        private set
    /** One-line idea or hint text under the status. */
    var detail: Msg? = null
        private set

    /** What a card, a throw or a refusal has to say to [side], on that player's own plaque (0.4). */
    class Note(val msg: Msg, val side: PieceColor, val until: Long)
    var note: Note? = null; private set
    fun noteFor(side: PieceColor, now: Long): Msg? = note?.takeIf { it.side == side && now < it.until }?.msg
    private fun say(side: PieceColor, msg: Msg, ms: Long = 6000) { detail = msg; note = Note(msg, side, if (ms < 0) Long.MAX_VALUE else host.now() + ms) }

    /** The side whose card is landing or whose d20 rolls: nothing else can be played. */
    var rolling: PieceColor? = null
        private set
    /** The d20 is due or rolling (not a card that works at once). */
    var throwing = false
        private set
    /** Rewards earned ("mission", "capture"), paid at the start of that side's next turn. */
    private val loot = PieceColor.entries.associateWith { ArrayDeque<String>() }
    private val lootCaptures = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    /** Own-move number of the last card dealt at the start of a turn. */
    private val drawnAt = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    /** The cards that come first, in this order ([Rules.firstCards]). */
    private val ahead = PieceColor.entries.associateWith { ArrayDeque<CardType>() }
    private var lastMoveAt = 0L
    /** The light that runs along the last move, or along the move Maia asks for. */
    private var trail: Trail? = null
    fun trailing(now: Long) = trail?.running(now) == true || wayShown?.running(now) == true || openDoors(now).let { it.isNotEmpty() && DoorLights.running(doors!!.moves, it, doorAge(now), all = true) } || page != null && pageAt >= 0 && pageNow()?.let { p -> openPage(p).let { it.isNotEmpty() && DoorLights.running(p.moves, it, now - pageAt) } } == true
    /** The move of the other side that the hands have to do, and the one on the lights now (also half of the player's own castling). */
    private var way: Way? = null
    private var wayShown: Way? = null
    private var ownWay: Pair<String, Way?>? = null
    private var gold: Pair<List<Int>, Long>? = null

    /** What the hands are in the middle of, or null; not when something else stands on the board. */
    private fun handsWay(now: Long): Way? {
        if (question != null || ended != null || fight != null || game.landing != null || game.choosing || game.phase != OtbPhase.PLAYING || game.setupDifferences.isNotEmpty()) return null
        val placement = game.boardRead ?: return null; val have = BoardFen.expand(placement) ?: return null
        val e = expected
        rookFirst(placement, have, now)?.let { return it }
        if (e != null) return way?.takeIf { it.move.uci == e.second.uci && (it.inside(have) || game.midway(now)) }
        if (isBot(sideToMove)) return null
        val m = underway()?.takeIf { it.castle } ?: return null
        return own(placement) { Way(m, game.position.board, now) }
    }
    private fun own(placement: String, make: () -> Way?): Way? { val key = placement + game.position.fen; return (ownWay?.takeIf { it.first == key } ?: (key to make()).also { ownWay = it }).second }
    /** The player castles rook first and waited: that was read as a rook move, and now the king is in the hand. */
    private fun rookFirst(placement: String, have: CharArray, now: Long): Way? {
        val last = game.moves.lastOrNull()?.takeIf { it.move.card == null && !it.move.castle && it.move.piece.lowercaseChar() in "rk" && !isBot(it.color) } ?: return null
        val m = last.move; val board = game.position.board; val up = (0 until 64).filter { have[it] != board[it] }.singleOrNull()?.takeIf { have[it] == ' ' }?.let(BoardFen::square) ?: return null
        val rook = m.piece.lowercaseChar() == 'r'
        // In Freestyle the king may also have gone first, by a move he could make alone.
        return own(placement) { val was = ChessPosition.fromFen(last.fenBefore); was.legalMoves.firstOrNull { it.castle && if (rook) it.rookFrom == m.from && it.rookTo == m.to && it.from == up else it.to == m.to && it.rookFrom == up }?.let { Way(it, was.board, now) } }
    }
    private fun underWay(now: Long) = handsWay(now)?.let { w -> game.boardRead?.let { BoardFen.expand(it) }?.let(w::begun) } == true
    var marks: List<Mark> = emptyList()
        private set
    /** White's expected score for the eval bar, or null. */
    var evalWhite: Float? = null
        private set
    var ended: Review? = null
        private set
    var dangerCount = 0
        private set

    // Turn state
    private var turnStart = 0L
    private var lifted = false
    private var dangers: List<Danger> = emptyList()
    private var reveal = 0
    /** The back row of [side] lights up red once, from [from] on (-1: as soon as the light of the last move is out). */
    private class Alarm(val side: PieceColor, var from: Long = -1)
    private var alarm: Alarm? = null
    /** What was in danger at each side's last turn, and the positions that were already looked at: no second alarm for those. */
    private val inDanger = mutableMapOf<PieceColor, Set<String>>()
    private val lookedAt = mutableSetOf<String>()
    private var expected: Pair<PieceColor, ChessMove>? = null
    /** A move is shown and has to come on the board first. */
    val expecting get() = expected != null
    private var expectedForced = false
    private var mismatchSince: Long? = null
    private var guardSquare: String? = null
    /** The piece the warning is about: the one that would be taken, else the one just moved. */
    private var guardLight: String? = null
    private var takebacksAllowed = 0
    private var evalShowUntil = 0L
    private var lastSetupLeft = -1
    /** The line of the turn while pieces are asked for in a game that was on already. */
    private var lineBefore: Msg? = null
    /** The move is made and still being looked at: it may yet be asked about. */
    val looking get() = pendingTurn || guardSquare != null
    private var pendingTurn = false
        set(v) { field = v; if (v) pendingSince = host.now() }
    private var pendingSince = 0L
    /** When Maia's turn started thinking (watchdog), 0 when not waiting on Maia. */
    private var botWaitSince = 0L
    private val fallback = FallbackEngine(rnd)

    /** Maia, or the simple fallback engine if the network fails (code review 13). */
    private fun analyzeSafe(pos: ChessPosition, elo: Int, oppoElo: Int = elo): Analysis =
        runCatching { engine.analyze(pos, elo, oppoElo) }.getOrElse { android.util.Log.e("Dungeon", "engine failed, fallback", it); fallback.analyze(pos, elo, oppoElo) }

    /** Watchdog: a bot turn or a guard check that made no progress gets unstuck with a fallback move or the next turn. */
    private fun watchdog(now: Long) {
        if (ended != null || game.phase != OtbPhase.PLAYING) return
        if (pendingTurn && now - pendingSince > 15_000) { android.util.Log.w("Dungeon", "watchdog: guard check stuck"); startTurn(now); return }
        val side = sideToMove
        if (isBot(side) && expected == null && fight == null && botWaitSince > 0 && now - botWaitSince > 25_000) {
            android.util.Log.w("Dungeon", "watchdog: bot turn stuck, fallback move")
            botWaitSince = 0
            epoch++  // drop a late answer from the stuck turn
            fallback.analyze(game.position, player(side).elo).sample(rnd)?.let { if (setup.battle && it.captured != null && !game.position.inCheck && game.startFight(it.uci)) openFight(it) else expectBot(side, it) }
        }
    }
    private var longThinkSent = 0
    private var idleJiggled = false

    /** The side that gets help and is never the target of a negative moment: Learner's weaker side, else a human with cards. */
    fun isHelped(side: PieceColor): Boolean {
        val strong = rules.learnerStrongSide(setup)
        return if (strong != null) (side == PieceColor.WHITE) != strong else !isBot(side) && player(side).help.cards
    }

    val sideToMove get() = game.sideToMove
    fun player(c: PieceColor) = setup[c == PieceColor.WHITE]
    fun isBot(c: PieceColor) = player(c).kind == PlayerKind.MAIA
    /** Which of two brothers plays, or made the last move; null without them. A move that is only tried does not count yet. */
    val turn: Int? get() = setup.turn(pliesPlayed - if (tail() != null) 1 else 0)
    private var turnAt = -1
    fun ownMoves(c: PieceColor) = game.moves.count { it.color == c }
    /** For the missions ("before move 10") and the next card: with the moves from before the game was left. */
    private fun missionMove(c: PieceColor) = ownMoves(c) + (restored?.optJSONObject(c.name)?.optInt("moves") ?: 0)
    val guardPrompt get() = guardSquare != null

    /**
     * The purple question state (BUILD-SPEC 3). While open a lift is an answer; back on its own square ends it (never a
     * move); a move made anyway is taken back ("Eerst terugzetten"). [answered] waits for the piece to come back.
     */
    class Question(val side: PieceColor) { var wrong = 0; var answered: String? = null; var done = false }
    var question: Question? = null
        private set

    private fun emit(id: String, side: PieceColor? = null, vararg data: Pair<String, Any?>) {
        val e = GameEvent(id, side, data.toMap())
        log.append(host.now()).append(" # ").append(e).append('\n')
        host.event(e)
        host.fx().onEvent(e)
        if (firstRun != null) firstOnEvent(id, side)
        if (side != null && id in MISSION_EVENTS) missionFeed(side, MEvent(id))
    }

    private fun once(key: String) = onceFlags.add(key)

    // ------------------------------------------------------------------ input

    fun onPlacement(placement: String, now: Long) {
        // Only what changed: the board repeats itself ten times a second, also when nobody plays.
        if (placement != logged) { logged = placement; log.append(now).append(' ').append(placement).append('\n') }
        if (joining && !joins(placement, now)) { host.changed(); return }
        if (strange(placement, now)) { host.changed(); return }
        // After the end (mate, resign, draw, time) the board is no longer read: clearing it must not reopen the game
        // or flash illegal moves (code review 5).
        if (ended != null) { putBack(placement, now); return }
        if (game.phase == OtbPhase.SETUP) (guide ?: SetupGuide(game.wanted).also { guide = it }).read(placement, now)
        oneGo()
        handle(game.onBoardFen(placement, now), now)
        liftAnswer(now)
        pickPiece()
        promotionBoard(now)
        if (game.phase == OtbPhase.SETUP || game.setupDifferences.isNotEmpty()) setupProgress()
        host.changed()
    }

    /** Help with setting up the pieces: before the start, and after the end from the first pieces put back or [setPieces]. */
    var guide: SetupGuide? = null; private set
    private var happyAt = -1L
    private var endHome = -1
    private var lastEnd: String? = null

    /** After the end: the pieces go back to the start position for the next game. Nothing starts by itself. */
    private fun putBack(placement: String, now: Long) {
        val p = BoardFen.boardOnly(placement); val b = BoardFen.expand(p) ?: return
        val again = p == lastEnd; lastEnd = p
        val g = guide
        if (g == null) {
            // Three more pieces at home than when it ended: somebody is setting up.
            val goal = BoardFen.expand(SetupGuide.START)!!
            val home = (0 until 64).count { goal[it] != ' ' && b[it] == goal[it] }
            if (!again) return
            if (endHome < 0) endHome = BoardFen.expand(game.position.placement)!!.let { e -> (0 until 64).count { goal[it] != ' ' && e[it] == goal[it] } }
            // Pieces taken away count down: from an empty board the first three are enough.
            if (home < endHome) endHome = home
            if (home < endHome + 3) return
            setPieces(now)
        }
        val was = guide!!.step
        guide!!.read(placement, now)
        val s = guide!!.step
        if (s.done && !was.done) { lesson = null; emit(Ev.SETUP_DONE) }
        else if (!s.done && was.kind != null && s.left < was.left && s.kind == was.kind) emit(Ev.SETUP_PROGRESS, null, "left" to s.left)
        host.changed()
    }

    /** The button "Stukken klaarzetten" on the end screen; [on] false: back to the result. */
    fun setPieces(now: Long = host.now(), on: Boolean = true) {
        // The next start of Freestyle is not known yet.
        if (ended == null || setup.freestyle && on) return
        lesson = null; marks = emptyList()
        guide = if (on) SetupGuide().also { g -> lastEnd?.let { g.read(it, now); g.read(it, now) } } else null
        if (!on) endHome = 64
        host.changed()
    }

    // A game that goes on (V062, "The game screen starts over"): it is there at once; the board is read behind it.
    /** The game stands on the screen, but the board was not read yet: no clock, no reminders. */
    var joining = false; private set
    private var begun = false
    private var otherAt = -1L; private var other: String? = null
    /** Shows a restored game without waiting for the board. */
    fun goOn(now: Long) { if (restored == null || restored!!.optBoolean("back") /* after a miss the pieces go back first */ || begun || game.phase != OtbPhase.SETUP) return; joining = true; handle(game.goOn(), now); host.changed() }
    /** True when the board belongs to the game. Something else has to stand still for 2 s (an empty board 5 s) before pieces are asked for. */
    private fun joins(p: String, now: Long): Boolean {
        val b = BoardFen.boardOnly(p)
        if (game.follows(b)) { joining = false; seen = b; skipTime(now, now - joinedAt); botJoins(now); return true }
        if (b != other) { other = b; otherAt = now }
        if (now - otherAt < (if (b.all { it == '8' || it == '/' }) EMPTY_MS else QUIET_MS)) return false
        joining = false; skipTime(now, now - joinedAt); game.askPieces(); return true
    }
    /** From now on the pieces stand on another board: as with a continued game it goes on when they stand there, and else they are asked for. */
    fun otherBoard(now: Long) { if (ended != null || game.phase != OtbPhase.PLAYING) return; joining = true; joinedAt = now; other = null; otherAt = now; seen = null; oddAt = -1; note = null; host.changed() }
    /** Maia's turn waits until the board stands for this game: her throw must not start over other pieces. */
    private var botWaits = -1
    private fun botJoins(now: Long) { val e = botWaits; botWaits = -1; if (e == epoch && isBot(sideToMove) && ended == null && expected == null && fight == null) botTurn(now) }
    private var joinedAt = 0L

    // The board drops out (V062): a loose plug, the service gone, a picture that cannot be right. The game waits in the same moment.
    private var lostAt = -1L
    /** A continued game that is not on the board yet: nothing new to save. */
    val boardOnSetup get() = game.phase == OtbPhase.SETUP
    private var quietUntil = 0L
    private var oddAt = -1L
    private var oddEmpty = false
    private var seen: String? = null
    /** No board, or one that shows nothing at all. */
    fun boardAway(now: Long) = lostAt >= 0 || oddEmpty && oddAt >= 0 && now - oddAt >= 600
    fun boardLost(now: Long) { if (lostAt < 0) lostAt = now }
    fun boardBack(now: Long) { if (lostAt < 0) return; skipTime(now, now - lostAt); lostAt = -1; quietUntil = now + QUIET_MS; host.changed() }
    /** A reading that no hand makes at once, or a strange one just after the board came back: not believed for the first two seconds; an empty board never. */
    private fun strange(p: String, now: Long): Boolean {
        val was = seen?.let(BoardFen::expand); val b = BoardFen.expand(BoardFen.boardOnly(p)) ?: return true
        if (was == null || ended != null || game.phase != OtbPhase.PLAYING || game.setupDifferences.isNotEmpty()) { seen = BoardFen.boardOnly(p); oddAt = -1; return false }
        val n = (0 until 64).count { was[it] != b[it] }
        if (n == 0 || n <= HANDS && now >= quietUntil) { if (oddAt >= 0) skipTime(now, now - oddAt); oddAt = -1; seen = BoardFen.boardOnly(p); return false }
        if (oddAt < 0) oddAt = now
        oddEmpty = b.all { it == ' ' }
        if (oddEmpty || now - oddAt < QUIET_MS) return true
        oddAt = -1; seen = BoardFen.boardOnly(p); return false
    }

    /** What the board may show in one go: the opponent's move with its answer, and two people a capture with what takes back. Not while something else waits for the hands. */
    private fun oneGo() {
        val free = !setup.battle && firstRun?.guided != true && question == null && choice == null && ball == null && tryMove == null && rolling == null && !answering && inPlay == null && guardSquare == null
        game.expecting = expected?.takeIf { free && isBot(it.first) && !expectedForced }?.second
        game.pairs = free && setup.twoHumans && !pendingTurn && expected == null
        game.busy = pendingTurn
        game.anyStandIn = true; game.promotionFixed = !promotionOpen
    }

    fun tick(now: Long) {
        if (restored != null && !begun) goOn(now)
        if (joining || lostAt >= 0 || oddAt >= 0) { clockAt = if (clockAt < 0) clockAt else now; host.changed(); return }
        guide?.tick(now)
        oneGo()
        handle(game.tick(now), now)
        if (ended != null) return
        mismatchSince?.let { since ->
            if (underWay(now)) mismatchSince = now
            else if (now - since > 2500) {
                mismatchSince = null
                val e = expected
                if (e != null) {
                    // No automatic take-back (code review 3): keep expecting the shown move, accept a correction at
                    // any time (slide on, or back and again), and light the square it should go to.
                    emit(Ev.WRONG_BOT_MOVE, e.first, "uci" to e.second.uci)
                    wrongBot = Msg(if (expectedForced) "wrong_forced" else "wrong_bot", sanOf(e.second))
                    status = wrongBot!!
                    showSquare(e.second.to)
                }
            }
        }
        liftBook(now)
        if (game.illegal != null) explainTry()
        blocked?.let { if (now >= blockedUntil) blocked = null }
        updateTrouble(now)
        runClock(now)
        watchdog(now)
        if (game.phase == OtbPhase.PLAYING && !isBot(sideToMove) && !lifted) {
            val idle = now - turnStart
            if (longThinkSent == 0 && idle > 60_000) { longThinkSent = 1; emit(Ev.LONG_THINK, sideToMove, "seconds" to 60) }
            if (longThinkSent == 1 && idle > 180_000) { longThinkSent = 2; emit(Ev.LONG_THINK, sideToMove, "seconds" to 180) }
            if (!idleJiggled && idle > rules.jiggleIdleSeconds * 1000L && hands.getValue(sideToMove).cards.isNotEmpty()) { idleJiggled = true; host.fx().jiggle(sideToMove) }
        }
        host.changed()
    }

    /** The "wrong move" text stays until the move is right (sync messages must not overwrite it). */
    private var wrongBot: Msg? = null

    /** Why the move that was tried leaves the king attacked; stays until [blockedUntil]: the piece is back, plus time to look. */
    var blocked: Blocked? = null; private set
    private var blockedUntil = Long.MAX_VALUE
    /** The placement last explained, so a second wrong square gets its own answer. */
    private var tried: String? = null

    private fun explainTry() {
        val p = game.boardRead ?: return
        if (inPlay != null) { if (p != tried) { tried = p; say(sideToMove, Msg("use_" + inPlay!!.card.id), -1) }; return }
        if (p == tried || isBot(sideToMove) || expected != null || question != null || underway() != null) return
        val now = BoardFen.expand(p) ?: return; val was = game.position.board
        // The piece is only lifted again: the answer stays.
        if ((0 until 64).all { now[it] == ' ' || now[it] == was[it] }) return
        tried = p
        val b = Blocked.of(game.position, p)
        if (b == null && blocked != null) say(sideToMove, Msg("illegal"), -1)
        blocked = b; blockedUntil = Long.MAX_VALUE
        if (b != null) { alarm = null; trail = null; say(sideToMove, b.msg, -1); emit("move_blocked", sideToMove, "kind" to b.kind.name.lowercase(), "attackers" to b.attackers.joinToString(" ")) }
    }

    private fun illegalOver(now: Long) {
        detail = null
        val b = blocked
        if (b != null) { blockedUntil = now + BLOCKED_MS; say(sideToMove, b.msg, BLOCKED_MS) }
        else if (note?.msg?.key in setOf("illegal", "illegal_check")) note = null
        inPlay?.takeIf { !isBot(it.side) }?.let { say(it.side, Msg("use_" + it.card.id), -1) }
    }
    private fun endBlocked() { if (blocked != null) { blocked = null; note = null; detail = null } }

    /** The lights of [blocked]: who attacks, and the own king (not while he is the one that moved or stands in check). */
    fun blockedMarks(): List<Mark> = blocked?.let { b ->
        attackers(b.attackers) + if (b.kind == Blocked.Kind.PIN || b.kind == Blocked.Kind.PASSANT) light(listOf(b.king), Colors.KING) else emptyList()
    }.orEmpty()

    /** Lifted, but it cannot go anywhere: one short line, no lights. */
    private fun cannotMove(square: String) {
        val now = game.boardRead?.let { BoardFen.expand(it) } ?: return; val was = game.position.board
        if (isBot(sideToMove) || expected != null || question != null || game.illegal != null || game.setupDifferences.isNotEmpty()) return
        if ((0 until 64).all { (now[it] == was[it]) != (BoardFen.square(it) == square) } && game.options.none { it.from == square }) inPlay?.let { say(sideToMove, Msg("use_" + it.card.id), -1) } ?: if (setup.battle && marksNow()[square] == CardMark.FREEZE) { say(sideToMove, Msg("frozen_lift"), 4000); host.fx().cardWorks(sideToMove.opposite, CardType.FREEZE) } else say(sideToMove, Msg("no_moves"), 4000)
    }

    private fun setupProgress() {
        val left = game.setupDifferences.size
        // After a miss: one line says what goes back where, no setup sounds over the die.
        backLine?.takeIf { backFrom != null }?.let { if (left > 0 && (note == null || setup.twoHumans)) status = it; return }
        if (lastSetupLeft < 0 && left > 0) emit(Ev.SETUP_START, null, "left" to left)
        else if (left in 1 until lastSetupLeft) emit(Ev.SETUP_PROGRESS, null, "left" to left)
        if (game.phase == OtbPhase.SETUP) { if (begun && lineBefore == null) lineBefore = status; status = Msg("setup_left", left) }
        else if (left > 0) status = wrongBot ?: changeLine ?: Msg(if (tryBack) "try_back" else "sync_left", left)
        lastSetupLeft = left
    }

    private fun handle(events: List<OtbEvent>, now: Long) {
        for (e in events) if (ended == null) when (e) {
            is OtbEvent.GameStarted -> if (!begun) { begun = true; joinedAt = now; start(now) }
                // The pieces stand again: the same moment as before the question.
                else { lastSetupLeft = -1; guide = null; lineBefore?.let { status = it }; lineBefore = null; clockAt = if (setup.clock) now else -1; turnStart = now; botJoins(now) }
            is OtbEvent.BoardSynced -> { lastSetupLeft = -1; if (changeLine != null) { changeLine = null; note = null }; changeMove = null; if (backFrom != null) { backFrom = null; turnPassed() }; startTurn(now) }
            is OtbEvent.PieceLifted -> onLift(e, now)
            is OtbEvent.PiecePlaced -> questionPlaced(e.square)
            is OtbEvent.MovePlayed -> onMove(e.move, now, amended = false)
            is OtbEvent.MoveCorrected -> onMove(e.new, now, amended = true)
            is OtbEvent.Capture, is OtbEvent.Check -> {} // handled with the move
            is OtbEvent.Illegal -> {
                // Hands are still busy with a legal capture (en passant: the taken pawn is still there): nothing is wrong yet.
                if (underway()?.captured != null || underWay(now)) continue
                val inCheck = game.position.inCheck
                emit(if (inCheck) Ev.ILLEGAL_IN_CHECK else Ev.ILLEGAL_MOVE, sideToMove, "squares" to e.squares.sorted().joinToString(" "))
                detail = Msg(if (inCheck) "illegal_check" else "illegal")
                if (!isBot(sideToMove) && expected == null) { tried = null; explainTry(); if (blocked == null) say(sideToMove, detail!!, -1) }
            }
            is OtbEvent.IllegalCleared -> illegalOver(now)
            is OtbEvent.TakeBack -> onTakeBack(e.move, now)
            is OtbEvent.FightStarted -> openFight(e.move)
            is OtbEvent.FightCancelled -> closeFight()
            is OtbEvent.FightMissed -> onMiss(e.move, now)
            is OtbEvent.Changed -> onChange(e.move, now)
            is OtbEvent.GameEnded -> if (!holdEnd(e.result)) finish(e.result, null)
            is OtbEvent.OrientationChanged -> emit(Ev.ORIENTATION_FLIP)
        }
    }

    // ------------------------------------------------------------------ game flow

    /** Half moves played before this game was stopped and continued. */
    private var basePly = 0
    private var restored: org.json.JSONObject? = null
    /** Went on from where it was stopped. */
    val continued get() = restored != null
    val pliesPlayed get() = basePly + game.moves.size

    /** The opening on the board: the last position with a name, taken-back moves do not count. */
    var opening: Opening? = null; private set
    private var openingBefore: Opening? = null
    /** After this nothing is called an opening any more. */
    private val OPENING_PLIES = 30
    private val openingTold = HashMap<PieceColor, HashSet<String>>()
    private fun seeOpening() {
        val book = Openings.book ?: return; if (pliesPlayed > OPENING_PLIES) return
        val now = book.of(game.position) ?: game.moves.asReversed().firstNotNullOfOrNull { m -> book.of(ChessPosition.fromFen(m.fenBefore)) } ?: openingBefore
        if (now != opening) { opening = now; if (now != null) emit("opening", null, "eco" to now.eco, "name" to now.name) }
    }
    /** One line about the opening, when nothing else asks for a look: that the book ends here, or the name of what stands on the board, each once for each player. Battle, and Classic without the openings: only after the game. */
    private fun tellOpening(side: PieceColor) {
        if (setup.mode == Mode.BATTLE || setup.mode == Mode.CLASSIC && side !in bookFor || isBot(side) || firstHidesHand) return
        if (dangers.isNotEmpty() || game.position.inCheck || question != null || note?.let { it.side == side && host.now() < it.until } == true) return
        if (bookOver(side) && bookEnded.add(side)) { say(side, Msg("book_over"), 7000); return }
        val o = openingOf(side) ?: return
        if (pliesPlayed < 2 || pliesPlayed > OPENING_PLIES) return
        if (openingTold.getOrPut(side) { HashSet() }.add(o)) say(side, Msg(if (openingNew(side, o)) "opening_new" else "opening", "opening:$o"), 7000)
    }
    /** What this player's opening is called: with Black what was chosen from the book, whatever name another order of the moves has; else what stands on the board. */
    fun openingOf(side: PieceColor): String? = bookPlace(side)?.takeIf { !it.left && it.kept > 0 }?.ids?.singleOrNull()?.let(Book.OWN::get) ?: opening?.takeIf { !it.plain }?.family

    // The opening book (OPENINGS.md)
    /** The setting: Card Chess and Classic have their own (Classic: off unless asked for, owner 12-30). */
    var bookOn: Boolean get() = bookFor.isNotEmpty(); set(v) { bookFor = if (v) PieceColor.entries.toSet() else emptySet() }
    /** With two players each side has its own choice (owner 12-30); who sees openings now. */
    var bookFor: Set<PieceColor> = PieceColor.entries.toSet()
    /** Chosen in the opening book before the game, or at the first move. */
    var bookWant: String? = null; set(v) { if (v != field) { field = v; pageFor = "" } }
    /** The chosen opening is on the board: the choice is done. */
    var onWanted: () -> Unit = {}
    /** The first time this player meets that opening. */
    var openingNew: (PieceColor, String) -> Boolean = { _, _ -> false }
    /** A question of the book was answered: by one of its moves, or not. */
    var onBook: (Boolean) -> Unit = {}
    /** Where each player stood in the book when this game was continued; null: a new game. */
    private var bookBefore: Map<PieceColor, Book.Place>? = null
    private val bookEnded = HashSet<PieceColor>()
    private fun hasBook(side: PieceColor, on: Boolean = side in bookFor) = on && setup.mode != Mode.BATTLE && !isBot(side) && (setup.mode == Mode.CLASSIC || player(side).help.cards)
    /** From the moves themselves, so a move that is taken back is taken back here too. Another start position has no book. */
    private fun bookPlace(side: PieceColor, moves: List<PlayedMove> = game.moves, on: Boolean = side in bookFor): Book.Place? {
        val book = Book.book ?: return null; if (!hasBook(side, on)) return null
        val first = moves.firstOrNull()?.fenBefore ?: game.position.fen
        if (lineOf(side) != null) return null
        var at = bookBefore?.let { it[side] ?: return null } ?: book.start(bookWant?.takeIf { book.side(it) == side }).takeIf { ChessPosition.fromFen(first).placement == ChessPosition.START.placement } ?: return null
        for (m in moves) if (m.color == side && !at.left) at = book.after(at, ChessPosition.fromFen(m.fenBefore), m.move.uci)
        return at
    }
    /** A chosen opening of which the book has only the moves ([BookEntry.want]): those moves, as long as both sides play them. */
    private fun lineOf(side: PieceColor): List<String>? = bookWant?.let(BookEntry::line)?.takeIf { it.size % 2 == (if (side == PieceColor.WHITE) 1 else 0) && lineAt(game.moves) in 0 until it.size }
    /** How far the chosen moves have been played, -1: not any more. [lineBase]: before this game was continued. */
    private var lineBase = 0
    private fun lineAt(moves: List<PlayedMove>): Int { val l = bookWant?.let(BookEntry::line) ?: return -1
        if (lineBase < 0 || lineBase == 0 && ChessPosition.fromFen(moves.firstOrNull()?.fenBefore ?: game.position.fen).placement != ChessPosition.START.placement) return -1
        return if (moves.indices.all { moves[it].move.uci == l.getOrNull(lineBase + it) }) lineBase + moves.size else -1 }
    private fun bookOver(side: PieceColor) = bookPlace(side)?.let { p -> !p.left && p.kept > 0 && Book.book!!.at(game.position, p).isEmpty() && goesOn(side) == null } == true
    /** The small book ends here, or never had this opening (the Sicilian), but what stands on the board has a name and goes on: its most played next move from the large list (owner, 12-29: "continue the opening I was doing"). Another opening is never proposed. */
    private fun goesOn(side: PieceColor): ChessMove? {
        if (side != sideToMove || opening?.plain != false || pliesPlayed >= OPENING_PLIES || bookPlace(side) == null) return null
        // The name of what is being played already is no other opening.
        return nextHere().firstOrNull { it.name == null || it.name[0] == ':' || it.name == opening?.family }?.let { game.option(it.uci) }
    }
    /** What the book shows now: answers to choose from, or the next move of the opening that is being played. */
    class Page(val side: PieceColor, val ply: Int, val fen: String, val answers: List<Pair<ChessMove, Book.Answer>>) { val question get() = answers.size > 1; val moves = answers.map { it.first } }
    private var page: Page? = null; private var pageFor = ""; private var pageAt = -1L
    /** Touched on the screen: only this one stays lit. */
    var pagePicked: Int? = null; private set
    fun pickPage(i: Int?) { if (pagePicked != i) { pagePicked = i; pageAt = host.now(); host.changed() } }
    /** The openings that go on with the piece in the hand ([OpeningsNext]), at most four; null: none, or no piece is up. Only told, nothing of it is lit or judged. */
    class Lifted(val side: PieceColor, val ply: Int, val fen: String, val square: String, val steps: List<Pair<ChessMove, OpeningsNext.Step>>)
    var bookLift: Lifted? = null; private set
    private var nextOf = ""; private var next: List<OpeningsNext.Step> = emptyList()
    private fun nextHere(): List<OpeningsNext.Step> { val b = OpeningsNext.book ?: return emptyList(); if (nextOf != game.position.fen) { nextOf = game.position.fen; next = b.of(game.position) }; return next }
    /** A piece was just taken up, and the openings may have something with it in a moment. */
    val liftSoon get() = bookLift == null && game.liftedPiece?.sourceSquare?.let { up -> (if (up == upFrom) host.now() - upAt < LIFT_BOOK_MS else bookFree(sideToMove)) && (nextHere().isNotEmpty() || rareSoon) } == true
    private var upFrom: String? = null; private var upAt = 0L; private var homeAt = -1L
    /** A piece that is only put straight changes nothing, and what is shown stays through a capture or a castle, until the move is made or every piece is home. */
    private fun liftBook(now: Long) {
        val side = sideToMove; val fen = game.position.fen
        if (bookLift?.let { it.fen != fen } == true) { bookLift = null; upFrom = null }
        val have = game.boardRead?.let { BoardFen.expand(it) }
        if (have == null || !hasBook(side) || ended != null || game.phase != OtbPhase.PLAYING || question != null || guardSquare != null || rolling != null || inPlay != null || trying) { bookLift = null; upFrom = null; return }
        val was = game.position.board
        val off = (0 until 64).filter { have[it] == ' ' && was[it] != ' ' && pieceColor(was[it]) == side }.map(BoardFen::square)
        if (off.isEmpty()) { upFrom = null; if (homeAt < 0) homeAt = now; if (now - homeAt >= LIFT_BOOK_MS) bookLift = null; return }
        homeAt = -1
        if (bookLift?.square?.let { it in off } == true) return
        val up = game.liftedPiece?.sourceSquare?.takeIf { it in off } ?: return
        if (up != upFrom) { upFrom = up; upAt = now }
        if (now - upAt < LIFT_BOOK_MS || !bookFree(side)) return
        bookLift = nextHere().filter { it.uci.startsWith(up) }.mapNotNull { s -> game.option(s.uci)?.let { it to s } }.ifEmpty { rare(up) }.take(4).takeIf { it.isNotEmpty() }?.let { Lifted(side, pliesPlayed, fen, up, it) }
    }
    private val rareSoon get() = pliesPlayed < OPENING_PLIES && Openings.book != null
    /** Hardly anybody plays it, but it has a name: with the f pawn the Bird Opening (owner 2026-12-29: whatever piece you pick up). */
    private fun rare(from: String): List<Pair<ChessMove, OpeningsNext.Step>> {
        val book = Openings.book ?: return emptyList(); if (pliesPlayed >= OPENING_PLIES) return emptyList(); val was = book.of(game.position) ?: opening
        return game.position.legalMoves.filter { it.from == from && it.card == null }.mapNotNull { m -> val o = book.of(ChessPosition.fromFen(m.fenAfter))?.takeIf { !it.plain && it.name != was?.name } ?: return@mapNotNull null
            val kind = o.name.substringAfter(':', "").substringBefore(',').trim()
            m to OpeningsNext.Step(m.uci, if (o.family != was?.family) o.family else if (kind.isNotEmpty()) ":$kind" else return@mapNotNull null, emptyList()) }
    }

    /** Only while nothing else is asked or told: a card, a danger, a check or a question comes first, and what was not seen before the move is gone. */
    private fun bookFree(side: PieceColor): Boolean =
        !(!hasBook(side) || ended != null || game.phase != OtbPhase.PLAYING || firstHidesHand || game.position.inCheck || expected != null || question != null || guardSquare != null || pendingTurn || rolling != null || answering || choice != null ||
            inPlay != null || fight != null || trying || game.replying || game.setupDifferences.isNotEmpty() || game.illegal != null || blocked != null || marks.isNotEmpty() || hintsNow().isNotEmpty() || alarm != null || reveal > 0 || task()?.let { it.card !in listOf(CardType.SHIELD, CardType.MARCHING_ORDERS, CardType.PAYDAY) && it.msg.key != "task_ambush" } == true)
    fun pageNow(): Page? {
        val side = sideToMove
        if (!bookFree(side)) return null
        // Still being read, right after the app starts: ask again.
        if (Book.book == null) return null
        val key = "$pliesPlayed ${game.position.fen}"
        if (key != pageFor) { pageFor = key; pagePicked = null; pageAt = -1; page = null
            lineOf(side)?.let { l -> game.option(l[lineAt(game.moves)])?.let { page = Page(side, pliesPlayed, game.position.fen, listOf(it to Book.Answer(it.uci, null, setOf(bookWant!!)))) } }
            val at = bookPlace(side)?.takeIf { !it.left }
            // The next move by itself: only the one of the first opening it can still be.
            at?.let { p -> Book.book!!.at(game.position, p).let { l -> if (l.any { it.text == null }) l.take(1) else l }.mapNotNull { a -> game.option(a.uci)?.let { it to a } }.takeIf { it.isNotEmpty() }?.let { page = Page(side, pliesPlayed, game.position.fen, it) } }
            if (page == null && lineOf(side) == null) goesOn(side)?.let { m -> page = Page(side, pliesPlayed, game.position.fen, listOf(m to Book.Answer(m.uci, null, at?.ids.orEmpty()))) } }
        val p = page ?: return null
        if (pageAt < 0) { if (trail?.running(host.now()) == true) return null; pageAt = host.now(); emit("book", side, "moves" to p.moves.joinToString(",") { it.uci }) }
        return p
    }
    /** The answers that are lit: the touched one, those of the piece in the hand, else all, one after the other. */
    private fun openPage(p: Page): List<Int> { val up = game.liftedPiece?.sourceSquare
        return p.moves.indices.filter { i -> (up == null || p.moves[i].from == up) && (up != null || pagePicked == null || pagePicked == i) } }
    /** The answer that has its turn on the board. */
    fun pageTurn(now: Long): Int? = pageNow()?.let(::openPage)?.takeIf { it.isNotEmpty() }?.let { DoorLights.turn(it, now - pageAt) }

    /** What a continued game needs beside its position and setup: moves played, hands and guards used. */
    fun saveState(): org.json.JSONObject = org.json.JSONObject().apply {
        bookWant?.let { put("book_want", it); put("book_line", lineAt(game.moves.dropLast(if (tail() != null) 1 else 0))) }
        put("book", org.json.JSONObject().apply { val back = if (tail() != null) 1 else 0; for (c in PieceColor.entries) bookPlace(c, game.moves.dropLast(back), on = true)?.let { put(c.name, it.save().put("ended", c in bookEnded)) } })
        opening?.let { o -> put("opening", org.json.JSONObject().put("eco", o.eco).put("name", o.name).put("told", org.json.JSONObject().apply { for ((c, s) in openingTold) put(c.name, org.json.JSONArray(s.toList())) })) }
        val t = tail(); val cut = if (t != null) 1 else 0; saveMoment(this, t)
        fun ownMoves(c: PieceColor) = this@DungeonGame.ownMoves(c) - (if (t?.color == c) 1 else 0)
        put("tookBack", tookBack); put("level", level); put("plies", pliesPlayed - cut)
        game.landing?.let { put("landing", it.uci); it.card?.let { c -> put("moveCard", c) } }
        if (setup.battle) {
            // A throw that began stands: the same numbers after leaving. So does the offer of a second chance.
            (chance ?: fight?.takeIf { sure })?.let { f ->
                put("fight", org.json.JSONObject().put("uci", f.move.uci).put("rolls", org.json.JSONArray(f.rolls)).put("again", f.again).put("chance", chance != null).apply { if (duelThrown > 1) f.duel?.let { put("duel", it) } })
                f.move.card?.let { c -> put("moveCard", c) }
            }
            put("armour", org.json.JSONArray(armoured().map { (sq, a) -> org.json.JSONObject().put("side", a.side.name).put("at", sq).put("plies", a.until - game.moves.size).put("kind", a.kind.name) }))
            wolf?.let { put("wolf", it); if (wolfMissed) put("wolfMissed", true) }; justFell()?.let { (p, sq) -> put("fell", "$p$sq") }; if (fellPly == pliesPlayed) put("fellUsed", true)
        }
        put("plays", org.json.JSONArray(plays.filter { it.ply >= pliesPlayed - cut && it !== inPlay?.play && it !== unfinished(it.side) }.map { it.save() }))
        put("kept", org.json.JSONObject(kept.toMap<String, Any>())); spied?.let { put("spied", it.move.uci); put("spiedPly", it.ply) }
        put("luck", org.json.JSONObject(luck.filterKeys { it.substringBefore('-').toInt() >= pliesPlayed - cut }.mapValues<String, List<Int>, Any> { (_, l) -> l.singleOrNull() ?: org.json.JSONArray(l) }))
        put("offers", org.json.JSONObject(offers.filterKeys { it.substringBefore('-').toInt() >= pliesPlayed - cut }.mapValues { (_, l) -> l.joinToString(",") { it.id } }))
        for (c in PieceColor.entries) put(c.name, org.json.JSONObject().apply {
            // A card that still waits for the board is not played yet.
            val h = inPlay?.takeIf { it.side == c && !it.spent && !isBot(c) }?.let { p -> Hand(player(c).help, rules).also { x -> x.back(hands.getValue(c).keep()); x.copySwap(hands.getValue(c)); x.back(p.was) } } ?: hands.getValue(c)
            put("mission", missions[c]?.save() ?: org.json.JSONObject()); put("moves", missionMove(c) - (if (t?.color == c) 1 else 0)); put("ahead", ahead.getValue(c).joinToString(",") { it.id }); put("drew", minOf(drawnAt.getValue(c), missionMove(c) - (if (t?.color == c) 1 else 0))); put("taken", if (t == null) taken(c).pieces else Taken.of(c, takenBefore.getValue(c), game.moves.dropLast(1), ChessPosition.fromFen(t.fenBefore).board).pieces)
            val open = unfinished(c)
            runs.getValue(c).filterKeys { it != unfinished(c)?.card }.mapValues { it.value - ownMoves(c) }.filterValues { it > 0 }.takeIf { it.isNotEmpty() }?.let { m -> put("runs", org.json.JSONObject().apply { for ((k, n) in m) put(k.id, n) }) }
            Hand.save(h.versions).takeIf { it.isNotEmpty() }?.let { put("versions", it) }; Hand.save(laid.getValue(c)).takeIf { it.isNotEmpty() }?.let { put("laid", it) }
            put("clock", clockMs.getValue(c)); put("cards", (h.cards + listOfNotNull(choice?.takeIf { it.side == c && it.card == CardType.DOUBLE_OR_NOTHING }?.card, open?.card)).joinToString(",") { it.id }); put("mana", h.mana + (open?.let { h.price(it.card) + (if (it.card == CardType.DOUBLE_OR_NOTHING) stakes[c] ?: 0 else 0) } ?: 0)); burnt[c]?.let { put("burnt", it - ownMoves(c)) }; put("gemmed", gemmed.getValue(c) - ownMoves(c)); put("guards", guardsUsed.getValue(c)); put("played", cardsPlayed.getValue(c)); put("reveals", reveals.getValue(c)); put("shield", shieldLeft.getValue(c)); put("march", marchLeft.getValue(c)); put("pay", payLeft.getValue(c)); put("payGot", payGot.getValue(c)); if (h.extra > 0) { put("pouch", h.extra); pouched[c]?.let { put("pouched", it - ownMoves(c)) } }; picks[c]?.let { put("pick", it.cards.joinToString(",") { k -> k.id }); if (it.left > 1) put("pickLeft", it.left); put("hold", h.hold ?: h.cards.size) }; rest[c]?.takeIf { it.second > 0 }?.let { (l, n) -> put("rest", l.joinToString(",") { it.id }); put("rest_n", n) }; put("marched", marched.getValue(c).joinToString(",")); if (foxAsleep(c)) foxes.getValue(c).let { f -> put("fox", f.ply); f.end?.let { put("foxEnd", it - ownMoves(c)) }; f.turns?.let { put("foxTurns", it) } }; regrow[c]?.let { put("regrow", it - ownMoves(c)) }; burntAt[c]?.let { put("burntAt", it - ownMoves(c)) }; if (ball?.let { it.side == c && (it.answer == null || tryMove != null) } == true) { put("ball", true); if (ball!!.tries > 1) put("ballTries", ball!!.tries) }; if (scales?.let { it.side == c && (it.verdict == null || tryMove != null) } == true) { put("scales", true); if (scales!!.tries > 1) put("scalesTries", scales!!.tries) }; chests[c]?.let { put("chest", it) }; put("gone", listOf(h.played, h.swapped).joinToString(",") { it?.id ?: "" })
        })
    }

    /** A move that stands on the board and still waits for a word: tried with the Crystal Ball, the guard's question, or a pawn that may still become another piece. It is saved as the position before it, and the move. */
    private fun tail(): PlayedMove? = game.lastMove?.takeIf { (tryMove != null || guardSquare != null || choosing) && ended == null && !it.fixed && it.move.card == null }
    /** A pawn just became a piece, and she may still choose. */
    private val choosing get() = !setup.battle && promotionOpen && promotionNow != null
    val saveFen: String get() = tail()?.fenBefore ?: game.position.fen
    /** A card that was paid but has not done anything yet (it lands, or its die rolls): saved as not played; the die keeps its number. */
    private fun unfinished(c: PieceColor): Play? = if (ended != null) null else plays.lastOrNull { it.side == c && it.ply == pliesPlayed && (!setup.battle || it.card == CardType.FIRE_DRAGON) && it.card !in hands.getValue(c).cards }
        ?.takeIf { p -> p.card == CardType.UPGRADE && choice?.card == p.card || (rolling == c || circling == c || answering && c == sideToMove) && hintNow?.takeIf { it.ply == pliesPlayed }?.card != p.card && choice?.card != p.card }

    private fun Mark.save() = org.json.JSONObject().put("to", to).put("color", color).apply { from?.let { put("from", it) } }
    private fun marksOf(a: org.json.JSONArray?) = a?.let { l -> (0 until l.length()).map { l.getJSONObject(it) }.map { Mark(if (it.has("from")) it.getString("from") else null, it.getString("to"), it.getInt("color")) } } ?: emptyList()

    /** Everything that is open at this moment: with it a continued game is the same moment (V062, "Nothing is lost"). */
    private fun saveMoment(o: org.json.JSONObject, tail: PlayedMove?) {
        tail?.let { o.put("tail", it.move.uci) }
        if (backFrom != null) o.put("back", true)
        (if (tail != null) game.standInsBefore else game.standIns).takeIf { it.isNotEmpty() }?.let { o.put("stand_ins", it.joinToString(",")) }
        if (tail == null) (swapAt ?: game.lastMove?.takeIf { isBot(it.color) && it.move.promotion != null && it.move.card == null }?.move?.to)
            ?.takeIf { pawnStep(it, game.position.board[BoardFen.index(it)]) == PawnStep.SWAP }?.let { o.put("swap", it) }
        if (tail != null && tryMove == null && guardSquare == null) o.put("promotion", promotionNow?.chosen == true)
        else if (tail != null && tryMove == null) o.put("guard", org.json.JSONObject().put("sq", guardSquare).put("shield", shieldLooks != null).put("light", guardLight ?: guardSquare).put("status", status.save()).put("marks", org.json.JSONArray(marks.map { it.save() })).apply { detail?.let { put("detail", it.save()) } })
        expected?.takeIf { it.second.card == null }?.let { (c, m) -> o.put("expected", org.json.JSONObject().put("side", c.name).put("uci", m.uci).put("forced", expectedForced)) }
        if (tail != null) return
        looseSave()?.let { o.put("loose", it) }
        
        doors?.let { d -> o.put("doors", org.json.JSONObject().put("moves", org.json.JSONArray(d.moves.map { it.uci })).put("best", d.best).apply { d.away?.let { put("away", it) } }) }
        foxes.entries.firstOrNull { it.value.sprung == pliesPlayed && it.value.catch != null }?.let { (c, f) -> val k = f.catch!!
            o.put("prey", org.json.JSONObject().put("side", c.name).put("ply", f.ply).put("uci", k.move.uci).put("kind", k.kind.name).put("at", org.json.JSONArray(k.targets)).put("gain", k.gain)) }
        hintNow?.let { if (it.ply == pliesPlayed) it.keep(marks, note?.msg) }
        o.put("hints", org.json.JSONArray(hintsNow().filter { it.lit != null }.map { h -> org.json.JSONObject().put("card", h.card.id).put("side", h.side.name).put("marks", org.json.JSONArray(h.lit!!.map { it.save() })).apply { h.line?.let { put("line", it.save()) } } }))
        colored()?.let { c -> o.put("colors", org.json.JSONObject(c.of as Map<*, *>)) }
        question?.let { o.put("question", it.side.name) }
    }

    /** Before the start: the move that waited, and Maia's move that is half done. */
    private fun restoreMoment(o: org.json.JSONObject) {
        o.optJSONObject("loose")?.let(::looseLoad)
        swapAt = o.optString("swap").takeIf { it.isNotEmpty() }
        o.optString("stand_ins").takeIf { it.isNotEmpty() }?.let { game.resumeStandIns(it.split(',').toSet()) }
        o.optString("tail").takeIf { it.isNotEmpty() }?.let { if (game.resumeMove(it) == null) o.remove("tail") }
        o.optJSONObject("expected")?.let { e -> game.option(e.optString("uci"))?.let { m ->
            expected = enumOr(e.optString("side"), PieceColor.WHITE) to m; expectedForced = e.optBoolean("forced")
            val way = Way(m, game.position.board, 0); game.halfway = { p -> BoardFen.expand(p)?.let(way::inside) == true } } }
        o.optJSONObject("prey")?.let { p -> game.option(p.optString("uci"))?.let { m -> foxes[enumOr(p.optString("side"), PieceColor.WHITE)] = Fox(p.optInt("ply"), null, null).apply { sprung = pliesPlayed
            catch = Hunt.Catch(m, enumOr(p.optString("kind"), Hunt.Kind.PIECE), p.getJSONArray("at").let { a -> (0 until a.length()).map(a::getString) }, p.optInt("gain")) } } }
    }

    /** The board shows the move that waited: the same question again. */
    private fun resumeTail(o: org.json.JSONObject, now: Long): Boolean {
        if (o.optString("tail").isEmpty()) return false
        val pm = game.lastMove ?: return false
        turnStart = now; evals.add(null); analyzeEval(1, game.position, ChessPosition.fromFen(pm.fenBefore))
        if (o.has("promotion")) { rewarded[pm.color] = 1; promoted(pm, o.optBoolean("promotion")); startTurn(now); return true }
        val g = o.optJSONObject("guard")
        if (g == null) { if (ball == null && scales == null) ball = Ball(pm.color, pliesPlayed - 1); onMove(pm, now, false); return true }
        rewarded[pm.color] = 1
        guardSquare = g.optString("sq"); shieldLooks = pm.color.takeIf { g.optBoolean("shield") }; guardLight = g.optString("light"); status = Msg.of(g.getJSONObject("status")); detail = g.optJSONObject("detail")?.let(Msg::of); marks = marksOf(g.optJSONArray("marks")); takebacksAllowed = 1
        host.changed(); return true
    }

    /** After the start of the turn: what lay open in it. */
    private fun resumeTurn(o: org.json.JSONObject) {
        if (expected != null) return
        val side = sideToMove
        o.optJSONObject("doors")?.let { d -> val l = d.getJSONArray("moves").let { a -> (0 until a.length()).mapNotNull { game.option(a.getString(it)) } }; if (l.size == 3) doors = Doors(l, d.optInt("best"), pliesPlayed, if (d.has("away")) d.optInt("away") else null) }
        o.optJSONObject("colors")?.let { c -> colors = Colored(side, pliesPlayed, c.keys().asSequence().associateWith { c.getInt(it) }) }
        o.optJSONArray("hints")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { h ->
            val card = CardType.entries.firstOrNull { it.id == h.optString("card") } ?: return@let; if (card == CardType.AMBUSH || h.optString("side") != side.name) return@let
            if (card == CardType.THREE_DOORS) { doors?.let { openDoors(side, it) }; return@let }
            val lit = marksOf(h.optJSONArray("marks")); val line = h.optJSONObject("line")?.let(Msg::of)
            hint(side, card) { marks = lit; line?.let { say(side, it, -1) } } } }
        o.optString("question").takeIf { it == side.name }?.let { openQuestion(Question(side)) }
        showHands(); host.changed()
    }

    private fun typesOf(ids: String) = ids.split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }
    /** Before the start: continue with [state] (from [saveState]). */
    fun restore(state: org.json.JSONObject?) {
        state?.optString("book_want")?.takeIf { it.isNotEmpty() && bookWant == null }?.let { bookWant = it; lineBase = state.optInt("book_line", -1) }
        restored = state ?: return
        tookBack = state.optBoolean("tookBack"); level = minOf(level, state.optInt("level", level))
        basePly = state.optInt("plies")
        state.optJSONArray("armour")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { o -> armours += Armour(enumOr(o.optString("side"), PieceColor.WHITE), o.optString("at"), 0, o.optInt("plies"), enumOr(o.optString("kind"), CardMark.ARMOUR)) } }
        wolf = state.optString("wolf").takeIf { it.length == 2 }; wolfMissed = state.optBoolean("wolfMissed"); if (state.optBoolean("fellUsed")) fellPly = basePly
        fell = state.optString("fell").takeIf { it.length == 3 && !state.optBoolean("fellUsed") }?.let { it[0] to it.drop(1) }
        state.optJSONObject("fight")?.let { if (it.has("duel")) foeRoll = it.optInt("duel") }
        // The moves of the card a throw or a capture belongs to.
        val moveCard = state.optString("moveCard")
        if (moveCard.isNotEmpty()) ruled = true
        if (moveCard.isNotEmpty()) game.cardMoves(wolf?.let { BattleCards.bites(game.position, it, marksNow()) } ?: if (moveCard == CardMoves.HASTE) CardMoves.haste(game.position)
            else BattleCards.options(moveCard, game.position, marksNow(), state.optString("fell").takeIf { it.length == 3 }?.let { it[0] to it.drop(1) }))
        else if (setup.battle) turnMoves()?.let { ruled = true; game.cardMoves(it) }
        state.optString("landing").takeIf { it.isNotEmpty() }?.let(game::resumeLanding)
        state.optJSONObject("fight")?.let { o ->
            val rolls = o.optJSONArray("rolls")?.let { a -> (0 until a.length()).map { a.optInt(it).coerceIn(1, 20) } }.orEmpty()
            if (rolls.isNotEmpty()) (game.resumeFight(o.optString("uci")) ?: game.option(o.optString("uci"))?.takeIf { it.card == BattleCards.SECOND })?.let { m -> resumed = Fight(m, 0, 0, rolls, o.optBoolean("again")) to o.optBoolean("chance") }
        }
        state.optJSONArray("plays")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(Play::of)?.let { plays += it } }
        state.optJSONObject("kept")?.let { o -> for (k in o.keys()) kept[k] = o.optString(k) }
        state.optString("spied").takeIf { it.isNotEmpty() }?.let { u -> PieceColor.entries.firstOrNull(::isBot)?.let { CardSense.forSide(game.position, it) }?.move(u)?.let { spied = Spied(it, state.optInt("spiedPly")) } }
        state.optJSONObject("luck")?.let { o -> for (k in o.keys()) luck[k] = o.optJSONArray(k)?.let { a -> (0 until a.length()).map(a::getInt) } ?: listOf(o.optInt(k)) }
        state.optJSONObject("offers")?.let { o -> for (k in o.keys()) offers[k] = typesOf(o.optString(k)) }
        for (c in PieceColor.entries) state.optJSONObject(c.name)?.let { o ->
            // "fresh": he was not in the game this one goes on from.
            if (!o.optBoolean("fresh")) { hands.getValue(c).versions.let { it.clear(); it += Hand.versions(o.optString("versions")) }; laid.getValue(c) += Hand.versions(o.optString("laid")) }
            o.optJSONObject("runs")?.let { l -> for (k in RUNS) if (l.has(k.id)) runs.getValue(c)[k] = l.optInt(k.id) }
            if (o.has("pouched")) pouched[c] = o.optInt("pouched")
            typesOf(o.optString("pick")).takeIf { it.isNotEmpty() }?.let { picks[c] = Pick(it, o.optInt("pickLeft", 1)) }
            typesOf(o.optString("rest")).takeIf { it.isNotEmpty() }?.let { rest[c] = it to o.optInt("rest_n") }
            clockMs[c] = o.optLong("clock", clockMs.getValue(c)); guardsUsed[c] = o.optInt("guards"); cardsPlayed[c] = o.optInt("played"); reveals[c] = o.optInt("reveals")
            if (o.has("chest")) chests[c] = o.optInt("chest")
            shieldLeft[c] = o.optInt("shield"); marchLeft[c] = o.optInt("march"); payLeft[c] = o.optInt("pay"); payGot[c] = o.optInt("payGot"); marched.getValue(c) += o.optString("marched").split(',').filter { it.isNotEmpty() }
            if (o.has("fox")) foxes[c] = Fox(o.optInt("fox"), if (o.has("foxEnd")) o.optInt("foxEnd") else null, if (o.has("foxTurns")) o.optInt("foxTurns") else null)
            if (o.has("regrow")) regrow[c] = o.optInt("regrow"); if (o.has("burntAt")) burntAt[c] = o.optInt("burntAt")
            if (o.optBoolean("ball")) ball = Ball(c, pliesPlayed, o.optInt("ballTries", 1))
            if (o.optBoolean("scales")) scales = Scales(c, pliesPlayed, o.optInt("scalesTries", 1))
        }
        state.optJSONObject("opening")?.let { o -> opening = Opening(o.optString("eco"), o.optString("name")); openingBefore = opening
            for (c in PieceColor.entries) o.optJSONObject("told")?.optJSONArray(c.name)?.let { a -> openingTold.getOrPut(c) { HashSet() } += (0 until a.length()).map(a::getString) } }
        val book = state.optJSONObject("book"); bookBefore = PieceColor.entries.mapNotNull { c -> book?.optJSONObject(c.name)?.let { o -> if (o.optBoolean("ended")) bookEnded += c; c to Book.Place.of(o) } }.toMap()
        restoreMoment(state)
    }

    /** Changes with everything that may not be undone by leaving: a throw, a card, a swap. */
    fun saveKey(): String? = if (!setup.battle) (if (pliesPlayed == 0 && cardsPlayed.values.all { it == 0 } && burnt.isEmpty() && tryMove == null) null else buildString {
        append(pliesPlayed); for ((c, h) in hands) if (h.enabled) append(h.cards).append(h.mana).append(Hand.save(h.versions)).append(RUNS.map { runLeft(c, it) }).append(burnt[c]).append(shieldLeft[c]).append(marchLeft[c]).append(payLeft[c]).append(h.extra).append(picks[c]?.cards).append(foxes[c]?.sprung).append(unfinished(c)?.card).append(guardsUsed[c])
        append(spied?.move?.uci).append(guardSquare).append(tryMove?.move?.uci).append(ball?.answer?.uci).append(scales?.side).append(scales?.verdict).append(expected?.second?.uci).append(question?.side).append(choice?.card).append(hintNow?.card).append(marks.hashCode()).append(note?.msg?.key).append(game.lastMove?.move?.promotion).append(choosing).append(promotion?.chosen)
    }) else (listOfNotNull(game.lastMove?.move?.promotion?.toString(), game.landing?.uci, (chance ?: fight?.takeIf { sure })?.let { "${it.move.uci}${it.rolls}${chance != null}${if (it.duel != null) duelThrown else ""}" }) +
        (if (cardPly >= 0 || cardsPlayed.values.any { it > 0 }) hands.values.filter { it.enabled }.map { "${it.cards}${it.mana}" } + "${armours.size}${PieceColor.entries.map { unfinished(it)?.card }}${choice?.card}" + game.position.fen + "$wolf" /* Ram, Bodyguard, Rescue: another board, no move */ else emptyList())).joinToString(" ").ifEmpty { null }

    // ------------------------------------------------------------------ battle

    /** The capture whose throw is due or rolling; the plate above the die shows it. */
    var fight: Fight? = null; private set
    /** The capture that failed, until its pieces stand where they were. */
    var backFrom: ChessMove? = null; private set
    private var backLine: Msg? = null
    /** The boss's move that the hands do now, with the board before it: it stands on a plate. Null while something else has to be said first. */
    val carry: Pair<ChessMove, CharArray>? get() = if (ended != null || fight != null || !(status.key.startsWith("bot_") && status.key != "bot_thinking" || status.key == "castle_way")) null
        else changeMove?.let { m -> changeBoard?.let { m to it } } ?: expected?.takeIf { isBot(it.first) && !expectedForced }?.let { it.second to game.position.board }
    /** Where a board that moves its own pieces has to bring them now, and whether some may have to come from beside it; null: nowhere, or that is for the hands. */
    val drivesTo: Pair<String, Boolean>? get() = when {
        ended != null -> if (guide != null) SetupGuide.START to true else null
        fight != null || question != null || rolling != null || joining || lostAt >= 0 || game.liftedPiece != null -> null
        game.phase == OtbPhase.SETUP -> game.position.placement to true
        game.setupDifferences.isNotEmpty() -> game.position.placement to false
        else -> expected?.takeIf { isBot(it.first) && !expectedForced && it.second.card == null }?.let { BoardFen.boardOnly(it.second.fenAfter) to false }
    }
    private var checkOf: Pair<ChessMove, Char?>? = null
    /** The king that stands in check after [m], the move of [carry]. */
    fun checked(m: ChessMove): Char? { checkOf?.takeIf { it.first === m }?.let { return it.second }
        val p = if (m === changeMove) game.position else runCatching { game.position.play(m.uci) }.getOrNull()
        return p?.takeIf { it.inCheck }?.let { if (it.sideToMove == PieceColor.WHITE) 'K' else 'k' }.also { checkOf = m to it } }
    /** The board before [changeMove]. */
    private var changeBoard: CharArray? = null
    /** What to do for Maia on the board after a card of hers that changes it. */
    private var changeLine: Msg? = null; private var changeMove: ChessMove? = null
    /** Maia missed, or a piece was just taken: that is still on the screen, the next clock or her next throw waits for it. */
    private var restUntil = 0L

    /** The number for [m]; [Battle.SURE] when it needs no throw. */
    fun need(m: ChessMove) = needWith(hard())(m)
    /** Squares with an armour: who takes there has to throw. */
    private fun hard() = armoured().filterValues { it.kind == CardMark.ARMOUR }.keys
    /** The same for the worker thread: [armoured] as it was when she began to think. */
    private fun needWith(armoured: Set<String>): (ChessMove) -> Int = { m -> val bonus = player(pieceColor(m.piece)).attack
        when {
            m.card == BattleCards.SECOND -> rules.secondNeed
            m.captured == null -> Battle.SURE
            // Wolverine's second throw keeps its own number when that is higher.
            m.captureSquare in armoured && m.card == BattleCards.WOLVERINE && m.miss != null -> maxOf(rules.armourNeed, Battle.need(m.piece, m.captured!!, bonus, rules.cardPlus))
            m.captureSquare in armoured && m.card != BattleCards.DUEL -> rules.armourNeed
            m.miss != null -> Battle.need(m.piece, m.captured!!, bonus, rules.cardPlus)
            setup.dice && m.card == null -> Battle.need(m.piece, m.captured!!, bonus)
            else -> Battle.SURE
        }
    }
    init { game.fights = { m -> m.captured != null && need(m) > Battle.SURE } }


    /** The throw of [fight] has begun: it can not be called off, and it is saved. */
    private var sure = false
    /** Numbers of a throw that was called off: the next throw gets them, so calling off changes nothing. */
    private val spare = ArrayDeque<Int>()
    /** From before the game was left: a capture whose throw had begun, and whether a second chance was offered. */
    private var resumed: Pair<Fight, Boolean>? = null

    /** The capture is on (both pieces off, the attacker already down, or Maia wants it): the die decides. [saved]: its numbers from before. */
    private fun openFight(m: ChessMove, again: Boolean = false, saved: List<Int>? = null) {
        if (m.card == BattleCards.DUEL) { openDuel(m, saved?.firstOrNull()); return }
        val side = pieceColor(m.piece); val bot = isBot(side)
        val lucky = inPlay?.takeIf { it.side == side && it.card == CardType.LUCKY_THROW }
        val rolls = saved ?: List(if (lucky != null && !again) 2 else 1) { spare.removeFirstOrNull() ?: host.fx().nextRoll() ?: (1 + rnd.nextInt(20)) }
        val f = Fight(m, need(m), if (m.card != BattleCards.SECOND && m.captureSquare in hard()) 1 else 0, rolls, again)
        val myEpoch = epoch
        fight = f; sure = saved != null || again; note = null; detail = null; trail = null; botWaitSince = 0
        rolling = side; throwing = true
        status = Msg("none")
        emit("fight", side, "uci" to m.uci, "need" to f.need)
        if (bot) { marks = listOf(Mark(m.from.takeIf { it != m.to }, m.to, Colors.BOT)); emit(Ev.DICE_THROW, side) }
        if (sure) host.keep()
        host.changed()
        val line = Msg((if (bot) "throw_bot_fight" else "throw_fight") + (if (again) "_again" else ""), f.need)
        val extra = listOfNotNull(if (f.armour > 0) Msg("throw_armour") else null, if (rolls.size > 1) Msg("throw_two") else null)
        host.fx().showDice(side, bot, Throw(line, if (again) CardType.SECOND_CHANCE else null, f, {
            game.holdFight(); sure = true
            lucky?.let { spent(it) }; inPlay?.takeIf { it.side == side }?.spent = true
            if (!bot) emit(Ev.DICE_THROW, side)
            host.keep()
        }, extra) { Msg(if (f.hit) "fight_hit" else "fight_miss") }) { _ ->
            if (fight !== f) return@showDice
            rolling = null; throwing = false
            if (epoch != myEpoch || ended != null) { fight = null; return@showDice }
            emit(Ev.DICE_LAND, side, "roll" to f.best)
            emit(when { f.best == 20 -> Ev.CRIT; f.best == 1 -> Ev.FUMBLE; f.hit -> Ev.ROLL_HIGH; else -> Ev.ROLL_LOW }, side, "roll" to f.best, "fight" to true)
            emit(if (f.hit) "fight_hit" else "fight_miss", side, "uci" to m.uci, "roll" to f.best, "need" to f.need)
            if (!f.hit && !f.again && mayChance(side)) offerChance(f) else decided(f)
        }
    }

    /** How many dice of the duel have left the hand: only those numbers are kept when the game is left. */
    private var duelThrown = 0
    /** Both throw their own die, the challenger first; the highest total wins. [first]: what he threw before the game was left. */
    private fun openDuel(m: ChessMove, first: Int?) {
        val side = pieceColor(m.piece); val sides = listOf(side, side.opposite); val h = hard()
        fun roll() = spare.removeFirstOrNull() ?: host.fx().nextRoll() ?: (1 + rnd.nextInt(20))
        val second = foeRoll.takeIf { first != null }; foeRoll = null
        val f = Fight(m, 0, 0, listOf(first ?: roll()), false, second ?: roll(), listOfNotNull(rules.duelPlus, rules.duelArmour.takeIf { m.from in h }), listOfNotNull(rules.duelArmour.takeIf { m.to in h }))
        val myEpoch = epoch
        duelThrown = if (first == null) 0 else if (second == null) 1 else 2
        fight = f; sure = duelThrown > 0; note = null; detail = null; trail = null; botWaitSince = 0
        rolling = sides[minOf(duelThrown, 1)]; throwing = true
        status = Msg("none")
        emit("fight", side, "uci" to m.uci, "duel" to true)
        if (isBot(side)) marks = listOf(Mark(m.from, m.to, Colors.BOT))
        if (sure) host.keep()
        host.changed()
        host.fx().showDuel(DuelThrow(f, sides, sides.map(::isBot), duelThrown, { i ->
            game.holdFight(); sure = true; duelThrown = i + 1; inPlay?.takeIf { it.side == side }?.spent = true
            emit(Ev.DICE_THROW, sides[i]); host.keep()
        }, { i -> if (fight === f) { rolling = sides[i]; host.changed() } }) { who -> duelLine(f, who) }) {
            if (fight !== f) return@showDuel
            rolling = null; throwing = false
            if (epoch != myEpoch || ended != null) { fight = null; return@showDuel }
            if (!f.tie) emit(if (isBot(if (f.hit) side else side.opposite)) Ev.ROLL_LOW else Ev.ROLL_HIGH, side, "fight" to true)
            emit(if (f.tie) "fight_tie" else if (f.hit) "fight_hit" else "fight_miss", side, "uci" to m.uci, "roll" to f.best, "other" to f.duel!!, "totals" to "${f.total}-${f.otherTotal}")
            decided(f)
        }
    }
    /** "14 tegen 9: jouw toren wint!", the winner's total first. */
    private fun duelLine(f: Fight, who: PieceColor): Msg {
        if (f.tie) return Msg("duel_tie")
        val won = pieceColor(f.move.piece).let { if (f.hit) it else it.opposite }
        return Msg(if (won == who) "duel_you_win" else if (isBot(won)) "duel_boss_wins" else "duel_you_lose", maxOf(f.total, f.otherTotal), minOf(f.total, f.otherTotal), (if (won != who && isBot(won)) "piece_the_" else "piece_") + f.move.piece.lowercaseChar())
    }

    /** The throw stands: the capture is made, or both pieces go back. */
    private fun decided(f: Fight) {
        val side = pieceColor(f.move.piece); val now = host.now()
        fight = null; chance = null; sure = false; rolling = null; throwing = false
        val m = f.move
        when {
            m.card == BattleCards.SECOND -> {
                fell = null
                if (f.hit) { handle(game.change(m, now), now); say(if (isBot(side)) side.opposite else side, Msg(if (isBot(side)) "bot_second_back" else "second_back", "piece_the_" + m.piece.lowercaseChar(), m.to), 9000) }
                else { say(if (isBot(side)) side.opposite else side, Msg(if (isBot(side)) "bot_second_gone" else "second_gone"), 5000); showHands(); if (isBot(side)) { restUntil = now + REST_MS; startTurn(now) } }
            }
            m.card == BattleCards.DUEL || m.card == BattleCards.HAWK && f.hit -> {
                restUntil = now + REST_MS; settled = f
                handle(game.settle(if (f.hit) m else if (f.tie || m.lose == null) m.copy(fenAfter = m.miss!!, captured = null) else m.copy(fenAfter = m.lose!!, captured = null, gone = true), now), now)
            }
            // Wolverine at an armour: a hit goes on like any first capture, a miss leaves one more try.
            m.card == BattleCards.WOLVERINE && m.before && (!f.hit || isBot(side)) -> { if (isBot(side)) restUntil = now + REST_MS; handle(game.change(if (f.hit) m else BattleCards.missed(game.position, m), now), now) }
            else -> { if (f.hit) landed(m) else if (isBot(side)) restUntil = now + REST_MS; wolf = null; handle(game.resolveFight(f.hit, now), now) }
        }
        host.keep()
        host.changed()
    }
    /** The throw behind the board that the hands have to put right now. */
    private var settled: Fight? = null
    /** The number the other threw in the duel that goes on after a restart. */
    private var foeRoll: Int? = null

    /** The piece the other side has just taken from the side to move, and where it stood (Second Chance). */
    private var fell: Pair<Char, String>? = null
    private fun fell(side: PieceColor): Pair<Char, String>? = if (side != sideToMove || fellPly == pliesPlayed) null else justFell()
    private fun justFell() = (if (game.lastMove == null) fell else game.lastMove!!.let { pm -> pm.move.takeIf { pm.color != sideToMove && !pm.missed && it.captured != null && it.back == null }?.let { it.captured!! to it.captureSquare!! } })
    /** Second Chance was played for the piece lost at this ply. */
    private var fellPly = -1

    /** Wolverine took once: the square it stands on while it may bite again. */
    var wolf: String? = null; private set
    /** A side that is choosing the second bite, or null. */
    val biting: PieceColor? get() = sideToMove.takeIf { wolf != null && ended == null && fight == null && game.landing == null && !isBot(it) }

    /** The moves of this turn with what lies on the pieces: null for the usual ones. */
    private fun turnMoves(): List<ChessMove>? {
        val pos = game.position; val on = marksNow()
        wolf?.let { return BattleCards.bites(pos, it, on) }
        frozenNow()?.let { return BattleCards.beforeFreeze(pos, on, it) }
        return if (on.values.all { it == CardMark.ARMOUR }) null else BattleCards.marked(pos, on)
    }
    private fun marksNow() = armoured().mapValues { it.value.kind }
    /** The piece that was frozen in this turn. */
    private fun frozenNow() = armoured().entries.firstOrNull { (_, a) -> a.kind == CardMark.FREEZE && a.side == sideToMove && a.until - game.moves.size == 2 }?.key
    private var ruled = false
    /** No card asks for a move any more: the moves of the turn. */
    private fun noCard(now: Long) { val l = turnMoves(); if (l == null && !ruled && inPlayMoves == null) return; ruled = l != null; inPlayMoves = null; handle(game.cardMoves(l, now), now) }
    private var inPlayMoves: List<ChessMove>? = null

    /** A card changed the board: the marks go with their pieces, and the turn goes on. */
    private fun onChange(m: ChessMove, now: Long) {
        val side = pieceColor(m.piece); val lay = armoured().toMap(); changeBoard = beforeChange(m)
        val to: (String) -> String? = { sq -> when (sq) { m.from -> m.to; m.to -> if (m.card == BattleCards.RAM) m.via else if (m.card == BattleCards.BODYGUARD) m.from else null; else -> sq } }
        armours.clear()
        for ((sq, a) in lay) (if (m.from == m.to) sq else to(sq))?.let { z -> armours += Armour(a.side, z, game.moves.size, a.until, a.kind).also { n -> plays.forEach { if (it.armour === a) it.armour = n } } }
        said.remove(side); armourKey = null; expected = null; way = null; trail = null; marks = emptyList(); mismatchSince = null; wrongBot = null
        if (m.captured != null) { takenBefore[side] = takenBefore.getValue(side) + m.captured; emit(Ev.attack(PieceKind.of(m.piece)), side, "square" to m.to) }
        if (m.card == BattleCards.SECOND) back[side.opposite] = back.getValue(side.opposite) + m.piece
        if (m.card == BattleCards.WOLVERINE) { wolf = m.to; wolfMissed = m.captured == null }
        inPlay?.takeIf { it.side == side }?.let(::spent); fixPlay(side)
        asked.clear(); ruled = false; emit("board_changed", side, "card" to (m.card ?: ""))
        // It took an armoured piece and there is nothing else to take: that was the move.
        if (wolf != null && turnMoves()!!.isEmpty()) { stopBiting(side); if (isBot(side)) say(side.opposite, Msg("bot_wolverine_move", "piece_the_" + m.piece.lowercaseChar(), m.from, m.to), 9000); host.keep(); return }
        host.keep()
        if (game.setupDifferences.isEmpty()) startTurn(now)
        else { changeMove = m.takeIf { isBot(side) }; changeLine = if (m.card == BattleCards.SECOND) Msg(if (isBot(side)) "bot_second_back" else "second_back", "piece_the_" + m.piece.lowercaseChar(), m.to) else if (isBot(side) && m.card != null && m.from != m.to) Msg("bot_" + m.card + "_move", "piece_the_" + m.piece.lowercaseChar(), m.from, m.to, m.via ?: "") else null; status = changeLine ?: Msg("sync_left", game.setupDifferences.size) }
        if (!isBot(side)) say(side, if (wolf != null) wolfLine() else Msg("card_your_move"), if (wolf != null) -1 else 6000)
        else if (m.card == BattleCards.WOLVERINE && m.captured == null) say(side.opposite, Msg("bot_wolverine_missed"), 6000)
    }
    /** Undone on paper: enough for the plate, which only asks what stood on the squares of [m]. */
    private fun beforeChange(m: ChessMove): CharArray = game.position.board.copyOf().also { b ->
        when (m.card) { BattleCards.RAM -> m.via?.let { b[BoardFen.index(m.to)] = b[BoardFen.index(it)] }; BattleCards.BODYGUARD -> b[BoardFen.index(m.to)] = b[BoardFen.index(m.from)]; else -> {} } }
    private fun fixPlay(side: PieceColor) { playsNow(side).lastOrNull()?.fixed = true }
    /** Pieces that came back from those a side had taken. */
    private val back = mutableMapOf(PieceColor.WHITE to "", PieceColor.BLACK to "")
    /** Its first throw missed: the second capture is the second try. */
    private var wolfMissed = false
    private fun wolfLine() = Msg(if (wolfMissed) "use_wolverine_missed" else "use_wolverine_again")
    /** Wolverine has had enough. */
    private fun stopBiting(side: PieceColor) {
        val sq = wolf ?: return; val pos = game.position; val now = host.now(); wolf = null; settled = null; note = null
        handle(game.settle(ChessMove("wolverine:stop", sq, sq, pos.board[BoardFen.index(sq)], null, null, castle = false, enPassant = false, fenAfter = pos.passed().fen, card = BattleCards.WOLVERINE), now), now)
    }

    // ------------------------------------------------------------------ battle: cards

    /** A card that was played and waits for the board: a piece to choose, the move it is, the capture it is for. Until then it can go back. */
    class InPlay(val side: PieceColor, val card: CardType, val was: Hand.Kept) { /** The piece in the hand for the armour, and those that may have it. */ var lifted: String? = null; var may: Set<String> = emptySet(); var spent = false; var play: Play? = null }
    var inPlay: InPlay? = null; private set
    /** After a miss, with Second chance in the hand: that capture may be thrown for once more. Everything waits for the answer. */
    var chance: Fight? = null; private set
    /** The moves played when the last card was played: no way back past it. */
    private var cardPly = -1

    /** A mark that lies on the piece that stood on [from] at [ply], put there by [side]. */
    class Armour(val side: PieceColor, val from: String, val ply: Int, val until: Int, val kind: CardMark = CardMark.ARMOUR)
    private val armours = mutableListOf<Armour>()
    private var armourKey: Any? = null
    private var armourNow: Map<String, Armour> = emptyMap()
    /** Where the armour is now: it follows its piece from move to move and ends by itself. */
    private fun armoured(): Map<String, Armour> {
        if (armours.isEmpty()) return emptyMap()
        val key = Triple(game.lastMove, armours.size, game.plies)
        if (key == armourKey) return armourNow
        armourKey = key
        val moves = game.moves
        armourNow = armours.filter { moves.size < it.until }.mapNotNull { a -> moves.drop(a.ply).fold(a.from as String?) { sq, m -> sq?.let { Battle.follow(it, m) } }?.let { it to a } }.toMap()
        return armourNow
    }
    /** Squares with a mark and the turns it still lasts. */
    fun armour(): Map<String, Int> = armoured().mapValues { (_, a) -> (a.until - game.moves.size + 1) / 2 }
    /** What lies on a piece, by square. */
    fun marksOn(): Map<String, CardMark> = marksNow()

    /** Until 0.7 the card gave a second throw after a miss. */
    private fun mayChance(side: PieceColor) = false

    private fun offerChance(f: Fight) {
        val side = pieceColor(f.move.piece)
        fight = f; chance = f; sure = true; rolling = null; throwing = false
        host.keep()
        emit("chance_offer", side)
        if (!isBot(side)) { say(side, Msg("use_second_chance", f.need), -1); showHands(); host.changed(); return }
        // Maia: for a piece, or when her gems are full anyway.
        val h = hands.getValue(side)
        val wants = Tactics.value(f.target) >= 3 || h.mana >= h.manaMax || rnd.nextFloat() < BattleBot.notices(player(side).elo) / 2
        val e = epoch
        host.changed()
        host.post(REST_MS) {
            if (epoch != e || ended != null || chance !== f) return@post
            if (!wants) { decided(f); return@post }
            host.fx().botPlayCard(side, CardType.SECOND_CHANCE) { landed -> if (epoch == e && ended == null && chance === f && (!landed || !takeChance())) decided(f) }
        }
    }

    /** The card Second chance: the same capture, one new throw. */
    fun takeChance(): Boolean {
        val f = chance ?: return false
        val side = pieceColor(f.move.piece); val h = hands.getValue(side)
        if (h.play(h.cards.indexOf(CardType.SECOND_CHANCE)) == null) return false
        chance = null; cardPly = game.moves.size
        cardPlayed(side, CardType.SECOND_CHANCE, isBot(side))
        openFight(f.move, again = true)
        return true
    }
    /** "No": the miss stands. */
    fun leaveChance() { chance?.let { note = null; decided(it) } }

    private fun options(side: PieceColor, card: CardType, /** Already paid for it. */ paid: Int = if (inPlay?.card == card) rules.cost(card) else 0): List<ChessMove> {
        val l = ask(side).options(card)
        // The first gem is paid with the card.
        return if (card == CardType.RESURRECT) (hands.getValue(side).mana + paid).let { g -> l.filter { rules.raisePrice(it.piece) <= g } } else l
    }

    /** [card] was taken from the hand; from now on the board says what it does. */
    private fun begin(side: PieceColor, card: CardType, was: Hand.Kept) {
        val p = InPlay(side, card, was); inPlay = p; p.play = plays.lastOrNull()
        when (card) {
            CardType.ARMOUR, CardType.NINE_LIVES, CardType.PORCUPINE, CardType.FREEZE -> { p.may = (0 until 64).map(BoardFen::square).filterTo(HashSet()) { mayWear(side, it, card) }; game.choosing = true; if (p.may.isEmpty()) { cancelCard(); say(side, Msg("no_use_" + card.id), 5000); return } }
            CardType.SECOND_CHANCE -> { val m = options(side, card).firstOrNull(); land(side, card) { if (inPlay !== p) return@land; if (m == null) { cancelCard(); say(side, Msg("no_use_second_chance"), 5000) } else { inPlay = null; fixPlay(side); cardPly = game.moves.size; fellPly = pliesPlayed; openFight(m) } }; return }
            else -> if (card.moves) { inPlayMoves = options(side, card); if (inPlayMoves!!.isEmpty()) { cancelCard(); say(side, Msg("no_use_" + card.id), 5000); return }; handle(game.cardMoves(inPlayMoves, host.now()), host.now()) }
        }
        land(side, card) { if (inPlay === p && fight == null) say(side, Msg("use_" + card.id), -1) }
    }

    /** Its gems are gone for good. */
    private fun spent(p: InPlay) { p.spent = true; if (inPlay === p) inPlay = null; cardPly = game.moves.size }

    /** "Not now": the card goes back to the hand with its gems, as if it was never played. */
    fun cancelCard(): Boolean {
        biting?.let { stopBiting(it); return true }
        val p = inPlay?.takeIf { !it.spent && fight == null && !isBot(it.side) } ?: return false
        note = null
        handBack(p)
        val now = host.now()
        game.choosing = false; inPlayMoves = inPlayMoves ?: emptyList(); noCard(now)
        showHands(); host.changed()
        return true
    }
    private fun handBack(p: InPlay) {
        inPlay = null
        hands.getValue(p.side).back(p.was); plays.remove(p.play)
        cardsPlayed[p.side] = cardsPlayed.getValue(p.side) - 1
        emit("card_back", p.side, "card" to p.card.id)
    }

    /** Armour: the piece that is lifted and put back gets it. */
    private fun pickPiece() {
        val p = inPlay?.takeIf { it.card.mark != null && !isBot(it.side) } ?: return
        val have = game.boardRead?.let { BoardFen.expand(it) } ?: return; val was = game.position.board
        val off = (0 until 64).filter { have[it] != was[it] }
        if (off.isEmpty()) { p.lifted?.let { putArmour(p, it) }; return }
        val sq = BoardFen.square(off[0])
        if (off.size == 1 && have[off[0]] == ' ') {
            if (sq in p.may) { if (p.lifted != sq) { p.lifted = sq; say(p.side, Msg("use_armour_back"), -1) } }
            else { p.lifted = null; if (pieceColor(was[off[0]]) == p.side == (p.card != CardType.FREEZE)) say(p.side, Msg(if (was[off[0]].lowercaseChar() == 'k') "use_armour_king" else if (sq in armoured()) "use_armour_two" else "use_mark_other"), -1) }
        } else if (off.none { have[it] == ' ' } || off.size > 2) p.lifted = null
    }
    private fun mayWear(side: PieceColor, sq: String, card: CardType = CardType.ARMOUR) = game.position.board[BoardFen.index(sq)].let { it != ' ' && pieceColor(it) == (if (card == CardType.FREEZE) side.opposite else side) &&
        it.lowercaseChar() != 'k' && (it.lowercaseChar() != 'q' || card == CardType.ARMOUR || card == CardType.FREEZE) } && sq !in armoured() && (card != CardType.FREEZE || BattleCards.beforeFreeze(game.position, marksNow(), sq).isNotEmpty())
    /** So long a mark of [card] lies, in half moves. */
    private fun lasts(card: CardType) = if (card == CardType.ARMOUR || card == CardType.NINE_LIVES) 2 * rules.armourTurns else 2

    private fun putArmour(p: InPlay, sq: String) {
        spent(p)
        armours += Armour(p.side, sq, game.moves.size, game.moves.size + lasts(p.card), p.card.mark!!).also { a -> p.play?.armour = a }
        game.choosing = false; val now = host.now(); asked.clear(); inPlayMoves = emptyList(); noCard(now)
        val piece = "piece_the_" + game.position.board[BoardFen.index(sq)].lowercaseChar()
        if (!isBot(p.side)) say(p.side, Msg((if (p.card == CardType.ARMOUR) "armour" else p.card.id) + "_on", piece, sq, rules.armourTurns), 7000)
        emit("armour_on", p.side, "square" to sq)
        host.keep(); showHands(); host.changed()
    }

    /** Maia's card is on the table: what it does, and then her move. */
    private fun botCard(side: PieceColor, plan: BattleBot.Plan, then: (() -> Unit)? = null) {
        val e = epoch; val fen = game.position.fen; val m = plan.move
        fun go(f: () -> Unit) = host.post(if (setup.botSpeed == "fast") 1200 else 1800) { if (epoch == e && game.position.fen == fen && ended == null && sideToMove == side && expected == null && fight == null) f() }
        fun play() { if (m.captured != null && !game.position.inCheck && game.startFight(m.uci)) openFight(m) else expectBot(side, m) }
        say(side.opposite, if (plan.square != null) Msg("bot_" + (if (plan.card == CardType.ARMOUR) "armour" else plan.card.id + "_on"), "piece_the_" + game.position.board[BoardFen.index(plan.square)].lowercaseChar(), plan.square) else Msg("bot_card", "bot_" + plan.card.id), -1)
        botWaitSince = host.now()
        when (plan.card) {
            CardType.ARMOUR, CardType.NINE_LIVES, CardType.PORCUPINE, CardType.FREEZE -> { armours += Armour(side, plan.square!!, game.moves.size, game.moves.size + lasts(plan.card), plan.card.mark!!).also { a -> playsNow(side).lastOrNull()?.armour = a }; emit("armour_on", side, "square" to plan.square); botPoint(side, plan.square) }
            CardType.SECOND_CHANCE -> { fellPly = pliesPlayed; cardPly = game.moves.size; fixPlay(side); go { openFight(m) }; host.keep(); showHands(); host.changed(); return }
            CardType.RAM, CardType.BODYGUARD, CardType.RESCUE, CardType.WOLVERINE -> { fixPlay(side); if (need(m) > Battle.SURE) { inPlayMoves = options(side, plan.card, rules.cost(plan.card)).ifEmpty { listOf(m) }; game.cardMoves(inPlayMoves, host.now()) }
                go { if (need(m) > Battle.SURE && game.startFight(m.uci)) { openFight(m); return@go }; handle(game.change(m, host.now()), host.now()); host.changed() }; host.keep(); showHands(); host.changed(); return }
            else -> { inPlayMoves = options(side, plan.card, rules.cost(plan.card)).ifEmpty { listOf(m) }; game.cardMoves(inPlayMoves, host.now()) }
        }
        host.keep(); showHands(); host.changed()
        if (plan.square != null) { asked.clear(); inPlayMoves = emptyList(); noCard(host.now()) }
        go { then?.invoke() ?: play() }
    }

    /** Battle: her Fire Dragon first; when it has burnt its cards she makes her move. */
    private fun botDragon(side: PieceColor, m: ChessMove) {
        val e = epoch; val fen = game.position.fen
        botWaitSince = host.now(); host.keep(); showHands()
        land(side, CardType.FIRE_DRAGON) {
            dragon(side); botWaitSince = host.now()
            fun on(ms: Long) { host.post(ms) { if (epoch != e || game.position.fen != fen || ended != null || sideToMove != side || expected != null || fight != null) return@post
                if (seeking) on(300) else if (m.captured != null && !game.position.inCheck && game.startFight(m.uci)) openFight(m) else expectBot(side, m) } }
            on(if (setup.botSpeed == "fast") 1200 else 1800)
        }
    }

    /** The pieces went back before the throw: as if nothing was lifted. */
    private fun closeFight() {
        val f = fight ?: return
        fight = null; rolling = null; throwing = false
        spare.addAll(f.rolls)
        host.fx().cancelDice()
        emit("fight_cancel", sideToMove)
        inPlay?.takeIf { !isBot(it.side) }?.let { say(it.side, Msg("use_" + it.card.id), -1) }
        host.changed()
    }

    /** Hit: now the capture has to be made on the board. */
    private fun landed(m: ChessMove) {
        val side = pieceColor(m.piece)
        if (isBot(side)) { expected = side to m; expectedForced = false; showExpected(m) }
        else { status = Msg("none"); say(side, landLine(m), -1) }
    }
    private fun landLine(m: ChessMove) = Msg(if (m.enPassant) "fight_land_passant" else if (m.promotion != null) "fight_land_promote" else "fight_land", "piece_" + m.piece.lowercaseChar(), m.to)

    private fun onMiss(pm: PlayedMove, now: Long) {
        val side = pm.color; val m = pm.move
        expected = null; mismatchSince = null; wrongBot = null; marks = emptyList(); detail = null; note = null; trail = null
        captureStreak[side] = 0
        rewarded[side] = maxOf(rewarded.getValue(side), ownMoves(side))
        if (m.card != null) cardPly = pm.ply - 1
        inPlay = null
        backFrom = m
        while (evals.size > pm.ply) evals.removeAt(evals.size - 1)
        evals.add(null)
        analyzeEval(pm.ply, game.position)
        val f = settled; settled = null
        if (m.card == CardMoves.RAISE || f == null && m.captured == null) { backLine = null; return }
        val own = "piece_the_" + m.piece.lowercaseChar(); val foe = "piece_the_" + (f?.target ?: m.captured!!).lowercaseChar(); val at = f?.move?.to ?: m.captureSquare!!
        backLine = if (f == null) Msg("fight_back", own, m.from, foe, at) else if (f.tie) Msg("duel_tie") else if (f.move.card == BattleCards.HAWK) Msg("hawk_hit", foe, own, m.from)
            else if (f.hit) Msg("duel_off", foe, at) else Msg("duel_off", own, m.from)
        if (!isBot(side)) say(side, backLine!!, -1)
        else say(side.opposite, if (f == null) Msg("fight_bot_miss") else backLine!!, 6000)
    }

    /** After a miss, with the board as it was. */
    private fun turnPassed() {
        val side = sideToMove
        emit(Ev.TURN_CHANGE, side)
        if (setup.clock) emit(Ev.CLOCK_SWITCH, side)
        if (note?.side == side.opposite) note = null
    }

    /** What the hands still have to do after a throw, square by square: put down, take away; the piece that blinks goes up. */
    /** A card of Maia's changed the board: like her moves, what moves blinks and its new square is steady. Red is only for a piece that has nothing to do there. */
    private fun changeLights(m: ChessMove, c: IntArray, now: Long) {
        val have = game.boardRead?.let { BoardFen.expand(it) } ?: return; val part = setOfNotNull(m.from, m.to, m.via)
        for (sq in game.setupDifferences) { val i = BoardFen.index(sq); c[i] = when {
            have[i] == ' ' -> Status.BOT_TO.color
            m.captured != null && sq == m.captureSquare && have[i] == m.captured -> Status.TAKE.color
            sq in part -> Status.BOT_MOVE.color
            else -> Status.ILLEGAL.color
        } }
    }
    private fun fightLights(c: IntArray, now: Long) {
        val have = game.boardRead?.let { BoardFen.expand(it) } ?: return
        val won = game.landing
        val want = won?.let { BoardFen.expand(it.placementAfter)!! } ?: game.position.board
        val bot = won != null && isBot(pieceColor(won.piece))
        val wrong = game.setupDifferences
        for (i in 0 until 64) {
            val sq = BoardFen.square(i)
            if (won == null) {
                if (sq in wrong) c[i] = if (have[i] != ' ') Status.ILLEGAL.color else (if (pieceColor(want[i]) == PieceColor.WHITE) Status.BACK_WHITE else Status.BACK_BLACK).color
            } else if (have[i] != want[i]) {
                val mine = have[i] != ' ' && pieceColor(have[i]) == pieceColor(won.piece)
                c[i] = when {
                    sq == won.to && mine -> 0  // a promotion: any piece will do
                    sq == won.from && mine -> if (bot) Status.BOT_MOVE.color else Status.HINT_PIECE.color
                    sq == won.to && have[i] == ' ' -> if (bot) Status.BOT_TO.color else Status.FIGHT_LAND.color
                    have[i] == ' ' -> (if (pieceColor(want[i]) == PieceColor.WHITE) Status.BACK_WHITE else Status.BACK_BLACK).color
                    sq == won.captureSquare -> if (bot && !won.enPassant) Status.TAKE.color else Status.SETUP_WRONG.color
                    else -> Status.ILLEGAL.color
                }
            }
        }
    }

    private fun start(now: Long) {
        epoch++
        guide = null
        // The wave runs once, when a game really begins; not when one goes on.
        if (restored == null) happyAt = now
        // A continued game, also one saved before this was kept, or a set up position.
        if (game.moves.isEmpty() || restored?.has("tail") == true) for (c in PieceColor.entries) takenBefore[c] = restored?.optJSONObject(c.name)?.optString("taken", "-")?.takeIf { it != "-" } ?: Taken.fromBoard(game.position.board, c)
        emit(Ev.SETUP_DONE)
        emit(Ev.GAME_START, null, "battle" to setup.battle)
        evals.clear(); evals.add(null)
        analyzeEval(0, game.position)
        if (hands.values.any { it.enabled }) emit(Ev.DECK_SHUFFLE)
        val fr = firstRun?.takeIf { !it.game2 }
        for ((c, h) in hands) if (h.enabled) {
            h.cards.clear()
            // "fresh": he was not in the game this one goes on from, so he begins as in a new one ([PlayOn]).
            restored?.optJSONObject(c.name)?.takeIf { !it.optBoolean("fresh") }?.let { o ->
                h.extra = o.optInt("pouch").coerceIn(0, (rules.gemsMost - h.help.manaMax).coerceAtLeast(0))
                h.restore(o.optString("cards").split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }.map { if (rules.cardWeights[it] == 0) it.now else it }.distinct(), o.optInt("mana"))
                o.optString("gone").split(',').map { id -> CardType.entries.firstOrNull { it.id == id } }.let { h.played = it[0]; h.swapped = it.getOrNull(1) }
                if (c in picks) h.hold = o.optInt("hold"); drawnAt[c] = o.optInt("drew", o.optInt("moves")); if (o.has("burnt")) burnt[c] = o.optInt("burnt"); gemmed[c] = o.optInt("gemmed", 1)
                ahead.getValue(c) += o.optString("ahead").split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }
                for (card in h.cards) emit(Ev.DEAL, c, "card" to card.id)
                if (h.cards.isEmpty()) emit("empty_hand", c)
            }?.let { continue }
            if (h.help.earlyUntil > 0) {
                if (!isBot(c)) ahead.getValue(c) += if (startHandFixed == true || fr != null && c == fr.side) rules.firstGames else rules.firstCards
                // The Shield is in the hand from the start (owner, 12-29); a guided first game shows it after the first move.
                val a = ahead.getValue(c); val start = (0 until h.help.startCards).mapNotNull { a.removeFirstOrNull()?.takeIf(h::add) }
                if (start.isNotEmpty() && forcedOf(c) == null) { if (fr == null || c != fr.side) for (card in start) emit(Ev.DEAL, c, "card" to card.id); continue }
                h.cards.removeAll(start); emit("empty_hand", c)
            }
            // Eerste avontuur: her hand stays empty until move 4. Her first games use the fixed start hand.
            if (fr != null && c == fr.side) continue
            val fixed = startHandFixed?.takeIf { isHelped(c) && !isBot(c) && h.help.earlyUntil == 0 }?.let { rules.startHand }
            val dealt = forcedOf(c)?.filter { h.add(it) }
                ?: fixed?.distinct()?.filter { h.add(it) } ?: h.deal(deck, never(c)) { useful(it, c, startsWith(c)) }
            for (card in dealt) emit(Ev.DEAL, c, "card" to card.id)
        }
        val strongWhite = rules.learnerStrongSide(setup)
        for (c in PieceColor.entries) {
            val h = hands.getValue(c)
            val strong = strongWhite != null && (c == PieceColor.WHITE) == strongWhite
            if (fr != null && c == fr.side) continue
            if (!setup.battle && (h.enabled && h.help.earning || strong)) {
                val kept = restored?.optJSONObject(c.name)?.optJSONObject("mission")
                val m = if (kept != null) missionPool.firstOrNull { it.id == kept.optString("id") }?.let { Mission(it, c).restore(kept) } ?: continue else Mission.pick(missionPool, c, strong, rnd, poolFor(strong)) ?: continue
                missions[c] = m
                if (!m.open) continue
                emit(Ev.MISSION_SHOWN, c, "mission" to m.id, "title" to m.def.title, "text" to m.def.text)
            }
        }
        if (setup.clock) { clockAt = now; emit(Ev.CLOCK_START) }
        firstRun?.let { f -> firstLine(if (f.game2) "eval" else "lift") }
        game.landing?.let { m ->
            // Left between the throw and the capture: the throw stands.
            turnStart = now; landed(m); return
        }
        resumed?.let { (f, offer) ->
            resumed = null; turnStart = now
            if (offer) offerChance(f.copy(need = need(f.move), armour = if (f.move.captureSquare in armoured()) 1 else 0)) else openFight(f.move, f.again, f.rolls)
            return
        }
        if (restored?.let { resumeTail(it, now) } == true) return
        startTurn(now)
        restored?.let(::resumeTurn)
        if (setup.dice && pliesPlayed == 0) (if (setup.twoHumans) sideToMove else PieceColor.entries.first { !isBot(it) }).let { say(it, Msg("fight_intro"), 12_000) }
    }

    // ------------------------------------------------------------------ Eerste avontuur (UX 2)

    /**
     * The first adventure: things appear when they first matter. A lift, the white lights, Maia's blue move; on her
     * move 4 Ambush and Advisor, whose first throw comes out high; Shield at the first danger; her
     * mission on move 6; the eval gauge in game 2. [game2] is the second game: only the gauge is new.
     */
    class FirstRun(val side: PieceColor, val game2: Boolean) {
        var lifted = false; var botShown = false; var cards = false; var throwArmed = false; var tip = false
        var lookout = false; var mission = false; var dragged = false
        val guided get() = !game2 && !(cards && tip)
    }
    var firstRun: FirstRun? = null
    /** Speaks a line of texts "ui.first.<key>" (set by the screen). */
    var onFirstLine: ((key: String, side: PieceColor) -> Unit)? = null
    /** The first own move in it: from now on it counts as seen. Not before, the game can be made again or left ([First]). */
    var onFirstMove: (() -> Unit)? = null
    /** Fixed start hand ([Rules.startHand]) in her first games; null = deal from the deck. */
    var startHandFixed: Boolean? = null
    private fun forcedOf(c: PieceColor) = if (c == PieceColor.WHITE) forcedHand else forcedHandBlack

    private fun firstLine(key: String) { val f = firstRun ?: return; emit("first_adventure_beat", f.side, "beat" to key); onFirstLine?.invoke(key, f.side) }

    /** Gauge, hand, mission and Active row are hidden until their beat. */
    val firstHidesHand get() = firstRun?.let { !it.game2 && !it.cards } ?: false
    val firstHidesMission get() = firstRun?.let { !it.game2 && !it.mission } ?: false
    val firstHidesEval get() = firstRun?.let { !it.game2 } ?: false

    private fun firstOnTurn(side: PieceColor) {
        val f = firstRun ?: return
        if (f.game2 || side != f.side || isBot(side)) return
        val own = ownMoves(side)
        val h = hands.getValue(side)
        if (h.help.earlyUntil > 0) {
            // Her cards come by the normal pace, each said once.
            if (!f.cards && own >= 1 && h.cards.isNotEmpty()) { f.cards = true; f.throwArmed = true; for (c in h.cards) emit(Ev.DEAL, side, "card" to c.id); emit(Ev.HANDOUT, side); firstLine("card"); showHands() }
            if (!f.dragged && CardType.ADVISOR in h.cards) { f.dragged = true; host.post(2500) { if (firstRun === f && ended == null && question == null) firstLine("drag") } }
        } else if (!f.cards && own >= 3) {
            f.cards = true; f.throwArmed = true
            for (c in listOf(CardType.AMBUSH, CardType.ADVISOR)) if (c !in h.held && h.add(c)) emit(Ev.DEAL, side, "card" to c.id)
            emit(Ev.HANDOUT, side)
            firstLine("cards")
            // Not over a question that opened meanwhile.
            fun drag() { host.post(2500) { if (firstRun === f && ended == null) if (question != null) drag() else firstLine("drag") } }
            drag()
            showHands()
        }
        if (!f.lookout && f.cards && dangers.isNotEmpty()) {
            f.lookout = true
            if (h.help.earlyUntil == 0 && CardType.SHIELD !in h.held && h.add(CardType.SHIELD)) emit(Ev.DEAL, side, "card" to CardType.SHIELD.id)
            firstLine("danger")
            showHands()
            openQuestion(Question(side))
        }
        if (!f.mission && own >= 5) {
            f.mission = true
            Mission.pick(missionPool, side, false, rnd, poolFor(false))?.let { m ->
                missions[side] = m
                emit(Ev.MISSION_SHOWN, side, "mission" to m.id, "title" to m.def.title, "text" to m.def.text)
            }
            if (rules.missions) firstLine("mission")
        }
    }

    private fun firstOnEvent(id: String, side: PieceColor?) {
        val f = firstRun ?: return
        if (f.game2) return
        when {
            id.startsWith("lift_") && side == f.side && !f.lifted -> { f.lifted = true; firstLine("targets") }
            id == Ev.BOT_MOVE_SHOWN && !f.botShown -> { f.botShown = true; firstLine("bot") }
            id == Ev.DICE_THROW && side == f.side && f.throwArmed -> { f.throwArmed = false; firstLine("throw") }
            id == "hint_shown" && side == f.side && !f.tip -> { f.tip = true; firstLine("tip") }
        }
    }

    private fun poolFor(strong: Boolean) = if (setup.preset != Preset.LEARNER) null else rules.missionPools[if (strong) "learnerOther" else "learnerHelped"]

    /** Cards played per side, for the "Hulp gebruikt" strip. */
    val cardsPlayed = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    fun guardsUsedBy(side: PieceColor) = guardsUsed.getValue(side)

    /** "Overslaan": everything at once, never again. */
    fun skipFirst() {
        val f = firstRun ?: return
        firstRun = null
        val h = hands.getValue(f.side)
        if (h.enabled && h.cards.isEmpty()) for (c in h.deal(deck) { useful(it, f.side, startsWith(f.side)) }) emit(Ev.DEAL, f.side, "card" to c.id)
        if (missions[f.side] == null && h.enabled && h.help.earning) Mission.pick(missionPool, f.side, false, rnd, poolFor(false))?.let { m ->
            missions[f.side] = m
            emit(Ev.MISSION_SHOWN, f.side, "mission" to m.id, "title" to m.def.title, "text" to m.def.text)
        }
        emit("first_adventure_skip", f.side)
        showHands(); host.changed()
    }

    private fun startTurn(now: Long) {
        if (ended != null || game.phase != OtbPhase.PLAYING) return
        pendingTurn = false
        val side = sideToMove
        showPromotion(now)
        seeOpening()
        if (rolling == side) { host.changed(); return }  // the board was touched during a throw: the throw goes on
        question?.let { emit("question_close", it.side) }
        turnStart = now; lifted = false; reveal = 0; question = null; longThinkSent = 0; guardSquare = null; idleJiggled = false
        marks = litDoor; litDoor = emptyList(); detail = null; hintNow = null
        endBlocked()
        if (setup.battle && inPlay == null) noCard(now)
        if (ended != null || game.phase != OtbPhase.PLAYING) return
        choice?.takeIf { it.card == CardType.UPGRADE }?.let { notUsed(it.side, it.card, Msg("card_kept")) }
        // The three stay open while the move is only tried: the answer comes with the real one.
        choice = null; if (doors?.ply != pliesPlayed) doors = null; if (ball?.ply != pliesPlayed) ball = null; if (scales?.ply != pliesPlayed) scales = null; if (tracking?.ply != pliesPlayed) tracking = null
        if (spied?.let { it.ply != pliesPlayed && it.ply + 1 != pliesPlayed } == true) spied = null
        askCards()
        // The board already shows the answer to it: rewards and counters go on, but no question, warning or tip any more.
        val answered = game.replying && !isBot(side)
        dangers = Tactics.dangers(game.position, side)
        dangerCount = dangers.size
        val risk = dangers.map { it.square + game.position.board[BoardFen.index(it.square)] }.toSet()
        val fresh = lookedAt.add(game.position.placement + side) && (risk - inDanger[side].orEmpty()).isNotEmpty()
        inDanger[side] = risk
        alarm = if (fresh && !answered && !isBot(side) && player(side).help.threats != ThreatHelp.OFF) Alarm(side) else null
        val help = player(side).help
        val e = expected
        if (e != null && e.first == side) { showExpected(e.second); return }
        answering = false
        turnGem(side); payChest(side); payLoot(side)
        regrow[side]?.takeIf { ownMoves(side) >= it }?.let { regrow -= side; draw(side, null) }
        turnCard(side)
        if (firstRun != null && !answered) { firstOnTurn(side); if (question != null) { host.changed(); return } }
        if (dangers.isNotEmpty() && !answered) when (help.threats) {
            ThreatHelp.SENSE, ThreatHelp.GUARD -> {
                if (hands.getValue(side).cards.any { it == CardType.ADVISOR || it == CardType.SHIELD || it == CardType.CRYSTAL_BALL || it == CardType.SPY }) host.fx().jiggle(side)
                emit(Ev.THREAT_SENSE, side, "count" to dangers.size)
                detail = Msg("sense", dangers.size)
            }
            ThreatHelp.ALWAYS -> {
                reveal = 2
                emit(dangers.first().idea.takeIf { it == Ev.FORK } ?: Ev.HANGING_PIECE, side, "square" to dangers.first().square)
                detail = Msg("idea_" + dangers.first().idea)
            }
            ThreatHelp.OFF -> {}
        }
        // No "White to move" line (BUILD-SPEC 7): lit gems and the jiggling hand say whose turn it is.
        if (isBot(side)) (restUntil - now).let { wait -> val e = epoch; if (wait > 0) { val until = restUntil; host.post(wait) { if (epoch == e && restUntil == until && ended == null && sideToMove == side && expected == null && fight == null) botTurn(host.now()) } } else botTurn(now) }
        else { status = Msg("none"); if (!answered) { hunt(side); goOn(side) }; if (doors != null) hintsNow().lastOrNull { it.card == CardType.THREE_DOORS }?.let(::showHint); if (wolf != null) say(side, wolfLine(), -1); tellOpening(side) }
        openPick(side)
        settle()
        host.changed()
    }

    private fun sanOf(m: ChessMove) = if (m.card != null) game.position.san(m) else runCatching { ChessPosition.fromFen(game.position.fen).san(m) }.getOrDefault(m.uci)

    private fun shownMove(m: ChessMove, bot: Boolean): Msg {
        val piece = "piece_" + m.piece.lowercaseChar(); val taken = m.captured?.takeIf { !m.enPassant }?.let { "piece_the_" + it.lowercaseChar() }; val promo = m.promotion?.let { "piece_" + it.lowercaseChar() }
        return when {
            !bot -> Msg("replay_move", piece, m.from, m.to, "piece_the_" + m.piece.lowercaseChar())
            taken != null && promo != null -> Msg("bot_move_takes_promo", piece, m.from, taken, m.to, promo)
            taken != null -> Msg("bot_move_takes", piece, m.from, taken, m.to)
            promo != null -> Msg("bot_move_promo", piece, m.from, m.to, promo)
            else -> Msg("bot_move", piece, m.from, m.to)
        }
    }

    private fun showExpected(m: ChessMove) {
        val side = expected!!.first
        expectedSince = host.now(); knocked = false
        status = if (m.card != null) Msg("bot_" + m.card + "_move", "piece_the_" + m.piece.lowercaseChar(), m.from, m.to) else if (m.castle) Msg("castle_way") else shownMove(m, isBot(side) && !expectedForced)
        marks = listOf(Mark(m.from, m.to, Colors.BOT)); trail = null
        way = if (m.card == CardMoves.RAISE) null else Way(m, game.position.board, host.now())
        if (isBot(side) && !expectedForced) {
            emit(Ev.BOT_MOVE_SHOWN, side, "uci" to m.uci, "from" to m.from, "to" to m.to)
            if (shieldChose == game.position.fen to m.uci) emit("shield_saved", side)
            host.botMoveShown(m.uci)
            if (way == null) trail = Trail(Trail.path(m), blue = true, host.now())
        }
        host.changed()
    }

    // ------------------------------------------------------------------ Maia

    private fun botTurn(now: Long) {
        if (joining || lineBefore != null) { botWaits = epoch; return }
        val side = sideToMove
        val pos = game.position
        val me = player(side); val opp = player(side.opposite)
        val hand = hands.getValue(side)
        // She chooses when she knows what her cards can say here.
        if (hand.enabled && known(side) == null) {
            val e = epoch
            waiting += side to { a -> if (epoch == e && a.fen == pos.fen && expected == null) botTurn(host.now()) }
            return
        }
        // The first steps of the first adventure are the player's: her cards come after them, in sight.
        val guiding = firstRun?.guided == true
        if (!guiding) botSwap(side)
        // Maia obeys mana; holding an epic it cannot pay yet, it sometimes saves up instead of spending.
        val saving = !setup.battle && hand.cards.any { it.rarity == Rarity.EPIC && !hand.affordable(it) } && rnd.nextBoolean()
        val view0 = hand.cards.filter { hand.affordable(it) && (!saving || it.rarity == Rarity.EPIC) }
        if (saving) emit("mana_saving", side)
        val mayPlay = !guiding && hand.canPlay()
        val shield = shieldLeft.getValue(side) > 0
        val fen = pos.fen
        val myEpoch = epoch
        val dangerN = dangers.size
        val beforeExp = evals.getOrNull(evals.size - 3)?.let { expectedFor(evals.size - 3, side) }
        status = Msg("bot_thinking")
        botWaitSince = now
        // Two brothers: after ten moves the other one goes on.
        val turn = setup.turn(pliesPlayed); if (pliesPlayed != turnAt) { turnAt = pliesPlayed; if (pliesPlayed > 1 && turn != setup.turn(pliesPlayed - 1)) emit(Ev.CATS_TURN, side, "who" to turn!!) }
        emit(Ev.BOT_THINKING, side)
        val started = now
        val cardsSay = ask(side)
        val worn = armoured().keys; val hardNow = hard(); val allowed = if (setup.battle) game.options else null
        // Cards that work through the game, not through a move: whether they would do something now.
        val fits = view0.filterTo(HashSet()) { !it.battle && whyNot(side, it) == null && (it != CardType.PAYDAY || game.position.legalMoves.any { m -> m.captured != null }) && (it != CardType.FIRE_DRAGON && it != CardType.DOUBLE_OR_NOTHING || setup.preset != Preset.LEARNER || rnd.nextInt(rules.seldom.coerceAtLeast(1)) == 0) }
        val wolfNow = wolf; val frozen = setup.battle && frozenNow() != null; val playedNow = playsNow(side).isNotEmpty()
        val fox = foxes[side]?.takeIf { foxAsleep(side) }; val had = hadBefore(side)
        val held = waited[side].orEmpty().toMap(); val foeCards = hands.getValue(side.opposite).cards.size
        host.background {
            val saves = chestWhy(side) == null && hand.cards.any { !hand.affordable(it) }
            val sees = view0.filterTo(HashSet()) { it.looks && cardsSay.useful(it) }
            val a = if (setup.battle) analyzeSafe(pos, me.elo, opp.elo) else seen(pos, side)
            if (setup.battle) {
                val hard = needWith(hardNow); val value = { p: ChessPosition -> analyzeSafe(p, me.elo, opp.elo).expected }
                // Her moves as the marks on the board have them; a frozen piece has none.
                val all = allowed!!.associateBy { it.uci }; val hers = a.moves.mapNotNull { (x, p) -> all[x.uci]?.let { it to p } }.ifEmpty { allowed.map { it to 1f / allowed.size } }
                val m = (if (wolfNow != null) BattleBot.bite(pos, hers.map { it.first }, hard, value) else Battle.choose(pos, hers, hard, rnd, value)) ?: run { if (wolfNow != null) host.post((900 - (host.now() - started)).coerceAtLeast(0)) { if (epoch == myEpoch && game.position.fen == fen && ended == null && wolf != null && fight == null) { stopBiting(side); host.changed() } }; return@background }
                val mine = view0.filter { (worn.size < rules.effectsMax || it.mark == null) && (it != CardType.FREEZE || !playedNow) }
                // For pictures and tests: the first card of the hand that can do something.
                val demo = if (!botDemo || ownMoves(side) > 0 || !mayPlay || wolfNow != null) null else mine.firstNotNullOfOrNull { c ->
                    if (c.mark != null) (0 until 64).firstOrNull { pos.board[it].let { p -> p != ' ' && pieceColor(p) == (if (c == CardType.FREEZE) side.opposite else side) && p.lowercaseChar() !in "kq" } }?.let { BattleBot.Plan(c, m, BoardFen.square(it)) }
                    else if (c.moves) cardsSay.options(c).maxByOrNull { x -> x.captured?.let(Tactics::value) ?: 0 }?.let { BattleBot.Plan(c, it) } else null }
                val best = demo ?: if (!mayPlay || pos.inCheck || view0.isEmpty() || wolfNow != null || frozen || rnd.nextFloat() > BattleBot.notices(me.elo)) null
                    else BattleBot.choose(pos, m, mine, cardsSay, worn, hand.mana >= hand.manaMax, hard, value, cardsSay.raise.filter { rules.raisePrice(it.piece) <= hand.mana },
                        { held[it] ?: 0 }, if (CardType.FIRE_DRAGON in fits) foeCards else 0, BattleBot.misses(me.elo), /* She gets twice as many cards then. */ if (me.elo > rules.battleBotLowElo) 1.9f else 1.2f, rnd) { host.now() - started > THINK_MS }
                // Two cards when the first saves a piece that hangs and she can pay both; a weak Maia keeps to one.
                val first = best?.takeIf { it.card.isMove && it.card != CardType.WOLVERINE && me.elo > rules.battleBotLowElo && CardType.ARMOUR in mine && (if (it.card == CardType.RESURRECT) rules.raisePrice(it.move.piece) else rules.cost(it.card)) + rules.cost(CardType.ARMOUR) <= hand.mana }
                    ?.let { BattleBot.guard(pos, it.move, worn, 3) }?.let { BattleBot.Plan(CardType.ARMOUR, best.move, it) }
                fun playPlan(plan: BattleBot.Plan, then: BattleBot.Plan?) {
                    fixPromotion()
                    host.fx().botPlayCard(side, plan.card) { landed ->
                        if (epoch != myEpoch || game.position.fen != fen || ended != null || expected != null || fight != null) return@botPlayCard
                        val h = hands.getValue(side)
                        if (landed && h.play(h.cards.indexOf(plan.card)) != null) {
                            cardPly = game.moves.size; cardPlayed(side, plan.card, bot = true); botWaitSince = host.now()
                            if (plan.card == CardType.FIRE_DRAGON) botDragon(side, m) else land(side, plan.card) { botCard(side, plan, then?.let { { playPlan(it, null) } }) }
                        } else { showHands(); if (m.captured != null && !pos.inCheck && game.startFight(m.uci)) openFight(m) else expectBot(side, m) }
                    }
                }
                host.post((900 - (host.now() - started)).coerceAtLeast(0)) {
                    if (epoch != myEpoch || game.position.fen != fen || ended != null || expected != null || fight != null) return@post
                    if (best != null) { if (first != null) playPlan(first, best) else playPlan(best, null); return@post }
                    if (m.captured != null && !pos.inCheck && game.startFight(m.uci)) openFight(m) else expectBot(side, m)
                }
                return@background
            }
            // What a card showed the other player is what she plays: no new choice, no card, no fox.
            told(pos, a)?.let { m -> host.post((900 - (host.now() - started)).coerceAtLeast(0)) { if (epoch == myEpoch && game.position.fen == fen && ended == null) expectBot(side, m) }; return@background }
            if (fox != null) catch(pos, had)?.let { c ->
                host.post((900 - (host.now() - started)).coerceAtLeast(0)) { if (epoch == myEpoch && game.position.fen == fen && ended == null) { spring(side, fox, c); host.post(2200) { if (epoch == myEpoch && game.position.fen == fen && ended == null) expectBot(side, c.move) } } }
                return@background
            }
            var move = pick(pos, a, pliesPlayed, side).also { host.took("opponent", host.now() - started) } ?: return@background
            val loss = rules.guardLossPawns
            fun safe(first: ChessMove): ChessMove =
                (listOf(first) + a.moves.take(5).map { it.first }).firstOrNull { Tactics.blunderLoss(pos, it, loss) == 0 } ?: first
            val risky = (shield || CardType.SHIELD in view0) && Tactics.blunderLoss(pos, move, loss) > 0
            val seen = BotView(view0, mayPlay, a.expected, beforeExp, dangerN, risky, shield, setup.clock, (clockMs.getValue(side) / 1000).toInt(), sees + fits, saves)
            val picked = (if (botDemo && ownMoves(side) == 0 && mayPlay) view0.firstOrNull { it == CardType.ADVISOR } ?: view0.firstOrNull { it == CardType.SEER } ?: view0.firstOrNull() else null)
                ?: BotPolicy.choose(seen)
            if (shield) move = safe(move)
            var prey: Hunt.Catch? = null; var door: Doors? = null
            // A sure card gives her its move, the Advisor only on a high roll; a low one a safe version of her own.
            fun strongFor(c: CardType) = if (c in PLANNED) analyzeSafe(pos, hintElo(side, c)) else null
            /** [card]: null when nothing on the board is about it: she keeps it, so its line on the screen is always true. */
            fun plan(c: CardType?): Triple<CardType, ChessMove?, ChessMove>? {
                if (c == null) return null
                if (c == CardType.AMBUSH) return Triple(c, catch(pos, had)?.also { prey = it }?.move, move)
                if (c == CardType.THREE_DOORS) { val d = openDoors(pos, side, a, had) ?: return null; door = d; return Triple(c, doorOf(d, a), safe(move)) }
                val strong = strongFor(c)
                val own = strong?.let { h -> cardsSay.moveFor(c, h.moves.map { it.first }) }
                if (own == null && c.looks) return null
                return Triple(c, own ?: strong?.let { advice.best(pos, had, it) }, safe(move))
            }
            val first = plan(picked)
            // Another one only when it clearly helps and she can pay it; as a teacher never.
            val second = first?.takeIf { setup.preset != Preset.LEARNER }?.let { f ->
                val rest = (view0 - f.first).filter { rules.cost(it) <= hand.mana - rules.cost(f.first) }
                plan(BotPolicy.second(seen.copy(hand = rest), f.first))
            }
            fun still() = epoch == myEpoch && game.position.fen == fen && ended == null
            fun play(p: Triple<CardType, ChessMove?, ChessMove>, before: ChessMove?, next: Triple<CardType, ChessMove?, ChessMove>?) {
                val (card, planned, safeMove) = p
                fixPromotion()
                host.fx().botPlayCard(side, card) { landed ->
                    if (!still()) return@botPlayCard
                    val h = hands.getValue(side)
                    if (!landed || h.play(h.cards.indexOf(card)) == null) { expectBot(side, before ?: move); showHands(); return@botPlayCard }
                    cardPlayed(side, card, bot = true)
                    fun go(r: RollResult?) {
                        botWaitSince = host.now()
                        if (card == CardType.FIRE_DRAGON) dragon(side) else if (card == CardType.DOUBLE_OR_NOTHING) payStake(side, stakeOf(side), r!!.tier) else
                        // What it did for her, in one line, until her move is on the board.
                        if (card == CardType.THREE_DOORS && door != null && planned != null) answerDoors(side, door!!, planned) else say(side.opposite, when (card) {
                            CardType.ADVISOR -> Msg(if (r!!.tier == RollTier.LOW) "bot_advisor_low" else if (r.tier == RollTier.TOP) "bot_advisor_top" else "bot_advisor")
                            CardType.SHIELD -> Msg("bot_shield", rules.shieldTurns)
                            CardType.HOURGLASS -> Msg("bot_hourglass", rules.hourglassRoll[r!!.tier.ordinal] / 60)
                            else -> Msg("bot_card", "bot_" + card.id)
                        }, -1)
                        val low = r?.tier == RollTier.LOW
                        val m = when (card) {
                            CardType.SHIELD -> { shieldLeft[side] = rules.shieldTurns; before ?: safeMove }
                            CardType.MARCHING_ORDERS -> { marchLeft[side] = rules.marchTurns; before ?: move }
                            CardType.PAYDAY -> { payLeft[side] = rules.payTurns; payGot[side] = 0; before ?: move }
                            CardType.AMBUSH -> { val f = fox(side, r!!); prey?.let { spring(side, f, it) }; planned ?: before ?: move }
                            CardType.THREE_DOORS -> planned ?: before ?: move
                            CardType.FIRE_DRAGON, CardType.DOUBLE_OR_NOTHING -> before ?: move
                            CardType.HOURGLASS -> { clockMs[side] = clockMs.getValue(side) + rules.hourglassRoll[r!!.tier.ordinal] * 1000L; before ?: move }
                            CardType.DANGER_SENSE -> { showDangers(); safeMove }
                            CardType.TIME_TRAVELLER -> move
                            CardType.TREASURE_CHEST -> { chests[side] = pliesPlayed; before ?: move }
                            else -> planned.takeIf { !low } ?: safeMove
                        }
                        if (card == CardType.ADVISOR && r?.tier == RollTier.TOP) { h.giveBack(card); playsNow(side).lastOrNull { it.card == card }?.free = true }
                        showHands()
                        fun on(ms: Long) { host.post(ms) { if (seeking && still()) on(300) else if (still()) { if (next != null) play(next, m, null) else expectBot(side, m) } } }
                        on(if (setup.botSpeed == "fast") 1200 else 1800)
                    }
                    if (card == CardType.DOUBLE_OR_NOTHING) h.spend(stakeOf(side).also { stake -> stakes[side] = stake })
                    if (throws(side, card)) throwDice(side, card) { go(it) } else land(side, card) { go(null) }
                }
            }
            host.post((900 - (host.now() - started)).coerceAtLeast(0)) {
                if (!still()) return@post
                if (first == null) expectBot(side, move) else play(first, null, second)
            }
        }
    }

    private fun expectBot(side: PieceColor, move: ChessMove) {
        botWaitSince = 0; fixPromotion()
        expected = side to move
        expectedForced = false
        showExpected(move)
    }

    // ------------------------------------------------------------------ promotion

    /** What to do with the pawn on the board: swap it, leave it there (the set has no such piece left), or nothing any more. */
    enum class PawnStep { SWAP, STAYS, STANDS, /** Another piece than the chosen one stands there. */ OTHER }
    /** A pawn of [side] became [piece] with move [ply]. [mine]: a person's, who may still choose until the other side moves. */
    class Promotion(val side: PieceColor, val ply: Int, val to: String, val piece: Char, val mine: Boolean, /** Chosen, not only the queen that is ready. */ val chosen: Boolean) {
        internal var shown = false; internal var at = 0L; /** The right piece stood there from the start. */ internal var stood = false
        /** The question about a draw: it stood there while that was asked; since when it is gone from its square. */
        internal var seen = false; internal var off: Long? = null
        /** The game ends with it: only the new piece is seen first. */
        var last = false; internal set
        /** It would be a draw, and another piece would not: that waits for a word. */
        var draw = false; internal set
        /** There is something to choose. */
        val choice get() = mine && (!last || draw)
    }
    private var promotion: Promotion? = null
    /** The moment on the screen: after every warning, until somebody goes on. */
    /** Nobody is asked any more what the pawn becomes. */
    val promotionChosen get() = promotion?.chosen != false
    val promotionNow: Promotion? get() = promotion?.takeIf { it.shown && ended == null && game.lastMove?.ply == it.ply }
    /** The end that waits until the new piece was seen, or for the choice. */
    private var ending: GameResult? = null
    /** The computer played on after this move: what the pawn became stands. */
    private var promotionFixed = -1
    private fun fixPromotion() { promotion = null; promotionFixed = game.lastMove?.ply ?: -1 }
    private val promotionOpen get() = ended == null && game.lastMove?.let { it.move.promotion != null && it.move.card == null && !isBot(it.color) && it.ply != promotionFixed } == true

    private fun promoted(pm: PlayedMove, chosen: Boolean) {
        val k = pm.move.promotion
        promotion = if (k == null || pm.move.card != null) null else Promotion(pm.color, pm.ply, pm.move.to, if (pm.color == PieceColor.WHITE) k.uppercaseChar() else k.lowercaseChar(), !isBot(pm.color), chosen)
    }
    private fun Promotion.show(now: Long) { shown = true; at = now; stood = pawnStep(this) == PawnStep.STANDS; seen = stood; off = if (stood) null else now }
    /** The turn passes: now it is seen, and the computer gives time to choose. */
    private fun showPromotion(now: Long) {
        val p = promotion?.takeIf { !it.shown && it.ply == game.lastMove?.ply } ?: return; p.show(now)
        if (p.mine && isBot(p.side.opposite)) restUntil = now + if (p.chosen) PROMO_CHOSEN_MS else PROMO_MS
    }
    /** The game ends with a new piece: that is seen first. A stalemate by a queen or a rook that another piece avoids is asked about, also when the real one was put down. */
    private fun holdEnd(r: GameResult): Boolean {
        val m = game.lastMove ?: return false; val p = promotion?.takeIf { it.ply == m.ply } ?: return false
        ending = r; p.last = true; p.show(host.now()); status = Msg("none")
        val before = ChessPosition.fromFen(m.fenBefore)
        p.draw = r.winner == null && p.mine && p.piece.lowercaseChar() in "qr" && "qrbn".any { k -> before.move(m.move.from + m.move.to + k)?.let { gameEnd(listOf(before.play(it))) == null } == true }
        if (!p.draw) host.post(PROMO_END_MS) { if (ending === r) finish(r, null) }
        host.changed(); return true
    }
    /** She taps [kind] (q, r, b or n): the queen that is ready counts as a choice too. */
    fun becomes(kind: Char) {
        val p = promotionNow?.takeIf { it.choice } ?: return; val now = host.now()
        if (p.piece.lowercaseChar() != kind) { handle(game.correctPromotion(kind), now); host.changed(); return }
        if (p.draw) { ending?.let { finish(it, null) }; return }
        if (!p.chosen) { promotion = Promotion(p.side, p.ply, p.to, p.piece, mine = true, chosen = true); if (isBot(p.side.opposite)) startTurn(now) else promotion!!.show(now) }
    }
    /** Seen: the game goes on at once. */
    fun closePromotion() {
        val p = promotionNow?.takeIf { !it.last } ?: return; promotion = null
        if (p.mine && isBot(sideToMove) && expected == null && host.now() < restUntil) { restUntil = 0; startTurn(host.now()) }
        host.changed()
    }
    /** What the real pieces say: the right one on its square is a choice, or the sign that the moment was seen. */
    private fun promotionBoard(now: Long) {
        val p = promotionNow; val at = p?.let(::pawnStep)
        if (p?.draw == true) {
            // Lifted and put back, or put there after the question could be read: it stays. A queen that quickly takes the place of the pawn is no answer yet.
            val off = p.off
            if (at != PawnStep.STANDS) { if (off == null) p.off = now }
            else if (off != null) { val kept = if (p.seen) now - off >= PROMO_LIFT_MS else now - p.at >= PROMO_READ_MS; p.seen = true; p.off = null; if (kept) becomes(p.piece.lowercaseChar()) }
        }
        else if (p != null && !p.last) when {
            p.mine && !p.chosen -> if (at == PawnStep.STANDS && !p.stood) becomes(p.piece.lowercaseChar())
            // Two players: his cards are needed again. The piece can still be changed on the board until the other one moves.
            p.mine -> if (!isBot(p.side.opposite) && (at == PawnStep.STANDS || at == PawnStep.STAYS) && now - p.at >= PROMO_TURN_MS + PROMO_CHOSEN_MS) closePromotion()
            else -> if (at == PawnStep.STANDS && !p.stood && now - p.at >= PROMO_TURN_MS) closePromotion()
        }
        // Too late to change it: which piece belongs there, and the game goes on.
        val b = game.boardPlacement?.let { BoardFen.expand(it) } ?: return
        val odd = if (p != null || ended != null || game.phase != OtbPhase.PLAYING) null else game.standIns.firstOrNull { b[BoardFen.index(it)].lowercaseChar() in "qrbn" && b[BoardFen.index(it)] != game.position.board[BoardFen.index(it)] }
        // A game that goes on later: his pawn still has to be swapped.
        val swap = if (odd == null && p == null && ended == null && game.phase == OtbPhase.PLAYING) swapAt?.takeIf { pawnStep(it, game.position.board[BoardFen.index(it)]) == PawnStep.SWAP } else null
        val key = (odd ?: swap)?.let { "$it${b[BoardFen.index(it)]}" }; if (key == oddPiece) return; oddPiece = key
        if (swap != null) { say(if (isBot(sideToMove)) sideToMove.opposite else sideToMove, Msg("promo_belongs", "piece_" + game.position.board[BoardFen.index(swap)].lowercaseChar(), swap), -1); return }
        if (odd == null) { if (note?.msg?.key == "promo_belongs") { note = null; detail = null }; return }
        say(if (isBot(sideToMove)) sideToMove.opposite else sideToMove, Msg("promo_belongs", "piece_" + game.position.board[BoardFen.index(odd)].lowercaseChar(), odd), -1)
    }
    private var oddPiece: String? = null
    /** Where his pawn still had to be swapped when the game was put away, until the next move. */
    private var swapAt: String? = null
    /** From the real pieces: a pawn that stands in for another piece is no queen in the hand. */
    fun pawnStep(p: Promotion): PawnStep = pawnStep(p.to, p.piece)
    private fun pawnStep(to: String, piece: Char): PawnStep {
        val b = game.boardPlacement?.let { BoardFen.expand(it) } ?: return PawnStep.SWAP; val at = BoardFen.index(to)
        return if (b[at] == piece) PawnStep.STANDS else if (b[at].lowercaseChar() in "qrbn" && b[at].isUpperCase() == piece.isUpperCase()) PawnStep.OTHER else if ((0 until 64).count { it != at && b[it] == piece } >= 2) PawnStep.STAYS else PawnStep.SWAP
    }

    // ------------------------------------------------------------------ events from the board

    private fun onLift(e: OtbEvent.PieceLifted, now: Long) {
        if (game.phase != OtbPhase.PLAYING) return
        val color = pieceColor(e.piece)
        // His promotion is seen when she takes up a piece for her own move.
        if (color == sideToMove && !isBot(color) && promotion?.mine == false) promotion = null
        // Taking the other side's piece off is half a capture, not a lift: no sound, no answer, and it leaves the turn's
        // one lift sound to the piece that moves. The capture sounds when it is complete.
        if (color != sideToMove) return
        if (blockedUntil != Long.MAX_VALUE) endBlocked()
        if (!game.choosing) cannotMove(e.square)
        if (setup.dice && !isBot(color) && game.position.inCheck && game.options.any { it.from == e.square && it.captured != null }) say(color, Msg("fight_check"), 8000)
        // One lift sound per turn: no spam while hovering or sliding.
        if (!lifted) { lifted = true; emit(Ev.lift(e.kind), color, "square" to e.square) }
        val q = question
        if (q != null && q.answered == null) { answer(q, e.square); return }
        if (q != null) return
    }

    /** Crystal Ball: a move that is only tried. It stands on the board, but nothing about it counts until it is kept ([keepMove]). */
    private var tryMove: PlayedMove? = null
    val trying get() = tryMove != null
    /** The tried pieces go home: their squares are lit until they stand there. */
    private var tryBack = false

    /** The answer to a try by hand, from the moment it is asked. Not for the guard: there the same square is too easily a slip. */
    private var byHand: LiftAnswer? = null
    private fun liftAnswer(now: Long) {
        val t = tryMove?.takeIf { guardSquare != null && ended == null } ?: run { byHand = null; return }
        val a = byHand?.takeIf { it.move == t.move } ?: LiftAnswer(t.move, game.position.board).also { byHand = it }
        val b = game.boardPlacement?.let { BoardFen.expand(it) } ?: return
        if (a.read(b, game.illegal != null, now)) { byHand = null; keepMove() }
    }

    /** [kept]: it was tried with the Crystal Ball, she saw the answer and plays it: no second warning. */
    private fun onMove(pm: PlayedMove, now: Long, amended: Boolean, kept: Boolean = false) {
        if (ended != null) return
        ending = null
        tryMove?.let { t ->
            tryMove = null
            // Played on without an answer on the screen: then the try was a move.
            if (pm.ply > t.ply) { ball = null; scales = null; guardSquare = null; onMove(t, now, false, kept = true) }
        }
        tryBack = false
        if (question != null && !amended) {
            // A lift was an answer, not a move: the move is taken back and the piece has to go home first.
            val q = question!!
            q.answered = q.answered ?: pm.move.from
            takebacksAllowed++
            handle(game.takeBack(now), now)
            question = q
            status = Msg("put_back")
            emit(Ev.QUESTION_WRONG, pm.color, "reason" to "moved")
            host.changed()
            return
        }
        val side = pm.color
        val exp = expected
        if (exp != null && exp.first == side) {
            // Whatever is put on the last row stands in for what he chose.
            val his = exp.second.promotion
            if (his != null && pm.move.uci != exp.second.uci && pm.move.from == exp.second.from && pm.move.to == exp.second.to) { handle(game.correctPromotion(his), now); return }
            if (pm.move.uci != exp.second.uci) { mismatchSince = mismatchSince ?: now; return }
            mismatchSince = null; wrongBot = null
            expected = null
            if (isBot(side) && !expectedForced) emit(Ev.BOT_MOVE_DONE, side, "uci" to pm.move.uci)
            expectedForced = false
        } else if (exp != null) {
            expected = null; mismatchSince = null; wrongBot = null
        }
        if (guardSquare != null) { if (ball?.answer == null) emit(Ev.BLUNDER_GUARD_IGNORED, side.opposite); guardSquare = null }
        page?.takeIf { pageAt >= 0 && it.fen == pm.fenBefore && it.side == side }?.let { p -> if (p.question) onBook(p.moves.any { it.uci == pm.move.uci }) else if (bookWant in p.answers[0].second.ids) onWanted() }
        // She moved on while a card waited for her choice: the stake stays hers, the dragon chooses itself.
        choice?.let { dropChoice() }
        takebacksAllowed = 0
        lastMoveAt = now; endBlocked()
        if (pm.move.castle) { trail = null; gold = Way(pm.move, ChessPosition.fromFen(pm.fenBefore).board, now).ends to now } else trail = Trail(Trail.path(pm.move), blue = false, now)
        note = null
        ball?.takeIf { !kept && it.side == side && it.ply == pliesPlayed - 1 && it.answer == null && game.phase == OtbPhase.PLAYING }?.let { b ->
            tryMove = pm; trail = null; gold = null; marks = emptyList(); detail = null; takebacksAllowed = 1
            gaze(b, pm.move, ChessPosition.fromFen(pm.fenAfter)); host.changed(); return
        }
        scales?.takeIf { !kept && it.side == side && it.ply == pliesPlayed - 1 && it.verdict == null && game.phase == OtbPhase.PLAYING }?.let { s ->
            tryMove = pm; trail = null; gold = null; marks = emptyList(); detail = null; takebacksAllowed = 1
            weigh(s, pm); host.changed(); return
        }
        promoted(pm, chosen = !pm.promotionAssumed); swapAt = null
        // She plays on without throwing: the die rolls by itself, so nothing waits.
        if (rolling != null && fight == null) host.fx().hurryDice()
        val before = ChessPosition.fromFen(pm.fenBefore)
        val after = ChessPosition.fromFen(pm.fenAfter)
        val m = pm.move
        if (m.card != null) {
            if (m.card == CardMoves.RAISE) hands.getValue(side).spend(rules.raisePrice(m.piece) - rules.cost(CardType.RESURRECT))
            cardPly = pm.ply - 1; inPlay = null; wolf = null; host.keep()
        }
        // A waiting card goes off: both read by name what happens until the pieces are right, and see the card that did it.
        val works = if (m.gone) (m.promotion ?: m.piece).lowercaseChar().let { p -> if (before.board.count { it == m.piece } > 1) Msg("porcupine_hit_at", "piece_the_$p", m.to) else Msg("porcupine_hit", "piece_the_$p") } else m.back?.let { Msg("nine_lives_hit", "piece_the_" + m.captured!!.lowercaseChar(), it) }
        changeLine = works
        if (works != null) { say(if (isBot(side)) side.opposite else side, works, 8000); host.fx().cardWorks(side.opposite, if (m.gone) CardType.PORCUPINE else CardType.NINE_LIVES) }
        inPlayMoves = null; ruled = false
        // Nothing was taken, so the lucky throw was not used: it stays hers.
        inPlay?.takeIf { it.side == side }?.let { p -> if (!p.spent) { handBack(p); say(side, Msg("card_unused", "card_" + p.card.id), 5000) } else inPlay = null }
        // Clock
        if (setup.clock) { emit(Ev.CLOCK_SWITCH, side.opposite); if (setup.clockBonus > 0 && ticked.add(pliesPlayed - 1)) clockMs[side] = clockMs.getValue(side) + setup.clockBonus * 1000L }
        if (!isBot(side) && now - turnStart < 2000 && game.moves.size > 2 && rnd.nextInt(4) == 0) emit(Ev.QUICK_MOVE, side)
        // Rewards once per own move number (code review 4): an amend, a forced replay or a take-back and the same
        // move again give no second crystal, shield charge, mission count or capture streak.
        val own = ownMoves(side)
        val fresh = own > rewarded.getValue(side)
        if (fresh) rewarded[side] = own
        freshMove = fresh
        if (firstRun?.side == side) onFirstMove?.let { onFirstMove = null; it() }
        moveEvents(pm, before, after, side)
        // She found what the fox smelled.
        if (!isBot(side) && foxes[side]?.let { it.sprung == pliesPlayed - 1 && it.catch?.move?.uci == m.uci } == true) emit("fox_found", side)
        if (pm.rolled && !isBot(side) && isBot(side.opposite)) restUntil = now + REST_MS
        // Found it yourself: the threatened piece moved to safety before any reveal.
        val help = player(side).help
        if (fresh && !isBot(side) && reveal == 0 && (help.threats == ThreatHelp.SENSE || help.threats == ThreatHelp.GUARD || setup.allies && help.cards)) {
            val d = dangers.firstOrNull { it.square == m.from }
            if (d != null && Tactics.dangers(after.withSide(side), side).none { it.square == m.to }) foundIt(side, d)
        }
        val shieldedMove = shieldLeft.getValue(side) > 0
        if (shieldedMove && spent.add(CardType.SHIELD to pliesPlayed - 1)) shieldLeft[side] = shieldLeft.getValue(side) - 1
        shieldLooks = side.takeIf { shieldedMove && !isBot(side) }
        if (marchLeft.getValue(side) > 0 && spent.add(CardType.MARCHING_ORDERS to pliesPlayed - 1)) march(pm, side)
        if (payLeft.getValue(side) > 0 && spent.add(CardType.PAYDAY to pliesPlayed - 1)) payday(pm, side)
        // Its last turn is over: it walks off the table.
        if (fresh) foxes[side]?.takeIf { it.sprung < 0 && it.end == own }?.let { emit("fox_gone", side); if (!isBot(side)) say(side, Msg("fox_gone"), 5000) }
        if (fresh) { tryDoor(side, m, before); learn(side, m, before) }
        // Missions
        if (fresh) missionMove(pm, before, after, side)
        if (fresh) lootCapture(pm, before, after, side)
        // Eval
        while (evals.size > pm.ply) evals.removeAt(evals.size - 1)
        evals.add(null)
        if (player(side).help.eval == EvalMode.AFTER_MOVE) evalShowUntil = now + 5000
        // Blunder guard
        // The Shield protects (0.6.2): while it lies there every move is checked, also without guard help or with all warnings used.
        // Also a move kept after the Crystal Ball: that showed one answer, the Shield says whether the move is good.
        val guardOn = !isBot(side) && (shieldedMove && game.position.fen == pm.fenAfter || !kept && help.threats == ThreatHelp.GUARD && guardsUsed.getValue(side) < help.guardMax)
        marks = litDoor; detail = null
        if (game.phase != OtbPhase.PLAYING) { analyzeEval(pm.ply, after, before); return }
        ball = null
        if (guardOn) {
            pendingTurn = true
            val fen = after.fen
            val myEpoch = epoch
            val shielded = shieldedMove
            // Upgraded it also speaks of small mistakes.
            val least = if (laid(side, CardType.SHIELD) > 1) 1 else 2
            status = Msg("checking"); val asked = host.now()
            host.background {
                // The Shield also warns for a pawn.
                val from = if (shielded) rules.shieldLossPawns else rules.guardLossPawns
                // The Shield asks Stockfish: counting the exchanges saw a quarter of the really bad moves (CARDS-ELO.md). Without it the count, as before.
                val bad = if (shielded) runCatching { grade(before, m) }.getOrNull().also { host.took("shield", host.now() - asked) } else null; val worse = bad?.let { it >= least }
                val loss = if (worse == false && Tactics.blunderLoss(before, m, from) < 100) 0 else if (worse == true || warns(before, m, after, from)) Tactics.blunderLoss(before, m, from) else 0
                val threat = if (loss in 1..99) runCatching { Tactics.realThreat(before, m) }.getOrNull() else null
                host.post(0) {
                    if (epoch != myEpoch || game.position.fen != fen || ended != null) return@post
                    // Answered already: too late for a warning.
                    if ((loss > 0 || worse == true) && !game.replying) {
                        if (!shielded) guardsUsed[side] = guardsUsed.getValue(side) + 1
                        guardSquare = m.to; guardLight = threat?.to ?: m.to
                        pendingTurn = false  // the check is done; else the watchdog closed the warning after 15 s
                        takebacksAllowed = 1
                        note = null
                        emit(Ev.BLUNDER_GUARD_FIRE, side, "square" to m.to, "loss" to loss, "shield" to shielded, *(bad?.let { arrayOf("grade" to if (loss >= 100) 3 else it) } ?: emptyArray()))
                        val d = Tactics.dangers(after.withSide(side), side).firstOrNull()
                        helped.getValue(side) += d?.idea ?: Ev.HANGING_PIECE
                        status = if (loss >= 100) Msg("guard_mate") else if (loss == 0) Msg("guard_worse_$bad") else guardMsg(threat, m, side, loss).let { x -> if (bad == null) x else Msg("guard_grade_$bad", x) }
                        detail = d?.let { Msg("idea_" + it.idea) }
                        marks = listOf(threat?.let { Mark(it.from, it.to, Colors.HANGING) } ?: Mark(null, m.to, Colors.GUARD))
                        host.changed()
                    } else startTurn(host.now())
                }
            }
            // After the guard's check: while that is open, a reaction to the move would be dropped.
            analyzeEval(pm.ply, after, before)
        } else { analyzeEval(pm.ply, after, before.takeUnless { setup.battle }); startTurn(now) }
    }

    /** What happens, not a sum: who takes which piece, and what [m] took first. */
    private fun guardMsg(t: Tactics.Threat?, m: ChessMove, side: PieceColor, loss: Int): Msg {
        if (t == null) return Msg("guard_loses")
        val by = if (side == PieceColor.WHITE) "black" else "white"
        fun name(p: Char) = "piece_" + p.lowercaseChar()
        // The taker twice: "Black's pawn", and with its article for "De pion van Zwart".
        val the = "piece_the_" + t.taker.lowercaseChar()
        // Taken back, and in the end only a pawn short: not as if the whole piece was gone.
        if (loss == 1 && t.trade == null && t.piece.lowercaseChar() != 'p') return Msg("guard_pawn", t.to)
        t.trade?.let { return Msg("guard_${by}_after", name(t.taker), name(t.piece), the, it, t.to) }
        return m.captured?.let { Msg("guard_${by}_won", name(t.taker), name(t.piece), name(it), the) } ?: Msg("guard_$by", name(t.taker), name(t.piece), the)
    }

    /** How bad [m] is, as the Shield says it: 0 not worth a word, 1 a small mistake, 2 a mistake, 3 a big one; null: nobody here who can say it (worker thread). */
    private fun grade(before: ChessPosition, m: ChessMove): Int? {
        val (top, mine) = runCatching { host.compare(before, m, rules.shieldNodes) }.getOrNull() ?: return null
        return shieldGrade(rules, before, m, top, mine)
    }

    /**
     * Whether [m] deserves a warning: the exchange after it really loses material (or it allows mate in 1), another move
     * did not, and the engine does not see something good in return (a sacrifice keeps or improves the expected score).
     */
    private fun warns(before: ChessPosition, m: ChessMove, after: ChessPosition, from: Int = rules.guardLossPawns): Boolean {
        val loss = Tactics.blunderLoss(before, m, from)
        if (loss == 0 || rules.guardNeedsSafeMove && before.legalMoves.none { Tactics.blunderLoss(before, it, from) == 0 }) return false
        return loss >= 100 || !worthIt(before, after)
    }

    /** What is best here: every card and the review ask this. */
    private val advice = Advice(rules, ::evaluate)
    private fun worthIt(before: ChessPosition, after: ChessPosition) = advice.worthIt(before, after)

    private val evalCache = object : LinkedHashMap<String, Analysis>() { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Analysis>?) = size > 16 }
    /** At [Rules.evalElo]; the guard and the eval bar ask for the same positions (worker thread). */
    private fun evaluate(pos: ChessPosition): Analysis = synchronized(evalCache) { evalCache[pos.fen] } ?: analyzeSafe(pos, rules.evalElo).also { synchronized(evalCache) { evalCache[pos.fen] = it } }

    private fun ChessPosition.withSide(c: PieceColor): ChessPosition {
        if (sideToMove == c) return this
        val f = fen.split(' ').toMutableList()
        f[1] = if (c == PieceColor.WHITE) "w" else "b"
        f[3] = "-"
        return runCatching { ChessPosition.fromFen(f.joinToString(" ")) }.getOrDefault(this)
    }

    /** The player keeps the move the guard warned about. */
    fun keepMove() {
        if (guardSquare == null) return
        val t = tryMove
        if (t != null) { tryMove = null; ball = null; scales = null; guardSquare = null; takebacksAllowed = 0; marks = emptyList(); emit("ball_kept", t.color, "uci" to t.move.uci); onMove(t, host.now(), false, kept = true); return }
        if (ball?.answer == null) emit(Ev.BLUNDER_GUARD_IGNORED, sideToMove.opposite)
        guardSquare = null
        takebacksAllowed = 0
        startTurn(host.now())
    }

    /** Battle: one of the last [plies] moves was decided by a throw, or one is going on: no way back, or it could be thrown again. */
    fun thrown(plies: Int) = fight != null || game.landing != null || backFrom != null || game.moves.size - plies < cardPly || game.moves.takeLast(plies).any { it.fixed }

    /** Take back by button: during the guard, or when both players agree. */
    fun takeBackButton(plies: Int, card: Boolean = false) {
        val now = host.now()
        if (thrown(plies) || inPlay != null && !cancelCard()) return
        val plain = !card && guardSquare == null && tryMove == null && game.moves.isNotEmpty()
        repeat(plies.coerceAtMost(game.moves.size)) {
            takebacksAllowed++
            handle(game.takeBack(now), now)
        }
        if (plain && !tookBack) { tookBack = true; if (Ratings.counts(setup) && firstRun?.guided != true) PieceColor.entries.firstOrNull { it == sideToMove && !isBot(it) || isBot(it.opposite) }?.let { say(it, Msg("rating_off"), 6000) } }
        host.changed()
    }

    /** A card played this game: [ply] is how many moves were made then. */
    class Play(val side: PieceColor, val card: CardType, val ply: Int, /** The shield before it. */ val shield: Int, /** How strong it was ([Hand.version]). */ val v: Int = 1) {
        var roll: Int? = null
        /** The card came back by itself (a 20). */
        var free = false
        /** The move it told, and whether that was the whole move. */
        var told: String? = null; var whole = false
        var armour: Armour? = null
        /** It changed the board or was thrown for: it never comes home. */
        var fixed = false
        /** Gems it brought in (or cost beside its price); Fire Dragon: who lost [lost], and whether it was [stolen]. */
        var gems = 0; var victim: PieceColor? = null; var lost: CardType? = null; var stolen = false
        /** Pick a Card: what was chosen. */
        var got: List<CardType> = emptyList()
        /** Bigger Pouch: so many places it added. */
        var places = 1
        fun save(): org.json.JSONObject = org.json.JSONObject().put("side", side.name).put("card", card.id).put("ply", ply).put("shield", shield).put("free", free).put("whole", whole).put("gems", gems).put("stolen", stolen).apply { if (v > 1) put("v", v); victim?.let { put("victim", it.name) }; lost?.let { put("lost", it.id) }; if (got.isNotEmpty()) put("got", got.joinToString(",") { it.id }); if (places > 1) put("places", places); roll?.let { put("roll", it) }; told?.let { put("told", it) } }
        companion object {
            fun of(o: org.json.JSONObject): Play? = CardType.entries.firstOrNull { it.id == o.optString("card") }?.let { c ->
                Play(enumOr(o.optString("side"), PieceColor.WHITE), c, o.optInt("ply"), o.optInt("shield"), o.optInt("v", 1)).apply { if (o.has("roll")) roll = o.optInt("roll"); free = o.optBoolean("free"); whole = o.optBoolean("whole"); told = o.optString("told").ifEmpty { null }; gems = o.optInt("gems"); stolen = o.optBoolean("stolen")
                    lost = CardType.entries.firstOrNull { it.id == o.optString("lost") }; got = o.optString("got").split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }; places = o.optInt("places", 1); if (o.has("victim")) victim = enumOr(o.optString("victim"), PieceColor.WHITE) }
            }
        }
    }
    private val plays = mutableListOf<Play>()
    /** The cards [side] played in this turn. */
    fun playsNow(side: PieceColor) = plays.filter { it.side == side && it.ply == pliesPlayed }
    /** What a luck card threw, by ply: after a take-back the same card throws the same number again. */
    private val luck = mutableMapOf<String, List<Int>>()
    private fun luckKey(side: PieceColor, card: CardType) = "$pliesPlayed-${side.name}-${card.id}"

    /** After a take-back: every card of the turns that are gone comes home with its gems, and what it did is undone. */
    private fun refund() {
        val back = plays.filter { it.ply >= pliesPlayed && !it.fixed }.reversed()
        if (back.isEmpty()) { for (f in foxes.values) if (f.sprung > pliesPlayed) f.sprung = -1; return }
        plays.removeAll(back)
        for (p in back) {
            when (p.card) {
                CardType.SHIELD -> shieldLeft[p.side] = p.shield
                CardType.HOURGLASS -> p.roll?.let { r -> clockMs[p.side] = (clockMs.getValue(p.side) - rules.hourglassRoll[D20.result(r, rules).tier.ordinal] * 1000L).coerceAtLeast(0) }
                CardType.ADVISOR -> if (p.whole) reveals[p.side] = (reveals.getValue(p.side) - 1).coerceAtLeast(0)
                // A chest that paid already is settled; one that did not is off together with its price.
                CardType.TREASURE_CHEST -> { if (chests.remove(p.side) == null) p.free = true }
                CardType.MARCHING_ORDERS -> marchLeft[p.side] = 0
                CardType.PAYDAY -> payLeft[p.side] = 0
                CardType.PICK_A_CARD -> { picks -= p.side; if (choice?.card == p.card) choice = null; hands.getValue(p.side).hold = null
                    // The chosen cards go back; one burnt meanwhile: then this one was used up.
                    if (p.got.isNotEmpty()) { rest -= p.side; if (p.got.map { hands.getValue(p.side).drop(it) }.any { !it }) p.free = true } }
                CardType.BIGGER_POUCH -> if (p.whole) hands.getValue(p.side).let { h -> h.extra = (h.extra - p.places).coerceAtLeast(0); if (h.extra == 0) pouched -= p.side }
                CardType.AMBUSH -> foxes -= p.side
                CardType.UPGRADE -> { if (choice?.card == p.card) choice = null; hands.getValue(p.side).let { h -> for (c in p.got) h.make(c, h.version(c) - 1) } }
                CardType.THREE_DOORS -> doors = null
                CardType.SPY -> { spied = null; runs.getValue(p.side) -= p.card }
                CardType.LOOSE_PIECES, CardType.TRUE_COLORS -> runs.getValue(p.side) -= p.card
                CardType.CRYSTAL_BALL -> ball = null
                CardType.SECOND_OPINION -> scales = null
                CardType.TRACKER -> tracking = null
                CardType.FIRE_DRAGON -> p.lost?.let { c -> val v = p.victim!!
                    hands.getValue(v).let { h -> h.regain(c); h.spend(1) }; if (p.stolen) hands.getValue(p.side).lose(c); regrow -= v; burntAt -= v }
                CardType.ARMOUR, CardType.NINE_LIVES, CardType.PORCUPINE, CardType.FREEZE -> { armours.remove(p.armour); armourKey = null; asked.clear() }
                else -> {}
            }
            hands.getValue(p.side).let { h -> if (p.gems > 0) h.spend(p.gems) else if (p.gems < 0) h.gainMana(-p.gems) }
            if (!p.free) hands.getValue(p.side).refund(p.card)
            cardsPlayed[p.side] = cardsPlayed.getValue(p.side) - 1
            emit("card_back", p.side, "card" to p.card.id, *(if (p.v > 1) arrayOf("version" to p.v) else emptyArray()))
        }
        for (f in foxes.values) if (f.sprung > pliesPlayed) f.sprung = -1
        hints.clear()
        back.firstOrNull { !isBot(it.side) }?.let { say(it.side, Msg("cards_back"), 5000) }
        showHands()
    }

    private fun onTakeBack(m: PlayedMove, now: Long) {
        val tried = tryMove != null
        if (tryMove != null) { tryMove = null; pendingTurn = false; tryBack = game.setupDifferences.isNotEmpty(); emit("ball_back", m.color, "uci" to m.move.uci) } else emit(Ev.TAKEBACK, m.color, "uci" to m.move.uci)
        for ((card, left) in listOf(CardType.SHIELD to shieldLeft, CardType.MARCHING_ORDERS to marchLeft, CardType.PAYDAY to payLeft)) if (spent.remove(card to pliesPlayed)) left[m.color] = left.getValue(m.color) + 1
        if (ticked.remove(pliesPlayed)) clockMs[m.color] = (clockMs.getValue(m.color) - setup.clockBonus * 1000L).coerceAtLeast(1000)
        // The piece stands at home again: it can still pay.
        val out = marchPaid.remove(pliesPlayed)?.also { sq -> marched.getValue(m.color) -= sq; plays.lastOrNull { it.side == m.color && it.card == CardType.MARCHING_ORDERS }?.let { it.gems-- } }
        val pay = paid.remove(pliesPlayed) ?: 0
        if (pay > 0 || out != null) { hands.getValue(m.color).spend(pay + if (out != null) 1 else 0); payGot[m.color] = payGot.getValue(m.color) - pay
            // The gem of the next turn found no room because of these: it comes after all.
            if (gemmed.getValue(m.color) > ownMoves(m.color) + 1 && noRoom[m.color] == ownMoves(m.color) + 1) gemmed[m.color] = ownMoves(m.color) + 1 }
        // A capture that is taken back pays nothing.
        if (loot.getValue(m.color).remove("capture")) lootCaptures[m.color] = lootCaptures.getValue(m.color) - 1
        while (evals.size > game.moves.size + 1) evals.removeAt(evals.size - 1)
        // The Shield did its work: it and the other cards of this turn stay played, and it looks at the next try too.
        val warned = guardSquare != null && shieldLooks == m.color
        guardSquare = null; mismatchSince = null; if (promotion?.mine == true) restUntil = 0
        promotion = null; ending = null; promotionFixed = -1
        if (inPlay?.let { isBot(it.side) } == true) inPlay = null
        val exp = expected
        if (setup.battle && game.capturing) {
            // The move slid on into a capture: that one is fought.
            if (expected?.first != m.color) expected = null
        } else if (takebacksAllowed > 0) {
            takebacksAllowed--
            // The Crystal Ball only looked ahead: it is used, and the other cards of this turn stay played.
            // Upgraded there are more tries.
            // Put back before the answer: nothing was tried yet, the ball or the scales wait for the next move.
            if (tried && ball != null && ball?.answer == null) ball = ball!!.let { Ball(it.side, pliesPlayed, it.tries) }
            else if (tried && scales != null && scales?.verdict == null) scales = scales!!.let { Scales(it.side, pliesPlayed, it.tries) }
            else if (ball?.answer != null) ball = ball!!.let { b -> if (b.tries > 1) Ball(b.side, pliesPlayed, b.tries - 1) else null }
            else if (scales?.verdict != null) scales = scales!!.let { s -> if (s.tries > 1) Scales(s.side, pliesPlayed, s.tries - 1) else null } else if (!warned) refund()
            if (expected?.first != m.color) expected = null
        } else if (exp != null && exp.first == m.color && exp.second.uci != m.move.uci) {
            // A wrong (Maia) move put back by hand: keep expecting the right one, not a replay of the wrong one.
            if (wrongBot != null) status = wrongBot!!
        } else {
            // Not allowed by hand: the move has to be played again.
            expected = m.color to m.move
            expectedForced = true
        }
        pendingTurn = false
        if (game.setupDifferences.isEmpty()) startTurn(now) else status = Msg(if (tryBack) "try_back" else "sync_left", game.setupDifferences.size)
    }

    private fun moveEvents(pm: PlayedMove, before: ChessPosition, after: ChessPosition, side: PieceColor) {
        emit(Ev.TURN_CHANGE, side.opposite)
        val m = pm.move
        val kind = PieceKind.of(m.piece)
        val victim = m.captured
        if (victim != null) {
            emit(Ev.attack(kind), side, "square" to m.to)
            emit(Ev.capture(PieceKind.of(victim)), side, "square" to m.captureSquare)
            val defended = Threats.attackers(before.board, BoardFen.index(m.captureSquare!!), pieceColor(victim)).isNotEmpty()
            val va = Tactics.value(m.piece); val vv = Tactics.value(victim)
            when {
                !defended -> emit(Ev.CAPTURE_FREE, side)
                va == vv -> emit(Ev.CAPTURE_TRADE, side)
                va > vv -> emit(Ev.CAPTURE_SACRIFICE, side)
            }
            if (once("first_blood")) emit(Ev.FIRST_BLOOD, side)
            val n = captureStreak.getValue(side) + (if (freshMove) 1 else 0)
            captureStreak[side] = n
            if (n >= 2) emit(Ev.streak(n), side, "count" to n)
        } else {
            captureStreak[side] = 0
            emit(Ev.MOVE_QUIET, side)
        }
        emit(Ev.PLACE, side, "square" to m.to)
        if (m.castle) emit(if (m.to[0] == 'g') Ev.CASTLE_SHORT else Ev.CASTLE_LONG, side)
        else {
            val rights = if (side == PieceColor.WHITE) "KQ" else "kq"
            if (before.castling.any { it in rights } && after.castling.none { it in rights }) emit(Ev.CASTLE_LOST_RIGHTS, side)
        }
        if (m.enPassant) { emit(Ev.EN_PASSANT, side); say(if (isBot(side.opposite)) side else side.opposite, Msg("en_passant"), 9000) }
        if (kind == PieceKind.PAWN && abs(m.from[1] - m.to[1]) == 2) emit(Ev.DOUBLE_PAWN_PUSH, side)
        // Underpromotion: the specific id (underpromotion_knight ...); the sound layer falls back to "underpromotion".
        m.promotion?.let { emit(if (it.lowercaseChar() == 'q') Ev.PROMOTION_QUEEN else Ev.underpromotion(PieceKind.of(it)), side, "piece" to it, "shown" to (m.card == null)) }
        // Fires once per pawn: the move that brings it to the 7th (2nd for Black); pawns never go back.
        if (kind == PieceKind.PAWN && m.promotion == null && m.to[1] == (if (side == PieceColor.WHITE) '7' else '2')) emit(Ev.PAWN_ON_7TH, side, "square" to m.to)
        if (before.inCheck) emit(Ev.CHECK_ESCAPE, side)
        if (after.inCheck) {
            val k = after.kingSquare(side.opposite)!!
            val checkers = Threats.attackers(after.board, BoardFen.index(k), side).map(BoardFen::square)
            emit(when {
                checkers.size >= 2 -> Ev.DOUBLE_CHECK
                checkers.isNotEmpty() && checkers.first() != m.to && !m.castle -> Ev.DISCOVERED_CHECK
                else -> Ev.CHECK
            }, side, "king" to k)
        }
        if (kind == PieceKind.KING && !m.castle && game.moves.size in 16..80) {
            val n = kingMoves.getValue(side) + 1
            kingMoves[side] = n
            if (n == 3) emit(Ev.KING_WALK, side)
        }
        val lead = Tactics.material(after.board, side)
        if (lead >= 10 && once("domination_$side")) emit(Ev.DOMINATION, side, "lead" to lead)
    }

    private fun rankOf(sq: String, c: PieceColor) = (sq[1] - '0').let { if (c == PieceColor.WHITE) it else 9 - it }

    /** Feeds a move to both sides' mission rules. */
    private fun missionMove(pm: PlayedMove, before: ChessPosition, after: ChessPosition, side: PieceColor) {
        val m = pm.move
        val n = ownMoves(side)
        val piece = Mission.KIND_NAME[m.piece.lowercaseChar()]
        val victim = m.captured?.let { Mission.KIND_NAME[it.lowercaseChar()] }
        val evs = mutableListOf(MEvent("move", piece, toRank = rankOf(m.to, side)))
        if (victim != null) {
            val gain = Mission.VALUE.getValue(m.captured!!.lowercaseChar()) - Mission.VALUE.getValue(m.piece.lowercaseChar())
            evs += MEvent("capture", piece, victim, gain = gain)
            if (Threats.attackers(after.board, BoardFen.index(m.to), side.opposite).isEmpty()) evs += MEvent("capture_free", piece, victim, gain = gain)
        }
        val start = mapOf('n' to "bgn", 'b' to "cf", 'r' to "ah", 'q' to "d", 'k' to "e")[m.piece.lowercaseChar()]
        if (start != null && rankOf(m.from, side) == 1 && m.from[0] in start && game.moves.dropLast(1).none { it.color == side && it.move.from == m.from }) evs += MEvent("develop", piece)
        if (m.castle) evs += MEvent("castle", piece, castleSide = if (m.to[0] == 'g') "short" else "long")
        m.promotion?.let { evs += MEvent("promotion", piece, promotedTo = Mission.KIND_NAME[it.lowercaseChar()], promotion = true) }
        if (after.inCheck) evs += MEvent("check", piece, promotion = m.promotion != null)
        if (after.isCheckmate) evs += MEvent("checkmate", piece, promotion = m.promotion != null)
        if (Tactics.dangers(after, side.opposite).any { it.idea == Ev.FORK }) evs += MEvent("fork", piece)
        for (e in evs) missionFeed(side, e)
        if (victim != null) missionFeed(side.opposite, MEvent("loss", victim = victim))
        if (after.inCheck) missionFeed(side.opposite, MEvent("in_check"))
        missions[side]?.let { mi -> mi.afterOwnMove(missionMove(side), after)?.let { missionEvent(mi, it) } }
        // Learner (sim): the stronger side must win by move [Rules.parentWinByMove], else the helped side gets a card.
        val strongWhite = rules.learnerStrongSide(setup)
        if (strongWhite != null && (side == PieceColor.WHITE) == strongWhite && n == rules.parentWinByMove && ended == null) {
            emit("parent_deadline", side, "moves" to n)
            repeat(rules.parentFailCards) { draw(side.opposite, Ev.CARD_EARNED_MISSION) }
        }
    }

    private fun missionFeed(side: PieceColor, e: MEvent) {
        val mi = missions[side] ?: return
        mi.onEvent(e, maxOf(1, missionMove(side)))?.let { missionEvent(mi, it) }
    }

    private fun missionEvent(mi: Mission, id: String) {
        emit(id, mi.color, "mission" to mi.id, "title" to mi.def.title)
        val strongWhite = rules.learnerStrongSide(setup)
        val strong = strongWhite != null && (mi.color == PieceColor.WHITE) == strongWhite
        if (id == Ev.MISSION_DONE && !strong) {
            // Her reward is a free throw (0.4); without cards there is nothing to win.
            if (hands.getValue(mi.color).enabled) loot.getValue(mi.color) += "mission"
        }
        if (id == Ev.MISSION_FAILED && strong) {
            repeat(rules.missionCards) { draw(mi.color.opposite, Ev.CARD_EARNED_MISSION) }
        }
    }

    /** Whether [card] is worth holding for [side] now (dealing, see [CardSense.useful]). */
    private fun useful(card: CardType, side: PieceColor, say: (CardType) -> Boolean): Boolean = when (card) {
        CardType.SHIELD -> shieldLeft.getValue(side) <= 0
        CardType.TREASURE_CHEST -> chestWhy(side) == null
        CardType.AMBUSH -> !foxAsleep(side)
        CardType.MARCHING_ORDERS -> marchLeft.getValue(side) <= 0 && say(card)
        CardType.PAYDAY -> payLeft.getValue(side) <= 0
        CardType.FIRE_DRAGON -> dragonWhy(side) == null
        CardType.SPY, CardType.LOOSE_PIECES, CardType.TRUE_COLORS -> runLeft(side, card) <= 0 && say(card)
        CardType.ADVISOR -> reveals.getValue(side) < rules.revealsMax
        // Only when the last own move went wrong: then a take-back is worth something.
        CardType.TIME_TRAVELLER -> game.moves.size >= 4 && !isBot(side) && (expectedFor(evals.size - 1, side) ?: 1f) + 0.15f < (expectedFor(evals.size - 3, side) ?: 0f)
        else -> say(card)
    }

    // What the cards can say in the position on the board, per side: worked out in the background, once.
    private val asked = HashMap<PieceColor, CardAnswers>()
    /** The last answers, maybe of an older position: a card looks as it did until the new ones are there. */
    private val said = HashMap<PieceColor, CardAnswers>()
    private val waiting = ArrayList<Pair<PieceColor, (CardAnswers) -> Unit>>()

    private fun askCards() { for ((c, h) in hands) if (h.enabled) ask(c) }

    private fun ask(side: PieceColor): CardAnswers {
        asked[side]?.let { if (it.fen == game.position.fen) return it }
        val a = CardAnswers(game.position, side, if (setup.battle) taken(side.opposite).pieces else null, rules.raiseBehind, if (setup.battle) marksNow() else emptyMap(), if (setup.battle) fell(side) else null, if (setup.freestyle) Freestyle.row(setup.row) else CardSense.ROW)
        asked[side] = a
        host.check { a.work(); host.post(0) { answered(a) } }
        return a
    }

    private fun answered(a: CardAnswers) {
        if (asked[a.side] !== a) return  // an older position
        if (a.fen != game.position.fen) { if (waiting.any { it.first == a.side }) ask(a.side); return }
        val was = said.put(a.side, a)
        val mine = waiting.filter { it.first == a.side }; waiting -= mine.toSet()
        for ((_, go) in mine) if (ended == null) go(a)
        if (was == null || hands.getValue(a.side).cards.any { was.useful(it) != a.useful(it) }) showHands()
    }

    /** The answers for the position on the board, when they are there. */
    private fun known(side: PieceColor) = ask(side).takeIf { it.ready }

    /** [go] with the answers for the position on the board: now, or as soon as they are there. */
    private fun withCards(side: PieceColor, go: (CardAnswers) -> Unit) { known(side)?.let(go) ?: run { waiting += side to go } }

    /** Dealing does not wait: without answers yet, what the start position gives (only a piece to bring out). */
    private fun startsWith(side: PieceColor): (CardType) -> Boolean = known(side).let { a -> { c -> a?.useful(c) ?: if (setup.battle) c != CardType.RESURRECT && c != CardType.LUCKY_THROW else c == CardType.STABLE_BOY } }

    /** A card for [side], chosen for the position; it comes a moment later when that is not worked out yet. */
    private fun draw(side: PieceColor, why: String?) { if (hands.getValue(side).enabled && !first(side, why)) withCards(side) { drawNow(side, why, it) } }
    /** The cards that come first go before all others, also when one is earned: the Shield is always the first. */
    private fun first(side: PieceColor, why: String?): Boolean {
        val h = hands.getValue(side); val a = ahead.getValue(side); if (h.full) return false
        a.removeAll { it in h.held || rules.cardWeights[it] == 0 }; val c = a.removeFirstOrNull()?.takeIf(h::add) ?: return false
        if (why != null) emit(why, side, "card" to c.id)
        emit(Ev.CARD_DRAW, side, "card" to c.id, "first" to if (startHandFixed == true) 2 else 1)
        showHands(); return true
    }

    private fun drawNow(side: PieceColor, why: String?, a: CardAnswers) {
        val h = hands.getValue(side)
        val c = deck.draw(h.held + never(side), h.gone, positions = h.held.count { it.position }, wanted = { !rules.drawPayable || h.cards.any(h::affordable) || h.affordable(it) }) { useful(it, side, a::useful) }
        rested(side)
        if (!h.add(c)) {
            // A full hand: the card waits in the "next" slot, nothing she earned vanishes (BUILD-SPEC 2).
            if (h.park(c)) { emit(Ev.HAND_FULL, side, "card" to c.id, "next" to true); say(side, Msg("hand_next", "card_" + c.id)) }
            else emit(Ev.HAND_FULL, side, "card" to c.id)
            return
        }
        if (why != null) emit(why, side, "card" to c.id)
        emit(when (c.rarity) { Rarity.COMMON -> Ev.CARD_DRAW; Rarity.RARE -> Ev.CARD_DRAW_RARE; Rarity.EPIC -> Ev.CARD_DRAW_EPIC }, side, "card" to c.id)
        showHands()
    }

    /** A new card at the start of every [Help.drawEvery]-th own turn (an empty hand: sooner), chosen for the position she is looking at. */
    private fun turnCard(side: PieceColor) {
        val h = hands.getValue(side)
        val own = missionMove(side)
        val every = h.help.drawEvery
        if (!h.enabled || every <= 0 || own == 0 || waitsForLesson(side) || !comes(side, own)) return
        drawnAt[side] = own
        if (!h.full) draw(side, null) else if (!isBot(side)) { emit(Ev.HAND_FULL, side); say(side, Msg("hand_full_fire"), 5000) }
    }

    /** The guided game of the presets hands out its own cards; the one that starts with an empty hand keeps to the pace. */
    private fun waitsForLesson(side: PieceColor) = firstRun?.guided == true && player(side).help.earlyUntil == 0

    /** Does a card come at the start of the turn after [own] own moves? With an empty hand it comes sooner; a move taken back brings no second one. */
    private fun comes(side: PieceColor, own: Int): Boolean {
        val h = hands.getValue(side); val drawn = drawnAt.getValue(side)
        // Maia as a teacher waits for her turn to draw, also with an empty hand.
        val empty = !(isBot(side) && setup.preset == Preset.LEARNER) && h.cards.isEmpty() && !(setup.allies && h.help.few) && rules.emptyDrawAfter > 0 && own - drawn >= rules.emptyDrawAfter
        return own > drawn && (empty || h.help.due(own))
    }

    /** In how many own moves of [side] a new card comes, 1 = with the next one; null: none comes. As [turnCard] decides it. */
    fun nextCard(side: PieceColor): Int? {
        val h = hands.getValue(side); val every = h.help.drawEvery
        if (!h.enabled || every <= 0 || waitsForLesson(side)) return null
        val own = missionMove(side)
        return (1..12).firstOrNull { comes(side, own + it) }
    }

    private fun fireOpen(side: PieceColor) = side == sideToMove && !isBot(side) && game.phase == OtbPhase.PLAYING && ended == null &&
        expected == null && !pendingTurn && guardSquare == null && question == null && rolling == null && fight == null && inPlay == null && firstRun?.guided != true

    /** [card] waits for another position: now it can do nothing for [side]. (Too few gems, or a check in Battle, is something else.) */
    fun idle(side: PieceColor, card: CardType) = card.position && !(setup.battle && game.position.inCheck) && known(side)?.useful(card) == false

    /** The own turn in which [side] last burned a card: one a turn, and taking moves back gives no second one (V062). */
    private val burnt = mutableMapOf<PieceColor, Int>()
    private fun burnLeft(side: PieceColor) = hands.getValue(side).enabled && ownMoves(side) > (burnt[side] ?: -1)
    /** Whether [side] may throw a card in the fire now. */
    fun maySwap(side: PieceColor) = burnLeft(side) && fireOpen(side)

    /** Why nothing burns now, or null. */
    fun fireWhy(side: PieceColor): Msg? = when {
        maySwap(side) || !hands.getValue(side).enabled -> null
        side != sideToMove || expected != null || game.phase != OtbPhase.PLAYING || ended != null || firstRun?.guided == true -> Msg("fire_turn")
        !burnLeft(side) -> Msg("fire_one")
        else -> Msg("fire_answer")
    }

    /** The card at [index] goes into the fire and another one comes. */
    fun swapCard(side: PieceColor, index: Int): Boolean {
        if (index !in hands.getValue(side).cards.indices || !maySwap(side)) return false
        val new = changeCard(side, index)
        say(side, if (new == null) Msg("burned_none") else Msg("burned", "card_" + new.id), 5000)
        showHands(); host.changed()
        return true
    }

    private fun changeCard(side: PieceColor, index: Int): CardType? {
        val h = hands.getValue(side); val old = h.cards[index]
        val new = if (h.cards.size > h.help.cap) null else deck.swap(old, h.held + never(side, index), h.gone, { useful(it, side, startsWith(side)) }, h::affordable, positions = h.held.count { it.position } - (if (old.position) 1 else 0))
        burnt[side] = ownMoves(side); h.swap(index, new); if (new != null) rested(side)
        emit(Ev.CARD_SWAP, side, "card" to old.id, "to" to (new?.id ?: ""))
        return new
    }

    /** As a teacher Maia has no Treasure Chest: more gems would make her stronger than Learner is meant to be. */
    private fun never(side: PieceColor, burned: Int = -1): List<CardType> {
        // A chest only comes beside a card to save for: alone it would just take the place of a hint.
        val h = hands.getValue(side); val saving = h.cards.filterIndexed { i, c -> i != burned && !h.affordable(c) }.isNotEmpty()
        val chest = if (saving && !(isBot(side) && setup.preset == Preset.LEARNER)) emptyList() else listOf(CardType.TREASURE_CHEST)
        val teacher = isBot(side) && setup.preset == Preset.LEARNER
        // The Upgrade: only in Card Chess, not while a player learns the cards, not beside cards that began stronger, and only with a card it can be used on.
        val upgrade = if (setup.allies && player(side).versions.isEmpty() && startHandFixed != true && firstRun == null && upgradable(side, burned).isNotEmpty()) emptyList() else listOf(CardType.UPGRADE)
        return chest + upgrade + picks[side]?.cards.orEmpty() + rest[side]?.takeIf { it.second > 0 }?.first.orEmpty() + (if (h.manaMax >= rules.gemsMost) listOf(CardType.BIGGER_POUCH) else emptyList()) + (if (teacher) listOf(CardType.MARCHING_ORDERS, CardType.PAYDAY) else emptyList()) + (if (!hands.getValue(side.opposite).enabled) listOf(CardType.FIRE_DRAGON) else emptyList()) + (if (reveals.getValue(side) >= rules.revealsMax) listOf(CardType.ADVISOR) else emptyList()) + (if (isBot(side)) rules.botNever else emptyList())
    }

    /** A card was drawn: the two that were not chosen may come back one draw sooner. */
    private fun rested(side: PieceColor) { rest[side]?.let { (l, n) -> if (n > 1) rest[side] = l to n - 1 else rest -= side } }

    /** Maia changes a card like anyone else: when she may, and nothing in her hand works now. What gives nothing goes first, then the dearest. */
    private fun botSwap(side: PieceColor) {
        val h = hands.getValue(side)
        val say = startsWith(side)
        if (setup.battle) {
            // One she could pay for some turns and did not play: longer when it could do something. Too few gems is no reason.
            val w = waited.getOrPut(side) { HashMap() }; w.keys.retainAll(h.cards.toSet())
            val old = h.cards.filter { (w[it] ?: 0) >= (if (useful(it, side, say)) BURN_USEFUL else BURN_IDLE) }.maxByOrNull { (if (useful(it, side, say)) 0 else 100) + w.getValue(it) }
            for (c in h.cards) if (h.affordable(c)) w.merge(c, 1, Int::plus)
            if (old != null && burnLeft(side) && ownMoves(side) >= (burnt[side] ?: -BURN_REST) + BURN_REST) { w -= old; botBurns(side, h.cards.indexOf(old)) }
            return
        }
        if (!burnLeft(side) || h.cards.isEmpty() || h.cards.any { h.affordable(it) && useful(it, side, say) }) return
        botBurns(side, h.cards.indices.maxByOrNull { (if (useful(h.cards[it], side, say)) 0 else 100) + rules.cost(h.cards[it]) }!!)
    }
    /** Battle: Maia's turns with each card in her hand that she could pay. */
    private val waited = HashMap<PieceColor, HashMap<CardType, Int>>()

    private fun botBurns(side: PieceColor, i: Int) {
        val old = hands.getValue(side).cards[i]
        host.fx().burnCard(side, old)
        changeCard(side, i)
        if (!isBot(side.opposite)) say(side.opposite, Msg("bot_burn", "card_" + old.id), 4000)
        showHands()
    }

    // ------------------------------------------------------------------ d20

    /** A card that works at once: [then] when it lies on the table. */
    private fun land(side: PieceColor, card: CardType, then: () -> Unit) {
        val myEpoch = epoch
        rolling = side
        host.fx().showCard(side, card) {
            // The hands may be faster than the card: then a throw is on already.
            if (fight == null) rolling = null
            if (epoch != myEpoch || ended != null) return@showCard
            status = Msg("none")
            if (!card.battle && !throws(side, card)) emit(Ev.cardEffect(card), side)
            then()
            showHands(); host.changed()
        }
        host.changed()
    }

    /** Throws the d20 for a luck card of [side]; one at a time, and nothing else speaks until it is down. */
    /** The numbers of a throw for [card] in steps, as the rules have them. */
    private fun odds(card: CardType, bot: Boolean): List<Pair<IntRange, Msg>> {
        if (card == CardType.SHIELD) return rules.shieldDie.mapIndexed { i, (top, turns) -> (if (i == 0) 1 else rules.shieldDie[i - 1].first + 1)..top to Msg("odds_shield", turns) }
        val tops = listOf(if (card == CardType.AMBUSH) rules.foxTurnsMin else rules.d20LowMax, 19, 20)
        return tops.mapIndexed { i, top -> (if (i == 0) 1 else tops[i - 1] + 1)..top to
            (if (card == CardType.AMBUSH) (if (i == 0) Msg("odds_ambush_0", rules.foxTurnsMin) else Msg("odds_ambush_$i")) else if (card == CardType.HOURGLASS) Msg("odds_hourglass" + (if (rules.hourglassRoll[i] == 60) "_one" else ""), rules.hourglassRoll[i] / 60) else Msg("odds_${card.id}_$i")) }
    }

    /** Luck cards, and a player's Shield. The computer's Shield always lasts the same. */
    private fun throws(side: PieceColor, card: CardType) = card.luck || card == CardType.SHIELD && rules.shieldDie.isNotEmpty() && !isBot(side)
    private fun shieldFor(roll: Int) = rules.shieldDie.firstOrNull { roll <= it.first }?.second ?: rules.shieldTurns

    private fun throwDice(side: PieceColor, card: CardType, then: (RollResult) -> Unit) {
        val myEpoch = epoch
        rolling = side; throwing = true
        status = Msg("none")
        emit(Ev.DICE_THROW, side)
        host.changed()
        val key = luckKey(side, card)
        // More dice: their numbers are known before they roll, and leaving the game does not change them.
        val n = rules.dice(card, laid(side, card)); val was = luck[key].orEmpty()
        val rolls = if (n == 1) was.take(1) else (was + List((n - was.size).coerceAtLeast(0)) { host.fx().nextRoll() ?: (1 + rnd.nextInt(20)) }).take(n).also { luck[key] = it }
        host.fx().showDice(side, auto = isBot(side), Throw(Msg("throw_" + if (isBot(side)) "bot" else card.id), card, rolls = rolls, odds = odds(card, isBot(side))) { if (card == CardType.AMBUSH && !isBot(side)) foxTurns(it)?.let { n -> Msg("roll_ambush", n) } ?: Msg("roll_ambush_all") else if (card == CardType.SHIELD) Msg("roll_shield", shieldFor(it)) else Msg("roll_${if (isBot(side)) "bot" else card.id}_${D20.result(it, rules).tier.ordinal}") }) { lies ->
            rolling = null; throwing = false
            if (epoch != myEpoch || ended != null) return@showDice
            val roll = rolls.maxOrNull() ?: lies; val r = D20.result(roll, rules)
            if (n == 1) luck[key] = listOf(roll); playsNow(side).lastOrNull { it.card == card }?.roll = roll
            diceEvents(side, r, rolls)
            emit(Ev.cardEffect(card), side)
            then(r)
            showHands(); host.changed()
        }
    }

    /** A capture that wins at least [Rules.lootGainPawns] earns a crystal, at most [Rules.lootMax] a game. */
    private fun lootCapture(pm: PlayedMove, before: ChessPosition, after: ChessPosition, side: PieceColor) {
        val victim = pm.move.captured ?: return
        if (!hands.getValue(side).enabled || !player(side).help.earning || lootCaptures.getValue(side) >= rules.lootMax) return
        val guarded = Threats.attackers(after.board, BoardFen.index(pm.move.to), side.opposite).isNotEmpty()
        if (Tactics.value(victim) - (if (guarded) Tactics.value(pm.move.piece) else 0) < rules.lootGainPawns) return
        lootCaptures[side] = lootCaptures.getValue(side) + 1
        loot.getValue(side) += "capture"
    }

    /** The own turn whose gem was given last, plus one: a take-back gives no second one. */
    private val gemmed = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    /** The own turn whose gem found the pouch full. */
    private val noRoom = mutableMapOf<PieceColor, Int>()
    /** The first thing of a turn (V062): one gem, if there is room. */
    private fun turnGem(side: PieceColor) {
        val h = hands.getValue(side); if (ownMoves(side) < gemmed.getValue(side)) return
        gemmed[side] = ownMoves(side) + 1; if (!h.enabled) return
        val gems = h.help.turnGems.getOrElse(missionMove(side)) { 1 }; if (gems == 0) return
        val got = h.gainMana(gems); if (got == 0) noRoom[side] = ownMoves(side)
        // Every second own turn after the first Bigger Pouch one more.
        if (h.extra > 0 && pouched[side]?.let { (ownMoves(side) - it) % 2 == 1 } == true) h.gainMana(1)
        emit(if (got > 0) "mana_gain" else "mana_full", side, "mana" to h.mana)
    }

    /** [side] lays its cards in another order. */
    fun orderCards(side: PieceColor, order: List<CardType>) { val h = hands.getValue(side); if (order.sorted() == h.cards.sorted() && order != h.cards) { h.cards.clear(); h.cards += order; showHands() } }

    /** Start of the turn: a mission is worth a card (a crystal when there is no room), a good capture one crystal. */
    /** Treasure Chest: the ply it was played at, per side; the gems come at the start of the next own turn. */
    private val chests = mutableMapOf<PieceColor, Int>()
    /** Gems on their way for [side]. */
    fun coming(side: PieceColor) = if (side in chests && ended == null) chestGems(side) else 0
    private fun chestGems(side: PieceColor) = rules.power(CardType.TREASURE_CHEST, laid(side, CardType.TREASURE_CHEST))
    /** Every gem has to fit: the price goes off, the normal gem of the move and those of the chest come on. Upgraded at least one: with a pouch of five all of them nearly never did, and what does not fit is lost (owner, 01-01). */
    private fun chestWhy(side: PieceColor): Msg? = hands.getValue(side).let { h -> val n = rules.power(CardType.TREASURE_CHEST, h.version(CardType.TREASURE_CHEST)); when {
        side in chests -> Msg("no_use_treasure_chest")
        h.mana - h.price(CardType.TREASURE_CHEST) + 1 + (if (h.version(CardType.TREASURE_CHEST) > 1) 1 else n) > h.manaMax -> Msg("no_use_treasure_chest_full", n)
        else -> null
    } }
    private fun payChest(side: PieceColor) {
        val at = chests[side] ?: return
        if (pliesPlayed < at + 2) return
        chests -= side
        val n = hands.getValue(side).gainMana(chestGems(side))
        emit("chest_open", side, "gems" to n, "mana" to hands.getValue(side).mana)
    }

    private fun payLoot(side: PieceColor) {
        if (firstRun?.guided == true) return
        val h = hands.getValue(side)
        while (true) {
            val why = loot.getValue(side).removeFirstOrNull() ?: return
            val room = !h.full
            val card = why == "mission" && (room || h.next == null)
            if (card) draw(side, null)
            val gems = if (card) 0 else h.gainMana(1)
            if (card || gems > 0) emit("loot", side, "gems" to gems, "card" to card)
            if (card && room) say(side, Msg("loot_mission_card")) else if (gems > 0) say(side, Msg("loot_${why}_mana"))
            showHands()
        }
    }

    private fun foundIt(side: PieceColor, d: Danger) {
        emit(Ev.THREAT_FOUND_SELF, side, "square" to d.square, "idea" to d.idea)
        found.getValue(side) += d.idea
        val h = hands.getValue(side)
        if (h.mayEarnFound()) { h.earnedFound(); draw(side, Ev.CARD_EARNED_FOUND) }
        say(side, Msg("found", d.idea))
    }

    /** Screen taps never answer anything (BUILD-SPEC 2: lift = move, no tapping squares). */
    fun tap(square: String) {}

    /** The sense chip was tapped: "Welk stuk is in gevaar? Til het op." */
    fun openSenseQuestion(): Boolean {
        val side = sideToMove
        if (isBot(side) || ended != null || question != null || dangers.isEmpty() || reveal > 0 || game.phase != OtbPhase.PLAYING || pendingTurn || guardSquare != null) return false
        openQuestion(Question(side))
        return true
    }

    private fun openQuestion(q: Question) {
        question = q
        marks = emptyList(); detail = null
        status = Msg("q_danger")
        emit(Ev.QUESTION_OPEN, q.side)
        host.changed()
    }

    private fun answer(q: Question, square: String) {
        q.answered = square
        val side = q.side
        val d = dangers.firstOrNull { it.square == square }
        if (d != null) {
            reveal = 2; q.done = true
            marks = listOf(Mark(d.attackers.firstOrNull(), d.square, Colors.HANGING))
            emit(Ev.QUESTION_RIGHT, side, "square" to square)
            foundIt(side, d)
        } else {
            q.wrong++
            emit(Ev.QUESTION_WRONG, side, "square" to square)
            val first = dangers.first()
            if (q.wrong >= rules.wrongAnswersMax) {
                // Two wrong: the piece red, its attacker purple; logged "with help".
                reveal = 2; q.done = true
                marks = listOfNotNull(Mark(null, first.square, Colors.HANGING), first.attackers.firstOrNull()?.let { Mark(null, it, Colors.ATTACKER) })
                helped.getValue(side) += first.idea
                say(side, Msg("idea_" + first.idea), -1)
                status = Msg("q_shown")
            } else {
                // The Lookout keeps its light; without one the area shows before the second try.
                if (marks.isEmpty()) marks = Tactics.region(first.square).map { Mark(null, it, Colors.REGION) }
                status = Msg("q_wrong")
            }
        }
        host.changed()
    }

    /** A piece put down while a question is open: back home ends the answer (and the question once it is done). */
    private fun questionPlaced(square: String) {
        val q = question ?: return
        val a = q.answered ?: return
        if (game.liftedPiece != null) return
        if (square != a && game.setupDifferences.isNotEmpty()) { status = Msg("put_back"); host.changed(); return }
        q.answered = null
        if (q.done) { question = null; emit("question_close", q.side) }
        host.changed()
    }

    // ------------------------------------------------------------------ cards

    /** A card of this turn told the same already: the piece or the move, the free piece that is that move, or the same card once more. */
    private fun nothingNew(side: PieceColor, card: CardType): Boolean {
        if (card in RUNS && runLeft(side, card) > 0) return true
        val now = playsNow(side).ifEmpty { return false }
        val move = now.firstOrNull { it.whole }?.told
        return when (card) {
            CardType.SEER -> now.any { it.card == CardType.SEER || it.card == CardType.ADVISOR }
            CardType.ADVISOR -> now.any { it.card == CardType.ADVISOR }
            CardType.THREE_DOORS -> move != null || now.any { it.card == card }
            CardType.SPY, CardType.DOUBLE_OR_NOTHING, CardType.CRYSTAL_BALL, CardType.TRACKER, CardType.SECOND_OPINION, CardType.LOOSE_PIECES, CardType.TRUE_COLORS -> now.any { it.card == card }
            CardType.FREE_LUNCH -> now.any { it.card == card } || move != null && move == known(side)?.lunch?.uci
            CardType.PITCHFORK -> now.any { it.card == card } || move != null && move == known(side)?.fork?.move?.uci
            CardType.DANGER_SENSE, CardType.STABLE_BOY, CardType.MOAT -> now.any { it.card == card }
            else -> false
        }
    }

    /** Why [card] would do nothing for [side] in this position (it is grey and costs nothing), or null. Not known yet: as before. */
    fun whyNot(side: PieceColor, card: CardType): Msg? = whyNot(side, card, now = false)
    /** [now]: it is being played, so it is worked out for the board as it is; an older answer is only good enough to draw the card with. */
    private fun whyNot(side: PieceColor, card: CardType, now: Boolean): Msg? {
        if (nothingNew(side, card)) return Msg("no_new")
        when (card) {
            CardType.TIME_TRAVELLER -> return if (game.moves.size < 2) Msg("no_use_time_traveller") else null
            CardType.HOURGLASS -> return if (!setup.clock) Msg("no_use_hourglass") else null
            CardType.SHIELD -> return if (shieldLeft.getValue(side) > 0) Msg("no_use_shield") else if (scales?.side == side) Msg("no_use_scales") else null
            // The Shield warns already, and the Crystal Ball tries this move already.
            CardType.SECOND_OPINION -> return if (shieldLeft.getValue(side) > 0) Msg("no_use_second_opinion") else if (ball?.side == side) Msg("no_new") else null
            CardType.ADVISOR -> return if (reveals.getValue(side) >= rules.revealsMax) Msg("no_use_advisor") else null
            CardType.SEER -> return null
            CardType.AMBUSH -> return if (foxAsleep(side)) Msg("no_use_ambush") else null
            CardType.FIRE_DRAGON -> return dragonWhy(side)
            CardType.DOUBLE_OR_NOTHING -> return hands.getValue(side).let { if (it.mana == 0) Msg("no_use_double_or_nothing") else if (it.mana >= it.manaMax) Msg("no_use_double_or_nothing_full") else null }
            CardType.CRYSTAL_BALL -> return if (ball?.side == side || scales?.side == side) Msg("no_new") else null
            CardType.MARCHING_ORDERS -> if (marchLeft.getValue(side) > 0) return Msg("no_use_marching_orders_on") else if (marchers(side).isEmpty()) return Msg("no_use_marching_orders")
            CardType.PAYDAY -> return if (payLeft.getValue(side) > 0) Msg("no_use_payday") else null
            CardType.TREASURE_CHEST -> return chestWhy(side)
            CardType.LOOSE_PIECES, CardType.TRUE_COLORS -> return null
            CardType.UPGRADE -> return if (upgradable(side).isEmpty()) Msg("no_use_upgrade") else null
            CardType.PICK_A_CARD -> return if (pickable(side, hands.getValue(side).let { it.mana - it.price(card) }).size < PICKS) Msg("no_use_pick_a_card") else null
            CardType.BIGGER_POUCH -> return if (hands.getValue(side).manaMax >= rules.gemsMost) Msg("no_use_bigger_pouch", rules.gemsMost) else null
            CardType.ARMOUR, CardType.HASTE, CardType.RESURRECT, CardType.LUCKY_THROW, CardType.SECOND_CHANCE, CardType.DUEL, CardType.WOLVERINE, CardType.RAM, CardType.HAWK, CardType.TELEPORT, CardType.BUNNY_HOP, CardType.FREEZE,
            CardType.SPEAR, CardType.BODYGUARD, CardType.RESCUE, CardType.PEGASUS, CardType.NINE_LIVES, CardType.PORCUPINE -> {
                if (side == sideToMove && game.position.inCheck) return Msg("no_use_in_check")
                if (side == sideToMove && (frozenNow() != null || card == CardType.FREEZE && playsNow(side).any { it.card != CardType.FREEZE && it.card != inPlay?.card })) return Msg("no_use_freeze_alone")
                if (card == CardType.RESURRECT) (if (now) ask(side) else known(side) ?: said[side])?.raise?.minOfOrNull { rules.raisePrice(it.piece) }?.let { p -> if (p > hands.getValue(side).mana) return Msg("no_use_resurrect_gems", p) }
                if (card.mark != null && armours.isNotEmpty()) armoured().let { a ->
                    if (a.size >= rules.effectsMax) return Msg("no_use_armour_full")
                    if (a.isNotEmpty() && (0 until 64).none { mayWear(side, BoardFen.square(it), if (card == CardType.FREEZE) CardType.ARMOUR else card) }) return Msg("no_use_" + card.id)
                }
            }
            else -> {}
        }
        if (now && card.battle) return if (ask(side).useful(card) && !(card.moves && options(side, card).isEmpty())) null else Msg("no_use_" + card.id)
        return if ((known(side) ?: said[side])?.useful(card) != false) null else Msg("no_use_" + card.id)
    }

    /** The gems tapped: what they are for and when the next one comes. */
    fun gemsLine(side: PieceColor): Msg = hands.getValue(side).let { if (it.mana >= it.manaMax) Msg("gems_full") else Msg("gems") }

    /** "What do I do now?" for [side], from what the game waits for. */
    fun nowLines(side: PieceColor): List<Msg> {
        fun one(k: String) = listOf(Msg("now_$k"))
        val solo = isBot(side.opposite)
        return when {
            ended != null -> one("end")
            game.phase == OtbPhase.SETUP -> one("setup")
            chance != null -> if (isBot(sideToMove)) one("wait") else one("chance")
            fight != null && !isBot(rolling!!) -> one("fight")
            biting != null -> listOf(wolfLine())
            inPlay != null && !isBot(inPlay!!.side) && rolling == null -> listOf(Msg("use_" + inPlay!!.card.id))
            rolling != null -> if (throwing && !isBot(rolling!!)) one("dice") else one("wait")
            question != null -> if (question!!.answered != null) one("fix") else one("question")
            choice != null -> one(if (choice?.card == CardType.PICK_A_CARD) "pick" else "choice")
            guardSquare != null -> if (ball?.answer != null || scales?.verdict != null) one("ball") else one("guard")
            ball != null && ball?.side == sideToMove -> one("ball_try")
            scales != null && scales?.side == sideToMove && !pendingTurn -> one("scales_try")
            game.landing != null && expected == null -> listOf(landLine(game.landing!!))
            backFrom != null -> one("fight_back")
            game.illegal != null && underway()?.captured == null -> blocked?.let { b -> listOf(b.msg) + if (b.kind == Blocked.Kind.PIN) one("pin") else emptyList() } ?: one("illegal")
            expected != null -> one(if (isBot(expected!!.first)) "bot" else "again")
            game.liftedPiece != null -> one("lifted")
            game.setupDifferences.isNotEmpty() -> one("fix")
            isBot(sideToMove) -> one("think")
            pendingTurn -> one("wait")
            else -> (if (game.position.inCheck) one("check") else emptyList()) +
                one(if (solo || side == sideToMove && setup.twoHumans) "turn" else if (sideToMove == PieceColor.WHITE) "turn_white" else "turn_black") +
                (if (side == sideToMove && hands.getValue(side).let { h -> h.canPlay() && h.cards.any { h.affordable(it) && whyNot(side, it) == null } }) one("card") else emptyList())
        }
    }

    /** What [card] costs, and why it cannot be played now if that is so (said when it is tapped). */
    /** The price when she cannot pay it. */
    fun price(side: PieceColor, card: CardType): Msg? = hands.getValue(side).short(card, side == sideToMove)
    fun cardLines(side: PieceColor, card: CardType): List<Msg> = hands.getValue(side).price(card).let { c ->
        if (isBot(side)) return listOf(if (c == 1) Msg("card_cost_one") else Msg("card_cost", c))
        // Too dear: how many are missing, and when it can be played.
        hands.getValue(side).short(card, side == sideToMove)?.let { listOf(it) } ?: listOfNotNull(if (card == CardType.BIGGER_POUCH) Msg("card_cost_all", c) else if (c == 1) Msg("card_cost_one") else Msg("card_cost", c), whyNot(side, card))
    }

    fun showHands() {
        for (c in PieceColor.entries) {
            val h = hands.getValue(c)
            if (!h.enabled) continue
            val playable = !isBot(c) && c == sideToMove && game.phase == OtbPhase.PLAYING && expected == null && !pendingTurn && guardSquare == null && rolling == null && !answering && choice == null && ended == null && inPlay == null && wolf == null && (fight == null || chance != null) && backFrom == null && game.landing == null
            // Eerste avontuur: no hand and no mana row until the cards are handed out.
            if (firstHidesHand && c == firstRun?.side || isBot(c) && firstRun?.guided == true) { host.fx().showHand(c, emptyList(), false, 0, 0, emptySet()) { false }; continue }
            val blocked = if (isBot(c)) emptySet() else h.cards.filterTo(HashSet()) { whyNot(c, it) != null || chance != null && it != CardType.SECOND_CHANCE }
            host.fx().versions(c, h.versions.toMap())
            host.fx().showHand(c, h.cards.toList(), playable, h.mana, h.manaMax, blocked) { i -> playCard(c, i) }
        }
    }

    private fun cardPlayed(side: PieceColor, card: CardType, bot: Boolean) {
        // A second chance follows a throw and a Time Traveller is the take-back itself: neither ever comes home.
        val v = hands.getValue(side).version(card); lay(side, card, v)
        if (card != CardType.SECOND_CHANCE && card != CardType.TIME_TRAVELLER) plays += Play(side, card, pliesPlayed, shieldLeft.getValue(side), v)
        cardsPlayed[side] = cardsPlayed.getValue(side) + 1
        emit(Ev.CARD_PLAY, side, "card" to card.id, *(if (v > 1) arrayOf("version" to v) else emptyArray()))
        emit(if (bot) Ev.BOT_CARD_PLAY else Ev.OPPONENT_CARD_PLAY, side, "card" to card.id)
        // The card's own sound comes when it works ([land], [throwDice]); in Battle at once.
        if (card.battle) emit(Ev.cardEffect(card), side)
        note = null; detail = null
        showHands()
    }

    private fun diceEvents(side: PieceColor, r: RollResult, all: List<Int> = emptyList()) {
        emit(Ev.DICE_LAND, side, "roll" to r.roll, *(if (all.size > 1) arrayOf("rolls" to all) else emptyArray()))
        emit(r.eventId, side, "roll" to r.roll)
    }

    /** A human plays the card at [index]; false (and card_blocked) when it is not allowed now. */
    fun playCard(side: PieceColor, index: Int): Boolean {
        val h = hands.getValue(side)
        if (side != sideToMove || isBot(side) || ended != null || expected != null || pendingTurn || guardSquare != null || rolling != null) { emit(Ev.CARD_BLOCKED, side, "reason" to "turn"); return false }
        val card = h.cards.getOrNull(index) ?: return false
        if (chance != null && card == CardType.SECOND_CHANCE) return takeChance()
        fun no(reason: String, why: Msg?): Boolean { emit(Ev.CARD_BLOCKED, side, "reason" to reason, "card" to card.id); why?.let { say(side, it, 5000) }; host.changed(); return false }
        if (fight != null || game.landing != null || backFrom != null || inPlay != null || wolf != null || answering || seeking || choice != null) return no("busy", inPlay?.let { Msg("use_" + it.card.id) })
        if (!h.affordable(card)) return no("mana", null) // The card stands up and says it itself ([price]).
        // A card with nothing to give now stays in the hand, and says why.
        // Not known yet: it may be played, and [power] waits for the answer.
        if (known(side) != null || card.battle || !card.looks && card != CardType.DANGER_SENSE) whyNot(side, card, now = true)?.let { return no("no_use", it) }
        // Before a piece is touched.
        if (card.battle && game.boardRead != game.position.placement && game.liftedPiece != null) return no("board", Msg("card_first"))
        val was = h.keep()
        if (h.play(index) == null) return false
        cardPlayed(side, card, bot = false)
        if (card.battle) { begin(side, card, was); host.changed(); return true }
        when (card) {
            CardType.TIME_TRAVELLER -> land(side, card) { takeBackButton(2, card = true) }
            CardType.TREASURE_CHEST -> { chests[side] = pliesPlayed; land(side, card) { showHands() } }
            CardType.SHIELD -> if (throws(side, card)) throwDice(side, card) { r ->
                shieldLeft[side] = shieldFor(r.roll); hint(side, card) { showAttacked(side) }
            } else { shieldLeft[side] = rules.shieldTurns; land(side, card) { hint(side, card) { showAttacked(side) } } }
            CardType.MARCHING_ORDERS -> { marchLeft[side] = rules.power(card, laid(side, card)); land(side, card) {} }
            CardType.PAYDAY -> { payLeft[side] = rules.power(card, laid(side, card)); payGot[side] = 0; land(side, card) {} }
            CardType.LOOSE_PIECES -> { answering = true; run(side, card); land(side, card) { looseSearch(side) } }
            CardType.TRUE_COLORS -> { answering = true; run(side, card); val e = epoch; val pos = game.position; land(side, card) { trueColors(side, pos, e) } }
            CardType.PICK_A_CARD -> { answering = true; val e = epoch; val pos = game.position; land(side, card) { withCards(side) { if (!moved(pos, side, card, e)) layPick(side) } } }
            CardType.BIGGER_POUCH -> { val own = ownMoves(side); land(side, card) { growPouch(side, own) } }
            CardType.AMBUSH -> throwDice(side, card) { r -> fox(side, r).let { f -> say(side, f.turns?.let { Msg("res_ambush", it) } ?: Msg("res_ambush_all"), 5000) }; if (side == sideToMove) hunt(side) }
            CardType.SPY -> { answering = true; run(side, card); val e = epoch; val pos = game.position; land(side, card) { spy(side, pos, e) } }
            CardType.CRYSTAL_BALL -> { ball = Ball(side, pliesPlayed, rules.power(card, laid(side, card))); land(side, card) {} }
            CardType.SECOND_OPINION -> { scales = Scales(side, pliesPlayed, rules.power(card, laid(side, card))); land(side, card) {} }
            CardType.TRACKER -> { answering = true; val e = epoch; val pos = game.position; land(side, card) { track(side, pos, e) } }
            CardType.THREE_DOORS -> { answering = true; val e = epoch; val pos = game.position; land(side, card) { showDoors(side, pos, e) } }
            CardType.FIRE_DRAGON -> land(side, card) { fixPlay(side); cardPly = game.moves.size; dragon(side) }
            CardType.DOUBLE_OR_NOTHING -> land(side, card) { stake(side) }
            CardType.UPGRADE -> land(side, card) { askUpgrade(side) }
            CardType.HOURGLASS -> throwDice(side, card) { r ->
                val n = rules.hourglassRoll[r.tier.ordinal]; clockMs[side] = clockMs.getValue(side) + n * 1000L; say(side, Msg("res_hourglass", n / 60))
            }
            CardType.SEER, CardType.ADVISOR -> {
                val run = HintRun(side, card, game.position, game.moves.size)
                hintRun = run; answering = true; val e = epoch
                if (card.luck) throwDice(side, card) { r -> run.roll = r; if (run.plan == null) status = Msg("moment"); reveal(run) }
                else land(side, card) { run.landed = true; if (run.plan == null) status = Msg("moment"); reveal(run) }
                val had = hadBefore(side); val taken = takenAt(); val elo = hintElo(side, card)
                host.background {
                    val m = advice.best(run.pos, had, analyzeSafe(run.pos, elo)); val why = Why.of(run.pos, m, taken)
                    val idea = runCatching { Tactics.ideaOf(run.pos, m) }.getOrDefault("develop")
                    host.post(0) { run.plan = m; run.idea = idea; run.why = why; if (epoch == e) reveal(run) }
                }
            }
            else -> { answering = true; land(side, card) { withCards(side) { answering = false; power(side, card, it); showHands(); host.changed() } } }
        }
        showHands()
        host.changed()
        return true
    }

    /** A card was played and has not answered yet: the next one waits. */
    private var answering = false
    /** What a card of this turn showed; [show] puts its lights and its line back. */
    class Hint(val side: PieceColor, val card: CardType, val ply: Int, val show: () -> Unit) {
        /** What it showed, to save it. */
        var lit: List<Mark>? = null; private set
        var line: Msg? = null; private set
        fun keep(marks: List<Mark>, msg: Msg?) { lit = marks; line = msg }
    }
    private val hints = mutableListOf<Hint>()
    /** The one whose lights are on. */
    var hintNow: Hint? = null; private set
    /** The hints of this turn, oldest first: only one is shown at a time, a tap on the others brings them back. */
    fun hintsNow(): List<Hint> = if (ended != null || game.phase != OtbPhase.PLAYING) emptyList() else hints.filter { it.ply == pliesPlayed && it.side == sideToMove }
    private fun hint(side: PieceColor, card: CardType, /** Of a card from an earlier turn: not over what is shown already. */ on: Boolean = false, show: () -> Unit) {
        val busy = hintNow?.takeIf { it.ply == pliesPlayed }; busy?.keep(marks, note?.msg); val h = Hint(side, card, pliesPlayed, show); hints.removeAll { it.ply != pliesPlayed }; hints += h
        if (!on || busy == null) { hintNow = h; show() } }
    fun showHint(h: Hint) {
        if (h !in hintsNow() || rolling != null || answering || choice != null || question != null || guardSquare != null || inPlay != null || fight != null || expected != null || game.liftedPiece != null) return
        tour = null; marks = emptyList(); note = null; detail = null; hintNow = h; h.show(); host.changed()
    }

    private fun light(sq: Collection<String>, c: Int) = sq.map { Mark(null, it, c) }

    private fun attackers(sq: List<String>) = sq.mapIndexed { i, s -> Mark(null, s, Colors.attacker(i)) }
    private fun named(sq: List<String>) = Pieces(sq.map { game.position.board[BoardFen.index(it)].lowercaseChar() to it }, dots = true)

    /** All own pieces that would be lost, red, and who attacks them, purple. */
    private fun showDangers() {
        reveal = 2
        marks = light(dangers.map { it.square }, Colors.HANGING) + light(dangers.flatMap { it.attackers }.distinct(), Colors.ATTACKER)
    }

    /** Lookout: one endangered piece with its attackers; with more of them one after another, round and round until the next move or a tap. */
    private var tour: List<Mark>? = null
    private fun showDanger(side: PieceColor, n: Int) {
        reveal = 2
        val d = dangers.getOrNull(n % dangers.size.coerceAtLeast(1)) ?: return
        val shown = light(listOf(d.square), Colors.HANGING) + attackers(d.attackers.take(3))
        val by = named(d.attackers.take(3)); val piece = "piece_" + d.piece.lowercaseChar(); val more = by.list.size > 1
        marks = shown
        if (dangers.size == 1) { say(side, if (more) Msg("res_danger_more", by, piece, d.square) else Msg("res_danger_sense_1", 1), -1); return }
        tour = shown
        say(side, Msg(if (more) "res_danger_nth_more" else "res_danger_nth", n % dangers.size + 1, dangers.size, by, piece, d.square), -1)
        host.post(DANGER_MS) { if (tour === shown && marks === shown && ended == null) { showDanger(side, n + 1); host.changed() } }
    }

    /** Stable Boy: one sleeping piece with its own squares; with more of them one after another. [naps] stand while [napsShown] are the marks. */
    private var naps: List<Pair<String, List<String>>> = emptyList()
    private var napsShown: List<Mark>? = null
    private fun showSleeper(n: Int) {
        val i = n % naps.size; val (sq, to) = naps[i]
        val shown = listOf(Mark(null, sq, Colors.sleeper(i))) + light(to, Colors.wake(i))
        marks = shown; napsShown = shown
        if (naps.size == 1) return
        tour = shown
        host.post(SLEEPER_MS) { if (tour === shown && marks === shown && ended == null) { showSleeper(i + 1); host.changed() } }
    }

    /** A tap on the words: enough seen. */
    fun stopTour(): Boolean = (tour != null && marks === tour).also { if (it) { marks = emptyList(); note = null; detail = null; host.changed() }; tour = null }

    /** The marks to show: a square that two lights need has the colour of the first, the most dangerous one. */
    private fun marksOnce(): List<Mark> = if (marks.any { it.from != null } || marks.distinctBy { it.to }.size == marks.size) marks
        else marks.groupBy { it.to }.values.map { l -> l.first() }

    /** Shield: for a few seconds every square the other side attacks. */
    private fun showAttacked(side: PieceColor) {
        val b = game.position.board
        val shown = light((0 until 64).filter { Threats.attackers(b, it, side.opposite).isNotEmpty() && (b[it] == ' ' || pieceColor(b[it]) == side) }.map(BoardFen::square), Colors.HANGING)
        marks = shown
        host.post(5000) { if (marks === shown) { marks = emptyList(); host.changed() } }
    }

    /** The cards that need no engine: everything they know, at once. */
    private fun power(side: PieceColor, card: CardType, a: CardAnswers) {
        val pos = game.position
        if (side != sideToMove || !a.useful(card)) {
            hands.getValue(side).giveBack(card); plays.remove(plays.lastOrNull { it.side == side && it.card == card })
            say(side, if (side != sideToMove) Msg("card_kept") else Msg("no_use_" + card.id)); return
        }
        when (card) {
            CardType.DANGER_SENSE -> {
                hint(side, card) { showDanger(side, 0) }
                helped.getValue(side) += dangers.map { it.idea }.distinct()
            }
            CardType.FREE_LUNCH -> a.lunch?.let { m ->
                helped.getValue(side) += Ev.CAPTURE_FREE
                playsNow(side).lastOrNull()?.told = m.uci
                hint(side, card) { marks = light(listOf(m.captureSquare ?: m.to), Colors.HINT_TO); say(side, Msg("res_free_lunch", "piece_the_" + m.captured!!.lowercase()), -1) }
            }
            CardType.PITCHFORK -> a.fork?.let { p ->
                helped.getValue(side) += Ev.FORK
                playsNow(side).lastOrNull()?.told = p.move!!.uci
                hint(side, card) { marks = light(p.targets, Colors.ATTACKER) + light(listOf(p.move!!.to), Colors.HINT_TO); say(side, Msg("res_pitchfork"), -1) }
            }
            CardType.STABLE_BOY -> {
                helped.getValue(side) += "develop"
                hint(side, card) { naps = a.wakes.take(3); showSleeper(0); say(side, Msg(if (naps.size > 1) "res_stable_boy" else "res_stable_boy_1", named(naps.map { it.first })), -1) }
            }
            CardType.MOAT -> CardSense.aims(pos).take(3).let { l ->
                val pieces = l.map { it.square }
                hint(side, card) { marks = attackers(pieces) + l.flatMapIndexed { i, a -> light(a.squares.filter { it !in pieces }, Colors.area(i)) }; say(side, Msg("res_moat", Aims(l)), -1) }
            }
            else -> {}
        }
        emit("hint_shown", side, "card" to card.id)
    }

    /** A hint card under way: its throw and Maia's answer come in any order. */
    private class HintRun(val side: PieceColor, val card: CardType, val pos: ChessPosition, val ply: Int) { var plan: ChessMove? = null; var idea = "develop"; var why: String? = null; var roll: RollResult? = null; var landed = false; var done = false }
    private var hintRun: HintRun? = null
    private val reveals = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)

    private fun hintElo(side: PieceColor, card: CardType) = if (isBot(side)) player(side).elo + (if (setup.preset == Preset.LEARNER) rules.botHintBonusLearner else rules.botHintBonus)
        else rules.hintElo(player(side).elo, laid(side, card))

    /** Seer: the piece with a good move. Advisor: low the piece, high the whole checked move, 20 the card back too. */
    private fun reveal(run: HintRun) {
        val m = run.plan ?: return
        val roll = run.roll
        if (roll == null && !run.landed || run.done || hintRun !== run || ended != null) return
        run.done = true; answering = false
        status = Msg("none")
        val side = run.side
        val h = hands.getValue(side)
        if (game.moves.size != run.ply || game.position.fen != run.pos.fen) {
            // She moved before the answer came: the card is not lost.
            h.giveBack(run.card); plays.remove(plays.lastOrNull { it.side == side && it.card == run.card }); say(side, Msg("card_kept")); showHands(); host.changed(); return
        }
        val whole = roll != null && roll.tier != RollTier.LOW
        if (whole) reveals[side] = reveals.getValue(side) + 1
        playsNow(side).lastOrNull { it.card == run.card }?.let { it.whole = whole; it.told = m.uci }
        if (roll?.tier == RollTier.TOP) { h.giveBack(run.card); playsNow(side).lastOrNull { it.card == run.card }?.free = true }
        val idea = run.idea
        helped.getValue(side) += idea
        hint(side, run.card) {
            marks = if (whole) listOf(Mark(m.from, m.to, Colors.HINT_TO)) else light(listOf(m.from), Colors.HINT_FROM)
            say(side, if (whole) (run.why?.let { Msg("res_advisor_why", m.from, m.to, it) } ?: Msg("res_advisor", m.from, m.to)) else Msg("res_piece"), -1)
        }
        emit("hint_shown", side, "card" to run.card.id, "tier" to roll?.tier?.name?.lowercase(), "uci" to m.uci, "calc" to advice.ms)
        showHands(); host.changed()
    }

    // ------------------------------------------------------------------ the new cards (0.6.2, V062)

    /** A card that lies on the table: [left] own turns (the number on its badge), null when it waits for something. */
    data class Lying(val side: PieceColor, val card: CardType, val left: Int?, /** As strong as it was played. */ val version: Int = 1)
    /** How strong the last one of each card was when it was played: that one works, also when its type is upgraded meanwhile. */
    private val laid = PieceColor.entries.associateWith { HashMap<CardType, Int>() }
    private fun lay(side: PieceColor, card: CardType, v: Int) { laid.getValue(side).let { if (v > 1) it[card] = v else it -= card } }
    fun laid(side: PieceColor, card: CardType) = laid.getValue(side)[card] ?: 1
    /** What lies on the table for [side]. */
    fun lying(side: PieceColor): List<Lying> = if (ended != null) emptyList() else listOfNotNull(
        Lying(side, CardType.AMBUSH, foxLeft(side)).takeIf { foxAsleep(side) },
        // Its last turn is over when the move is looked at: until then it can still warn.
        shieldLeft.getValue(side).let { if (it == 0 && shieldLooks == side && (pendingTurn || guardSquare != null)) 1 else it }.takeIf { it > 0 }?.let { Lying(side, CardType.SHIELD, it) },
        marchLeft.getValue(side).takeIf { it > 0 }?.let { Lying(side, CardType.MARCHING_ORDERS, it) },
        payLeft.getValue(side).takeIf { it > 0 }?.let { Lying(side, CardType.PAYDAY, it) },
        *RUNS.map { c -> runLeft(side, c).takeIf { it > 0 }?.let { Lying(side, c, it) } }.toTypedArray(),
        Lying(side, CardType.TREASURE_CHEST, null).takeIf { side in chests }).map { it.copy(version = laid(side, it.card)) }
    private var shieldLooks: PieceColor? = null
    /** Upgraded cards that go on after this turn ([RUNS]): the own moves made when each is over. From the moves, so a move taken back gives its turn back. */
    private val runs = PieceColor.entries.associateWith { HashMap<CardType, Int>() }
    /** In how many own turns [card] still shows something, this one too. */
    private fun runLeft(side: PieceColor, card: CardType) = ((runs.getValue(side)[card] ?: 0) - ownMoves(side)).coerceAtLeast(0)
    private fun run(side: PieceColor, card: CardType) { val n = rules.power(card, laid(side, card)); if (n > 1) runs.getValue(side)[card] = ownMoves(side) + n }
    /** The start of an own turn: what goes on shows itself again, for this position. */
    private fun goOn(side: PieceColor) {
        if (isBot(side) || setup.battle) return; val pos = game.position; val e = epoch
        fun shown(c: CardType) = hintsNow().any { it.card == c }
        /** When nothing else is going on; the first of them has the lights, a tap brings the others. */
        fun quietly(c: CardType, show: () -> Unit) {
            if (epoch != e || ended != null || game.position.fen != pos.fen || expected != null || game.replying || shown(c) || runLeft(side, c) <= 0) return
            if (rolling != null || answering || question != null || guardSquare != null || choice != null || tryMove != null || game.liftedPiece != null) { host.post(600) { quietly(c, show) }; return }
            show(); showHands(); host.changed()
        }
        for (c in RUNS) if (runLeft(side, c) > 0 && playsNow(side).none { it.card == c } && !shown(c)) when (c) {
            CardType.SPY -> host.background { val p = plan(pos, side); if (p != null) host.post(0) { quietly(c) { showPlan(side, p, on = true) } } }
            CardType.LOOSE_PIECES -> host.background { val s = runCatching { host.loose(pos, side) }.getOrNull(); host.post(0) { quietly(c) { looseFound(pos, side, s); showLoose(side, on = true) } } }
            else -> host.background { val w = shadesOf(pos); host.post(0) { quietly(c) { showColors(side, w, on = true) } } }
        }
    }

    /** Who has to answer something first, whoever is to move: his own move, a question, a second chance. */
    val answers: PieceColor? get() = (if (guardPrompt) game.lastMove?.color else null) ?: question?.side ?: chance?.let { if (it.move.piece.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK }

    /** What to do now because of a card: it stays in the middle of the table until it is done or over (V062). */
    data class Task(val side: PieceColor, val card: CardType, val msg: Msg)
    fun task(): Task? {
        ball?.takeIf { trying && ended == null }?.let { return Task(it.side, CardType.CRYSTAL_BALL, status) }
        scales?.takeIf { trying && ended == null }?.let { return Task(it.side, CardType.SECOND_OPINION, status) }
        weighed?.takeIf { it.ply == pliesPlayed && ended == null && expected == null && question == null && game.liftedPiece == null && game.setupDifferences.isEmpty() && game.illegal == null }?.let { return Task(it.side, CardType.SECOND_OPINION, it.msg) }
        val side = sideToMove
        if (setup.battle || isBot(side) || ended != null || game.phase != OtbPhase.PLAYING || expected != null || question != null || guardSquare != null || pendingTurn || rolling != null || answering || choice != null ||
            fight != null || inPlay != null || game.setupDifferences.isNotEmpty() || game.illegal != null || blocked != null || firstRun?.guided == true) return null
        fun turns(key: String, n: Int) = if (n == 1) Msg(key + "_one") else Msg(key, n)
        val play = plays.lastOrNull { it.side == side && it.ply == pliesPlayed }
        val card = hintNow?.takeIf { it in hintsNow() }?.card ?: play?.card ?: CardType.CRYSTAL_BALL.takeIf { ball?.side == side } ?: CardType.SECOND_OPINION.takeIf { scales?.side == side } ?: if (payLeft.getValue(side) > 0 && (marchLeft.getValue(side) <= 0 || marchers(side).isEmpty())) CardType.PAYDAY else CardType.MARCHING_ORDERS
        return when (card) {
            CardType.MARCHING_ORDERS -> marchLeft.getValue(side).takeIf { it > 0 && marchers(side).isNotEmpty() }?.let { if (marchersNow(side).isEmpty()) Msg("task_march_pawn") else turns("task_marching", it) }
            CardType.PAYDAY -> payLeft.getValue(side).takeIf { it > 0 }?.let { turns("task_payday", it) }
            CardType.SHIELD -> shieldLeft.getValue(side).takeIf { it > 0 }?.let { turns("task_shield", it) }
            CardType.AMBUSH -> foxes[side]?.let { f -> if (f.sprung == pliesPlayed) f.catch?.msg else if (foxAsleep(side)) foxLeft(side)?.let { turns("task_fox", it) } ?: Msg("task_ambush") else null }
            CardType.SPY -> Msg("task_spy")
            CardType.THREE_DOORS -> Msg(if (doors?.away != null) "task_two_doors" else "task_three_doors")
            CardType.CRYSTAL_BALL -> (ball?.tries ?: 1).let { if (it > 1) Msg("task_crystal_ball_more", it) else Msg("task_crystal_ball") }.takeIf { ball?.side == side && ball?.answer == null }
            CardType.SECOND_OPINION -> (scales?.tries ?: 1).let { if (it > 1) Msg("task_second_opinion_more", it) else Msg("task_second_opinion") }.takeIf { scales?.side == side && scales?.verdict == null }
            CardType.ADVISOR -> Msg(if (play?.whole == true || plays.lastOrNull { it.card == card }?.whole == true) "task_advisor" else "task_advisor_piece")
            CardType.TREASURE_CHEST -> Msg("task_treasure", chestGems(side))
            CardType.LOOSE_PIECES -> looseNow(side)
            CardType.TRUE_COLORS -> Msg(if (shades().isEmpty()) "task_true_colors" else "true_colors_up").takeIf { colored() != null }
            CardType.UPGRADE -> Msg("task_upgrade").takeIf { plays.lastOrNull { it.side == side && it.card == card }?.whole == true }
            CardType.BIGGER_POUCH -> Msg("task_bigger_pouch", hands.getValue(side).manaMax)
            CardType.FIRE_DRAGON, CardType.DOUBLE_OR_NOTHING -> Msg("task_move")
            else -> null
        }?.let { Task(side, card, it) }
    }

    // Marching Orders
    /** The first squares of knights, bishops, rooks and queen where the piece never moved: these can still pay. */
    /** The files the pieces start on, knights first; the king does not count. */
    private val homes: List<Pair<Char, Char>> = (if (setup.freestyle) Freestyle.row(setup.row) else "RNBQKBNR").lowercase().mapIndexed { i, k -> 'a' + i to k }.filter { it.second != 'k' }.sortedBy { "nbrq".indexOf(it.second) }
    fun marchers(side: PieceColor): List<String> {
        val home = if (side == PieceColor.WHITE) '1' else '8'
        return homes.filter { (f, k) -> val sq = "$f$home"
            game.position.board[BoardFen.index(sq)].let { it != ' ' && it.lowercaseChar() == k && pieceColor(it) == side } && sq !in marched.getValue(side) && game.moves.none { it.color == side && (it.move.from == sq || it.move.castle && it.move.rookFrom == sq) }
        }.map { "${it.first}$home" }
    }
    private var marchKey = ""; private var marchSquares = emptyList<String>()
    /** The ones to light: knights and bishops that can move, a rook that can castle; the other rooks and the queen only when no knight or bishop is left. */
    fun marchersNow(side: PieceColor): List<String> {
        val key = game.position.fen + side + marched.getValue(side).size; if (key == marchKey) return marchSquares
        val own = marchers(side)
        val minors = own.filter { game.position.board[BoardFen.index(it)].lowercaseChar() in "nb" }  // rooks and the queen by a plain move only when these are all out
        marchSquares = if (sideToMove != side) emptyList() else own.filter { sq -> game.options.any { it.from == sq && (minors.isEmpty() || sq in minors) || it.castle && sq == it.rookFrom } }
        marchKey = key; return marchSquares
    }

    private var touched: List<String>? = null
    /** [card] of [side] on the table is touched (null: let go): what it is about lights up while its label is there. The Shield: your pieces that can be lost now. */
    fun touch(side: PieceColor, card: CardType?) {
        touched = if (card != CardType.SHIELD || isBot(side) || game.phase != OtbPhase.PLAYING || ended != null) null
            else runCatching { val b = game.position.board; Tactics.dangers(game.position.withSide(side), side).map { it.square }.filter { pieceColor(b[BoardFen.index(it)]) == side } }.getOrNull()
        host.changed()
    }

    // Ambush
    /** Played at [ply]; [sprung]: the ply it leapt at, or -1. */
    /** Laid down after [ply] moves. It waits [turns] own turns after that one, until [end] own moves have been made; null: the whole game. */
    private class Fox(val ply: Int, val end: Int?, val turns: Int?) { var sprung = -1; var catch: Hunt.Catch? = null }
    private val foxes = mutableMapOf<PieceColor, Fox>()
    fun foxAsleep(side: PieceColor) = foxes[side]?.let { it.sprung < 0 && (foxLeft(side) ?: 1) > 0 } ?: false
    /** How many own turns it still waits; from the moves, so that a move taken back gives its turn back. Null: no end. */
    private fun foxLeft(side: PieceColor): Int? = foxes[side]?.let { f -> f.end?.let { (it - ownMoves(side)).coerceIn(0, f.turns ?: 20) } }
    private fun foxTurns(roll: Int): Int? = if (roll >= 20) null else maxOf(roll, rules.foxTurnsMin)
    private fun fox(side: PieceColor, r: RollResult): Fox { val n = foxTurns(r.roll); return Fox(pliesPlayed, n?.let { ownMoves(side) + 1 + it }, n).also { foxes[side] = it } }

    /** What [side] had before the other's last move: only taking back is nothing to spring for. */
    private fun hadBefore(side: PieceColor) = game.moves.lastOrNull()?.let { runCatching { Tactics.material(ChessPosition.fromFen(it.fenBefore).board, side) }.getOrNull() } ?: Int.MIN_VALUE
    /** Something to win, and the engine agrees that it is good (worker thread). */
    private fun catch(pos: ChessPosition, had: Int): Hunt.Catch? = advice.catch(pos, had)

    /** Looks whether the sleeping fox of [side] can spring now; after a take-back it shows its catch again. */
    private fun hunt(side: PieceColor) {
        val fox = foxes[side] ?: return
        if (fox.sprung == pliesPlayed) { fox.catch?.let { advice.known(game.position, hadBefore(side), it); showCatch(side, it) }; return }
        if (!foxAsleep(side) || isBot(side)) return
        val pos = game.position; val had = hadBefore(side); val e = epoch
        fun still() = epoch == e && ended == null && game.position.fen == pos.fen && foxes[side] === fox && fox.sprung < 0 && expected == null && !game.replying
        fun leap(c: Hunt.Catch) {
            if (!still()) return
            // One thing at a time: after the question, the die or the other card.
            if (rolling != null || answering || question != null || guardSquare != null || choice != null || game.liftedPiece != null) { host.post(600) { leap(c) }; return }
            spring(side, fox, c); showCatch(side, c); showHands(); host.changed()
        }
        host.background { val c = catch(pos, had); if (c != null) host.post(0) { leap(c) } }
    }

    private fun spring(side: PieceColor, fox: Fox, c: Hunt.Catch) {
        fox.sprung = pliesPlayed; fox.catch = c
        emit("ambush_spring", side, "uci" to c.move.uci, "kind" to c.kind.name.lowercase())
        if (isBot(side)) { if (!isBot(side.opposite)) say(side.opposite, Msg("bot_spring"), -1) } else helped.getValue(side) += if (c.kind == Hunt.Kind.FORK) Ev.FORK else Ev.CAPTURE_FREE
        host.changed()
    }

    /** The fox points at the prey. As a Learner she sees after a while which piece can do it too, but not where it goes. */
    private fun showCatch(side: PieceColor, c: Hunt.Catch) = hint(side, CardType.AMBUSH) {
        marks = light(c.prey, Colors.HINT_TO)
        say(side, c.msg, 5000)
        if (setup.tutored) { val e = epoch; val ply = pliesPlayed
            fun tell() { if (epoch != e || pliesPlayed != ply || ended != null || hintNow?.card != CardType.AMBUSH) return; if (game.liftedPiece != null || rolling != null || question != null) { host.post(1000) { tell() }; return }; marks = light(c.prey, Colors.HINT_TO) + light(listOf(c.move.from), Colors.HINT_FROM); host.changed() }
            host.post(FOX_TELLS_MS) { tell() } }
    }

    // What Maia said she would play
    /** Crystal Ball: her answer per position. She gives the same one when it comes up. */
    private val kept = java.util.concurrent.ConcurrentHashMap<String, String>()
    private class Spied(val move: ChessMove, val ply: Int)
    /** Spy: her plan, while her next turn is the one after [Spied.ply]. */
    @Volatile private var spied: Spied? = null

    /** The move she has to play because a card showed it, or null (worker thread). A spied one only while nothing changed for it. */
    private fun told(pos: ChessPosition, a: Analysis): ChessMove? {
        kept[pos.fen]?.let { u -> pos.move(u)?.let { return it } }
        val s = spied?.takeIf { it.ply + 1 == pliesPlayed } ?: return null
        val m = pos.move(s.move.uci)?.takeIf { it.captured == s.move.captured && it.piece == s.move.piece } ?: return null
        // The player did something about it: then she looks again.
        if (pos.inCheck || (a.moves.firstOrNull { it.first.uci == m.uci }?.second ?: 0f) < 0.03f || Tactics.blunderLoss(pos, m, rules.guardLossPawns) > 0) return null
        return m
    }

    /** The move the opponent chooses as the one after [plies] others; the brothers each in their own way. */
    private fun pick(pos: ChessPosition, a: Analysis, plies: Int, side: PieceColor): ChessMove? {
        val began = host.now(); val style = Style.of(setup.turn(plies)); if (setup.battle) return style?.choose(pos, a, rnd) ?: a.sample(rnd)
        val was = game.moves.map { ChessPosition.fromFen(it.fenBefore).let { p -> p.placement to p.sideToMove } }.groupingBy { it }.eachCount()
        return Strength.of(player(side).elo).choose(pos, a, plies, rnd, style, look = { seen(it, side) }, again = { (was[it.placement to it.sideToMove] ?: 0) >= 2 }, late = { host.now() - began > AHEAD_MS })
            .also { android.util.Log.i("DungeonQA", "chose in ${host.now() - began} ms") }
    }
    /** What the network says at the strength of the opponent [side]. */
    private fun seen(pos: ChessPosition, side: PieceColor) = Strength.of(player(side).elo).net.let { n -> runCatching { engine.opponent(pos, n) }.getOrElse { android.util.Log.e("Dungeon", "opponent's network failed", it); analyzeSafe(pos, n, n) } }
    /** Longer than this the opponent does not look ahead: the best move so far is played. */
    private val AHEAD_MS = 6000L
    private fun botMove(pos: ChessPosition, side: PieceColor): ChessMove? = (if (setup.battle) analyzeSafe(pos, player(side).elo, player(side.opposite).elo) else seen(pos, side)).let { a ->
        val m = pick(pos, a, pliesPlayed + if (pos.sideToMove == game.position.sideToMove) 0 else 1, side) ?: return null
        if (shieldLeft.getValue(side) <= 0) m else (listOf(m) + a.moves.take(5).map { it.first }).firstOrNull { Tactics.blunderLoss(pos, it, rules.guardLossPawns) == 0 }?.also { if (it.uci != m.uci) shieldChose = pos.fen to it.uci } ?: m
    }
    /** The position in which the shield of the opponent kept him from another move, and the move it became. */
    @Volatile private var shieldChose: Pair<String, String>? = null

    private fun moved(run: ChessPosition, side: PieceColor, card: CardType, e: Int): Boolean {
        if (epoch != e || ended != null) return true
        answering = false
        // The same board, but the card came home meanwhile (a move taken back): no answer either.
        if (game.position.fen == run.fen) return playsNow(side).none { it.card == card }
        notUsed(side, card, Msg("card_kept")); return true
    }
    private fun notUsed(side: PieceColor, card: CardType, why: Msg) {
        runs.getValue(side) -= card; hands.getValue(side).giveBack(card); plays.remove(plays.lastOrNull { it.side == side && it.card == card }); say(side, why); showHands(); host.changed()
    }

    private fun spy(side: PieceColor, pos: ChessPosition, e: Int) {
        status = Msg("moment")
        host.background {
            val p = plan(pos, side)
            host.post(0) {
                if (moved(pos, side, CardType.SPY, e)) return@post
                status = Msg("none")
                if (p == null) { notUsed(side, CardType.SPY, Msg("no_use_spy")); return@post }
                playsNow(side).lastOrNull { it.card == CardType.SPY }?.told = null
                showPlan(side, p); showHands(); host.changed()
            }
        }
    }
    /** What the other one wants to play in [pos], where [side] is to move, and a word for it (worker thread). */
    private fun plan(pos: ChessPosition, side: PieceColor): Pair<ChessMove, String?>? {
        val his = CardSense.forSide(pos, side.opposite)?.takeIf { it.legalMoves.isNotEmpty() } ?: return null; val m = botMove(his, side.opposite) ?: return null
        return m to Why.word(his, m)
    }
    private fun showPlan(side: PieceColor, p: Pair<ChessMove, String?>, on: Boolean = false) {
        val (m, word) = p; spied = Spied(m, pliesPlayed)
        hint(side, CardType.SPY, on) {
            marks = listOf(Mark(m.from, m.to, Colors.ATTACKER)) + listOfNotNull(m.captureSquare?.let { Mark(null, it, Colors.HANGING) })
            val from = Pieces(listOf(m.piece.lowercaseChar() to m.from), dots = true)
            val plan = m.captured?.let { Msg("res_spy_takes", from, "piece_the_" + it.lowercaseChar(), m.to) } ?: Msg("res_spy", from, m.to)
            say(side, word?.let { Msg("spy_word", it, plan) } ?: plan, -1)
        }
        emit("hint_shown", side, "card" to CardType.SPY.id, "foe" to m.uci)
    }

    // Three Choices
    class Doors(val moves: List<ChessMove>, val best: Int, val ply: Int, /** Upgraded: this one, the worst, hops away before she chooses. */ val away: Int? = null) { val right get() = moves[best] }
    /** The doors that are open now. */
    var doors: Doors? = null; private set
    private var doorsAt = 0L
    /** Touched on the screen: only this one stays lit. */
    var doorPicked: Int? = null; private set
    private var doorMarks: List<Mark>? = null
    /** After the move: which door was the best ([Doors.best]) and which one was taken, null: none of the three. [side]: whose card it was. On the screen for [ANSWER_MS] or until a tap. */
    class DoorAnswer(val side: PieceColor, val moves: List<ChessMove>, val best: Int, val taken: Int?, val away: Int? = null) { val good get() = best == taken; /** Why it is the best one, [Why]. */ var why: String? = null }
    var doorAnswer: DoorAnswer? = null; private set
    private fun answerDoors(side: PieceColor, d: Doors, m: ChessMove, pos: ChessPosition? = null) {
        val a = DoorAnswer(side, d.moves, d.best, d.moves.indexOfFirst { it.uci == m.uci }.takeIf { it >= 0 && it != d.away }, d.away); doorAnswer = a
        pos?.let { p -> val taken = takenAt(p); host.check { val w = Why.of(p, d.right, taken); if (w != null) host.post(0) { a.why = w; if (doorAnswer === a) host.changed() } } }
        host.post(ANSWER_MS) { if (doorAnswer === a) closeAnswer() }
    }
    fun closeAnswer() { if (doorAnswer != null) { doorAnswer = null; host.changed() } }
    fun pickDoor(i: Int?) { if (doorPicked != i) { doorPicked = i; host.changed() } }
    /** The doors that are lit: the touched one, those of the piece in the hand (or of the piece to be taken), else all. */
    fun openDoors(now: Long): List<Int> {
        val d = doors ?: return emptyList(); if (marks !== doorMarks || ended != null || question != null || guardSquare != null || expected != null) return emptyList()
        val up = game.liftedPiece?.sourceSquare ?: underway()?.let { m -> m.captureSquare ?: m.to }
        return d.moves.indices.filter { i -> i != d.away && d.moves[i].let { up == null || it.from == up || it.captureSquare == up } && (up != null || doorPicked == null || doorPicked == i) }
    }
    private fun doorAge(now: Long) = now - doorsAt
    /** The only door that is lit, null while there are more. */
    fun doorNow(now: Long): Int? = openDoors(now).singleOrNull()

    private fun openDoors(pos: ChessPosition, side: PieceColor, ranked: Analysis, had: Int): Doors? {
        val (l, i) = advice.doors(pos, had, analyzeSafe(pos, hintElo(side, CardType.THREE_DOORS)), ranked.moves.map { it.first }) ?: return null
        return Doors(l, i, pliesPlayed, if (rules.power(CardType.THREE_DOORS, laid(side, CardType.THREE_DOORS)) > 0) advice.worst(pos, l, i) else null)
    }
    private fun openDoors(side: PieceColor, d: Doors) {
        doorsAt = host.now(); doorPicked = null
        hint(side, CardType.THREE_DOORS) {
            marks = d.moves.flatMapIndexed { i, m -> if (i == d.away) emptyList() else listOf(Mark(null, m.from, Colors.door(i)), Mark(null, m.to, Colors.door(i))) }; doorMarks = marks
            say(side, Msg(if (d.away != null) "res_two_doors" else "res_three_doors"), -1)
        }
    }
    /** The door Maia takes: the likeliest of the three at her own level. */
    private fun doorOf(d: Doors, a: Analysis): ChessMove = d.moves.maxByOrNull { m -> a.moves.firstOrNull { it.first.uci == m.uci }?.second ?: 0f }!!

    private fun showDoors(side: PieceColor, pos: ChessPosition, e: Int) {
        status = Msg("moment"); val had = hadBefore(side); val asked = host.now()
        host.background {
            val d = runCatching { openDoors(pos, side, analyzeSafe(pos, player(side).elo), had) }.getOrNull()
            host.post(0) {
                if (moved(pos, side, CardType.THREE_DOORS, e)) return@post
                status = Msg("none")
                if (d == null) { notUsed(side, CardType.THREE_DOORS, Msg("no_use_three_doors")); return@post }
                doors = d; openDoors(side, d); emit("doors_open", side)
                emit("hint_shown", side, "card" to CardType.THREE_DOORS.id, "doors" to d.moves.joinToString(",") { it.uci }, "ms" to host.now() - asked, "calc" to advice.ms); showHands(); host.changed()
            }
        }
    }

    /** Where the last move before [pos] took something, or null: then taking there is only taking back. */
    private fun takenAt(pos: ChessPosition = game.position) = game.moves.lastOrNull { it.fenAfter == pos.fen }?.move?.captureSquare
    /** She found the move herself that the fox or the owl had in mind: now it can say why it is good (dungeon/LEARN-WHY.md). Not before, that would give it away. */
    private fun learn(side: PieceColor, m: ChessMove, before: ChessPosition) {
        if (isBot(side)) return; val ply = pliesPlayed
        val fox = foxes[side]?.let { it.sprung == ply - 1 && it.catch?.move?.uci == m.uci } == true
        if (!fox && plays.none { it.side == side && it.card == CardType.ADVISOR && it.ply == ply - 1 && !it.whole && it.told == m.uci }) return
        val taken = takenAt(before)
        host.check { val w = Why.of(before, m, taken) ?: return@check
            host.post(0) { if (pliesPlayed in ply..ply + 1 && game.moves.getOrNull(game.moves.size - 1 - (pliesPlayed - ply))?.move?.uci == m.uci && ended == null && guardSquare == null && question == null && doorAnswer == null) {
                say(side, Msg("why_yes", w), 6000); emit("why", side, "why" to w); host.changed() } } }
    }

    /** The best door after another one was taken: on the board as soon as the move is dealt with. */
    private var litDoor: List<Mark> = emptyList()
    /** A move was played while the doors were open: was it the best one? If not, that one lights up briefly. No gems either way (owner 12-27). */
    private fun tryDoor(side: PieceColor, m: ChessMove, before: ChessPosition) {
        val d = doors ?: return; doors = null
        if (isBot(side)) return
        answerDoors(side, d, m, before)
        if (isBot(side.opposite)) restUntil = host.now() + REST_MS  // time to look at the green way before she moves
        if (m.uci != d.right.uci) {
            val lit = listOf(Mark(d.right.from, d.right.to, Colors.HINT_TO)); litDoor = lit
            host.post(3000) { if (marks === lit) { marks = emptyList(); host.changed() } }
            emit("door_wrong", side); return
        }
        emit("door_right", side, "door" to d.best)
    }

    /** Marching Orders: a piece that leaves its first square for the first time pays a gem; one turn less. */
    private fun march(pm: PlayedMove, side: PieceColor) {
        val left = marchLeft.getValue(side); if (left <= 0) return
        marchLeft[side] = left - 1
        val m = pm.move; val home = if (side == PieceColor.WHITE) '1' else '8'
        // Castling brings out the rook.
        val from = m.rookFrom ?: m.from
        val first = m.castle || from[1] == home && (from[0] to m.piece.lowercaseChar()) in homes
        val card = plays.lastOrNull { it.side == side && it.card == CardType.MARCHING_ORDERS }
        val pays = first && game.moves.dropLast(1).none { it.color == side && it.move.from == from } && marched.getValue(side).add(from) && hands.getValue(side).gainMana(1) > 0
        if (pays) { marchPaid[pliesPlayed - 1] = from; card?.let { it.gems++ }; emit("march_gem", side, "left" to left - 1) }
        if (isBot(side)) return
        val n = card?.gems ?: 0
        if (left == 1) say(side, if (n == 1) Msg("march_done_one") else Msg("march_done", n), 6000) else if (pays) say(side, Msg("march_gem"), 4000)
    }

    /** Payday: what is taken pays, as far as it fits; one turn less. */
    private fun payday(pm: PlayedMove, side: PieceColor) {
        val left = payLeft.getValue(side); if (left <= 0) return
        payLeft[side] = left - 1
        val worth = pm.move.captured?.let(rules::payFor) ?: 0; val got = hands.getValue(side).gainMana(worth)
        if (got > 0) { paid[pliesPlayed - 1] = got; payGot[side] = payGot.getValue(side) + got; emit("payday_gem", side, "left" to left - 1, "gems" to got) }
        if (isBot(side)) return
        val n = payGot.getValue(side)
        if (worth > 0 && got == 0) say(side, Msg("payday_full"), 5000)
        else if (left == 1) say(side, if (n == 1) Msg("payday_done_one") else Msg("payday_done", n), 6000)
        else if (got > 0) say(side, if (got == 1) Msg("payday_gem_one") else Msg("payday_gem", got), 4000)
    }

    // Crystal Ball
    /** Played at [ply]: the next move is a try; then [answer] is what Maia would play. */
    class Ball(val side: PieceColor, val ply: Int, /** So many moves can be tried, this one too. */ val tries: Int = 1) { var answer: ChessMove? = null }
    var ball: Ball? = null; private set

    /** The tried move [m] stands on the board: Maia's answer, and the choice to keep it or take it back (as with the guard). */
    private fun gaze(b: Ball, m: ChessMove, after: ChessPosition) {
        pendingTurn = true; status = Msg("moment")
        val e = epoch; val foe = b.side.opposite
        host.background {
            val reply = kept[after.fen]?.let(after::move) ?: botMove(after, foe)
            host.post(0) {
                fun gone() = epoch != e || ball !== b || game.position.fen != after.fen || ended != null
                if (gone()) return@post
                if (reply == null) { pendingTurn = false; ball = null; startTurn(host.now()); return@post }
                kept[after.fen] = reply.uci
                emit("ball_look", b.side)
                // The answer comes with the chime.
                host.post(560) {
                    if (gone()) return@post
                    pendingTurn = false; b.answer = reply
                    plays.remove(plays.lastOrNull { it.side == b.side && it.card == CardType.CRYSTAL_BALL })
                    guardSquare = reply.to; guardLight = reply.to; takebacksAllowed = 1
                    marks = listOf(Mark(reply.from, reply.to, Colors.ATTACKER)) + listOfNotNull(reply.captureSquare?.let { Mark(null, it, Colors.HANGING) })
                    val from = Pieces(listOf(reply.piece.lowercaseChar() to reply.from), dots = true)
                    status = reply.captured?.let { Msg("ball_takes", from, "piece_" + it.lowercaseChar(), reply.to) } ?: Msg("ball_answer", from, reply.to)
                    emit("ball_answer", b.side, "uci" to reply.uci, "tried" to m.uci); host.changed()
                }
            }
        }
    }

    // Second Opinion
    /** Played at [ply]: the next move is weighed. */
    class Scales(val side: PieceColor, val ply: Int, /** So many moves may be taken back. */ val tries: Int = 1) { var verdict: Advice.Verdict? = null }
    var scales: Scales? = null; private set
    /** What the scales said of the move that was just played, for [WEIGHED_MS]. */
    private class Weighed(val side: PieceColor, val msg: Msg, val ply: Int)
    private var weighed: Weighed? = null
    /** The green square then is the answer in the words, not a hint. */
    val scalesSaid get() = weighed != null

    /** The move stands on the board. Good and fine go on at once; "look again" waits: keep it, or take it back once. */
    private fun weigh(s: Scales, pm: PlayedMove) {
        pendingTurn = true; status = Msg("moment")
        val e = epoch; val before = ChessPosition.fromFen(pm.fenBefore)
        host.background {
            // Stockfish, with the limits of True Colors: the two cards never disagree. Without it the network.
            val v = runCatching { host.worth(before) }.getOrNull()?.takeIf { it.size == before.legalMoves.size }?.let { Shades.of(it)[pm.move.uci] }?.let(Shades::verdict)
                ?: runCatching { advice.weigh(before, pm.move) }.getOrDefault(Advice.Verdict.FINE)
            host.post(0) {
                if (epoch != e || scales !== s || game.position.fen != pm.fenAfter || ended != null) return@post
                pendingTurn = false; s.verdict = v
                plays.remove(plays.lastOrNull { it.side == s.side && it.card == CardType.SECOND_OPINION })
                emit("weighed", s.side, "uci" to pm.move.uci, "verdict" to v.name.lowercase())
                if (v == Advice.Verdict.AGAIN) { guardSquare = pm.move.to; guardLight = pm.move.to; takebacksAllowed = 1; status = Msg("weigh_again"); host.changed() }
                else {
                    tryMove = null; scales = null; takebacksAllowed = 0
                    // The other side waits until it is read.
                    if (isBot(s.side.opposite)) restUntil = host.now() + WEIGHED_MS
                    onMove(pm, host.now(), false, kept = true)
                    if (ended != null) { host.changed(); return@post }
                    status = Msg("none")
                    val lit = if (v == Advice.Verdict.GOOD) light(listOf(pm.move.to), Colors.HINT_TO) else emptyList(); if (lit.isNotEmpty()) marks = lit
                    val w = Weighed(s.side, Msg("weigh_" + v.name.lowercase()), pliesPlayed); weighed = w; host.changed()
                    host.post(WEIGHED_MS) { if (weighed === w) { weighed = null; if (lit.isNotEmpty() && marks === lit) marks = emptyList(); host.changed() } }
                }
            }
        }
    }

    // Tracker
    /** For the turn after [ply] moves: from each piece the squares where it gives check, takes or attacks something. */
    class Tracking(val side: PieceColor, val ply: Int, val squares: Map<String, Map<String, Tracks.Kind>>)
    var tracking: Tracking? = null; private set
    private fun track(side: PieceColor, pos: ChessPosition, e: Int) {
        host.background { val t = runCatching { Tracks.of(pos) }.getOrDefault(emptyMap())
            host.post(0) { if (epoch != e || !answering) return@post
                answering = false; if (game.position.fen == pos.fen && ended == null) tracking = Tracking(side, pliesPlayed, t); showHands(); host.changed() } }
    }

    // A choice on the screen
    /** [options]: gems to stake (Int), or the other's cards (CardType). The screen calls [choose]. */
    class Choice(val side: PieceColor, val card: CardType, val options: List<Any>, val steal: Boolean = false, val pick: (Int) -> Unit)
    var choice: Choice? = null; private set
    fun choose(i: Int) { val c = choice ?: return; if (i !in c.options.indices) return; choice = null; c.pick(i); showHands(); host.changed() }
    /** Double or Nothing that was not thrown yet goes back to the hand. */
    fun dropChoice() {
        // The three cards stay: they lie there again at the next own turn.
        if (choice?.card == CardType.PICK_A_CARD) { choice = null; return }
        val c = choice?.takeIf { it.card == CardType.DOUBLE_OR_NOTHING || it.card == CardType.UPGRADE } ?: return; choice = null; notUsed(c.side, c.card, Msg(if (c.card == CardType.UPGRADE) "upgrade_kept" else "card_kept"))
    }

    // Upgrade
    /** The cards in the hand of [side] that can still get stronger; [but]: without the one at that place. */
    fun upgradable(side: PieceColor, but: Int = -1): List<CardType> = hands.getValue(side).let { h -> h.cards.filterIndexed { i, c -> i != but && rules.upgrades(c) && h.version(c) < Hand.TOP } }
    private fun askUpgrade(side: PieceColor) {
        val l = upgradable(side); if (side != sideToMove || l.isEmpty()) { notUsed(side, CardType.UPGRADE, Msg("card_kept")); return }
        choice = Choice(side, CardType.UPGRADE, l) { i -> val h = hands.getValue(side); val c = l[i]; h.make(c, h.version(c) + 1)
            plays.lastOrNull { it.side == side && it.card == CardType.UPGRADE }?.let { it.got = listOf(c); it.whole = true }
            emit("card_upgraded", side, "card" to c.id, "version" to h.version(c)) }
        emit("choice_open", side, "card" to CardType.UPGRADE.id); showHands(); host.changed()
    }

    // Loose Pieces
    /** What can be taken at a profit: the pieces of [side] and those of the other. */
    private fun loose(side: PieceColor) = looseSeen?.takeIf { it.side == side && it.fen == game.position.fen }?.let { it.of.yours to it.of.his } ?: (Tactics.dangers(game.position, side) to Tactics.dangers(game.position, side.opposite))
    /** What Stockfish saw ([Loose]). Without it, and before a card asked: the exchanges alone. */
    private class LooseSeen(val fen: String, val side: PieceColor, val of: Loose.Seen)
    private var looseSeen: LooseSeen? = null
    private fun looseFound(pos: ChessPosition, side: PieceColor, s: Loose.Seen?) { looseSeen = s?.let { LooseSeen(pos.fen, side, it) }; looseKey = "" }
    private fun looseSearch(side: PieceColor) {
        val e = epoch; val pos = game.position; status = Msg("moment"); host.changed()
        host.background {
            val s = runCatching { host.loose(pos, side) }.getOrNull()
            host.post(0) { if (moved(pos, side, CardType.LOOSE_PIECES, e)) return@post
                status = Msg("none"); looseFound(pos, side, s); loosePaid(side); showLoose(side)
                showHands(); host.changed() }
        }
    }
    /** Nothing to show when it is played: what it cost comes back (owner, 12-31). */
    private fun loosePaid(side: PieceColor) {
        val (a, b) = loose(side); if (a.isNotEmpty() || b.isNotEmpty()) return
        val p = plays.lastOrNull { it.side == side && it.card == CardType.LOOSE_PIECES && it.ply == pliesPlayed }?.takeIf { !it.free && it.gems == 0 } ?: return
        p.gems = hands.getValue(side).gainMana(rules.cost(p.card, p.v)); looseKey = ""
        // Upgraded: paid back it is over, it does not go on for nothing.
        if (p.gems > 0) { runs.getValue(side) -= p.card; emit("loot", side, "gems" to p.gems, "card" to false) }
    }
    private fun looseSave(): org.json.JSONObject? = looseSeen?.takeIf { it.fen == game.position.fen }?.let { l ->
        fun list(d: List<Danger>) = org.json.JSONArray(d.map { org.json.JSONObject().put("sq", it.square).put("p", it.piece.toString()).put("trade", it.trade) })
        org.json.JSONObject().put("fen", l.fen).put("side", l.side.name).put("yours", list(l.of.yours)).put("his", list(l.of.his)) }
    private fun looseLoad(o: org.json.JSONObject) {
        fun list(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Danger(it.getString("sq"), it.getString("p")[0], emptyList(), "", it.optBoolean("trade")) } }
        looseSeen = LooseSeen(o.getString("fen"), PieceColor.valueOf(o.getString("side")), Loose.Seen(list("yours"), list("his"))); looseKey = ""
    }
    private var looseKey = ""; private var looseLine = Msg("loose_none")
    private fun looseWords(side: PieceColor): Msg {
        val key = game.position.fen + side; if (key == looseKey) return looseLine
        val (yours, his) = loose(side); val boss = setup.boss(side == PieceColor.BLACK)
        fun line(key: String, l: List<Danger>) = Msg(key, l.take(LOOSE_NAMED).let { n -> Pieces(n.map { it.piece.lowercaseChar() to it.square }, bare = true, more = l.size - n.size) })
        val theirs = "loose_" + if (boss != null) (if (boss.pair) "their" else "his") else if (side == PieceColor.WHITE) "black" else "white"
        val (trade, free) = yours.partition { it.trade }
        val words = listOfNotNull(free.takeIf { it.isNotEmpty() }?.let { line("loose_yours", it) }, trade.takeIf { it.isNotEmpty() }?.let { line("loose_trade", it) }, his.takeIf { it.isNotEmpty() }?.let { line(theirs, it) })
        looseKey = key; looseLine = when (words.size) { 0 -> Msg(if (plays.any { it.side == side && it.card == CardType.LOOSE_PIECES && it.ply == pliesPlayed && it.gems > 0 }) "loose_none_back" else "loose_none"); 1 -> words[0]; 2 -> Msg("loose_both", words[0], words[1]); else -> Msg("loose_all", words[0], words[1], words[2]) }; return looseLine
    }
    /** The words of Loose Pieces while its lights are on ([task]). */
    private fun looseNow(side: PieceColor) = hintNow?.takeIf { it.card == CardType.LOOSE_PIECES && it.side == side && it in hintsNow() }?.let { looseWords(side) }
    private fun showLoose(side: PieceColor, on: Boolean = false) {
        val (yours, his) = loose(side); emit("hint_shown", side, "card" to CardType.LOOSE_PIECES.id, "yours" to yours.size, "his" to his.size)
        hint(side, CardType.LOOSE_PIECES, on) { marks = light(yours.filter { !it.trade }.map { it.square }, Status.LOOSE_YOURS.color) + light(yours.filter { it.trade }.map { it.square }, Status.LOOSE_TRADE.color) + light(his.map { it.square }, Status.LOOSE_HIS.color) }
    }

    // True Colors
    /** The shade of every move of [side] at [ply]. */
    private class Colored(val side: PieceColor, val ply: Int, val of: Map<String, Int>)
    private var colors: Colored? = null
    private fun colored() = colors?.takeIf { it.side == sideToMove && it.ply == pliesPlayed && hintsNow().any { h -> h.card == CardType.TRUE_COLORS } }
    private fun trueColors(side: PieceColor, pos: ChessPosition, e: Int) {
        status = Msg("moment"); host.changed()
        host.background {
            val w = shadesOf(pos)
            host.post(0) { if (moved(pos, side, CardType.TRUE_COLORS, e)) return@post
                status = Msg("none"); showColors(side, w)
                showHands(); host.changed() }
        }
    }
    /** The shade of every move in [pos] (worker thread). Without Stockfish: the network's idea of the board after each move. */
    private fun shadesOf(pos: ChessPosition) = Shades.of(runCatching { host.worth(pos) }.getOrNull()?.takeIf { it.size == pos.legalMoves.size } ?: pos.legalMoves.associate { m -> val p = pos.play(m)
        m.uci to if (p.isCheckmate) 1f else if (p.legalMoves.isEmpty()) .5f else 1 - analyzeSafe(p, rules.evalElo).expected })
    private fun showColors(side: PieceColor, w: Map<String, Int>, on: Boolean = false) { colors = Colored(side, pliesPlayed, w); hint(side, CardType.TRUE_COLORS, on) { marks = emptyList() }; emit("hint_shown", side, "card" to CardType.TRUE_COLORS.id) }
    /** The squares of the piece in the hand in their colours; empty without the card. Of several moves to one square (a promotion) the best. */
    fun shades(): Map<String, Int> { val c = colored() ?: return emptyMap(); val l = game.liftedPiece ?: return emptyMap()
        return l.targetSquares.mapNotNull { sq -> game.options.filter { it.from == l.sourceSquare && (it.to == sq || it.rook == sq) }.mapNotNull { c.of[it.uci] }.minOrNull()?.let { sq to Shades.STATUS[it].color } }.toMap() }

    // Pick a Card
    /** The cards that may lie there for [side] with [gems] left: not in the hand, and good for something now. */
    private fun pickable(side: PieceColor, gems: Int): List<CardType> {
        val h = hands.getValue(side); val not = h.held + never(side) + CardType.PICK_A_CARD; val say = startsWith(side)
        return rules.deck(setup.battle, setup.hourglass, setup.twoHumans).filter { c -> c !in not && useful(c, side, say) && when (c) {
            CardType.DOUBLE_OR_NOTHING -> gems in 1 until h.manaMax && !nothingNew(side, c)
            CardType.TREASURE_CHEST -> gems - h.price(c) + 1 + rules.power(c, h.version(c)) <= h.manaMax && side !in chests
            CardType.LOOSE_PIECES -> loose(side).let { (a, b) -> a.isNotEmpty() || b.isNotEmpty() } && !nothingNew(side, c)
            else -> whyNot(side, c) == null } }
    }
    private fun layPick(side: PieceColor) {
        // Taken back and played again: the same three, as far as they can still come.
        val h = hands.getValue(side); val can = pickable(side, h.mana); val key = luckKey(side, CardType.PICK_A_CARD); val was = offers[key].orEmpty().filter { it in can }
        val three = was + deck.offer(can - was.toSet(), h.gone, PICKS - was.size)
        if (three.size < PICKS) { notUsed(side, CardType.PICK_A_CARD, Msg("no_use_pick_a_card")); return }
        offers[key] = three; picks[side] = Pick(three, rules.power(CardType.PICK_A_CARD, laid(side, CardType.PICK_A_CARD))); openPick(side); showHands(); host.changed()
    }
    /** The three lie on the table until she chooses. */
    private fun openPick(side: PieceColor) {
        val p = picks[side] ?: return; if (isBot(side) || side != sideToMove || choice != null || ended != null) return
        choice = Choice(side, CardType.PICK_A_CARD, p.cards) { i -> picked(side, p, p.cards[i]) }
        emit("choice_open", side, "card" to CardType.PICK_A_CARD.id)
    }
    private fun picked(side: PieceColor, p: Pick, card: CardType) {
        val h = hands.getValue(side); val others = p.cards - card; h.take(card)
        plays.lastOrNull { it.side == side && it.card == CardType.PICK_A_CARD }?.let { it.got += card }
        emit("card_picked", side, "card" to card.id)
        // Upgraded: one more, as long as it has a place in the hand or beside it.
        if (p.left > 1 && others.isNotEmpty() && h.room) { picks[side] = Pick(others, p.left - 1); if (!h.full) h.hold = h.cards.size; showHands(); openPick(side) }
        else { picks -= side; if (others.isEmpty()) rest -= side else rest[side] = others to rules.pickRest; showHands() }
    }

    // Bigger Pouch
    /** [own]: her moves when she played it. */
    private fun growPouch(side: PieceColor, own: Int) {
        val h = hands.getValue(side); val n = rules.power(CardType.BIGGER_POUCH, laid(side, CardType.BIGGER_POUCH)).coerceAtMost(rules.gemsMost - h.manaMax); h.extra += n; pouched.getOrPut(side) { own }
        plays.lastOrNull { it.side == side && it.card == CardType.BIGGER_POUCH }?.let { it.whole = true; it.places = n }
        emit("pouch_grown", side, "max" to h.manaMax); showHands()
    }

    // Double or Nothing
    private val stakes = mutableMapOf<PieceColor, Int>()
    private fun stakeOf(side: PieceColor) = stakes[side] ?: hands.getValue(side).mana.coerceIn(0, 2)
    private fun stake(side: PieceColor) {
        val h = hands.getValue(side)
        if (side != sideToMove || h.mana <= 0) { notUsed(side, CardType.DOUBLE_OR_NOTHING, Msg("card_kept")); return }
        fun bet(n: Int) { stakes[side] = n; h.spend(n); emit("stake_set", side, "staked" to n); throwDice(side, CardType.DOUBLE_OR_NOTHING) { r -> payStake(side, n, r.tier) } }
        // One gem: nothing to ask (V062).
        if (h.mana == 1) { bet(1); return }
        choice = Choice(side, CardType.DOUBLE_OR_NOTHING, listOf(1, 2).filter { it <= h.mana }) { i -> bet(i + 1) }
        say(side, Msg("choose_stake"), -1); emit("choice_open", side, "card" to CardType.DOUBLE_OR_NOTHING.id)
    }
    private fun payStake(side: PieceColor, n: Int, t: RollTier) {
        stakes -= side
        val won = hands.getValue(side).gainMana(n * when (t) { RollTier.LOW -> 0; RollTier.HIGH -> 2; RollTier.TOP -> 3 })
        plays.lastOrNull { it.side == side && it.card == CardType.DOUBLE_OR_NOTHING }?.gems = won - n
        emit("stake_paid", side, "staked" to n, "won" to won)
        val who = if (isBot(side)) "bot_double_" else "res_double_"
        say(if (isBot(side)) side.opposite else side, if (t == RollTier.LOW) Msg(who + "lost", n) else Msg(who + "won", won - n), 5000)
    }

    // Fire Dragon
    /** Own moves at which a burnt card is replaced, and at which it burnt. */
    private val regrow = mutableMapOf<PieceColor, Int>()
    private val burntAt = mutableMapOf<PieceColor, Int>()
    private fun dragonWhy(side: PieceColor): Msg? {
        val foe = side.opposite; val h = hands.getValue(foe)
        return if (!h.enabled || h.cards.isEmpty()) Msg("no_use_fire_dragon") else if (burntAt[foe]?.let { ownMoves(foe) < it + rules.dragonRest } == true) Msg("no_use_fire_dragon_rest") else null
    }

    /** Cards of the other side burn ([Rules.dragonCards]), one after the other. */
    private fun dragon(side: PieceColor) {
        val foe = side.opposite; val from = hands.getValue(foe).cards.shuffled(rnd).take(rules.dragonCards)
        if (from.isEmpty()) { tell(side, "none"); return }
        circling = side
        fun next(i: Int) { from.getOrNull(i)?.let { c -> seek(side, foe, c) { next(i + 1) } } }
        next(0)
    }

    /** The dragon goes along the cards of [victim] before one burns: nothing else is played meanwhile. */
    private var seeking = false
    /** Whose dragon has not burnt anything yet. */
    private var circling: PieceColor? = null
    private fun seek(by: PieceColor, victim: PieceColor, card: CardType, then: () -> Unit) {
        val h = hands.getValue(victim); val was = h.cards.toList(); seeking = true
        host.fx().dragonPick(by, victim, was, was.indexOf(card)) { seeking = false; circling = null; if (ended == null) { burn(by, victim, card); then(); host.changed() } }
    }

    private fun tell(side: PieceColor, what: String, vararg a: Any) {
        if (!isBot(side)) say(side, Msg("res_dragon_$what", *a), 5000) else if (!isBot(side.opposite)) say(side.opposite, Msg("bot_dragon_$what", *a), 5000)
    }

    /** [victim] loses [card]. */
    private fun burn(by: PieceColor, victim: PieceColor, card: CardType) {
        val h = hands.getValue(victim)
        host.fx().burnCard(victim, card)
        if (!h.lose(card)) return
        burntAt[victim] = ownMoves(victim)
        plays.lastOrNull { it.side == by && it.card == CardType.FIRE_DRAGON }?.let { it.victim = victim; it.lost = card }
        emit("dragon_burn", victim, "card" to card.id, "by" to by.name.lowercase())
        tell(by, "burn", "card_" + card.id)
        showHands()
    }

    // ------------------------------------------------------------------ eval

    /** [before]: the position the move was played in; then the worker also checks whether the move was a real blunder. */
    private fun analyzeEval(ply: Int, pos: ChessPosition, before: ChessPosition? = null) {
        val myEpoch = epoch
        host.background {
            val a = evaluate(pos)
            val move = before?.legalMoves?.firstOrNull { it.fenAfter == pos.fen }
            val real = move != null && runCatching { warns(before, move, pos) }.getOrDefault(false)
            val praise = if (move != null && !real) runCatching { praiseOf(before, move, pos) }.getOrNull() else null
            host.post(0) {
                if (epoch != myEpoch || ply >= evals.size) return@post
                evals[ply] = a
                onEval(ply, real, praise)
            }
        }
    }

    /** Expected score of [c] after [ply] (index into [evals]). */
    private fun expectedFor(ply: Int, c: PieceColor): Float? {
        val a = evals.getOrNull(ply) ?: return null
        val stm = if (ply % 2 == 0) startSide else startSide.opposite
        return if (stm == c) a.expected else 1 - a.expected
    }

    private val startSide get() = game.startPosition.sideToMove

    /** The move just made is still what everybody looks at: no answer yet, nothing else asks for attention, just now. */
    private fun fresh(ply: Int) = isFresh(ply, game.moves.size, host.now() - lastMoveAt, rules.evalFreshMs.toLong(),
        ended != null || question != null || guardSquare != null || pendingTurn || rolling != null || game.setupDifferences.isNotEmpty() || host.prompting())

    private var praisePly = -1000
    /** A trade that wins something, or a piece given for something better: worth a word now and then. */
    private fun praiseOf(before: ChessPosition, m: ChessMove, after: ChessPosition): String? {
        if (after.isCheckmate) return null
        val retake = m.captured != null && Threats.attackers(after.board, BoardFen.index(m.to), after.sideToMove).isNotEmpty()
        val won = Tactics.outcome(before, m)
        return when {
            retake && won >= 1 && worthIt(before, after) -> Ev.GOOD_TRADE
            won <= -2 && Tactics.blunderLoss(before, m, 2) in 2..99 && worthIt(before, after) -> Ev.GOOD_SACRIFICE
            else -> null
        }
    }

    private var judged: Pair<Int, Boolean>? = null
    /** The last move is final and looked at, and it was not a mistake: only now anybody may be proud of it. */
    private fun settle() {
        val (ply, bad) = judged ?: return
        if (ply != game.moves.size && ply != game.moves.size - 1 || pendingTurn || guardSquare != null || trying || question != null || ended != null) return
        judged = null
        game.moves.getOrNull(ply - 1)?.let { emit(if (bad) "mistake_settled" else "move_settled", it.color, "ply" to ply) }
    }

    private var bannerPly = -1000
    private var banners = 0

    private fun onEval(ply: Int, real: Boolean = false, praise: String? = null) {
        val w = expectedFor(ply, PieceColor.WHITE) ?: return
        if (ply == evals.size - 1) evalWhite = w
        // Battle: the engine thinks that every capture works, so it judges nobody. It only answers a draw offer.
        if (setup.battle) { if (ply > 0) emit("move_judged", if ((ply - 1) % 2 == 0) startSide else startSide.opposite); host.changed(); return }
        if (ply == 0) { host.changed(); return }
        favour(ply, w)
        val mover = if ((ply - 1) % 2 == 0) startSide else startSide.opposite
        val before = expectedFor(ply - 1, mover)
        val now = expectedFor(ply, mover)!!
        // One reaction per move, about the move that was just made, or none: late ones are dropped, never queued.
        if (before != null && fresh(ply)) {
            val drop = Score.pawns(before) - Score.pawns(now)
            val best = evals.getOrNull(ply - 1)?.moves?.firstOrNull()
            val played = game.moves.getOrNull(ply - 1)
            when {
                drop >= rules.evalDropPawns && real && before >= rules.evalAliveMin -> when {
                    // Never punch down: her drop is one soft "Oei" (BUILD-SPEC 2).
                    isHelped(mover) && !isBot(mover) -> emit(Ev.EVAL_SOFT_DROP, mover, "drop" to "%.1f".format(drop))
                    banners < rules.evalBannerMax && ply - bannerPly >= rules.evalBannerGap -> { banners++; bannerPly = ply; emit(Ev.EVAL_BIG_DROP, mover, "drop" to "%.1f".format(drop)) }
                    else -> emit(Ev.BLUNDER, mover, "drop" to "%.1f".format(drop))
                }
                now >= 0.5f && (0 until ply).any { expectedFor(it, mover)?.let { e -> e < 0.2f } == true } && once("comeback_$mover") -> emit(Ev.COMEBACK, mover)
                praise != null && ply - praisePly >= rules.praiseGap -> { praisePly = ply; emit(praise, mover) }
                -drop >= rules.evalRisePawns -> emit(Ev.EVAL_BIG_RISE, mover)
                best != null && played != null && best.first.uci == played.move.uci && best.second < 0.5f -> emit(Ev.GOOD_MOVE, mover, "uci" to played.move.uci)
            }
        }
        emit("move_judged", mover)
        judged = ply to (real || before != null && Score.pawns(before) - Score.pawns(now) >= rules.evalDropPawns); settle()
        host.changed()
    }

    /** DM's favour: the rubber band. Every few moves a card for the side clearly behind (never the side ahead). */
    private fun favour(ply: Int, white: Float) {
        val every = rules.favourEveryMoves * 2
        if (every <= 0 || ply % every != 0 || ply != evals.size - 1) return
        val pawns = Score.pawns(white)
        val behind = when { pawns <= -rules.favourPawns -> PieceColor.WHITE; pawns >= rules.favourPawns -> PieceColor.BLACK; else -> return }
        val h = hands.getValue(behind)
        if (!h.enabled || !player(behind).help.favour || favours.getValue(behind) >= rules.favourMax) return
        favours[behind] = favours.getValue(behind) + 1
        emit("dm_favour", behind, "pawns" to "%.1f".format(abs(pawns)))
        draw(behind, "card_earned_favour")
    }

    /** What [by] has taken, from the moves (so right after a move taken back), and its lead. */
    fun taken(by: PieceColor): Taken = Taken.of(by, takenBefore.getValue(by), game.moves, game.position.board).let { t -> t.copy(pieces = back.getValue(by).fold(t.pieces) { s, p -> s.replaceFirst(p.lowercase(), "") }) }
    private val takenBefore = mutableMapOf(PieceColor.WHITE to "", PieceColor.BLACK to "")

    /** Whether the eval bar shows now. */
    fun evalVisible(now: Long): Boolean {
        val modes = PieceColor.entries.map { player(it).help.eval }
        if (firstHidesEval && ended == null) return false
        return !setup.battle && (ended != null || EvalMode.ALWAYS in modes || now < evalShowUntil)
    }

    // ------------------------------------------------------------------ clock

    /** The Menu is open: the clock stands still. */
    var paused = false

    // ------------------------------------------------------------------ Trouble card (UX 6)

    enum class TroubleKind { KNOCKED, MISMATCH, BOT_WAIT }
    /** [pieces]: what belongs on each of [squares], when it is gone. */
    data class Trouble(val kind: TroubleKind, val squares: List<String>, val pieces: List<Char> = emptyList())
    private var oddSince = 0L
    private var expectedSince = 0L
    private var knocked = false
    private var knockedSent = false
    var trouble: Trouble? = null
        private set

    private var underwayKey = ""
    private var underwayMove: ChessMove? = null

    /**
     * The legal move the hands are in the middle of, or null: every square is as before it, as after it, or empty while
     * it changes. So a taken piece in the hand, a capture in either order, en passant with the pawn still there and half
     * a castling are all moves under way, not a fallen piece. Of several, the one with the least left to do.
     */
    private fun underway(): ChessMove? {
        val placement = game.boardRead ?: return null
        if (game.phase != OtbPhase.PLAYING || game.setupDifferences.isNotEmpty()) return null
        val key = placement + " " + game.position.fen
        if (key == underwayKey) return underwayMove
        underwayKey = key
        val have = BoardFen.expand(placement)
        val was = game.position.board
        underwayMove = if (have == null || have.contentEquals(was)) null else game.options.mapNotNull { m ->
            val will = BoardFen.expand(m.placementAfter)!!
            if ((0 until 64).all { have[it] == was[it] || was[it] != will[it] && (have[it] == will[it] || have[it] == ' ') }) m to (0 until 64).count { have[it] != will[it] } else null
        }.minByOrNull { it.second }?.first
        return underwayMove
    }

    /** LEDs for a capture under way without a piece of one's own in the hand: who can take there, or what still has to go. */
    private fun captureLights(set: (String, Int) -> Unit) {
        val m = underway()?.takeIf { it.captured != null && game.liftedPiece == null } ?: return
        val have = BoardFen.expand(game.boardRead!!)!!
        val sq = m.captureSquare ?: m.to
        if (have[BoardFen.index(sq)] == ' ') game.options.filter { (it.captureSquare ?: it.to) == sq && it.captured != null }.forEach { set(it.from, Status.LEGAL.color) }
        else set(sq, Status.TAKE.color)
    }

    /**
     * The three states most likely at the table: a piece knocked over (squares emptied with no legal lift, shown after
     * 1.5 s so a clumsy capture is not called a fall), Maia's move not executed (15 s: he knocks once; 45 s: LEDs at half),
     * and a position mismatch (board and game differ 3 s). The clock stands still in all of them.
     */
    private fun updateTrouble(now: Long) {
        trouble = null
        // The board already says what is wrong and where the piece belongs.
        if (blocked != null) { oddSince = 0; return }
        if (ended != null || game.phase != OtbPhase.PLAYING) { oddSince = 0; return }
        // The lights already say what goes where.
        if (fight != null || game.choosing || backFrom != null || game.landing != null && !isBot(sideToMove)) { oddSince = 0; return }
        val stable = game.boardRead
        val busyHands = underway() != null || underWay(now) || game.midway(now)
        val want = BoardFen.expand(game.position.placement)
        val have = stable?.let { BoardFen.expand(it) }
        val diff = if (want != null && have != null) (0 until 64).filter { want[it] != have[it] } else emptyList()
        val lifted = game.liftedPiece != null
        val restoring = game.setupDifferences.isNotEmpty() || takebacksAllowed > 0 || question?.answered != null
        if (diff.isEmpty() || lifted || busyHands) { oddSince = 0; knockedSent = false } else if (oddSince == 0L) oddSince = now
        val odd = if (oddSince > 0) now - oddSince else 0
        // A move was made, or the opponent's is waited for, and another piece is gone: which one, and where it belongs (owner, 12-29: his bishop, pushed off H2).
        if (have != null && want != null && !lifted && !busyHands && !restoring && game.illegal != null && odd >= 1500) gone(have, want)?.let { g ->
            trouble = Trouble(TroubleKind.KNOCKED, g.map { BoardFen.square(it.first) }, g.map { it.second })
            if (!knockedSent) { knockedSent = true; emit(Ev.PIECE_KNOCKED, null, "square" to BoardFen.square(g.first().first)) }
            return
        }
        if (diff.isNotEmpty() && !lifted && !busyHands && have != null && want != null) {
            val emptied = diff.filter { have[it] == ' ' && want[it] != ' ' }
            val extra = diff.filter { have[it] != ' ' && want[it] != have[it] }
            // One piece of the player to move is in the hand (it may have no move at all), not fallen over.
            val inHand = emptied.size == 1 && extra.isEmpty() && pieceColor(want[emptied[0]]) == sideToMove && !isBot(sideToMove) && expected == null
            if (odd >= (if (inHand) 15_000 else 1500) && emptied.isNotEmpty() && (extra.isEmpty() || emptied.size >= 2) && game.illegal == null && !restoring) {
                trouble = Trouble(TroubleKind.KNOCKED, emptied.map { BoardFen.square(it) }, emptied.map { want[it] })
                if (!knockedSent) { knockedSent = true; emit(Ev.PIECE_KNOCKED, null, "square" to BoardFen.square(emptied.first())) }
                return
            }
            if (odd >= 3000 && !restoring && expected == null && !inHand) { trouble = Trouble(TroubleKind.MISMATCH, diff.map { BoardFen.square(it) }); return }
        }
        val e = expected
        if (e != null && isBot(e.first) && !expectedForced && expectedSince > 0 && now - expectedSince > 15_000) {
            if (!knocked) { knocked = true; emit("bot_knock", e.first) }
            trouble = Trouble(TroubleKind.BOT_WAIT, listOf(e.second.from, e.second.to))
        }
    }

    /** The pieces that are gone from the nearest of: the position, the move that is waited for, or any move that may be played now. Null: something else is wrong, a piece stands where it should not. */
    private fun gone(have: CharArray, now: CharArray): List<Pair<Int, Char>>? {
        val e = expected?.second; val moves = if (e != null) listOf(e) else if (isBot(sideToMove)) emptyList() else game.options.filter { it.card == null }
        fun off(want: CharArray) = (0 until 64).filter { want[it] != have[it] }
        // As it was comes first: with a piece in the hand its new square is not where something is missing.
        val best = (listOf(now) + moves.mapNotNull { BoardFen.expand(it.placementAfter) }).map { it to off(it) }.minByOrNull { it.second.size } ?: return null
        // The piece that moves may be in the hand as well: that one is no loss.
        val hand = if (best.second.size > 1) e?.from?.let(BoardFen::index) else null
        return best.second.filter { it != hand || best.first !== now }.takeIf { l -> l.isNotEmpty() && l.size <= 4 && l.all { have[it] == ' ' } }?.map { it to best.first[it] }
    }

    /** The app was away or asleep for [gap] ms: that time counts for nothing. */
    fun skipTime(now: Long, gap: Long) { if (clockAt >= 0) clockAt = now; turnStart += gap; if (expectedSince > 0) expectedSince += gap }

    private fun runClock(now: Long) {
        // Battle: thinking time only. Not during a throw, nor while the pieces go to their places.
        if (fight != null || game.landing != null || backFrom != null || now < restUntil) { clockAt = now; return }
        if (paused || (trouble != null && trouble?.kind != TroubleKind.BOT_WAIT)) { clockAt = now; return }
        if (!setup.clock || game.phase != OtbPhase.PLAYING || clockAt < 0) { clockAt = now; return }
        val side = sideToMove
        val left = clockMs.getValue(side) - (now - clockAt)
        val old = clockMs.getValue(side)
        clockMs[side] = left
        clockAt = now
        if (old >= 30_000 && left < 30_000) emit(Ev.LOW_TIME_30, side)
        if (old >= 10_000 && left < 10_000) emit(Ev.LOW_TIME_10, side)
        if (left <= 0) finish(null, side.opposite to Ev.TIMEOUT)
    }

    fun resign(side: PieceColor) = finish(null, side.opposite to Ev.RESIGN)
    fun agreeDraw() = finish(null, null to Ev.DRAW_AGREED)

    // ------------------------------------------------------------------ end

    private fun finish(result: GameResult?, other: Pair<PieceColor?, String>?) {
        if (ended != null) return
        ending = null; expected = null; guardSquare = null; choice = null; ball = null; doors = null; doorAnswer = null; marks = emptyList(); note = null; detail = null; blocked = null; rolling = null; throwing = false
        if (fight != null) { fight = null; host.fx().cancelDice() }
        backFrom = null; changeLine = null; changeMove = null; chance = null; inPlay = null; game.choosing = false
        host.fx().hurryDice()
        val winner = result?.winner ?: other?.first
        for ((c, mi) in missions) { mi.onEvent(MEvent("game_end"), maxOf(1, missionMove(c))); mi.gameEnd(winner == c)?.let { missionEvent(mi, it) } }
        val reasonId = when (result?.reason) {
            GameEndReason.CHECKMATE -> Ev.CHECKMATE
            GameEndReason.STALEMATE -> Ev.STALEMATE
            GameEndReason.INSUFFICIENT_MATERIAL -> Ev.DRAW_MATERIAL
            GameEndReason.THREEFOLD_REPETITION -> Ev.DRAW_REPETITION
            GameEndReason.FIFTY_MOVE_RULE -> Ev.DRAW_50
            null -> other!!.second
        }
        if (reasonId == Ev.CHECKMATE) mateKind()?.let { emit(it, winner) }
        if (reasonId == Ev.CHECKMATE) {
            // For the room: a win when a human (or, with two Maias, anyone) mated.
            val humanWon = winner != null && (!isBot(winner) || PieceColor.entries.all { isBot(it) })
            emit(if (humanWon) "checkmate_win" else "checkmate_lose", winner)
        }
        emit(reasonId, winner)
        val res = when (winner) { PieceColor.WHITE -> "1-0"; PieceColor.BLACK -> "0-1"; null -> "1/2-1/2" }
        emit(Ev.GAME_END, winner, "result" to res, "reason" to reasonId, "moves" to game.moves.size)
        val review = review(res, reasonId, winner)
        ended = review; endedAt = host.now()
        status = Msg("end_" + reasonId)
        emit(Ev.GAME_REVIEW, null, "winner" to winner)
        // The board shows only the result; a lesson lights up when somebody asks for it ([showLesson]).
        val pgn = GameNotation.buildPgn(
            game.moves.map { it.pgn }, host.appName, "Home", name(PieceColor.WHITE), name(PieceColor.BLACK), res,
            // A game that was continued has only the moves since then: from that position.
            startFen = game.moves.firstOrNull()?.fenBefore ?: game.position.fen,
            extraHeaders = (opening?.let { mapOf("ECO" to it.eco, "Opening" to it.name) } ?: emptyMap()) + mapOf("Termination" to reasonId),
        )
        host.saveGame(pgn, log.toString())
        host.gameOver(review)
        showHands()
        host.changed()
    }

    fun name(c: PieceColor) = player(c).let { if (it.kind == PlayerKind.MAIA) host.opponent(it.elo) else if (it.name.isNotEmpty()) it.name else if (c == PieceColor.WHITE) "White" else "Black" }

    private fun mateKind(): String? {
        val last = game.lastMove ?: return null
        val pos = game.position
        val k = pos.kingSquare(pos.sideToMove) ?: return null
        val ki = BoardFen.index(k)
        val kind = PieceKind.of(last.move.piece)
        val b = pos.board
        val f = ki % 8; val r = ki / 8
        val around = (-1..1).flatMap { dr -> (-1..1).map { df -> f + df to r + dr } }.filter { (x, y) -> (x != f || y != r) && x in 0..7 && y in 0..7 }
        val boxed = around.all { (x, y) -> b[y * 8 + x] != ' ' && pieceColor(b[y * 8 + x]) == pos.sideToMove }
        return when {
            kind == PieceKind.KNIGHT && boxed -> Ev.SMOTHERED_MATE
            kind == PieceKind.KNIGHT -> Ev.MATE_WITH_KNIGHT
            kind == PieceKind.PAWN -> Ev.MATE_WITH_PAWN
            (kind == PieceKind.ROOK || kind == PieceKind.QUEEN) && (r == 0 || r == 7) && last.move.to[1] == k[1] -> Ev.BACK_RANK_MATE
            else -> null
        }
    }

    private var endedAt = 0L
    /** The big mistakes come later, from [Replay], which knows the rule for them: Look back and the end screen say the same. */
    private fun review(res: String, reason: String, winner: PieceColor?) =
        Review(res, reason, winner, emptyList(), found.mapValues { it.value.toList() }, helped.mapValues { it.value.toList() }, PieceColor.entries.filter(::foxAsleep))
    /** The game has been looked at: [l] is what there is to remember. */
    fun judged(l: List<Mistake>) { ended = ended?.copy(mistakes = l, judged = true) }
    /** What White may expect in the positions already looked at, by FEN: [Replay] need not ask again. */
    fun scores(): Map<String, Float> = synchronized(evalCache) { evalCache.toMap() }.mapValues { (f, a) -> if (f.split(' ')[1] == "w") a.expected else 1 - a.expected }

    /** The lesson on the board after the end, or null: only what the button asked for. */
    var lesson: Mistake? = null
        private set

    /** Lights [m]'s better move (blink = pick up, steady = put down) in place of the result; null shows the result again. */
    fun showLesson(m: Mistake?) {
        if (ended == null) return
        lesson = m
        marks = m?.let { listOf(Mark(it.better.from, it.better.to, Colors.HINT_TO)) } ?: emptyList()
        emit("lesson", m?.color, "on" to (m != null))
        host.changed()
    }

    // ------------------------------------------------------------------ LEDs

    /** The patterns, with what stands on the board: only a piece can blink. */
    private fun lit(c: IntArray, now: Long) = Status.animate(c, now, game.boardRead?.let { BoardFen.expand(it) } ?: game.position.board)

    /** chesscore's frame (setup, lifts, check, illegal) with our layers: Maia's move, threats, hints, guard. */
    fun frame(now: Long): LedFrame {
        val f = frame0(now)
        // Castled: king and rook light up together.
        gold?.let { (at, since) -> if (now - since >= LedTiming.CASTLE_MS) gold = null
            else if (ended == null && question == null && wayShown == null && game.setupDifferences.isEmpty()) return LedFrame(f.colors.copyOf().also { c -> for (i in at) c[i] = Meaning.GOOD.led }) }
        val t = trouble ?: return f
        val c = f.colors.copyOf()
        when (t.kind) {
            TroubleKind.KNOCKED, TroubleKind.MISMATCH -> {
                // Blue where a piece belongs; what stands wrong is red and blinks.
                val want = BoardFen.expand(game.position.placement) ?: return f; val have = game.boardRead?.let { BoardFen.expand(it) } ?: return f
                java.util.Arrays.fill(c, 0)
                for (sq in t.squares) { val i = BoardFen.index(sq); c[i] = if (have[i] == ' ') Status.SETUP_MISSING.color else Status.ILLEGAL.color }
                return LedFrame(lit(c, now))
            }
            TroubleKind.BOT_WAIT -> if (now - expectedSince > 45_000) for (i in c.indices) {
                // After 45 s the LEDs dim to half (battery), never time out.
                // The soft squares of the way stay: any lower and they cannot be seen.
                val v = c[i]; if (maxOf(v shr 16 and 255, v shr 8 and 255, v and 255) > 0x80) c[i] = ((v shr 17 and 0x7F) shl 16) or ((v shr 9 and 0x7F) shl 8) or (v shr 1 and 0x7F)
            }
        }
        return LedFrame(c)
    }

    private fun frame0(now: Long): LedFrame {
        wayShown = handsWay(now)
        wayShown?.let { w ->
            trail = null
            val c = IntArray(64); val have = BoardFen.expand(game.boardRead!!)!!
            if (setup.battle) for ((sq, k) in marksNow()) c[BoardFen.index(sq)] = Status.of(k).color
            // Move and answer in one go: only what still has to leave its old square.
            if (w.inside(have)) w.lights(now, have, c) else w.leftovers(have, c)
            // Check goes first; a king that has to move himself blinks in the colour of the way.
            if (game.position.inCheck) game.position.kingSquare(game.position.sideToMove)?.let { if (it != w.move.from) c[BoardFen.index(it)] = Status.CHECK.color }
            pointed?.let { (sq, until) -> if (now < until) c[BoardFen.index(sq)] = Status.LIFTED.color else pointed = null }
            return LedFrame(lit(c, now))
        }
        if (question != null || ended != null || game.liftedPiece != null || game.illegal != null || game.setupDifferences.isNotEmpty()) { trail = null; alarm = null }
        val q = question
        if (q != null && ended == null && game.phase == OtbPhase.PLAYING) {
            // Question state: the screen asks; the board shows only the answer's own marks, no targets or threats.
            if (game.setupDifferences.isNotEmpty()) return LedFrame(lit(game.frame(now).colors, now))
            val c = IntArray(64)
            for (m in marks) { m.from?.let { c[BoardFen.index(it)] = m.color }; c[BoardFen.index(m.to)] = m.color }
            return LedFrame(lit(c, now))
        }
        if (happyAt >= 0 && now - happyAt < SetupGuide.HAPPY_MS && game.liftedPiece == null && expected == null) return LedFrame(SetupGuide.happy(now - happyAt))
        guide?.let { g -> if (ended != null || game.phase == OtbPhase.SETUP) return LedFrame(g.lights()) }
        ended?.let { r ->
            // The end: the winner's king green, the other red, a draw both the same; or the one lesson somebody asked for.
            val c = IntArray(64)
            // The piece to pick up blinks, when it stands there.
            val have = game.boardRead?.let { BoardFen.expand(it) }
            if (lesson != null) for (m in marks) { m.from?.let { if (have?.get(BoardFen.index(it)) == ' ' || LedTiming.on(now)) c[BoardFen.index(it)] = m.color }; c[BoardFen.index(m.to)] = m.color }
            // The result, and then the board is dark until somebody asks for it (owner 12-28).
            else if (now - endedAt < RESULT_MS) for (k in PieceColor.entries) game.position.kingSquare(k)?.let { c[BoardFen.index(it)] = when (r.winner) { null -> Status.DRAW_KING.color; k -> Colors.BETTER; else -> Colors.HANGING } }
            return LedFrame(lit(c, now))
        }
        fight?.let { f ->
            // Both pieces of the fight: the attacker's square, and the target in the colour of the chance. Second Chance takes nothing: only the square the piece may come back to.
            val c = IntArray(64); val bot = isBot(pieceColor(f.attacker))
            c[BoardFen.index(f.move.from)] = if (bot) Status.BOT_TO.color else Status.LIFTED.color
            f.move.captureSquare?.let { c[BoardFen.index(it)] = Battle.light(f.need).color }
            return LedFrame(lit(c, now))
        }
        if ((backFrom != null || tryBack) && game.setupDifferences.isNotEmpty() || game.landing != null && game.phase == OtbPhase.PLAYING)
            return LedFrame(lit(IntArray(64).also { fightLights(it, now) }, now))
        // Spikes or an extra life went off, or a second chance worked: red goes off the board, white or blue comes back.
        if (changeLine?.key in setOf("porcupine_hit", "porcupine_hit_at", "nine_lives_hit", "second_back") && game.phase == OtbPhase.PLAYING && game.landing == null && game.setupDifferences.isNotEmpty()) return LedFrame(lit(IntArray(64).also { fightLights(it, now) }, now))
        changeMove?.takeIf { game.phase == OtbPhase.PLAYING && game.setupDifferences.isNotEmpty() }?.let { m -> return LedFrame(lit(IntArray(64).also { changeLights(m, it, now) }, now)) }
        ending?.let { return LedFrame(IntArray(64).also(::promotionLight)) }
        val base = game.frame(now).colors.copyOf()
        if (game.choosing && inPlay != null) {
            // Armour: every piece that can have it, and the one in the hand.
            val c = IntArray(64); val p = inPlay!!
            for (sq in p.may) c[BoardFen.index(sq)] = Status.LEGAL.color
            for ((sq, k) in marksNow()) c[BoardFen.index(sq)] = Status.of(k).color
            p.lifted?.let { c[BoardFen.index(it)] = Status.of(p.card.mark!!).color }
            return LedFrame(lit(c, now))
        }
        // Bodyguard: red is the piece in danger, white who can take its place. What is in the hand leaves only its own swaps, both squares white.
        if (inPlay?.card == CardType.BODYGUARD && !isBot(sideToMove) && game.illegal == null && game.phase == OtbPhase.PLAYING) game.boardRead?.let(BoardFen::expand)?.let { have ->
            val swaps = game.options.filter { it.card == BattleCards.BODYGUARD }; val up = swaps.flatMap { listOf(it.from, it.to) }.filter { have[BoardFen.index(it)] == ' ' }.toSet()
            val left = swaps.filter { m -> up.all { it == m.from || it == m.to } }.ifEmpty { return@let }; val c = IntArray(64)
            for ((sq, k) in marksNow()) c[BoardFen.index(sq)] = Status.of(k).color
            for (m in left) c[BoardFen.index(m.from)] = Status.LEGAL.color
            for (m in left) c[BoardFen.index(m.to)] = if (m.to in up) Status.LEGAL.color else Colors.HANGING
            return LedFrame(lit(c, now))
        }
        if (setup.battle && game.illegal == null && blocked == null && game.phase == OtbPhase.PLAYING && game.setupDifferences.isEmpty()) {
            for ((sq, k) in marksNow()) if (base[BoardFen.index(sq)] == 0) base[BoardFen.index(sq)] = Status.of(k).color
            // Where the card can go: its pieces, or the squares a piece can come back to.
            if ((inPlay?.let { !isBot(it.side) } == true || biting != null) && game.liftedPiece == null) for (m in game.options) if (m.card != null) base[BoardFen.index(m.from)] = if (m.card == CardMoves.RAISE) Status.RAISE.color else Status.LEGAL.color
        }
        // Ram: where the pushed piece goes, in the colour of its side. With two to choose from: as soon as one is in the hand.
        if (inPlay?.card == CardType.RAM) game.liftedPiece?.let { l -> val have = game.boardRead?.let { BoardFen.expand(it) }; val pushes = game.options.filter { it.card == BattleCards.RAM && it.from == l.sourceSquare }
            for (m in pushes) if (pushes.size == 1 || have?.get(BoardFen.index(m.to)) == ' ') m.via?.let { base[BoardFen.index(it)] = (if (pieceColor(m.piece) == PieceColor.WHITE) Status.BACK_BLACK else Status.BACK_WHITE).color } }
        if (setup.battle && game.illegal == null) game.liftedPiece?.let { l ->
            // Spikes and an extra life keep their colour on a piece that can be taken: that is when it counts. A king feels no spikes.
            for (m in game.options) if (m.from == l.sourceSquare && m.captured != null && base[BoardFen.index(m.to)] != 0) marksNow()[m.to]?.takeIf { it == CardMark.NINE_LIVES || it == CardMark.PORCUPINE && m.piece.lowercaseChar() != 'k' }?.let { base[BoardFen.index(m.to)] = Status.of(it).color }
            // What can be taken, by the chance to hit (in check it always does).
            for (m in game.options) if (m.from == l.sourceSquare && m.captured != null && (game.position.inCheck && setup.dice || need(m) > Battle.SURE) && base[BoardFen.index(m.to)] != 0)
                base[BoardFen.index(m.to)] = (if (game.position.inCheck) Status.FIGHT_GOOD else Battle.light(need(m))).color
        }
        if (game.illegal != null && underway()?.captured != null) {
            // Not wrong, just not finished: no red.
            for (sq in game.illegal!!) base[BoardFen.index(sq)] = 0
            captureLights { sq, c -> base[BoardFen.index(sq)] = c }
            return LedFrame(lit(base, now))
        }
        if (game.phase == OtbPhase.SETUP || game.setupDifferences.isNotEmpty() || game.liftedPiece != null || game.illegal != null) {
            // Lifting Maia's piece (or a hinted one) keeps its "put here" square on top of the lift layer (code review 2).
            game.liftedPiece?.let { l -> shieldTargets(l.sourceSquare, l.targetSquares).forEach { base[BoardFen.index(it)] = Colors.HANGING } }
            // True Colors knows more than the shield.
            if (game.illegal == null) for ((sq, c) in shades()) base[BoardFen.index(sq)] = c
            game.liftedPiece?.let { l ->
                marks.firstOrNull { it.from == l.sourceSquare }?.let { m ->
                    base[BoardFen.index(m.to)] = if (m.color == Colors.BOT) Status.BOT_TO.color else m.color
                }
            }
            // Three Choices: only where this piece would go.
            if (game.illegal == null) for (i in openDoors(now)) doors!!.moves[i].let { base[BoardFen.index(if (it.from == game.liftedPiece?.sourceSquare) it.to else it.from)] = Colors.door(i) }
            if (game.illegal == null) pageNow()?.let { p -> for (i in openPage(p)) if (p.moves[i].from == game.liftedPiece?.sourceSquare) base[BoardFen.index(p.moves[i].to)] = Status.LIFTED.color }
            // Stable Boy: the piece in the hand shows its own squares, as long as it is up.
            game.liftedPiece?.takeIf { marks === napsShown }?.let { l -> naps.indexOfFirst { it.first == l.sourceSquare }.takeIf { it >= 0 }?.let { i -> for (sq in naps[i].second) base[BoardFen.index(sq)] = Colors.wake(i) } }
            blocked?.let { b ->
                // The piece on the wrong square blinks red, its own square is white: put it back here.
                base[BoardFen.index(b.from)] = Status.LIFTED.color
                for (m in blockedMarks()) if (base[BoardFen.index(m.to)] != Status.ILLEGAL.color) base[BoardFen.index(m.to)] = m.color
            }
            return LedFrame(lit(base, now))
        }
        fun set(sq: String, c: Int) { base[BoardFen.index(sq)] = c }
        // The tried piece is in the hand: where it stood and where it came from, both white, neither good nor bad.
        byHand?.takeIf { it.held && guardSquare != null }?.let { a -> base.fill(0); set(a.move.from, Status.LIFTED.color); set(a.move.to, Status.LIFTED.color); return LedFrame(lit(base, now)) }
        val side = sideToMove
        // The trail lies under everything that matters; a warning or a check ends it.
        if (guardSquare != null || game.position.inCheck || pointed != null) { trail = null; alarm = null }
        val run = trail?.takeIf { it.running(now) }?.let { it.lit(it.step(now)) } ?: emptyMap<Int, Int>().also { trail = null }
        if (ended == null && reveal >= 2 && player(side).help.threats == ThreatHelp.ALWAYS) {
            for (d in dangers) set(d.square, if (d.idea == Ev.HANGING_PIECE || d.idea == Ev.FORK) Colors.HANGING else Colors.LOWER)
        }
        alarm?.let { a ->
            // A new danger: the player's whole back row red, once, after the light of the last move. One picture on, one off.
            if (a.from < 0 && run.isEmpty()) a.from = now
            if (a.from >= 0 && now - a.from >= LedTiming.ON_MS) alarm = null
            else if (a.from >= 0) for (f in 'a'..'h') { val i = BoardFen.index("$f${if (a.side == PieceColor.WHITE) 1 else 8}"); if (base[i] == 0) base[i] = Status.DANGER_ROW.color }
        }
        val open = openDoors(now)
        if (doors != null && marks === doorMarks) { if (open.isNotEmpty()) for ((i, c) in DoorLights.lights(doors!!.moves, open, doorAge(now), all = true)) base[i] = c }
        else pageNow()?.let { p -> openPage(p).takeIf { it.isNotEmpty() }?.let { l -> for ((i, c) in DoorLights.lights(p.moves, l, now - pageAt)) base[i] = c } }
        if (doors == null || marks !== doorMarks) for (m in marksOnce()) {
            // Bot move and hints: the piece to lift blinks, where it goes is steady.
            val fromColor = when (m.color) { Colors.HINT_TO -> Colors.HINT_FROM; Colors.HANGING -> Colors.ATTACKER; else -> m.color }
            val toColor = if (m.color == Colors.BOT) Status.BOT_TO.color else m.color
            m.from?.let { set(it, fromColor) }; set(m.to, toColor)
        }
        if (marks.isEmpty() && expected == null && guardSquare == null && !game.position.inCheck) task()?.takeIf { it.card == CardType.MARCHING_ORDERS }?.let { for (sq in marchersNow(it.side)) if (base[BoardFen.index(sq)] == 0) set(sq, Status.MARCH.color) }
        touched?.let { l -> if (marks.isEmpty() && expected == null && guardSquare == null) for (sq in l) set(sq, Colors.HANGING) }
        for (m in blockedMarks()) set(m.to, m.color)
        for ((i, c) in run) if (base[i] == 0 || expected != null) base[i] = c
        // Three Choices, after the move: the way of the best one in green, until his move has to be done.
        doorAnswer?.takeIf { expected == null && guardSquare == null && ended == null && !game.position.inCheck }?.let { a -> for ((i, c) in DoorLights.best(a.moves[a.best])) base[i] = c }
        guardSquare?.let { set(guardLight ?: it, Colors.GUARD) }
        if (expected == null) captureLights { sq, c -> if (base[BoardFen.index(sq)] == 0) set(sq, c) }
        promotionLight(base)
        pointed?.let { (sq, until) -> if (now < until) set(sq, Status.LIFTED.color) else pointed = null }
        return LedFrame(lit(base, now))
    }
    /** The new piece still has to come on its square: as in the setup, a piece belongs here. */
    private fun promotionLight(c: IntArray) { promotionNow?.let { p -> c[BoardFen.index(p.to)] = if (pawnStep(p).let { it == PawnStep.SWAP || it == PawnStep.OTHER }) Status.SETUP_MISSING.color else Status.LAST_MOVE.color } }

    /** Squares to glow on the screen board for the current threat display. */
    fun screenThreats(): List<Mark> =
        if (ended == null && reveal >= 2 && player(sideToMove).help.threats == ThreatHelp.ALWAYS) dangers.map { Mark(it.attackers.firstOrNull(), it.square, if (it.idea == Ev.HANGING_PIECE) Colors.HANGING else Colors.LOWER) } else emptyList()

    fun close() { epoch++ }

    companion object {
        /** King and rook after castling. */
        /** Maia burns a Battle card after so many turns in which she could pay it: one that can do nothing, one that could. */
        private const val BURN_IDLE = 2; private const val BURN_USEFUL = 4
        /** And never more often than once in so many of her turns. */
        private const val BURN_REST = 4
        /** After so long Maia weighs no more cards. */
        private const val THINK_MS = 3000L
        /** Time to look at who holds the piece, after it is back. */
        const val BLOCKED_MS = 2000L
        /** So long a strange board is not believed, and more squares than [HANDS] do not change at once by hand. */
        const val QUIET_MS = 2000L
        /** Nobody lays out a game in this time, but a board that wakes up can show nothing for a while. */
        const val EMPTY_MS = 5000L
        const val HANDS = 6
        /** Cards on the table of Pick a Card; pieces of one side that Loose Pieces names. */
        /** Cards that show something in more turns once they are upgraded. */
        private val RUNS = listOf(CardType.SPY, CardType.LOOSE_PIECES, CardType.TRUE_COLORS)
        const val PICKS = 3; const val LOOSE_NAMED = 3
        /** After Maia's miss: so long the result stays on the screen. */
        /** Time to choose what a pawn becomes, and after the choice. */
        const val PROMO_MS = 10_000L; const val PROMO_CHOSEN_MS = 2_000L
        /** The turning itself, and the same with a last look before the end of the game. */
        /** How long a piece is off its square before putting it back means something; how long the question about a draw takes to read. */
        /** A lift shorter than this is only a piece put straight. */
        const val LIFT_BOOK_MS = 300L
        const val PROMO_LIFT_MS = 500L; const val PROMO_READ_MS = 4_000L
        const val PROMO_TURN_MS = 2_200L; const val PROMO_END_MS = 3_200L
        const val REST_MS = 2200L
        /** Second Opinion: a good or a fine move, long enough to read. */
        const val WEIGHED_MS = 3500L
        const val ANSWER_MS = 5000L
        /** Lookout with more than one danger: this long for each. */
        const val DANGER_MS = 2500L
        /** Stable Boy with more than one sleeping piece: this long for each. */
        const val SLEEPER_MS = 2000L
        /** A Learner's fox: after this long the piece to use lights up too. */
        const val FOX_TELLS_MS = 30_000L
        /** How long the kings show who won. */
        const val RESULT_MS = 10_000L
        /** Cards whose answer is a move ([CardSense.plan]). */
        private val PLANNED = setOf(CardType.SEER, CardType.ADVISOR, CardType.FREE_LUNCH, CardType.STABLE_BOY, CardType.PITCHFORK, CardType.MOAT)

        /** The staleness rule for reactions: [ply] is still the last move, it was made at most [maxMs] ago, and nothing is open. */
        fun isFresh(ply: Int, movesPlayed: Int, sinceMoveMs: Long, maxMs: Long, busy: Boolean) = ply == movesPlayed && sinceMoveMs in 0..maxMs && !busy

        /** The move from [before] to [after] loses [loss] pawns or allows mate, while a move existed that did not. */
        fun realBlunder(before: ChessPosition, after: ChessPosition, loss: Int) =
            before.legalMoves.firstOrNull { it.fenAfter == after.fen }?.let { m -> Tactics.blunderLoss(before, m, loss) > 0 } == true && before.legalMoves.any { Tactics.blunderLoss(before, it, loss) == 0 }

        /** One plain sentence about [move], or null when there is nothing clear to say. Arguments: move number, piece, square. */
        fun lessonOf(n: Int, before: ChessPosition, move: ChessMove, better: ChessMove): Msg? {
            val after = before.play(move)
            if (before.play(better).isCheckmate) return Msg("lesson_checkmate", n)
            val lost = Tactics.blunderLoss(before, move, 2)
            if (lost >= 100) return Msg("lesson_mated", n)
            if (lost > 0) Threats.analyze(after).freeCaptures.firstOrNull { it.gain >= 2 && it.move.captured!!.lowercaseChar() != 'p' }?.let { f ->
                val sq = f.move.captureSquare ?: f.move.to
                val alone = Threats.attackers(after.board, BoardFen.index(sq), before.sideToMove).isEmpty()
                return Msg(if (alone) "lesson_alone" else "lesson_cheap", n, "piece_" + f.move.captured!!.lowercaseChar(), sq)
            }
            val won = better.captured
            if (won != null && won.lowercaseChar() != 'p' && Threats.analyze(before).freeCaptures.any { it.move.uci == better.uci })
                return Msg("lesson_free", n, "piece_the_" + won.lowercaseChar(), better.captureSquare ?: better.to)
            if (CardSense.forkVictims(before, better).size >= 2) return Msg("lesson_fork", n, "piece_" + better.piece.lowercaseChar())
            return null
        }
    }

    /** Maia shows a card's target: its ghost hand points (mini map) and the square is lit. */
    private fun botPoint(side: PieceColor, square: String) { showSquare(square); host.fx().botPoint(side, square) }

    private var pointed: Pair<String, Long>? = null
    /** Lights [square] for 2 s (tap on the Active panel). */
    fun showSquare(square: String) { pointed = square to host.now() + 2000 }

    /** The statuses now on the board, for the rail's Active panel and the legend cards. */
    fun active(now: Long): List<ActiveStatus> {
        val out = mutableListOf<ActiveStatus>()
        val g = game
        backFrom?.let { return listOf(ActiveStatus(Status.BACK_WHITE, listOfNotNull(it.from, it.captureSquare))) }
        g.landing?.takeIf { !isBot(pieceColor(it.piece)) }?.let { return listOf(ActiveStatus(Status.FIGHT_LAND, listOf(it.to))) }
        if (g.phase == OtbPhase.SETUP || g.setupDifferences.isNotEmpty()) {
            out += ActiveStatus(Status.SETUP_MISSING, g.setupDifferences.toList(), g.setupDifferences.size)
            return out
        }
        g.illegal?.takeIf { underway()?.captured == null }?.let { out += ActiveStatus(Status.ILLEGAL, it.toList()) }
        if (ended == null && g.position.inCheck) g.position.kingSquare(sideToMove)?.let { out += ActiveStatus(Status.CHECK, listOf(it)) }
        g.liftedPiece?.let { out += ActiveStatus(Status.LIFTED, listOf(it.sourceSquare)); out += ActiveStatus(Status.LEGAL, it.targetSquares.toList()) }
        expected?.let { (_, m) -> out += ActiveStatus(Status.BOT_MOVE, listOf(m.from, m.to)) }
        guardSquare?.let { out += ActiveStatus(Status.GUARD, listOf(guardLight ?: it)) }
        if (ended == null && reveal == 0 && dangers.isNotEmpty() && player(sideToMove).help.threats.let { it == ThreatHelp.SENSE || it == ThreatHelp.GUARD })
            out += ActiveStatus(Status.DANGER_PULSE, emptyList(), dangers.size)
        for (t in screenThreats()) out += ActiveStatus(if (t.color == Colors.HANGING) Status.THREAT_RED else Status.THREAT_LOWER, listOf(t.to))
        for (m in blockedMarks()) Status.of(m.color)?.same?.let { st -> if (out.none { it.status == st }) out += ActiveStatus(st, blockedMarks().filter { Status.of(it.color)?.same == st }.map { it.to }) }
        // The doors say it themselves.
        if (doors == null) for (m in marks) Status.of(m.color)?.same?.let { st ->
            if (out.none { it.status == st }) out += ActiveStatus(st, marks.filter { Status.of(it.color)?.same == st }.flatMap { listOfNotNull(it.from, it.to) }.distinct())
        }
        if (ended == null) for ((k, l) in armoured().entries.groupBy { it.value.kind }) out += ActiveStatus(Status.of(k), l.map { it.key }, turnsLeft = armour().filterKeys { sq -> l.any { it.key == sq } }.values.max())
        if (inPlay?.card == CardType.RESURRECT && !isBot(inPlay!!.side)) out += ActiveStatus(Status.RAISE, g.options.map { it.from }.distinct())
        for (c in PieceColor.entries) shieldLeft.getValue(c).takeIf { it > 0 }?.let {
            out += ActiveStatus(Status.SHIELD, listOfNotNull(game.position.kingSquare(c)), turnsLeft = it)
        }
        return out
    }

    /** For the lifted-piece card: attackers and defenders of [square], when threat help is on for that piece's side. */
    fun liftInfo(square: String): Triple<Char, Int, Int>? {
        val b = game.position.board
        val p = b[BoardFen.index(square)].takeIf { it != ' ' } ?: return null
        val c = pieceColor(p)
        if (player(c).help.threats == ThreatHelp.OFF && shieldLeft.getValue(c) <= 0) return Triple(p, -1, -1)
        val att = Threats.attackers(b, BoardFen.index(square), c.opposite).size
        val def = Threats.attackers(b, BoardFen.index(square), c).size
        return Triple(p, att, def)
    }

    fun shieldTurns(c: PieceColor) = shieldLeft.getValue(c)

    /** Shield: of a lifted piece's targets, those where it would stand attacked more than defended (red steady). */
    private fun shieldTargets(from: String, targets: Collection<String>): List<String> {
        val pos = game.position
        val p = pos.board[BoardFen.index(from)].takeIf { it != ' ' } ?: return emptyList()
        val c = pieceColor(p)
        if (c != sideToMove || shieldLeft.getValue(c) <= 0 || isBot(c)) return emptyList()
        return targets.filter { to ->
            val mv = pos.legalMoves.firstOrNull { it.from == from && it.to == to } ?: return@filter false
            val b = runCatching { pos.play(mv).board }.getOrNull() ?: return@filter false
            // Unsafe: the exchange there costs more than the move takes.
            Tactics.exchange(b, BoardFen.index(to), c.opposite) > (mv.captured?.let(Tactics::value) ?: 0)
        }
    }
}
