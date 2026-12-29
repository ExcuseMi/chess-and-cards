package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor
import kotlin.random.Random

/** The recording of a game (dungeon/REPLAY.md). */
class TapeTest {
    private val now = Executor { it.run() }
    private fun dir() = kotlin.io.path.createTempDirectory("tape").toFile().apply { deleteOnExit() }
    private fun game(mode: Mode, seed: Int, d: File, id: String = "g$seed", two: Boolean = false): Sim {
        val r = Rules(); val s = Sim(NewGame(two = two, name1 = "Emma", name2 = if (two) "Tom" else "").with(mode).build(r), FallbackEngine(Random(seed)), seed, latency = 100, rules = r)
        s.tape = Tape.open(d, id, s.setup, s.dg, now, { s.time }, 5000L + seed)!!; Tape.fault = null
        return s
    }
    private fun hand(g: DungeonGame, c: PieceColor) = g.hands.getValue(c).let { "${it.cards} ${it.mana}" }

    @Test fun aWholeGameIsThere() {
        for ((i, m) in listOf(Mode.ALLIES, Mode.ALLIES, Mode.CLASSIC, Mode.BATTLE).withIndex()) {
            val d = dir(); val s = game(m, i + 1, d, two = i == 1).run(80); if (s.dg.ended == null) { s.dg.resign(PieceColor.WHITE); s.step(1000) }
            assertNull("$m ${Tape.fault}", Tape.fault)
            val l = Tape.read(d, s.tape!!.id); val gz = File(d, "g${i + 1}.jsonl.gz"); assertFalse(File(d, "g${i + 1}.jsonl").exists())
            println("tape $m two=${i == 1} moves ${s.dg.game.moves.size} lines ${l.size} ${l.groupingBy { it.getString("k") }.eachCount()} packed ${gz.length() / 1024} KB")
            assertTrue("$m ${gz.length()}", gz.length() < 200_000)
            assertEquals("start", l.first().getString("k")); assertEquals("end", l.last().getString("k")); assertEquals(s.dg.ended!!.result, l.last().getString("result"))
            // Time only goes on, and every event of the game is there with its side and numbers.
            assertEquals(l.map { it.getLong("t") }.sorted(), l.map { it.getLong("t") })
            assertEquals(s.events.map { it.e.id }, l.filter { it.getString("k") == "ev" }.map { it.getString("id") })
            assertEquals(s.events.filter { it.e.id == Ev.CARD_PLAY }.map { it.e.data["card"] }, l.filter { it.optString("id") == Ev.CARD_PLAY }.map { it.getString("card") })
            assertEquals(s.events.filter { it.e.id == Ev.DICE_LAND }.map { "${it.e.data["roll"]}" }, l.filter { it.optString("id") == Ev.DICE_LAND }.map { it.optString("roll") })
            // Every position after a move is there, and the small file knows the moves.
            val fens = l.filter { it.getString("k") == "state" }.map { it.getString("fen") }; for (p in s.dg.game.moves.drop(1)) assertTrue("$m ${p.fenBefore}", p.fenBefore in fens)
            val info = Tape.list(d).single(); assertEquals(s.dg.game.moves.joinToString(" ") { it.move.uci }, info.getString("moves")); assertEquals(s.dg.pliesPlayed, info.getInt("plies")); assertEquals(m, GameSetup.parse(info.get("setup").toString()).mode)
            // Texts are keys, never a sentence.
            for (x in l.filter { it.has("status") }) assertTrue(x.getJSONObject("status").getString("key"), Regex("[a-z0-9_]+").matches(x.getJSONObject("status").getString("key")))
        }
    }

    /** "Play on from here": from any moment the hands, gems and position are the same. */
    @Test fun everyMomentCanGoOn() {
        for (m in listOf(Mode.ALLIES, Mode.BATTLE)) {
            val d = dir(); val s = game(m, 5, d)
            s.run(40); s.tape!!.leave()
            val states = Tape.read(d, "g5").filter { it.getString("k") == "state" }; assertTrue(states.size > 30)
            for (x in states.filterIndexed { i, _ -> i % 7 == 0 }) {
                val n = Sim(s.setup, FallbackEngine(Random(2)), 9, latency = 100); n.dg.game.newGame(x.getString("fen")); n.board = x.getString("fen").substringBefore(' '); n.dg.restore(JSONObject(x.getJSONObject("state").toString())); n.dg.goOn(n.time)
                for (c in PieceColor.entries) { val o = x.getJSONObject("state").getJSONObject(c.name); assertEquals("${o.getString("cards").split(',').filter { it.isNotEmpty() }.sorted()} ${o.getInt("mana")}", n.dg.hands.getValue(c).let { h -> "${h.cards.map { it.id }.sorted()} ${h.mana}" }) }
                assertEquals(x.getInt("n"), n.dg.pliesPlayed)
                // A move that still waits for a word (the guard's question) is kept apart from the position before it, and stands again.
                val tail = x.getJSONObject("state").optString("tail"); val before = ChessPosition.fromFen(x.getString("fen"))
                assertEquals(if (tail.isEmpty()) before.fen else before.play(before.move(tail)!!).fen, n.dg.game.position.fen)
            }
        }
    }

