package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * What the cards of Card Chess are worth in Elo (dungeon/CARDS-ELO.md): a simulated person against the computer of the same level, whole games of the real
 * [DungeonGame]. Both choose their moves exactly alike ([Strength] on the medium Maia); the person also has cards. Not a test: started by tools/measure/cards_elo.sh.
 */
enum class Habit { /** No cards. */ NONE, /** Plays every card that says something, follows it. */ CAREFUL, /** Random cards at random moments, follows half of what they show. */ CARELESS }

/** Which card changed how many moves, and what that gained: chance to win by Stockfish, the played move minus her own first idea. */
class Gain { var plays = 0; var changed = 0; var sum = 0.0 }

class CardPerson(private val s: Sim, private val who: Habit, private val level: Int, private val me: PieceColor, private val sf: Judge, private val rnd: Random,
    private val trace: Boolean = System.getProperty("trace") != null, /** The Upgrade card only when no card about this move can be played now, and never for one that would be too dear afterwards. */ private val wise: Boolean = false) {
    private val dg get() = s.dg
    val gains = HashMap<CardType, Gain>()
    private var turn = -1; private var idea: ChessMove? = null; private var by: CardType? = null; private val out = HashSet<String>(); private var from: ChessPosition? = null
    private var looked = false
    /** Own turns; with one move named, with a choice (three moves, a piece, the prey), with every move coloured; with another move than her own idea. */
    private var turns = 0; private var named = 0; private var few = 0; private var coloured = 0; private var other = 0
    /** What the cards show now, also one that was played some turns ago; the one that says most first. */
    private fun shown() = dg.hintsNow().map { it.card }.let { l -> SAYS.firstOrNull { it in l } }
    /** ... and turns that brought no card because the hand was full, and turns whose gem did not fit. */
    fun counts() = "$turns,$named,$few,$coloured,$other,${s.count(Ev.HAND_FULL, me)},${s.count("mana_full", me)}"

    private fun follows() = who == Habit.CAREFUL || rnd.nextBoolean()
    private fun seen(p: ChessPosition) = s.engine.opponent(p, Strength.of(level).net)
    /** A move as this level plays it, of those that [ok]; null: none left. */
    private fun own(p: ChessPosition, ok: (ChessMove) -> Boolean = { true }): ChessMove? { val a = seen(p)
        val l = a.moves.filter { it.first.uci !in out && ok(it.first) }; return if (l.isEmpty()) null else Strength.of(level).choose(p, Analysis(l, a.wdl), dg.game.moves.size, rnd, look = ::seen) }

    /** What the shown answer [reply] to [m] costs in pawns, her best taking back on that square counted; mate: 99. */
    private fun harm(p: ChessPosition, m: ChessMove, reply: String): Int { val a = p.play(m); val r = a.move(reply) ?: return 0; val q = a.play(r); if (q.isCheckmate) return 99
        return Tactics.material(p.board, me) - Tactics.material(q.board, me) - maxOf(0, Tactics.exchange(q.board, BoardFen.index(r.to), me)) }

    private fun place(b: String, ms: Long) { s.board = b; s.step(ms) }
    private fun play(m: ChessMove) { place(s.without(s.board, m.from), 400); place(m.placementAfter, 1200) }
    /** The board as it was before her move. */
    private fun back() = place(BoardFen.boardOnly(dg.game.moves.last().fenBefore), 1600)

    private fun settle() { // her last move is final: what did the card gain?
        val p = from ?: return; val c = by; from = null; val m = dg.game.moves.getOrNull(turn)?.move ?: return; val i = idea ?: return
        turns++; if (m.uci != i.uci) other++
        if (c == null || m.uci == i.uci) return
        fun worth(x: ChessMove) = 1.0 - sf.look(p.play(x), 100_000).score
        gains.getOrPut(c, ::Gain).let { it.changed++; it.sum += worth(m) - worth(i) }
    }

    /** 1, 0.5 or 0 for the person; [how]: the reason. */
    var how = ""; private set
    fun game(maxPlies: Int): Double {
        s.step(3000); var guard = 0
        while (dg.ended == null && dg.game.moves.size < maxPlies) {
            check(guard++ < 9000) { "stuck: ${dg.status.key} ${dg.game.position.fen}" }
            val g = dg.game
            if (g.capturing) { s.step(400); continue }
            if (g.setupDifferences.isNotEmpty()) { place(g.position.placement, 1000); continue }
            val bot = dg.marks.firstOrNull { it.color == Colors.BOT && it.from != null }
            if (bot != null) { val ms = g.options.filter { it.from == bot.from && it.to == bot.to }
                val m = ms.firstOrNull { m -> m.uci.length > 4 && dg.status.args.any { "$it" == "piece_" + m.uci.drop(4) } } ?: ms.firstOrNull(); if (m != null) play(m) else s.step(400); continue }
            if (dg.choice != null) { choose(); continue }
            if (dg.guardPrompt) { warned(); continue }
            // A pawn that became a piece and so ended the game in a draw: the app asks whether it is to stay that piece. It is.
            if (g.position.legalMoves.isEmpty() && dg.promotionNow != null) { s.step(2000); g.lastMove?.move?.promotion?.let { dg.becomes(it.lowercaseChar()) }; s.step(400); continue }
            if (g.position.legalMoves.isEmpty() || g.sideToMove != me || s.rolling > 0 || dg.question != null) { s.step(400); continue }
            val ply = g.moves.size
            if (turn != ply) { if (turn < ply) settle(); s.step(1000); var w = 0; while (w++ < 20 && dg.lying(me).any { l -> l.card in RUNS && dg.hintsNow().none { it.card == l.card } } && dg.ended == null && g.moves.size == ply) s.step(400); if (dg.ended != null || g.moves.size != ply || dg.choice != null || s.rolling > 0) continue
                turn = ply; out.clear(); by = null; looked = false; from = g.position; idea = own(g.position) }
            if (who != Habit.NONE && !looked) { looked = true; val h = dg.hands.getValue(me); if (trace) println("ply $ply gems ${h.mana}/${h.manaMax} hand ${h.cards.map { "${it.id}${dg.whyNot(me, it)?.let { w -> "!" + w.key } ?: ""}" }}"); cards(ply) }
            if (dg.ended != null || g.moves.size != ply || g.sideToMove != me || dg.guardPrompt || dg.choice != null || s.rolling > 0) continue
            val m = decide(g.position); if (trace) println("   idea ${idea?.uci} plays ${m.uci} by ${by?.id} hints ${dg.hintsNow().map { it.card.id }}"); if (out.isEmpty() && dg.lying(me).any { it.card == CardType.SHIELD }) covered++; play(m)
        }
        settle(); val e = dg.ended
        if (e != null) { how = e.reason; return if (e.winner == null) 0.5 else if (e.winner == me) 1.0 else 0.0 }
        how = "cut"; val p = dg.game.position; val x = sf.look(p, 400_000).score.toDouble().let { if (p.sideToMove == me) it else 1 - it }; return if (x > 0.8) 1.0 else if (x < 0.2) 0.0 else 0.5
    }

    var burnt = 0; private set; private var alarmAt = -1; var alarms = 0; private set; /** Own moves made with the Shield on the table. */ var covered = 0; private set; /** ... on which it spoke at least once. */ var warnedMoves = 0; private set
    /** A warning, the answer in the Crystal Ball, or "look again". */
    private fun warned() {
        s.step(1500); if (!dg.guardPrompt) return
        val last = dg.game.moves.last(); val p = ChessPosition.fromFen(last.fenBefore); val answer = dg.ball?.answer
        val card = if (dg.scales?.verdict != null) CardType.SECOND_OPINION else if (answer != null) CardType.CRYSTAL_BALL else CardType.SHIELD
        if (card == CardType.SHIELD) { alarms++; if (alarmAt != turn) { alarmAt = turn; warnedMoves++ } }
        val bad = answer == null || harm(p, last.move, answer.uci) >= 1
        if (!bad || !follows() || p.legalMoves.size <= out.size + 1 || card == CardType.SHIELD && out.size >= 3) { dg.keepMove(); s.step(600); return }
        out += last.move.uci; by = card; back() }

    private val forged = ArrayList<Pair<String, Int>>()
    /** Every card that was upgraded in the game, and how often it was played after that. */
    fun forged() = forged.joinToString(";") { (c, n) -> "$c:${(gains.entries.firstOrNull { it.key.id == c }?.value?.plays ?: 0) - n}" }.ifEmpty { "-" }

    private fun choose() { s.step(600); val c = dg.choice ?: return
        val i = if (who == Habit.CARELESS) rnd.nextInt(c.options.size) else if (c.card == CardType.PICK_A_CARD) c.options.indices.minByOrNull { i -> LIKED.indexOf(c.options[i]).let { if (it < 0) 99 else it } }!! else if (c.card == CardType.UPGRADE) c.options.indices.minByOrNull { i -> BY_USE.indexOf(c.options[i]).let { if (it < 0) 99 else it } }!!.also { i -> burnt++; (c.options[i] as? CardType)?.let { forged += it.id to (gains[it]?.plays ?: 0) } } else c.options.lastIndex
        dg.choose(i); s.step(800) }

    private fun can(c: CardType) = c in dg.hands.getValue(me).cards && dg.hands.getValue(me).affordable(c) && dg.whyNot(me, c) == null
    private fun put(c: CardType): Boolean {
        val i = dg.hands.getValue(me).cards.indexOf(c); val ply = dg.game.moves.size
        if (i < 0 || !can(c) || !dg.playCard(me, i)) return false
        if (trace) println("   card ${c.id}"); gains.getOrPut(c, ::Gain).plays++; var w = 0; s.step(1200)
        while ((s.rolling > 0 || dg.choice != null || dg.status.key == "moment") && w++ < 40 && dg.ended == null && dg.game.moves.size == ply) if (dg.choice != null) choose() else s.step(400)
        s.step(800); return true
    }

    private fun cards(ply: Int) {
        val hand = dg.hands.getValue(me); val p = dg.game.position
        if (who == Habit.CARELESS) { if (rnd.nextInt(3) == 0) hand.cards.filter(::can).randomOrNull(rnd)?.let(::put); if (hand.cards.none(::can) && rnd.nextInt(3) == 0 && dg.maySwap(me)) dg.swapCard(me, rnd.nextInt(maxOf(1, hand.cards.size))); return }
        // First what brings gems or cards, then what lies on the table, then one card about this move.
        for (c in GEMS) put(c)
        // Into the fire goes the card in her hand whose upgrade helps most, when that is one worth it.
        if (!wise && dg.upgradable(me).any { it in BY_USE.take(9) }) put(CardType.UPGRADE)
        if (ply < 6) return
        for (c in LIE) put(c)
        val needs = p.legalMoves.size > 1 && seen(p).moves[0].second < 0.8f && shown() == null && ASK.any(::can)
        if (wise && !needs && dg.upgradable(me).any { it in BY_USE.take(9) }) put(CardType.UPGRADE)
        if (shown() == CardType.SPY) return
        // No card about a move that needs no thinking, or when the fox points at something.
        val a = seen(p); if (trace) println("   first ${a.moves[0].second}, can ${ASK.filter(::can)}, said ${s.events.takeLast(3).map { it.e.id + it.e.data }}"); if (p.legalMoves.size > 1 && a.moves[0].second < 0.8f && shown() != CardType.TRUE_COLORS && dg.hintsNow().none { it.card == CardType.AMBUSH }) ASK.firstOrNull(::can)?.let(::put)
        if (hand.cards.isNotEmpty() && hand.cards.none { dg.whyNot(me, it) == null && it !in GEMS } && dg.maySwap(me)) dg.swapCard(me, hand.cards.indices.maxByOrNull { s.rules.cost(hand.cards[it]) }!!)
    }

    /** Her move, with what the cards of this turn show. */
    private fun decide(p: ChessPosition): ChessMove {
        val i = idea?.takeIf { it.uci !in out } ?: own(p) ?: p.legalMoves.first(); if (out.isNotEmpty()) return i
        val card = shown(); val likely = seen(p).moves
        when (card) { CardType.ADVISOR -> if (dg.marks.any { it.color == Colors.HINT_TO && it.from != null }) named++ else few++; CardType.THREE_DOORS, CardType.AMBUSH -> few++; CardType.TRUE_COLORS -> coloured++; else -> {} }
        if (!follows()) return i
        if (card == null) return i
        // The fox shows the prey at once and the piece after half a minute.
        if (card == CardType.AMBUSH) { var w = 0; while (w++ < 40 && dg.marks.none { it.color == Colors.HINT_FROM } && dg.game.position.fen == p.fen) s.step(1000); if (dg.game.position.fen != p.fen) return i }
        val to = dg.marks.filter { it.color == Colors.HINT_TO }; val lit = dg.marks.filter { it.color == Colors.HINT_FROM }.map { it.to }
        val m: ChessMove? = when (card) {
            CardType.ADVISOR -> to.firstOrNull { it.from != null }?.let { x -> likely.firstOrNull { it.first.from == x.from && it.first.to == x.to }?.first } ?: if (i.from in lit) i else own(p) { it.from in lit }
            CardType.THREE_DOORS -> dg.doors?.let { d -> val l = d.moves.filterIndexed { x, _ -> x != d.away }; if (l.any { it.uci == i.uci }) i else own(p) { m -> l.any { it.uci == m.uci } } }
            CardType.AMBUSH -> { val prey = to.map { it.to }; val l = likely.map { it.first }.filter { lit.isEmpty() || it.from in lit }
                l.firstOrNull { it.captureSquare in prey } ?: l.firstOrNull { m -> val q = p.play(m); if (q.inCheck && q.kingSquare(me.opposite) in prey) true
                    else prey.isNotEmpty() && prey.all { sq -> BoardFen.index(m.to) in Threats.attackers(q.board, BoardFen.index(sq), me) } } }
            CardType.SPY -> { val x = dg.marks.firstOrNull { it.color == Colors.ATTACKER && it.from != null }?.let { it.from + it.to }
                // She sees whether the plan hurts after her own idea; then up to five other ideas.
                if (x == null) null else { fun hurt(m: ChessMove) = harm(p, m, p.play(m).legalMoves.firstOrNull { it.uci.startsWith(x) }?.uci ?: "") >= 1
                    if (!hurt(i)) i else (1..5).firstNotNullOfOrNull { own(p)?.takeIf { !hurt(it) } } } }
            CardType.LOOSE_PIECES -> loose(p, i)
            CardType.TRUE_COLORS -> colours(p, i, likely)
            else -> null
        }
        if (m != null && m.uci != i.uci) by = card
        return m ?: i
    }

    private fun loose(p: ChessPosition, i: ChessMove): ChessMove? = s.looseSaid?.takeIf { it.first == p.fen }?.let { second(p, i, it.second, seen(p).moves.map { x -> x.first }, false) }

    /** She lifts the four pieces she thinks of first (careless: only the one she meant to move) and takes the best colour; of equal ones the move she likes best. */
    private fun colours(p: ChessPosition, i: ChessMove, likely: List<Pair<ChessMove, Float>>): ChessMove? {
        val lifts = if (who == Habit.CARELESS) listOf(i.from) else (listOf(i.from) + likely.groupBy { it.first.from }.mapValues { e -> e.value.sumOf { it.second.toDouble() } }.entries.sortedByDescending { it.value }.map { it.key }).distinct().take(4)
        val shade = HashMap<String, Int>()
        for (sq in lifts) { place(s.without(p.placement, sq), 600); dg.shades().forEach { (to, c) -> shade[sq + to] = Shades.STATUS.indexOfFirst { it.color == c } }; place(p.placement, 600) }
        val best = shade.values.minOrNull() ?: return null
        return if (shade[i.from + i.to] == best) i else likely.map { it.first }.firstOrNull { shade[it.from + it.to] == best }
    }

    companion object {
        private val RUNS = listOf(CardType.TRUE_COLORS, CardType.LOOSE_PIECES, CardType.SPY)
        private val GEMS = listOf(CardType.TREASURE_CHEST, CardType.MARCHING_ORDERS, CardType.PAYDAY, CardType.DOUBLE_OR_NOTHING, CardType.PICK_A_CARD, CardType.BIGGER_POUCH)
        private val LIE = listOf(CardType.AMBUSH, CardType.SHIELD)
        private val ASK = listOf(CardType.TRUE_COLORS, CardType.ADVISOR, CardType.THREE_DOORS, CardType.SECOND_OPINION, CardType.CRYSTAL_BALL, CardType.SPY, CardType.LOOSE_PIECES)
        private val SAYS = listOf(CardType.AMBUSH, CardType.TRUE_COLORS, CardType.ADVISOR, CardType.THREE_DOORS, CardType.SPY, CardType.LOOSE_PIECES)
        /** The upgrades that help most first, measured (CARDS-ELO.md); of the rest the order says nothing. */
        val BY_USE = (System.getProperty("rank") ?: "true_colors,three_doors,ambush,spy,second_opinion,shield,advisor,crystal_ball,loose_pieces,pick_a_card,bigger_pouch,double_or_nothing,payday,treasure_chest,marching_orders").split(',').map { id -> CardType.entries.first { it.id == id } }
        private val LIKED = ASK.take(2) + LIE + ASK.drop(2)
    }
}

