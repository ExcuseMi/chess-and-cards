package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The statistics: what is kept of a game, and what is said about it. */
class StatsTest {
    private fun dir() = java.nio.file.Files.createTempDirectory("facts").toFile().apply { deleteOnExit() }
    private fun fact(i: Int, slips: Map<Slip, Int> = emptyMap(), help: Int = 0, saved: Int = 0, opening: String = "", res: Int = 1) = Fact("g$i", i.toLong(), Mode.ALLIES, true, res, 30, slips, true, help, saved, "C50", opening)

    @Test fun theBookKeepsEveryGameOnce() {
        val d = dir(); val b = FactBook(d); val f = fact(2, mapOf(Slip.FORK to 2, Slip.OTHER to 1), 300, 4, "Italian Game: Giuoco Piano", -1)
        assertTrue(b.add("p1", f)); assertFalse(b.add("p1", f)); assertTrue(b.add("p1", fact(1))); assertEquals(listOf(fact(1), f), b.of("p1")); assertFalse(b.add("", f)); assertTrue(b.of("p2").isEmpty())
        // Half a line: only that one is lost.
        File(d, "p1.jsonl").appendText("{\"id\":\"g"); assertTrue(b.add("p1", fact(3))); assertEquals(3, b.of("p1").size); b.drop("p1"); assertTrue(b.of("p1").isEmpty())
    }

    /** Scholar's mate: Black lets himself be mated; played, judged and gathered as the app does it. */
    private fun game(d: File, id: String, judged: Boolean = true, change: (GameSetup) -> GameSetup = { it }): GameSetup {
        val s = change(NewGame(two = true, help = HelpChoice.ALLIES, who1 = "p1", name1 = "A", who2 = "p2", name2 = "B").build(Rules()).copy(aid = Aid(2, 400, true)))
        val u = "e2e4 e7e5 f1c4 b8c6 d1h5 g8f6 h5f7"; var p = io.github.excusemi.evo.chesscore.ChessPosition.START; val start = p.fen; for (m in u.split(' ')) p = p.play(p.move(m)!!)
        File(d, "$id.json").writeText(JSONObject().put("id", id).put("started", 5).put("plies", 7).put("fen", start).put("moves", u).put("result", "1-0").put("reason", Ev.CHECKMATE).put("winner", "WHITE").put("opening", "Italian Game").put("eco", "C50").put("setup", s.toJson()).toString())
        if (judged) File(d, "$id.eval").writeText(JSONObject().put("v", Replay.VERSION).put("by", "x").put("moves", u).put("line", org.json.JSONArray(List(8) { if (it < 6) 0.5 else 1.0 })).put("done", true).put("faults", JSONObject().put("6", "g7g6"))
            .put("told", JSONObject().put("6", JSONObject().put("line", "g7g6").put("lesson", Msg("lesson_mated", 3).save()))).toString())
        return s
    }

    @Test fun aJudgedGameIsGathered() {
        val d = dir(); val b = FactBook(dir()); game(d, "a"); game(d, "notyet", judged = false); game(d, "try") { it.copy(practice = true) }
        repeat(2) { b.gather(d) { it != "p9" } }
        val w = b.of("p1").single(); val l = b.of("p2").single(); assertEquals("a", w.id); assertEquals(1 to -1, w.result to l.result); assertEquals(4 to 3, w.moves to l.moves)
        assertTrue(w.slips.isEmpty()); assertEquals(mapOf(Slip.MATED to 1), l.slips); assertEquals(0 to 400, w.help to l.help); assertEquals("Italian Game", l.opening)
        // Judged later: then it is there too. Somebody who is not a player here any more keeps nothing.
        game(d, "notyet"); b.gather(d) { it == "p1" }; assertEquals(2, b.of("p1").size); assertEquals(1, b.of("p2").size)
        // The tape has gone: the fact stays.
        d.listFiles()!!.forEach { it.delete() }; b.gather(d) { true }; assertEquals(2, b.of("p1").size)
    }

    @Test fun nothingIsSaidAboutTooFewGames() {
        val s = Stats((1..4).map { fact(it, mapOf(Slip.FORK to 2)) }); assertFalse(s.enough); assertNull(s.slips); assertNull(s.most); assertNull(s.help)
        val t = Stats((1..12).map { fact(it, mapOf(Slip.FORK to 1)) }); assertEquals(1f, t.slips!!.now); assertNull("two older games are not enough", t.slips!!.before)
    }

