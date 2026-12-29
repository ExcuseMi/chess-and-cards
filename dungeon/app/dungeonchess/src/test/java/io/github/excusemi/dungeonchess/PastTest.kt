package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** The lasting record of games, and the columns of its chart. */
class PastTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK; private val utc = TimeZone.getTimeZone("UTC")
    private fun dir() = java.nio.file.Files.createTempDirectory("past").toFile().apply { deleteOnExit() }
    private fun solo(who: String, mode: Mode = Mode.ALLIES) = NewGame().with(mode).copy(who1 = who, name1 = "Emma").build(Rules()).let { s -> if (s.white.kind == PlayerKind.HUMAN) s else s.swapped() }
    private fun duo(a: String, b: String) = solo(a).let { it.copy(black = it.white.copy(who = b, name = "Tom", slot = 2)) }
    private fun at(y: Int, m: Int, d: Int) = Calendar.getInstance(utc).apply { clear(); set(y, m - 1, d, 15, 0) }.timeInMillis
    private fun game(i: Int, t: Long, res: Int, value: Int? = null, by: Int? = null) = Past("g$i", t, Mode.ALLIES, null, 800, res, 40, false, value, by)

    @Test fun aGameIsKeptForBothPlayers() {
        val b = PastBook(dir()); val r = Ratings(); val s = duo("p1", "p2"); val did = r.count("x", s, B, 0, false)
        for ((w, p) in Past.of("x", 5L, s, B, Ev.CHECKMATE, 31, did, "") { c -> if (c == W) 610 else 720 }) assertTrue(b.add(w, p))
        val a = b.of("p1").single(); val z = b.of("p2").single(); assertEquals(-1, a.result); assertEquals(1, z.result); assertEquals("p2", a.other); assertEquals("p1", z.other); assertEquals(720, a.level); assertEquals(610, z.level)
        assertEquals(did.getValue(W).value, a.value); assertEquals(did.getValue(B).by, z.by); assertTrue(a.mate)
        assertFalse("twice", b.add("p1", a)); assertEquals(1, b.of("p1").size)
        // A guest keeps nothing; a game that did not count says why.
        val g = Past.of("y", 6L, duo("p1", ""), W, Ev.RESIGN, 40, emptyMap(), "guest") { 0 }; assertEquals(setOf("p1"), g.keys); assertEquals("", g.getValue("p1").other); assertEquals("guest", g.getValue("p1").why); assertNull(g.getValue("p1").value)
    }

    private fun tape(id: String, s: GameSetup, start: Long, winner: PieceColor?, over: Boolean = true) = JSONObject().put("id", id).put("started", start).put("ms", 100).put("plies", 40).put("setup", s.toJson()).apply { if (over) put("result", "x").put("reason", Ev.RESIGN); winner?.let { put("winner", it.name) } }

    @Test fun whatIsThereIsTakenOverOnce() {
        val d = dir(); val b = PastBook(d); val r = Ratings(); val s = solo("p1"); val did = r.count("a", s, W, 800, false)
        // Played in the new version before it was filled: not twice, and never without its level.
        b.add("p1", Past.of("a", 1100L, s, W, Ev.RESIGN, 40, did, "") { 800 }.getValue("p1"))
        val tapes = listOf(tape("b", s, 500, B), tape("a", s, 1000, W), tape("open", s, 2000, null, over = false), tape("gone", solo("p9"), 1, W), tape("guest", solo(""), 1, W), JSONObject("{\"id\":\"bad\",\"result\":\"x\"}"))
        b.fill(tapes, Ratings(r.json().toString())) { it == "p1" }
        assertEquals(listOf("b", "a"), b.of("p1").map { it.id }); assertNull(b.of("p1")[0].value); assertEquals(did.getValue(W).value, b.of("p1")[1].value); assertTrue(b.of("p9").isEmpty())
        b.fill(tapes + tape("late", s, 9000, W), r) { true }; assertEquals("only once", 2, b.of("p1").size)
        // The level of a game that was first known without it.
        b.add("p1", b.of("p1")[0].copy(value = 640, by = 40)); assertEquals(640, b.of("p1")[0].value); assertEquals(2, b.of("p1").size)
    }

    @Test fun aBrokenRecordStopsNothing() {
        val d = dir(); val b = PastBook(d); b.add("p1", game(1, 1, 1)); val f = File(d, "p1.jsonl"); f.appendText("nonsense\n{\"id\":\"\",\"t\":3}\n{\"id\":\"half\",\"t\"")
        assertTrue(b.add("p1", game(2, 2, -1))); assertEquals(listOf("g1", "g2"), b.of("p1").map { it.id })
        val x = dir(); File(x, "p1.jsonl").mkdirs(); val y = PastBook(x); assertFalse(y.add("p1", game(1, 1, 1))); assertTrue(y.of("p1").isEmpty())
        val file = File(dir(), "a file").apply { writeText("") }; assertFalse(PastBook(file).add("p1", game(1, 1, 1))); PastBook(file).fill(emptyList(), Ratings()) { true }
    }

    /** Whose the old numbers are changes the numbers of now; what was played stays, and goes with its player. */
    @Test fun itBelongsToItsPlayer() {
        val b = PastBook(dir()); b.add("p1", game(1, 1, 1, 640, 40)); b.add("p2", game(1, 1, -1, 560, -40).copy(other = "p1"))
        val r = Ratings("{\"players\":[{\"id\":\"\",\"ALLIES\":{\"value\":900,\"games\":9}},{\"id\":\"p1\",\"ALLIES\":{\"value\":640,\"games\":1}}]}")
        r.give("p1", setOf(Mode.ALLIES)); assertEquals(900, r.of("p1")!!.get(Mode.ALLIES).value); assertEquals(640, b.of("p1").single().value)
        assertTrue("nobody's numbers have no record", b.of(Ratings.OLD).isEmpty()); assertFalse(b.add(Ratings.OLD, game(3, 3, 1))); b.drop(Ratings.OLD)
        b.drop("p1"); assertTrue(b.of("p1").isEmpty()); assertEquals("p1", b.of("p2").single().other)
        val src = File("src/main/java/io/github/excusemi/dungeonchess/Players.kt").readText(); assertTrue("PastBook.open(c).drop(id)" in src)
    }

    @Test fun columnsFollowTheCalendar() {
        val l = listOf(game(1, at(2026, 1, 5), 1, 640, 40), game(2, at(2026, 1, 11), -1, 600, -40), game(3, at(2026, 1, 12), 0, 610, 10), game(4, at(2026, 4, 1), 1), game(5, at(2026, 4, 30), 1, 700, 90))
        fun c(z: Course.Zoom) = Course(l, z, utc)
        val m = c(Course.Zoom.MONTHS).columns; assertEquals(4, m.size); assertEquals(listOf(1, 0, 0, 2), m.map { it.won }); assertEquals(1, m[0].drawn); assertEquals(1, m[0].lost)
        assertEquals("the last level of the month, and it stays without games", listOf(610, 610, 610, 700), m.map { it.level }); assertEquals(listOf(true, false, false, true), m.map { it.fresh })
        val w = c(Course.Zoom.WEEKS); assertEquals("Monday 5 to Sunday 11 is one week", 2, w.columns[0].games.size); assertEquals(1, w.columns[1].games.size); assertEquals(17, w.columns.size); assertEquals(5, w.far); assertEquals(5, w.first(0)); assertEquals(0, w.first(99))
        val g = c(Course.Zoom.GAMES); assertEquals(5, g.columns.size); assertEquals(600, g.began); assertEquals(610, g.columns[3].level); assertEquals(0, g.far)
        assertTrue(Course(emptyList(), Course.Zoom.MONTHS, utc).columns.isEmpty())
        // A clock that was wrong once does not make it endless.
        assertTrue(Course(listOf(game(1, 0, 1), game(2, at(2026, 1, 1), 1)), Course.Zoom.WEEKS, utc).columns.size <= 2000)
    }

    @Test fun summerTimeKeepsTheMonths() { val z = TimeZone.getTimeZone("Europe/Brussels"); val l = (0 until 400).map { game(it, at(2026, 1, 1) + it * 86_400_000L, 1) }
        for (zoom in listOf(Course.Zoom.WEEKS, Course.Zoom.MONTHS)) assertEquals(400, Course(l, zoom, z).columns.sumOf { it.games.size }) }
}
