package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Card Chess from 0.15.4 on: the Shield in the hand (owner, 12-29), a card every 2 moves and a gem every turn (owner, 01-02; the numbers of rules.json). */
class StartTest {
    private val w = PieceColor.WHITE; private val b = PieceColor.BLACK
    private val r = Rules.parse(java.io.File("src/main/assets/rules.json").readText()); private val before = Rules()
    private val two = NewGame(help = HelpChoice.ALLIES, two = true).build(r, Random(1))
    private val old = NewGame(help = HelpChoice.ALLIES, two = true).build(before, Random(1))
    private val line = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "d2d3", "d7d6", "e1g1", "g8f6", "c2c3", "e8g8", "f1e1", "a7a6", "a2a3", "h7h6", "h2h3", "c5a7", "c4b3", "f8e8")
    private fun sim(set: GameSetup, first: Boolean? = null) = Sim(set, FallbackEngine(Random(1)), 3, r, latency = 100).also { it.dg.startHandFixed = first; it.step(3000) }
    private fun Sim.move(uci: String) { val m = dg.game.options.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(5000) }
    private fun Sim.play(n: Int) = line.take(n).forEach { move(it) }
    private fun Sim.came(c: PieceColor) = events.filter { it.e.side == c && it.e.id in listOf(Ev.CARD_DRAW, Ev.CARD_DRAW_RARE, Ev.CARD_DRAW_EPIC, Ev.DEAL) }.map { it.ply / 2 to it.e.data["card"] as String }
    private fun Sim.again(set: GameSetup, change: (JSONObject) -> Unit = {}): Sim { val st = JSONObject(dg.saveState().toString()).also(change); val fen = dg.saveFen; val have = board
        return Sim(set, FallbackEngine(Random(1)), 3, r, latency = 100).also { n -> n.dg.game.newGame(fen); n.dg.restore(st); n.board = have; n.step(6000) } }

    @Test fun theRulesFile() {
        val h = r.alliesLots; assertEquals(listOf(1, 1, 2, 6, 2), listOf(h.startCards, h.manaStart, h.drawEvery, h.earlyUntil, h.earlyEvery)); assertEquals("a gem every turn", emptyList<Int>(), h.turnGems)
        assertEquals((1..13).filter { it in setOf(2, 4, 6, 8, 10, 12) }, (1..13).filter(h::due)); assertEquals(CardType.SHIELD, r.firstCards.single()); assertEquals(CardType.SHIELD, r.firstGames.first())
        // Battle and Classic are what they were.
        assertEquals(before.battleHelp, r.battleHelp); assertEquals(before.battleBotHelp, r.battleBotHelp)
        for (s in listOf(two, NewGame(help = HelpChoice.ALLIES).build(r, Random(1)))) assertEquals(s, GameSetup.parse(s.toJson().toString()))
    }

    @Test fun cardsAndGemsOfTheFirstMoves() {
        val s = sim(two); val h = s.dg.hands
        assertEquals(listOf(CardType.SHIELD), h.getValue(w).cards.toList()); assertEquals(listOf(CardType.SHIELD), h.getValue(b).cards.toList()); assertEquals(1 to 1, h.getValue(w).cards.size to h.getValue(w).mana); assertEquals(2, s.dg.nextCard(w)); assertEquals(2, s.dg.nextCard(b))
        val gems = ArrayList<Int>(); val next = ArrayList<Int?>()
        for ((i, m) in line.withIndex()) { s.move(m); if (i % 2 == 1) { gems += h.getValue(w).mana; next += s.dg.nextCard(w) } }
        assertEquals(listOf(2, 3, 4, 5, 5, 5, 5, 5, 5, 5), gems); assertEquals(listOf(1, 2, 1, 2, 1, 2, 1, 2, 1, 2), next)
        for (c in PieceColor.entries) { assertEquals("$c: three is a full hand with two players", listOf(0, 2, 4), s.came(c).map { it.first }); assertEquals(CardType.SHIELD.id, s.came(c).first().second) }
    }

    /** One player has room for four: the Shield, and a card in turns 3, 5 and 7 (the start of a turn comes right after the answer to the move before). */
    @Test fun turnsThreeFiveSeven() {
        val s = Sim(NewGame(help = HelpChoice.ALLIES).build(r, Random(1)), FallbackEngine(Random(2)), 2, r, latency = 50); s.dg.startHandFixed = true; s.run(16)
        val c = s.came(w); assertEquals(0 to "shield", c.first()); val pace = c.map { it.first }.filter { it in listOf(2, 4, 6) }; assertTrue("$c", pace.containsAll(listOf(2, 4))); assertEquals("ambush", c[1].second)
    }

    /** One player: the same, and the computer has none. */
    @Test fun alone() {
        for (seed in 1..8) {
            val s = Sim(NewGame(help = HelpChoice.ALLIES, side = if (seed % 2 == 0) Side.BLACK else Side.WHITE).build(r, Random(1)), FallbackEngine(Random(seed)), seed, r, latency = 50).run(120); val me = PieceColor.entries.first { !s.dg.isBot(it) }
            val c = s.came(me); assertEquals("shield", c.first().second); assertEquals(0, s.came(me.opposite).size)
            // One for a danger she found herself comes on top, right after her move; later also a card from the fire or the help for who is far behind.
            val earned = s.events.count { it.e.id == Ev.CARD_EARNED_FOUND && it.ply / 2 <= 6 }; val start = c.filter { it.first <= 6 }
            assertTrue("two in one turn $c", start.size - start.map { it.first }.distinct().size <= earned)
        }
    }

    @Test fun theFirstGamesTeachThemOneByOne() {
        val s = sim(two, true); s.play(12); assertEquals(listOf("shield", "ambush", "advisor"), s.came(w).map { it.second })
        // A full hand gets none; the next one is still the fourth of the list.
        s.dg.hands.getValue(w).lose(CardType.SHIELD); line.drop(12).take(6).forEach { s.move(it) }; assertEquals(listOf("shield", "ambush", "advisor", "marching_orders"), s.came(w).map { it.second })
    }

    /** The pace counts moves. A move taken back keeps its card, and playing it again brings no second one. */
    @Test fun takenBack() {
        val s = sim(two); s.play(4); assertEquals(2, s.dg.hands.getValue(w).cards.size); val gems = s.dg.hands.getValue(w).mana
        s.dg.takeBackButton(2); s.step(300); s.board = s.dg.game.position.placement; s.step(2500); assertEquals(1, s.dg.ownMoves(w))
        assertEquals(2, s.dg.hands.getValue(w).cards.size); assertEquals(3, s.dg.nextCard(w))
        line.subList(s.dg.game.moves.size, 4).forEach { s.move(it) }; assertEquals(2, s.dg.hands.getValue(w).cards.size); assertEquals(gems, s.dg.hands.getValue(w).mana); assertEquals(2, s.dg.nextCard(w))
    }

    @Test fun leftAndContinued() {
        for (cut in listOf(1, 2, 3, 4, 5, 8, 12)) {
            val a = sim(two, true); a.play(cut); val n = a.again(two); val rest = line.drop(cut)
            for (c in PieceColor.entries) { assertEquals("$cut", a.dg.nextCard(c), n.dg.nextCard(c)); assertEquals("$cut", a.dg.hands.getValue(c).mana, n.dg.hands.getValue(c).mana) }
            for (s in listOf(a, n)) rest.take(18 - cut).forEach { s.move(it) }
            for (c in PieceColor.entries) assertEquals("$cut $c", a.dg.hands.getValue(c).let { it.cards.toList() to it.mana }, n.dg.hands.getValue(c).let { it.cards.toList() to it.mana })
        }
    }

    /** A game from before the update: its hand stays, every third move a card, and no Shield out of turn. The next one is new. */
    @Test fun fromBeforeTheUpdate() {
        fun strip(s: String) = JSONObject(s).also { for (c in listOf("white", "black")) it.getJSONObject(c).apply { remove("earlyUntil"); remove("earlyEvery"); remove("turnGems") } }
        val set = GameSetup.parse(strip(old.toJson().toString()).toString()); assertEquals(0, set.white.help.earlyUntil); assertEquals(3, set.white.help.startCards)
        val a = Sim(set, FallbackEngine(Random(1)), 3, r, latency = 100); a.step(3000); a.play(2); val hand = a.dg.hands.getValue(w).cards.toList(); assertEquals(3, hand.size)
        val n = a.again(set) { for (c in listOf("WHITE", "BLACK")) it.getJSONObject(c).remove("ahead") }
        assertEquals(hand, n.dg.hands.getValue(w).cards.toList()); assertEquals(2, n.dg.nextCard(w)); val gems = n.dg.hands.getValue(w).mana
        line.subList(2, 4).forEach { n.move(it) }; assertEquals(gems + 1, n.dg.hands.getValue(w).mana); assertEquals(0, n.came(w).count { it.second !in hand.map { c -> c.id } })
        assertEquals(r.alliesLots.startCards, set.offered(r).white.help.startCards); assertSame(two, two.offered(r))
    }

    @Test fun onlyOneHasCards() {
        val s = sim(NewGame(help = HelpChoice.ALLIES, two = true, amount2 = Amount.NONE).build(r, Random(1))); s.play(12); val with = PieceColor.entries.single { s.dg.hands.getValue(it).enabled }
        assertEquals(listOf(0, 2, 4), s.came(with).map { it.first }); assertEquals(0, s.came(with.opposite).size); assertNull(s.dg.nextCard(with.opposite)); assertEquals(2, s.dg.nextCard(with))
    }

    /** The first adventure: nothing about cards before there is one. */
    @Test fun theFirstAdventure() {
        val said = ArrayList<Pair<Int, String>>(); val s = Sim(NewGame(help = HelpChoice.ALLIES).build(r, Random(1)), FallbackEngine(Random(4)), 4, r, latency = 50)
        s.dg.firstRun = DungeonGame.FirstRun(w, false); s.dg.onFirstLine = { k, _ -> said += s.dg.ownMoves(w) to k }; s.run(40)
        assertTrue("$said", said.none { it.second == "cards" }); assertEquals("$said", 1, said.first { it.second == "card" }.first); assertTrue("$said", said.none { it.second in listOf("drag", "throw", "tip") && it.first < 1 })
        assertEquals("shield", s.came(w).first().second); val turns = s.came(w).map { it.first }
        assertTrue("one for a danger found comes on top", turns.size - turns.distinct().size <= s.events.count { it.e.id == Ev.CARD_EARNED_FOUND && it.e.side == w })
    }
}
