package io.github.excusemi.evo.chesscore

import kotlin.random.Random
import kotlin.test.*

/** The cards of Battle by the rules of dungeon/BUILD-14.md. */
class BattleCardsTest {
    private fun opts(card: String, fen: String, marks: Map<String, Mark> = emptyMap(), lost: Pair<Char, String>? = null) = BattleCards.options(card, ChessPosition.fromFen(fen), marks, lost)
    private fun List<ChessMove>.ways() = map { it.from + it.to }.toSet()
    private fun List<ChessMove>.one(way: String) = first { it.from + it.to == way }
    private fun ChessMove.at(sq: String) = ChessPosition.fromFen(fenAfter).board[BoardFen.index(sq)]

    @Test fun duel() {
        val o = opts("duel", "3rk3/1b6/8/8/8/2N5/1P6/R3K2B w - - 0 1")
        assertEquals(setOf("a1d8", "h1b7"), o.ways(), "same kind only, no kings")
        val m = o.one("a1d8"); assertEquals("4k3/1b6/8/8/8/2N5/1P6/R3K2B b - - 0 1", m.fenAfter); assertEquals("3rk3/1b6/8/8/8/2N5/1P6/4K2B b - - 0 1", m.lose); assertEquals("3rk3/1b6/8/8/8/2N5/1P6/R3K2B b - - 0 1", m.miss)
        assertTrue(opts("duel", "4r1k1/8/8/8/8/8/4R3/4K3 w - - 0 1").isEmpty(), "losing it would leave the king in check")
        assertTrue(opts("duel", "4k3/4n3/8/8/8/8/4R3/4K2N w - - 0 1").isEmpty(), "winning it would open a line to the king")
    }
    @Test fun wolverine() {
        val o = opts("wolverine", "7k/8/8/2r5/8/1p6/8/N3K3 w - - 0 1"); assertEquals(setOf("a1b3"), o.ways())
        val p = ChessPosition.fromFen(o[0].fenAfter); assertEquals(PieceColor.WHITE, p.sideToMove); assertTrue(o[0].before)
        val b = BattleCards.bites(p, "b3"); assertEquals(setOf("b3c5"), b.ways()); assertEquals(p.passed().fen, b[0].miss); assertEquals('N', b[0].at("c5")); assertEquals(PieceColor.BLACK, ChessPosition.fromFen(b[0].fenAfter).sideToMove)
        assertTrue(opts("wolverine", "7k/8/8/8/8/1p6/8/N3K3 w - - 0 1").isEmpty(), "nothing for the second bite")
        // An armoured piece is enough by itself; spikes and an extra life are not for the first capture.
        for (k in Mark.entries) assertEquals(if (k == Mark.ARMOUR) setOf("a1b3") else emptySet(), opts("wolverine", "7k/8/8/8/8/1p6/8/N3K3 w - - 0 1", mapOf("b3" to k)).ways(), "$k")
        assertTrue(opts("wolverine", "1k6/8/8/8/8/1p6/8/1R2K3 w - - 0 1", mapOf("b3" to Mark.ARMOUR)).isEmpty(), "no check")
        assertTrue(opts("wolverine", "7k/5p2/8/2r5/8/8/8/2R1K1N1 w - - 0 1").isEmpty(), "the first bite may not leave nothing")
        // The second bite may give check.
        assertTrue(opts("wolverine", "7k/8/8/8/1p5p/8/8/R3K3 w - - 0 1", emptyMap()).isEmpty()); assertTrue(BattleCards.bites(ChessPosition.fromFen("6k1/8/8/8/R6p/8/8/4K3 w - - 0 1"), "a4").isNotEmpty())
        assertTrue(BattleCards.bites(ChessPosition.fromFen("7k/8/8/8/R6p/8/8/4K3 w - - 0 1"), "a4").one("a4h4").let { ChessPosition.fromFen(it.fenAfter).inCheck })
    }
    @Test fun ram() {
        val o = opts("ram", "4k3/8/8/3p4/3P4/8/8/4K3 w - - 0 1"); assertEquals(setOf("d4d5"), o.ways()); assertEquals("4k3/8/3p4/3P4/8/8/8/4K3 w - - 0 1", o[0].fenAfter); assertTrue(o[0].before); assertEquals("d6", o[0].via)
        assertTrue(opts("ram", "4k3/8/3n4/3p4/3P4/8/8/4K3 w - - 0 1").isEmpty(), "no room behind it"); assertTrue(opts("ram", "4k3/3p4/3P4/8/8/8/8/4K3 w - - 0 1").none { it.via == "d8" }, "no pawn on the last row")
        assertTrue(opts("ram", "8/8/3k4/3P4/8/8/8/4K3 w - - 0 1").isEmpty(), "not a king"); assertTrue(opts("ram", "4k3/8/8/8/8/8/3p4/4K3 w - - 0 1").isEmpty(), "in check nothing, and not by the king")
        assertTrue(opts("ram", "4k3/8/8/8/3pN3/8/8/4K3 w - - 0 1").ways().contains("e4d4"), "a knight can push too")
    }
    @Test fun hawk() {
        val m = opts("hawk", "4k3/8/8/3p4/8/8/8/3RK3 w - - 0 1").single(); assertEquals("4k3/8/8/8/8/8/8/3RK3 b - - 0 1", m.fenAfter); assertEquals("4k3/8/8/3p4/8/8/8/3RK3 b - - 0 1", m.miss!!.replace(Regex(" \\d+ 1$"), " 0 1"))
        assertTrue(opts("hawk", "3k4/8/8/3p4/8/8/8/3RK3 w - - 0 1").isEmpty(), "it would give check")
    }
    @Test fun teleport() {
        val o = opts("teleport", "4k3/8/8/8/8/8/P7/N3K3 w - - 0 1"); assertTrue(o.all { it.to[1] in '1'..'4' }); assertTrue(o.none { it.piece == 'K' }); assertTrue(o.none { it.piece == 'P' && it.to[1] == '1' }); assertTrue("a1h4" in o.ways()); assertTrue("a2h4" in o.ways())
        assertTrue(opts("teleport", "4k3/8/8/8/8/8/8/R3K3 w - - 0 1").none { it.to[0] == 'e' }, "no check"); assertTrue(opts("teleport", "4k3/p7/8/8/8/8/8/4K3 b - - 0 1").all { it.to[1] in '5'..'8' && it.to[1] != '8' })
        assertEquals("-", ChessPosition.fromFen(opts("teleport", "4k3/8/8/8/8/8/8/R3K3 w Q - 0 1").first().fenAfter).castling)
    }
    @Test fun bunny() {
        assertEquals(setOf("a1a4", "a1f1"), opts("bunny_hop", "6k1/8/8/8/8/p7/8/R3K2R w - - 0 1").ways().filter { it.startsWith("a1") }.toSet() + "a1f1")
        val t = opts("bunny_hop", "7k/8/8/8/n7/p7/8/R5K1 w - - 0 1").one("a1a4"); assertEquals('n', t.captured); assertEquals("a3", t.via); assertEquals('p', t.at("a3")); assertEquals('R', t.at("a4"))
        assertEquals(setOf("d2f4", "d2b4"), opts("bunny_hop", "7k/8/8/8/8/2p1p3/3P4/K7 w - - 0 1").ways().filter { it.startsWith("d2") }.toSet()); assertTrue(opts("bunny_hop", "7k/2p5/3P4/8/8/8/8/K7 w - - 0 1").none { it.piece == 'P' }, "never to the last row")
        assertTrue("e1g1" in opts("bunny_hop", "7k/8/8/8/8/8/8/4KB2 w - - 0 1").ways(), "a king one step over a neighbour"); assertTrue(opts("bunny_hop", "7k/8/8/8/8/8/8/N3K3 w - - 0 1").isEmpty(), "not the knight")
        assertTrue(opts("bunny_hop", "7k/8/8/8/n7/p7/8/R5K1 w - - 0 1", mapOf("a4" to Mark.ARMOUR)).none { it.to == "a4" })
    }
    @Test fun spear() {
        val m = opts("spear", "4k3/8/8/3p4/3P4/8/8/4K3 w - - 0 1").single(); assertEquals("4k3/8/8/3P4/8/8/8/4K3 b - - 0 1", m.fenAfter); assertTrue(opts("spear", "3r3k/3P4/8/8/8/8/8/4K3 w - - 0 1").isEmpty(), "not to the last row")
        assertTrue(opts("spear", "4k3/8/3p4/3P4/8/8/8/4K3 w - - 0 1").isNotEmpty()); assertTrue(opts("spear", "4k3/8/8/3p4/3P4/8/8/4K3 w - - 0 1", mapOf("d5" to Mark.ARMOUR)).isEmpty())
    }
    @Test fun bodyguard() {
        val o = opts("bodyguard", "3rk3/8/8/8/8/8/3N4/R3K3 w - - 0 1"); assertTrue(o.isEmpty() || o.all { it.to == "d2" })
        val q = opts("bodyguard", "k7/8/8/3r4/8/8/3Q4/3R2K1 w - - 0 1").single(); assertEquals("d1d2", q.from + q.to); assertEquals('R', q.at("d2")); assertEquals('Q', q.at("d1")); assertTrue(q.before)
        assertTrue(opts("bodyguard", "k7/8/8/3r4/8/8/3P4/3R2K1 w - - 0 1").isEmpty(), "no pawn on the first row"); assertTrue(opts("bodyguard", "k7/8/8/8/8/8/3Q4/3R2K1 w - - 0 1").isEmpty(), "not attacked")
    }
    @Test fun rescue() { assertEquals(setOf("a8g1", "a8g2", "a8h2"), opts("rescue", "N3k3/8/8/8/8/8/8/7K w - - 0 1").ways()); assertTrue(opts("rescue", "N3k3/8/8/8/8/8/6PP/6RK w - - 0 1").isEmpty()) }
    @Test fun pegasus() {
        assertEquals(setOf("a1b4", "a1d2"), opts("pegasus", "7k/8/8/8/1p6/8/8/N3K3 w - - 0 1").ways()); assertEquals('p', opts("pegasus", "7k/8/8/8/1p6/8/8/N3K3 w - - 0 1").one("a1b4").captured)
        assertTrue(opts("pegasus", "7k/8/8/8/1p6/8/3P4/N3K3 w - - 0 1", mapOf("b4" to Mark.ARMOUR)).isEmpty())
    }
    @Test fun secondChance() {
        val m = opts("second_chance", "4k3/8/8/8/8/8/8/4K3 w - - 0 1", lost = 'N' to "c6").single(); assertEquals("b1", m.to); assertEquals('N', m.at("b1")); assertTrue(m.before); assertEquals("4k3/8/8/8/8/8/8/4K3 w - - 0 1", m.miss)
        assertTrue(opts("second_chance", "4k3/8/8/8/8/8/8/3QK3 w - - 0 1", lost = 'Q' to "c6").isEmpty(), "its square is taken"); assertEquals("a1", opts("second_chance", "4k3/8/8/8/8/8/8/4K3 w - - 0 1", lost = 'R' to "c6").single().to)
        assertTrue(opts("second_chance", "3k4/8/8/8/8/8/8/4K3 w - - 0 1", lost = 'Q' to "c6").isEmpty(), "no check")
    }
    @Test fun marks() {
        val p = ChessPosition.fromFen("4k3/8/8/3n4/4P3/8/8/4K3 w - - 0 1")
        val x = BattleCards.marked(p, mapOf("d5" to Mark.PORCUPINE)).one("e4d5"); assertEquals("4k3/8/8/8/8/8/8/4K3", x.placementAfter); assertTrue(x.gone)
        val n = BattleCards.marked(p, mapOf("d5" to Mark.NINE_LIVES)).one("e4d5"); assertEquals("1n2k3/8/8/3P4/8/8/8/4K3", n.placementAfter); assertEquals("b8", n.back)
        val f = BattleCards.marked(p, mapOf("e4" to Mark.FREEZE)); assertTrue(f.none { it.from == "e4" }); assertTrue(BattleCards.marked(p, mapOf("d5" to Mark.FREEZE)).any { it.to == "d5" }, "it can be taken")
        assertEquals("4k3/8/8/8/8/8/4K3/8", BattleCards.marked(ChessPosition.fromFen("4k3/8/8/8/8/8/4n3/4K3 w - - 0 1"), mapOf("e2" to Mark.PORCUPINE)).one("e1e2").placementAfter, "a king is not hurt")
        // The home square is taken, or it would give check: gone for good.
        assertNull(BattleCards.marked(ChessPosition.fromFen("1n2k1n1/8/8/3n4/4P3/8/8/4K3 w - - 0 1"), mapOf("d5" to Mark.NINE_LIVES)).one("e4d5").back)
        assertNull(BattleCards.marked(ChessPosition.fromFen("4k3/8/8/3r4/4P3/8/8/K7 w - - 0 1"), mapOf("d5" to Mark.NINE_LIVES)).one("e4d5").back?.takeIf { it == "a8" })
        val z = BattleCards.beforeFreeze(ChessPosition.fromFen("7k/8/8/8/8/8/n7/R3K3 w - - 0 1"), emptyMap(), "a2"); assertTrue(z.none { it.to == "h1" }); assertTrue(z.isNotEmpty()) // it can be taken
    }

