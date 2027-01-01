package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor
import org.json.JSONObject
import org.junit.Assert.assertTrue
import java.io.File
import java.util.PriorityQueue
import kotlin.random.Random

/**
 * A whole game against the real [DungeonGame] in virtual time: one worker thread (every analysis takes [latency] ms),
 * a board that is read every 200 ms and an eager player who plays a card whenever one is allowed.
 */
/** The seven hint cards of 0.6.1 beside the new ones: for the rules about cards that wait for a position. */
val OLD_DECK = Rules().let { r -> r.copy(cardWeights = r.cardWeights + mapOf(CardType.SEER to 18, CardType.DANGER_SENSE to 24, CardType.TIME_TRAVELLER to 6, CardType.FREE_LUNCH to 30, CardType.STABLE_BOY to 18, CardType.PITCHFORK to 36, CardType.MOAT to 16) + CardType.entries.filter { it.ordinal >= CardType.AMBUSH.ordinal }.associateWith { 0 }) }

/** Battle with all its cards, also those that are not dealt yet. */
val FULL_BATTLE = Rules().let { r -> r.copy(cardWeights = r.cardWeights + listOf(CardType.DUEL, CardType.WOLVERINE, CardType.RAM, CardType.HAWK, CardType.TELEPORT, CardType.BUNNY_HOP, CardType.FREEZE, CardType.SPEAR, CardType.BODYGUARD, CardType.RESCUE, CardType.PEGASUS, CardType.NINE_LIVES, CardType.PORCUPINE).associateWith { 20 }) }

class Sim(val setup: GameSetup, val engine: Engine, seed: Int, val rules: Rules = Rules(), val latency: Long = 400, val playElo: Int = 900, val sensible: Boolean = false) : Host, GameFx {
    val rnd = Random(seed)
    var time = 1000L
    private class Job(val at: Long, val n: Int, val run: () -> Unit)
    private val jobs = PriorityQueue<Job>(compareBy<Job> { it.at }.thenBy { it.n })
    private var n = 0
    private var workerFree = 0L

    class Seen(val e: GameEvent, val at: Long, val ply: Int, val toMove: PieceColor, val busy: Boolean, val sinceMove: Long)
    val events = mutableListOf<Seen>()
    var rolling = 0
    var onStep: (Long) -> Unit = {}
    /** The next throw's number (tests). */
    var nextRoll: Int? = null
    /** The numbers of the next fights (tests), before [nextRoll]. */
    val next = ArrayDeque<Int>()
    override fun nextRoll(): Int? = next.removeFirstOrNull() ?: nextRoll.also { nextRoll = null }
    var kept: JSONObject? = null; override fun keep() { if (keeps) kept = JSONObject(dg.saveState().toString()) }; var keeps = false
    /** Battle: own turns, with a card that can be played, and what was played. */
    var turnsWithMore = 0; /** Cards a player plays in one turn at most. */ var most = 9
    val played = HashMap<CardType, Int>(); var refusedChance = 0; var cancelled = 0
    val rolls = mutableMapOf(PieceColor.WHITE to 0, PieceColor.BLACK to 0)
    var lastOutcome: Msg? = null
    /** Own human turns, and in how many each card would do something. */
    val could = HashMap<CardType, Int>()
    /** Per played card: how much the lit move loses in expected score at a strong level (null: it lights no move). */
    val worth = ArrayList<Pair<CardType, Float?>>()
    var judge: Engine? = null
    val rollTitles = mutableListOf<String>()
    /** Leaves the cards alone until this ply, so the hand fills up. */
    var hoards = 0
    /** Plays the move or the piece a card lit up. */
    var follows = false
    var saves = false; private val goal = HashMap<PieceColor, CardType?>()
    /** Changes a card when nothing in the hand can be played now: what gives nothing first, then the dearest. */
    /** In which share of the turns she thinks of her cards at all. */
    var keen = 1f
    /** Own turns with 0, 1 and more cards that can do nothing in the position. */
    val idleCards = IntArray(3); /** Throws a card in the fire in every turn, not only when nothing can be played. */ var burnAlways = System.getenv("BURN") == "always"
    var swaps = true; var swapped = 0; var stuckNoCard = 0; var stuckNoGems = 0; var stuck = 0; var stuckBefore = 0
    var gemTurns = 0; var gemSum = 0; var gemsNoCard = 0; var cardsNoGems = 0; var gemsFull = 0
    /** Per hand: how many own turns from the start on nothing could be paid but Marching Orders. */
    val slowStart = HashMap<PieceColor, Int>(); private val started = HashSet<PieceColor>()
    var turns = 0; var turnsWithPlay = 0; var refused = 0; var emptyDetail = 0
    private var lastMoveAt = 0L; private var lastPly = 0

