package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor
import kotlin.random.Random

/** Looking back at a game, and the keys that must be held. */
class ReplayTest {
    private val now = Executor { it.run() }
    private fun dir() = java.nio.file.Files.createTempDirectory("replay").toFile().apply { deleteOnExit() }
    private fun played(seed: Int, d: File, turns: Long = 80): Sim = Sim(NewGame().with(Mode.ALLIES).build(Rules()), FallbackEngine(Random(seed)), seed, latency = 100).also { s ->
        s.tape = Tape.open(d, "g$seed", s.setup, s.dg, now, { s.time }, 1000L + seed)!!; s.run(turns.toInt()); if (s.dg.ended == null) { s.dg.resign(PieceColor.WHITE); s.step(1000) } }

    @Test fun theWholeGameIsThere() {
        val d = dir(); val s = played(3, d); val r = Replay.open(d, "g3")!!
        assertEquals(s.dg.game.moves.map { it.move.uci }, r.moves.map { it.uci }); assertEquals(r.moves.size + 1, r.positions.size)
        assertEquals(s.dg.game.position.fen, r.positions.last().fen); assertEquals(s.dg.ended!!.reason, r.reason); assertEquals(s.dg.ended!!.winner, r.winner)
        // Every card that was played, at a move that exists.
        assertEquals(s.events.count { it.e.id == Ev.CARD_PLAY }, r.cards.values.sumOf { it.size }); assertTrue(r.cards.keys.all { it in 1..r.moves.size })
        assertTrue(r.work(FallbackEngine(Random(1)), Rules())); assertTrue(r.done); assertTrue(r.line.all { it != null }); assertNotNull(r.story())
        // Kept, and read back only for the same moves.
        val x = Replay.open(d, "g3")!!; x.load(r.save()); assertTrue(x.done); assertEquals(r.faults.mapValues { it.value.uci }, x.faults.mapValues { it.value.uci })
        val y = Replay.open(d, "g3")!!; y.load(r.save().put("moves", "e2e4")); assertFalse(y.done)
    }

