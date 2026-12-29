package io.github.excusemi.dungeonchess

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** BUILD-SPEC 7 and 8.13: texts/en.json and nl.json have equal keys and placeholders, lines of 70 at most, preset lines 28. */
class TextsTest {
    private fun load(lang: String) = JSONObject(File("../../texts/$lang.json").readText())

    /** Every string with its dotted path; list items as path[i] (couplet lines as path[i][j]). */
    private fun flat(o: Any?, path: String, out: MutableMap<String, String>) {
        when (o) {
            is JSONObject -> o.keys().forEach { flat(o.get(it), if (path.isEmpty()) it else "$path.$it", out) }
            is JSONArray -> for (i in 0 until o.length()) flat(o.get(i), "$path[$i]", out)
            is String -> out[path] = o
        }
    }

    private fun strings(lang: String) = mutableMapOf<String, String>().also { flat(load(lang), "", it) }
    private fun keysOnly(m: Map<String, String>) = m.keys.map { it.replace(Regex("\\[\\d+]"), "[]") }.toSortedSet()

    /** Over 70 on purpose (BUILD-SPEC 7): rule notes, explain pages, the store intro, Chaos and Battle. */
    private val long = listOf(Regex("^missions\\..*\\.check"), Regex("^ui\\.setup\\..*_explain$"), Regex("^ui\\.settings\\..*_explain$"),
        Regex("^ui\\.store\\.intro$"), Regex("(?i)chaos|battle"), Regex("^_"), Regex("\\.rule\\."))

    @Test fun equalKeysAndPlaceholders() {
        val en = strings("en"); val nl = strings("nl")
        // The names of the openings are English in the list itself.
        assertEquals("keys", keysOnly(en), keysOnly(nl).filterNot { it.startsWith("openings") }.toSortedSet())
        val ph = Regex("\\{(\\w+)}")
        for ((k, v) in en) {
            val n = nl[k] ?: continue
            assertEquals("placeholders of $k", ph.findAll(v).map { it.value }.toSortedSet(), ph.findAll(n).map { it.value }.toSortedSet())
        }
    }

    @Test fun lineLengths() {
        for (lang in listOf("en", "nl")) {
            // Cards outside v1 (Chaos and Battle, LATER.md) are not checked.
            val v1 = CardType.entries.map { it.id }.toSet()
            val over = strings(lang).filter { (k, v) -> v.length > 70 && long.none { it.containsMatchIn(k) } &&
                !(k.startsWith("cards.") && k.split('.')[1] !in v1) }
            assertTrue("$lang over 70: ${over.keys.take(30)}", over.isEmpty())
            val presets = strings(lang).filter { (k, _) -> k.matches(Regex("^ui\\.setup\\.preset_\\w+_desc$")) }
            assertTrue("$lang preset lines over 28: ${presets.filter { it.value.length > 28 }}", presets.values.all { it.length <= 28 })
        }
    }

    /** The normal game has no d20: nothing it says or shows mentions one, except the *_dice lines and the throw itself. */
    @Test fun noDiceTalkInTheNormalGame() {
        val re = Regex("(?i)d20|dobbel|\\bgooi|worp|\\bdice|\\bdie\\b(?= (is|to|and|will|must|see))|\\bthrow|\\broll (the|high|low|for)")
        for (lang in listOf("en", "nl")) {
            val bad = strings(lang).filter { (k, v) -> (k.startsWith("dm.") && !k.startsWith("dm.handout_crit") ||
                CardType.entries.any { !it.battle && k.startsWith("cards.${it.id}.") }) && "_dice" !in k && re.containsMatchIn(v) }
            assertTrue("$lang: $bad", bad.isEmpty())
        }
    }
}
