package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.LyingItems
import io.github.excusemi.dungeonchess.fx.table.LyingItems.S
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** "The fox never disappeared after being used" (owner, 0.7.2): the fox of the game, and the row that shows it. */
class FoxTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    /** The row as the screen drives it: every change and every leap goes to it, and it is never drawn (covered). */
    private class Shown(val s: Sim) { val row = LyingItems(); var seen = 0
        fun look() { while (seen < s.events.size) { val e = s.events[seen++].e; if (e.id == "ambush_spring" && e.side == PieceColor.WHITE) row.spring(s.now()) }; row.set(s.dg.lying(PieceColor.WHITE), s.now()) }
        fun lies() = row.items.filter { it.lies }.map { it.l } }
    private fun Sim.go(v: Shown, ms: Long) { var t = 0L; while (t < ms) { step(100); t += 100; v.look(); assertEquals(dg.lying(W), v.lies()) } }
    private fun Sim.own(v: Shown, uci: String) { val m = dg.game.position.move(uci) ?: error("$uci in ${dg.game.position.fen}"); board = without(board, m.from); go(v, 600); board = m.placementAfter; go(v, 1400); if (dg.guardPrompt) { dg.keepMove(); go(v, 400) } }
    private fun Sim.back(v: Shown, plies: Int) { dg.takeBackButton(plies); go(v, 300); board = dg.game.position.placement; go(v, 400) }
    private fun Sim.fox(v: Shown) { val i = dg.hands.getValue(W).cards.indexOf(CardType.AMBUSH); assertTrue(dg.playCard(W, i)); go(v, 5000) }
    private fun sim(): Pair<Sim, Shown> { val s = Sim(two, FallbackEngine(Random(5)), 5, latency = 200); s.step(3000)
        s.dg.hands.getValue(W).restore(listOf(CardType.AMBUSH, CardType.AMBUSH), 5); s.dg.hands.getValue(B).restore(emptyList(), 1); s.step(400); return s to Shown(s) }
    /** Fox, 1.d4 e6 2.Nf3 Qg5: the queen can be taken, and it leaps. */
    private fun leapt(): Pair<Sim, Shown> { val (s, v) = sim(); s.fox(v); assertTrue(s.dg.foxAsleep(W))
        for (m in listOf("d2d4", "e7e6", "g1f3", "d8g5")) s.own(v, m); s.go(v, 3000); assertEquals(1, s.count("ambush_spring", W)); assertFalse(s.dg.foxAsleep(W)); return s to v }

    @Test fun goneAfterTheLeap() { for (m in listOf("f3g5", "a2a3")) { val (s, v) = leapt(); s.go(v, 3200); assertTrue(v.row.items.isEmpty()); s.own(v, m); s.go(v, 3200); assertTrue(m, v.row.items.isEmpty() && s.dg.lying(W).isEmpty()) } }

    @Test fun goneInAContinuedGame() { val (s, _) = leapt(); val t = Sim(two, FallbackEngine(Random(1)), 3); t.dg.restore(JSONObject(s.dg.saveState().toString())); t.step(3000); assertTrue(t.dg.lying(W).isEmpty()) }

    /** One turn back: it has leapt already. Before the leap: it waits again, although it has helped (as in 0.7.2). */
    @Test fun takenBack() {
        leapt().let { (s, v) -> s.own(v, "a2a3"); s.back(v, 1); s.go(v, 3200); assertTrue(s.dg.lying(W).isEmpty()) }
        leapt().let { (s, v) -> s.back(v, 1); s.go(v, 3200); assertEquals(CardType.AMBUSH, s.dg.lying(W).single().card); s.own(v, "d8e7"); s.go(v, 3200); assertTrue("asleep again", s.dg.foxAsleep(W)) }
    }

    /** A second fox is a new card in the row, also while the first one still leaps. */
    @Test fun aSecondFox() { val (s, v) = leapt(); s.go(v, 3200); s.dg.hands.getValue(W).gainMana(5); s.own(v, "f3g5"); s.own(v, "a7a6"); val n = s.count("card_play", W); s.fox(v); assertEquals(n + 1, s.count("card_play", W)); s.go(v, 3000); assertEquals(s.dg.lying(W), v.lies()) }

    /** The die says how long: at least 5 own turns after the one it was laid in, and at 20 the whole game. A move taken back gives its turn back, a saved game keeps it. */
    @Test fun itWaitsAsLongAsTheDieSays() {
        val quiet = listOf("a2a3", "a7a6", "h2h3", "h7h6", "a3a4", "a6a5", "h3h4", "h6h5", "b2b3", "b7b6", "g2g3", "g7g6", "c2c3", "c7c6", "f2f3", "f7f6")
        fun laid(roll: Int): Pair<Sim, Shown> { val (s, v) = sim(); s.nextRoll = roll; s.fox(v); return s to v }
        for ((roll, turns) in listOf(1 to 5, 5 to 5, 7 to 7)) { val (s, v) = laid(roll); assertEquals(turns, s.dg.lying(W).single().left); assertEquals(3, Rules().cost(CardType.AMBUSH))
            for ((n, m) in quiet.withIndex()) { val own = n / 2 + 1; s.own(v, m); val left = turns - (own - 1)
                assertEquals("$roll $m", left.coerceAtLeast(0), s.dg.lying(W).singleOrNull()?.left ?: 0); assertEquals(if (left <= 0) 1 else 0, s.count("fox_gone")) } }
        val (all, w) = laid(20); assertNull(all.dg.lying(W).single().left); for (m in quiet) all.own(w, m); assertTrue(all.dg.foxAsleep(W)); assertEquals(0, all.count("fox_gone"))
        val (b, x) = laid(6); for (m in quiet.take(4)) b.own(x, m); assertEquals(5, b.dg.lying(W).single().left); b.back(x, 2); assertEquals(6, b.dg.lying(W).single().left)
        for (m in quiet.drop(2).take(4)) b.own(x, m)
        val t = Sim(two, FallbackEngine(Random(1)), 3); t.dg.game.newGame(b.dg.saveFen); t.board = b.board; t.dg.restore(JSONObject(b.dg.saveState().toString())); t.step(3000); assertEquals(b.dg.lying(W), t.dg.lying(W)); assertEquals(4, t.dg.lying(W).single().left)
    }

    @Test fun theRowAlone() {
        val fox = DungeonGame.Lying(W, CardType.AMBUSH, null); val shield = DungeonGame.Lying(W, CardType.SHIELD, 3); val r = LyingItems()
        r.set(listOf(fox, shield), 0); assertTrue(r.spring(100)); r.set(listOf(shield), 100); assertEquals(listOf(S.SPRING, S.IN), r.items.map { it.s })
        // A new fox while the old one leaps: the old one goes on, and the new one is the next to leap.
        r.set(listOf(fox, shield), 1000); assertEquals(2, r.items.count { it.l.card == CardType.AMBUSH }); assertTrue(r.spring(1500)); assertEquals(2, r.items.count { it.s == S.SPRING }); assertFalse(r.spring(1600))
        r.set(listOf(shield), 3100); assertEquals(1, r.items.count { it.s == S.SPRING }); r.tidy(4500); assertEquals(listOf(shield), r.items.map { it.l })
        // Told to go before the leap is heard: it still leaps.
        val q = LyingItems(); q.set(listOf(fox), 0); q.set(emptyList(), 10); assertTrue(q.spring(20)); assertEquals(S.SPRING, q.items.single().s); q.tidy(3020); assertTrue(q.items.isEmpty())
    }
}
