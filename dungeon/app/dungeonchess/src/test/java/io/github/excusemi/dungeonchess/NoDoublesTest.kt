package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Never two of the same card in one hand, whatever way a card comes (owner, after 0.4.1). */
class NoDoublesTest {
    private val r = Rules()

    @Test fun theDeckNeverGivesAHeldOrJustPlayedCard() {
        for (clock in listOf(true, false)) for (seed in 1..40) {
            val rnd = kotlin.random.Random(seed); val d = Deck(r, clock, rnd)
            val all = r.deck(false, clock)
            repeat(200) {
                val have = all.shuffled(rnd).take(rnd.nextInt(6)); val gone = all.filter { it !in have }.shuffled(rnd).take(rnd.nextInt(3)).toSet(); val good = all.filter { rnd.nextInt(3) == 0 }.toSet()
                val c = d.draw(have, gone, { rnd.nextBoolean() }, positions = 0) { it in good }
                assertFalse("$c in $have", c in have); assertTrue(c !in gone); assertTrue(clock || !c.clockOnly)
                // A useful one when there is one, and nothing useful left is no reason for a double.
                if (good.any { it !in have && it !in gone }) assertTrue("$c not in $good", c in good)
                if (have.isNotEmpty()) { val n = d.swap(have[0], have, gone, { it in good }, { rnd.nextBoolean() }); assertFalse(n in have) }
            }
            // The one that just left comes back only when nothing else is there.
            val last = all.last(); assertEquals(last, d.draw(all - last, setOf(last)))
        }
    }

    /** Whole games in every help preset, with and without a clock: start hand, turn draws, earned, parked, loot, swap, favour. */
    @Test fun wholeGames() {
        var draws = 0; var parked = 0; var swaps = 0
        for (preset in Preset.entries) for (clock in listOf(true, false)) for (fixed in listOf(true, false)) for (seed in 1..3) {
            val setup = GameSetup(PlayerSetup(), PlayerSetup(if (seed == 2) PlayerKind.MAIA else PlayerKind.HUMAN), clock = clock, clockMinutes = 60)
            val s = Sim(r.apply(preset, setup), FallbackEngine(kotlin.random.Random(seed)), seed, r); s.dg.startHandFixed = fixed
            val name = "$preset clock=$clock fixed=$fixed seed=$seed"
            // Saving gems: the hand fills up and the waiting card is used too.
            s.saves = seed == 3; if (seed == 3) s.hoards = 30
            s.onStep = { for (c in PieceColor.entries) s.dg.hands.getValue(c).held.let { h -> if (h.toSet().size != h.size) error("$name $c holds $h") }; if (PieceColor.entries.any { s.dg.hands.getValue(it).next != null }) parked++ }
            s.run(80); assertEquals(name, 0, s.doubles)
            for (side in PieceColor.entries) {
                var played: Any? = null; var swapped: Any? = null
                for (e in s.events.map { it.e }.filter { it.side == side }) {
                    val new = when (e.id) { Ev.CARD_DRAW, Ev.CARD_DRAW_RARE, Ev.CARD_DRAW_EPIC -> e.data["card"]; Ev.CARD_SWAP -> e.data["to"]; else -> null }
                    if (new != null) { draws++; assertTrue("$name: $new right after it left", new != played && new != swapped) }
                    if (e.id == Ev.CARD_SWAP) swaps++
                    if (e.id == Ev.CARD_PLAY) played = e.data["card"] else if (e.id == Ev.CARD_SWAP) swapped = e.data["card"]
                }
            }
        }
        assertTrue("$draws draws, $parked parked, $swaps swaps", draws > 100 && parked > 0 && swaps > 5)
    }

    /** A 0.4.1 game with doubles: one of each is left (0.6.2). */
    @Test fun anOldSavedGameKeepsItsHand() {
        val setup = r.apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup(PlayerKind.HUMAN)))
        val first = Sim(setup, FallbackEngine(kotlin.random.Random(1)), 1, r).run(6); val old = first.dg.saveState()
        // Left between the move and the card of the new turn: that card is still to come, there and after leaving.
        val white = old.getJSONObject("WHITE"); assertEquals(listOf(3, 0), listOf(white.getInt("moves"), white.getInt("drew")))
        val had = first.dg.hands.getValue(PieceColor.WHITE).cards.size; first.step(3000); assertEquals(had + 1, first.dg.hands.getValue(PieceColor.WHITE).cards.size)
        for (c in PieceColor.entries) old.getJSONObject(c.name).apply { put("cards", "advisor,advisor,shield"); remove("swapIn"); remove("gone"); remove("drew") }
        val s = Sim(setup, FallbackEngine(kotlin.random.Random(1)), 1, r); s.dg.restore(old); s.step(3000)
        for (c in PieceColor.entries) assertEquals(listOf(CardType.ADVISOR, CardType.SHIELD), s.dg.hands.getValue(c).cards)
        s.run(40)
        for (c in PieceColor.entries) for (k in CardType.entries) assertTrue(s.dg.hands.getValue(c).cards.count { it == k } <= 1)
    }
}
