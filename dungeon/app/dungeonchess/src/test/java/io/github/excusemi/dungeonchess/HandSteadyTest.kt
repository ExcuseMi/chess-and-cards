package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Over whole games a card leaves the hand only because it was played or swapped by the player: the game never takes one away for a moment. */
class HandSteadyTest {
    @Test fun aCardOnlyLeavesWhenPlayed() {
        val dull = FallbackEngine(kotlin.random.Random(1))
        var played = 0; var flips = 0; var calm = 0; var odd = 0; var moves = 0
        for (seed in 1..6) for (two in listOf(true, false)) {
            val r = Rules()
            val s = Sim(r.apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup(if (two) PlayerKind.HUMAN else PlayerKind.MAIA))), dull, seed, r).run(80)
            val gone = s.handChanges.flatMap { it.gone }
            for (c in s.handChanges) assertTrue("one at a time: ${c.gone}", c.gone.size <= 1)
            // (A played card may be replaced by a new one of the same kind in the same change, so "at most".)
            val plays = s.events.filter { it.e.id == Ev.CARD_PLAY }.map { it.e.data["card"].toString() }.toMutableList()
            plays += s.events.filter { it.e.id == Ev.CARD_SWAP }.map { it.e.data["card"].toString() }
            // Fire Dragon: a card of the other burns or changes hands.
            plays += s.events.filter { it.e.id == "dragon_burn" || it.e.id == "dragon_steal" }.map { it.e.data["card"].toString() }
            for (k in gone.toSet()) assertTrue("seed $seed two=$two: $k gone ${gone.count { it == k }}, played $plays", gone.count { it == k } <= plays.count { it.equals(k.id, true) || it.equals(k.name, true) })
            played += plays.size; flips += s.greyFlips; calm += s.greyCalm; odd += s.greyOdd; moves += s.dg.game.moves.size
        }
        // Every one of these was a sudden switch in 0.4; now it fades in a third of a second.
        println("grey changes in $moves moves: $flips as in 0.4, $calm now")
        assertTrue("$played played", played > 40); assertEquals("grey changes out of the blue", 0, odd)
    }
}
