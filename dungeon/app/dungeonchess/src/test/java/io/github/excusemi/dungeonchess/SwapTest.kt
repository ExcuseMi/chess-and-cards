package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fire (V062): on each own turn one card for another, no gem. */
class SwapTest {
    private val w = PieceColor.WHITE
    private val r = Rules()
    private fun sim(seed: Int) = Sim(r.apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup(PlayerKind.HUMAN))), FallbackEngine(kotlin.random.Random(1)), seed, r)

    @Test fun aBurntCardGivesNoGem() {
        val h = Hand(Help(), r); h.add(CardType.ADVISOR); h.add(CardType.SHIELD); val gems = h.mana
        h.swap(0, CardType.SEER); assertEquals("in the place of the burnt one", listOf(CardType.SEER, CardType.SHIELD), h.cards); assertEquals(gems, h.mana)
    }

    @Test fun neverTheSameCardBack() {
        val d = Deck(r, false, kotlin.random.Random(3))
        for (old in CardType.entries) repeat(200) {
            val c = d.swap(old, listOf(old, CardType.SEER), emptySet(), { c -> c == old || c == CardType.MOAT }, { true })
            assertNotEquals(old, c); assertFalse(c.clockOnly)
        }
        // Payable first.
        repeat(100) { assertEquals(CardType.TREASURE_CHEST, d.swap(CardType.SPY, emptyList(), emptySet(), { true }, { it == CardType.TREASURE_CHEST })) }
    }

    @Test fun inWholeGames() {
        var n = 0
        for (seed in 1..6) {
            val s = sim(seed); s.run(80)
            for (side in PieceColor.entries) {
                val plies = s.events.filter { it.e.id == Ev.CARD_SWAP && it.e.side == side }.also { l -> for (e in l) { assertEquals(side, e.toMove); assertFalse(e.busy); assertNotEquals(e.e.data["card"], e.e.data["to"]) } }.map { it.ply / 2 }
                n += plies.size
                for ((a, b) in plies.zipWithNext()) assertTrue("$plies", b > a)
            }
        }
        assertTrue("$n swaps", n > 5)
    }

    @Test fun savedWithTheGame() {
        val s = two(); val h = s.dg.hands.getValue(w); assertFalse("not on the other's turn", s.dg.swapCard(PieceColor.BLACK, 0)); assertEquals("fire_turn", s.dg.fireWhy(PieceColor.BLACK)!!.key)
        assertTrue(s.dg.maySwap(w)); assertTrue(s.dg.swapCard(w, 0)); assertEquals("fire_one", s.dg.fireWhy(w)!!.key); val o = s.dg.saveState()
        val again = two(o); assertFalse("one a turn, also after closing the app", again.dg.maySwap(w)); assertEquals(h.cards, again.dg.hands.getValue(w).cards)
        // An old game with a countdown loads and may burn at once.
        o.getJSONObject("WHITE").apply { remove("burnt"); put("swapIn", 3); put("idleBurnt", 4) }; assertTrue(two(o).dg.maySwap(w))
    }
    private fun two(saved: org.json.JSONObject? = null) = Sim(NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(r, kotlin.random.Random(1)), FallbackEngine(kotlin.random.Random(1)), 3, latency = 100).also { if (saved != null) it.dg.restore(saved); it.step(2500) }


    /** Once a turn, and a take-back brings neither the fire nor another card. */
    @Test fun theFireAndUndo() {
        val s = two(); val h = s.dg.hands.getValue(w)
        fun go(a: String, b: String, p: Char) { s.board = s.without(s.board, a); s.step(600); val x = io.github.excusemi.evo.chesscore.BoardFen.expand(s.board)!!; x[io.github.excusemi.evo.chesscore.BoardFen.index(b)] = p; s.board = io.github.excusemi.evo.chesscore.BoardFen.compress(x); s.step(2500) }
        h.restore(listOf(CardType.SEER, CardType.SHIELD), 2); assertTrue(s.dg.swapCard(w, 0)); val now = h.cards.toList(); assertEquals(2, h.mana); assertFalse(CardType.SEER in now)
        assertFalse(s.dg.swapCard(w, 0)); go("h2", "h3", 'P'); s.dg.takeBackButton(1); s.step(300); s.board = s.dg.game.position.placement; s.step(1500); assertEquals("the same hand", now, h.cards); assertFalse(s.dg.maySwap(w)); assertEquals("no second gem", 2, h.mana)
        go("h2", "h3", 'P'); go("h7", "h6", 'p'); assertTrue("the next turn", s.dg.maySwap(w)); assertEquals("a gem at the start of it", 3, h.mana)
    }

    /** Four cards, three for two players; five from an old save are played off before a new one comes. */
    @Test fun theHandLimit() {
        val one = NewGame(help = HelpChoice.EQUAL).build(r); assertEquals(4, one.white.help.cap); assertEquals(4, one.black.help.cap); assertEquals(3, NewGame(two = true, help = HelpChoice.EQUAL).build(r).white.help.cap)
        val old = org.json.JSONObject(one.toJson().toString()).also { for (c in listOf("white", "black")) it.getJSONObject(c).put("cap", 5).put("startCards", 5) }
        GameSetup.parse(old.toString()).let { assertEquals(4, it.white.help.cap); assertEquals(4, it.white.help.startCards) }
        val five = listOf(CardType.SEER, CardType.SHIELD, CardType.MOAT, CardType.ADVISOR, CardType.STABLE_BOY)
        val h = Hand(one.white.help, r); h.restore(five, 5); assertEquals(five, h.cards); assertFalse(h.add(CardType.PITCHFORK)); h.play(0); assertFalse("four is full", h.add(CardType.PITCHFORK)); h.play(0); assertTrue(h.add(CardType.PITCHFORK))
        h.restore(five, 0); h.swap(0, null); assertEquals(4, h.cards.size)
    }
}
