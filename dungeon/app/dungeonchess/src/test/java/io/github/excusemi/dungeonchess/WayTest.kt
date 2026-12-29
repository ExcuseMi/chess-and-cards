package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The move that the hands have to do for the other side stays on the board, and castling (V062). */
class WayTest {
    private fun wants(uci: String) = object : Engine {
        val dull = FallbackEngine(Random(3))
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis = position.move(uci)?.let { Analysis(listOf(it to 1f), floatArrayOf(0.3f, 0.4f, 0.3f)) } ?: dull.analyze(position, elo, oppoElo)
    }
    private val none = Help(ThreatHelp.OFF, cards = false, eval = EvalMode.OFF, earning = false)
    private val blue = Way.BLUE; private val cyan = Way.ROOK; private val done = Meaning.GOOD.led

    /** A game where the side to move of [fen] is played by the other side and wants [uci]; until it is shown. */
    private fun shown(fen: String, uci: String): Sim {
        val bot = PlayerSetup(PlayerKind.MAIA, 800, help = none); val man = PlayerSetup(help = none); val white = " w " in fen
        val s = Sim(GameSetup(if (white) bot else man, if (white) man else bot), wants(uci), 2)
        s.board = fen.substringBefore(' '); s.dg.game.newGame(fen)
        for (i in 0 until 60) { s.step(200); if (s.count(Ev.BOT_MOVE_SHOWN) > 0) break }
        assertTrue("shown: ${s.dg.ended} ${s.dg.game.phase} ${s.dg.game.sideToMove}", s.count(Ev.BOT_MOVE_SHOWN) > 0); assertEquals(uci, s.events.last { it.e.id == Ev.BOT_MOVE_SHOWN }.e.data["uci"]); return s
    }
    private fun own(fen: String): Sim { val s = Sim(GameSetup(PlayerSetup(help = none), PlayerSetup(help = none)), FallbackEngine(Random(1)), 2); s.board = fen.substringBefore(' '); s.dg.game.newGame(fen); s.step(3000); return s }
    private fun lit(s: Sim, at: Long = s.time) = s.dg.frame(at).colors.withIndex().filter { it.value != 0 }.associate { BoardFen.square(it.index) to it.value }
    /** Every colour each square has in 5 s; a square that is ever dark also has 0. */
    private fun over(s: Sim): Map<String, Set<Int>> { val out = HashMap<String, MutableSet<Int>>(); val f = (0..200).map { lit(s, s.time + it * 25L) }; for (sq in f.flatMap { it.keys }.toSet()) out[sq] = f.map { it[sq] ?: 0 }.toMutableSet(); return out }
    private fun put(s: Sim, vararg p: Pair<String, Char>) { val b = BoardFen.expand(s.board)!!; for ((sq, c) in p) b[BoardFen.index(sq)] = c; s.board = BoardFen.compress(b) }
    private fun calm(s: Sim) { assertNull(s.dg.trouble); assertEquals("no error", 0, s.count(Ev.ILLEGAL_MOVE) + s.count(Ev.WRONG_BOT_MOVE) + s.count(Ev.PIECE_KNOCKED) + s.count(Ev.ILLEGAL_IN_CHECK)) }
    private val soft get() = Way.soft(blue)

    @Test fun aLongMoveStaysAndRunsAgain() {
        val s = shown("4k3/8/8/8/8/8/7P/R3K3 w - - 0 1", "a1a8"); val way = listOf("a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8")
        val o = over(s); assertEquals(way.toSet(), o.keys)
        assertTrue("start blinks", 0 in o["a1"]!! && blue in o["a1"]!!); for (q in way.drop(1).dropLast(1)) assertTrue(q, soft in o[q]!! && 0 !in o[q]!!); assertTrue(blue in o["a8"]!! && 0 !in o["a8"]!!)
        s.step(10_000); val later = over(s); assertTrue("runs again", Way.head(blue) in later["a4"]!! || Way.head(blue) in later["a5"]!!)
        // The gap between pictures: what changes, changes at least 110 ms apart.
        var last = lit(s); var at = s.time; for (i in 1..1000) { val t = s.time + i * 5L; val f = lit(s, t); if (f != last) { assertTrue("${t - at} ms", t - at >= 100); at = t; last = f } }
        // In the hand: the start is dark, the way stays.
        put(s, "a1" to ' '); s.step(1000); val up = over(s); assertFalse("a1" in up); assertTrue(up.keys.containsAll(way.drop(1)))
        // Back again: the start is back too.
        put(s, "a1" to 'R'); s.step(1000); assertTrue("a1" in over(s))
        put(s, "a1" to ' ', "a8" to 'R'); for (i in 0 until 10) { s.step(200); if (s.dg.game.moves.isNotEmpty()) break }
        s.step(3000); assertEquals("only the check", setOf("e8"), over(s).keys); calm(s)
    }

