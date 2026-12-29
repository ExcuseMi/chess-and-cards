package io.github.excusemi.evo.chesscore

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A move and its answer in one go: the piece that is taken back never stood on the square where it is taken. */
class OneGoTest {
    private fun at(fen: String, expect: String? = null, pairs: Boolean = false, battle: Boolean = false) =
        Hand(OtbGame(OtbConfig(startFen = fen, battle = battle))).setup().also { it.settle(); it.clear(); it.game.expecting = expect?.let { u -> it.game.option(u)!! }; it.game.pairs = pairs }
    private fun Hand.fine() = assertTrue(of<OtbEvent.Illegal>().isEmpty() && game.illegal == null && of<OtbEvent.MoveCorrected>().isEmpty() && of<OtbEvent.TakeBack>().isEmpty(), "$events")

    // Black takes the knight on e5 with the pawn of d6; White's pawn on f4 takes back.
    private val pawns = "4k3/8/3p4/4N3/5P2/8/8/4K3 b - - 0 1"

    @Test fun `any order of hands counts both`() {
        for (l in listOf("-e5|-d6|-f4|+e5P", "-e5|-f4|+e5P|-d6", "-d6|-e5|-f4|+e5P", "-f4|-e5|+e5P|-d6", "-e5 -d6|-f4 +e5P", "-e5 -d6 -f4 +e5P", "-f4|-d6|-e5|+e5P")) {
            val h = at(pawns, "d6e5"); for (x in l.split("|")) h.step(x); h.hold(700)
            assertEquals(listOf("dxe5", "fxe5"), h.sans(), l); h.fine()
        }
    }

    @Test fun `the first counts at once and the answer after its hold`() {
        val h = at(pawns, "d6e5").step("-e5 -d6 -f4 +e5P")
        assertEquals(listOf("dxe5"), h.sans()); assertTrue(h.game.replying)
        h.hold(170); assertEquals(1, h.sans().size); h.hold(340); assertEquals(listOf("dxe5", "fxe5"), h.sans()); assertTrue(!h.game.replying)
        // The app is not ready with the first: the answer waits.
        val w = at(pawns, "d6e5"); w.step("-e5 -d6 -f4 +e5P"); w.game.busy = true; w.hold(3000); assertEquals(1, w.sans().size); w.game.busy = false; w.hold(170); assertEquals(2, w.sans().size)
    }

    @Test fun `another answer than taking back counts too, after the usual hold`() {
        val h = at(pawns, "d6e5").step("-e5 -d6 +e5p -e1 +e2K")
        h.hold(500); assertEquals(listOf("dxe5"), h.sans()); h.hold(500); assertEquals(listOf("dxe5", "Ke2"), h.sans()); h.fine()
        // First the own move, then the opponent's.
        val k = at(pawns, "d6e5").step("-e1").step("+e2K").step("-e5").step("-d6").step("+e5p").settle()
        assertEquals(listOf("dxe5", "Ke2"), k.sans()); k.fine()
    }

    @Test fun `nothing is wrong while the hands are busy, and then the usual help`() {
        val h = at(pawns, "d6e5").step("-e5").step("-f4").step("+e5P", 7500)
        h.fine(); assertTrue(h.game.midway(h.t)); assertEquals(emptyList(), h.sans())
        h.hold(1500); assertEquals(1, h.of<OtbEvent.Illegal>().size)
        h.step("-d6").hold(900); assertEquals(listOf("dxe5", "fxe5"), h.sans()); assertEquals(null, h.game.illegal)
        // Without a move to expect the board is wrong as soon as always.
        assertEquals(1, at(pawns).step("-e5").step("-f4").step("+e5P", 3300).of<OtbEvent.Illegal>().size)
    }

    @Test fun `taking back counts after 400 ms, other moves after 800`() {
        val fen = "4k3/8/3p4/4N3/5P2/8/8/4K3 b - - 0 1"
        val h = at(fen).step("-e5 -d6 +e5p").settle(); h.step("-e5 -f4 +e5P", 340); assertEquals(1, h.sans().size); h.hold(510); assertEquals(2, h.sans().size)
        val o = at(fen).step("-e5 -d6 +e5p").settle(); o.step("-e1 +e2K", 340); o.hold(510); assertEquals(1, o.sans().size); o.hold(340); assertEquals(2, o.sans().size)
    }

