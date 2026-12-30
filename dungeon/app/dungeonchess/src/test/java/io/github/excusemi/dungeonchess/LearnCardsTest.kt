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
