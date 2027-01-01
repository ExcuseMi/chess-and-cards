package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 0.4 lost the keys to Sound, Settings and Legend. */
class PagesTest {
    @Test fun everyPageHasAKeyAndLeadsHome() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/SetupActivity.kt").readText()
        for (p in SetupActivity.Page.entries) {
            // "Play on" is opened from Look back only, and its back key closes it: Look back lies under it.
            if (p == SetupActivity.Page.PLAY_ON) {
                assertNull(p.back); assertTrue("SetupActivity.playOn(this" in File("src/main/java/io/github/excusemi/dungeonchess/ReplayActivity.kt").readText()); assertEquals("only with a moment to play on from", 1, Regex("page = Page\\.PLAY_ON").findAll(src).count()); continue
            }
            // Home makes a key for every page with an icon; the others are opened by name from a key.
            // The players open from the plate with who plays, by way of askPlayer.
            if (p == SetupActivity.Page.PLAYERS) assertTrue(Regex("setOnClickListener \\{ askPlayer\\(1, Page.HOME\\)").containsMatchIn(src) && Regex("fun askPlayer[^\n]*(\n[^\n]*){0,3}Page.PLAYERS").containsMatchIn(src))
            // One opening opens from the list in the book.
            else if (p == SetupActivity.Page.OPENING) assertTrue(Regex("BookPage\\([^\n]*show\\(Page.OPENING\\)").containsMatchIn(src))
            // Which cards begin upgraded: from the line under the slider.
            else if (p == SetupActivity.Page.UPGRADES) assertTrue(Regex("HelpRow\\([^\n]*show\\(Page.UPGRADES\\)").containsMatchIn(src))
            else if (p.back != null) assertTrue("$p has a key", p.back == SetupActivity.Page.HOME && p.icon != null || Regex("(setOnClickListener|(linkRow|pages\\.link)\\([^\n]*) \\{[^\n]*show\\(Page\\.$p\\)|answer\\([^\n]*Page\\.$p\\)").containsMatchIn(src))
            if (p.icon != null) assertTrue(File("src/main/res/drawable-nodpi/ui21_ic_${p.icon}.png").isFile)
            assertEquals("$p leads home", SetupActivity.Page.HOME, generateSequence(p) { it.back }.take(5).last())
        }
    }

    /** Up to 0.7: what the app fetched goes, a zip of the player himself stays. */
    @Test fun onlyFetchedPacksAreRemoved() {
        assertEquals(listOf("memes", "cats"), AppPrefs.downloaded(listOf("memes", "mijn geluiden", "cats"), setOf("ver_memes", "ver_cats", "ver_gone", "name_mijn geluiden", "sound_set")))
    }

    /** Another player on the page of the opponents: his own choices come along, the kind of game just chosen stays. */
    @Test fun theOpponentPageNamesThePlayer() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/SetupActivity.kt").readText(); val page = src.substringAfter("private fun opponentPage()").substringBefore("private fun helpRow(")
        assertTrue("told(ng.who1, ng.kind)" in page && "val fits = fits(mine)" in page && "?: Ratings.fits(r)" in src && "if (!inGame) setOnClickListener { askPlayer(1, Page.OPPONENT) }" in page)
        assertTrue("if (playersBack == Page.OPPONENT) it.with(mode)" in src)
        for (m in listOf(Mode.CLASSIC, Mode.ALLIES)) { val his = NewGame().with(if (m == Mode.CLASSIC) Mode.ALLIES else Mode.CLASSIC).copy(level = 1400).own(); val g = NewGame().with(m).own(his).with(m); assertEquals(m, g.mode); assertEquals(1400, g.level) }
    }
}