    /** A Crystal Ball stays spent when its try goes back; a card of a turn that is taken back is not in the list any more. */
    @Test fun onlyTheCardsThatStayedPlayed() {
        for (q in 4..9) { val d = dir(); val s = played(q, d); val r = Replay.open(d, "g$q")!!
            assertEquals("$q", s.events.filter { it.e.id == Ev.CARD_PLAY }.map { "${it.e.data["card"]}" }.toMutableList().also { l -> s.events.filter { it.e.id == "card_back" }.forEach { l.remove("${it.e.data["card"]}") } }.sorted(), r.cards.values.flatten().map { it.second }.sorted()) }
        val d = dir(); val W = PieceColor.WHITE; val s = Sim(NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1)), FallbackEngine(Random(1)), 3, latency = 100)
        s.tape = Tape.open(d, "b", s.setup, s.dg, now, { s.time }, 5L)!!; s.step(2500); s.dg.hands.getValue(W).restore(listOf(CardType.PAYDAY), 3)
        fun go(uci: String) { val m = s.dg.game.position.legalMoves.first { it.uci == uci }; s.board = s.without(s.board, m.from); s.step(600); s.board = m.placementAfter; s.step(2500) }
        assertTrue(s.dg.playCard(W, 0)); s.step(3000); go("a2a3"); s.dg.takeBackButton(1); s.step(300); s.board = s.dg.game.position.placement; s.step(1500); assertEquals(1, s.count("card_back"))
        go("a2a3"); go("a7a6"); s.dg.resign(W); s.step(1000); assertTrue(Replay.open(d, "b")!!.cards.isEmpty())
    }

    @Test fun aDamagedGameIsSkipped() {
        val d = dir(); played(3, d); played(4, d); File(d, "g4.json").writeText("{\"id\":\"g4\",\"pli"); File(d, "g3.jsonl.gz").writeText("nothing")
        assertEquals(listOf("g3"), Replay.games(d, "").map { it.first.getString("id") }); assertNull(Replay.open(d, "g4")); assertNull(Replay.open(d, "none"))
        assertTrue("without the long file the moves are still there", Replay.open(d, "g3")!!.moves.size > 10)
    }

    private fun told(line: List<Float>, winner: PieceColor?, reason: String = Ev.RESIGN): Replay.Story? {
        val moves = "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4 g8f6 e1g1 f8e7 f1e1 b7b5".split(' ').take(line.size - 1); val d = dir()
        File(d, "a.json").writeText(JSONObject().put("id", "a").put("v", 1).put("plies", moves.size).put("setup", NewGame().build(Rules()).toJson()).put("fen", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").put("moves", moves.joinToString(" ")).put("reason", reason).apply { winner?.let { put("winner", it.name) } }.toString())
        return Replay.open(d, "a")!!.apply { for (i in line.indices) this.line[i] = line[i] }.story()
    }
    @Test fun theStoryIsAFact() {
        val b = PieceColor.BLACK; val w = PieceColor.WHITE
        assertEquals(Replay.Story.Ahead(b, 3), told(listOf(.5f, .5f, .5f, .5f, .5f, .2f, .2f, .2f, .1f, .1f, .1f, .1f, .1f), b))
        assertEquals(Replay.Story.Turned(w, 5), told(listOf(.5f, .5f, .5f, .6f, .8f, .8f, .9f, .9f, .9f, .2f, .1f, .1f, .1f), b))
        assertEquals(Replay.Story.Close(6), told(listOf(.5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f, .1f), b))
        assertEquals(Replay.Story.Even, told(listOf(.5f, .5f, .4f), null, Ev.DRAW_AGREED)); assertEquals(Replay.Story.Better(w), told(listOf(.5f, .5f, .9f), null, Ev.DRAW_AGREED))
    }

    @Test fun onlyAStillFingerActs() {
        val h = Hold(1000); h.down(0, 1, false); assertFalse(h.tick(999)); assertEquals(.5f, h.part(500)); assertTrue(h.tick(1000)); assertFalse("once", h.tick(1001)); h.up(); assertEquals(Hold.Is.IDLE, h.now)
        h.down(0, 1, false); h.up(); assertEquals("too short: a hint", Hold.Is.SHORT, h.now); assertFalse(h.tick(5000))
        for (bad in listOf<(Hold) -> Unit>({ it.move(false, 1, false) }, { it.move(true, 2, false) }, { it.move(true, 1, true) }, { it.stop() })) { h.down(0, 1, false); bad(h); assertFalse(h.tick(5000)); h.up(); assertEquals(Hold.Is.IDLE, h.now) }
        h.down(0, 1, true); assertFalse("a palm", h.tick(5000)); h.down(0, 2, false); assertFalse("two fingers", h.tick(5000))
    }

    /** A game of one or two moves is not in the list, unless it ended in mate. */
    @Test fun shortGamesAreLeftOut() {
        val d = dir(); fun put(id: String, plies: Int, reason: String?) = File(d, "$id.json").writeText(JSONObject().put("id", id).put("started", plies).put("plies", plies).put("setup", NewGame().build(Rules()).toJson()).apply { reason?.let { put("reason", it) } }.toString())
        put("left", 3, null); put("two", 4, Ev.RESIGN); put("fool", 4, Ev.CHECKMATE); put("three", 5, null); put("none", 0, Ev.CHECKMATE)
        assertEquals(listOf("three", "fool"), Replay.games(d, "").map { it.first.getString("id") })
    }

    /** Counts pieces and sees what can be taken for free: enough to find real mistakes. */
    private object Counts : Engine {
        override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val free = io.github.excusemi.evo.chesscore.Threats.analyze(position).freeCaptures; val x = (0.5f + 0.04f * (Tactics.material(position.board, position.sideToMove) + (free.maxOfOrNull { it.gain } ?: 0))).coerceIn(0.01f, 0.99f)
            val m = (free.sortedByDescending { it.gain }.map { it.move } + position.legalMoves).distinctBy { it.uci }; return Analysis(m.mapIndexed { i, a -> a to 1f / (i + 2) }, floatArrayOf(1 - x, 0f, x)) }
    }

    /** What is said at a mistake comes from the lesson and the rules, and the better line can be played from there; kept with the rest. */
    @Test fun everyMistakeSaysWhatWasBetter() {
        var n = 0; var words = 0
        for (seed in 3..9) { val d = dir(); played(seed, d); val r = Replay.open(d, "g$seed")!!; val e = Counts; r.work(e, Rules()); r.explain(e, Rules()); assertEquals(r.faults.keys, r.told.keys.toSet())
            for ((k, t) in r.told) { n++; assertEquals(r.faults[k]!!.uci, t.line[0].uci); assertTrue(t.line.size <= 1 + Replay.MORE); if (t.lesson != null) words++; var p = r.positions[k - 1]; for (m in t.line) p = p.play(p.move(m.uci)!!)
                if (t.lesson?.key in listOf("lesson_checkmate", "lesson_free", "lesson_fork")) assertNull("said twice", t.why) }
            val x = Replay.open(d, "g$seed")!!; x.load(JSONObject(r.save().toString())); assertEquals(r.told.mapValues { "${it.value.lesson} ${it.value.why} ${it.value.line.map { m -> m.uci }}" }, x.told.mapValues { "${it.value.lesson} ${it.value.why} ${it.value.line.map { m -> m.uci }}" })
            // A look from before 0.12 has none of it.
            val y = Replay.open(d, "g$seed")!!; y.load(JSONObject(r.save().apply { remove("told") }.toString())); assertTrue(y.done && y.told.isEmpty()) }
        assertTrue("mistakes $n, with words $words", n > 5 && words in 1..n)
    }

    /** A game somebody lost always shows where: big drops, with words or without; the move that let the mate in; else the moves that cost most. */
    @Test fun aLostGameNeverSaysNothing() {
        var lost = 0; var costly = 0
        for (seed in 3..12) { val d = dir(); played(seed, d); val r = Replay.open(d, "g$seed")!!; r.work(Counts, Rules()); val l = r.winner?.opposite ?: continue; lost++
            val his = r.faults.keys.filter { r.mover(it) == l }; assertTrue("game $seed", his.isNotEmpty()); val c = his.filter { it in r.costly }; if (c.isNotEmpty()) { costly++; assertEquals(0, r.faultsOf(l)); assertEquals(his, c); assertTrue(c.size <= 3) } else assertEquals(his.size, r.faultsOf(l))
            assertTrue("only of the loser", r.costly.all { r.mover(it) == l }); val x = Replay.open(d, "g$seed")!!; x.load(r.save()); assertEquals(r.costly.toList(), x.costly.toList())
            // An older look is worked out again.
            val y = Replay.open(d, "g$seed")!!; y.load(r.save().put("v", 1)); assertFalse(y.done) }
        assertTrue("$lost", lost > 5)
        // 1.f3 e5 2.g4 Qh4: the last own move let the mate in.
        val d = dir(); File(d, "fool.json").writeText(JSONObject().put("id", "fool").put("fen", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").put("moves", "f2f3 e7e5 g2g4 d8h4").put("setup", NewGame().build(Rules()).toJson()).put("reason", Ev.CHECKMATE).put("winner", "BLACK").toString())
        val r = Replay.open(d, "fool")!!; r.work(Counts, Rules()); assertTrue("${r.faults.keys}", 3 in r.faults); assertNotEquals("g2g4", r.faults[3]!!.uci)
        r.explain(Counts, Rules()); assertEquals("the move that let the mate in is the lesson", Msg("lesson_mated", 2), r.mistakes(PieceColor.WHITE).last().lesson)
    }

    /** What goes with the technical log: the game, nobody's name or number. */
    @Test fun theLogHasTheLastGameWithoutNames() {
        val d = dir(); assertEquals("", Replay.record(d)); fun put(id: String, at: Int, reason: String?) { val s = JSONObject(NewGame().build(Rules()).toJson().toString()); s.getJSONObject("white").put("name", "Emma").put("who", "p77")
            File(d, "$id.json").writeText(JSONObject().put("id", id).put("started", at).put("plies", 5).put("moves", "e2e4 $id").put("setup", s).apply { reason?.let { put("reason", it) } }.toString()) }
        put("old", 1, Ev.RESIGN); put("last", 2, Ev.CHECKMATE); put("open", 3, null)
        val t = Replay.record(d); assertTrue(t, "e2e4 last" in t && Ev.CHECKMATE in t); for (w in listOf("Emma", "p77", "who", "name", "started")) assertFalse(w, w in t)
    }

/** The end screen and Look back: the same moves, by the same rule, also with the scores the game already had. */
    @Test fun theEndScreenSaysWhatLookBackSays() {
        for (seed in 3..12) { val d = dir(); val s = played(seed, d); assertFalse(s.dg.ended!!.judged); val e = Counts; val rules = Rules()
            val a = Replay.judge(d, "g$seed", e, rules, emptyMap()) { false }!!; Replay.keep(d, "g$seed", a); val b = Replay.open(d, "g$seed")!!; assertTrue(b.done)
            for (c in PieceColor.entries) { val l = a.mistakes(c); assertEquals(l.map { it.move.uci to it.better.uci }, b.faults.filterKeys { b.mover(it) == c }.map { (n, m) -> b.moves[n - 1].uci to m.uci })
                assertEquals(l, b.mistakes(c)); assertEquals(l.map { it.at }.sorted(), l.map { it.at }); assertTrue(l.size <= 4)
                for (m in l) { val p = io.github.excusemi.evo.chesscore.ChessPosition.fromFen(m.fenBefore); assertEquals(c, m.color); assertEquals(c, p.sideToMove); assertNotNull(p.move(m.move.uci)); assertNotNull(p.move(m.better.uci)) } }
            s.dg.judged(a.mistakes(PieceColor.WHITE)); assertTrue(s.dg.ended!!.judged); assertEquals(a.mistakes(PieceColor.WHITE), s.dg.ended!!.mistakes)
            val w = a.positions.map { it.fen }.zip(a.line.toList()).toMap(); val known = w.filterKeys { it.hashCode() % 2 == 0 }.mapValues { it.value!! }
            assertEquals(a.mistakes(PieceColor.WHITE), Replay.judge(d, "g$seed", e, rules, known) { false }!!.mistakes(PieceColor.WHITE)); assertNull(Replay.judge(d, "none", e, rules, known) { false }) }
    }

        @Test fun dotsLieBesideEachOther() {
        for (xs in listOf(listOf(100f, 105f, 110f, 400f), listOf(590f, 595f, 600f), listOf(90f), listOf(92f, 93f, 300f, 301f, 599f, 600f))) { val o = GameLine.apart(xs, 58f, 90f, 600f)
            assertTrue("$o", o.zipWithNext().all { (a, b) -> b - a >= 57.9f } && o.first() >= 90f && o.last() <= 600f) }
        assertEquals(listOf(100f, 300f), GameLine.apart(listOf(100f, 300f), 58f, 90f, 600f)); assertEquals(emptyList<Float>(), GameLine.apart(emptyList(), 58f, 90f, 600f))
    }

    @Test fun readingIsNotCutShort() { val r = Rules(); assertTrue(r.readSeconds >= 2 * r.sleepSeconds - 1 && r.readDim <= 0.4 && r.drowseSeconds < r.readSeconds) }
}