/**
 * The Loose Pieces of 12-31 as a person uses it: it names the piece, never the move, so he looks a second time at the five moves he thinks of first ([likely], his own level).
 * His own idea stays when it already deals with a lit piece. Else the likeliest that takes the green piece, attacks it, or saves or covers his red one, as long as his own counting
 * sees nothing lost by it. [sorted]: a more careful head that first looks for taking, then for saving, and only then for attacking.
 */
private fun second(p: ChessPosition, own: ChessMove, seen: Loose.Seen, likely: List<ChessMove>, sorted: Boolean): ChessMove {
    val me = p.sideToMove; if (seen.his.isEmpty() && seen.yours.isEmpty()) return own
    val green = seen.his.map { it.square }; val red = seen.yours.map { it.square }; val counted = Tactics.dangers(p, me).map { it.square }
    fun takes(m: ChessMove) = m.captureSquare in green
    fun hits(m: ChessMove): Boolean { val b = p.play(m).board; return green.any { sq -> m.captureSquare != sq && Threats.attackers(b, BoardFen.index(sq), me).let { a -> BoardFen.index(m.to) in a && a.size > Threats.attackers(p.board, BoardFen.index(sq), me).size } } }
    fun saves(m: ChessMove): Boolean { val q = p.play(m); if (m.from in red) return true; val left = Tactics.dangers(q, me).map { it.square }
        return red.any { sq -> Threats.attackers(q.board, BoardFen.index(sq), me).size > Threats.attackers(p.board, BoardFen.index(sq), me).size || sq in counted && sq !in left } }
    val able = (listOf(own) + likely.take(5)).distinctBy { it.uci }.filter { it.uci == own.uci || Tactics.blunderLoss(p, it, 1) == 0 }
    if (!sorted) return able.firstOrNull { takes(it) || saves(it) || hits(it) } ?: own
    return able.firstOrNull(::takes) ?: able.firstOrNull(::saves) ?: able.firstOrNull(::hits) ?: own
}

