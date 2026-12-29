package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.ui21.MoveLine
import io.github.excusemi.dungeonchess.fx.ui21.MoveLine.Row
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MoveLineTest {
    private fun row(fen: String, uci: String, secret: Boolean = false) = MoveLine.of(ChessPosition.fromFen(fen).move(uci)!!, secret)
    @Test fun moves() {
        assertEquals(Row('N', "g1", "f3"), row("4k3/8/8/8/8/8/8/4K1N1 w - - 0 1", "g1f3"))
        assertEquals("the side's own colours", Row('r', "a8", "a1", gone = 'Q'), row("r3k3/8/8/8/8/8/8/Q3K3 b - - 0 1", "a8a1"))
        assertEquals(Row('P', "a7", "a8", becomes = 'Q'), row("4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "a7a8q")); assertEquals(Row('k', "e8", "g8", with = 'r'), row("4k2r/8/8/8/8/8/8/4K3 b k - 0 1", "e8g8"))
    }
    /** The doors never told more than the piece, its goal and what it takes. */
    @Test fun aDoorTellsNoMoreThanItsWords() {
        assertEquals(Row('N', null, "f3"), row("4k3/8/8/8/8/8/8/4K1N1 w - - 0 1", "g1f3", true)); assertEquals(Row('K', null, "", with = 'R'), row("4k3/8/8/8/8/8/8/4K2R w K - 0 1", "e1g1", true))
        assertNull(row("4k3/P7/8/8/8/8/8/4K3 w - - 0 1", "a7a8q", true).becomes)
    }
    /** Every picture of a piece comes from [PieceArt]: no other place looks one up by its name. */
    @Test fun onePlaceForThePictures() {
        val out = File("src/main/java").walk().filter { it.extension == "kt" && it.name != "PieceArt.kt" }.filter { f -> f.readText().contains(Regex("\"piece_\\$\\{|\"piece_\" \\+ \\(if|\"piece_w_\"")) }.map { it.name }.toList()
        assertEquals(emptyList<String>(), out)
    }
    /**
     * Every piece has its picture, and what is drawn of it stays clear of the frame of a marked square, on the large and the small board
     * alike (all in parts of the square). bounds.txt holds the drawn areas, measured by tools/piece-bounds.py on exactly these files.
     */
    @Test fun aPieceStaysInsideItsFrame() {
        for ((of, name) in PieceArt.Look.entries.zip(listOf("pieces_flat", "pieces_evo"))) { val dir = File("../../art/look/$name"); val area = File(dir, "bounds.txt").readLines().associate { it.split(' ').let { p -> p[0] to p.drop(1) } }
        val inner = PieceArt.FRAME_IN + PieceArt.FRAME
        for (k in "pnbrqkPNBRQK") { val f = File(dir, PieceArt.file(k)); val b = area.getValue(f.name)
            assertEquals("measured on another file: $k", b[6], java.security.MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) })
            for (s in listOf(1f, 47f, 81f)) { val (x, y, side) = PieceArt.place(0f, 0f, s, of); val z = side / b[0].toInt(); val gap = minOf(x + b[2].toInt() * z, y + b[3].toInt() * z, s - x - b[4].toInt() * z, s - y - b[5].toInt() * z) / s - inner
                assertTrue("$k at $s: $gap", gap >= 0.025f) }
            assertEquals("foot of $k", PieceArt.FOOT, b[5].toInt() / b[1].toFloat(), 0.001f); assertEquals("width of $k", PieceArt.wide(k, of), (b[4].toInt() - b[2].toInt()) / b[0].toFloat(), 0.02f) } }
    }
}
