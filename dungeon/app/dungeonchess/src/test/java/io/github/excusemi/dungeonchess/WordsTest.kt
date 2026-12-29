package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the boss says: short, dry, only against him (V062, "No cheesy lines"). */
class WordsTest {
    private fun lines(l: String, sec: String): Map<String, List<String>> { val s = org.json.JSONObject(File("../../texts/$l.json").readText()).getJSONObject(sec)
        return s.keys().asSequence().mapNotNull { k -> s.optJSONArray(k)?.let { a -> k to (0 until a.length()).map { a.get(it) as String } } }.toMap() }

    @Test fun oneShortLine() { for (l in listOf("en", "nl")) for (sec in listOf("react", "dm")) for ((k, v) in lines(l, sec)) for (t in v) assertTrue("$l $k: $t", t.length <= 50 && '\n' !in t) }

    @Test fun noRhymesAndNoStories() {
        for (l in listOf("en", "nl")) { val o = org.json.JSONObject(File("../../texts/$l.json").readText()); assertTrue(!o.has("rhymes")); assertEquals(setOf("name", "handout_mission", "handout_found", "handout_crit", "handout_favour"), o.getJSONObject("dm").keys().asSequence().toSet())
            assertTrue(lines(l, "react").keys.all { it.startsWith("you_") || it.startsWith("me_") }) }
    }

    /** Every reaction in the code has a line for at least one side, and every line is used. */
    @Test fun everyLineIsUsed() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/fx/DungeonFx.kt").readText().substringAfter("val REACT = mapOf(").substringBefore("\n        /**")
        val used = Regex("to \"(\\w+)\"").findAll(src).map { it.groupValues[1] }.toSet()
        assertEquals(used, lines("nl", "react").keys.map { it.substringAfter('_') }.toSet())
    }
}
