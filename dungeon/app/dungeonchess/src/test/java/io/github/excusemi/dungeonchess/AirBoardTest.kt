package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.LedFrame
import org.junit.Assert.*
import org.junit.Test

class AirBoardTest {
    private val pieces = ".qkbpnRPrBNQK"
    /** What the board sends for [fen]: two bytes of head, 4 bits a square, each row from h to a. */
    private fun sent(fen: String): ByteArray {
        val sq = fen.split("/").joinToString("") { r -> r.map { if (it.isDigit()) ".".repeat(it - '0') else "$it" }.joinToString("") }
        val b = ByteArray(38); b[0] = 1; b[1] = 0x24
        for (i in 0 until 64) { val v = pieces.indexOf(sq[i / 8 * 8 + 7 - i % 8]); val at = 2 + i / 2; b[at] = (b[at].toInt() or (if (i % 2 == 0) v else v shl 4)).toByte() }
        return b
    }

    @Test fun startPosition() {
        // The first row as a real board sends it: h8 rook, g8 knight, f8 bishop, e8 king, d8 queen, c8 bishop, b8 knight, a8 rook.
        assertArrayEquals(AirCodec.bytes(0x58, 0x23, 0x31, 0x85), sent("rnbqkbnr/8/8/8/8/8/8/8").copyOfRange(2, 6))
        for (f in listOf("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR", "r3k2r/8/2n5/3Q4/8/7p/8/K6R", "8/8/8/8/8/8/8/8")) assertEquals(f, AirCodec.position(sent(f)))
    }
    @Test fun noPosition() { assertNull(AirCodec.position(ByteArray(5))); assertNull(AirCodec.position(ByteArray(38) { 0xff.toByte() })) }

    @Test fun lights() {
        val f = IntArray(64); for (s in listOf("a8", "h8", "e4", "h1")) f[BoardFen.index(s)] = 0xFFFFFF
        assertArrayEquals(AirCodec.bytes(0x0a, 0x08, 0x81, 0, 0, 0, 0x08, 0, 0, 0x01), AirCodec.leds(LedFrame(f)))
    }

    /** With one colour only what the hands need stays on the board; what a colour has to tell apart is for the screen. */
    @Test fun oneColour() {
        for (s in listOf(Status.LIFTED, Status.LEGAL, Status.BOT_MOVE, Status.BOT_TO, Status.CHECK, Status.ILLEGAL, Status.HINT_PIECE, Status.HINT_MOVE, Status.SETUP_MISSING, Status.THREAT_RED, Status.TAKE)) assertTrue(s.id, OneColour.of(s.color))
        for (s in listOf(Status.DOOR, Status.DOOR_2, Status.DOOR_3, Status.DANGER_AREA, Status.AREA_2, Status.AREA_3, Status.WAKE, /* yours or his: only the colour says it */ Status.LOOSE_YOURS, Status.LOOSE_TRADE, Status.LOOSE_HIS)) assertFalse(s.id, OneColour.of(s.color))
        assertFalse(OneColour.of(0)); assertFalse(OneColour.of(Way.soft(Way.BLUE, LedTiming.WAY_SOFT)))
    }

    /** One missed round only asks again; the second one connects again. */
    @Test fun aSilentBoardIsGone() { assertFalse(AirWire.dead(191)); assertFalse(AirWire.dead(AirWire.QUIET_MS + 200)); assertTrue(AirWire.dead(2 * AirWire.QUIET_MS)) }

    @Test fun names() { assertTrue(AirWire.isAir("Chessnut Air\n")); assertTrue(AirWire.isAir("Chessnut Air+")); assertFalse(AirWire.isAir("Chessnut Evo")); assertFalse(AirWire.isAir("JBL")) }

    /** Its lights are on or off: no page offers a brightness, the Evo and the pretend board keep theirs. */
    @Test fun onlyAnAirHasNoBrightness() {
        assertEquals(AidlBoard.EVO_PACKAGE, AidlBoard.kind { true }); assertEquals(AidlBoard.EMU_PACKAGE, AidlBoard.kind { it == AidlBoard.EMU_PACKAGE }); assertEquals(AidlBoard.AIR, AidlBoard.kind { false })
        assertTrue(AidlBoard.dims(AidlBoard.EVO_PACKAGE)); assertTrue(AidlBoard.dims(AidlBoard.EMU_PACKAGE)); assertFalse(AidlBoard.dims(AidlBoard.AIR))
        val src = java.io.File("src/main/java/io/github/excusemi/dungeonchess"); val game = java.io.File(src, "GameActivity.kt").readLines(); val set = java.io.File(src, "SetupActivity.kt").readText()
        for (l in game.filter { "LightRow(" in it || "R.string.menu_brightness" in it }.also { assertEquals(2, it.size) }) assertTrue(l, l.trim().startsWith("if (AidlBoard.dims(this)) "))
        val part = set.substringAfter("if (AidlBoard.dims(this)) {").substringBefore("\n        }\n"); assertTrue("LightRow(" in part && "R.string.brightness_hint" in part)
        assertEquals(1, Regex("LightRow\\(").findAll(set).count())
    }
}