    /** A queen slid from d1 over d4, where she could take back, on to d7: 250 ms a square, also with a stop on the way. */
    @Test fun `sliding over the square is not taking back`() {
        val fen = "4k3/3p4/8/4p3/3N4/8/8/3QK3 b - - 0 1"
        for (ms in listOf(60L, 120L, 180L, 250L, 340L, 500L)) for (known in listOf(false, true)) {
            val h = at(fen, "e5d4".takeIf { !known }); if (known) h.step("-d4 -e5 +d4p").settle()
            h.step(if (known) "-d1" else "-d4 -e5 -d1"); if (known) h.step("-d4")
            fun over(sq: String, p: Char) { val b = BoardFen.expand(h.placement)!!; b[BoardFen.index(sq)] = p; h.placement = BoardFen.compress(b) }
            // The board reads every 170 ms: what stands there at that moment.
            val way = listOf("d2", "d3", "d4", "d5", "d6"); val from = h.t
            while (h.t - from < way.size * ms) { val i = ((h.t - from) / ms).toInt(); over(way[i], 'Q'); h.hold(170); over(way[i], ' ') }
            over("d7", 'Q'); h.hold(170); assertTrue(h.sans().size <= 1, "$ms ms a square, known=$known: ${h.sans()}")
        }
    }

    @Test fun `check, promotion and en passant`() {
        // The rook takes on e1 with check: only what is legal then counts.
        val c = at("4r1k1/8/8/8/8/8/8/3QR1K1 b - - 0 1", "e8e1").step("-e1 -e8 -d1").step("+e1Q").settle(); assertEquals(listOf("Rxe1+", "Qxe1"), c.sans()); c.fine()
        val b = at("4r1k1/8/8/8/8/8/P7/3QR1K1 b - - 0 1", "e8e1").step("-e1 -e8 +e1r -a2 +a3P").settle(); assertEquals(emptyList(), b.sans())
        // Black's pawn takes and becomes a queen, White takes her: she was never on the board.
        val r = at("6k1/8/8/8/8/8/1p6/R1Q1K3 b - - 0 1", "b2a1q").step("-a1").step("-b2").step("-c1").step("+a1Q").settle(); assertEquals(listOf("bxa1=Q", "Qxa1"), r.sans()); r.fine()
        // The answer is a pawn that takes and promotes; a pawn standing there means a queen, and holds as long as always.
        val a = at("1r2k3/P7/1N6/8/8/8/8/1R2K3 b - - 0 1", "b8b6"); a.step("-b6 -b8").step("-b1 +b6R").settle(); assertEquals(listOf("Rxb6", "Rxb6"), a.sans()); a.fine()
        val s = at("nr2k3/P7/1N6/8/8/8/8/4K3 b - - 0 1", "b8b6").step("-b6 -b8 +b6r -a7 +b8P").settle(); assertEquals(emptyList(), s.sans(), "a7-b8 takes nothing any more")
        // En passant is the answer: black goes d7-d5, White takes it on d6.
        val e = at("4k3/3p4/8/4P3/8/8/8/4K3 b - - 0 1", "d7d5").step("-d7").step("-e5").step("+d6P").settle(); assertEquals(listOf("d5", "exd6"), e.sans()); e.fine()
        // En passant is the first move, taken back on its square.
        val f = at("4k3/8/8/8/3pP3/8/3R4/4K3 b - e3 0 1", "d4e3"); f.step("-e4").step("-d4").step("-e1 +e3K"); assertEquals(0, f.sans().size)
        val g = at("4k3/8/8/8/3pP3/8/4R3/4K3 b - e3 0 1", "d4e3").step("-e4").step("-e2").step("+e3R").step("-d4").settle(); assertEquals(listOf("dxe3", "Rxe3+"), g.sans()); g.fine()
    }