/** As Judge.compare in the app, one search after the other: the second is not needed when the first finds the same move. */
private fun compare(p: ChessPosition, m: ChessMove, nodes: Int): Judge.Weighed {
    fun open(): Stockfish { val x = ProcessBuilder(System.getProperty("sf")).redirectErrorStream(true).start(); return Stockfish("sf11", x.outputStream.bufferedWriter(), x.inputStream.bufferedReader(), mapOf("Hash" to "16", "Threads" to "1"), x::destroy) }
    val top = open().use { it.look(p, nodes / 2) }; if (top.line.first().uci == m.uci) return Judge.Weighed(top.score, top.score)
    return open().use { it.after(p, m, nodes / 2) }.let { Judge.Weighed(maxOf(top.score, it.score), it.score, if (top.score - it.score < 0.05f) it.line else open().use { j -> Judge.further(j, p.play(m), it.line, nodes / 8) }) }
}

private fun pawns(x: Float) = x.coerceIn(0.001f, 0.999f).let { kotlin.math.ln(it / (1 - it)) / 0.368f }
/** Whether a wider Shield warns of [m], by what Stockfish says of every move ([worth]). 1: half a pawn worse and material goes; 2: also a tenth of the chance to win, nothing lost. */
private fun alarm(p: ChessPosition, m: ChessMove, plus: Int, sf: Judge, worth: Map<String, Float>): Boolean {
    val top = worth.values.max(); val mine = worth[m.uci] ?: return false; if (plus >= 2 && top - mine >= 0.10f) return true
    if (pawns(top) - pawns(mine) < 0.5f) return false
    var q = p.play(m); val was = Tactics.material(p.board, p.sideToMove); for (x in sf.look(q, 100_000).line.take(6)) q = q.play(q.move(x.uci) ?: break)
    return q.isCheckmate || Tactics.material(q.board, p.sideToMove) < was }