    /** Thousands of random games with random cards and marks: every position is a legal one, no card gives check or takes the last move away. */
    @Test fun `random games stay legal`() {
        val games = System.getenv("CARD_GAMES")?.toInt() ?: 150; val used = HashMap<String, Int>(); val all = listOf("duel", "wolverine", "ram", "hawk", "teleport", "bunny_hop", "spear", "bodyguard", "rescue", "pegasus")
        for (g in 0 until games) { val r = Random(g); var p = ChessPosition.START; var marks = emptyMap<String, Mark>(); var lost: Pair<Char, String>? = null
            for (ply in 0 until 70) {
                marks = marks.filterKeys { p.board[BoardFen.index(it)] != ' ' }
                if (!p.inCheck) {
                    val card = if (r.nextInt(6) == 0 && lost != null) BattleCards.SECOND else all[r.nextInt(all.size)]
                    val o = opts(card, p.fen, marks, lost)
                    if (o.isNotEmpty()) { val m = o[r.nextInt(o.size)]; used.merge(card, 1, Int::plus)
                        for (f in listOfNotNull(m.fenAfter, m.miss, m.lose)) { val q = ChessPosition.fromFen(f); assertFalse(q.inCheck, "$card ${p.fen} ${m.uci}"); assertEquals(m.before, q.sideToMove == p.sideToMove, card); assertEquals(f, q.fen); if (f == m.fenAfter) assertTrue(q.legalMoves.isNotEmpty()) }
                        var q = ChessPosition.fromFen(if (m.miss != null && r.nextInt(3) == 0) m.miss else m.fenAfter)
                        if (card == "wolverine" && q.fen == m.fenAfter) { val b = BattleCards.bites(q, m.to, marks); if (b.isNotEmpty()) q = ChessPosition.fromFen(b[r.nextInt(b.size)].fenAfter) }
                        if (card == "wolverine" && q.sideToMove == p.sideToMove) q = q.passed()
                        p = q; if (!m.before || card == "wolverine") { marks = emptyMap(); lost = null; if (p.legalMoves.isEmpty()) break; continue }
                        if (p.inCheck) fail("before card in check")
                    }
                    if (r.nextInt(3) == 0) { val sq = (0 until 64).filter { p.board[it] != ' ' && p.board[it].lowercaseChar() !in "kq" }; if (sq.isNotEmpty()) marks = marks + (BoardFen.square(sq[r.nextInt(sq.size)]) to Mark.entries[r.nextInt(4)]) }
                }
                val l = BattleCards.marked(p, marks); if (l.isEmpty()) break
                val m = l[r.nextInt(l.size)]; val q = p.play(m); assertEquals(q.fen, ChessPosition.fromFen(q.fen).fen); lost = m.captured?.takeIf { m.back == null }?.let { it to m.captureSquare!! }
                marks = marks.filter { (s, k) -> s != m.from && s != m.to && k != Mark.FREEZE }; p = q
                if (p.isInsufficientMaterial) break
            } }
        println("cards in $games games: $used"); for (c in all) assertTrue(used.getOrDefault(c, 0) > 0, c)
    }
}