    val dg = DungeonGame(setup, rules, engine, this, Random(seed * 31 + 7)).also {
        it.missionPool = Mission.load(JSONObject(File("../../texts/en.json").readText()))
    }

    override fun now() = time
    override fun post(delayMs: Long, block: () -> Unit) { jobs += Job(time + delayMs, n++, block) }
    /** Whether this runs off the screen's thread. */
    var inBack = false; private set
    private fun back(block: () -> Unit): () -> Unit = { inBack = true; try { block() } finally { inBack = false } }
    /** What a calculating program would say (tests); null: the engine does it. */
    var calc: ((io.github.excusemi.evo.chesscore.ChessPosition) -> Map<String, Float>)? = null
    var judge2: Judge? = null
    override fun loose(p: io.github.excusemi.evo.chesscore.ChessPosition, side: io.github.excusemi.evo.chesscore.PieceColor) = judge2?.let { Loose.of(it, p, side) }?.also { looseSaid = p.fen to it }
    var looseSaid: Pair<String, Loose.Seen>? = null
    /** Who compares two moves for the Shield; null: [worth] of all moves. */
    var duel: ((io.github.excusemi.evo.chesscore.ChessPosition, io.github.excusemi.evo.chesscore.ChessMove, Int) -> Pair<Float, Float>?)? = null
    override fun compare(p: io.github.excusemi.evo.chesscore.ChessPosition, m: io.github.excusemi.evo.chesscore.ChessMove, nodes: Int) = duel.let { if (it != null) it(p, m, nodes) else super.compare(p, m, nodes) }
    override fun worth(p: io.github.excusemi.evo.chesscore.ChessPosition, nodes: Int) = calc?.invoke(p)
    override fun background(block: () -> Unit) { workerFree = maxOf(time, workerFree) + latency; jobs += Job(workerFree, n++, back(block)) }
    var checkMs = 100L
    override fun check(block: () -> Unit) { jobs += Job(time + checkMs, n++, back(block)) }
    /** What the parchment said, in order, once [listen] is called. */
    val tale = mutableListOf<Msg>(); private var lastNote: DungeonGame.Note? = null
    fun listen() { val was = onStep; onStep = { t -> was(t); dg.note?.let { if (it !== lastNote) { lastNote = it; tale += it.msg } } } }
    /** Writes the game down, as the app does. */
    var tape: Tape? = null; private var tapeKey: String? = null
    override fun event(e: GameEvent) { tape?.event(e) }
    override fun gameOver(review: Review) { tape?.end(review, dg) }
    override fun saveGame(pgn: String, log: String) { this.pgn = pgn }; var pgn = ""
    override val appName = "Chess"
    override fun changed() { tape?.let { t -> t.look(dg, time); if (dg.ended == null && !dg.boardOnSetup) { val k = "${dg.game.moves.size} ${dg.saveKey()}"; if (k != tapeKey) { tapeKey = k; t.state(dg.saveFen, dg.saveState(), dg) } } } }
    override fun fx(): GameFx = this
    override fun attach(slots: FxSlots) {}
    override fun onEvent(event: GameEvent) {
        val g = dg.game
        if (g.moves.size != lastPly) { lastPly = g.moves.size; lastMoveAt = time }
        if (event.id == "hint_shown" && judge != null) {
            val pos = g.position; val card = CardType.entries.first { it.id == event.data["card"] }
            val m = (event.data["uci"] as? String)?.let(pos::move) ?: when (card) { CardType.FREE_LUNCH -> CardSense.lunch(pos); CardType.PITCHFORK -> CardSense.fork(pos)?.move; else -> null }
            worth += card to m?.let { judge!!.analyze(pos, 1900).expected - (1 - judge!!.analyze(pos.play(it), 1900).expected) }
        }
        if (event.id == Ev.CARD_PLAY) CardType.entries.first { it.id == event.data["card"] }.let { played[it] = (played[it] ?: 0) + 1 }
        events += Seen(event, time, g.moves.size, g.sideToMove, rolling > 0 || dg.question != null || dg.guardPrompt, time - lastMoveAt)
    }
    override fun showHand(side: PieceColor, cards: List<CardType>, playable: Boolean, mana: Int, manaMax: Int, blocked: Set<CardType>, onPlay: (Int) -> Boolean) {
        val was = handSeen[side]; handSeen[side] = cards
        if (cards.toSet().size < cards.size && cards != was) doubles++
        // Grey as 0.4 drew it (blocked in any position) and as it is now (judged on the own turn, kept until the next).
        val cost = { c: CardType -> dg.hands.getValue(side).price(c) > mana }
        val a = cards.associateWith { cost(it) || it in blocked }; greyFlips += a.count { (k, v) -> greyA[side]?.get(k)?.let { it != v } == true }; greyA[side] = a
        if (playable) greyOwn[side] = blocked
        val b = cards.associateWith { cost(it) || it in (greyOwn[side] ?: emptySet()) }; greyCalm += b.count { (k, v) -> greyB[side]?.get(k)?.let { it != v } == true }; val paid = cards.associateWith(cost)
        // Outside her own turn a card changes only because she can pay it now (or no longer).
        if (!playable) greyOdd += b.count { (k, v) -> greyB[side]?.get(k)?.let { it != v } == true && paidB[side]?.get(k) == paid[k] }
        paidB[side] = paid; greyB[side] = b
        if (was != null) { val gone = was.toMutableList().also { l -> cards.forEach { c -> l.remove(c) } }; val new = cards.toMutableList().also { l -> was.forEach { c -> l.remove(c) } }; handChanges += Change(side, gone, new, time) }
    }
    /** Every change of a hand's list, as the screen gets it. */
    /** Hands shown with two cards of one type. */
    var doubles = 0
    var greyFlips = 0; var greyCalm = 0
    var greyOdd = 0; private val paidB = HashMap<PieceColor, Map<CardType, Boolean>>()
    private val greyA = HashMap<PieceColor, Map<CardType, Boolean>>(); private val greyB = HashMap<PieceColor, Map<CardType, Boolean>>(); private val greyOwn = HashMap<PieceColor, Set<CardType>>()
    class Change(val side: PieceColor, val gone: List<CardType>, val new: List<CardType>, val at: Long)
    val handChanges = mutableListOf<Change>(); private val handSeen = HashMap<PieceColor, List<CardType>>()
    /** Played cards stay in the air: they never land. */
    var cardHangs = false
    override fun showCard(side: PieceColor, card: CardType, onShown: () -> Unit) { if (!cardHangs) onShown() }
    /** The dragon stays in the air. */
    var dragonHangs = false
    override fun dragonPick(by: PieceColor, victim: PieceColor, cards: List<CardType>, at: Int, done: () -> Unit) { if (!dragonHangs) done() }
    override fun showDice(side: PieceColor, auto: Boolean, t: Throw, onResult: (Int) -> Unit) {
        rolls[side] = rolls.getValue(side) + 1; rolling++; rollTitles += t.line.key
        val r = t.fight?.best ?: t.forced ?: nextRoll ?: (1 + rnd.nextInt(20)); if (t.fight == null) nextRoll = null
        val mine = ++dice; lastFight = t.fight
        // A person looks first, then throws; until then the throw can be called off.
        post(if (t.fight != null && !auto) lookMs else 0) { if (mine == dice) { inFlight = true; t.thrown() } }
        post(if (t.fight != null && !auto) lookMs + 2000 else 3500) { if (mine == dice) { inFlight = false; dice++; rolling--; lastOutcome = t.outcome(r); onResult(r) } }
    }
    /** What each side of a duel read at its end, and who threw. */
    val duelThrows = mutableListOf<PieceColor>(); var duelEnds: List<Msg> = emptyList()
    override fun showDuel(d: DuelThrow, done: () -> Unit) {
        rolling++; val mine = ++dice; lastFight = d.fight
        fun go(i: Int) {
            if (mine != dice) return
            if (i > 1) { dice++; inFlight = false; rolling--; duelEnds = d.sides.map(d.outcome); lastOutcome = duelEnds[0]; done(); return }
            d.turn(i); post(if (d.auto[i]) 1000 else lookMs) { if (mine == dice) { inFlight = true; rolls[d.sides[i]] = rolls.getValue(d.sides[i]) + 1; duelThrows += d.sides[i]; d.thrown(i); post(2000) { go(i + 1) } } }
        }
        go(d.already)
    }
    private var dice = 0; private var inFlight = false; var lastFight: Fight? = null; var lookMs = 1500L
    override fun cancelDice() { if (rolling > 0 && !inFlight) { dice++; rolling-- } }
    override fun showEval(white: Float?) {}
    override fun release() {}