    /** Log of 28-12, 22:05: the bishop rested on f6 on its way from e7 to g5, that counted as its move, and the pawn on h4 took it back. */
    @Test fun `a rest on the way does not refuse the answer`() {
        val fen = "rnbqk2r/pp1nbppp/2pp4/4p1N1/2B1P2P/2N3P1/PPPP1P2/R1BQ1RK1 b kq - 0 1"
        for (l in listOf("-e7|+f6b#|-g5|-f6|+f6b|-f6|-h4|+g5P", "-e7|+f6b#|-g5|-f6|-h4|+g5P", "-e7|+f6b#|-f6|-g5|-h4|+g5P", "-e7|+f6b#|-h4|-g5|-f6|+g5P", "-e7|+f6b#|-g5 -f6 -h4 +g5P")) for (ms in listOf(340L, 1500L)) {
            val h = at(fen, "e7g5"); for (x in l.split("|")) h.step(x.removeSuffix("#"), if (x.endsWith("#")) 4800 else ms)
            h.hold(1400); assertEquals(listOf("Bxg5", "hxg5"), h.sans(), "$l $ms"); assertTrue(h.of<OtbEvent.Illegal>().isEmpty() && h.game.illegal == null, "$l $ms ${h.events}")
        }
        // Only slid on, without an answer, as always; and still stuck there is not the move.
        val s = at(fen, "e7g5").step("-e7").step("+f6b", 4800); s.step("-g5").step("-f6").step("+g5b").settle(); assertEquals(listOf("Bxg5"), s.sans())
        val w = at(fen, "e7g5").step("-e7").step("+f6b", 4800); w.step("-g5").step("-h4").step("+g5P").hold(1400); assertTrue("Bxg5" !in w.sans())
    }

    @Test fun `mate has no answer`() {
        val h = at("6k1/8/8/8/8/5q1p/5PP1/6K1 b - - 0 1", "f3g2").step("-g2 -f3 -g1").step("+g2K"); h.hold(1000); assertEquals(emptyList(), h.sans())
        h.step("-g2 +g1K +g2q").settle(); assertEquals(listOf("Qxg2#"), h.sans()); assertEquals(OtbPhase.GAME_OVER, h.game.phase)
    }

    @Test fun `two people, one pair counts and two do not`() {
        val h = at(pawns, pairs = true).step("-e5").step("-d6").step("-f4").step("+e5P"); assertEquals(0, h.sans().size); h.hold(680); assertEquals(listOf("dxe5", "fxe5"), h.sans()); h.fine()
        // Which piece Black chose on a1 cannot be seen: nothing is guessed.
        val p = at("6k1/8/8/8/8/8/1p6/R1Q1K3 b - - 0 1", pairs = true).step("-a1 -b2 -c1 +a1Q").settle(); assertEquals(emptyList(), p.sans())
        // Both pawns only lifted, White's on a3 still there: that looks like b4xa3 b2xa3.
        for (x in listOf(null, "b4a3")) { val l = at("4k3/8/8/8/1p6/P1P5/1P6/4K3 b - - 0 1", x, pairs = x == null).step("-b4 -b2").settle(); assertEquals(emptyList(), l.sans()); l.step("-a3").step("+a3P").settle(); assertEquals(listOf("bxa3", "bxa3"), l.sans()) }
        // Off, and in Battle: as before.
        assertEquals(0, at(pawns).step("-e5 -d6 -f4 +e5P").settle().sans().size)
        assertEquals(0, at(pawns, "d6e5", pairs = true, battle = true).step("-e5 -d6 -f4 +e5P").settle().sans().size)
    }

    @Test fun `one and two moves taken back`() {
        val h = at(pawns, "d6e5").step("-e5 -d6 -f4 +e5P").settle(); h.clear(); h.game.expecting = null
        h.game.takeBack(h.t); h.step("-e5 +e5p +f4P").settle(); assertEquals(listOf("dxe5"), h.sans()); assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
        h.step("-f4 -e5 +e5P").settle(); assertEquals(listOf("dxe5", "fxe5"), h.sans())
        h.game.takeBack(h.t); h.game.takeBack(h.t); h.step("-e5 +e5N +d6p +f4P").settle(); assertEquals(emptyList(), h.sans()); assertEquals(null, h.game.illegal)
    }

