package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test

class LogBoxTest {
    /** The letterbox takes exactly these names (nginx: [A-HJKMNP-Z2-9]{8}). */
    @Test fun codesCanBeReadOut() {
        val r = java.util.Random(1); val all = List(2000) { LogBox.code(r) }
        assertTrue(all.all { Regex("[A-HJKMNP-Z2-9]{8}").matches(it) }); assertEquals(2000, all.toSet().size); assertEquals("K7M4-QXPA", LogBox.spoken("K7M4QXPA"))
    }
    @Test fun aLongLogIsCutBetweenLetters() {
        assertEquals("abc", String(LogBox.bytes("abc"))); assertEquals("a\u00e9", String(LogBox.bytes("a\u00e9\u00e9", 4))); assertEquals(190_000, LogBox.bytes("x".repeat(500_000)).size)
    }
}