    /** A board that moves its own pieces: true while the game must not see them. */
    var holds: ((String, Long) -> Boolean)? = null
    /** The physical board. */
    var board = BoardFen.START_PLACEMENT

    fun step(ms: Long) {
        var left = ms
        while (left > 0) {
            time += 200; left -= 200
            while (jobs.isNotEmpty() && jobs.peek().at <= time) jobs.poll().run()
            if (holds?.invoke(board, time) != true) dg.onPlacement(board, time)
            dg.tick(time)
            // As the app does after every change: a light that cannot be drawn is a crash there.
            // And every light has a meaning (dungeon/COLORS.md); only Battle has colours of its own.
            dg.frame(time).colors.let { c -> if (!dg.setup.battle) for (i in 0 until 64) check(c[i] and 0xFFFFFF == 0 || Meaning.of(c[i]) != null) { "light %06X on ${BoardFen.square(i)}, ${dg.status.key}".format(c[i]) } }
            blinks()
            onStep(time)
        }
    }

    private var still = ""; private var stillAt = 0L; private val hue = IntArray(64); private val dark = LongArray(64) { -1 }; private var was = IntArray(64); var blinked = 0
    /** Blinking = pick this piece up: a square that goes dark and comes back within a beat, while nothing else happens, holds a piece that has to be lifted. */
    private fun blinks() {
        val now = "$board ${events.size} ${dg.marks} ${dg.status.key} ${dg.lesson}"; val c = dg.frame(time).colors
        // While the game has not read this board yet it cannot know what stands there.
        if (now != still || dg.trailing(time) || dg.game.boardRead?.let { BoardFen.expand(it)!!.contentEquals(BoardFen.expand(board)!!) } != true) { still = now; stillAt = time }; if (time - stillAt < 800) { dark.fill(-1); was = c; return }
        val have = BoardFen.expand(board)!!
        for (i in 0 until 64) { if (was[i] != 0 && c[i] == 0) { dark[i] = time; hue[i] = was[i] } else if (was[i] == 0 && c[i] != 0 && hue[i] == c[i] && dark[i] >= 0 && time - dark[i] <= LedTiming.BEAT_MS) { blinked++; val st = Status.of(c[i])
            check(have[i] != ' ' && (Meaning.of(c[i]) == Meaning.HIS_MOVE || st?.pattern == Pattern.BLINK || dg.lesson != null)) { "${BoardFen.square(i)} blinks as $st, ${have[i]}, ${dg.status.key}" } } }
        was = c
    }

