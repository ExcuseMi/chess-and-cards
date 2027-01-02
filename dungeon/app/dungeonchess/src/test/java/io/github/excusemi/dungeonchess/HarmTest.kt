package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A mistake says what it did (owner, 2027-01-02: "It doesn't inform me here of my own mistakes."). */
class HarmTest {
    private fun line(p: ChessPosition, ucis: String): List<ChessMove> { var q = p; return ucis.split(' ').filter { it.isNotEmpty() }.map { u -> q.move(u)!!.also { q = q.play(it) } } }
    private fun harm(fen: String, move: String, then: String, worth: Float): Harm? { val p = ChessPosition.fromFen(fen); val m = p.move(move)!!; return Harm.of(p, m, line(p.play(m), then), worth) }

    /** The game of the owner against the Bull: b2 b3 opened a3 for the queen. */
    private val his = "5k1r/ppb3pp/3q1pb1/3P4/2B1n1P1/5Q1P/PPP5/2KR2NR w - - 0 20"
    @Test fun aPawnMoveThatLetsTheMateIn() {
        val h = harm(his, "b2b3", "d6a3 c1b1 c7e5 f3f6 g7f6 c2c3 e4c3 b1a1 a3a2", 1f)!!
        assertEquals(Msg("harm_mate_in", 5), h.said); assertEquals("d6a3", h.answer!!.uci)
        assertEquals("a mate without its whole line has no number", Msg("harm_mate"), harm(his, "b2b3", "d6a3 c1b1 c7e5", 1f)!!.said)
    }
    @Test fun whatIsLostIsNamed() {
        assertEquals(Msg("bad_mate"), harm("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", "g2g4", "d8h4", 1f)!!.said)
        assertEquals(Msg("bad_take", "piece_the_n"), harm("4k3/8/8/3p4/8/2N5/8/4K3 w - - 0 1", "c3e4", "d5e4", .9f)!!.said)
        assertEquals(Msg("harm_answer"), harm(his, "b2b3", "d6a3", .9f)!!.said); assertEquals(Msg("harm_missed"), harm(his, "b2b3", "d6a3", .4f)!!.said)
        assertEquals(Msg("harm_stalemate"), harm("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1", "f1f7", "", .5f)!!.said)
    }

    private val sees = object : Judge {
        override val name = "test"
        override fun look(p: ChessPosition, nodes: Int): Judge.Look { if (p.legalMoves.isEmpty()) return Judge.Look(if (p.isCheckmate) 0f else .5f, emptyList())
            p.legalMoves.firstOrNull { p.play(it).isCheckmate }?.let { return Judge.Look(1f, listOf(it)) }; return Judge.Look(.5f, listOf(p.legalMoves.first())) }
        override fun close() {}
    }
    private object Even : Engine { override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int) = Analysis(position.legalMoves.map { it to .1f }, floatArrayOf(.5f, 0f, .5f)) }

    /** Worked out after the game, kept with it, and added to a look from before. */
    @Test fun everyMistakeOfAGameHasIt() {
        val d = java.nio.file.Files.createTempDirectory("harm").toFile()
        try {
            File(d, "g.json").writeText(JSONObject().put("id", "g").put("fen", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").put("moves", "f2f3 e7e5 g2g4 d8h4").put("setup", NewGame().build(Rules()).toJson()).put("reason", Ev.CHECKMATE).put("winner", "BLACK").toString())
            val r = Replay.open(d, "g")!!; r.work(Even, Rules(), judge = sees); assertNull("${r.broken}", r.broken); assertTrue(r.faults.isNotEmpty() && r.untold())
            val old = JSONObject(r.also { it.explain(Even, Rules()) }.save().toString()); assertTrue("without a judge it is still to be said", r.untold())
            r.explain(Even, Rules(), judge = sees); assertTrue(!r.untold())
            val m = r.mistakes(io.github.excusemi.evo.chesscore.PieceColor.WHITE).last(); assertEquals(Msg("bad_mate"), m.harm!!.said); assertEquals("d8h4", m.harm!!.answer!!.uci)
            val x = Replay.open(d, "g")!!; x.load(JSONObject(r.save().toString())); assertTrue(!x.untold()); assertEquals(r.told.mapValues { "${it.value.harm}" }, x.told.mapValues { "${it.value.harm}" })
            val y = Replay.open(d, "g")!!; y.load(old); assertTrue(y.untold()); y.explain(Even, Rules(), judge = sees); assertNotNull(y.told[3]!!.harm)
        } finally { d.deleteRecursively() }
    }
}
