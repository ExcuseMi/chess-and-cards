package io.github.excusemi.dungeonchess

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every string that lands in a fixed panel, wrapped at the size the app uses, in both languages (px at 720 wide).
 * The desktop font code is reached by reflection: Android's test classpath has no java.awt.
 */
class FitTest {
    private val frc = Class.forName("java.awt.font.FontRenderContext").getConstructor(Class.forName("java.awt.geom.AffineTransform"), Boolean::class.java, Boolean::class.java).newInstance(null, true, true)
    private val fontClass = Class.forName("java.awt.Font")
    private fun font(name: String): Any { System.setProperty("java.awt.headless", "true"); return fontClass.getMethod("createFont", Int::class.java, File::class.java).invoke(null, 0, File("src/main/res/font/$name.ttf")) }
    private val regular = font("atkinson_regular"); private val bold = font("atkinson_bold")
    private fun width(f: Any, size: Float, s: String): Double {
        val sized = fontClass.getMethod("deriveFont", Float::class.java).invoke(f, size)
        val r = fontClass.getMethod("getStringBounds", String::class.java, frc.javaClass).invoke(sized, s, frc)
        return Class.forName("java.awt.geom.RectangularShape").getMethod("getWidth").invoke(r) as Double
    }
    private fun lines(f: Any, size: Float, s: String, w: Int): Int = s.split("\n").sumOf { para ->
        var n = 1; var at = ""
        for (word in para.split(" ")) { val t = if (at.isEmpty()) word else "$at $word"; if (width(f, size, t) > w && at.isNotEmpty()) { n++; at = word } else at = t }
        n
    }

