package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Crystal Ball: a tried move counts for nothing until it is kept (V062). And Marching Orders: which pieces light up. */
class TryTest {
    private val w = PieceColor.WHITE; private val r = Rules()
    private val set = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(r, Random(1))
    private fun sim(fen: String?, vararg c: CardType) = Sim(set, FallbackEngine(Random(1)), 3, latency = 100).also { s -> fen?.let { s.dg.game.newGame(it); s.board = BoardFen.boardOnly(it) }; s.step(3000); s.dg.hands.getValue(w).restore(c.toList(), 5); s.step(300) }
    private fun Sim.led(sq: String): Int = dg.frame(time).colors[BoardFen.index(sq)]
    private fun Sim.move(uci: String) { val m = dg.game.options.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(3000) }

    @Test fun aTriedMoveCountsForNothing() {
        for ((fen, uci) in listOf(null to "e2e4", "r1bqkbnr/pppp1ppp/2n5/4p3/3P4/5N2/PPP1PPPP/RNBQKB1R w KQkq - 0 3" to "d4e5",
            "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4" to "e1g1", "7k/P7/8/8/8/8/6PP/6K1 w - - 0 1" to "a7a8q")) {
            val s = sim(fen, CardType.CRYSTAL_BALL, CardType.ADVISOR); val start = s.board; val gems = s.dg.hands.getValue(w).mana
            assertTrue(uci, s.dg.playCard(w, 0)); s.step(3000); val from = s.events.size; val paid = s.dg.hands.getValue(w).mana
            s.move(uci); assertTrue("$uci ${s.dg.status}", s.dg.trying); assertTrue(s.dg.guardPrompt); assertTrue(s.dg.ball!!.answer != null)
            val seen = s.events.drop(from).map { it.e.id }
            for (id in listOf(Ev.TURN_CHANGE, Ev.THREAT_FOUND_SELF, Ev.BRILLIANT, Ev.GOOD_MOVE, "move_settled", Ev.FIRST_BLOOD, Ev.CASTLE_SHORT, Ev.PROMOTION_QUEEN, "mana_gain")) assertFalse("$uci $id", id in seen)
            assertTrue(seen.none { it.startsWith("capture_") || it.startsWith("attack_") })
            // Back by hand, without the screen.
            s.board = start; s.step(2500)
            assertFalse(uci, s.dg.trying); assertNull(s.dg.ball); assertEquals(w, s.dg.sideToMove); assertEquals(0, s.dg.game.moves.size); assertEquals("$uci ${s.dg.status}", "none", s.dg.status.key)
            assertEquals(gems - r.cost(CardType.CRYSTAL_BALL), paid); assertEquals("no gem back, none extra", paid, s.dg.hands.getValue(w).mana); assertFalse(CardType.CRYSTAL_BALL in s.dg.hands.getValue(w).cards)
        }
    }

    @Test fun backByTheButtonShowsWhere() {
        val s = sim("r1bqkbnr/pppp1ppp/2n5/4p3/3P4/5N2/PPP1PPPP/RNBQKB1R w KQkq - 0 3", CardType.CRYSTAL_BALL); s.dg.playCard(w, 0); s.step(3000); val start = s.board
        s.move("d4e5"); s.dg.takeBackButton(1); s.step(800); assertEquals("try_back", s.dg.status.key); s.board = start; s.step(2500); assertEquals("none", s.dg.status.key); assertEquals(w, s.dg.sideToMove)
    }

    @Test fun keptItIsAMove() {
        val s = sim("r1bqkbnr/pppp1ppp/2n5/4p3/3P4/5N2/PPP1PPPP/RNBQKB1R w KQkq - 0 3", CardType.CRYSTAL_BALL); s.dg.playCard(w, 0); s.step(3000)
        s.move("d4e5"); s.dg.keepMove(); s.step(2000); assertFalse(s.dg.trying); assertEquals(PieceColor.BLACK, s.dg.sideToMove); assertEquals(1, s.count("capture_pawn")); assertFalse("no second question", s.dg.guardPrompt)
    }

