package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Warnings judge the whole exchange: winning and even trades and good sacrifices never warn. */
class ExchangeTest {
    private fun loss(fen: String, uci: String, from: Int = 3) = ChessPosition.fromFen(fen).let { p -> Tactics.blunderLoss(p, p.move(uci)!!, from) }
    private fun danger(fen: String, c: PieceColor = PieceColor.WHITE) = Tactics.dangers(ChessPosition.fromFen(fen), c).map { it.square }

    @Test fun tradesDoNotWarn() {
        assertEquals("knight takes rook, retaken by a pawn", 0, loss("6k1/5ppp/2p5/3r4/8/2N5/5PPP/6K1 w - - 0 1", "c3d5", 1))
        assertEquals("bishop for knight", 0, loss("6k1/3p1ppp/2n5/8/B7/8/5PPP/6K1 w - - 0 1", "a4c6", 1))
        assertEquals("queen for queen", 0, loss("3qr1k1/5ppp/8/8/8/8/5PPP/3QR1K1 w - - 0 1", "d1d8", 1))
        // Two attackers and two defenders on d5: pawn, knight, knight, pawn. White starts with the pawn.
        assertEquals("a pawn exchange with everybody on it", 0, loss("rnbqkb1r/pp3ppp/2p1pn2/3p4/2PP4/2N2N2/PP2PPPP/R1BQKB1R w KQkq - 0 5", "c4d5", 1))
        assertEquals("a promotion that is retaken costs a pawn", 1, loss("1r4k1/P4ppp/8/8/8/8/5PPP/6K1 w - - 0 1", "a7a8q", 1))
        assertEquals("a promotion that wins the rook first", 0, loss("1r4k1/P4ppp/3n4/8/8/8/5PPP/6K1 w - - 0 1", "a7b8q", 1))
    }

    @Test fun realLossesWarn() {
        assertEquals("rook for bishop", 2, loss("6k1/4pppp/3b4/8/8/8/3R1PPP/6K1 w - - 0 1", "d2d6", 1))
        // Bishop c6 is taken, b7 retakes: 5 for 3, and with the pawn on c6 taken by the second rook 5 for 4.
        assertEquals("rook for bishop and pawn", 1, loss("6k1/1p3ppp/2b5/8/8/8/2R2PPP/2R3K1 w - - 0 1", "c2c6", 1))
        assertEquals("a queen that simply hangs", 9, loss("6k1/5p1p/6p1/8/8/8/5PPP/3Q2K1 w - - 0 1", "d1h5"))
        assertEquals("queen where a pawn takes it", 9, loss("rnbqkbnr/pppp1p1p/6p1/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", "d1h5"))
        assertEquals("mate in one allowed", 100, loss("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", "g2g4"))
    }

    @Test fun protectedPiecesAreNotInDanger() {
        assertEquals("knight attacked by a knight, protected", emptyList<String>(), danger("6k1/5ppp/2n5/4N3/3P4/2P5/5PPP/6K1 w - - 0 1"))
        assertEquals("the same without protection", listOf("e5"), danger("6k1/5ppp/2n5/4N3/8/8/5PPP/6K1 w - - 0 1"))
        assertEquals("a rook attacked by a bishop, protected", listOf("d5"), danger("6k1/5p1p/4b3/3R4/4P3/8/5PPP/6K1 w - - 0 1"))
        // d4: attacked by pawn and knight, protected by a pawn and a knight: nobody wins anything.
        assertEquals(emptyList<String>(), danger("6k1/5ppp/2n5/4p3/3P4/2P2N2/5PPP/6K1 w - - 0 1"))
        assertEquals("one protector too few", listOf("d4"), danger("6k1/2b2ppp/2n5/4p3/3P4/5N2/5PPP/6K1 w - - 0 1"))
    }

    @Test fun exchangeCountsEverybodyOnTheSquare() {
        fun ex(fen: String, sq: String, by: PieceColor) = Tactics.exchange(ChessPosition.fromFen(fen).board, BoardFen.index(sq), by)
        // Pawn d5 protected by e6 and f6, attacked by a pawn and a knight: even. With queen and rook behind it a pawn is won.
        assertEquals(0, ex("6k1/5ppp/4pn2/3p4/2P5/2N5/5PPP/6K1 w - - 0 1", "d5", PieceColor.WHITE))
        assertEquals(1, ex("6k1/5ppp/4pn2/3p4/2P5/2N5/3Q1PPP/3R2K1 w - - 0 1", "d5", PieceColor.WHITE))
        // Only the pawn on e6 left: pawn, pawn, knight takes and nobody is left.
        assertEquals(1, ex("6k1/5ppp/4p3/3p4/2P5/2N5/3Q1PPP/3R2K1 w - - 0 1", "d5", PieceColor.WHITE))
        assertEquals("a king does not take a protected piece", 0, ex("8/8/8/3k4/4P3/5P2/8/6K1 b - - 0 1", "e4", PieceColor.BLACK))
        // The second rook behind the first one takes back.
        assertEquals(0, ex("3r2k1/8/8/8/8/8/3R4/3R2K1 b - - 0 1", "d2", PieceColor.BLACK))
        // Two black rooks against one: the one behind counts too.
        assertEquals(5, ex("3r2k1/3r4/8/8/8/8/3R4/6K1 b - - 0 1", "d2", PieceColor.BLACK))
    }

    private val dir = File(System.getProperty("maia.dir") ?: "../../../maia")