    fun without(p: String, sq: String): String { val b = BoardFen.expand(p)!!; b[BoardFen.index(sq)] = ' '; return BoardFen.compress(b) }

    private fun move(m: ChessMove) { board = without(board, m.from); step(600); board = m.placementAfter; step(1400) }

    /** Runs to the end (or [maxPlies]). */
    fun run(maxPlies: Int = 120): Sim {
        step(3000)
        var guard = 0
        while (dg.ended == null && dg.game.moves.size < maxPlies && guard++ < 6000) {
            val g = dg.game; val side = g.sideToMove; val ply = g.moves.size
            if (chance()) continue
            if (dg.fight != null || g.capturing) { step(400); continue }
            if (dg.backFrom != null || g.setupDifferences.isNotEmpty()) { board = g.position.placement; step(1000); continue }
            if (dg.biting != null) { bite(); continue }
            // Maia's move (or a forced replay): do it on the board.
            val bot = dg.marks.firstOrNull { it.color == Colors.BOT && it.from != null }
            if (bot != null) { g.options.filter { m -> m.from == bot.from && m.to == bot.to }.let { ms -> ms.firstOrNull { m -> m.from == m.to && dg.status.args.any { "$it" == "piece_the_" + m.piece.lowercaseChar() } } ?: ms.firstOrNull { m -> dg.status.args.any { a -> m.uci.length > 4 && "$a" == "piece_" + m.uci.drop(4) } } ?: ms.firstOrNull() }?.let { move(it) } ?: step(400); continue }
            if (dg.choice != null) { step(800); dg.choice?.let { dg.choose(rnd.nextInt(it.options.size)) }; step(400); continue }
            if (dg.guardPrompt) {
                step(1500)
                // Second Opinion says "look again": nine times of ten she does, and plays something else.
                if (dg.scales?.verdict == Advice.Verdict.AGAIN) { val m = g.moves.last(); if (rnd.nextInt(10) < 9) { avoid = ply - 1 to m.move.uci; board = BoardFen.boardOnly(m.fenBefore); step(1600) } else dg.keepMove(); continue }
                // Crystal Ball: she keeps the move when Maia's answer does her no harm.
                dg.ball?.answer?.let { a ->
                    val bad = a.captured != null || runCatching { 1 - engine.analyze(g.position.play(a), playElo).expected < 0.5f }.getOrDefault(false)
                    if (bad && !noBack) { balls++; board = BoardFen.boardOnly(g.moves.last().fenBefore); step(1600) } else dg.keepMove()
                    null
                } ?: if (dg.ball != null || !dg.guardPrompt) continue else Unit
                if (rnd.nextInt(10) < 7) { board = BoardFen.boardOnly(g.moves.last().fenBefore); step(1600) } else dg.keepMove()
                continue
            }
            if (dg.isBot(side) || rolling > 0) { step(400); continue }
            if (dg.question != null) { answer(); continue }
            step(1200)
            if (g.moves.size != ply || dg.question != null || rolling > 0 || dg.ended != null) continue
            turns++
            for (c in CardType.entries) if (dg.whyNot(side, c) == null) could[c] = (could[c] ?: 0) + 1
            var played = false
            // A player who wants one of her cards and saves for it; with a full row anything goes.
            val hand = dg.hands.getValue(side); val real = hand.cards.filter { it != CardType.TIME_TRAVELLER }
            val cares = keen >= 1f || rnd.nextFloat() < keen
            if (hand.enabled) {
                gemTurns++; gemSum += hand.mana
                if (real.isEmpty() && hand.mana > 0) gemsNoCard++
                if (real.isNotEmpty() && real.none { hand.affordable(it) }) cardsNoGems++
                if (hand.mana >= hand.manaMax) gemsFull++
                fun can(c: CardType) = c != CardType.TIME_TRAVELLER && hand.affordable(c) && dg.whyNot(side, c) == null
                if (hand.cards.none(::can)) stuckBefore++
                if (side !in started) { if (hand.cards.none { it != CardType.MARCHING_ORDERS && hand.affordable(it) }) slowStart.merge(side, 1, Int::plus) else { started += side; slowStart.putIfAbsent(side, 0) } }
                idleCards[hand.cards.count { dg.idle(side, it) }.coerceAtMost(2)]++
                if (swaps && cares && ply >= hoards && hand.cards.isNotEmpty() && (burnAlways || hand.cards.none(::can)) && dg.maySwap(side)) {
                    val i = hand.cards.indices.maxByOrNull { val c = hand.cards[it]; (if (c == CardType.TIME_TRAVELLER || dg.whyNot(side, c) != null) 100 else 0) + rules.cost(c) }!!
                    if (dg.swapCard(side, i)) swapped++
                }
                val left = hand.cards.filter { it != CardType.TIME_TRAVELLER }
                if (left.isEmpty() && hand.mana > 0) stuckNoCard++
                if (left.isNotEmpty() && left.none { hand.affordable(it) }) stuckNoGems++
                if (hand.cards.none(::can)) stuck++
                if (goal[side] !in left) goal[side] = left.randomOrNull(rnd)
            }
            if (sensible && setup.battle) { if (sensibleTurn(side)) turnsWithPlay++; continue }
            var cardsNow = 0; var moved = false
            while (cares && cardsNow < most) {
            var one = false
            for (i in dg.hands.getValue(side).cards.indices.shuffled(rnd)) {
                if (ply < hoards) break
                if (!dg.hands.getValue(side).affordable(dg.hands.getValue(side).cards[i])) continue
                val c = dg.hands.getValue(side).cards[i]
                if (c == CardType.TIME_TRAVELLER || saves && c != goal[side] && hand.mana < hand.manaMax && dg.whyNot(side, goal[side]!!) == null) continue
                if (dg.playCard(side, i)) { played = true; one = true; cardsNow++; break } else refused++
            }
            step(1200)
            if (!one) break
            if (dg.inPlay != null && battleCard()) { moved = true; break }
            var w = 0
            while ((dg.question != null || rolling > 0 || dg.choice != null) && w++ < 40 && dg.ended == null) { if (dg.choice != null) { step(600); dg.choice?.let { dg.choose(rnd.nextInt(it.options.size)) } } else if (dg.question != null && rolling == 0) answer() else step(400) }
            if (dg.ended != null || dg.game.sideToMove != side || dg.game.moves.size != ply) break
            step(1600)
            if (g.setupDifferences.isNotEmpty()) { board = g.position.placement; step(1600) }
            if (g.setupDifferences.isNotEmpty() || dg.fight != null) break
            }
            if (played) turnsWithPlay++
            if (cardsNow > 1) turnsWithMore++
            if (moved) continue
            if (dg.ended != null) break
            step(3000)
            if (dg.game.sideToMove != side || dg.game.moves.size != ply) continue
            val hint = if (!follows || !played) null else {
                val from = dg.marks.firstOrNull { it.color == Colors.HINT_TO && it.from != null }?.let { it.from to it.to }
                val lit = dg.marks.filter { it.color == Colors.HINT_FROM }.map { it.to }; val to = dg.marks.filter { it.color == Colors.HINT_TO }.map { it.to }
                // The fox shows only the prey: her likeliest move that takes it, else that attacks all he points at (a king: check).
                val prey = (if (from == null) to else emptyList()).filter { sq -> g.position.board[BoardFen.index(sq)].let { it != ' ' && pieceColor(it) != side } }
                if (prey.isNotEmpty()) engine.analyze(g.position, playElo).moves.map { it.first }.let { l -> l.firstOrNull { it.captureSquare in prey } ?: l.firstOrNull { m -> val b = g.position.play(m).board; val at = BoardFen.index(m.to); prey.all { at in Threats.attackers(b, BoardFen.index(it), side) } } }
                else engine.analyze(g.position, playElo).moves.map { it.first }.let { l -> l.firstOrNull { from != null && it.from == from.first && it.to == from.second } ?: l.firstOrNull { (lit.isEmpty() || it.from in lit) && (to.isEmpty() || (it.captureSquare ?: it.to) in to || it.to in to) && (lit.isNotEmpty() || to.isNotEmpty()) } }
            }
            // Three Doors: her likeliest move of the three.
            val door = dg.doors?.takeIf { follows }?.let { d -> engine.analyze(g.position, playElo).moves.map { it.first }.firstOrNull { m -> d.moves.any { it.uci == m.uci } } }
            (door ?: hint ?: tracked(side) ?: own())?.let { m -> if (setup.battle) g.option(m.uci) ?: g.options.randomOrNull(rnd) else m }?.let { if (setup.battle && it.captured != null && !g.position.inCheck && dg.need(it) > Battle.SURE) capture(it) else move(it) }
        }
        return this
    }