    // The answer by hand: the same square plays it.
    private val scotch = "r1bqkbnr/pppp1ppp/2n5/4p3/3P4/5N2/PPP1PPPP/RNBQKB1R w KQkq - 0 3"
    private val castle = "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"
    private val passant = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2"
    private val promo = "7k/P7/8/8/8/8/6PP/6K1 w - - 0 1"
    private fun Sim.put(sq: String, c: Char) { val b = BoardFen.expand(board)!!; b[BoardFen.index(sq)] = c; board = BoardFen.compress(b) }
    /** Tried and answered; what stood there before, and now. */
    private fun asked(fen: String?, uci: String, card: CardType = CardType.CRYSTAL_BALL): Pair<Sim, String> {
        val s = sim(fen, card); assertTrue(s.dg.playCard(w, 0)); s.step(3000); val was = s.board; s.move(uci); assertTrue("$uci ${s.dg.status}", s.dg.trying && s.dg.guardPrompt); return s to was
    }
    private fun Sim.waits() { assertTrue(dg.trying); assertTrue(dg.guardPrompt); assertEquals(0, count("ball_kept")) }
    private fun Sim.played(uci: String) { assertFalse("$uci ${dg.status}", dg.trying); assertEquals(PieceColor.BLACK, dg.sideToMove); assertEquals(listOf(uci), dg.game.moves.map { it.move.uci }) }

    @Test fun theSameSquarePlaysIt() {
        for ((fen, uci) in listOf(null to "e2e4", scotch to "d4e5", castle to "e1g1", passant to "e5d6", promo to "a7a8q")) {
            val (s, _) = asked(fen, uci); val stands = s.board; val from = uci.take(2); val to = uci.substring(2, 4)
            s.board = s.without(stands, to); s.step(1200); s.waits()
            assertEquals("both squares, nothing else", setOf(from, to), (0 until 64).filter { s.dg.frame(s.time).colors[it] != 0 }.map { BoardFen.square(it) }.toSet())
            for (q in listOf(from, to)) assertEquals(Meaning.YOURS, Meaning.of(s.led(q)))
            s.board = stands; s.step(200); s.waits(); s.step(2500); s.played(uci); assertEquals(1, s.count("ball_kept")); assertFalse("no second question", s.dg.guardPrompt)
        }
    }

    @Test fun theOldSquareTakesItBack() {
        for ((fen, uci) in listOf(null to "e2e4", scotch to "d4e5", castle to "e1g1", passant to "e5d6", promo to "a7a8q")) {
            val (s, was) = asked(fen, uci); s.board = s.without(s.board, uci.substring(2, 4)); s.step(1200); s.waits()
            s.board = was; s.step(2500); assertFalse(uci, s.dg.trying); assertEquals(0, s.dg.game.moves.size); assertEquals(w, s.dg.sideToMove); assertNull(s.dg.ball); assertEquals(0, s.count("ball_kept"))
        }
        // The capture: only the own piece is back, the taken one still lies beside the board. Not back yet, and not played either.
        val (s, was) = asked(scotch, "d4e5"); s.board = s.without(s.board, "e5"); s.step(800); s.put("d4", 'P'); s.step(1500); assertEquals(0, s.count("ball_kept")); s.board = was; s.step(2500); assertEquals(0, s.dg.game.moves.size); assertFalse(s.dg.trying)
    }

    @Test fun anotherSquareIsTheRealMove() {
        val (s, _) = asked(null, "e2e4"); s.board = s.without(s.board, "e4"); s.step(1000); s.put("e3", 'P'); s.step(3000); s.played("e2e3"); assertNull(s.dg.ball); assertEquals(0, s.count("ball_kept")); assertEquals("the ball is used", 1, s.count("ball_answer"))
        // A capture that becomes a quiet move: the taken pawn has to return first.
        val (c, was) = asked(scotch, "d4e5"); c.board = c.without(c.board, "e5"); c.step(800); c.put("d5", 'P'); c.step(1500); c.waits()
        c.board = c.without(was, "d4"); c.put("d5", 'P'); c.step(3000); c.played("d4d5")
        // No move at all: the usual hint, and nothing is played, also not when it returns from there.
        val (x, _) = asked(null, "e2e4"); val stands = x.board; x.board = x.without(stands, "e4"); x.step(800); x.put("e5", 'P'); x.step(4000); assertTrue(x.dg.game.illegal != null); x.waits()
        x.board = stands; x.step(3000); x.waits(); x.board = x.without(stands, "e4"); x.step(1000); x.board = stands; x.step(2000); x.played("e2e4")
    }

