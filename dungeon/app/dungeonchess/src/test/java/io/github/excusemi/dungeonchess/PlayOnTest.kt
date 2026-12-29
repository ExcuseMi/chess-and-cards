package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor
import kotlin.random.Random

/** Playing on from a moment of a recorded game (dungeon/REPLAY.md, point 4). */
class PlayOnTest {
    private val now = Executor { it.run() }; private val r = Rules(); private val w = PieceColor.WHITE; private val b = PieceColor.BLACK
    private fun dir() = java.nio.file.Files.createTempDirectory("playon").toFile().apply { deleteOnExit() }
    private fun setup(two: Boolean = false, mode: Mode = Mode.ALLIES, clock: Boolean = false, side: Side = Side.WHITE) =
        NewGame(two = two, who1 = "p1", name1 = "Emma", who2 = if (two) "p2" else "", name2 = if (two) "Tom" else "", side = side, clock = clock, level = 1000).with(mode).build(r, Random(1))
    private fun played(d: File, set: GameSetup, seed: Int = 3, turns: Int = 60): Sim = Sim(set, FallbackEngine(Random(seed)), seed, latency = 100).also { s ->
        s.tape = Tape.open(d, "g", s.setup, s.dg, now, { s.time }, 1000L)!!; s.run(turns); if (s.dg.ended == null) { s.dg.resign(w); s.step(1000) }; assertNull(Tape.fault) }
    private fun states(d: File) = Tape.read(d, "g").filter { it.getString("k") == "state" }
    /** The practice game: the pieces are put up, then it begins. */
    private fun begin(p: PlayOn, n: NewGame, tape: File? = null, setUp: Boolean = true): Sim { val s = Sim(p.setup(n, r), FallbackEngine(Random(7)), 7, latency = 100)
        s.dg.game.newGame(p.fen); s.dg.restore(JSONObject(p.start(n).toString())); if (tape != null) s.tape = Tape.open(tape, "practice", s.setup, s.dg, now, { s.time }, 9000L)
        assertTrue(s.dg.boardOnSetup); if (setUp) { s.board = p.fen.substringBefore(' '); s.step(1500) }; return s }
    private fun Sim.go(uci: String) { val m = dg.game.position.legalMoves.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(2500) }
    private fun files(d: File) = d.listFiles()!!.sortedBy { it.name }.associate { it.name to it.readBytes().toList() }
    private fun JSONObject.hand(c: PieceColor) = getJSONObject(c.name).let { o -> o.getString("cards").split(',').filter { it.isNotEmpty() }.toSet() to o.getInt("mana") }
    private fun DungeonGame.hand(c: PieceColor) = hands.getValue(c).let { h -> h.cards.map { it.id }.toSet() to h.mana }

    /** Every position with its castling, en passant and counters, and the hand, gems and count of that turn before a card was played in it. */
    @Test fun everyMoveOfAGame() {
        for (seed in 3..6) { val d = dir(); val s = played(d, setup(clock = true), seed); val rep = Replay.open(d, "g")!!; val lines = Tape.read(d, "g"); val before = files(d)
            assertTrue(rep.last > 20)
            for (n in 0 until rep.last) { val p = PlayOn.of(rep, lines, n, w); assertTrue(PlayOn.can(rep, n)); assertNotNull("$seed $n", p.state); assertNull(p.missing)
                val fen = s.dg.game.moves[n].fenBefore; assertEquals(fen, p.fen); assertEquals(n, p.plies)
                if (n % 5 != 0) continue
                val g = Sim(p.setup(p.choices(), r), FallbackEngine(Random(1)), 1, latency = 100); g.dg.game.newGame(p.fen); g.dg.restore(p.start(p.choices())); g.dg.goOn(g.time)
                assertEquals(fen, g.dg.game.position.fen); assertEquals(n, g.dg.pliesPlayed); assertFalse(g.dg.hands.getValue(b).enabled)
                assertEquals("$seed $n", p.state!!.hand(w).first, g.dg.hand(w).first); assertEquals(p.state!!.getJSONObject("WHITE").getLong("clock"), g.dg.clockMs.getValue(w)); assertEquals(p.state!!.getJSONObject("BLACK").getLong("clock"), g.dg.clockMs.getValue(b)) }
            assertEquals("the old game is only read", before, files(d)) }
    }

