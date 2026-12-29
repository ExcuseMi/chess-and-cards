package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Payday (0.14): for three turns every piece you take pays gems. */
class PaydayTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK; private val PAY = CardType.PAYDAY
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    private fun table(fen: String, gems: Int, side: PieceColor = W): Sim = Sim(two, FallbackEngine(Random(1)), 3, latency = 100).also { it.dg.game.newGame(fen); it.board = it.dg.game.position.placement; it.step(2500); it.dg.hands.getValue(side).restore(listOf(PAY), gems) }
    private fun Sim.go(uci: String) { val m = dg.game.position.legalMoves.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(2500); if (dg.guardPrompt) { dg.keepMove(); step(600) } }
    private fun Sim.gems(c: PieceColor = W) = dg.hands.getValue(c).mana
    private fun Sim.pay(c: PieceColor = W) { assertTrue(dg.playCard(c, dg.hands.getValue(c).cards.indexOf(PAY))); step(3000) }
    private fun Sim.left(c: PieceColor = W) = dg.lying(c).firstOrNull { it.card == PAY }?.left
    private fun Sim.back(n: Int) { dg.takeBackButton(n); step(300); board = dg.game.position.placement; step(1500) }
    private fun Sim.paid() = events.filter { it.e.id == "payday_gem" }.map { it.e.data["gems"] }

    @Test fun whatEachPieceIsWorth() {
        for ((p, n) in listOf('p' to 1, 'n' to 2, 'b' to 2, 'r' to 3, 'q' to 3)) {
            val s = table("7k/8/8/3${p}4/4P3/8/8/K7 w - - 0 1", 1); s.pay(); assertEquals(0, s.gems()); assertEquals(3, s.left())
            s.go("e4d5"); assertEquals("$p", n, s.gems()); assertEquals(listOf<Any?>(n), s.paid()); assertEquals(2, s.left())
        }
    }
    @Test fun enPassantIsAPawnAndAPromotedPieceIsWhatItIs() {
        val s = table("7k/8/8/3pP3/8/8/8/K7 w - d6 0 1", 1); s.pay(); s.go("e5d6"); assertEquals(1, s.gems())
        val t = table("8/6k1/8/8/8/8/1p6/R3K3 b - - 0 1", 1); t.go("b2b1q"); assertEquals("the queen stands there", 'q', t.dg.game.position.board[BoardFen.index("b1")])
        val g = t.gems(); t.pay(); t.go("a1b1"); assertEquals(minOf(5, g - 1 + 3), t.gems())
    }
    @Test fun neverAboveTheMaximum() {
        val s = table("7k/8/8/3q4/4P3/8/8/K7 w - - 0 1", 5); s.pay(); assertEquals(4, s.gems()); s.go("e4d5"); assertEquals(5, s.gems()); assertEquals("only what fits", listOf<Any?>(1), s.paid())
        val t = table("7k/8/8/3q4/4P3/8/8/K7 w - - 0 1", 5); t.pay(); t.dg.hands.getValue(W).gainMana(1); t.go("e4d5"); assertEquals(5, t.gems()); assertTrue(t.paid().isEmpty()); assertEquals("payday_full", t.dg.note?.msg?.key)
    }
    @Test fun threeTurnsAndOnlyYours() {
        val s = table("4k3/p6p/8/8/8/8/P6P/4K3 w - - 0 1", 3); s.pay(); assertEquals("one at a time", "no_use_payday", s.dg.whyNot(W, PAY)!!.key); assertEquals("task_payday", s.dg.task()!!.msg.key)
        assertTrue("no lights", s.dg.marks.isEmpty()); assertNull(s.left(B))
        s.go("a2a3"); assertEquals(2, s.left()); s.go("a7a6"); s.go("a3a4"); assertEquals(1, s.left()); s.go("a6a5"); assertEquals("task_payday_one", s.dg.task()!!.msg.key); s.go("h2h3"); assertNull(s.left()); s.go("h7h6"); assertNull(s.dg.whyNot(W, PAY))
        // The fourth turn pays nothing.
        val t = table("4k3/8/8/2p5/8/1P6/8/4K3 w - - 0 1", 1); t.pay(); t.go("b3b4"); t.go("e8e7"); t.go("e1e2"); t.go("e7e8"); t.go("e2e1"); t.go("e8e7"); t.go("b4c5"); assertTrue(t.paid().isEmpty())
    }
    @Test fun takeBackGivesEverythingBack() {
        val f = "4k3/8/8/3r4/4P3/8/8/4K3 w - - 0 1"
        // One move back, with the card of that turn.
        val s = table(f, 2); s.pay(); s.go("e4d5"); assertEquals(4, s.gems()); s.back(1); assertEquals(2, s.gems()); assertNull(s.left()); assertTrue(PAY in s.dg.hands.getValue(W).cards)
        s.pay(); assertEquals(3, s.left()); s.go("e4d5"); assertEquals("and once more, the same", 4, s.gems()); assertEquals(2, s.left())
        // The card was played a turn earlier: it stays, the gems and the turn go.
        val t = table(f, 2); t.pay(); t.go("e1e2"); t.go("e8e7"); val g = t.gems(); t.go("e4d5"); assertEquals(minOf(5, g + 3), t.gems()); t.back(1); assertEquals(g, t.gems()); assertEquals(2, t.left())
        t.go("e4d5"); assertEquals(1, t.left()); t.go("e7e8"); assertEquals(5, t.gems())
        // Also when the gem of the next turn had no room because of them.
        t.back(2); assertEquals(g, t.gems()); assertEquals(2, t.left()); t.go("e2e1"); t.go("e7e8"); assertEquals(g + 1, t.gems())
    }
    @Test fun twoPlayersEachTheirOwn() {
        val s = table("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", 1); s.dg.hands.getValue(B).restore(listOf(PAY), 1); s.pay(); s.go("e1e2"); val b = s.gems(B); s.pay(B); assertEquals(3, s.left(B)); assertEquals(2, s.left())
        s.go("d5e4"); assertEquals(b, s.gems(B)); assertEquals(2, s.left(B)); assertEquals("hers does not touch mine", 2, s.left()); assertEquals(listOf(B), s.events.filter { it.e.id == "payday_gem" }.map { it.e.side })
        assertTrue(PAY in Rules().deck(false, false, people = true)); assertFalse(PAY in Rules().deck(true, false)); assertFalse(PAY.isMove)
    }
    @Test fun survivesClosingTheApp() {
        val s = table("4k3/8/8/3rp3/3PP3/8/8/4K3 w - - 0 1", 1); s.pay(); s.go("d4e5"); s.go("d5d8"); val g = s.gems()
        val b = Sim(two, FallbackEngine(Random(1)), 5, latency = 100); b.dg.game.newGame(s.dg.game.position.fen); b.dg.restore(org.json.JSONObject(s.dg.saveState().toString())); b.board = s.board; b.step(2500)
        assertEquals(2, b.left()); assertEquals(g, b.gems()); b.go("e1e2"); b.go("d8d5"); b.go("e4d5"); assertEquals(5, b.gems()); assertNull(b.left()); assertEquals("payday_done", b.dg.note?.msg?.key)
    }
    @Test fun theComputerWaitsForSomethingToTake() {
        val v = BotView(listOf(PAY), true, 0.5f, 0.5f, 0, false, false, false, null); assertNull(BotPolicy.choose(v)); assertEquals(PAY, BotPolicy.choose(v.copy(useful = setOf(PAY))))
        var played = 0; var gems = 0
        for (seed in 1..24) {
            val s = Sim(NewGame(help = HelpChoice.EQUAL, side = Side.BLACK).build(Rules()), FallbackEngine(Random(seed)), seed, Rules().let { it.copy(cardWeights = it.cardWeights + (PAY to 200)) }).run(60)
            played += s.events.count { it.e.id == Ev.CARD_PLAY && it.e.side == W && it.e.data["card"] == PAY.id }; gems += s.events.count { it.e.id == "payday_gem" && it.e.side == W }
        }
        assertTrue("$played $gems", played > 5 && gems > 0)
    }
    @Test fun thePriceIsTheSameEverywhere() { val r = Rules(); assertEquals(1, r.cost(PAY)); assertEquals(3, r.payTurns); assertEquals(3, Rules.parse(java.io.File("src/main/assets/rules.json").readText()).payTurns) }
}
