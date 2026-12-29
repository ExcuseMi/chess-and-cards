package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** The Shield rolls for how long it lasts (the numbers of rules.json). */
class ShieldDieTest {
    private val w = PieceColor.WHITE
    private val r = Rules.parse(java.io.File("src/main/assets/rules.json").readText())
    private val two = NewGame(help = HelpChoice.ALLIES, two = true).build(r, Random(1))
    private fun sim(set: GameSetup = two) = Sim(set, FallbackEngine(Random(1)), 3, r, latency = 100).also { it.step(3000); hold(it) }
    private fun hold(s: Sim) = s.dg.hands.getValue(w).restore(listOf(CardType.SHIELD), 5)
    private fun Sim.roll(n: Int?) { nextRoll = n; assertTrue(dg.playCard(w, 0)); step(6000) }
    private fun Sim.move(uci: String) { val m = dg.game.options.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(5000) }
    private fun Sim.left() = dg.lying(w).firstOrNull { it.card == CardType.SHIELD }?.left
    private fun Sim.again() = Sim(two, FallbackEngine(Random(1)), 3, r, latency = 100).also { n -> n.dg.game.newGame(dg.saveFen); n.dg.restore(org.json.JSONObject(dg.saveState().toString())); n.board = board; n.step(6000) }

    @Test fun howLong() {
        assertEquals(2, r.cost(CardType.SHIELD))
        for ((n, turns) in listOf(1 to 3, 9 to 3, 10 to 4, 15 to 4, 16 to 5, 19 to 5, 20 to 8)) {
            val s = sim(); s.roll(n); assertEquals("$n", turns, s.dg.shieldTurns(w)); assertEquals("$n", turns, s.left()); assertEquals(Msg("roll_shield", turns), s.lastOutcome); assertEquals(3, s.dg.hands.getValue(w).mana)
            assertTrue(s.dg.hands.getValue(w).cards.isEmpty())
        }
    }

    @Test fun itCountsDown() {
        val s = sim(); s.roll(12); val seen = ArrayList<Int?>()
        for (m in listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "d2d3", "d7d6")) { s.move(m); seen += s.left() }
        assertEquals(listOf(3, 3, 2, 2, 1, 1, null, null), seen)
    }

    /** A second one waits until the first is over: grey, with the reason, and it costs nothing. */
    @Test fun notWhileOneRuns() {
        val s = sim(); s.roll(2); s.move("e2e4"); s.move("e7e5"); hold(s); assertEquals("no_use_shield", s.dg.whyNot(w, CardType.SHIELD)?.key); assertFalse(s.dg.playCard(w, 0)); assertEquals(5, s.dg.hands.getValue(w).mana); assertEquals(2, s.left())
        for (m in listOf("g1f3", "b8c6", "f1c4", "f8c5")) s.move(m); assertNull(s.left()); hold(s); assertNull(s.dg.whyNot(w, CardType.SHIELD)); s.roll(17); assertEquals(5, s.left())
    }

    /** Taken back and played again: the same number. Taken back to before it: gone, with its gems. */
    @Test fun takenBackAndLeft() {
        val s = sim(); s.roll(20); s.move("e2e4"); s.move("e7e5"); assertEquals(7, s.left()); assertEquals(7, s.again().left())
        s.dg.takeBackButton(2); s.step(300); s.board = s.dg.game.position.placement; s.step(3000)
        if (s.left() == null) { assertEquals(listOf(CardType.SHIELD), s.dg.hands.getValue(w).cards); s.roll(1) }; assertEquals(8, s.left())
        // Killed while the die is in the air: the card and its gems are back.
        val t = sim(); t.nextRoll = 20; assertTrue(t.dg.playCard(w, 0)); t.step(1500); assertNull(t.left())
        val n = t.again(); assertNull(n.left()); assertEquals(5, n.dg.hands.getValue(w).mana); assertEquals(listOf(CardType.SHIELD), n.dg.hands.getValue(w).cards)
    }

    /** The other rules file, and the computer: always the same. */
    @Test fun withoutTheDie() {
        val s = Sim(two, FallbackEngine(Random(1)), 3, Rules(), latency = 100).also { it.step(3000); hold(it) }; s.roll(null); assertEquals(3, s.left()); assertEquals(0, s.rolls[w])
        val bot = GameSetup(PlayerSetup(PlayerKind.MAIA, 600, Help(ThreatHelp.OFF, cards = true, startCards = 0, manaStart = 5, manaMax = 6, drawEvery = 0, earning = false)), PlayerSetup(help = Help(ThreatHelp.OFF, cards = false)), preset = null)
        val m = Sim(bot, FallbackEngine(Random(1)), 3, r, latency = 100); m.dg.forcedHand = listOf(CardType.SHIELD); m.dg.botDemo = true; var most = 0; repeat(60) { m.step(200); most = maxOf(most, m.dg.shieldTurns(w)) }
        assertEquals("shield", m.events.single { it.e.id == Ev.BOT_CARD_PLAY }.e.data["card"]); assertEquals(0, m.rolls[w]); assertEquals(3, most)
    }
}
