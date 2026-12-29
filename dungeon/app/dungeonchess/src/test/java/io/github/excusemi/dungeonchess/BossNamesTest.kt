package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** You play against the Lion or the Rat King, never against "Maia" (owner, 27 December). */
class BossNamesTest {
    private fun strings(dir: String): Map<String, String> = File("src/main/res/$dir").listFiles()!!.filter { it.extension == "xml" }.flatMap { f ->
        listOf("string", "item").flatMap { tag -> val l = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName(tag)
            (0 until l.length).map { i -> l.item(i).let { (it.attributes.getNamedItem("name")?.nodeValue ?: "${f.name}_item_$i") to it.textContent.replace("\\'", "'").replace("\\n", "\n") } } }
    }.toMap()
    private val all = mapOf("nl" to strings("values-nl"), "en" to strings("values"))
    private val marked = Regex("\\{[^}]*\\}")
    private fun texts(l: String) = File("../../texts/$l.json").readText()

    @Test fun maiaOnlyInTheThanks() {
        for ((l, s) in all) { assertEquals(l, setOf("thanks_maia"), s.filterValues { "maia" in it.lowercase() }.keys); assertTrue(l, Regex(": *\"[^\"]*Maia|^ *\"[^\"]*Maia[^\"]*\",?$", RegexOption.MULTILINE).findAll(texts(l)).none()) }
    }

    /** On the screen the name, or "tegenstander" / "opponent" (owner, 27 December). */
    @Test fun nobodyIsCalledABoss() {
        val word = Regex("\\b(boss|bosses|baas|bazen)\\b", RegexOption.IGNORE_CASE)
        for ((l, s) in all) { assertEquals(l, emptyMap<String, String>(), s.filterValues { word.containsMatchIn(marked.replace(it, "")) }); assertTrue(l, !Regex("\"(title|text)\": *\"[^\"]*\\b(boss|baas|bazen)\\b", RegexOption.IGNORE_CASE).containsMatchIn(texts(l))) }
    }

    @Test fun everyBossHasANameWithItsArticle() {
        for (b in Boss.ALL + null) for ((l, s) in all) { val n = s.getValue(b?.key ?: "boss_unknown"); if (b?.pair == true) { assertEquals(if (l == "nl") "Poe en Sky" else "Poe and Sky", n); continue }; assertTrue("$l $n", Regex(if (l == "nl") "(de|het|je) [\\p{L} ]+" else "(the|your) [\\p{L} ]+").matches(n)) }
    }

    /** The same places in both languages, a capital exactly where a sentence begins, and nobody a "she". */
    @Test fun marksAreInTheRightPlace() {
        assertEquals(all.getValue("nl").filterValues { marked.containsMatchIn(it) }.keys, all.getValue("en").filterValues { marked.containsMatchIn(it) }.keys)
        for ((l, s) in all) for ((k, t) in s) for (m in marked.findAll(t)) {
            val first = m.range.first == 0 || Regex("[.!?] $|\n$").containsMatchIn(t.substring(0, m.range.first))
            assertEquals("$l $k: $t", if (first) "{Boss}" else "{boss}", m.value)
            assertTrue("$l $k: $t", !Regex(if (l == "nl") "\\b(ze|zij|haar)\\b" else "\\b(she|her|hers)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t))
        }
    }
    @Test fun nobodyIsAShe() {
        val hers = Regex("\\b(haar|she|her|hers)\\b", RegexOption.IGNORE_CASE)
        for ((l, s) in all) assertEquals(l, emptyList<String>(), s.filter { (k, t) -> !k.startsWith("fx_strings.xml_item") && hers.containsMatchIn(t) }.map { "${it.key}: ${it.value}" })
    }

    /** Every text for every boss: filled in, one article, and all of them written to build/boss-texts.txt for reading. */
    @Test fun filledForEveryBoss() {
        val out = StringBuilder()
        for ((l, s) in all) for (b in Boss.ALL + null) for (who in if (b?.pair == true) 0..1 else 0..0) { /* Of two brothers the text names the one who plays. */ val name = s.getValue(b?.keyOf(who) ?: "boss_unknown")
            for ((k, t) in s) if (marked.containsMatchIn(t)) {
                val n = (Regex("%(\\d)\\$").findAll(t).maxOfOrNull { it.groupValues[1].toInt() } ?: 0)
                val args = (1..n).map { i -> if ("%$i\$d" in t) 3 else "het paard" }.toTypedArray<Any>()
                val f = Boss.fill(t) { name }.let { if (n == 0) it else String.format(it, *args) }
                assertTrue("$l $k: $f", !Regex("[{}%]|\\b(de|het|the) (de|het|the|je|your)\\b", RegexOption.IGNORE_CASE).containsMatchIn(f)); assertTrue("$l $k: $f", name in f || name.start() in f)
                if (b?.id in listOf("rat", "boar", "cats", null)) out.append("$l $k: $f\n")
            } }
        File("build/boss-texts.txt").writeText(out.toString())
    }

    /** A text with a mark never goes to the screen by getString alone. */
    @Test fun marksAreAlwaysFilled() {
        val src = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val bare = Regex("(?:getString|setText)\\([^\\n]*?R\\.string\\.(\\w+)").findAll(src).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), bare intersect all.getValue("en").filterValues { marked.containsMatchIn(it) }.keys)
    }
}
