package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** About and the licences: nothing the licences ask for may get lost between the files and the screen. */
class CreditsTest {
    private val root = File("../../..")
    private val app = File("src/main/assets/licences/LICENSES.md").readText()
    private val sounds = File(root, "sounds/dungeon-default/pack/LICENSES.md").readText()

    private fun shown(md: String) = Credits.parse(md).joinToString("\n") { b ->
        when (b) { is Credits.Head -> b.text; is Credits.Para -> b.text; is Credits.Code -> b.text; is Credits.Row -> b.title + "\n" + b.cells.joinToString("\n") { "${it.first}: ${it.second}" } }
    }

    @Test fun nothingGetsLost() {
        for (md in listOf(app, sounds)) {
            val out = shown(md)
            // Every word and address of the file, without the marks of Markdown and the heading of the first column.
            val words = { s: String -> Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}._/:%-]*").findAll(s).map { it.value.trimEnd('.', ':', '/') }.toSet() }
            assertEquals(emptySet<String>(), words(Credits.clean(md).replace("|", " ")) - words(out) - setOf("Source", "File"))
            assertFalse("no Markdown", Regex("\\|\\s*-{3}|\\*\\*|`|]\\(").containsMatchIn(out))
        }
    }

    @Test fun everybodyIsThanked() {
        val g = Credits.groups(app, sounds)
        assertEquals(Credits.Group.entries.toList(), g.keys.toList()); for ((k, v) in g) assertTrue("$k", v.isNotEmpty())
        val named = g.values.flatten().toSet()
        assertEquals((Credits.sources(app) + Credits.sources(sounds)).toSet(), named)
        for (s in named) { assertTrue(s.short.isNotEmpty() && s.maker.isNotEmpty() && s.licence.isNotEmpty()); assertTrue(s.page.startsWith("https://")) }
        assertEquals("Maia 3", g.getValue(Credits.Group.MAIA).single().short)
        assertTrue(g.getValue(Credits.Group.SOUNDS).any { "VSCO 2" in it.name })
    }

    @Test fun theCompleteTexts() {
        for ((path, _) in Credits.TEXTS) {
            val f = if (path.endsWith("gpl-3.0.txt")) File(root, "LICENSE") else File("src/main/assets/$path")
            val raw = f.readText(); val t = Credits.reflow(raw)
            assertEquals(path, raw.split(Regex("\\s+")).filter { w -> w.isNotEmpty() && w.any { it != '-' } }, t.split(Regex("\\s+")).filter { w -> w.isNotEmpty() && w.any { it != '-' } })
            assertTrue(path, "opyright" in t)
        }
    }
}