/** More for who still falls short: gems (2 a move), fast (a card every second move), start (3 cards, 3 gems); nofire: without the Upgrade card, fire2: it costs 2 gems, wise: it is played with more sense ([CardPerson]). */
private fun closer(r: Rules, more: List<String>): Rules { var l = r.alliesLots; var first = r.firstCards
    more.forEach { require(it in listOf("gems", "fast", "start", "nofire", "fire2", "wise")) { it } }
    if ("gems" in more) l = l.copy(turnGems = List(300) { if (it == 0) 1 else 2 }); if ("fast" in more) l = l.copy(drawEvery = 2)
    if ("start" in more) { l = l.copy(startCards = 3, manaStart = 3); first = listOf(CardType.SHIELD, CardType.AMBUSH, CardType.ADVISOR) }
    return r.copy(alliesLots = l, firstCards = first, cardWeights = if ("nofire" in more) r.cardWeights - CardType.UPGRADE else r.cardWeights, cardCosts = if ("fire2" in more) r.cardCosts + (CardType.UPGRADE to 2) else r.cardCosts) }
/** What the finder adds up for both sides of the game in [d]: own moves that count, and the sums for each of its levels. The stronger one has no cards. */
private fun judged(d: File, me: PieceColor, e: Engine): String { val r = Replay.open(d, "g") ?: return "0:-|0:-"
    val mine = LevelFit.of(r, Tape.read(d, "g"), me); val his = LevelFit.own((1..r.last).toList(), r::mover, me.opposite) { r.positions[it - 1].legalMoves.size > 1 }
    return listOf(mine, his).joinToString("|") { l -> val x = DoubleArray(LevelFit.LEVELS.size); for (k in l) LevelFit.row(e, r.positions[k - 1], r.moves[k - 1])!!.forEachIndexed { i, v -> x[i] += v }; "${l.size}:" + x.joinToString(",") { "%.3f".format(java.util.Locale.ROOT, it) } } }

