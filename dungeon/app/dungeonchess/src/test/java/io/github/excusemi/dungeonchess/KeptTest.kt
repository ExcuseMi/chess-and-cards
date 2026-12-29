package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Nothing is lost when the board drops out or the app is stopped: the same moment again (V062). */
class KeptTest {
    private val w = PieceColor.WHITE; private val b = PieceColor.BLACK; private val r = Rules()
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = true).build(r, Random(1))
    private val maia = NewGame(help = HelpChoice.EQUAL, clock = false).build(r, Random(1))
    private val open = "r1bqkbnr/pppp1ppp/2n5/4p3/3P4/5N2/PPP1PPPP/RNBQKB1R w KQkq - 0 3"
    private fun sim(set: GameSetup, fen: String?, vararg c: CardType) = Sim(set, FallbackEngine(Random(1)), 3, latency = 100).also { s ->
        fen?.let { s.dg.game.newGame(it); s.board = BoardFen.boardOnly(it) }; s.step(3000); s.dg.hands.getValue(w).restore(c.toList(), 5) }
    /** Every picture of a whole round, after the lights that run only once. */
    private fun Sim.lights(): Set<List<Int>> { step(8000); return (0 until 130).map { dg.frame(time + 12_000 + it * 100).colors.toList() }.toSet() }
    private fun Sim.what() = listOf(dg.hands.map { it.value.cards.toList() to it.value.mana }, dg.sideToMove, dg.game.position.fen, dg.doors?.moves?.map { it.uci }, dg.doors?.best, dg.task(), dg.guardPrompt, dg.trying, dg.ball?.answer?.uci, dg.question?.side,
        dg.choice?.options, dg.marks.toSet(), dg.shieldTurns(w), dg.lying(w), dg.status, dg.noteFor(w, time))

    /** The app is killed and comes back: through text, as on the disk. */
    private fun Sim.again(set: GameSetup): Sim { val st = JSONObject().put("s", dg.saveState()).toString(); val fen = dg.saveFen; val have = board
        return Sim(set, FallbackEngine(Random(1)), 3, latency = 100).also { n -> n.dg.game.newGame(fen); n.dg.restore(JSONObject(st).getJSONObject("s")); n.board = have; n.step(6000) } }
    /** The board shows [odd] for [ms], then what stands there. */
    private fun Sim.flash(odd: String, ms: Long) { val was = board; board = odd; step(ms); board = was; step(3000) }

    private fun moments(): Map<String, Pair<GameSetup, Sim>> = mapOf(
        "doors" to (two to sim(two, null, CardType.THREE_DOORS, CardType.SHIELD).also { assertTrue(it.dg.playCard(w, 0)); it.step(4000); assertNotNull(it.dg.doors) }),
        "advisor" to (two to sim(two, null, CardType.ADVISOR, CardType.SHIELD).also { it.nextRoll = 15; assertTrue(it.dg.playCard(w, 0)); it.step(8000); assertTrue(it.dg.marks.isNotEmpty()) }),
        "loose" to (two to sim(two, open, CardType.LOOSE_PIECES, CardType.SHIELD).also { assertTrue(it.dg.playCard(w, 0)); it.step(4000); assertEquals(1, it.dg.marks.size) }),
        "pick" to (two to sim(two, null, CardType.PICK_A_CARD, CardType.SHIELD).also { assertTrue(it.dg.playCard(w, 0)); it.step(4000); assertEquals(3, it.dg.choice!!.options.size) }),
        "spy" to (maia to sim(maia, null, CardType.SPY, CardType.SHIELD).also { assertTrue(it.dg.playCard(w, 0)); it.step(6000); assertNotNull(it.dg.hintNow) }),
        "prey" to (two to sim(two, "rnb1kbnr/ppp1pppp/8/3q4/8/2N5/PPPP1PPP/R1BQKBNR w KQkq - 0 4", CardType.AMBUSH, CardType.SHIELD).also { assertTrue(it.dg.playCard(w, 0)); it.step(12_000); assertNotNull(it.dg.task()) }),
        "ball" to (two to sim(two, open, CardType.CRYSTAL_BALL, CardType.SHIELD).also { s -> assertTrue(s.dg.playCard(w, 0)); s.step(3000); val m = s.dg.game.options.first { it.uci == "d4e5" }; s.board = s.without(s.board, m.from); s.step(600); s.board = m.placementAfter; s.step(4000); assertTrue(s.dg.trying && s.dg.guardPrompt) }),
    )

    @Test fun theSameMomentAfterAKill() { for ((name, p) in moments()) { val (set, s) = p; val was = s.what(); val lit = s.lights(); val n = s.again(set)
        assertEquals(name, was.joinToString("\n"), n.what().joinToString("\n")); assertEquals("$name lights", lit, n.lights()) } }

    /** The count to the next card goes on after leaving, and the card of this turn is not dealt twice. */
    @Test fun theNextCardComesAsSoonAsItWould() {
        fun Sim.move(uci: String) { val m = dg.game.options.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(5000) }
        val line = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6", "d2d3", "d7d6")
        for (cut in 2..6) {
            val a = sim(two, null, CardType.SHIELD); line.take(cut).forEach { a.move(it) }; val n = a.again(two)
            assertEquals("$cut", listOf(w, b).map { a.dg.nextCard(it) }, listOf(w, b).map { n.dg.nextCard(it) })
            for (s in listOf(a, n)) line.drop(cut).forEach { s.move(it) }
            assertEquals("$cut cards", listOf(w, b).map { a.dg.hands.getValue(it).cards.size }, listOf(w, b).map { n.dg.hands.getValue(it).cards.size })
        }
    }

    @Test fun theSameMomentAfterADropOut() {
        for (ms in listOf(300L, 1000L, 6000L)) for ((name, p) in moments()) { val s = p.second; val was = s.what(); val lit = s.lights(); val n = s.events.size
            s.flash("8/8/8/8/8/8/8/8", ms); assertEquals("$name empty $ms", was.joinToString("\n"), s.what().joinToString("\n"))
            s.flash("rnbqkbnr/8/8/8/8/8/8/8", ms); assertEquals("$name half $ms", was.joinToString("\n"), s.what().joinToString("\n")); assertEquals("$name lights", lit, s.lights())
            if (ms < 2000) assertEquals(name, emptyList<String>(), s.events.drop(n).map { it.e.id }.filter { it == Ev.TURN_CHANGE || it.startsWith("lift_") || it.startsWith("illegal") || it == Ev.TAKEBACK }) }
    }

    @Test fun theServiceDiesAndTheClockWaits() {
        val s = sim(two, null, CardType.THREE_DOORS); s.dg.playCard(w, 0); s.step(4000); val was = s.what(); val clock = s.dg.clockMs.getValue(w)
        s.dg.boardLost(s.time); s.step(20_000); assertTrue(s.dg.boardAway(s.time)); s.dg.boardBack(s.time)
        // An older position for a moment: not a take-back, not a move.
        s.flash("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPP1/RNBQKBNR", 800); assertFalse(s.dg.boardAway(s.time)); assertEquals(was.joinToString("\n"), s.what().joinToString("\n"))
        assertTrue("clock", clock - s.dg.clockMs.getValue(w) < 6000)
    }

    @Test fun maiasHalfMove() {
        val s = sim(maia, null, CardType.SHIELD); val m = s.dg.game.options.first { it.uci == "e2e4" }; s.board = s.without(s.board, m.from); s.step(600); s.board = m.placementAfter; s.step(12_000)
        assertTrue(s.dg.status.toString(), s.dg.status.key.startsWith("bot_move")); val told = s.dg.status; val e = s.dg.marks.single(); val gems = s.dg.hands.getValue(b).mana
        s.board = s.without(s.board, e.from!!); s.step(1000)
        val n = s.again(maia); assertEquals(told, n.dg.status); assertEquals(e, n.dg.marks.single()); assertEquals(gems, n.dg.hands.getValue(b).mana)
        n.board = n.dg.game.options.first { it.from == e.from && it.to == e.to }.placementAfter; n.step(3000); assertEquals(w, n.dg.sideToMove); assertEquals(1, n.dg.game.moves.size)
    }

    /** Killed while the die rolls: the card and its gems are back, and the die keeps its number. */
    @Test fun aCardIsNeverPaidForNothing() {
        val s = sim(two, null, CardType.ADVISOR, CardType.SHIELD); assertTrue(s.dg.playCard(w, 0)); s.step(1500); assertNotNull(s.dg.saveKey()); assertEquals(1, s.dg.hands.getValue(w).mana)
        val n = s.again(two); assertEquals(5, n.dg.hands.getValue(w).mana); assertTrue(CardType.ADVISOR in n.dg.hands.getValue(w).cards); assertTrue(n.dg.playsNow(w).isEmpty())
    }

    /** The guard's question: kept or taken back after the restart, nothing counts twice. */
    @Test fun theGuardAsksAgain() {
        val fen = "rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2"; val s = sim(two, fen, CardType.SHIELD, CardType.ADVISOR); assertTrue(s.dg.playCard(w, 0)); s.step(2000)
        val m = s.dg.game.options.first { it.uci == "g2g4" }; s.board = s.without(s.board, m.from); s.step(600); s.board = m.placementAfter; s.step(4000)
        assertTrue(s.dg.guardPrompt); val was = s.what()
        val n = s.again(two); assertEquals(was.joinToString("\n"), n.what().joinToString("\n")); val gems = n.dg.hands.getValue(w).mana
        n.dg.keepMove(); n.step(2000); assertEquals(b, n.dg.sideToMove); assertFalse(n.dg.guardPrompt); assertEquals(gems, n.dg.hands.getValue(w).mana)
    }
    @Test fun nothingToSaveBeforeAnything() { assertNull(sim(two, null, CardType.SHIELD).dg.saveKey()) }

    /** The game stands there at once, before the board is read: no set-up, the same turn and lights. Pieces are asked for only when the board really shows something else for 2 s. */
    @Test fun theGameIsThereAtOnce() {
        for ((name, p) in moments()) { val (set, s) = p; val was = s.what()
            val st = JSONObject().put("s", s.dg.saveState()).toString(); val fen = s.dg.saveFen; val have = s.board
            val n = Sim(set, FallbackEngine(Random(1)), 3, latency = 100); n.dg.game.newGame(fen); n.dg.restore(JSONObject(st).getJSONObject("s")); n.board = "8/8/8/8/8/8/8/8"; n.dg.goOn(n.time)
            assertFalse(name, n.dg.boardOnSetup); assertEquals(name, was[0], n.what()[0]); assertEquals(name, was[2], n.what()[2]); assertEquals(name, was[3], n.what()[3])
            n.step(3000); assertFalse("$name: an empty reading for 3 s", n.dg.boardOnSetup); assertNull(n.dg.guide)
            n.board = have; n.step(6000); assertFalse(n.dg.joining); assertEquals(name, was.joinToString("\n"), n.what().joinToString("\n"))
            assertEquals(name, emptyList<String>(), n.events.map { it.e.id }.filter { it == Ev.SETUP_START || it == Ev.SETUP_PROGRESS || it.startsWith("illegal") || it.startsWith("lift_") }) }
    }
    @Test fun anotherBoardAsksForItsPieces() {
        val (set, s) = moments().getValue("doors"); val was = s.what(); val have = s.board
        val n = Sim(set, FallbackEngine(Random(1)), 3, latency = 100); n.dg.game.newGame(s.dg.saveFen); n.dg.restore(JSONObject(s.dg.saveState().toString()))
        n.board = "rnbqkbnr/8/8/8/8/8/8/8"; n.step(1500); assertFalse(n.dg.boardOnSetup); n.step(2500); assertTrue(n.dg.boardOnSetup); assertEquals("setup_left", n.dg.status.key)
        n.board = have; n.step(5000); assertFalse(n.dg.boardOnSetup); assertEquals(was.joinToString("\n"), n.what().joinToString("\n"))
    }
}