    private fun res(lang: String): Map<String, String> = File("src/main/res/" + if (lang == "en") "values" else "values-nl").listFiles()!!.filter { it.name.endsWith("strings.xml") }.flatMap { f ->
        Regex("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2].replace("\\n", "\n").replace("\\'", "'").replace("&amp;", "&") }.toList()
    }.toMap()

    /** The longest things that can stand in a placeholder. */
    private fun filled(s: String, lang: String) = s.replace(Regex("%[0-9]\\\$d|%d"), "25").replace(Regex("%[0-9]\\\$s|%s")) { if (lang == "nl") "koningin" else "bishop" }.replace(Regex("\\{[a-z_]+\\}"), if (lang == "nl") "koningin" else "queen")

    private fun texts(lang: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun walk(o: Any?, p: String) { when (o) {
            is org.json.JSONObject -> o.keys().forEach { walk(o.get(it), if (p.isEmpty()) it else "$p.$it") }
            // A rhyme is a list of lines said together.
            is org.json.JSONArray -> if (o.length() > 0 && (0 until o.length()).all { o.get(it) is String } && Regex(".*\\[\\d+\\]").matches(p)) out[p] = (0 until o.length()).joinToString(" ") { o.getString(it) }
                else for (i in 0 until o.length()) walk(o.get(i), "$p[$i]")
            is String -> out[p] = o
        } }
        walk(org.json.JSONObject(File("../../texts/$lang.json").readText()), "")
        return out
    }

    /** The plate of a side on New Game, 296 wide: every opponent and long names of players, whole, on two lines at most. */
    @Test fun namesFitTheSidePlates() {
        val names = listOf("en", "nl").flatMap { l -> res(l).filter { it.key.startsWith("boss_") && !it.key.startsWith("boss_says") && it.key != "boss_unknown" }.values.map { it.removePrefix("the ").removePrefix("de ").removePrefix("het ") } }
        assertTrue("$names", names.size >= 14)
        for (n in names + listOf("Maximiliaan", "Anne-Sophie", "Christophe", "Wilhelmina", "Jan Willem", "MMMMMMMMMMMM", "Grandma Rosa", "Bartholomeus")) {
            val (size, rows) = SeatChip.rows(n, 160f) { s, t -> width(bold, s.toFloat(), t).toFloat() }
            assertTrue("$n: $size $rows", rows.size <= 2 && rows.all { width(bold, size.toFloat(), it) <= 160 } && rows.joinToString("").replace("-", "").replace(" ", "") == n.replace("-", "").replace(" ", "") && (size >= 22 || n.startsWith("MMM")))
        }
    }

    /** The level under it, on one line. */
    @Test fun levelsFitTheSidePlates() {
        for (l in listOf("en", "nl")) for (k in listOf("rating_seat", "rating_about_short")) for (n in listOf(600, 2200, 2888)) { val t = res(l)[k]!!.replace("%1\$d", "$n"); val size = SeatChip.small(t, 160f) { s, x -> width(bold, s.toFloat(), x).toFloat() }
            assertTrue("$t: $size", '$' !in t && size >= (if (k == "rating_seat") 26 else 22) && width(bold, size.toFloat(), t) <= 160) }
    }

    /** Review: what a card did or could have done, on one line. */
    @Test fun cardLinesFitTheReview() {
        for (l in listOf("en", "nl")) { val t = res(l).filterKeys { it.startsWith("use_") }; assertTrue("$l ${t.size}", t.size == 5); for ((k, v) in t) assertTrue("$l $k: ${width(bold, 23f, v)}", width(bold, 23f, v) <= 604) }
    }

    @Test fun messagesFitTheMiddleOfTheTray() {
        for (lang in listOf("en", "nl")) for ((k, v) in res(lang)) if (k.startsWith("msg_") && !k.startsWith("msg_res_") && !k.startsWith("msg_roll_") && !k.startsWith("msg_throw_")) {
            val s = filled(v, lang)
            val n = lines(bold, 30f, s, 430)
            assertTrue("$lang $k: $n lines", n * 36 <= 280)
        }
    }

    /** Single player: 380 px wide, down to the bar (five lines of 28). Two players: 520 px, three lines. */
    @Test fun linesFitThePlaques() {
        val bad = mutableListOf<String>()
        for (lang in listOf("en", "nl")) {
            val said = res(lang).filter { it.key.startsWith("msg_res_") || it.key.startsWith("msg_no_use") || it.key.startsWith("msg_loot") || it.key.startsWith("msg_guard") || it.key.startsWith("offer_") || it.key == "setup_dm" } +
                texts(lang).filter { (k, _) -> k.startsWith("react.") || k.startsWith("dm.") || k.startsWith("ui.first.") }
            // The Shield's grade before each of the warnings, with the longest pieces.
            val warned = res(lang).filter { it.key.startsWith("msg_guard_") && "grade" !in it.key && "worse" !in it.key }.flatMap { (k, v) -> (1..3).map { g -> "$k+$g" to res(lang).getValue("msg_guard_grade_$g").replace("%1\$s", v.replace("%4\$s", if (lang == "nl" && "after" !in k) "koningin" else "e4").replace("%5\$s", "d5")) } }
            for ((k, v) in said + warned) {
                val s = filled(v, lang); val size = if (s.length > 90) 28f else 32f
                val one = lines(regular, size, s, 380) * (size * 1.21f + 8); val two = lines(regular, size, s, 520) * (size * 1.21f + 8)
                if (one > 210) bad += "$lang $k one ${one.toInt()}: $s"
                if (two > 141) bad += "$lang $k two ${two.toInt()}: $s"
            }
        }
        assertTrue("${bad.size}\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** The plates of the opening book, with one and with two players: a name on one line, the reason on two at most, nothing smaller and nothing cut off. */
    @Test fun openingsFitTheirPlates() {
        val R = io.github.excusemi.dungeonchess.fx.table.BookRow; val bad = mutableListOf<String>()
        // Two lines and a name in the plate, one line and a name in the small one (its padding is 16).
        assertTrue(1.21f * (R.NAME + 2 * R.WHY) <= R.HIGH - 16); assertTrue(1.21f * (R.NAME + R.WHY) <= R.ONE - 16)
        val list = Openings.parse(File("src/main/assets/openings.txt").readText())
        val could = Book.parse(File("src/main/assets/book.txt").readText()).positions.mapNotNull { (k, _) -> list.of(io.github.excusemi.evo.chesscore.ChessPosition.fromFen("$k KQkq - 0 1"))?.family }.toSet()
        for (lang in listOf("en", "nl")) { val r = res(lang)
            for ((k, v) in r) for (w in listOf(R.WIDE, R.NARROW)) { val room = R.room(w) - 4
                if (k.startsWith("book_name_") && width(bold, R.NAME.toFloat(), v) > room) bad += "$lang $w $k ${width(bold, R.NAME.toFloat(), v).toInt()} of $room: $v"
                if (k.startsWith("book_why_") && lines(regular, R.WHY.toFloat(), v, room) > 2) bad += "$lang $w $k: $v"
                if (k == "book_next" && lines(regular, R.WHY.toFloat(), v, room) > 1) bad += "$lang $w $k: $v" }
            // The name of whatever can stand on the board while the book is open: it may be a little smaller.
            val own = org.json.JSONObject(File("../../texts/nl.json").readText()).getJSONObject("openings")
            for (f in could) { val t = if (lang == "nl") own.optString(f, f) else f; if (width(bold, 22f, t) > R.room(R.NARROW)) bad += "$lang name: $t" } }
        assertTrue("${bad.size}\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** What the fox does now: two lines on the parchment of two players, and at most four beside its card. */
    @Test fun theFoxOnTheLookoutFits() {
        for (lang in listOf("en", "nl")) for (k in listOf("task_fox", "task_fox_one", "task_ambush")) { val t = String.format(res(lang).getValue("msg_$k"), 19)
            assertTrue("$lang $t", lines(bold, 32f, t, 520) <= 2); assertTrue("$lang $t", lines(bold, 40f, t, 328) <= 4) }
    }

    @Test fun missionsFitTheirPlaque() {
        for (lang in listOf("en", "nl")) {
            val r = res(lang)
            for ((k, v) in texts(lang).filter { it.key.startsWith("missions") && it.key.endsWith(".text") }) {
                val s = String.format(r.getValue("mission_line"), if (lang == "nl") "Zwart" else "Black", v)
                assertTrue("$lang $k", lines(regular, 28f, s, 600) <= 4)
            }
        }
    }

    /** A card's page: at most three short steps and one small line, the same in both languages, no picture language, and all of it on the page in a size to read. */
    @Test fun cardStepsFit() {
        val sizes = java.util.TreeMap<Int, String>()
        for (lang in listOf("nl", "en")) { val r = res(lang)
            // Also what an upgraded one says, with its largest number.
            for ((k, key) in CardType.entries.filter { (Rules().cardWeights[it] ?: 0) > 0 }.flatMap { k -> listOf("card_help_", "card_help_up_").filter { it + k.id in r }.map { k to it + k.id } }) {
                val help = (r.getValue(key) + if (k in Rules().upgradeCosts && (key.startsWith("card_help_up_") || "card_help_up_" + k.id !in r)) "\nnote|" + r.getValue("card_less").replace("%1\$s", r.getValue("gems_n").replace("%1\$d", "2")).replace("%2\$d", "3") else "").replace("%1\$d", "8").replace("{boss}", if (lang == "nl") "de Rattenkoning" else "the Rat King"); val own = CardSteps.of(help); val other = CardSteps.of(res(if (lang == "nl") "en" else "nl").getValue(key))
                assertTrue("$lang $k", own.count { !it.small } in 1..3 && own.count { it.small } <= 1 && own.all { it.icon != null }); assertTrue("$lang $k icons", own.filter { !it.small }.map { it.icon } == other.filter { !it.small }.map { it.icon })
                assertTrue("$lang $k: $help", !Regex("\\b(bijt|bijten|beet|bite|bites|prooi|prey|Dit is je zet|Your move:)\\b").containsMatchIn(help + r["card_face_" + k.id] + r["msg_use_" + k.id] + r["msg_no_use_" + k.id]))
                own.forEach { if (it.icon !in CardSteps.PIECES && it.icon != "note") CardSteps.icon(it.icon!!) }
                val steps = CardSteps.of(CardSteps.full(help, k) { id -> r.getValue(if (id == R.string.card_is_move) "card_is_move" else "card_then_move") })
                for ((room, least) in listOf(io.github.excusemi.dungeonchess.fx.ui21.Zoom.STEPS to 28, io.github.excusemi.dungeonchess.fx.ui21.Zoom.STEPS_HALF to 24)) {
                    val size = CardSteps.SIZES.firstOrNull { z -> steps.sumOf { st -> val f = if (st.small) CardSteps.small(z) else z; lines(bold, f.toFloat(), st.text, room.first - (z * CardSteps.ICON).toInt() - CardSteps.GAP) * f * 1.22 } + CardSteps.BETWEEN * (steps.size - 1) <= room.second }
                    assertTrue("$lang $k does not fit $room", size != null && size >= least); sizes[size!! * 1000 + room.first] = (sizes[size * 1000 + room.first] ?: "") + " $lang-${k.id}"
                }
            } }
        File("build/card-sizes.txt").writeText(sizes.entries.joinToString("\n"))
    }
}