    /** En passant and castling as they were, seen by a move that needs them. */
    @Test fun theRightsAreThere() {
        val d = dir(); val s = Sim(setup(two = true, mode = Mode.CLASSIC), FallbackEngine(Random(1)), 1, latency = 100); s.tape = Tape.open(d, "g", s.setup, s.dg, now, { s.time }, 1L); s.step(2000)
        for (u in "e2e4 a7a6 e4e5 d7d5 g1f3 b8c6 f1c4 h7h6 a2a3 a8a7".split(' ')) s.go(u); s.dg.resign(b); s.step(500); val rep = Replay.open(d, "g")!!; val l = Tape.read(d, "g")
        PlayOn.of(rep, l, 4, w).let { p -> assertEquals("rnbqkbnr/1pp1pppp/p7/3pP3/8/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 3", p.fen); val g = begin(p, p.choices()); g.go("e5d6"); assertEquals(' ', g.dg.game.position.board[27]) }
        PlayOn.of(rep, l, 10, w).let { p -> assertTrue(p.fen, " w KQk - " in p.fen); val g = begin(p, p.choices()); g.go("e1g1"); assertEquals("R" to "K", "${g.dg.game.position.board[61]}" to "${g.dg.game.position.board[62]}") }
    }

    /** A card is played in a turn: played on from there it is still in the hand, with its gems; one move on it is gone. */
    @Test fun theHandBeforeTheCard() {
        val d = dir(); val s = Sim(setup(two = true), FallbackEngine(Random(1)), 1, latency = 100); s.tape = Tape.open(d, "g", s.setup, s.dg, now, { s.time }, 1L); s.step(2000)
        fun keep() = s.tape!!.state(s.dg.saveFen, s.dg.saveState(), s.dg)
        s.go("e2e4"); s.go("e7e5"); s.dg.hands.getValue(w).restore(listOf(CardType.PAYDAY, CardType.SHIELD), 3); keep(); val n = s.dg.pliesPlayed; val count = s.dg.nextCard(w)
        assertTrue(s.dg.playCard(w, 0)); s.step(3000); keep(); s.go("g1f3"); s.go("b8c6"); keep(); val later = s.dg.hand(w); val lies = s.dg.lying(w).map { it.card }; s.dg.resign(b); s.step(500)
        val rep = Replay.open(d, "g")!!; val l = Tape.read(d, "g"); val a = begin(PlayOn.of(rep, l, n, w), PlayOn.of(rep, l, n, w).choices())
        assertEquals(setOf("payday", "shield") to 3, a.dg.hand(w)); assertEquals(count, a.dg.nextCard(w)); assertTrue(a.dg.lying(w).isEmpty()); assertTrue(a.dg.playCard(w, 0))
        val c = begin(PlayOn.of(rep, l, n + 2, w), PlayOn.of(rep, l, n + 2, w).choices()); assertEquals(later, c.dg.hand(w)); assertEquals("the card on the table", lies, c.dg.lying(w).map { it.card }); assertTrue(CardType.PAYDAY in lies)
    }

    /** The hand goes with its player to the other side; the opponent has none, whichever side he takes. */
    @Test fun theOtherSideAndTheOpponent() {
        val d = dir(); played(d, setup(clock = true)); val rep = Replay.open(d, "g")!!; val l = Tape.read(d, "g"); val n = (6..rep.last).first { k -> PlayOn.of(rep, l, k, w).state!!.hand(w).first.size >= 2 }; val p = PlayOn.of(rep, l, n, w); val had = p.state!!
        val c = p.choices(); assertEquals(Side.WHITE to 1000, c.side to c.level); assertEquals(mapOf(w to w), p.hands(c))
        val o = c.copy(side = Side.BLACK, level = 1400); val g = begin(p, o, setUp = false); g.dg.goOn(g.time)
        assertTrue(g.dg.isBot(w)); assertEquals("bull", g.setup.boss!!.id); assertFalse(g.dg.hands.getValue(w).enabled); assertTrue(g.dg.hands.getValue(b).cards.map { it.id }.containsAll(had.hand(w).first))
        assertEquals(had.getJSONObject("WHITE").getLong("clock"), g.dg.clockMs.getValue(b)); assertEquals(had.getJSONObject("BLACK").getLong("clock"), g.dg.clockMs.getValue(w)); assertEquals(p.fen, g.dg.game.position.fen)
        // Somebody new against him: she begins as in a new game, he keeps his.
        val t = c.copy(two = true, who2 = "p9", name2 = "Lou"); val x = begin(p, t, setUp = false); x.dg.goOn(x.time); assertTrue(x.dg.hands.getValue(b).enabled); assertEquals("as in a new game", r.allies(Amount.ON).startCards, x.dg.hands.getValue(b).cards.size); assertNotNull(x.dg.nextCard(b)); assertEquals("${x.dg.hand(w)} ${had.hand(w)}", true, x.dg.hand(w).first.containsAll(had.hand(w).first))
        // Another player in his place takes over what lies there.
        assertEquals(mapOf(w to w), p.hands(c.copy(who1 = "p9")))
    }