/** level[vFoe] person first count threads out [up<n> or top<n>: the n most useful cards begin at + or ++, with [+gems][+fast][+start][+nofire][+fire2][+wise] | help<step> | card ids with a comma: only these, "-id": without that one] */
fun main(a: Array<String>) {
    val level = a[0].substringBefore('v').toInt(); val foe = a[0].substringAfter('v').toInt(); val who = Habit.valueOf(a[1]); val first = a[2].toInt(); val count = a[3].toInt(); val out = File(a[5]); val pick = a.getOrNull(6)
    val dir = File(System.getProperty("maia.dir")); val small = Maia(MaiaTest.JvmNet(File(dir, "maia3-5m.onnx"), 1)); val medium = Maia(MaiaTest.JvmNet(File(dir, "maia3-23m-int8.onnx"), 1))
    val r0 = Rules.parse(File("src/main/assets/rules.json").readText()); 
    // top16: all in version 3; up6: the six most useful cards upgraded; up16+gems+fast+start: with more.
    // help<step>: a step of the slider, with cards drawn for every game as the app does; the game is written down and both sides are judged by their own moves ([LevelFit]).
    val help = pick?.takeIf { it.startsWith("help") }?.drop(4)?.toInt()
    val ups = pick?.startsWith("up") == true || pick?.startsWith("top") == true; val more = if (ups) pick!!.split('+').drop(1) else emptyList()
    val versions = if (ups) Hand.save(CardPerson.BY_USE.take(pick!!.dropWhile { it.isLetter() }.substringBefore('+').toInt()).associateWith { if (pick.startsWith("top")) 3 else 2 }) else ""
    val rules = if (ups) closer(r0, more) else if (pick == null || help != null) r0 else r0.copy(cardWeights = r0.cardWeights.mapValues { (c, w) -> if (pick.startsWith("-")) (if (c.id == pick.drop(1)) 0 else w) else if (c.id in pick.split(',')) w else 0 })
    val next = AtomicInteger(first)
    val all = (1..a[4].toInt()).map { thread {
        val p = ProcessBuilder(System.getProperty("sf")).redirectErrorStream(true).start(); val sf = Stockfish("sf11", p.outputStream.bufferedWriter(), p.inputStream.bufferedReader(), mapOf("Hash" to "16", "Threads" to "1"), p::destroy)
        val engine = object : Engine {
            private fun <V> cache() = object : LinkedHashMap<String, V>() { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, V>?) = size > 200 }
            private val c1 = cache<Analysis>(); private val c2 = cache<Analysis>()
            override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int) = c1.getOrPut("${position.fen} $elo $oppoElo") { small.analyze(position, elo, oppoElo).also { if (System.getProperty("trace") != null) println("      asked at $elo") } }
            override fun opponent(position: ChessPosition, elo: Int) = c2.getOrPut("${position.fen} $elo") { medium.analyze(position, elo, elo) }
        }
        while (true) { val n = next.getAndIncrement(); if (n >= first + count) break
            val t0 = System.nanoTime(); val me = if (n % 2 == 0) PieceColor.WHITE else PieceColor.BLACK
            val line = runCatching {
                val versions = if (help == null) versions else r0.helpCards(help, false, r0.draw(false, Random(n * 104729 + 11)))
                val setup = NewGame(who1 = if (help != null) "me" else "", help = if (who == Habit.NONE) HelpChoice.NONE else HelpChoice.ALLIES, level = foe, side = if (me == PieceColor.WHITE) Side.WHITE else Side.BLACK, clock = false).build(rules, Random(n)).let { x -> // The player's real level, as in the app: the hints look above it.
                    if (me == PieceColor.WHITE) x.copy(white = x.white.copy(elo = level, versions = versions)) else x.copy(black = x.black.copy(elo = level, versions = versions)) }
                val s = Sim(setup, engine, n, rules, latency = 50); s.calc = { sf.each(it, 400_000) }; s.duel = ::compare; s.judge2 = sf; val dir = if (help == null) null else File(out.path + ".tapes", "$n-${Thread.currentThread().id}").also { it.mkdirs(); s.tape = Tape.open(it, "g", s.setup, s.dg, { x -> x.run() }, { s.time }, 1L)!! }
                val who1 = CardPerson(s, who, level, me, sf, Random(n * 7919 + level), wise = "wise" in more); val x = who1.game(240)
                "${a[0]} $who ${pick ?: "all"} $n ${me.name[0]} $x ${s.dg.game.moves.size} ${who1.how} ${(System.nanoTime() - t0) / 1_000_000} ${who1.counts()},${who1.burnt + who1.alarms},${who1.covered},${who1.warnedMoves} " + who1.gains.entries.joinToString(";") { (c, g) -> "${c.id}:${g.plays}:${g.changed}:${"%.3f".format(java.util.Locale.ROOT, g.sum)}" } + " " + who1.forged() + (dir?.let { " " + judged(it, me, engine) + "|" + s.dg.tookBack }?.also { dir.deleteRecursively() } ?: "")
            }.getOrElse { "ERROR ${a[0]} $who $n $it ${it.stackTrace.firstOrNull { x -> "dungeonchess" in x.className }}" }
            synchronized(out) { out.appendText(line + "\n") }
        }
        sf.close()
    } }
    all.forEach { it.join() }
}

