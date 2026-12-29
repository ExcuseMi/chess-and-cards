package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Squares in capitals on the end screen (MINI-BOARD.md); what there is to remember is in [ReplayTest]. */
class EndMomentsTest {
    @Test fun squaresInCapitals() {
        assertEquals("Paard D5 slaat paard E7, e4x blijft", Squares.show("Paard d5 slaat paard e7, e4x blijft"))
        val get = { k: String -> mapOf("msg_x" to "%1\$s van %2\$s", "msg_y" to "%1\$s", "piece_the_n" to "het paard", "piece_on" to "%1\$s op %2\$s", "word_and" to "en", "idea_name_a4" to "nee")[k] }
        assertEquals("Het paard van B1", MsgText.text(Msg("x", "piece_the_n", "b1"), get)); assertEquals("B1, C3 van E4", MsgText.text(Msg("x", "b1, c3", "e4"), get))
        assertEquals("Het paard op G5", MsgText.text(Msg("y", Pieces(listOf('n' to "g5"))), get))
        val low = Regex("(?<![%\\w])[a-h][1-8](?!\\w)")
        for (d in listOf("values", "values-nl")) for (f in File("src/main/res/$d").listFiles()!!) for (l in f.readLines()) Regex(">([^<]+)<").findAll(l).forEach { assertFalse("${f.name}: ${it.groupValues[1]}", low.containsMatchIn(it.groupValues[1])) }
    }
}