    private var avoid = -1 to ""
    private fun own(): ChessMove? { val a = engine.analyze(dg.game.position, playElo); val l = if (avoid.first == dg.game.moves.size) a.moves.filter { it.first.uci != avoid.second }.ifEmpty { a.moves } else a.moves; return Analysis(l, a.wdl).sample(rnd) }
    /** How far off she is when she looks at a move: noise on the expected score, measured so that she chooses as badly as she plays (DeckStats eye). */
    var eye = 0.3f
    /** Plays the likeliest lit move without thinking. */
    var eager = false
    var trackTurns = 0; var trackChanged = 0
    /** Tracker: she lifts the four pieces she thinks of first, sees their coloured squares, and weighs at most five of those moves against her own. */
    private fun tracked(side: PieceColor): ChessMove? {
        val t = dg.tracking?.takeIf { follows && it.side == side && it.ply == dg.game.moves.size } ?: return null
        val pos = dg.game.position; val likely = engine.analyze(pos, playElo).moves; val own = own() ?: return null; trackTurns++
        val lifts = likely.groupBy { it.first.from }.mapValues { e -> e.value.sumOf { it.second.toDouble() } }.entries.sortedByDescending { it.value }.take(4).map { it.key }
        val lit = likely.map { it.first }.filter { it.from in lifts && t.squares[it.from]?.get(it.to) != null }.take(5)
        if (eager) return (lit.firstOrNull() ?: own).also { if (it.uci != own.uci) trackChanged++ }
        fun looks(m: ChessMove) = pos.play(m).let { if (it.isCheckmate) 1f else 1 - engine.analyze(it, playElo).expected } + eye * gauss()
        return (lit + own).distinctBy { it.uci }.maxByOrNull(::looks)!!.also { if (it.uci != own.uci) trackChanged++ }
    }
    private fun gauss() = (kotlin.math.sqrt(-2 * kotlin.math.ln(1 - rnd.nextDouble())) * kotlin.math.cos(2 * Math.PI * rnd.nextDouble())).toFloat()

