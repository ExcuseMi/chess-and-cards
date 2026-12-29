package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.Feelings
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FeelingsTest {
    private val you = PieceColor.WHITE; private val her = PieceColor.BLACK
    private fun boss() = Feelings { it == her }
    private fun Feelings.see(id: String, side: PieceColor? = null, vararg d: Pair<String, Any?>) = of(GameEvent(id, side, d.toMap()))?.mood

    @Test fun reactsToWhatHappened() {
        assertEquals("think", boss().see(Ev.BOT_THINKING, her)); assertEquals("sly", boss().see(Ev.CARD_PLAY, her)); assertEquals("curious", boss().see(Ev.CARD_PLAY, you))
        assertEquals("angry", boss().see("capture_queen", you)); assertEquals("happy", boss().see("capture_queen", her)); assertEquals("laugh", boss().see(Ev.DICE_LAND, you, "roll" to 1))
        assertEquals("sad", boss().see(Ev.GAME_END, you))
        // She wins: friendly, no laugh.
        assertEquals("curious", boss().see(Ev.GAME_END, her))
    }

    /** A face must not give a chance or a danger away. */
    @Test fun givesNothingAway() {
        for (id in listOf("threat_sense", Ev.BLUNDER, Ev.EVAL_BIG_DROP, Ev.EVAL_SOFT_DROP, Ev.BLUNDER_GUARD_FIRE, "hint_shown", Ev.FORK, Ev.PIN)) for (s in listOf(you, her)) assertNull(id, boss().see(id, s))
    }

    @Test fun oneStrongOnePerThreeMoves() {
        val b = boss(); assertEquals("shock", b.see(Ev.CHECK, you)); repeat(5) { b.see(Ev.TURN_CHANGE) }
        assertNull(b.see(Ev.CHECK, you)); b.see(Ev.TURN_CHANGE); assertEquals("shock", b.see(Ev.CHECK, you))
    }

    @Test fun everyFaceHasAPicture() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/fx/table/Feelings.kt").readText()
        val moods = Regex("Mood\\(\"([a-z]+)\"").findAll(src).map { it.groupValues[1] }.toSet() + setOf("sleepy", "respect", "curious", "shock", "happy")
        assertTrue(moods.size > 8); for (m in moods) assertTrue(m, File("src/main/res/drawable-nodpi/boss_rat_$m.webp").exists())
    }
}