    @Test fun twoPeople() {
        val d = dir(); played(d, setup(two = true)); val rep = Replay.open(d, "g")!!; val l = Tape.read(d, "g"); val p = PlayOn.of(rep, l, 21, b); val c = p.choices(); val had = p.state!!
        assertEquals("p2" to "p1", c.who1 to c.who2); assertEquals(Side.BLACK, c.side); assertTrue(p.setup(c, r).let { it.twoHumans && it.white.who == "p1" && it.practice })
        val g = begin(p, c, setUp = false); g.dg.goOn(g.time); for (s in PieceColor.entries) assertTrue(g.dg.hand(s).first.containsAll(had.hand(s).first))
        assertEquals(mapOf(w to b, b to w), p.hands(c.copy(side = Side.WHITE)))
        // The opponent of the app comes for the other one: his hand is put away, hers stays.
        val o = p.setup(c.copy(two = false, level = 800), r); assertEquals("p2", o.black.who); assertEquals(PlayerKind.MAIA, o.white.kind); assertFalse(o.white.help.cards); assertTrue(o.black.help.cards); assertEquals(mapOf(b to b), p.hands(c.copy(two = false)))
    }

    /** An animal that left the list since still sits there, until another one is chosen. */
    @Test fun theSameOpponent() {
        val old = setup().let { it.copy(black = it.black.copy(elo = 1800), foe = "", first = -1) }; val p = PlayOn(old, "4k3/8/8/8/8/8/8/R3K3 w Q - 3 40", 78, null, w)
        assertEquals("lion", p.setup(p.choices(), r).boss!!.id); assertEquals("lion", p.boss(p.choices()).id); assertEquals("bear", p.setup(p.choices().copy(level = 1900), r).boss!!.id)
    }

