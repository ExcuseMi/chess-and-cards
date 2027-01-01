package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MoveBoardTest {
    private val start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"; private val e4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR"

    /** It says a position in the same way as it hears one. */
    @Test fun aPositionThereAndBack() {
        for (f in listOf(start, e4, "r3k2r/8/2n5/3Q4/8/7p/8/K6R")) { val b = MoveCodec.drive(f)!!; assertEquals(35, b.size); assertEquals(0x42, b[0].toInt()); assertEquals(33, b[1].toInt()); assertEquals(0, b[34].toInt()); assertEquals(f, AirCodec.position(b.copyOfRange(2, 34))) }
        assertNull(MoveCodec.drive("nonsense"))
    }
    @Test fun lights() {
        val f = IntArray(64); f[BoardFen.index("h8")] = Meaning.DANGER.led; f[BoardFen.index("g8")] = Meaning.GOOD.led; f[BoardFen.index("a1")] = Meaning.HIS_MOVE.led
        val b = MoveCodec.leds(LedFrame(f)); assertEquals(34, b.size); assertEquals(0x43, b[0].toInt()); assertEquals(0x20, b[1].toInt()); assertEquals(0x21, b[2].toInt()); assertEquals(0x30, b[33].toInt())
    }
    /** Purple and light blue do not exist there: such a light is never shown as something else. */
    @Test fun noColourSaysSomethingElse() {
        for (s in listOf(Status.DOOR, Status.DOOR_2, Status.DOOR_3, Status.WAKE, Status.DANGER_AREA)) assertEquals(s.name, 0, MoveCodec.code(s.color))
        assertEquals(listOf(2, 5, 6, 7, 1), listOf(Status.SHADE_1, Status.SHADE_2, Status.SHADE_3, Status.SHADE_4, Status.SHADE_5).map { MoveCodec.code(it.color) })
        assertEquals(3, MoveCodec.code(Status.BOT_TO.color)); assertEquals(6, MoveCodec.code(Status.LEGAL.color)); assertEquals(1, MoveCodec.code(Status.ILLEGAL.color))
    }
    @Test fun names() { assertTrue(MoveCodec.isMove("Chessnut Move")); assertTrue(AirWire.isAir("Chessnut Move")); assertFalse(MoveCodec.isMove("Chessnut Air")); assertFalse(MoveCodec.isMove(null)) }

    @Test fun neverUnderAHand() {
        val sent = ArrayList<String>(); val d = Driver({ sent += it; true })
        assertFalse(d.read(start, e4, false, 0)); assertFalse(d.read(start, e4, false, 1000))
        // A piece is lifted and put back: the wait starts again; while it is in the hand a piece is missing.
        assertFalse(d.read("rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR", e4, false, 1200)); assertFalse(d.read("rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR", e4, false, 9000))
        assertFalse(d.read(start, e4, false, 9100)); assertFalse(d.read(start, e4, false, 10000)); assertTrue(sent.isEmpty())
        assertTrue(d.read(start, e4, false, 10700)); assertEquals(listOf(e4), sent)
    }
    @Test fun stuckMeansHands() {
        var n = 0; val d = Driver({ n++; true }); d.read(start, e4, false, 0); assertTrue(d.read(start, e4, false, 2000))
        assertTrue(d.read(start, e4, false, 7000)); assertFalse(d.read(start, e4, false, 8100)); assertFalse(d.read(start, e4, false, 20000)); assertEquals(1, n)
    }

    /** A pretend Move beside the real rules: it sets up the board from a mess and does every move of the opponent; the hands only do their own. */
    @Test fun aGameWithItsOwnHands() {
        val none = PlayerSetup(); val s = Sim(GameSetup(none, PlayerSetup(PlayerKind.MAIA), preset = null), FallbackEngine(Random(1)), 3, latency = 100)
        val way = ArrayDeque<Pair<Long, String>>(); var drives = 0
        val d = Driver({ want -> drives++; val b = BoardFen.expand(s.board)!!; val goal = BoardFen.expand(want)!!
            // One square after the other, with a piece in the wrong place on the way.
            val off = (0 until 64).filter { b[it] != goal[it] }; var t = s.time + 600
            val odd = b.copyOf(); val f = off.firstOrNull { b[it] != ' ' }; val e = (0 until 64).firstOrNull { b[it] == ' ' && goal[it] == ' ' }
            if (f != null && e != null) { odd[e] = odd[f]; odd[f] = ' '; way += t to BoardFen.compress(odd); t += 4000 }
            for (q in off) { b[q] = goal[q]; way += t to BoardFen.compress(b); t += 400 }
            true })
        s.holds = { p, now -> val to = s.dg.drivesTo; d.read(p, to?.first, to?.second == true, now) }
        s.onStep = { while (way.isNotEmpty() && way.first().first <= s.time) s.board = way.removeFirst().second }
        s.board = "rnbqkbnr/pppp1ppp/8/4p3/8/5N2/PPPPPPPP/RNBQKB1R"; s.step(20_000)
        assertEquals("set up by itself", start, s.board); assertEquals(1, drives)
        val rnd = Random(5); var mine = 0
        repeat(12) {
            var n = 0; while ((s.dg.sideToMove != PieceColor.WHITE || s.dg.expecting || d.busy) && s.dg.ended == null && n++ < 300) s.step(200)
            if (s.dg.ended != null) return@repeat
            assertEquals(s.dg.game.position.placement, s.board); assertNull(s.dg.game.illegal)
            val m = s.dg.game.position.legalMoves.filter { it.promotion == null }.random(rnd); s.board = BoardFen.boardOnly(m.fenAfter); mine++; s.step(1500)
        }
        assertTrue("$mine own moves", mine >= 8); assertTrue("$drives drives, ${s.dg.game.moves.size} plies", drives >= mine - 1 && s.dg.game.moves.size >= 2 * mine - 1)
        assertTrue(s.events.none { it.e.id == Ev.WRONG_BOT_MOVE || it.e.id == Ev.ILLEGAL_MOVE })
    }
}
