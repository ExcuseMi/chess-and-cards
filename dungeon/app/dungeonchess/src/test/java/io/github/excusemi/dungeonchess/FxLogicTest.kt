package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.hand.CardInfo
import io.github.excusemi.dungeonchess.fx.hand.HandSync
import io.github.excusemi.dungeonchess.fx.hand.HandSync.Shown
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The choices behind the pictures and sounds, without a screen. */
class FxLogicTest {
    // ---- the hand
    @Test fun aTwinKeepsItsPlace() {
        // 0.3: two Seers, one under the finger and just played: the other was thrown out and dealt again 2 s later.
        val d = HandSync.diff(listOf(Shown(0, leaving = true, held = true), Shown(0), Shown(3)), listOf(0, 3))
        assertTrue(d.extra.isEmpty()); assertTrue(d.missing.isEmpty()); assertFalse(d.unsure)
        // The game's list still has the played card: nothing moves, look again after its show.
        val late = HandSync.diff(listOf(Shown(0, leaving = true), Shown(3)), listOf(0, 3))
        assertTrue(late.extra.isEmpty() && late.missing.isEmpty() && late.unsure)
        // A held twin yields to the one at rest when one really goes; a new card comes during the show.
        assertEquals(listOf(0), HandSync.diff(listOf(Shown(0, held = true), Shown(0)), listOf(0)).extra)
        assertEquals(listOf(7), HandSync.diff(listOf(Shown(0, leaving = true), Shown(3)), listOf(3, 7)).missing)
    }

    @Test fun everyCardHasAFace() {
        assertEquals(CardType.entries.map { it.id }, CardInfo.IDS.toList())
        for (c in CardType.entries) {
            assertTrue(c.id, File("src/main/res/drawable-nodpi/card_${c.id}.webp").isFile || c.now != c)
            assertNotNull(c.id, Sfx.of("card_effect_" + c.id))
        }
    }

    // ---- Maia's level
    @Test fun levels() {
        assertEquals(600, MaiaLevel.STEPS.first()); assertEquals(GameSetup.ELO_MAX, MaiaLevel.STEPS.last()); for ((a, b) in MaiaLevel.STEPS.zipWithNext()) assertEquals(100, b - a)
        assertEquals(700, MaiaLevel.step(600, 1)); assertNull(MaiaLevel.step(600, -1)); assertNull(MaiaLevel.step(GameSetup.ELO_MAX, 1)); assertEquals("the next animal", 800, MaiaLevel.step(700, 1)); assertEquals(1700, MaiaLevel.step(1800, -1))
        assertEquals("an old in-between level", 1200, MaiaLevel.step(1150, 1)); assertEquals(1100, MaiaLevel.step(1150, -1))
        assertEquals(listOf(listOf(600, 700), listOf(800, 900), listOf(1000, 1100), listOf(1200, 1300), listOf(1400, 1500), listOf(1600, 1700), listOf(1800, 1900), listOf(2000, 2100)), Boss.ALL.dropLast(1).map(MaiaLevel::of)); assertEquals(2200, MaiaLevel.of(Boss.ALL.last()).first())
        for (d in listOf("values", "values-nl")) MaiaLevel.STEPS.map(MaiaLevel::word).distinct().also { assertEquals(9, it.size) }.forEach { assertTrue(File("src/main/res/$d/cards_strings.xml").readText().contains("\"$it\"")) }
    }
}
