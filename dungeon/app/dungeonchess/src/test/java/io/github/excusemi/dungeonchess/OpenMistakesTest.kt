package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** "Your mistakes": which ones are still to find, in which order, and when they leave. */
class OpenMistakesTest {
    private val dir = java.nio.file.Files.createTempDirectory("mistakes").toFile().apply { deleteOnExit() }
    private val moves = "e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 d2d3 f8c5"
    private fun setup(mode: Mode = Mode.ALLIES) = NewGame().with(mode).build(Rules()).let { s -> if (s.white.kind == PlayerKind.HUMAN) s.copy(white = s.white.copy(who = "a")) else s.copy(black = s.black.copy(who = "a")) }
    /** A finished game with these [faults] of both sides; White's moves are the odd ones. */
    private fun game(id: String, started: Long, faults: Map<Int, String>, known: List<Int>? = null, solved: List<Int>? = null, costly: List<Int> = emptyList(), done: Boolean = true, s: GameSetup = setup(), by: String = "sf") {
        File(dir, "$id.json").writeText(JSONObject().put("v", 1).put("id", id).put("started", started).put("setup", s.toJson()).put("fen", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").put("from", 0).put("plies", 8).put("moves", moves).put("result", "0-1").put("reason", "resign").put("winner", "BLACK").toString())
        File(dir, "$id.eval").writeText(JSONObject().put("v", Replay.VERSION).put("by", by).put("moves", moves).put("line", JSONArray(List(9) { .5 })).put("done", done).put("faults", JSONObject(faults.mapKeys { "${it.key}" })).put("costly", JSONArray(costly)).also { o -> known?.let { o.put("known", JSONArray(it)) }; solved?.let { o.put("solved", JSONArray(it)) } }.toString())
    }
    private fun list(who: String = "a") = OpenMistakes.of(dir, who, "sf").map { it.key }
    private val mine = if (setup().white.kind == PlayerKind.HUMAN) listOf(1 to "d2d4", 3 to "d2d4", 5 to "f1b5") else listOf(2 to "c7c5", 4 to "d7d6", 6 to "f8c5")
    private val his = if (setup().white.kind == PlayerKind.HUMAN) 2 to "c7c5" else 1 to "d2d4"

    @Test fun onlyYourOwnTheOldestGameFirst() {
        game("new", 20, mapOf(mine[1], his)); game("old", 10, mapOf(mine[2], his)); assertEquals(listOf("old ${mine[2].first}", "new ${mine[1].first}"), list()); assertEquals(emptyList<String>(), list("b"))
        OpenMistakes.of(dir, "a", "sf").first().let { m -> val r = Replay.open(dir, "old")!!; assertEquals(r.moves[m.n - 1].from, m.from); assertEquals(r.positions[m.n - 1].fen, m.fen); assertEquals(3, m.number); assertEquals(mine[0].first == 1, m.white) }
    }
    @Test fun foundLeavesShownComesBackLast() {
        game("old", 10, mapOf(mine[0], mine[1], mine[2]), known = listOf(mine[0].first, mine[1].first), solved = listOf(mine[1].first)); game("new", 20, mapOf(mine[0]))
        assertEquals(listOf("old ${mine[2].first}", "new ${mine[0].first}", "old ${mine[0].first}"), list())
        // Found now, and kept.
        val r = Replay.open(dir, "old")!!; r.known += mine[2].first; r.solved += mine[2].first; Replay.keep(dir, "old", r); assertEquals(listOf("new ${mine[0].first}", "old ${mine[0].first}"), list())
    }
    @Test fun keptBeforeTheListWasThere() { game("x", 10, mapOf(mine[0], mine[1]), known = listOf(mine[0].first)); assertEquals(listOf("x ${mine[1].first}"), list()) }
    @Test fun whatDoesNotCount() {
        game("costly", 10, mapOf(mine[0]), costly = listOf(mine[0].first)); game("busy", 11, mapOf(mine[0]), done = false); game("other", 12, mapOf(mine[0]), by = ""); game("try", 13, mapOf(mine[0]), s = setup().copy(practice = true))
        File(dir, "broken.json").writeText("{"); assertEquals(emptyList<String>(), list())
    }
    @Test fun onlyTheLastGames() { for (i in 1..9) game("g$i", i.toLong(), mapOf(mine[0])); assertEquals((10 - OpenMistakes.GAMES..9).map { "g$it ${mine[0].first}" }, list()) }
    @Test fun whoseSide() { val s = setup(); assertEquals(if (s.white.kind == PlayerKind.HUMAN) PieceColor.WHITE else PieceColor.BLACK, Replay.side(s, null)) }
}
