package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.PhoneTable.Box
import io.github.excusemi.dungeonchess.fx.table.Boss
import io.github.excusemi.dungeonchess.fx.table.LyingStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places on a phone (dungeon/AIR.md): nothing lies over what has to be seen, and all of it is on the screen. */
class PhoneTableTest {
    private val phones = listOf(PhoneTable(1560), PhoneTable(1600), PhoneTable(1560, 60), PhoneTable(1600, 60), PhoneTable(1500), PhoneTable(1680, 70))

    /** What is there all the time. */
    private fun PhoneTable.always() = mapOf("back" to Box(14, keys, 96, 104), "keys" to Box(506, keys, 200, 104), "clock" to clock, "frame" to frame, "bar" to bar, "resign" to resign, "draw" to draw, "pile" to pile,
        "gems" to gems, "lights" to lights, "lying" to lying, "fire" to fire, "cards" to cards)
    private fun PhoneTable.edge() = mapOf("name" to name, "his" to takenHis, "yours" to takenYours)
    private fun apart(t: PhoneTable, m: Map<String, Box>) { val l = m.toList(); for (i in l.indices) for (j in 0 until i) assertTrue("${t.high}/${t.top}: ${l[i]} and ${l[j]}", !l[i].second.hits(l[j].second)) }

    @Test fun `nothing on the table overlaps`() { for (t in phones) { apart(t, t.always()); apart(t, t.edge()) } }

    @Test fun `everything is on the screen`() { for (t in phones) { val all = Box(0, t.top, 720, t.high - t.top)
        for ((k, b) in t.always().filterKeys { it != "back" && it != "keys" } + t.edge() + mapOf("talk" to t.talk, "high" to t.talkHigh, "low" to t.low, "answers" to t.answers, "slot" to t.slot, "strip" to t.strip)) assertTrue("${t.high}: $k $b", all.holds(b)) } }

    @Test fun `the name is on the frame and off the board`() { for (t in phones) { assertTrue(t.name.hits(t.frame)); for (b in t.edge().values + t.talk) assertTrue("$b", !b.hits(t.board)); assertTrue(t.frame.holds(t.board)) } }

    @Test fun `what is asked has its place between board and lower edge`() { for (t in phones) { for (b in listOf(t.low, t.strip, t.answers)) assertTrue(!b.hits(t.frame)); assertTrue(!t.answers.hits(t.strip)); assertTrue(t.low.holds(t.answers)) } }

    @Test fun `a face with ears and horns is free of keys, names and words`() {
        val all = PhoneTable.HEAD.keys.map { Boss.of(it) }
        assertEquals(PhoneTable.HEAD.keys, all.map { it.id }.toSet()); assertEquals(PhoneTable.HEAD.keys, PhoneTable.UP.keys); assertTrue(PhoneTable.HEAD.keys.containsAll(io.github.excusemi.dungeonchess.Boss.ALL.map { it.id }))
        for (t in phones.filter { it.top <= 60 && it.high >= 1560 }) for (b in all) {
            val h = PhoneTable.HEAD.getValue(b.id); val up = t.seat(b).up.toInt(); assertTrue("${b.id} ends above the bend of the picture", h.bottom < b.fix); val on = h.copy(y = h.y - up)
            for ((k, x) in t.always().filterKeys { it == "back" || it == "keys" || it == "clock" || it == "frame" } + t.edge()) assertTrue("${t.high}: ${b.id} $on and $k $x", !on.hits(x))
            if (t.talkOf(b.id) === t.talk) assertTrue("${t.high}: ${b.id} $on and words ${t.talk}", !on.hits(t.talk))
        }
    }

    @Test fun `the cards can be read and the board is large`() { for (t in phones.filter { it.high >= 1560 }) { assertTrue(t.card >= 200); assertTrue(t.card * 3 <= 700); assertEquals(500, t.frame.w); assertTrue(t.cards.h >= t.card * 3 / 2 + 24)
        assertTrue("the opponent keeps his height", t.frame.y >= 637) } }

    /** Every number of cards that can lie there, with names of one and of two lines: all in the column, and each keeps its name and its number in sight. */
    @Test fun `cards on the table show their name and number`() {
        for (t in phones) for (n in 1..5) for (m in 0 until (1 shl n)) {
            val two = List(n) { if (m shr it and 1 == 1) 2 else 1 }; val l = LyingStack.of(t.lying.w.toFloat(), t.lying.h.toFloat(), 144f, two); val r = LyingStack.badge(n); val what = "${t.high} $two $l"
            assertEquals(what, n, l.size)
            for ((i, c) in l.withIndex()) {
                assertTrue(what, c.x - c.w / 2 >= 0 && c.y - c.h / 2 >= 0 && c.x + c.w / 2 - LyingStack.inset(c.w, n) + r <= t.lying.w && c.bottom <= t.lying.h)
                assertTrue("$what large enough", c.w >= (if (n < 3) 136 else if (n < 4) 125 else if (n < 5) 110 else 86) - (if (t.high < 1560) 16 else 0))
                // The name ends 4.5 % above the lower edge; two lines begin at 76 % of the height, one at 84 %.
                if (i > 0) { val name = c.y - c.h / 2 + c.h * (if (two[i] > 1) 0.76f else 0.84f); assertTrue("$what name", name >= l[i - 1].bottom); assertTrue("$what number", c.bottom - 2 * r - 1 >= l[i - 1].bottom) }
                assertTrue("the name ends before the number", c.w * (LyingStack.MID + LyingStack.ROOM / 2) <= c.w - LyingStack.inset(c.w, n) - r)
            }
        }
        assertEquals(emptyList<LyingStack.Lies>(), LyingStack.of(160f, 300f, 144f, emptyList()))
    }

    /** The gems stay in sight when a sign or a word takes their place (owner, 12-29). */
    @Test fun `the gems have a second place`() { for (t in phones) { val g = t.gemsAside; for (o in listOf(t.frame, t.strip, t.resign, t.draw, t.bar, t.lying, t.fire, t.cards)) assertTrue("${t.high} $o", !g.hits(o)); assertTrue(g.x >= 0 && g.right <= 720 && g.h >= 50) } }

    /** Screen pictures are only refused on the Evo, where Vision reads along. */
    @Test fun `a phone allows screenshots`() { assertTrue(!Hidden.hides(false, "some.keeper/.Service")); assertTrue(Hidden.hides(true, "some.vision/.Service")); assertTrue(!Hidden.hides(true, "none")) }

    @Test fun `the end has room for its rows and the board of the lesson`() { for (t in phones) { assertTrue(t.endRow(0).bottom <= t.high - 16); for (n in 1..3) assertTrue(!t.endRow(n).hits(t.endRow(n - 1)))
        for (four in listOf(false, true)) assertTrue("${t.high}/${t.top} $four ${t.endBoard(four)}", t.endBoard(four) >= 300) } }
}
