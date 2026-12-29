package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The list of languages under Options. */
class LanguagesTest {
    private val tags = Regex("<locale android:name=\"([^\"]+)\"").findAll(File("src/main/res/xml/locales_config.xml").readText()).map { it.groupValues[1] }.toList()

    /** Every translation is in the list and everything in the list is translated. */
    @Test fun theListIsWhatThereIs() {
        val folders = File("src/main/res").list()!!.filter { File("src/main/res/$it/home_strings.xml").isFile }.map { it.removePrefix("values").removePrefix("-").replace("-r", "-").ifEmpty { "en" } }
        assertEquals(folders.toSet(), tags.toSet()); for (t in tags) assertTrue(t, File("../../texts/$t.json").isFile)
    }
    @Test fun byTheirOwnNames() = assertEquals(listOf("Deutsch", "English", "Español", "Nederlands"), Languages.sorted(listOf("nl", "es", "en", "de")).map { it.name })

    /** Nothing chosen: the first language of the device that we have. */
    @Test fun asTheDevice() {
        val all = Languages.sorted(listOf("nl", "en")); fun of(vararg d: String) = Languages.ofDevice(all, d.toList()).tag
        assertEquals("nl", of("nl-BE")); assertEquals("nl", of("fr-BE", "nl-BE", "en-GB")); assertEquals("en", of("de-DE")); assertEquals("en", of())
        assertEquals("nl", Languages.find(all, "nl-NL")!!.tag); assertEquals(null, Languages.find(all, "fr"))
    }

    /** Sound follows the device: the stream of the volume keys is the one we play on, and there is no volume of our own left. */
    @Test fun theDeviceSetsTheVolume() {
        val dir = File("src/main/java/io/github/excusemi/dungeonchess"); val engine = File(dir, "fx/sound/SoundEngine.kt").readText()
        assertTrue("USAGE_GAME" in engine && "volume =" !in engine && "muted" !in engine)
        assertTrue("EveryScreen.watch(this)" in File(dir, "DungeonApp.kt").readText()); assertEquals(android.media.AudioManager.STREAM_MUSIC, EveryScreen.STREAM)
    }
}
