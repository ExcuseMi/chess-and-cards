package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.LedFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One connection for the whole app: what the launcher's service sees while screens come and go. */
class BoardLinkTest {
    /** The main thread, by hand. */
    private class Clock : BoardLink.Timer {
        override var now = 100_000L; private val l = ArrayList<Pair<Long, Runnable>>()
        override fun after(ms: Long, what: Runnable) { l += now + ms to what }
        override fun cancel(what: Runnable) { l.removeAll { it.second === what } }
        fun run(ms: Long) { val end = now + ms; while (true) { val x = l.filter { it.first <= end }.minByOrNull { it.first } ?: break; l.remove(x); now = maxOf(now, x.first); x.second.run() }; now = end }
        val waiting get() = l.size
    }
    private inner class Launcher : BoardLink.Wire {
        val saw = ArrayList<String>(); var there = true; var comes = true; var fails = 0; var bound = false; var registered = false
        val pictures = ArrayList<LedFrame>()
        fun n(w: String) = saw.count { it == w }
        override fun bind(): Boolean { assertFalse("bound twice", bound); saw += "bind"; if (!there) return false; bound = true; if (comes) c.after(20, Runnable { if (bound) link.connected() }); return true }
        override fun unbind() { assertTrue(bound); saw += "unbind"; bound = false; registered = false }
        override fun register(): String { assertTrue(bound); assertFalse("registered twice", registered); saw += "register"; registered = true; return "8/8/8/8/8/8/8/8" }
        override fun unregister() { saw += "unregister"; registered = false }
        override fun lights(f: LedFrame, kind: String, who: String) { if (fails > 0) { fails--; throw IllegalStateException() }; assertTrue(registered); saw += "lights"; pictures += f }
        override fun give() { assertTrue(registered); saw += "null" }
        /** Its process dies and Android starts it again. */
        fun dies(back: Boolean) { registered = false; link.dropped(); if (back) c.after(400, Runnable { link.connected() }) }
    }
    private inner class Screen(who: String, private val sq: Int) : BoardLink.Seat(who) {
        val heard = ArrayList<Boolean>(); var pieces = 0; val mine = LedFrame(IntArray(64).also { it[sq] = 9 })
        override fun up(up: Boolean) { heard += up }
        override fun pieces(placement: String, now: Long) { pieces++ }
        fun tick(ms: Long) { repeat((ms / 50).toInt()) { link.show(this, mine, false); c.run(50) } }
    }
    private val c = Clock(); private val l = Launcher(); private val log = ArrayList<String>(); private val link: BoardLink = BoardLink(l, c) { log += it }

    @Test fun fiftyChangesOfScreenAreNothingToTheLauncher() {
        val home = Screen("home", 1); link.enter(home); home.tick(1000); var at = home; var n = 0
        repeat(12) { for (next in listOf(Screen("game", 2), Screen("book", 3), Screen("settings", 4), Screen("test ride", 5), Screen("home", 6))) { n++
            // The next one starts, the last one goes on for a moment and only then stops; sometimes it takes long.
            link.enter(next); val from = l.pictures.size; link.show(at, at.mine, false); link.show(next, next.mine, false); c.run(if (n % 7 == 0) 4000 else 300); link.leave(at)
            assertTrue("${at.who} still draws", at.mine !in l.pictures.drop(from)); next.tick(600); assertEquals(next.mine, l.pictures.last()); assertEquals(listOf(true), next.heard); assertTrue(next.pieces > 2); at = next } }
        assertEquals(60, n); assertEquals(1, l.n("bind")); assertEquals(1, l.n("register")); for (w in listOf("null", "unregister", "unbind")) assertEquals(w, 0, l.n(w))
        // Dark between two screens, with an ordinary picture.
        val b = Screen("book", 9); link.enter(b); assertTrue(l.pictures.last().lit.isEmpty())
        assertTrue(log.any { "book in front" in it }); assertEquals(1, log.count { "registered" in it })
    }

