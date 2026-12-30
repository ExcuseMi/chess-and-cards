package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.Freestyle
import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Freestyle chess (owner, 2026-12-30): another start every game; the rules themselves are in chesscore's FreestyleTest. */
class FreestyleGameTest {
    /** Castles as soon as it can, and until then clears the way: no king or rook moves. */
    private class Castler(seed: Int) : Engine {
        val rnd = Random(seed); val dull = FallbackEngine(Random(seed))
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val l = position.legalMoves; val m = l.firstOrNull { it.castle } ?: l.filter { it.piece.lowercaseChar() !in "kr" }.ifEmpty { null }?.random(rnd) ?: return dull.analyze(position, elo, oppoElo)
            return Analysis(listOf(m to .9f) + l.filter { it.uci != m.uci }.map { it to .1f / l.size }, floatArrayOf(.3f, .4f, .3f)) }
    }
    private fun choices(m: Mode, two: Boolean = false) = NewGame(two = two, freestyle = true).with(m)
    private val none = Help(ThreatHelp.OFF, cards = false, eval = EvalMode.OFF, earning = false)

    @Test fun itIsChosenWithTheGame() {
        val rows = (0 until 200).map { choices(Mode.CLASSIC).build(Rules(), Random(it)).row }; assertTrue(rows.all { it in 0 until 960 && it != Freestyle.NORMAL }); assertTrue(rows.toSet().size > 150)
        val s = choices(Mode.ALLIES).build(Rules(), Random(4)); assertEquals(s.row, GameSetup.parse(s.toJson().toString()).row); assertTrue(NewGame.from(s).freestyle); assertTrue(NewGame.parse(choices(Mode.CLASSIC).toJson().toString())!!.freestyle)
        assertTrue("a rematch has another start", (0 until 20).map { s.rematch(Random(it)).drawn(Random(it)).row }.toSet().size > 15)
        assertFalse(choices(Mode.BATTLE).build(Rules(), Random(1)).freestyle); assertFalse(NewGame().build(Rules(), Random(1)).freestyle); assertFalse(NewGame.from(NewGame().build(Rules(), Random(1))).freestyle)
        val known = s.copy(white = s.white.copy(who = "a"), black = s.black.copy(who = "b")); assertTrue(Ratings.counts(known))
    }

    /** A level of its own, one for with and without cards; the others stay as they are. */
    @Test fun aLevelOfItsOwn() {
        val r = Ratings(); val W = PieceColor.WHITE
        fun game(id: String, m: Mode, free: Boolean) = NewGame(freestyle = free, who1 = "a", level = 1000).with(m).build(Rules(), Random(1)).let { r.count(id, it, W, 1000, false) }
        game("1", Mode.CLASSIC, false); val classic = r.of("a")!!.get(Mode.CLASSIC); assertEquals(Mode.FREESTYLE, game("2", Mode.CLASSIC, true).getValue(W).mode); game("3", Mode.ALLIES, true)
        assertEquals(classic, r.of("a")!!.get(Mode.CLASSIC)); assertEquals(0, r.of("a")!!.get(Mode.ALLIES).games); assertEquals(2, r.of("a")!!.get(Mode.FREESTYLE).games)
        val again = Ratings(r.json().toString()); assertEquals(r.of("a")!!.get(Mode.FREESTYLE), again.of("a")!!.get(Mode.FREESTYLE)); assertEquals(Mode.FREESTYLE, again.did("3").getValue(W).mode)
        val s = NewGame(freestyle = true, who1 = "a").with(Mode.ALLIES).build(Rules(), Random(1)); assertEquals(Mode.ALLIES, s.mode)
        val p = Past.of("3", 5L, s, W, "checkmate", 40, again.did("3"), "") { 1000 }.getValue("a"); assertEquals(Mode.FREESTYLE, p.mode); assertEquals(p, Past.of(p.json().toString()))
    }

    /** Whole games with hands on the board, with and without cards: never a wrong board, both sides castle, and Review has the same game. */
    @Test fun wholeGames() {
        var castles = 0; var still = 0
        for (q in 1..6) { val d = java.nio.file.Files.createTempDirectory("free").toFile().apply { deleteOnExit() }; val setup = choices(if (q % 2 == 0) Mode.ALLIES else Mode.CLASSIC).build(Rules(), Random(q)); val s = Sim(setup, Castler(q), q, latency = 100)
            s.tape = Tape.open(d, "f", s.setup, s.dg, java.util.concurrent.Executor { it.run() }, { s.time }, 1L)!!; s.run(60); if (s.dg.ended == null) { s.dg.resign(PieceColor.WHITE); s.step(1000) }
            assertTrue("$q: ${s.dg.game.moves.size}", s.dg.game.moves.size > 15); assertEquals(Freestyle.fen(setup.row), s.dg.game.moves[0].fenBefore)
            val c = s.dg.game.moves.filter { it.move.castle }; castles += c.size; still += c.count { it.move.from == it.move.to }
            val r = Replay.open(d, "f")!!; assertEquals(s.dg.game.moves.map { it.move.uci }, r.moves.map { it.uci }); assertEquals(s.dg.game.position.fen, r.positions.last().fen); assertTrue(r.work(FallbackEngine(Random(1)), Rules()))
            val pgn = GameShare.pgn(r) { "x" }; assertTrue(pgn, "[Variant \"Chess960\"]" in pgn && "[SetUp \"1\"]" in pgn && "[FEN \"${Freestyle.fen(setup.row).substringBefore(' ')} w KQkq - 0 1\"]" in pgn); assertEquals(c.isNotEmpty(), "O-O" in pgn) }
        assertTrue("$castles", castles >= 4)
    }

    /** On the screen: the king to his own rook, or to the square he goes to when he cannot walk there himself. */
    @Test fun byTouch() {
        var castles = 0; var n = 0
        for (q in 1..4) { val s = Sim(choices(Mode.CLASSIC).build(Rules(), Random(q)).copy(clock = false), Castler(q), q, latency = 100); val hand = TouchHand { s.board = it }; val slid = ArrayList<List<Pair<String, String>>>()
            s.dg.game.sure = true; s.onStep = { t -> hand.follow(s.dg, t)?.let { slid += it } }; hand.start(s.dg); s.step(3000); assertEquals(OtbPhase.PLAYING, s.dg.game.phase); assertEquals(Freestyle.fen(s.setup.row).substringBefore(' '), BoardFen.compress(hand.board))
            val e = Castler(q + 50); var wait = 0
            for (k in 0 until 200) { val d = s.dg; if (d.ended != null || d.game.moves.size > 50) break
                if (d.isBot(d.sideToMove) || !hand.may(d)) { s.step(400); assertTrue("stands still: ${d.status.key}", ++wait < 200); continue }
                wait = 0; val m = e.analyze(d.game.position, 1000, 1000).best!!; val was = d.game.moves.size
                for (sq in listOf(m.from, m.rook ?: m.to)) { assertTrue(hand.down(sq, d)); hand.up(sq, false, d); s.step(600) }
                s.step(600); assertEquals(m.uci, d.game.moves[was].move.uci); assertNull(d.game.illegal); if (m.castle) castles++; n++
                if (d.promotionNow != null) { d.closePromotion(); s.step(600) } }
            assertTrue(slid.flatten().all { it.first != it.second }) }
        assertTrue("$castles in $n", castles >= 3)
        // One step beside him is a step; onto the rook is castling.
        for ((to, uci) in listOf("g1" to "f1g1", "h1" to "f1h1")) { val s = own("4k3/8/8/8/8/8/8/R4K1R w HA - 0 1"); val hand = TouchHand { s.board = it }; s.dg.game.sure = true; hand.start(s.dg); s.step(1000)
            hand.down("f1", s.dg); hand.up("f1", false, s.dg); s.step(1000); assertTrue(s.dg.game.liftedPiece!!.targetSquares.containsAll(listOf("g1", "h1", "a1"))); hand.down(to, s.dg); hand.up(to, false, s.dg); s.step(1500); assertEquals(listOf(uci), s.dg.game.moves.map { it.move.uci }) }
    }

    private fun own(fen: String) = Sim(GameSetup(PlayerSetup(help = none), PlayerSetup(help = none)), FallbackEngine(Random(1)), 2).also { s -> s.board = fen.substringBefore(' '); s.dg.game.newGame(fen); s.step(3000) }
    private fun put(s: Sim, vararg p: Pair<String, Char>) { val b = BoardFen.expand(s.board)!!; for ((sq, c) in p) b[BoardFen.index(sq)] = c; s.board = BoardFen.compress(b) }
    private fun over(s: Sim): Map<String, Set<Int>> { val f = (0..200).map { s.dg.frame(s.time + it * 25L).colors }; return (0 until 64).associate { i -> BoardFen.square(i) to f.map { it[i] }.toSet() }.filterValues { it != setOf(0) } }

    /** King first or rook first, and then a long pause: the first half counted as a move of its own, and becomes the castling. */
    @Test fun aPauseInTheMiddle() {
        val fen = "4k3/8/8/8/8/8/8/R4K1R w HA - 0 1"
        val a = own(fen); put(a, "f1" to ' '); a.step(300); put(a, "g1" to 'K'); a.step(4000); assertEquals("f1g1", a.dg.game.moves.single().move.uci); put(a, "h1" to ' '); a.step(1500); assertTrue("shows where the rook goes: ${over(a)}", "f1" in over(a)); put(a, "f1" to 'R'); a.step(2500); assertEquals(listOf("f1h1"), a.dg.game.moves.map { it.move.uci })
        val b = own("4k3/8/8/8/8/8/8/R4K1R w HA - 0 1"); put(b, "a1" to ' '); b.step(300); put(b, "d1" to 'R'); b.step(4000); assertEquals("a1d1", b.dg.game.moves.single().move.uci); put(b, "f1" to ' '); b.step(1500); put(b, "c1" to 'K'); b.step(2500); assertEquals(listOf("f1a1"), b.dg.game.moves.map { it.move.uci })
        for (s in listOf(a, b)) assertEquals(0, s.count(Ev.ILLEGAL_MOVE) + s.count(Ev.PIECE_KNOCKED))
    }

    /** The other side castles: what has to be picked up blinks, both when they change places, only the rook when the king stands right. */
    @Test fun theOtherSideCastles() {
        for ((fen, uci, pieces) in listOf(Triple("4k3/8/8/8/8/8/8/5KR1 w G - 0 1", "f1g1", "f1g1"), Triple("4k3/8/8/8/8/8/8/6KR w H - 0 1", "g1h1", "h1"), Triple("4k3/8/8/8/8/8/8/1RK5 w B - 0 1", "c1b1", "b1"))) {
            val want = object : Engine { val dull = FallbackEngine(Random(3)); override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int) = position.move(uci)?.let { Analysis(listOf(it to 1f), floatArrayOf(.3f, .4f, .3f)) } ?: dull.analyze(position, elo, oppoElo) }
            val s = Sim(GameSetup(PlayerSetup(PlayerKind.MAIA, 800, help = none), PlayerSetup(help = none)), want, 2); s.board = fen.substringBefore(' '); s.dg.game.newGame(fen); for (i in 0 until 60) { s.step(200); if (s.count(Ev.BOT_MOVE_SHOWN) > 0) break }
            s.step(1500); val o = over(s); val blink = pieces.chunked(2).toSet(); assertEquals(uci, blink, o.filterValues { 0 in it }.keys); assertTrue("$uci $o", (blink + s.dg.game.position.move(uci)!!.rookTo!!).all { it in o })
            val m = s.dg.game.position.move(uci)!!; put(s, *blink.map { it to ' ' }.toTypedArray()); s.step(800); s.board = m.placementAfter; s.step(2500); assertEquals(listOf(uci), s.dg.game.moves.map { it.move.uci }); assertEquals(0, s.count(Ev.WRONG_BOT_MOVE) + s.count(Ev.ILLEGAL_MOVE)) }
    }

    /** The network has no word for this castling: it weighs as much as the third best move, and nothing else changes. */
    @Test fun theOpponentCastlesToo() {
        val p = ChessPosition.fromFen("4k3/8/8/8/8/8/8/R4K1R w HA - 0 1"); val a = MaiaCodec.decode(p, FloatArray(MaiaCodec.POLICY) { (it * 7919 % 1000) / 300f }, floatArrayOf(0f, 0f, 0f)); assertEquals(1f, a.moves.map { it.second }.sum(), .001f)
        val plain = a.moves.filter { !it.first.castle }; assertEquals(2, a.moves.size - plain.size); for ((_, w) in a.moves.filter { it.first.castle }) assertEquals(plain[2].second, w, .0001f)
    }

    /** Marching Orders goes by where the pieces really began. */
    @Test fun theirOwnFirstSquares() {
        val s = Sim(choices(Mode.ALLIES).build(Rules(), Random(8)), FallbackEngine(Random(1)), 2, latency = 100); s.step(3000); val row = Freestyle.row(s.setup.row)
        assertEquals(row.indices.filter { row[it] != 'K' }.map { "${'a' + it}1" }.toSet(), s.dg.marchers(PieceColor.WHITE).toSet())
    }
}
