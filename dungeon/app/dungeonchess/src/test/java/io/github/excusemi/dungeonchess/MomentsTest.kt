package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.Moments
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One moment per move: one event leads, the others stay silent. */
class MomentsTest {
    private fun e(id: String) = GameEvent(id, PieceColor.WHITE)

    @Test fun captureCheckBlunderAndMissionGiveOneMoment() {
        val m = Moments(); m.begin(1000)
        assertFalse("the piece in the hand is heard at once", m.offer(e(Ev.PLACE)))
        for (id in listOf("capture_queen", Ev.CAPTURE_SACRIFICE, Ev.FIRST_BLOOD, Ev.CHECK, Ev.MISSION_DONE, "mana_gain")) assertTrue(id, m.offer(e(id)))
        assertFalse("waits for the engine", m.due(1300))
        assertTrue(m.offer(e(Ev.EVAL_BIG_DROP))); m.judged()
        assertTrue(m.due(1300))
        assertEquals(Ev.EVAL_BIG_DROP, m.close(1300)?.id)
        assertFalse("nothing after it", m.late(1400)); assertTrue("handouts keep quiet", m.quiet(2000)); assertFalse(m.quiet(5000))
    }

    @Test fun withoutAVerdictItGoesOnInTime() {
        val m = Moments(); m.begin(0)
        m.offer(e("capture_pawn")); m.offer(e(Ev.CHECK))
        assertFalse(m.due(600)); assertTrue(m.due(700))
        assertEquals(Ev.CHECK, m.close(700)?.id)
        assertFalse("a late verdict is dropped", m.late(1500))
        m.begin(5000); m.offer(e(Ev.MOVE_QUIET))
        assertNull("a quiet move has none", m.close(5700)); assertTrue("so a verdict may still come", m.late(6000)); assertFalse(m.late(6100))
    }

    @Test fun theEndStandsAlone() {
        val m = Moments(); m.begin(0); m.offer(e("capture_queen")); m.cancel()
        assertFalse(m.open); assertFalse(m.due(5000)); assertFalse(m.late(100))
        m.begin(9000); m.offer(e(Ev.CHECK)); m.busy = true
        assertNull("not during a throw", m.close(9700))
    }

    @Test fun aLineNowAndThen() {
        val m = Moments(5); m.begin(0); assertTrue(m.maySpeak())
        val said = (1..60).count { m.begin(it.toLong()); m.maySpeak() }; assertEquals("30 moves each", 6, said)
    }

    /** The real events of a game: every move has at most one moment. */
    @Test fun aWholeGame() {
        val s = Sim(Rules().apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup())), FallbackEngine(kotlin.random.Random(3)), 3).run(80)
        val m = Moments(); var led = 0; var moves = 0
        for (x in s.events) {
            if (m.due(x.at)) if (m.close(x.at) != null) led++
            if (x.e.id == Ev.TURN_CHANGE) { m.begin(x.at); moves++ }
            if (x.e.id == "move_judged") m.judged() else m.offer(x.e)
        }
        println("moments: $led in $moves moves")
        assertTrue("often: $led of $moves", led in moves / 5..moves)
    }
}
