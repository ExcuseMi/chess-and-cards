package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.sound.Kept
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** What holds for all of the app's code: its fonts and its own beat; and the sounds that are decoded once. */
class HouseStyleTest {
    private val code = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()

    /** Only the two fonts of the game: the system's own serif and sans stood out on every screen (0.8). */
    @Test fun noFontOfTheSystem() {
        val bad = code.filter { it.name != "Ui21.kt" }.flatMap { f -> f.readLines().withIndex().filter { (_, l) -> Regex("Typeface\\.(SERIF|SANS_SERIF|MONOSPACE|DEFAULT)").containsMatchIn(l) && "PieceArt" !in l && "\u2654" !in l }.map { "${f.name}:${it.index + 1}" } }
        assertEquals("fonts of the system", listOf<String>(), bad.filter { !it.startsWith("SlainView.kt:3") })
    }

    @Test fun decodedSoundsAreKept() {
        val d = kotlin.io.path.createTempDirectory("kept").toFile(); val pcm = File(d, "pcm").apply { mkdirs() }; val was = Kept.dir
        try {
            Kept.dir = pcm; val a = File(d, "place.ogg").apply { writeBytes(ByteArray(7)) }; val b = File(d, "deal.ogg").apply { writeBytes(ByteArray(9)) }
            assertNull(Kept.read(a)); val x = shortArrayOf(0, 1, -1, 32767, -32768); Kept.write(a, x); Kept.write(b, x); assertArrayEquals(x, Kept.read(a))
            // Another file under the same name is another sound, and what is not used any more goes.
            a.writeBytes(ByteArray(8)); assertNull(Kept.read(a)); Kept.write(a, x); Kept.tidy(arrayOf(a)); assertEquals(1, pcm.listFiles()!!.size); assertNull(Kept.read(b)); assertNotNull(Kept.read(a))
        } finally { Kept.dir = was; d.deleteRecursively() }
    }
}