    @Test fun aKnight() { val o = over(shown("4k3/7p/8/8/8/8/7P/4K1N1 w - - 0 1", "g1f3")); assertEquals(setOf("g1", "g2", "g3", "f3"), o.keys) }

    @Test fun aCaptureKeepsItsOwnLight() {
        val s = shown("4k3/8/8/3p4/8/8/8/3RK3 w - - 0 1", "d1d5")
        assertEquals("the piece to take off", setOf(Status.TAKE.color, 0), over(s)["d5"]); assertTrue(soft in over(s)["d3"]!!)
        put(s, "d5" to ' '); s.step(800); assertTrue(blue in over(s)["d5"]!! && Status.TAKE.color !in over(s)["d5"]!!)
        put(s, "d1" to ' ', "d5" to 'R'); s.step(3000); assertEquals(1, s.dg.game.moves.size); calm(s)
    }

    @Test fun enPassantAndPromotion() {
        val s = shown("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", "e5d6")
        assertEquals(setOf(Status.TAKE.color, 0), over(s)["d5"]); put(s, "e5" to ' ', "d6" to 'P'); s.step(2500)
        assertEquals("only the pawn that has to go", mapOf("d5" to setOf(Status.TAKE.color, 0)), over(s)); put(s, "d5" to ' '); s.step(2000); assertEquals(1, s.dg.game.moves.size); calm(s)
        val p = shown("8/P6k/8/8/8/8/8/4K3 w - - 0 1", "a7a8q"); assertEquals(setOf("a7", "a8"), over(p).keys); put(p, "a7" to ' ', "a8" to 'P'); p.step(2500); assertEquals(1, p.dg.game.moves.size); calm(p)
    }

    @Test fun checkGoesFirst() {
        val o = over(shown("4r1k1/8/8/8/8/8/3B4/4K3 w - - 0 1", "d2e3")); assertTrue(Status.CHECK.color in o["e1"]!!); assertTrue(blue in o["e3"]!!)
    }

    @Test fun aWrongPieceIsStillWrong() {
        val s = shown("4k3/8/8/8/8/8/7P/R3K3 w - - 0 1", "a1a8"); put(s, "h2" to ' ', "h3" to 'P'); s.step(5000); assertEquals(1, s.count(Ev.WRONG_BOT_MOVE))
        put(s, "h3" to ' ', "h2" to 'P'); s.step(2500); assertTrue("the way is back", over(s).keys.containsAll(listOf("a1", "a4", "a8")))
        // One lifted by mistake: nothing is lost either.
        put(s, "a1" to ' ', "a8" to 'R'); s.step(3000); assertEquals("a1a8", s.dg.game.moves.last().move.uci)
    }

    private class C(val fen: String, val uci: String, val k: Char, val r: Char, val from: String, val to: String, val rFrom: String, val rTo: String)
    private val cases = listOf(
        C("4k3/8/8/8/8/8/P6P/R3K2R w KQ - 0 1", "e1g1", 'K', 'R', "e1", "g1", "h1", "f1"), C("4k3/8/8/8/8/8/P6P/R3K2R w KQ - 0 1", "e1c1", 'K', 'R', "e1", "c1", "a1", "d1"),
        C("r3k2r/p6p/8/8/8/8/8/4K3 b kq - 0 1", "e8g8", 'k', 'r', "e8", "g8", "h8", "f8"), C("r3k2r/p6p/8/8/8/8/8/4K3 b kq - 0 1", "e8c8", 'k', 'r', "e8", "c8", "a8", "d8"))
    private fun two(o: Map<String, Set<Int>>, c: C) {
        assertTrue("king", 0 in o[c.from]!! && blue in o[c.from]!! && blue in o[c.to]!! && 0 !in o[c.to]!!)
        assertTrue("rook", 0 in o[c.rFrom]!! && cyan in o[c.rFrom]!! && cyan in o[c.rTo]!! && 0 !in o[c.rTo]!!)
        if (c.rFrom[0] == 'a') assertTrue("b soft", Way.soft(cyan) in o["b" + c.from[1]]!!)
    }
    private fun castled(s: Sim, c: C) {
        for (i in 0 until 12) { s.step(100); if (s.dg.game.moves.lastOrNull()?.move?.castle == true) break }
        assertEquals(c.uci, s.dg.game.moves.single().move.uci); assertEquals("both green", mapOf(c.to to done, c.rTo to done), lit(s)); s.step(1000); assertFalse(done in lit(s).values)
        assertEquals("the sound, once", 1, s.count(Ev.CASTLE_SHORT) + s.count(Ev.CASTLE_LONG)); calm(s)
    }

