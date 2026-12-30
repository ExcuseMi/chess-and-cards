package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** A pawn on the last row: the moment, the choice and what to do with the pawn. */
class PromotionTest {
    private val r = Rules()
    private val bot = NewGame(two = false, help = HelpChoice.EQUAL, clock = false).build(r, Random(1)).let { s -> if (s.white.kind == PlayerKind.HUMAN) s else s.copy(white = s.black, black = s.white) }
    private fun sim(fen: String) = Sim(bot, FallbackEngine(Random(1)), 3, latency = 100).also { s -> s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(3000); s.dg.hands.values.forEach { it.restore(emptyList(), 0) } }
    private fun Sim.put(sq: String, c: Char) { val b = BoardFen.expand(board)!!; b[BoardFen.index(sq)] = c; board = BoardFen.compress(b) }
    /** The pawn itself goes to the last row. */
    private fun Sim.push(from: String, to: String, pawn: Char = 'P') { board = without(board, from); step(600); put(to, pawn); step(1600) }
    private val fen = "8/P3k3/8/8/8/8/6PP/6K1 w - - 0 1"

    @Test fun theQueenIsReadyAndHeWaitsTenSeconds() {
        val s = sim(fen); s.push("a7", "a8"); val p = s.dg.promotionNow!!; assertEquals('Q', p.piece); assertTrue(p.mine); assertEquals(DungeonGame.PawnStep.SWAP, s.dg.pawnStep(p))
        s.step(6000); assertFalse(s.dg.expecting); assertNotNull(s.dg.promotionNow); s.step(6000); assertTrue(s.dg.expecting); assertNull(s.dg.promotionNow)
        assertEquals("a7a8q", s.dg.game.moves.single().move.uci)
    }
    @Test fun aChoiceTakesTwoSeconds() {
        val s = sim(fen); s.push("a7", "a8"); s.dg.becomes('n'); s.step(200); assertEquals('N', s.dg.promotionNow!!.piece); assertEquals("a7a8n", s.dg.game.moves.single().move.uci); assertFalse(s.dg.expecting)
        s.step(4500); assertTrue(s.dg.expecting); s.step(9000); assertEquals("he thinks once", 1, s.count(Ev.BOT_THINKING))
    }
    @Test fun theRealPieceChooses() {
        val s = sim(fen); s.push("a7", "a8"); s.put("a8", 'R'); s.step(1600); val p = s.dg.promotionNow!!; assertEquals('R', p.piece); assertEquals(DungeonGame.PawnStep.STANDS, s.dg.pawnStep(p))
    }
    @Test fun aChangeWhileHeThinksStartsAgain() {
        val s = sim(fen); s.push("a7", "a8"); s.dg.becomes('q'); var n = 0; while (s.count(Ev.BOT_THINKING) == 0 && n++ < 60) s.step(100); assertFalse(s.dg.expecting)
        s.dg.becomes('r'); s.step(300); assertFalse(s.dg.expecting); s.step(4500); assertTrue(s.dg.expecting); assertEquals(2, s.count(Ev.BOT_THINKING)); assertEquals("a7a8r", s.dg.game.moves.single().move.uci)
    }
    @Test fun withTwoQueensThePawnStays() {
        val s = sim("8/P3k3/8/8/8/8/6PP/QQ4K1 w - - 0 1"); s.push("a7", "a8"); assertEquals(DungeonGame.PawnStep.STAYS, s.dg.pawnStep(s.dg.promotionNow!!)); s.dg.becomes('n'); s.step(100); assertEquals(DungeonGame.PawnStep.SWAP, s.dg.pawnStep(s.dg.promotionNow!!))
    }
    @Test fun hisPromotionHasNoChoice() {
        // Only the pawn can move; he plays each of the four, the pawn itself is put there.
        for (k in "qrbn") {
            val engine = object : Engine { override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int, oppoElo: Int): Analysis { val m = position.legalMoves.firstOrNull { it.uci == "a2a1$k" } ?: position.legalMoves.first(); return Analysis(listOf(m to 1f), floatArrayOf(0f, 1f, 0f)) } }
            val f = "7k/8/8/8/8/7P/p5P1/6K1 b - - 0 1"; val s = Sim(bot, engine, 3, latency = 100); s.dg.game.newGame(f); s.board = BoardFen.boardOnly(f); s.step(3000); var n = 0; while (!s.dg.expecting && n++ < 60) s.step(200)
            assertEquals("a2a1$k", s.dg.carry!!.first.uci); s.push("a2", "a1", 'p'); val p = s.dg.promotionNow!!; assertFalse(p.mine); assertEquals(k, p.piece); assertEquals(DungeonGame.PawnStep.SWAP, s.dg.pawnStep(p)); assertFalse(s.dg.expecting)
            s.dg.closePromotion(); assertNull(s.dg.promotionNow)
        }
    }
    @Test fun takenBackItIsGone() { val s = sim(fen); s.push("a7", "a8"); s.dg.takeBackButton(1); s.step(300); assertNull(s.dg.promotionNow); s.board = BoardFen.boardOnly(fen); s.step(3000); s.push("a7", "a8"); assertNotNull(s.dg.promotionNow) }

    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(r, Random(1))
    private fun mover(k: String) = object : Engine { override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int, oppoElo: Int): Analysis { val m = position.legalMoves.firstOrNull { it.uci == k } ?: position.legalMoves.first(); return Analysis(listOf(m to 1f), floatArrayOf(0f, 1f, 0f)) } }
    private fun start(setup: GameSetup, fen: String, engine: Engine = FallbackEngine(Random(1))) = Sim(setup, engine, 3, latency = 100).also { s -> s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(3000); s.dg.hands.values.forEach { it.restore(emptyList(), 0) } }

    @Test fun mateShowsTheQueenFirst() {
        val s = start(bot, "7k/P5pp/8/8/8/8/6PP/6K1 w - - 0 1"); s.push("a7", "a8"); val p = s.dg.promotionNow!!; assertTrue(p.last); assertFalse(p.choice); assertNull(s.dg.ended); assertEquals(0, s.count(Ev.CHECKMATE))
        s.step(4000); assertEquals(Ev.CHECKMATE, s.dg.ended!!.reason); assertNull(s.dg.promotionNow); assertEquals(1, s.count(Ev.CHECKMATE))
    }
    @Test fun stalemateIsAskedFirst() {
        val f = "8/5P1k/5K2/8/8/8/8/8 w - - 0 1"; val s = start(bot, f); s.push("f7", "f8"); s.step(20_000); val p = s.dg.promotionNow!!; assertTrue(p.draw); assertTrue(p.choice); assertNull(s.dg.ended)
        s.dg.closePromotion(); assertNotNull("no way past it", s.dg.promotionNow)
        s.dg.becomes('r'); s.step(400); assertNull(s.dg.ended); assertFalse(s.dg.promotionNow!!.draw); assertEquals("f7f8r", s.dg.game.moves.single().move.uci); s.step(5000); assertTrue(s.dg.expecting)
        val t = start(bot, f); t.push("f7", "f8"); t.dg.becomes('q'); assertEquals(Ev.STALEMATE, t.dg.ended!!.reason)
        // The real rook on the square chooses too.
        val u = start(bot, f); u.push("f7", "f8"); u.put("f8", 'R'); u.step(5500); assertNull(u.dg.ended); assertTrue(u.dg.expecting); assertEquals("f7f8r", u.dg.game.moves.first().move.uci)
        // And it can be taken back.
        val v = start(bot, f); v.push("f7", "f8"); v.board = BoardFen.boardOnly(f); v.step(3000); assertNull(v.dg.ended); assertNull(v.dg.promotionNow); assertTrue(v.dg.game.moves.isEmpty())
    }
    @Test fun aPieceThatIsPutDownIsAChoice() {
        val f = "8/5P1k/5K2/8/8/8/8/8 w - - 0 1"; val s = start(bot, f); s.push("f7", "f8", 'Q'); assertTrue(s.dg.promotionNow!!.draw); s.step(20_000); assertNull("a real queen is asked about too", s.dg.ended)
        s.board = s.without(s.board, "f8"); s.step(1200); assertNull(s.dg.ended); s.put("f8", 'Q'); s.step(1500); assertEquals("put back: kept", Ev.STALEMATE, s.dg.ended!!.reason)
        start(bot, f).let { q -> q.push("f7", "f8", 'Q'); q.dg.becomes('q'); assertEquals(Ev.STALEMATE, q.dg.ended!!.reason) }
        // At once in the place of the pawn: not read yet. Another real piece is that one.
        start(bot, f).let { q -> q.push("f7", "f8"); q.board = q.without(q.board, "f8"); q.step(600); q.put("f8", 'Q'); q.step(15_000); assertNull(q.dg.ended); assertTrue(q.dg.promotionNow!!.draw)
            q.board = q.without(q.board, "f8"); q.step(800); q.put("f8", 'R'); q.step(6000); assertNull(q.dg.ended); assertEquals("f7f8r", q.dg.game.moves.first().move.uci) }
        // A rook that is a draw as well is asked about by itself; a bishop is not.
        val g = "8/1P6/8/8/8/K7/7P/k7 w - - 0 1"
        start(bot, g).let { q -> q.push("b7", "b8", 'R'); q.step(9000); assertNull(q.dg.ended); assertTrue(q.dg.promotionNow!!.draw); q.dg.becomes('r'); assertEquals(Ev.STALEMATE, q.dg.ended!!.reason) }
        start(bot, g).let { q -> q.push("b7", "b8", 'B'); q.step(5000); assertNull(q.dg.ended); assertTrue(q.dg.expecting) }
        val t = start(bot, f); t.push("f7", "f8"); t.step(9000); assertNull(t.dg.ended); t.put("f8", 'Q'); t.step(2000); assertEquals(Ev.STALEMATE, t.dg.ended!!.reason)
        // Only a knight left: too few pieces, nothing waits.
        for (set in listOf(bot, two)) { val u = start(set, "8/2P5/8/8/K7/8/8/1k6 w - - 0 1"); u.push("c7", "c8", 'N'); u.step(5000); assertEquals(Ev.DRAW_MATERIAL, u.dg.ended!!.reason) }
        val v = start(two, "8/2P5/8/8/K7/8/8/1k6 w - - 0 1"); v.push("c7", "c8"); v.dg.becomes('b'); v.step(5000); assertEquals(Ev.DRAW_MATERIAL, v.dg.ended!!.reason)
        // The computer's own choice too.
        val w = start(bot, "8/8/8/8/k7/8/2p5/K7 b - - 0 1", mover("c2c1n")); var n = 0; while (!w.dg.expecting && n++ < 60) w.step(200); w.push("c2", "c1", 'p'); w.step(5000); assertEquals(Ev.DRAW_MATERIAL, w.dg.ended!!.reason)
    }
    @Test fun tooLateToChangeIt() {
        val s = sim(fen); s.push("a7", "a8"); s.step(12_000); assertTrue(s.dg.expecting); val his = s.dg.carry!!.first
        s.put("a8", 'R'); s.step(6000); assertEquals("a7a8q", s.dg.game.moves.single().move.uci); assertEquals("promo_belongs", s.dg.note?.msg?.key); assertEquals(0, s.count(Ev.ILLEGAL_MOVE)); assertEquals(0, s.count(Ev.WRONG_BOT_MOVE)); assertNull(s.dg.game.illegal); assertEquals(his.uci, s.dg.carry!!.first.uci)
        s.step(20_000); assertEquals("it stays as long as the wrong piece stands there", "promo_belongs", s.dg.note?.msg?.key)
        // The game goes on, also with the wrong piece there.
        s.board = s.without(s.board, his.from); s.step(600); s.put(his.to, his.piece); s.step(2000); assertEquals(2, s.dg.game.moves.size)
        s.put("a8", 'Q'); s.step(1000); assertNull(s.dg.note?.takeIf { it.msg.key == "promo_belongs" })
    }
    @Test fun aPawnThatStandsInCausesNoTrouble() {
        val s = sim(fen); s.push("a7", "a8"); s.step(12_000); val his = s.dg.carry!!.first; s.board = s.without(s.board, his.from); s.step(600); s.put(his.to, his.piece); s.step(9000)
        assertNull(s.dg.trouble); s.board = s.without(s.board, "g1"); s.step(600); assertEquals("g1", s.dg.game.liftedPiece?.sourceSquare)
        s.put("f2", 'K'); s.step(2000); assertEquals(3, s.dg.game.moves.size)
    }
    @Test fun hisMomentCloses() {
        val f = "7k/8/8/8/8/7P/p5P1/6K1 b - - 0 1"
        fun his() = start(bot, f, mover("a2a1q")).also { s -> var n = 0; while (!s.dg.expecting && n++ < 60) s.step(200); s.push("a2", "a1", 'p'); assertNotNull(s.dg.promotionNow) }
        his().let { s -> s.step(30_000); assertNotNull("no timer", s.dg.promotionNow); s.put("a1", 'q'); s.step(1500); assertNull(s.dg.promotionNow) }
        his().let { s -> s.board = s.without(s.board, "g1"); s.step(800); assertNull(s.dg.promotionNow) }
        // Another piece than he chose is no other move of his.
        his().let { s -> s.put("a1", 'r'); s.step(4000); assertEquals("a2a1q", s.dg.game.moves.single().move.uci); assertEquals(DungeonGame.PawnStep.OTHER, s.dg.pawnStep(s.dg.promotionNow!!)); assertNull(s.dg.game.illegal) }
    }
    @Test fun twoPlayersUntilTheOtherMoved() {
        val s = start(two, fen); s.push("a7", "a8"); s.step(20_000); val p = s.dg.promotionNow!!; assertTrue(p.mine)
        // The other one lifts his king: still open.
        s.board = s.without(s.board, "e7"); s.step(1000); assertNotNull(s.dg.promotionNow); s.put("e7", 'k'); s.step(600); s.dg.becomes('n'); s.step(300); assertEquals("a7a8n", s.dg.game.moves.single().move.uci)
        s.board = s.without(s.board, "e7"); s.step(600); s.put("e6", 'k'); s.step(2000); assertEquals(2, s.dg.game.moves.size); assertNull(s.dg.promotionNow); assertEquals('N', s.dg.game.position.board[0])
        // The real piece there: the half is free again by itself.
        val t = start(two, fen); t.push("a7", "a8"); t.put("a8", 'Q'); t.step(1500); assertNotNull(t.dg.promotionNow); t.step(5000); assertNull(t.dg.promotionNow)
        t.put("a8", 'R'); t.step(2000); assertEquals("still open on the board", "a7a8r", t.dg.game.moves.single().move.uci)
    }
    @Test fun aSavedGameBringsItBack() {
        for (chosen in listOf(false, true)) {
            val s = sim(fen); s.push("a7", "a8"); if (chosen) { s.dg.becomes('n'); s.step(200) }; val state = org.json.JSONObject(s.dg.saveState().toString()); assertEquals("8/P3k3/8/8/8/8/6PP/6K1", BoardFen.boardOnly(s.dg.saveFen))
            val t = Sim(bot, FallbackEngine(Random(1)), 4, latency = 100); t.dg.game.newGame(s.dg.saveFen); t.dg.restore(state); t.board = s.board; t.step(1200)
            val p = t.dg.promotionNow!!; assertEquals(if (chosen) 'N' else 'Q', p.piece); assertEquals(chosen, p.chosen); if (!chosen) { t.dg.becomes('r'); t.step(200); assertEquals('R', t.dg.promotionNow!!.piece) }
            t.step(9000); assertTrue(t.dg.expecting); assertEquals(1, t.dg.pliesPlayed)
            // Later on the pawn still stands for it.
            val w = Sim(bot, FallbackEngine(Random(1)), 5, latency = 100); w.dg.game.newGame(t.dg.saveFen); w.dg.restore(org.json.JSONObject(t.dg.saveState().toString())); w.board = t.board; w.step(3000); assertEquals(io.github.excusemi.evo.chesscore.OtbPhase.PLAYING, w.dg.game.phase); assertNull(w.dg.trouble)
        }
        // The question about the draw comes back too.
        val f = "8/5P1k/5K2/8/8/8/8/8 w - - 0 1"; val s = start(bot, f); s.push("f7", "f8"); val t = Sim(bot, FallbackEngine(Random(1)), 4, latency = 100); t.dg.game.newGame(s.dg.saveFen); t.dg.restore(org.json.JSONObject(s.dg.saveState().toString())); t.board = s.board; t.step(3000); assertTrue(t.dg.promotionNow!!.draw); assertNull(t.dg.ended)
    }
    @Test fun aSavedGameSaysWhatBelongsOnHisSquare() {
        val f = "7k/8/8/8/8/7P/p5P1/6K1 b - - 0 1"
        for (go in listOf(false, true)) {
            val s = start(bot, f, mover("a2a1q")); var n = 0; while (!s.dg.expecting && n++ < 60) s.step(200); s.push("a2", "a1", 'p'); if (go) { s.dg.closePromotion(); s.step(300) }
            fun again(o: Sim) = Sim(bot, FallbackEngine(Random(1)), 4, latency = 100).also { t -> t.dg.game.newGame(o.dg.saveFen); t.dg.restore(org.json.JSONObject(o.dg.saveState().toString())); t.board = o.board; t.step(15_000) }
            val t = again(again(s)); assertEquals("promo_belongs", t.dg.note?.msg?.key); assertEquals("a1", t.dg.note!!.msg.args.last())
            t.put("a1", 'q'); t.step(1000); assertNull(t.dg.note?.takeIf { it.msg.key == "promo_belongs" })
            val u = again(s); u.board = u.without(u.board, "g1"); u.step(600); u.put("h2", 'K'); u.step(2000); assertEquals(1, u.dg.game.moves.size); assertNull(u.dg.note?.takeIf { it.msg.key == "promo_belongs" })
        }
    }
    @Test fun theSaveKnowsWhatItBecame() { val s = sim(fen); s.push("a7", "a8"); val a = s.dg.saveKey(); s.dg.becomes('n'); val b = s.dg.saveKey(); assertNotEquals(a, b); s.step(4500); assertNotEquals(b, s.dg.saveKey()) }
    @Test fun theLightSaysWhereItGoes() {
        val s = sim(fen); s.push("a7", "a8"); assertEquals(Status.SETUP_MISSING.color, s.dg.frame(s.time).colors[0]); s.put("a8", 'Q'); s.step(400); assertNotEquals(Status.SETUP_MISSING.color, s.dg.frame(s.time).colors[0])
    }
    @Test fun afterTheCrystalBallTheMomentComes() {
        val s = sim(fen); s.dg.hands.getValue(PieceColor.WHITE).restore(listOf(CardType.CRYSTAL_BALL), 9); assertTrue(s.dg.playCard(PieceColor.WHITE, 0)); s.step(3000); s.push("a7", "a8"); s.step(2000); assertTrue(s.dg.trying); assertNull(s.dg.promotionNow)
        s.dg.keepMove(); s.step(400); assertFalse(s.dg.promotionNow!!.chosen); s.dg.becomes('n'); s.step(200); assertEquals('N', s.dg.promotionNow!!.piece); s.step(9000); assertTrue(s.dg.expecting)
    }
    @Test fun lookBackShowsTheChosenPiece() {
        val dir = kotlin.io.path.createTempDirectory("tape").toFile(); val s = sim(fen); s.tape = Tape.open(dir, "p", s.setup, s.dg, { it.run() }, { s.time }, 5000)!!; Tape.fault = null
        s.push("a7", "a8"); assertEquals("a7a8q", Tape.list(dir).single().getString("moves")); s.dg.becomes('r'); s.step(6000); s.dg.resign(PieceColor.BLACK); s.step(500); assertNull(Tape.fault)
        val g = Replay.open(dir, "p")!!; assertEquals("a7a8r", g.moves[0].uci); assertEquals('R', g.positions[1].board[0]); assertEquals("a8=R", s.dg.game.moves[0].pgn.take(4)); dir.deleteRecursively()
    }
}
