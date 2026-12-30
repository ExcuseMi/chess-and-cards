package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** One colour, one meaning (dungeon/COLORS.md). The lights of every simulated game are looked at in [Sim.step]. */
class MeaningTest {
    @Test fun everyStatusHasAMeaningAndItsOwnLight() {
        assertEquals(Status.entries.size, Status.entries.map { it.color }.toSet().size)
        for (s in Status.entries) { assertEquals(s, Status.of(s.color)); if (!s.battle) assertNotNull(s.name, Meaning.of(s.color)) }
        fun all(m: Meaning) = Status.entries.filter { !it.battle && it.onLeds && Meaning.of(it.color) == m }.map { it.same }.toSet()
        assertEquals(setOf(Status.CHECK, Status.THREAT_RED, Status.THREAT_LOWER, Status.DANGER_ROW, Status.GUARD, Status.ILLEGAL, Status.SETUP_WRONG, Status.OWN_KING, Status.LOOSE_YOURS, Status.SHADE_1), all(Meaning.DANGER))
        assertEquals(setOf(Status.HINT_PIECE, Status.HINT_MOVE, Status.START, Status.REVIEW_BETTER, Status.LOOSE_HIS, Status.SHADE_1), all(Meaning.GOOD))
        assertEquals(setOf(Status.BOT_MOVE, Status.BOT_TO, Status.SETUP_MISSING), all(Meaning.HIS_MOVE))
        assertEquals(setOf(Status.LIFTED, Status.TAKE, Status.LEGAL, Status.DRAW_KING), all(Meaning.YOURS)); assertEquals(setOf(Status.MARCH), all(Meaning.GEM)); assertEquals(setOf(Status.LOOSE_TRADE, Status.SHADE_1), all(Meaning.WARN)); assertEquals(setOf(Status.SHADE_1), all(Meaning.LIME))
        for (m in listOf(Meaning.A, Meaning.B, Meaning.C)) assertEquals(setOf(Status.ATTACKER, Status.DANGER_AREA, Status.SLEEPER, Status.DOOR), all(m) - Status.SHADE_1)
    }

    /** Dimmed lights keep their meaning; what is not in the table has none. */
    @Test fun aLightSaysWhatItIs() {
        for (m in Meaning.entries) { for (k in listOf(1f, 0.6f, LedTiming.LOW, LedTiming.WAY_SOFT)) assertEquals("$m $k", m, Meaning.of(m.dim(k))); for (n in 0..9) assertEquals(m, Meaning.of(m.nuance(n))); assertEquals(m.screen, Meaning.screen(m.led)) }
        for (c in listOf(0xFF9A00, 0xFFA000, 0xFFAA10, 0xFFC27A, 0x3060FF, 0)) assertNull("%06X".format(c), Meaning.of(c))
        assertEquals(0x505050, Status.LEGAL.color); assertEquals(0x003C00, SetupGuide.RIGHT)
        for (n in 0..6) for (t in 0L..6000 step 50) for (c in LightTest.frame(n, t).colors) assertTrue("test light $n %06X".format(c), c == 0 || Meaning.of(c) != null)
        assertEquals(Meaning.entries.toList() - Meaning.WARN - Meaning.LIME, (0..7).map { Meaning.of(Meaning.picture[8 + it]) })
    }

    /** Pictures of things, not signs: fire, gems, metal, the dice, and Battle. */
    private val material = listOf("val WAX = ", "EMBER(0x", "0xFF9A5CFF")
    /** A strong red, green or blue written in a view: it has to come from [Meaning]. */
    @Test fun noColourOfItsOwn() {
        val hex = Regex("0x([0-9A-Fa-f]{2})?([0-9A-Fa-f]{6})\\b"); val bad = ArrayList<String>()
        for (f in File("src/main/java").walkTopDown().filter { it.extension == "kt" && it.name != "Meaning.kt" && it.name != "Torches.kt" }) for ((i, l) in f.readLines().withIndex()) if (material.none { it in l } && !(f.name == "Status.kt" && Status.entries.any { it.battle && l.trim().startsWith(it.name + "(") })) for (h in hex.findAll(l.substringBefore("//"))) {
            val c = h.groupValues[2].toInt(16); val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; val top = maxOf(r, g, b); val low = minOf(r, g, b)
            if (top < 0x90 || (top - low) * 100 < top * 55) continue
            val hue = (if (top == r) (g - b) * 60 / (top - low) else if (top == g) 120 + (b - r) * 60 / (top - low) else 240 + (r - g) * 60 / (top - low)).let { if (it < 0) it + 360 else it }
            if (hue >= 345 || hue <= 13 || hue in 90..165 || hue in 205..285) bad += "${f.name}:${i + 1} ${h.value}"
        }
        assertEquals("raw red, green or blue", "", bad.joinToString("\n"))
    }
}