    /** Not where it is over, but after giving up the pieces can still move. */
    @Test fun notWhenItIsOver() {
        fun rec(moves: String, reason: String, mode: Mode = Mode.CLASSIC): Replay { val d = dir(); File(d, "a.json").writeText(JSONObject().put("id", "a").put("v", 1).put("plies", 4).put("setup", setup(mode = mode).toJson()).put("fen", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").put("moves", moves).put("reason", reason).toString()); return Replay.open(d, "a")!! }
        rec("f2f3 e7e5 g2g4 d8h4", Ev.CHECKMATE).let { assertFalse(PlayOn.can(it, 4)); assertTrue(PlayOn.can(it, 3)) }
        for (e in listOf(Ev.DRAW_REPETITION, Ev.DRAW_50, Ev.TIMEOUT)) assertFalse(PlayOn.can(rec("e2e4", e), 1)); for (e in listOf(Ev.RESIGN, Ev.DRAW_AGREED, "")) assertTrue(PlayOn.can(rec("e2e4", e), 1))
        assertFalse(PlayOn.can(rec("e2e4", Ev.RESIGN, Mode.BATTLE), 0))
    }

    /** A recording without cards and clock: new ones, and it says so. */
    @Test fun anOldRecording() {
        val d = dir(); played(d, setup(clock = true)); File(d, "g.jsonl.gz").delete(); val rep = Replay.open(d, "g")!!; val p = PlayOn.open(d, rep, 12, w); assertNull(p.state); assertEquals("both", p.missing)
        val g = begin(p, p.choices()); assertEquals(rep.positions[12].fen, g.dg.game.position.fen); assertEquals(12, g.dg.pliesPlayed); assertTrue(g.dg.hands.getValue(w).enabled); assertNotNull(g.dg.nextCard(w)); assertTrue(g.dg.clockMs.getValue(b) in 890_000L..900_000L)
        val c = dir(); played(c, setup(mode = Mode.CLASSIC)); File(c, "g.jsonl.gz").delete(); assertNull(PlayOn.open(c, Replay.open(c, "g")!!, 12, w).missing)
        // Two moves read as one: what was kept just before them, with those moves counted.
        val e = dir(); played(e, setup()); val r2 = Replay.open(e, "g")!!; val l = Tape.read(e, "g"); val q = PlayOn.of(r2, l.filter { it.optJSONObject("state")?.optInt("plies") != 9 }, 9, w); val x = PlayOn.of(r2, l, 9, w)
        assertEquals(x.state!!.getJSONObject("WHITE").getInt("moves"), q.state!!.getJSONObject("WHITE").getInt("moves")); assertNull(q.missing)
    }

    /** No level, no record, no chart; in the list as a game of its own with the moves made in it; the old one stays as it was. */
    @Test fun itCountsForNothing() {
        val d = dir(); played(d, setup()); val before = files(d); val rep = Replay.open(d, "g")!!; val p = PlayOn.of(rep, Tape.read(d, "g"), 14, w); val s = begin(p, p.choices(), d); s.run(10); s.dg.resign(b); s.step(500)
        assertTrue(s.setup.practice); assertTrue(GameSetup.parse(s.setup.toJson().toString()).practice); assertFalse(GameSetup.parse(setup().toJson().toString()).practice)
        val a = Ratings(); assertTrue(a.count("x", s.setup, w, 1000, false).isEmpty()); assertEquals(Ratings().json().toString(), a.json().toString()); assertEquals("practice", Ratings.whyNot(s.setup, false, true))
        assertTrue(Past.of("x", 1, s.setup, w, Ev.CHECKMATE, 40, emptyMap(), "") { 0 }.isEmpty()); val book = PastBook(dir()); book.fill(Tape.list(d), Ratings()) { true }; assertEquals(listOf("g"), book.of("p1").map { it.id })
        assertEquals(before, files(d).filterKeys { !it.startsWith("practice") })
        val o = Replay.games(d, "p1").single { it.first.getString("id") == "practice" }.first; assertTrue(Tape.practice(o)); assertEquals(14, o.getInt("from")); assertEquals(s.dg.game.moves.size, Tape.own(o))
        val x = Replay.open(d, "practice")!!; assertEquals(p.fen, x.positions[0].fen); assertEquals(s.dg.game.position.fen, x.positions.last().fen)
        // Once more from the same moment.
        val g = PlayOn.again(d, "practice")!!; assertEquals(p.fen, g.fen); assertEquals(14, g.plies); val y = begin(g, g.choices()); assertTrue(y.dg.hand(w).first.containsAll(p.state!!.hand(w).first))
    }
    @Test fun oneThatNeverBeganIsNotKept() {
        val d = dir(); played(d, setup()); val p = PlayOn.open(d, Replay.open(d, "g")!!, 14, w); val s = begin(p, p.choices(), d); s.dg.resign(w); s.step(500); assertEquals(listOf("g"), Tape.list(d).map { it.getString("id") })
        // Many of them never push out real games.
        for (i in 1..50) File(d, "t$i.json").writeText(JSONObject().put("id", "t$i").put("started", 5000 + i).put("plies", 30).put("from", 20).put("setup", JSONObject().put("practice", true)).toString())
        for (i in 1..99) File(d, "r$i.json").writeText(JSONObject().put("id", "r$i").put("started", i).put("plies", 30).toString()); Tape.tidy(d); val ids = Tape.list(d).map { it.getString("id") }
        assertEquals(100, ids.count { it[0] != 't' }); assertEquals(Tape.KEEP_PRACTICE, ids.count { it[0] == 't' })
    }

    /** Left in the middle and continued: the same hand, still a practice game, one recording. */
    @Test fun savedAndContinued() {
        val d = dir(); played(d, setup()); val p = PlayOn.open(d, Replay.open(d, "g")!!, 14, w); val s = begin(p, p.choices(), d); s.run(6); val fen = s.dg.saveFen; val st = JSONObject(s.dg.saveState().toString()); s.tape!!.state(fen, s.dg.saveState(), s.dg); s.tape!!.leave()
        val set = GameSetup.parse(s.setup.toJson().toString()); assertTrue(set.practice); val g = Sim(set, FallbackEngine(Random(2)), 2, latency = 100); g.dg.game.newGame(fen); g.dg.restore(st); g.time = 100; g.dg.goOn(g.time)
        assertEquals(st.hand(w), g.dg.hand(w)); assertEquals(s.dg.pliesPlayed - (if (st.has("tail")) 1 else 0), g.dg.pliesPlayed - g.dg.game.moves.size)
        g.tape = Tape.open(d, "practice", set, g.dg, now, { g.time }, 1L); g.board = g.dg.game.position.placement; g.run(4); g.dg.resign(w); g.step(500); assertEquals(2, Tape.list(d).size); assertEquals(14, Tape.list(d).first { it.getString("id") == "practice" }.getInt("from"))
    }

    /** Nothing lights up on the board before the pieces are asked for, and then only the calm lights of setting up; it begins when they stand. */
    @Test fun thePiecesFirst() {
        val d = dir(); played(d, setup()); val p = PlayOn.open(d, Replay.open(d, "g")!!, 14, w); val s = begin(p, p.choices(), setUp = false); s.step(5000); assertTrue(s.dg.boardOnSetup); assertNotNull(s.dg.guide)
        val lit = (0 until 30).map { s.dg.frame(s.time + it * 100).colors.toList() }.toSet(); assertEquals("steady", 1, lit.size); assertTrue(lit.first().filter { it != 0 }.all { it in setOf(SetupGuide.LIFT, SetupGuide.MISSING, SetupGuide.WRONG, SetupGuide.EXTRA, SetupGuide.RIGHT) })
        s.board = p.fen.substringBefore(' '); s.step(1500); assertFalse(s.dg.boardOnSetup)
    }
}
