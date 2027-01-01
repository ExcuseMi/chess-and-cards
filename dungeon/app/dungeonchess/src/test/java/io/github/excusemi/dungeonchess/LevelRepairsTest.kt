package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** What the review of 0.15.21 found in the levels. */
class LevelRepairsTest {
    private val W = PieceColor.WHITE; private val C = Mode.CLASSIC; private val A = Mode.ALLIES
    private val rules = Rules.parse(File("src/main/assets/rules.json").readText())
    private fun setup(m: Mode, level: Int = 1000, free: Boolean = false) = NewGame(who1 = "a", side = Side.WHITE, level = level, freestyle = free).with(m).build(rules, Random(1))
    private var n = 0
    private fun Ratings.game(m: Mode, won: Boolean? = true, level: Int = 1000) = count("g${n++}", setup(m, level), when (won) { true -> W; false -> W.opposite; null -> null }, level, false).getValue(W)
    private fun past(i: Int, c: Ratings.Change?) = Past("p$i", 86_400_000L * i, C, null, 1000, 1, 40, false, c?.value, c?.by, "")

    @Test fun theStartIsWhereTheNumberReallyBegan() {
        val r = Ratings(); val l = arrayListOf(r.game(C)); assertEquals(600, r.of("a")!!.begun(C).value)
        r.start("a", 1500, 200); assertEquals(1500, r.of("a")!!.begun(C).value); assertEquals("only what the games did", l[0].by, r.of("a")!!.get(C).value - 1500)
        l += r.game(C, false); r.start("a", 1400, 200); repeat(6) { l += r.game(C, it % 2 == 0) }
        val p = Ratings(r.json().toString()).of("a")!!; assertEquals("kept", 1400, p.begun(C).value)
        // The chart: no cliff, and it ends at the number.
        val games = l.mapIndexed(::past); assertEquals(600, Course(games, Course.Zoom.GAMES).began)
        val c = Course(games, Course.Zoom.GAMES, start = 1400); assertEquals(1400, c.began); assertEquals(1400 + l[0].by, c.columns[0].level); assertEquals(p.get(C).value, c.columns.last().level)
        for (i in 1 until l.size) assertEquals("$i", l[i].by, c.columns[i].level!! - c.columns[i - 1].level!!)
        // A start that fits none of it changes nothing.
        assertEquals(games.map { it.value }, Course(games, Course.Zoom.GAMES, start = 200).columns.map { it.level })
    }

    @Test fun aNewKindOfGameStartsFromNow() {
        val r = Ratings(); r.start("a", 700, 290); repeat(12) { r.game(C) }; val now = r.of("a")!!.get(C).value; assertTrue("$now", now > 900)
        r.start("a", 1100, 250); assertEquals("they stand on their own", now, r.of("a")!!.get(C).value); assertEquals(700, r.of("a")!!.begun(C).value)
        assertEquals("his real chess, with the cards", now + 250, r.told("a", A)!!.value); val g = r.game(A); assertEquals(now + 250, g.value - g.by); assertEquals(Ratings.Begun(now + 250, 250), r.of("a")!!.begun(A))
        // Only cards until now: chess begins at what was found last.
        val x = Ratings(); x.start("b", 700, 290); val s = setup(A).let { it.copy(white = it.white.copy(who = "b")) }; repeat(6) { x.count("x$it", s, W, 1000, false) }; x.start("b", 1000, 270); assertEquals(1000, x.told("b", C)!!.value); assertEquals(990, x.of("b")!!.begun(A).value)
        // The advice before the first game and after it goes by the same level.
        val k = Known(Players("""{"list":[{"id":"a","name":"Emma","pic":"x"}]}"""), r, Levels()); assertEquals(now, k.bare("a", Mode.FREESTYLE, rules))
    }

    @Test fun oldNumbersAreReadAsTheyWere() {
        val p = Ratings("""{"players":[{"id":"a","begin":700,"plus":290,"ALLIES":{"value":900,"games":3},"CLASSIC":{"value":720,"games":3}}]}""").of("a")!!
        assertEquals(Ratings.Begun(990, 290), p.begun(A)); assertEquals(Ratings.Begun(700, 0), p.begun(C))
    }