    @Test fun theBackgroundGivesItBackOnce() {
        val game = Screen("game", 2); link.enter(game); game.tick(1000)
        link.leave(game); link.leave(game); assertTrue(l.pictures.last().lit.isEmpty() || c.waiting > 0); c.run(1000); assertEquals(0, l.n("null")); assertTrue(l.pictures.last().lit.isEmpty())
        c.run(60_000); assertEquals(listOf("lights", "null", "unregister", "unbind"), l.saw.takeLast(4)); assertEquals(1, l.n("null")); assertEquals("nothing is left waiting", 0, c.waiting)
        val sent = l.pictures.size; link.show(game, game.mine, false); c.run(5000); assertEquals(sent, l.pictures.size)
        link.enter(game); game.tick(1000); assertEquals(2, l.n("bind")); assertEquals(2, l.n("register")); assertEquals(1, l.n("null")); assertEquals(game.mine, l.pictures.last())
        // Away for less than a moment (the language changes, the screen is made anew): nothing.
        link.leave(game); c.run(BoardLink.RELEASE_MS - 100); val g2 = Screen("game2", 7); link.enter(g2); g2.tick(5000); assertEquals(2, l.n("bind")); assertEquals(1, l.n("null")); assertEquals(listOf(true), g2.heard)
    }

    /** A page without a place at the board, for as long as somebody reads: the board stays dark and ours. Only the background gives it back. */
    @Test fun aPageWithoutABoardKeepsItDark() {
        val home = Screen("home", 1); link.ours(true); link.enter(home); home.tick(1000); val lit = l.pictures.count { it.lit.isNotEmpty() }
        link.leave(home); c.run(600_000); assertEquals(0, l.n("null")); assertEquals(0, l.n("unbind")); assertTrue(l.pictures.last().lit.isEmpty()); assertEquals(lit, l.pictures.count { it.lit.isNotEmpty() })
        link.ours(false); c.run(BoardLink.RELEASE_MS - 100); assertEquals(0, l.n("null")); c.run(200); assertEquals(listOf("lights", "null", "unregister", "unbind"), l.saw.takeLast(4)); assertEquals(0, c.waiting)
        // From one screen to the next Android may count none for a moment.
        link.ours(true); link.enter(home); home.tick(1000); link.ours(false); link.leave(home); c.run(500); link.ours(true); c.run(10_000); assertEquals(1, l.n("null"))
    }

    @Test fun aDeadServiceIsConnectedAgainInOnePlace() {
        val a = Screen("home", 1); val b = Screen("game", 2); link.enter(a); a.tick(500); link.enter(b); b.tick(500)
        l.dies(back = true); assertEquals(false, b.heard.last()); b.tick(1000); assertEquals(true, b.heard.last()); assertEquals(b.mine, l.pictures.last()); assertEquals(1, l.n("bind")); assertEquals(2, l.n("register"))
        // It does not come back by itself.
        l.dies(back = false); b.tick(8000); assertEquals(2, l.n("bind")); assertEquals(3, l.n("register")); assertEquals(b.mine, l.pictures.last())
        // It refuses one picture: bound anew, and the screen hears nothing of it.
        val heard = b.heard.size; l.fails = 1; b.tick(4000); assertEquals(3, l.n("bind")); assertEquals(4, l.n("register")); assertEquals(heard, b.heard.size); assertEquals(b.mine, l.pictures.last())
        assertEquals(0, l.n("null"))
        // Dead while the app is in the background: it stays quiet.
        link.leave(a); link.leave(b); l.dies(back = false); c.run(60_000); assertEquals(3, l.n("bind")); assertFalse(l.bound); assertEquals(0, c.waiting)
    }

    @Test fun noBoard() {
        l.there = false; val a = Screen("home", 1); link.enter(a); c.run(100); assertEquals(listOf(false), a.heard); c.run(10_000); assertEquals(4, l.n("bind")); assertEquals(0, l.n("unbind"))
        l.there = true; c.run(3100); assertEquals(listOf(false, true), a.heard)
    }

    /** The service was asked for and never comes: a tap on "no board found" asks again. */
    @Test fun aTapAsksAgain() {
        l.comes = false; val a = Screen("home", 1); link.enter(a); c.run(5000); assertEquals(1, l.n("bind")); l.comes = true
        link.leave(a); val b = Screen("home2", 1); link.enter(b); c.run(100); assertEquals(2, l.n("bind")); assertEquals(listOf(true), b.heard)
    }

    /** A screen that closes long after the next one came, and one that closes twice. */
    @Test fun aLateCloseTakesNothing() {
        val a = Screen("home", 1); val b = Screen("game", 2); link.enter(a); a.tick(500); link.enter(b); b.tick(20_000); val n = l.pictures.count { it.lit.isEmpty() }
        link.leave(a); link.leave(a); b.tick(5000); assertEquals(n, l.pictures.count { it.lit.isEmpty() }); assertEquals(b.mine, l.pictures.last()); assertEquals(0, l.n("null")); assertEquals(1, l.n("bind"))
    }
}