    @Test fun aFlickerOrANudgeSaysNothing() {
        val (s, _) = asked(null, "e2e4"); val stands = s.board
        repeat(8) { s.board = s.without(stands, "e4"); s.step(if (it % 2 == 0) 200 else 600); s.board = stands; s.step(1000); s.waits() }
        // Another piece, his piece, the whole hand over the board.
        for (off in listOf(listOf("d2"), listOf("d7"), listOf("e4", "d7"), listOf("e4", "d2"))) { s.board = off.fold(stands) { b, q -> s.without(b, q) }; s.step(1500); s.board = stands; s.step(1500); s.waits() }
        s.board = s.without(stands, "e4"); s.step(1000); s.board = stands; s.step(1500); s.played("e2e4")
    }

    /** In the hand before the answer is there: it says nothing, the next lift does. */
    @Test fun aLiftBeforeTheAnswerSaysNothing() {
        val s = sim(null, CardType.CRYSTAL_BALL); s.dg.playCard(w, 0); s.step(3000); val m = s.dg.game.options.first { it.uci == "e2e4" }
        s.board = s.without(s.board, "e2"); s.step(600); s.board = m.placementAfter; var n = 0
        while (!s.dg.trying && n++ < 40) s.step(200); assertTrue(s.dg.trying); assertFalse("no answer yet", s.dg.guardPrompt)
        s.board = s.without(m.placementAfter, "e4"); s.step(3000); assertTrue(s.dg.guardPrompt); s.board = m.placementAfter; s.step(2000); s.waits()
        s.board = s.without(m.placementAfter, "e4"); s.step(1000); s.board = m.placementAfter; s.step(1500); s.played("e2e4")
    }

    /** Castling: the king decides, the rook alone says nothing, both together do. */
    @Test fun theKingDecides() {
        val (s, _) = asked(castle, "e1g1"); val stands = s.board
        s.board = s.without(stands, "f1"); s.step(1500); s.board = stands; s.step(1500); s.waits()
        s.board = s.without(s.without(stands, "f1"), "g1"); s.step(1200); s.board = s.without(stands, "f1"); s.step(600); s.waits(); s.board = stands; s.step(1500); s.played("e1g1")
    }

    /** The pawn or the real queen on the last row plays it; another piece there is another move. */
    @Test fun promotionByHand() {
        val (s, _) = asked(promo, "a7a8q"); s.board = s.without(s.board, "a8"); s.step(1000); s.put("a8", 'P'); s.step(2000); s.played("a7a8q")
        val (n, _) = asked(promo, "a7a8q"); n.board = n.without(n.board, "a8"); n.step(1000); n.put("a8", 'N'); n.step(3000); n.played("a7a8n"); assertEquals(0, n.count("ball_kept"))
    }

    @Test fun marchersThatCanMove() {
        fun lit(fen: String?): Set<String> { val s = sim(fen, CardType.MARCHING_ORDERS); assertTrue(s.dg.playCard(w, 0)); s.step(3000); return (0 until 64).filter { s.led(BoardFen.square(it)) == Status.MARCH.color }.map { BoardFen.square(it) }.toSet() }
        assertEquals("the start: only the knights", setOf("b1", "g1"), lit(null))
        assertEquals("after e4", setOf("b1", "g1", "f1"), lit("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"))
        assertTrue("the rook that can castle", "h1" in lit("r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"))
        assertEquals("a rook with an open line waits for the knights", setOf("b1", "g1"), lit("rnbqkbnr/1ppppppp/8/p7/P7/8/1PPPPPPP/RNBQKBNR w KQkq - 0 2"))
        assertEquals("only blocked bishops: a pawn first, no rook", emptySet<String>(), lit("rnbqkbnr/pppppppp/8/8/8/P1N2N2/1PPPPPPP/R1BQKB1R w Qkq - 0 4"))
        assertEquals("all out: rooks and queen", setOf("a1", "d1", "h1"), lit("rnbqkbnr/pppppppp/8/8/2B1P3/P1NPBN2/1PP2PPP/R2QK2R w kq - 0 8"))
    }