    /** A capture in Battle the way hands do it: any order, the attacker down too early, put back wrong first. */
    fun capture(m: ChessMove) {
        val g = dg.game; val was = g.position.placement; val sq = m.captureSquare!!
        val both = without(without(was, m.from), sq)
        when (rnd.nextInt(4)) {
            0 -> { board = without(was, sq); step(600); board = both; step(1000) }
            1 -> { board = without(was, m.from); step(600); board = m.placementAfter; step(1000) }
            2 -> { board = without(was, m.from); step(800); board = both; step(800); board = m.placementAfter; step(1000) }
            else -> { board = without(was, m.from); step(800); board = both; step(1000) }
        }
        var w = 0
        while ((dg.fight != null || rolling > 0) && w++ < 120) { chance(); step(200) }
        if (dg.ended != null) return
        if (g.landing != null) { step(800); board = m.placementAfter; step(2000); return }
        if (dg.backFrom == null || g.position.placement != was) { board = g.position.placement; step(1500); return }
        if (rnd.nextInt(3) == 0) {
            // The two pieces swapped, seen, and then right.
            val b = BoardFen.expand(both)!!; b[BoardFen.index(m.from)] = m.captured!!; b[BoardFen.index(sq)] = m.piece
            board = BoardFen.compress(b); step(1500); board = both; step(600)
        }
        board = if (rnd.nextBoolean()) without(was, m.from) else without(was, sq); step(600)
        board = was; step(1000)
    }