/** What a hint is worth by the level it is asked at, for both networks, and how well a wider Shield can judge. <positions> <threads> */
object CardChecks { @JvmStatic fun main(a: Array<String>) {
    val dir = File(System.getProperty("maia.dir")); val nets = listOf("small" to Maia(MaiaTest.JvmNet(File(dir, "maia3-5m.onnx"), 1)), "medium" to Maia(MaiaTest.JvmNet(File(dir, "maia3-23m-int8.onnx"), 1)))
    val rules = Rules.parse(File("src/main/assets/rules.json").readText()); val small = nets[0].second; val medium = nets[1].second; val next = AtomicInteger(); val sums = java.util.TreeMap<String, MutableList<Double>>()
    fun add(k: String, v: Double) = synchronized(sums) { sums.getOrPut(k) { ArrayList() } += v }
    (1..a[1].toInt()).map { t -> thread {
        val pr = ProcessBuilder(System.getProperty("sf")).redirectErrorStream(true).start(); val sf = Stockfish("sf11", pr.outputStream.bufferedWriter(), pr.inputStream.bufferedReader(), mapOf("Hash" to "64", "Threads" to "1"), pr::destroy)
        val rnd = Random(t); val levels = listOf(1200, 1600, 2000)
        while (next.get() < a[0].toInt()) { val level = levels.random(rnd); val s = Strength.of(level); var p = ChessPosition.START; var n = 0; val stop = 8 + rnd.nextInt(60); var had = Int.MIN_VALUE
            while (n < stop && p.legalMoves.isNotEmpty()) { had = Tactics.material(p.board, p.sideToMove.opposite); p = p.play(s.choose(p, medium.analyze(p, s.net), n, rnd, look = { medium.analyze(it, s.net) })!!); n++ }
            if (p.legalMoves.size < 3) continue; next.incrementAndGet()
            val truth = sf.each(p, 1_500_000); val top = truth.values.max(); fun lost(m: ChessMove) = 100.0 * (top - truth.getValue(m.uci))
            val advice = Advice(rules) { small.analyze(it, rules.evalElo) }
            for ((name, net) in nets) for (e in listOf(1200, 1500, 1800, 2000, 2200, 2400, 2600, 3000)) { val x = net.analyze(p, e); add("hint $name $e", lost(advice.best(p, had, x))); add("first choice $name $e", lost(x.best!!)) }
            val own = s.choose(p, medium.analyze(p, s.net), n, rnd, look = { medium.analyze(it, s.net) })!!; add("own move $level", lost(own))
            // Is a move that costs a tenth of the chance to win seen, and is a good one left alone?
            val bad = lost(own) >= 10; val fine = lost(own) < 5
            fun judge(k: String, says: Boolean) { if (bad) add("bad move seen by $k, %", if (says) 100.0 else 0.0); if (fine) add("good move warned of by $k, %", if (says) 100.0 else 0.0) }
            for (nodes in listOf(20_000, 100_000, 400_000)) runCatching { sf.each(p, nodes) }.getOrNull()?.let { w -> judge("stockfish $nodes", w.values.max() - w.getValue(own.uci) >= 0.10f) }
            fun value(m: ChessMove) = p.play(m).let { if (it.isCheckmate) 1f else if (it.legalMoves.isEmpty()) 0.5f else 1 - small.analyze(it, rules.evalElo).expected }
            judge("the network", p.legalMoves.maxOf(::value) - value(own) >= 0.10f); judge("the shield of now", Tactics.blunderLoss(p, own, 1) > 0 && !advice.worthIt(p, p.play(own)))
            judge("half a pawn", alarm(p, own, 1, sf, truth))
        }
        sf.close() } }.forEach { it.join() }
    for ((k, l) in sums) { val m = l.average(); println("%-45s %6.2f +- %.2f  (%d)".format(java.util.Locale.ROOT, k, m, 1.96 * Math.sqrt(l.sumOf { (it - m) * (it - m) } / l.size / l.size), l.size)) }
} }