    /** Gem first; a take-back gives no second one and loses none. */
    @Test fun theGemComesWithTheTurn() {
        val s = Sim(set, FallbackEngine(Random(1)), 3, latency = 100); s.step(3000); val h = s.dg.hands.getValue(w); val b = s.dg.hands.getValue(PieceColor.BLACK)
        assertEquals("the first turn", set.white.help.manaStart, h.mana); assertEquals(set.black.help.manaStart - 1, b.mana)
        h.restore(h.cards.toList(), 1); s.move("a2a3"); assertEquals("not after the move", 1, h.mana); assertEquals(set.black.help.manaStart, b.mana)
        s.dg.takeBackButton(1); s.step(300); s.board = s.dg.game.position.placement; s.step(2500); assertEquals(1, h.mana); s.move("a2a3"); assertEquals(set.black.help.manaStart, b.mana)
        s.move("a7a6"); assertEquals(2, h.mana)
    }

    /** No question when only one answer is left (V062). */
    @Test fun oneAnswerIsNoQuestion() {
        for (gems in 1..2) {
            val s = sim(null); s.dg.hands.getValue(w).restore(listOf(CardType.DOUBLE_OR_NOTHING), gems); s.nextRoll = 12; assertTrue(s.dg.playCard(w, 0)); s.step(4000)
            assertEquals(if (gems == 1) null else listOf(1, 2), s.dg.choice?.options); if (gems == 1) { s.step(4000); assertEquals("staked and doubled", 2, s.dg.hands.getValue(w).mana); assertEquals(0, s.count("choice_open")) }
        }
        val s = sim(null, CardType.FIRE_DRAGON); s.dg.hands.getValue(PieceColor.BLACK).restore(listOf(CardType.ADVISOR), 0); s.nextRoll = 17; s.dg.playCard(w, 0); s.step(8000)
        assertNull(s.dg.choice); assertEquals(1, s.count("dragon_burn")); assertTrue(s.dg.hands.getValue(PieceColor.BLACK).cards.isEmpty())
    }