    @Test fun plainCardsInFreestyleAreNoFairGameByThemselves() {
        val k = Known(Players("""{"list":[{"id":"a","name":"Emma","pic":"x"}]}"""), Ratings("""{"players":[{"id":"a","FREESTYLE":{"value":1200,"games":20}}]}"""), Levels())
        fun aid(level: Int) = NewGame(who1 = "a", level = level, side = Side.WHITE, freestyle = true).with(A).let { it.build(rules, Random(1)).stronger(rules, k, Pairs(), it).aid!! }
        assertFalse("a weak one", aid(600).fits); assertFalse(aid(1200).fits); assertTrue("the cards make up for it", aid(1200 + rules.helpWorth(Helping.CARDS, 1200)).fits)
        // Beating somebody far weaker is worth next to nothing.
        val r = Ratings("""{"players":[{"id":"a","FREESTYLE":{"value":1200,"games":20}}]}"""); val s = NewGame(who1 = "a", level = 600, side = Side.WHITE, freestyle = true).with(A).let { it.build(rules, Random(1)).stronger(rules, k, Pairs(), it) }
        assertTrue(r.count("1", s, W, 600, false).getValue(W).by <= 1)
    }

    @Test fun aWrongLevelByHandCanBeTakenAway() {
        val r = Ratings(); r.start("a", 2400, 150); repeat(6) { r.game(C, false) }; repeat(2) { r.game(A, false) }; val c = r.of("a")!!.get(C).value; assertTrue("$c", c > 1250)
        r.again("a", 1000, 270); val p = Ratings(r.json().toString()).of("a")!!; assertEquals(Ratings.Rating(1000, 1), p.get(C)); assertEquals(Ratings.Rating(1270, 1), p.get(A)); assertEquals(Ratings.Begun(1270, 270), p.begun(A))
        // Near enough: his games keep what they did.
        r.again("a", 1150, 270); assertEquals(Ratings.Rating(1000, 1), r.of("a")!!.get(C))
        assertEquals("the recommended opponent, too", 1000 + rules.helpWorth(Helping.CARDS, 1000), rules.withCards(1000, A)); assertEquals(1000, rules.withCards(1000, C))
    }

    @Test fun aGameMadeEvenSaysNothingAboutMistakes() {
        val d = java.nio.file.Files.createTempDirectory("even").toFile().apply { deleteOnExit() }; val s = Sim(setup(C), FallbackEngine(Random(3)), 3, latency = 100)
        s.tape = Tape.open(d, "g", s.setup, s.dg, { it.run() }, { s.time }, 1L)!!; s.run(30); if (s.dg.ended == null) { s.dg.resign(W); s.step(1000) }
        val r = Replay.open(d, "g")!!; r.work(FallbackEngine(Random(1)), rules); assertEquals(1, Fact.of(r, emptyList()).size)
        val even = setup(C).madeEven(rules, Edge(1, Helping.ALL), null, 10); val x = Replay(JSONObject(r.info.toString()).put("even", even.toJson()), r.setup, r.positions, r.moves, r.cards, r.good); x.work(FallbackEngine(Random(1)), rules)
        assertTrue(x.done); assertTrue(Fact.of(x, emptyList()).isEmpty())
    }

    /** Owner, 01-01: the key does not save a level. */
    @Test fun madeEvenAndStillLostIsALoss() {
        val plain = setup(C); val even = plain.madeEven(rules, Edge(1, Helping.ALL), null, 10); val me = PieceColor.entries.first { plain[it == W].who == "a" }; val him = me.opposite
        assertNotEquals(plain.kind, even.kind); val lost = Ratings().count("g", even, him, 1300, false); assertEquals("as without the help", Ratings().count("g", plain, him, 1300, false), lost); assertTrue(lost.getValue(me).by < 0); assertEquals(C, lost.getValue(me).mode)
        for (w in listOf(me, null)) { assertTrue(Ratings().count("g", even, w, 1300, false).isEmpty()); assertEquals("even", Ratings.whyNot(even.counted(w), false, true)) }
        assertNull(Ratings.whyNot(even.counted(him), false, true)); assertTrue("a move taken back counts nothing", Ratings().count("g", even, him, 1300, true).isEmpty())
        val past = Past.of("g", 1L, even.counted(him), him, Ev.RESIGN, 40, lost, "") { 1300 }.getValue("a"); assertEquals("filed with its number", C, past.mode)
    }
}