/** One play of Loose Pieces, the old and the new, in positions of ordinary games where a move needs thinking. <positions a level> <threads> */
object LooseChecks { @JvmStatic fun main(a: Array<String>) {
    val dir = File(System.getProperty("maia.dir")); val medium = Maia(MaiaTest.JvmNet(File(dir, "maia3-23m-int8.onnx"), 1)); val sums = java.util.TreeMap<String, MutableList<Double>>()
    fun add(k: String, v: Double) = synchronized(sums) { sums.getOrPut(k) { ArrayList() } += v }
    val todo = AtomicInteger()
    (1..a[1].toInt()).map { t -> thread {
        val pr = ProcessBuilder(System.getProperty("sf")).redirectErrorStream(true).start(); val sf = Stockfish("sf11", pr.outputStream.bufferedWriter(), pr.inputStream.bufferedReader(), mapOf("Hash" to "64", "Threads" to "1"), pr::destroy); val rnd = Random(100 + t)
        while (true) { val n0 = todo.getAndIncrement(); if (n0 >= 3 * a[0].toInt()) break; val level = listOf(1200, 1600, 2000)[n0 % 3]; val s = Strength.of(level)
            fun think(p: ChessPosition) = medium.analyze(p, s.net)
            fun move(p: ChessPosition, n: Int, an: Analysis = think(p)) = s.choose(p, an, n, rnd, look = ::think)!!
            var p: ChessPosition; var an: Analysis; var n: Int
            while (true) { p = ChessPosition.START; n = 0; val stop = 6 + rnd.nextInt(74); while (n < stop && p.legalMoves.isNotEmpty()) { p = p.play(move(p, n)); n++ }; if (p.legalMoves.size < 3) continue; an = think(p); if (an.moves[0].second < 0.8f) break }
            val me = p.sideToMove; val own = move(p, n, an); val likely = an.moves.map { it.first }; val lit = Loose.of(sf, p, me); val old = Tactics.dangers(p, me.opposite); val oldRed = Tactics.dangers(p, me).filter { !it.trade }
            val truth = sf.each(p, 1_000_000); fun gain(m: ChessMove) = 100.0 * (truth.getValue(m.uci) - truth.getValue(own.uci))
            // The same head with the lights of the old card, then with the new ones.
            val o = second(p, own, Loose.Seen(oldRed, old), likely, false); val x = second(p, own, lit, likely, false); val y = second(p, own, lit, likely, true)
            for ((k, m) in listOf("old lights" to o, "new lights" to x, "new lights, taking first" to y)) { add("$level gain a play, $k", gain(m)); add("$level changed %, $k", if (m.uci == own.uci) 0.0 else 100.0) }
            add("$level gain a play, new minus old", gain(x) - gain(o)); add("$level own move gives away", 100.0 * (truth.values.max() - truth.getValue(own.uci)))
            for ((k, c) in listOf("old" to old.size + oldRed.size, "new" to lit.his.size + lit.yours.size)) { add("$level $k card lights nothing %", if (c == 0) 100.0 else 0.0); add("$level $k card lights one %", if (c == 1) 100.0 else 0.0); add("$level $k card lights more %", if (c > 1) 100.0 else 0.0) }
            add("$level new card shows a green piece %", if (lit.his.isEmpty()) 0.0 else 100.0); add("$level new card shows a red piece %", if (lit.yours.isEmpty()) 0.0 else 100.0)
            // Is the green piece won within four own moves?
            if (lit.his.isNotEmpty()) for ((k, m) in listOf("with the card" to x, "without" to own)) { var at: String? = lit.his[0].square; var q = p; var won = false
                for (i in 0 until 8) { if (q.legalMoves.isEmpty() || at == null) break; val z = if (i == 0) m else move(q, n + i); if (z.captureSquare == at) { won = q.sideToMove == me; break }; if (z.from == at) at = z.to; q = q.play(z) }
                add("$level green piece taken within 4 own moves %, $k", if (won) 100.0 else 0.0) }
        }
        sf.close() } }.forEach { it.join() }
    for ((k, l) in sums) { val m = l.average(); println("%-65s %6.2f +- %.2f  (%d)".format(java.util.Locale.ROOT, k, m, 1.96 * Math.sqrt(l.sumOf { (it - m) * (it - m) } / l.size / l.size), l.size)) }
} }

/** Writes down the classpath of the tests, so the games can run without Gradle. */
class CardEloPathTest { @Test fun path() { System.getenv("CARD_PATH")?.let { File(it).writeText(System.getProperty("java.class.path")) } } }
