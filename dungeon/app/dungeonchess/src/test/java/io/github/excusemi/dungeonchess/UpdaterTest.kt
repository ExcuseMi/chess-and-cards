package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class UpdaterTest {
    private val own = listOf("http://10.1.2.3:8099", "https://home.example")

    /** Code review 24: the key only goes to our own server over https; downloads stay on the update.json host. */
    @Test fun keyOnlyToOwnHost() {
        assertTrue(Updater.sendsKey(URL("https://home.example/dungeon/update.json"), own))
        assertFalse(Updater.sendsKey(URL("http://home.example/dungeon/update.json"), own))
        assertFalse(Updater.sendsKey(URL("https://evil.example/dungeon.apk"), own))
        assertFalse(Updater.sendsKey(URL("http://10.1.2.3:8099/dungeon/update.json"), own))
        for (u in listOf(GITHUB, RELEASES + "v27/a.apk")) { assertFalse(Updater.sendsKey(URL(u), own)); assertFalse(Updater.sendsKey(URL(u), emptyList())) }
        val base = "https://home.example/dungeon/update.json"
        assertEquals("https://home.example/dungeon/dungeonchess.apk", Updater.downloadUrl(base, "dungeonchess.apk").toString())
        assertNull(Updater.downloadUrl(base, "https://evil.example/a.apk"))
        assertNull(Updater.downloadUrl("http://10.1.2.3:8099/dungeon/update.json", "https://home.example/dungeon/a.apk"))
    }

    /** The new address on both servers, then the old one; the key goes to the tunnel only. */
    @Test fun newAddressFirst() {
        val all = versionUrls(own)
        assertEquals(listOf("http://10.1.2.3:8099/chess/update.json", "https://home.example/chess/update.json", "http://10.1.2.3:8099/dungeon/update.json", "https://home.example/dungeon/update.json"), all)
        assertEquals(listOf(false, true, false, true), all.map { Updater.sendsKey(URL(it), own) })
        for (u in all) { assertEquals(u.replace("update.json", "dungeonchess.apk"), Updater.downloadUrl(u, "dungeonchess.apk").toString()); assertNull(Updater.downloadUrl(u, "https://evil.example/a.apk")) }
    }

    /** Without own servers: GitHub, and only files from our own releases. */
    @Test fun github() {
        assertEquals(listOf(GITHUB), versionUrls(emptyList()))
        assertEquals(RELEASES + "v0.15.0/chess-and-cards-0.15.0.apk", Updater.downloadUrl(GITHUB, RELEASES + "v0.15.0/chess-and-cards-0.15.0.apk").toString())
        for (bad in listOf("a.apk", "https://evil.example/a.apk", "https://github.com/evil/chess-and-cards/releases/download/v1/a.apk", RELEASES + "../../../../evil/x/releases/download/a.apk", RELEASES.replace("https", "http") + "a.apk")) assertNull(bad, Updater.downloadUrl(GITHUB, bad))
    }

    /** By hand: the quicker address first, the usual one as the way back; by itself and at home only the usual one, and no key to GitHub. */
    @Test fun byHandTheQuickAddress() {
        assertEquals(listOf(GITHUB_NOW, GITHUB), Updater.asks(GITHUB, true)); assertEquals(listOf(GITHUB), Updater.asks(GITHUB, false))
        for (u in versionUrls(own)) assertEquals(listOf(u), Updater.asks(u, true))
        assertFalse(Updater.sendsKey(URL(GITHUB_NOW), own))
    }

    /** A version to try finds the next one where it came from; the real one on GitHub wins; a real version never goes to one to try. */
    @Test fun aVersionToTry() {
        val home = "http://10.1.2.3:8099/test/"; assertEquals(listOf(GITHUB, home + "update.json"), withTrial(listOf(GITHUB), home)); assertEquals(listOf(GITHUB), withTrial(listOf(GITHUB), ""))
        assertEquals("a build of every day looks nowhere else", "", BuildConfig.TRIAL)
        assertEquals(8, UpdateInfo.trialOf("0.15.21-test8")); assertEquals(0, UpdateInfo.trialOf("0.15.21"))
        fun info(code: Int, trial: Int) = UpdateInfo.parse("""{"versionCode":$code,"versionName":"x","url":"a.apk"${if (trial > 0) ",\"trial\":$trial" else ""}}""")!!
        assertTrue(info(47, 9).newerThan(47, 8)); assertFalse(info(47, 8).newerThan(47, 8)); assertFalse(info(47, 0).newerThan(47, 8)); assertTrue(info(48, 0).newerThan(47, 8)); assertFalse(info(47, 9).newerThan(48, 8))
        assertFalse("a real one stays real", info(47, 9).newerThan(47)); assertFalse(info(49, 9).newerThan(48)); assertTrue(info(48, 0).newerThan(47))
        val old = GITHUB to info(47, 0); val real = GITHUB to info(48, 0); val next = home to info(47, 9)
        assertEquals(next, UpdateInfo.best(listOf(old, next), 47, 8)); assertEquals(real, UpdateInfo.best(listOf(real, next), 47, 8)); assertEquals(next, UpdateInfo.best(listOf(next), 47, 8)); assertEquals(old, UpdateInfo.best(listOf(old, next), 47, 9)); assertNull(UpdateInfo.best(emptyList(), 47, 8))
        assertEquals(home + "a.apk", Updater.downloadUrl(home + "update.json", "a.apk").toString()); assertFalse(Updater.sendsKey(URL(home + "update.json"), own))
    }

    @Test fun fingerprint() {
        val f = java.io.File.createTempFile("sha", ".txt"); f.writeText("abc")
        try { assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Updater.sha256(f)) } finally { f.delete() }
    }
}