    @Test fun fewerMistakesAndLessHelp() {
        val s = Stats((1..10).map { fact(it, mapOf(Slip.ALONE to 3), 600, 2) } + (11..20).map { fact(it, mapOf(Slip.FORK to 1), 300, 1) })
        assertEquals(-2f, s.slips!!.by!!, 0.01f); assertEquals(-300f, s.help!!.by!!, 0.01f); assertEquals("only of the last games", Slip.FORK, s.most); assertEquals(10, s.saved)
        assertNull("no real difference", Stats((1..20).map { fact(it, mapOf(Slip.ALONE to if (it == 20) 2 else 1)) }).slips!!.by)
        assertNull("two as often: neither", Stats((1..10).map { fact(it, mapOf(Slip.ALONE to 1, Slip.FORK to 1)) }).most); assertNull("no help, no line", Stats((1..10).map { fact(it) }).help)
    }

    @Test fun openingsByFamily() {
        val l = (1..3).map { fact(it, opening = "Italian Game: Giuoco Piano") } + (4..6).map { fact(it, opening = "Italian Game", res = -1) } + fact(7, opening = "French Defence")
        assertEquals(listOf(Stats.Opening("Italian Game", 6, 3, 0, 3)), Stats(l).openings)
    }

    @Test fun everyLessonHasItsKind() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/DungeonGame.kt").readText().substringAfter("fun lessonOf(").substringBefore("\n        }\n    }")
        assertEquals(Regex("\"(lesson_[a-z]+)\"").findAll(src).map { it.groupValues[1] }.toSet(), Slip.entries.mapNotNull { it.lesson }.toSet())
    }

    @Test fun theClimbPutsThePlayerBetweenTheBosses() {
        val c = Climb(940, 700); assertEquals(2, c.passed); assertEquals("goat", c.next!!.id); assertEquals(240, c.by); assertNull(c.spots[2].boss); assertNull(Climb(700, 700).by)
        assertEquals(0, Climb(100, null).passed); assertNull(Climb(2500, 600).next); assertEquals(Boss.ALL.size + 1, Climb.ROAD.size)
        // On every place: nobody touches his neighbour, everything on the page, and the number under the player is free.
        for (l in listOf(100) + Boss.ALL.map { it.level }) { val s = Climb(l, 600).spots; val me = s.single { it.boss == null }
            for (i in s.indices) { val a = s[i]; assertTrue("$l $i", a.x - a.size / 2 >= 10 && a.x + a.size / 2 <= 712 && a.y - a.size / 2 >= 4 && a.y + a.size / 2 <= 790)
                for (b in s.drop(i + 1)) assertTrue("$l ${a.boss?.id} ${b.boss?.id}", kotlin.math.hypot(a.x - b.x, a.y - b.y) > (a.size + b.size) / 2 + 6) }
            val y = me.y + me.size / 2 + 26; for (b in s) if (b !== me) assertTrue("$l number on ${b.boss!!.id}", kotlin.math.hypot((b.x - me.x).let { d -> maxOf(0f, kotlin.math.abs(d) - 55) }, b.y - y) > b.size / 2 + 8) }
    }

    /** The small boards tell the truth: the marked pieces are really attacked, and mate is mate. */
    @Test fun theSmallBoardsAreRealChess() {
        for (k in Slip.entries) { val b = SlipBoard.of(k); if (k == Slip.OTHER) { assertNull(b); continue }; b!!
            val at = b.men.associate { (f, r, m) -> (f to r) to m }; assertEquals(b.men.size, at.size)
            for (q in b.marks) { val m = at.getValue(q); assertEquals("$k", b.good, m.isLowerCase())
                assertTrue("$k", b.men.any { (f, r, a) -> a.isLowerCase() != m.isLowerCase() && hits(a, f, r, q, at.keys) }) }
            if (k == Slip.MATE || k == Slip.MATED) { val foes = b.men.filter { it.third.isLowerCase() != at.getValue(0 to 0).isLowerCase() }
                for (q in listOf(1 to 0, 0 to 1, 1 to 1)) assertTrue("$k $q", foes.any { (f, r, a) -> (f to r) != q && hits(a, f, r, q, at.keys - (0 to 0)) }) } }
    }
    private fun hits(a: Char, f: Int, r: Int, q: Pair<Int, Int>, full: Set<Pair<Int, Int>>): Boolean { val x = q.first - f; val y = q.second - r; val ax = kotlin.math.abs(x); val ay = kotlin.math.abs(y)
        val free = maxOf(ax, ay) < 2 || (f + x / 2 to r + y / 2) !in full
        return when (a.lowercaseChar()) { 'n' -> ax + ay == 3 && ax > 0 && ay > 0; 'k' -> maxOf(ax, ay) == 1; 'p' -> ax == 1 && y == (if (a == 'p') 1 else -1); 'b' -> ax == ay && ax > 0 && free; 'r' -> (ax == 0) != (ay == 0) && free; else -> (ax == ay || ax == 0 || ay == 0) && ax + ay > 0 && free } }
}