    /** How the player of [sensibleTurn] picks a card, and how often she thinks of them. */
    var looks: (Int) -> Float = BattleBot::notices
    var chooser: (ChessPosition, ChessMove, List<CardType>, CardAnswers, Set<String>, Boolean, (ChessMove) -> Int, (ChessPosition) -> Float) -> BattleBot.Plan? = { p, o, c, a, w, f, n, v -> BattleBot.choose(p, o, c, a, w, f, n, v) }
    /** Battle with the judgement Maia has at [playElo]: a card when it helps, one a turn. True when one was played. */
    private fun sensibleTurn(side: PieceColor): Boolean {
        val pos = dg.game.position; val hand = dg.hands.getValue(side); val a = engine.analyze(pos, playElo)
        val value = { p: ChessPosition -> engine.analyze(p, playElo).expected }
        val own = Battle.choose(pos, a.moves.mapNotNull { (m, p) -> dg.game.option(m.uci)?.let { it to p } }.ifEmpty { dg.game.options.map { it to 1f } }, dg::need, rnd, value) ?: return false
        val can = hand.cards.filter { hand.affordable(it) && dg.whyNot(side, it) == null }
        val plan = if (pos.inCheck || can.isEmpty() || rnd.nextFloat() > looks(playElo)) null else
            chooser(pos, own, can, CardAnswers(pos, side, dg.taken(side.opposite).pieces, rules.raiseBehind, dg.marksOn()).also { it.work() }, dg.armour().keys, hand.mana >= hand.manaMax, dg::need, value)
        val played = plan != null && dg.playCard(side, hand.cards.indexOf(plan.card))
        if (played) {
            step(1200); val c = plan!!.card
            if (plan.square != null) { board = without(board, plan.square!!); step(1000); board = pos.placement; step(1200) }
            var w = 0; while ((dg.fight != null || rolling > 0) && w++ < 60) step(200)
            if (g(c)) { if (!c.isMove && plan.square == null && c.moves) move(plan.move); if (dg.game.setupDifferences.isNotEmpty()) { board = dg.game.position.placement; step(1500) } }
            // The board changed: what now is her move is thought about again.
            if (c.moves && !c.isMove || c == CardType.SECOND_CHANCE || plan.square != null && c == CardType.FREEZE) return true
        }
        val m = if (played) plan!!.move else own
        if (m.captured != null && !pos.inCheck && dg.need(m) > Battle.SURE) capture(m) else move(m)
        return played
    }