    /** Left and continued: one tape, all the moves, also when the last line was cut off. */
    @Test fun aContinuedGameIsOneTape() {
        val d = dir(); val a = game(Mode.ALLIES, 3, d); a.run(16); val fen = a.dg.saveFen; val state = JSONObject(a.dg.saveState().toString()); a.tape!!.state(fen, a.dg.saveState(), a.dg); a.tape!!.leave(); val first = a.dg.game.moves.map { it.move.uci }
        File(d, "g3.jsonl").appendText("{\"t\":9,\"k\":\"ev")
        val b = Sim(a.setup, FallbackEngine(Random(4)), 4, latency = 100); b.dg.game.newGame(fen); b.board = fen.substringBefore(' '); b.dg.restore(state); b.time = 500
        b.tape = Tape.open(d, "g3", b.setup, b.dg, now, { b.time }, 9000)!!; b.run(12); b.dg.resign(PieceColor.WHITE); b.step(500)
        assertNull(Tape.fault); val info = Tape.list(d).single()
        assertEquals((first.take(state.getInt("plies")) + b.dg.game.moves.map { it.move.uci }).joinToString(" "), info.getString("moves")); assertEquals(b.dg.pliesPlayed, info.getInt("plies"))
        val l = Tape.read(d, "g3"); assertEquals(1, l.count { it.getString("k") == "start" }); assertEquals(1, l.count { it.getString("k") == "again" }); assertEquals(l.map { it.getLong("t") }.sorted(), l.map { it.getLong("t") })
        // The file for other programs begins where this sitting began.
        assertTrue(b.pgn, "[FEN \"$fen\"]" in b.pgn && "[SetUp \"1\"]" in b.pgn)
    }

    @Test fun theLastHundredAndTheStarsStay() {
        val d = dir(); for (i in 1..130) { File(d, "x$i.json").writeText(JSONObject().put("v", 1).put("id", "x$i").put("started", i).put("plies", 9).put("star", i == 2).toString()); File(d, "x$i.jsonl.gz").writeText("") }
        File(d, "empty.json").writeText("{\"id\":\"empty\",\"started\":999,\"plies\":0}"); File(d, "empty.jsonl.gz").writeText(""); File(d, "stray.jsonl.gz").writeText("")
        Tape.tidy(d); val l = Tape.list(d).map { it.getString("id") }
        assertEquals(101, l.size); assertTrue("x2" in l); assertTrue("x31" in l); assertFalse("x30" in l); assertFalse(File(d, "x30.jsonl.gz").exists()); assertTrue(File(d, "x31.jsonl.gz").exists()); assertFalse(File(d, "empty.jsonl.gz").exists()); assertFalse(File(d, "stray.jsonl.gz").exists())
    }

    /** A fault in the recording never reaches the game; an unknown line or key does not stop reading. */
    @Test fun nothingBreaks() {
        val d = dir(); val s = game(Mode.CLASSIC, 6, d); File(d, "g6.jsonl").delete(); File(d, "g6.jsonl").mkdirs(); s.run(12); assertTrue(s.dg.game.moves.size >= 10)
        val e = dir(); File(e, "y.jsonl").writeText("{\"t\":1,\"k\":\"start\",\"v\":7,\"new\":[1]}\nnonsense\n{\"t\":2,\"k\":\"later\"}\n"); assertEquals(listOf("start", "later"), Tape.read(e, "y").map { it.getString("k") })
    }
    @Test fun theOpponentHasAName() { val s = Sim(NewGame().build(Rules()), FallbackEngine(Random(1)), 1, latency = 100); s.run(4); s.dg.resign(PieceColor.WHITE); assertTrue(s.pgn, "[Black \"Opponent (600)\"]" in s.pgn && "Maia" !in s.pgn) }
}