    /** The guard in a running game: [e] is the expected score of White after the move, 0.5 before it. */
    private fun guards(fen: String, uci: String, after: Float): List<String> {
        val start = ChessPosition.fromFen(fen).fen
        val eng = object : Engine {
            override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
                val w = if (position.fen == start) 0.5f else after
                val e = if (position.sideToMove == PieceColor.WHITE) w else 1 - w
                return Analysis(position.legalMoves.map { it to 1f / position.legalMoves.size }, floatArrayOf(1 - e, 0f, e))
            }
        }
        val s = Sim(Rules().apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup())), eng, 1)
        s.dg.game.newGame(fen); s.board = fen.substringBefore(' '); s.step(3000); s.events.clear()
        s.board = s.dg.game.position.move(uci)!!.placementAfter; s.step(4000)
        return s.events.map { it.e.id }.filter { it in setOf(Ev.BLUNDER_GUARD_FIRE, Ev.GOOD_TRADE, Ev.GOOD_SACRIFICE, Ev.BLUNDER, Ev.EVAL_BIG_DROP, Ev.EVAL_SOFT_DROP) }
    }

    @Test fun aSacrificeThatWorksIsPraised() {
        // A whole bishop given on h6 (the pawn there takes nothing back): a piece for an attack.
        val gift = "r4rk1/ppp2ppp/8/8/8/3B4/PPP2PPP/R4RK1 w - - 0 1"
        assertEquals(listOf(Ev.GOOD_SACRIFICE), guards(gift, "d3a6", 0.62f))
        assertEquals("the same when the engine sees nothing in it", listOf(Ev.BLUNDER_GUARD_FIRE), guards(gift, "d3a6", 0.2f))
        assertEquals("a trade that wins", listOf(Ev.GOOD_TRADE), guards("6k1/5ppp/2p5/3r4/8/2N5/5PPP/6K1 w - - 0 1", "c3d5", 0.7f))
        assertEquals("a hanging queen", listOf(Ev.BLUNDER_GUARD_FIRE), guards("rnbqkbnr/pppp1p1p/6p1/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", "d1h5", 0.05f))
    }

    @Test fun aMatingSacrificeDoesNotWarn() {
        // Rook takes h7, the king takes it: 4 pawns lost on the board, but the engine sees the win.
        val fen = "5r1k/5p1p/5p2/7R/8/8/5PPP/B5K1 w - - 0 1"
        assertEquals("rook for a pawn", listOf(Ev.GOOD_SACRIFICE), guards(fen, "h5h7", 0.95f))
    }

    /** 0.3's check, for the count below. */
    private fun old(after: ChessPosition, lossPawns: Int): Int {
        val us = after.sideToMove.opposite; val base = Tactics.material(after.board, us); var worst = 0
        for (r in after.legalMoves) {
            val p1 = after.play(r)
            if (p1.isCheckmate) return 100
            if (r.captured == null && !p1.inCheck) continue
            var best = Int.MIN_VALUE; val replies = p1.legalMoves
            if (replies.isEmpty()) best = Tactics.material(p1.board, us) - base else for (s in replies) {
                val p2 = p1.play(s)
                val v = Tactics.material(p2.board, us) - base - (Threats.analyze(p2).freeCaptures.firstOrNull()?.gain ?: 0)
                if (v > best) best = v
                if (best >= 0) break
            }
            if (-best > worst) worst = -best
            if (worst >= lossPawns) return worst
        }
        return maxOf(worst, Threats.analyze(after).freeCaptures.firstOrNull()?.gain ?: 0).takeIf { it >= lossPawns } ?: 0
    }

    @Test fun countWarnings() {
        val maia = Maia(MaiaTest.JvmNet(File(dir, "maia3-5m.onnx")))
        val rnd = Random(11)
        var moves = 0; var before = 0; var beforeAgree = 0; var after = 0; var agree = 0; var newOnly = 0; var ms = 0L; var worstMs = 0L
        repeat(20) {
            var pos = ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
            for (ply in 0 until 70) {
                if (pos.legalMoves.isEmpty()) break
                val m = maia.analyze(pos, 800).sample(rnd) ?: break
                val next = pos.play(m); moves++
                val o = old(next, 3) > 0 && pos.legalMoves.any { old(pos.play(it), 3) == 0 }
                val t = System.nanoTime(); val l = Tactics.blunderLoss(pos, m, 3); val dt = (System.nanoTime() - t) / 1_000_000; ms += dt; worstMs = maxOf(worstMs, dt)
                val n0 = l > 0 && pos.legalMoves.any { Tactics.blunderLoss(pos, it, 3) == 0 }
                if (o || n0) {
                    val drop = maia.analyze(pos, 1900).expected - (1 - maia.analyze(next, 1900).expected)
                    val bad = drop >= 0.05f
                    val n = n0 && (l >= 100 || drop > 0.03f)
                    if (o) { before++; if (bad) beforeAgree++ }
                    if (n) { after++; if (bad) agree++; if (!o) newOnly++ }
                }
                pos = next
            }
        }
        val line = "warnings in 20 games, $moves moves: before $before (engine agrees with $beforeAgree), after $after (agrees with $agree, $newOnly new); check ${"%.1f".format(ms.toDouble() / moves)} ms a move, worst $worstMs ms"
        println(line); File("build/warnings.txt").writeText(line + "\n")
        assertTrue(line, after < before && agree >= after * 0.8)
    }
}