    private fun g(c: CardType) = c.battle

    /** Wolverine's second bite, or enough. */
    private fun bite() {
        val l = dg.game.options
        if (l.isEmpty() || rnd.nextInt(4) == 0) { assertTrue(dg.cancelCard()); step(1000) } else l.random(rnd).let { if (dg.need(it) > Battle.SURE && !dg.game.position.inCheck) capture(it) else move(it) }
    }

    /** Second chance: mostly yes. */
    private fun chance(): Boolean {
        val f = dg.chance?.takeIf { !dg.isBot(pieceColor(it.move.piece)) } ?: return false
        step(1200)
        if (rnd.nextInt(5) > 0) assertTrue("${f.move.uci}", dg.takeChance()) else { refusedChance++; dg.leaveChance() }
        step(400); return true
    }

    /** What a played card asks on the board; true when that was the move. */
    private fun battleCard(): Boolean {
        val p = dg.inPlay!!; val g = dg.game; val pos = g.position
        if (rnd.nextInt(12) == 0) { assertTrue(dg.cancelCard()); cancelled++; step(600); return false }
        when (p.card) {
            CardType.ARMOUR, CardType.NINE_LIVES, CardType.PORCUPINE, CardType.FREEZE -> {
                val b = pos.board; val sq = p.may.sortedByDescending { Tactics.value(b[BoardFen.index(it)]) }.take(4).random(rnd)
                board = without(board, sq); step(1000); board = pos.placement; step(1200); return false
            }
            CardType.LUCKY_THROW -> {
                engine.analyze(pos, playElo).moves.map { it.first }.firstOrNull { it.captured != null }?.takeIf { rnd.nextInt(6) > 0 }?.let { capture(it); return true }
                return false
            }
            else -> {
                val m = g.options.shuffled(rnd).take(6).maxByOrNull { if (it.before) 0f else 1 - engine.analyze(ChessPosition.fromFen(it.fenAfter), playElo).expected }!!
                if (m.captured != null && dg.need(m) > Battle.SURE) capture(m) else move(m)
                return !m.before || dg.biting != null
            }
        }
    }

    private fun answer() {
        val q = dg.question ?: return
        val b = BoardFen.expand(board)!!
        val own = (0 until 64).filter { b[it] != ' ' && pieceColor(b[it]) == q.side }.map(BoardFen::square)
        val right = Tactics.dangers(dg.game.position, q.side).map { it.square }
        val sq = if (right.isNotEmpty() && rnd.nextBoolean()) right.random(rnd) else own.random(rnd)
        val keep = board
        board = without(board, sq); step(1000); board = keep; step(1200)
    }

    /** Moves taken back after the Crystal Ball. */
    var balls = 0; var noBack = false

    fun count(id: String, side: PieceColor? = null) = events.count { it.e.id == id && (side == null || it.e.side == side) }
}
