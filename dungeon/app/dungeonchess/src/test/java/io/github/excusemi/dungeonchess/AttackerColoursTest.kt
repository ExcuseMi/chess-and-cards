package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** Moat and Lookout: every attacker its own colour, the same in the lights and in the words. */
class AttackerColoursTest {
    private val help = Help(ThreatHelp.OFF, cards = true, startCards = 0, manaStart = 5, manaMax = 6, drawEvery = 0)
    private fun played(fen: String, card: CardType): Sim {
        val s = Sim(GameSetup(PlayerSetup(help = help, slot = 1), PlayerSetup(PlayerKind.HUMAN, help = help, slot = 2)), FallbackEngine(kotlin.random.Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(3000)
        s.dg.hands.getValue(PieceColor.WHITE).add(card); assertTrue(s.dg.playCard(PieceColor.WHITE, 0)); s.step(3000); return s
    }
    private fun Sim.at(sq: String, now: Long) = dg.frame(now).colors[BoardFen.index(sq)]
    private fun Sim.says(l: String) = dg.noteFor(PieceColor.WHITE, time)?.let { MsgText.text(it, strings.getValue(l)::get) }
    private val strings = mapOf("en" to "", "nl" to "-nl").mapValues { (_, d) ->
        java.io.File("src/main/res/values$d").listFiles()!!.filter { it.extension == "xml" }.flatMap { f -> Regex("<string name=\"(\\w+)\"[^>]*>(.*?)</string>").findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2].replace("\\'", "'").replace("\\n", "\n") } }.toMap()
    }
    private fun dot(n: Int) = Dots.of(n)

    /** Queen, rook and knight aim at the king on g1; all three at f2. */
    private val three = "5rk1/8/8/8/4n2q/8/6P1/6K1 w - - 0 1"

    @Test fun moatThreeAttackers() {
        val s = played(three, CardType.MOAT); val on = LedTiming.BEAT_MS * 3000
        assertEquals(listOf("h4" to listOf("f2", "h1", "h2"), "f8" to listOf("f1", "f2"), "e4" to listOf("f2")), CardSense.aims(s.dg.game.position).map { it.square to it.squares })
        for ((i, sq) in listOf("h4", "f8", "e4").withIndex()) for (t in 0L..3000 step 50) assertEquals("the piece is steady", Colors.attacker(i), s.at(sq, on + t))
        for (sq in listOf("h1", "h2")) assertEquals(Colors.area(0), s.at(sq, on)); assertEquals(Colors.area(1), s.at("f1", on))
        // The square all three aim at: the colour of the most dangerous one, steady.
        for (t in 0L..6000 step 50) assertEquals(Colors.area(0), s.at("f2", on + t))
        assertEquals("Aiming next to your king:\n${dot(0)}Queen on H4: 3 squares\n${dot(1)}Rook on F8: 2 squares\n${dot(2)}Knight on E4: 1 square", s.says("en"))
        assertEquals("Zij mikken vlak naast je koning:\n${dot(0)}Dame op H4: 3 velden\n${dot(1)}Toren op F8: 2 velden\n${dot(2)}Paard op E4: 1 veld", s.says("nl"))
        // Within what the board can take.
        val g = LedGate(); val at = (0L..10_000 step 20).filter { g.offer(s.dg.frame(on + it), on + it) != null }
        assertTrue(at.zipWithNext().all { (a, b) -> b - a >= LedTiming.GAP_MS }); assertTrue("${at.size}", at.size <= 21)
        // One chip for all attackers and one for their squares.
        assertEquals(listOf(Status.ATTACKER, Status.DANGER_AREA), s.dg.active(s.time).map { it.status })
    }

    @Test fun moatTwoAttackers() {
        val s = played("6k1/8/8/8/4n3/8/6P1/5RK1 w - - 0 1".replace("6k1", "5rk1").replace("5RK1", "6K1"), CardType.MOAT)
        assertEquals(setOf("f8" to Colors.attacker(0), "e4" to Colors.attacker(1)), s.dg.marks.filter { it.color in Colors.ATTACKERS }.map { it.to to it.color }.toSet())
    }

    @Test fun lookoutGoesRound() {
        val s = played("rnbqkbnr/p1p2ppp/3p4/1p2N3/2B5/8/PPPPPPPP/RNBQK2R w KQkq - 0 1", CardType.DANGER_SENSE)
        assertTrue(s.says("en"), "of 2:" in s.says("en")!!)
        val seen = mutableListOf<Set<String>>(); var said = ""
        repeat(60) { val m = s.dg.marks.map { it.to }.toSet(); if (seen.lastOrNull() != m) { seen += m; said = s.says("en")!! }; s.step(200)
            assertEquals("one red at a time", 1, s.dg.marks.count { it.color == Colors.HANGING }) }
        assertTrue("$seen", seen.size in 4..6); assertEquals(2, seen.toSet().size); assertEquals(seen[0], seen[2])
        assertTrue(said, Regex("[12] of 2: ${dot(0)}the pawn on (D6|B5) attacks your (knight on E5|bishop on C4)\\.").matches(said))
        // A tap ends it; so does a move.
        s.dg.stopTour(); s.step(6000); assertTrue(s.dg.marks.isEmpty()); assertNull(s.says("en"))
        val t = played("rnbqkbnr/p1p2ppp/3p4/1p2N3/2B5/8/PPPPPPPP/RNBQK2R w KQkq - 0 1", CardType.DANGER_SENSE)
        t.board = t.dg.game.position.move("e5f3")!!.placementAfter; t.step(8000); assertTrue(t.dg.marks.isEmpty()); assertNull(t.says("nl"))
    }

    @Test fun lookoutOneDangerAsBefore() {
        val s = played("rnbqkbnr/ppp2ppp/3p4/4N3/8/8/PPPPPPPP/RNBQKB1R w KQkq - 0 1", CardType.DANGER_SENSE)
        val m = s.dg.marks; assertEquals(setOf("e5" to Colors.HANGING, "d6" to Colors.ATTACKER), m.map { it.to to it.color }.toSet()); s.step(9000); assertSame(m, s.dg.marks)
    }
}
