package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** What the review of 0.15.20 found in the texts stays repaired. */
class TextRepairsTest {
    private fun res(l: String) = File("src/main/res/$l").listFiles()!!.filter { it.extension == "xml" }.joinToString("\n") { it.readText() }
    private val en = res("values"); private val nl = res("values-nl")

    @Test fun oneTurnIsOneTurn() { for ((t, one) in listOf(en to "turn", nl to "beurt")) for (k in listOf("active_turns", "lift_shield"))
        assertTrue(k, t.substringAfter("<plurals name=\"$k\"><item quantity=\"one\">", "").substringBefore("</item>").endsWith("d $one")) }

    /** A game is "spel" and its number a level, everywhere. */
    @Test fun oneWordForOneThing() {
        assertFalse(Regex("(?i)\\bpartij").containsMatchIn(nl)); assertFalse(Regex("(?i)\\bpartij").containsMatchIn(File("../../texts/nl.json").readText()))
        for ((t, w) in listOf(en to "level", nl to "niveau")) assertTrue(w in t.substringAfter("\"msg_rating_off\">").substringBefore("<"))
        assertFalse("counts for nothing" in en)
    }

    /** A remark on a card is no music; the app is not for the Evo alone. */
    @Test fun signsAndPlaces() {
        assertFalse(File("src/main/res/drawable-nodpi/ui21_ic_note.png").exists())
        for (t in listOf(en, nl)) assertFalse("Evo" in t.substringAfter("\"about_what\">").substringBefore("<"))
        val setup = File("src/main/java/io/github/excusemi/dungeonchess/SetupActivity.kt").readText().substringAfter("private fun setupSheet()").substringBefore("dragSeats(seats)")
        assertFalse("his level stands on his own plate", "ng.level" in setup)
    }
}
