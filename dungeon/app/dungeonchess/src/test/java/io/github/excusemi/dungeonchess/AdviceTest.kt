package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The best move that the cards and the review name: what can be won for sure comes first, and they all say the same. */
class AdviceTest {
    private val maia by lazy { Maia(MaiaTest.JvmNet(File(System.getProperty("maia.dir") ?: "../../../maia", "maia3-5m.onnx"))) }
    /** From the owner's game: a piece is there for the taking on e7. */
    private val fen = "r3k2r/pppqnpbp/3pb1p1/3Np1B1/2P1P1n1/3P1NP1/PP3PBP/R2QK2R w KQkq - 0 1"

    private val r = Rules()
    private fun advice() = Advice(r) { maia.analyze(it, r.evalElo) }

    /** 0.7.2: the network's most likely move was the right one, but by its value (0.637 against 0.647) h3 was "best", and Nxe7 was behind no door. */
    @Test fun theFreePieceIsBehindADoor() {
        val p = ChessPosition.fromFen(fen); val a = advice(); val strong = maia.analyze(p, 1500)
        assertEquals("d5e7", a.catch(p, Int.MIN_VALUE)!!.move.uci); assertEquals("d5e7", a.best(p, Int.MIN_VALUE, strong).uci)
        for (elo in listOf(600, 800, 1000, 1400)) { val (l, i) = a.doors(p, Int.MIN_VALUE, strong, maia.analyze(p, elo).moves.map { it.first })!!
            assertEquals(3, l.map { it.uci }.toSet().size); assertEquals("d5e7", l[i].uci); assertTrue(l.filter { it.uci != "d5e7" }.all { Tactics.outcome(p, it) <= 0 }) }
    }

    /** A second move that takes the same piece would be right too: not behind another door. */
    @Test fun onlyOneDoorWins() {
        val p = ChessPosition.fromFen("4k3/8/8/3n4/8/8/6B1/3RK2R w - - 0 1"); val best = p.move("d1d5")!!
        val (l, i) = Hunt.doors(p, best, listOf("g2d5", "d1d5", "h1h7", "e1f2", "g2f3").map { p.move(it)!! }) { 0.6f }!!
        assertEquals("d1d5", l[i].uci); assertFalse(l.map { it.uci }.toString(), l.any { it.uci == "g2d5" })
    }

    /** Whoever asks first: one answer. */
    @Test fun oneAnswer() { val p = ChessPosition.fromFen(fen); val a = advice(); val c = a.catch(p, Int.MIN_VALUE); assertSame(c, a.catch(p, Int.MIN_VALUE)); a.known(p, 0, c!!); assertSame(c, a.catch(p, 0)) }

    /** The most likely move of a strong player is 2.Kf2 here, a joke. */
    @Test fun noJokes() {
        val p = ChessPosition.fromFen("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2"); assertEquals("e1f2", maia.analyze(p, 1900).best!!.uci)
        for (elo in listOf(1500, 1700, 1900, 2200)) assertNotEquals("$elo", "e1f2", advice().best(p, Int.MIN_VALUE, maia.analyze(p, elo)).uci)
    }

    /** One square cannot have two colours (owner, 12-29): in random games the three moves share no square, except when hardly anything can move. */
    @Test fun threeChoicesShareNoSquare() {
        val r = kotlin.random.Random(5); var all = 0; var shared = 0
        repeat(60) { var p = io.github.excusemi.evo.chesscore.ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
            for (n in 0 until 60) { val l = p.legalMoves; if (l.isEmpty()) break
                if (n % 6 == 0) { val m = l.shuffled(r); Hunt.doors(p, m[0], m) { 0.5f }?.let { (three, _) -> all++
                    if (three.flatMap { listOf(it.from, it.to) }.toSet().size < 6) shared++ } }
                p = p.play(l.random(r)) } }
        println("three choices: $shared of $all share a square"); assertTrue("$shared of $all", all > 300 && shared * 20 < all)
    }
}
