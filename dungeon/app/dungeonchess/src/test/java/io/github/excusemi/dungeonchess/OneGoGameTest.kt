package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Taking back at once: the opponent's move never stood on the board, and the turn it skipped counts all the same. */
class OneGoGameTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val maia = NewGame(help = HelpChoice.EQUAL, level = 800, side = Side.WHITE, clock = false).build(Rules())
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    private val dull = FallbackEngine(Random(1))
    private fun wants(vararg uci: String) = object : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val m = position.legalMoves.firstOrNull { it.uci in uci } ?: return dull.analyze(position, elo, oppoElo)
            return Analysis(listOf(m to 1f), floatArrayOf(0.3f, 0.4f, 0.3f))
        }
    }
    // 1.d4 e5: White takes nothing but plays 2.c3, the pawn on e5 takes on d4 and c3 takes back.
    private val open = "rnbqkbnr/pppp1ppp/8/4p3/3P4/8/PPP1PPPP/RNBQKBNR w KQkq - 0 2"
    private fun game(fen: String = open, setup: GameSetup = maia, engine: Engine = wants("e5d4"), hand: List<CardType> = emptyList()): Sim {
        val s = Sim(setup, engine, 3, latency = 100); s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(1500)
        s.dg.hands.getValue(W).restore(hand, 3); s.dg.hands.getValue(B).restore(emptyList(), 1); s.step(400); s.events.clear(); return s
    }
    private fun Sim.own(uci: String, wait: Long = 1400) { val m = dg.game.position.move(uci) ?: error("$uci in ${dg.game.position.fen}"); board = without(board, m.from); step(600); board = m.placementAfter; step(wait) }
    private fun Sim.shown(): String { var n = 0; while (n++ < 100) { dg.marks.firstOrNull { it.color == Colors.BOT && it.from != null }?.let { return it.from + it.to }; step(200) }; error("no move: ${dg.status}") }
    private fun Sim.take(vararg sq: String) { for (q in sq) board = without(board, q) }
    private fun Sim.put(sq: String, p: Char) { val b = BoardFen.expand(board)!!; b[BoardFen.index(sq)] = p; board = BoardFen.compress(b) }
    private fun Sim.ucis() = dg.game.moves.map { it.move.uci }
    private fun Sim.color(sq: String) = dg.frame(time).colors[BoardFen.index(sq)]
    private fun Sim.calm() { assertNull(dg.trouble); assertTrue("${events.map { it.e.id }}", events.none { it.e.id.startsWith("illegal") }); assertFalse(dg.frame(time).colors.any { it and 0xFF0000 > 0x800000 && it and 0xFFFF == 0 }) }

    @Test fun takesBackInAnyOrder() {
        for (order in listOf("d4 c3 + e5", "c3 d4 + e5", "e5 d4 c3 +", "c3 e5 d4 +", "d4 e5 c3 +")) {
            val s = game(); s.own("c2c3"); assertEquals("e5d4", s.shown())
            for (x in order.split(" ")) { if (x == "+") s.put("d4", 'P') else s.take(x); s.step(600); s.calm() }
            s.step(1400); assertEquals(order, listOf("c2c3", "e5d4", "c3d4"), s.ucis().take(3)); s.calm()
        }
    }

    /** Your piece stands there already, the opponent's still on its old square: that one is blue, nothing is red, for eight seconds. */
    @Test fun onlyTheOldSquareLights() {
        val s = game(); s.own("c2c3"); s.shown(); s.take("d4", "c3"); s.step(400); s.put("d4", 'P'); s.step(400)
        var blue = false
        repeat(34) { s.step(200); s.calm(); assertEquals("d4 is dark", 0, s.color("d4")); blue = blue || s.color("e5").let { it and 0xFF > 0x80 && it and 0xFF0000 == 0 } }
        assertTrue(blue); assertEquals(1, s.dg.game.moves.size)
        s.step(6000); assertTrue("then the help of always", s.dg.trouble != null || s.events.any { it.e.id.startsWith("illegal") })
        s.take("e5"); s.step(1600); assertEquals(listOf("c2c3", "e5d4", "c3d4"), s.ucis().take(3)); assertNull(s.dg.trouble)
    }

    /** The owner's game of 28-12 (log 22:05): the bishop rests on f6 for five seconds, then goes on, and the pawn takes it back. */
    @Test fun theBishopRestsOnItsWay() {
        for (card in listOf(null, CardType.SECOND_OPINION)) {
            val s = game("rnbqk2r/pp1nbppp/2pp4/4p1N1/4P2P/2NB2P1/PPPP1P2/R1BQ1RK1 w kq - 0 9", engine = wants("e7g5"), hand = listOfNotNull(card))
            if (card != null) { assertTrue(s.dg.playCard(W, 0)); s.step(5000) }
            s.own("d3c4", 3000); if (card != null || s.dg.guardPrompt) s.dg.keepMove(); assertEquals("e7g5", s.shown())
            s.take("e7"); s.step(400); s.put("f6", 'b'); s.step(4800); s.take("g5"); s.step(1500); s.take("f6"); s.step(1000); s.put("f6", 'b'); s.step(800); s.take("f6"); s.step(800); s.take("h4"); s.step(500); s.put("g5", 'P'); s.step(2500)
            assertEquals("$card ${s.dg.status}", listOf("d3c4", "e7g5", "h4g5"), s.ucis().take(3)); assertNull(s.dg.trouble)
        }
    }

    /** Gems, cards and the numbers on lying cards are the same as when the moves come one by one. */
    @Test fun theSkippedTurnCounts() {
        fun play(fast: Boolean): Sim { val s = game(hand = listOf(CardType.SHIELD)); assertTrue(s.dg.playCard(W, 0)); s.step(5000); s.own("c2c3"); if (s.dg.guardPrompt) s.dg.keepMove(); s.shown(); s.events.clear()
            if (fast) { s.take("e5", "d4", "c3"); s.step(600); s.put("d4", 'P'); s.step(1600) } else { s.own("e5d4"); s.own("c3d4") }
            assertEquals("fast=$fast", listOf("c2c3", "e5d4", "c3d4"), s.ucis().take(3)); return s }
        val a = play(false); val b = play(true)
        fun x(s: Sim) = listOf(s.dg.hands.getValue(W).mana, s.dg.hands.getValue(W).cards.size, s.dg.lying(W).map { it.card to it.left }, s.count(Ev.MANA_GAIN, W), s.count(Ev.BOT_MOVE_DONE))
        assertEquals(x(a), x(b)); assertTrue(b.dg.lying(W).single().left == 1)
        // Both moves, in this order, in the game's own notation and in the sounds.
        assertTrue(b.dg.game.pgn(), "c3 exd4 3. cxd4" in b.dg.game.pgn().replace("\n", " "))
        assertTrue(b.count(Ev.THREAT_SENSE, W) == 0 && b.dg.question == null && !b.dg.guardPrompt)
    }

    @Test fun twoPeopleWhoseFirstMoveWasNeverSeen() {
        val s = game("rnbqkbnr/pppp1ppp/8/4p3/3P4/2P5/PP2PPPP/RNBQKBNR b KQkq - 0 2", two)
        s.take("d4"); s.step(200); s.take("e5"); s.step(200); s.take("c3"); s.step(200); s.put("d4", 'P'); s.step(400); s.calm(); s.step(1600)
        assertEquals(listOf("e5d4", "c3d4"), s.ucis()); s.calm(); assertEquals(B, s.dg.sideToMove)
        // With the lying cards of both: each loses its own turn only once.
        s.own("d7d5"); assertEquals(3, s.dg.game.moves.size)
    }

    /** Something that waits for the hands goes first: the old way, and nothing is counted. */
    @Test fun anOpenQuestionGoesFirst() {
        val s = game(hand = listOf(CardType.CRYSTAL_BALL)); assertTrue(s.dg.playCard(W, 0)); s.step(5000); s.own("c2c3"); s.step(2000)
        assertTrue(s.dg.ball != null && s.dg.guardPrompt); s.take("e5", "d4", "c3"); s.put("d4", 'P'); s.step(2000)
        assertEquals("a try-out is not a move of the opponent", 1, s.dg.game.moves.size); assertNull(s.dg.game.expecting); assertFalse(s.dg.game.pairs)
    }

    @Test fun mateIsTheEnd() {
        val s = game("6k1/8/8/8/8/5q1p/P4PP1/6K1 w - - 0 1", engine = wants("f3g2")); s.own("a2a3"); if (s.dg.guardPrompt) s.dg.keepMove(); assertEquals("f3g2", s.shown())
        s.take("g2", "f3", "g1"); s.put("g2", 'K'); s.step(3000); assertEquals(1, s.dg.game.moves.size)
        s.take("g2"); s.put("g1", 'K'); s.put("g2", 'q'); s.step(3000); assertEquals(2, s.dg.game.moves.size); assertNotNull(s.dg.ended)
    }

    @Test fun oneAndTwoMovesBack() {
        val s = game(setup = two, engine = dull); s.own("c2c3"); s.take("e5", "d4", "c3"); s.step(200); s.put("d4", 'P'); s.step(2200); assertEquals(listOf("c2c3", "e5d4", "c3d4"), s.ucis())
        s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500); assertEquals(listOf("c2c3", "e5d4"), s.ucis()); s.own("c3d4"); assertEquals(3, s.ucis().size)
        s.dg.takeBackButton(2); s.board = s.dg.game.position.placement; s.step(1500); assertEquals(listOf("c2c3"), s.ucis()); s.calm()
    }

    /** The fox that still lies, and the Shield: neither says anything about a turn that is over. */
    @Test fun lyingCardsStaySilentForAnAnsweredTurn() {
        for (c in listOf(CardType.AMBUSH, CardType.SHIELD)) {
            val s = game(hand = listOf(c)); s.dg.hands.getValue(W).restore(listOf(c), 5); s.step(400); assertTrue(s.dg.playCard(W, 0)); s.step(5000)
            s.own("c2c3"); if (s.dg.guardPrompt) s.dg.keepMove(); s.shown(); s.events.clear()
            s.take("e5", "d4", "c3"); s.step(600); s.put("d4", 'P'); while (s.dg.game.moves.size < 3 && s.time < 90_000) s.step(200)
            assertEquals("$c", listOf("c2c3", "e5d4", "c3d4"), s.ucis().take(3)); assertEquals("$c", 0, s.count("ambush_spring", W)); assertTrue("$c", s.events.none { it.ply == 2 && it.e.id == Ev.BLUNDER_GUARD_FIRE })
        }
    }

    @Test fun nothingChangesInBattle() {
        val s = Sim(GameSetup(PlayerSetup(), PlayerSetup(PlayerKind.HUMAN), battle = true), dull, 3); s.step(3000); assertNull(s.dg.game.expecting); assertFalse(s.dg.game.pairs)
    }
}