    /** Thousands of captures and what takes back, in every order hands can do it, fast and slow. */
    @Test fun `never a wrong move and never illegal`() {
        val rnd = Random(8); val seen = IntArray(4); val total = HashMap<String, Int>(); var wrong = 0; var illegal = 0
        while (seen[0] < 3000 || seen[1] < 3000) {
            var pos = ChessPosition.fromFen(STANDARD_START_FEN)
            for (ply in 0 until 80) {
                val legal = pos.legalMoves; if (legal.isEmpty()) break
                val list = legal.filter { it.captured != null }.mapNotNull { m -> pos.play(m).legalMoves.filter { it.captured != null && it.to == m.to }.randomOrNull(rnd)?.let { m to it } }
                list.randomOrNull(rnd)?.let { (m, r) ->
                    val two = rnd.nextBoolean(); val h = Hand(OtbGame(OtbConfig(startFen = pos.fen))).setup().also { it.settle(); it.clear() }
                    if (two) h.game.pairs = true else h.game.expecting = h.game.option(m.uci)
                    // Off: the taken piece, who takes it and who takes back; on: only the last. A piece can also be put down on its way.
                    val x = m.to; val put = r.promotion?.let { if (r.piece.isUpperCase()) it.uppercaseChar() else it.lowercaseChar() } ?: r.piece
                    val steps = listOf("-" + m.captureSquare, "-" + m.from, "-" + r.from, "+$x$put")
                    val order = steps.shuffled(rnd).let { o -> var l = o; while (l.indexOf(steps[3]) < l.indexOf(steps[2]) || x == m.captureSquare && l.indexOf(steps[3]) < l.indexOf(steps[0])) l = l.shuffled(rnd); l }
                    val joined = StringBuilder(order[0]); for (s in order.drop(1)) joined.append(if (rnd.nextInt(5) == 0) " " else "|").append(s)
                    for (s in joined.split("|")) h.step(s, listOf(170L, 340, 510, 900, 1500, 3500).random(rnd))
                    // The app keeps up between two readings, as it does.
                    h.hold(1400); seen[if (two) 1 else 0]++; total[order.joinToString(" ") { it.take(1) + when (it) { steps[0] -> "taken"; steps[1] -> "taker"; steps[2] -> "answer"; else -> "square" } }] = 1
                    val got = h.game.moves.map { it.move.uci }; val said = h.of<OtbEvent.MovePlayed>().map { it.move.move.uci }
                    // Two people, and more than one way to this board: a promotion that nobody saw, or two pawns that met on the left or on the right.
                    val ways = if (!two) 1 else legal.filter { it.captured != null }.sumOf { a -> pos.play(a).let { n -> n.legalMoves.count { it.captured != null && it.to == a.to && it.placementAfter == h.placement } } }
                    if (ways > 1) { seen[2]++; if (got.isNotEmpty() && got != listOf(m.uci, r.uci)) wrong++ else if (got.isEmpty()) seen[3]++ }
                    // Too short to see that the square was empty, and it looks the same as before: nothing is guessed.
                    else if (got.isEmpty() && h.placement.let { p -> val a = BoardFen.expand(p)!!; val b = pos.board; (0 until 64).all { a[it] == b[it] || a[it] == ' ' } }) seen[3]++
                    else {
                        if (got != listOf(m.uci, r.uci) || said != got || h.of<OtbEvent.MoveCorrected>().isNotEmpty() || h.of<OtbEvent.TakeBack>().isNotEmpty()) { wrong++; if (wrong < 6) println("WRONG ${pos.fen} ${m.uci} ${r.uci} two=$two $joined got=$got said=$said") }
                        if (h.of<OtbEvent.Illegal>().isNotEmpty()) { illegal++; if (illegal < 6) println("ILLEGAL ${pos.fen} ${m.uci} ${r.uci} two=$two $joined") }
                    }
                }
                pos = pos.play(legal.random(rnd))
            }
        }
        println("one go: ${seen[0]} against the computer, ${seen[1]} with two people (${seen[2]} where two pairs fit), ${seen[3]} left to the old way, ${total.size} orders, wrong $wrong, illegal $illegal")
        assertEquals(0, wrong); assertEquals(0, illegal)
    }
}
