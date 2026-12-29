package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** The opponents since 0.14: the Toad and the Boar changed places, the Bear and the White Tiger came, the Lion went. What was played before keeps its animal. */
class OrderTest {
    private val r = Rules()
    private fun set(level: Int) = NewGame(level = level, side = Side.WHITE).build(r, Random(1))
    private val now = listOf(600 to "rat", 800 to "toad", 1000 to "goat", 1200 to "boar", 1400 to "bull", 1600 to "cats", 1800 to "bear", 2000 to "tiger", 2200 to "dragon")
    private val before = listOf(600 to "rat", 800 to "boar", 1000 to "goat", 1200 to "toad", 1400 to "bull", 1600 to "cats", 1800 to "lion", 2200 to "dragon")
    private fun List<Pair<Int, String>>.at(level: Int) = last { it.first <= level }.second
    /** As 0.13 wrote it down. */
    private fun old(level: Int, first: Int = -1) = set(level).toJson().apply { remove("foe"); remove("first"); if (first >= 0) put("first", first) }.toString()

    @Test fun theOrder() {
        assertEquals(now, Boss.ALL.map { it.level to it.id })
        for (l in MaiaLevel.STEPS) { assertEquals(now.at(l), Boss.of(l).id); assertEquals(now.at(l), set(l).foe); assertEquals(now.at(l), GameSetup.parse(set(l).toJson().toString()).boss!!.id) }
        // The words are the level's: the same as before, and Expert for 2000 and 2100.
        for ((d, w) in listOf("values" to "Beginner,Explorer,Player,Good player,Sharp player,Skilled player,Strong player,Expert,Master", "values-nl" to "Beginner,Ontdekker,Speler,Goede speler,Slimme speler,Handige speler,Sterke speler,Expert,Meester")) {
            val x = java.io.File("src/main/res/$d/cards_strings.xml").readText()
            for (l in MaiaLevel.STEPS) assertEquals("$d $l", w.split(',')[minOf(8, (l - 600) / 200)], Regex("\"${MaiaLevel.word(l)}\">([^<]*)<").find(x)!!.groupValues[1]) }
        assertEquals("", NewGame(two = true).build(r, Random(1)).foe)
    }

    @Test fun oldGamesKeepTheirAnimal() {
        for (l in MaiaLevel.STEPS) {
            val pair = before.at(l) == "cats"; val g = GameSetup.parse(old(l, if (pair) 1 else -1)); assertEquals("$l", before.at(l), g.boss!!.id); assertEquals(l, g.black.elo)
            // Left and opened again, any number of times.
            assertEquals(g, GameSetup.parse(g.toJson().toString())); if (pair) assertEquals("bull", GameSetup.parse(old(l)).boss!!.id)
            // Another game after it is against who sits there now.
            assertEquals(now.at(l), g.drawn(Random(1)).boss!!.id); assertEquals(now.at(l), g.rematch(Random(1)).drawn(Random(1)).boss!!.id)
            // The record: with the animal's name only for the brothers.
            fun past(boss: String) = Past.of("""{"v":1,"id":"a","t":1,"mode":"ALLIES","level":$l,"res":1,"plies":40$boss}""")!!.foe!!.id
            assertEquals(if (pair) "bull" else before.at(l), past("")); if (pair) assertEquals("cats", past(",\"boss\":\"cats\""))
            for (s in listOf(g, set(l))) { val p = Past.of("b", 2, s.copy(white = s.white.copy(who = "e")), null, Ev.RESIGN, 40, emptyMap(), "") { l }.getValue("e"); assertEquals(s.boss, p.foe); assertEquals(p, Past.of(p.json().toString())) }
        }
    }

    /** The level changes while an old game runs: the same animal as long as the new level is of the same one, else who sits there now. */
    @Test fun theLevelInAnOldGame() {
        val a = NewGame(level = 1800, side = Side.WHITE); val g = GameSetup.parse(old(1800)); assertEquals("lion", g.live(a, a.copy(level = 1900), r).boss!!.id); assertEquals("tiger", g.live(a, a.copy(level = 2000), r).boss!!.id)
        val b = a.copy(level = 800); val h = GameSetup.parse(old(800)); assertEquals("boar", h.live(b, b.copy(level = 900), r).boss!!.id); assertEquals("goat", h.live(b, b.copy(level = 1000), r).boss!!.id)
        assertEquals("lion", g.live(a, a.copy(bar = EvalMode.entries.first { it != a.bar }), r).boss!!.id)
    }
}
