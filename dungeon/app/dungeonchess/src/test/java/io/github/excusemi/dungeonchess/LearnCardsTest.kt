package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Tracker and Second Opinion (dungeon/LEARN-WHY.md 2 and 5): the rules, before they are in the deck. */
class LearnCardsTest {
    private val W = PieceColor.WHITE
    private fun kinds(fen: String) = Tracks.of(ChessPosition.fromFen(fen))

    @Test fun checkBeforeTakeBeforeAttack() {
        // The queen on d1: check on h5 is a check, also when it takes; other captures take; what nobody can punish and then wins attacks.
        val k = kinds("4k3/8/8/3p3r/8/8/8/3QK3 w - - 0 1")
        assertEquals(Tracks.Kind.CHECK, k["d1"]!!["h5"]); assertEquals(Tracks.Kind.TAKE, k["d1"]!!["d5"]); assertEquals(Tracks.Kind.CHECK, k["d1"]!!["a4"]); assertNull(k["d1"]!!["a1"])
        // A knight to c3 attacks the loose rook; to a3 it does nothing; a square where it would be taken is no attack.
        val n = kinds("4k3/8/8/1r6/8/8/8/1N2K3 w - - 0 1"); assertEquals(Tracks.Kind.ATTACK, n["b1"]!!["c3"])
        val taken = kinds("4k3/8/8/3r4/3p4/8/8/1N2K3 w - - 0 1"); assertNull(taken["b1"]?.get("c3"))
        assertFalse(Tracks.any(ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")))
    }

    /** Sees what stands and what can be taken next. */
    private val eyes = object : Engine { override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis { val me = position.sideToMove; val b = position.board
        val pawns = Tactics.material(b, me) + (0 until 64).maxOf { if (b[it] != ' ' && io.github.excusemi.evo.chesscore.pieceColor(b[it]) != me && b[it].lowercaseChar() != 'k') Tactics.exchange(b, it, me) else 0 }
        val e = (0.5f + pawns * 0.04f).coerceIn(0f, 1f); return Analysis(position.legalMoves.map { it to 1f }, floatArrayOf(1 - e, 0f, e)) } }
    private fun sim(card: CardType, fen: String): Sim { val r = Rules().let { it.copy(cardWeights = it.cardWeights + mapOf(CardType.TRACKER to 14, CardType.SECOND_OPINION to 14)) }
        val s = Sim(NewGame(two = true, help = HelpChoice.ALLIES, clock = false).build(r, Random(1)), eyes, 5, r, latency = 200)
        s.dg.game.newGame(fen); s.board = fen.substringBefore(' '); s.step(3000); s.dg.hands.getValue(W).restore(listOf(card, CardType.TREASURE_CHEST), 5); s.step(400); return s }
    private fun Sim.play(uci: String) { val m = dg.game.position.move(uci)!!; board = without(board, m.from); step(600); board = m.placementAfter; step(4000) }

    @Test fun trackerForOneTurn() {
        val s = sim(CardType.TRACKER, "4k3/8/8/3p3r/8/8/8/3QK3 w - - 0 1"); assertTrue(s.dg.playCard(W, 0)); s.step(5000)
        assertEquals(4, s.dg.hands.getValue(W).mana); assertEquals(Tracks.Kind.TAKE, s.dg.tracking!!.squares["d1"]!!["d5"]); s.play("e1e2"); assertNull(s.dg.tracking)
    }

    /** "Look again": back once, the gems stay spent, and the next move is just a move. */
    @Test fun lookAgainOnce() {
        val s = sim(CardType.SECOND_OPINION, "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); assertTrue(s.dg.playCard(W, 0)); s.step(5000); assertNotNull(s.dg.scales)
        val was = s.board; s.play("d1d5"); assertEquals(Advice.Verdict.AGAIN, s.dg.scales!!.verdict); assertTrue(s.dg.guardPrompt); assertEquals("weigh_again", s.dg.status.key)
        s.board = was; s.step(3000); assertNull(s.dg.scales); assertFalse(s.dg.guardPrompt); assertEquals(0, s.dg.pliesPlayed); assertEquals(3, s.dg.hands.getValue(W).mana); assertFalse(CardType.SECOND_OPINION in s.dg.hands.getValue(W).cards)
        s.play("d1d5"); assertFalse(s.dg.guardPrompt); assertEquals(PieceColor.BLACK, s.dg.sideToMove); assertEquals(1, s.count("weighed"))
    }

    /** "Look again", answered by hand as with the Crystal Ball: the same square plays it. */
    @Test fun lookAgainByHand() {
        val s = sim(CardType.SECOND_OPINION, "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); assertTrue(s.dg.playCard(W, 0)); s.step(5000); s.play("d1d5"); assertTrue(s.dg.guardPrompt); val stands = s.board
        s.board = s.without(stands, "d5"); s.step(400); s.board = stands; s.step(1500); assertTrue("a flicker", s.dg.guardPrompt)
        s.board = s.without(stands, "d5"); s.step(1000); s.board = stands; s.step(2000); assertFalse(s.dg.guardPrompt); assertEquals(PieceColor.BLACK, s.dg.sideToMove); assertEquals(1, s.dg.pliesPlayed)
    }

    /** The guard does not listen to the same square: there it would be a slip. */
    @Test fun theGuardWaitsForTheButton() {
        val g = sim(CardType.SHIELD, "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); assertTrue(g.dg.playCard(W, 0)); g.step(5000); g.play("d1d5"); assertTrue("${g.dg.status}", g.dg.guardPrompt); assertFalse(g.dg.trying)
        val b = g.board; g.board = g.without(b, "d5"); g.step(1000); g.board = b; g.step(3000); assertTrue(g.dg.guardPrompt)
    }

    /** Stockfish judges for the Shield: a bad move that loses no piece at once is seen, a piece given for more is not blamed, mate always; without it the count of the exchanges. */
    @Test fun theShieldAsksStockfish() {
        fun after(fen: String, uci: String, w: Map<String, Float>?, v: Int = 1, rest: Float = .6f): Sim { val s = sim(CardType.SHIELD, fen); s.calc = w?.let { m -> { p -> p.legalMoves.associate { it.uci to (m[it.uci] ?: rest) } } }
            if (v > 1) s.dg.hands.getValue(W).let { h -> h.make(CardType.SHIELD, v) }
            assertTrue(s.dg.playCard(W, 0)); s.step(5000); s.play(uci); return s }
        val open = "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"
        after(open, "d1d2", mapOf("d1d2" to .49f)).let { assertTrue(it.dg.guardPrompt); assertEquals("guard_worse_2", it.dg.status.key) }
        after(open, "d1d2", mapOf("d1d2" to .4f)).let { assertEquals("guard_worse_3", it.dg.status.key) }
        after(open, "d1d2", mapOf("d1d2" to .54f), 2).let { assertTrue("upgraded: small ones too", it.dg.guardPrompt); assertEquals("guard_worse_1", it.dg.status.key) }
        after(open, "d1d2", mapOf("d1d2" to .57f), 3).let { assertFalse(it.dg.guardPrompt) }
        // Far ahead: the chance hardly moves, but the queen goes.
        after(open, "d1d5", mapOf("d1d5" to .93f), rest = .98f).let { assertTrue(it.dg.guardPrompt); assertEquals("guard_grade_2", it.dg.status.key) }
        // Put back, another bad move: it speaks again; then a good one goes on.
        sim(CardType.SHIELD, open).let { s -> s.calc = { p -> p.legalMoves.associate { it.uci to (if (it.uci == "d1d2" || it.uci == "d1c1") .3f else .6f) } }; assertTrue(s.dg.playCard(W, 0)); s.step(5000); val was = s.board
            for (u in listOf("d1d2", "d1c1")) { s.play(u); assertTrue(u, s.dg.guardPrompt); s.board = was; s.step(3000); assertFalse(s.dg.guardPrompt); assertEquals(0, s.dg.pliesPlayed); assertFalse("the Shield stays on the table", CardType.SHIELD in s.dg.hands.getValue(W).cards); assertEquals(3, s.dg.hands.getValue(W).mana) }
            s.play("d1e2"); assertFalse(s.dg.guardPrompt); assertEquals(PieceColor.BLACK, s.dg.sideToMove) }
        after(open, "d1d2", mapOf("d1d2" to .52f)).let { assertFalse(it.dg.guardPrompt); assertEquals(PieceColor.BLACK, it.dg.sideToMove) }
        after(open, "d1d5", mapOf("d1d5" to .1f)).let { assertTrue(it.dg.guardPrompt); assertEquals("guard_grade_3", it.dg.status.key); assertEquals("guard_black", (it.dg.status.args[0] as Msg).key) }
        after(open, "d1d5", mapOf("d1d5" to .6f)).let { assertFalse("given for something better", it.dg.guardPrompt) }
        after(open, "d1d5", null).let { assertTrue("nobody to ask", it.dg.guardPrompt); assertEquals("guard_black", it.dg.status.key) }
        after("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", "g2g4", emptyMap<String, Float>()).let { assertTrue(it.dg.guardPrompt); assertEquals("guard_mate", it.dg.status.key) }
    }

    @Test fun goodGoesOn() {
        val s = sim(CardType.SECOND_OPINION, "4k3/8/8/3q4/8/8/8/3QK3 w - - 0 1"); assertTrue(s.dg.playCard(W, 0)); s.step(5000); s.play("d1d5")
        assertEquals("good", s.events.single { it.e.id == "weighed" }.e.data["verdict"]); assertFalse(s.dg.guardPrompt); assertEquals(PieceColor.BLACK, s.dg.sideToMove)
    }

    /** What the scales say stands on the card's own plate, with a green square, and the opponent waits until it is read. */
    @Test fun goodIsSeen() {
        val s = Sim(NewGame(two = false, help = HelpChoice.ALLIES, clock = false).build(Rules(), Random(1)), eyes, 5, Rules(), latency = 200)
        val fen = "4k3/8/8/3q4/8/8/8/3QK3 w - - 0 1"; s.dg.game.newGame(fen); s.board = fen.substringBefore(' '); s.step(3000)
        s.dg.hands.getValue(W).restore(listOf(CardType.SECOND_OPINION), 5); s.step(400); assertTrue(s.dg.playCard(W, 0)); s.step(5000)
        val m = s.dg.game.position.move("d1d5")!!; s.board = s.without(s.board, "d1"); s.step(600); s.board = m.placementAfter
        for (i in 1..60) { if (s.count("weighed") > 0) break; s.step(100) }
        assertEquals(1, s.count("weighed")); s.step(100); assertEquals("weigh_good", s.dg.task()!!.msg.key); assertEquals(CardType.SECOND_OPINION, s.dg.task()!!.card); assertEquals("nothing else lies over it", "none", s.dg.status.key)
        assertEquals(listOf("d5" to Colors.HINT_TO), s.dg.marks.map { it.to to it.color })
        s.step(3000); assertEquals("he waits", "weigh_good", s.dg.task()!!.msg.key); assertEquals(1, s.dg.pliesPlayed); assertNull(s.dg.expecting.takeIf { it })
        s.step(6000); assertNull(s.dg.task()?.takeIf { it.msg.key == "weigh_good" }); assertTrue("then he moves", s.dg.expecting || s.dg.pliesPlayed > 1)
    }

    private fun Sim.again() = Sim(NewGame(two = true, help = HelpChoice.ALLIES, clock = false).build(Rules(), Random(1)), eyes, 5, Rules(), latency = 200).also { n -> n.dg.game.newGame(dg.saveFen); n.dg.restore(org.json.JSONObject(dg.saveState().toString())); n.board = board; n.step(6000) }

    /** Left with the card on the table, and left at "look again": the same moment again, and nothing is weighed twice. */
    @Test fun weighedAfterLeaving() {
        val s = sim(CardType.SECOND_OPINION, "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); assertTrue(s.dg.playCard(W, 0)); s.step(5000); assertEquals("task_second_opinion", s.dg.task()!!.msg.key)
        val n = s.again(); assertEquals("task_second_opinion", n.dg.task()!!.msg.key); assertEquals(s.dg.hands.getValue(W).mana, n.dg.hands.getValue(W).mana); val was = n.board
        n.play("d1d5"); assertTrue(n.dg.guardPrompt); val m = n.again(); assertTrue(m.dg.guardPrompt); assertEquals("weigh_again", m.dg.status.key); assertEquals(CardType.SECOND_OPINION, m.dg.task()!!.card)
        m.board = was; m.step(3000); assertNull(m.dg.scales); assertFalse(m.dg.guardPrompt); assertEquals(0, m.dg.pliesPlayed); m.play("d1d5"); assertFalse(m.dg.guardPrompt); assertEquals(PieceColor.BLACK, m.dg.sideToMove)
    }

    /** Not beside the Shield, which watches the move already. */
    @Test fun notWithTheShield() {
        val s = sim(CardType.SHIELD, "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); assertTrue(s.dg.playCard(W, 0)); s.step(5000); assertEquals("no_use_second_opinion", s.dg.whyNot(W, CardType.SECOND_OPINION)?.key)
        val n = sim(CardType.SECOND_OPINION, "4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); assertTrue(n.dg.playCard(W, 0)); n.step(5000); assertEquals("no_use_scales", n.dg.whyNot(W, CardType.SHIELD)?.key)
    }

    /** In the deck of Card Chess, and only there. */
    @Test fun inTheDeck() { val r = Rules(); assertTrue(CardType.SECOND_OPINION in r.deck(battle = false, clock = false)); assertFalse(CardType.TRACKER in r.deck(battle = false, clock = false)); assertFalse(CardType.SECOND_OPINION in r.deck(battle = true, clock = false)) }
}