    // Three Doors (V062): every door is a whole move, also when two of them share a square.
    private val doorsFen = "rnbqkbnr/pp3ppp/2p5/3pp3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 4"
    private fun door(fen: String, vararg uci: String) = io.github.excusemi.evo.chesscore.ChessPosition.fromFen(fen).let { p -> uci.map { p.move(it)!! } }
    private fun whole(moves: List<io.github.excusemi.evo.chesscore.ChessMove>, open: List<Int> = listOf(0, 1, 2)) {
        val seen = HashSet<Int>()
        for (t in 0 until DoorLights.TURN_MS * open.size step 50) {
            val l = DoorLights.lights(moves, open, t); val now = DoorLights.turn(open, t); val m = moves[now]; val shining = DoorLights.running(moves, open, t); seen += now
            assertEquals("start", Status.LIFTED.color, l[BoardFen.index(m.from)])
            if (!shining) assertEquals("end", Status.LIFTED.color, l[BoardFen.index(m.to)])
            assertEquals("one move at a time", io.github.excusemi.dungeonchess.Trail.path(m).toSet(), l.keys); assertTrue("white", l.values.all { Meaning.of(it) == Meaning.YOURS })
            for (i in open) if (i != now && moves[i].from != m.from && moves[i].from !in open.map { moves[it].to }) assertNull("one start at a time", l[BoardFen.index(moves[i].from)])
        }
        assertEquals(open.toSet(), seen)
    }
    @Test fun doorsAreWholeMoves() {
        whole(door(doorsFen, "c4b5", "c4b3", "e4d5")); whole(door(doorsFen, "c4d5", "e4d5", "e1g1")); whole(door(doorsFen, "c4b5", "c4b3", "c4d3")); whole(door(doorsFen, "c4b5", "c4b3", "e4d5"), listOf(1))
    }
    /** The owner played the first one on autopilot: all three are there from the start and never leave. */
    @Test fun allThreeAtOnce() {
        val moves = door(doorsFen, "c4b5", "e4d5", "d2d4"); val ends = moves.flatMap { listOf(BoardFen.index(it.from), BoardFen.index(it.to)) }.toSet(); val open = listOf(0, 1, 2)
        fun apart(l: Map<Int, Int>, m: List<io.github.excusemi.evo.chesscore.ChessMove>) { for ((i, x) in m.withIndex()) for (sq in listOf(x.from, x.to)) assertEquals("$i $sq", listOf(Meaning.A, Meaning.B, Meaning.C)[i], Meaning.of(l[BoardFen.index(sq)]!!)) }
        for (t in 0L until 3 * DoorLights.TURN_MS step 50) { val l = DoorLights.lights(moves, open, t, true); assertEquals(ends, l.keys); apart(l, moves); assertFalse(DoorLights.running(moves, open, t, true)) }
        // The owner's photo: h2-h3 and Nf3-h4 looked like one long move.
        val photo = door("rnbqkbnr/pp3ppp/2p5/3pp3/4P3/3P1N2/PPP2PPP/RNBQKB1R w KQkq - 0 4", "d3d4", "h2h3", "f3h4"); val l = DoorLights.lights(photo, open, 5000, true); assertEquals(6, l.size); apart(l, photo)
        // Bb5 and Bb3 share c4: that square changes between the two colours (owner: "they could blink between the two"), the rest stays.
        val shared = door(doorsFen, "c4b5", "c4b3", "e4d5"); val c4 = HashSet<Int>()
        for (t in 0L until 4 * DoorLights.SHARE_MS step 50) { val c = DoorLights.lights(shared, open, t, true); assertEquals(5, c.size); c4 += c[BoardFen.index("c4")]!!
            for ((sq, n) in listOf("b5" to 0, "b3" to 1, "e4" to 2, "d5" to 2)) assertEquals(Colors.door(n), c[BoardFen.index(sq)]) }
        assertEquals(setOf(Colors.door(0), Colors.door(1)), c4)
        assertTrue("one move in the hand: only its own squares", DoorLights.lights(moves, listOf(1), 3000, true).keys == Trail.path(moves[1]).toSet())
        val s = sim(null, CardType.THREE_DOORS); s.dg.playCard(w, 0); for (i in 0 until 100) { s.step(50); if (s.dg.doors != null) break }
        assertNull("together first", s.dg.doorNow(s.time)); s.step(100); repeat(3) { for ((i, m) in s.dg.doors!!.moves.withIndex()) { assertEquals(Colors.door(i), s.led(m.from)); assertEquals(Colors.door(i), s.led(m.to)) }; s.step(4000); assertNull("and they stay together", s.dg.doorNow(s.time)) }
    }
    @Test fun doorsOnTheBoard() {
        val s = sim(null, CardType.THREE_DOORS); assertTrue(s.dg.playCard(w, 0)); s.step(4000); val d = s.dg.doors!!
        assertEquals("three pieces", 3, d.moves.map { it.from }.toSet().size); s.dg.pickDoor(1); s.step(200); assertEquals(listOf(1), s.dg.openDoors(s.time)); assertEquals(1, s.dg.doorNow(s.time)); s.dg.pickDoor(null)
        val m = d.moves[2]; val was = s.board; s.board = s.without(was, m.from); s.step(900); assertTrue(s.dg.openDoors(s.time).all { d.moves[it].from == m.from }); assertEquals(Colors.door(2), s.led(m.to))
        s.board = was; s.step(900); assertEquals(3, s.dg.openDoors(s.time).size)
    }
    @Test fun theWayIsNoStatus() { assertNull(Status.of(Way.ROOK)); for (i in 0..2) assertNull(Status.of(Way.soft(Colors.wake(i)))) }
}