    @Test fun castlingForTheOtherSide() {
        for (c in cases) for (how in listOf("king", "rook", "both", "back")) {
            val s = shown(c.fen, c.uci); assertEquals("castle_way", s.dg.status.key); two(over(s), c)
            fun king() { put(s, c.from to ' '); s.step(600); put(s, c.to to c.k) }
            fun rook() { put(s, c.rFrom to ' '); s.step(600); put(s, c.rTo to c.r) }
            when (how) {
                "king" -> { king(); s.step(4000); val o = over(s); assertTrue(o.keys.none { it == c.from || it == c.to && blue in o[it]!! }); assertTrue(cyan in o[c.rTo]!! && cyan in o[c.rFrom]!!); calm(s); rook() }
                "rook" -> { rook(); s.step(4000); val o = over(s); assertFalse(c.rFrom in o); assertTrue(blue in o[c.to]!! && blue in o[c.from]!!); assertFalse(cyan in o[c.rTo].orEmpty()); calm(s); put(s, c.from to ' '); s.step(3000); calm(s); assertTrue(c.to in over(s)); put(s, c.to to c.k) }
                "both" -> { put(s, c.from to ' ', c.rFrom to ' '); s.step(3000); val o = over(s); assertTrue(blue in o[c.to]!! && cyan in o[c.rTo]!!); assertFalse(c.from in o || c.rFrom in o); calm(s); put(s, c.to to c.k, c.rTo to c.r) }
                else -> {
                    // The king stands and goes home again, then the rook stands and goes home again.
                    king(); s.step(2500); put(s, c.to to ' '); s.step(500); put(s, c.from to c.k); s.step(2500); two(over(s), c)
                    rook(); s.step(2500); put(s, c.rTo to ' '); s.step(500); put(s, c.rFrom to c.r); s.step(2500); two(over(s), c); calm(s)
                    king(); s.step(300); rook()
                }
            }
            castled(s, c)
        }
    }

    @Test fun ownCastling() {
        for (c in cases) for (how in listOf("king", "rook", "both")) {
            val s = own(c.fen)
            when (how) {
                "king" -> { put(s, c.from to ' '); s.step(600); put(s, c.to to c.k); s.step(4000); val o = over(s); assertTrue("only the rook's way", cyan in o[c.rTo]!! && cyan in o[c.rFrom]!! && o.values.none { blue in it }); calm(s); put(s, c.rFrom to ' '); s.step(600); put(s, c.rTo to c.r) }
                "rook" -> { put(s, c.rFrom to ' '); s.step(600); put(s, c.rTo to c.r); s.step(2500); put(s, c.from to ' '); s.step(3000); assertEquals("the king's square", true, blue in over(s)[c.to].orEmpty()); calm(s); put(s, c.to to c.k) }
                else -> { put(s, c.from to ' ', c.rFrom to ' '); s.step(2500); calm(s); put(s, c.to to c.k, c.rTo to c.r) }
            }
            castled(s, c)
        }
    }

    /** The pictures of each step, for a look (dungeon/COLORS.md): build/way.txt. */
    @Test fun pictures() {
        val out = StringBuilder(); fun snap(title: String, s: Sim, at: Long = s.time) { out.append("$title|${s.board}|").append(lit(s, at).entries.joinToString(";") { "${it.key}=%06X".format(it.value) }).append('\n') }
        for (c in listOf(cases[2], cases[3])) {
            val n = if (c.to[0] == 'g') "short" else "long"; val s = shown(c.fen, c.uci); val f = (0..200).map { s.time + it * 25L }.distinctBy { lit(s, it) }
            for ((k, t) in f.take(7).withIndex()) snap("$n picture ${k + 1}", s, t)
            put(s, c.from to ' '); s.step(800); val q = (0..100).map { s.time + it * 25L }.first { Way.head(blue) !in lit(s, it).values && Way.head(cyan) !in lit(s, it).values && c.rFrom in lit(s, it) }; snap("$n king in the hand", s, q)
            put(s, c.to to c.k); s.step(2000); snap("$n king stands", s, (0..100).map { s.time + it * 25L }.first { Way.head(cyan) !in lit(s, it).values && c.rFrom in lit(s, it) })
            put(s, c.rFrom to ' '); s.step(600); put(s, c.rTo to c.r); for (i in 0 until 12) { s.step(100); if (s.dg.game.moves.isNotEmpty()) break }; snap("$n both stand", s)
        }
        val s = shown("4k3/8/8/3p4/8/8/8/3RK3 w - - 0 1", "d1d5"); snap("capture", s, (0..100).map { s.time + it * 25L }.first { Way.head(blue) !in lit(s, it).values && "d1" in lit(s, it) })
        File("build/way.txt").writeText(out.toString())
    }
}
