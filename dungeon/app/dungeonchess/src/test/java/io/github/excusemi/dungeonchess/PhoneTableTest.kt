package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.PhoneTable.Box
import io.github.excusemi.dungeonchess.fx.table.Boss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places on a phone (dungeon/AIR.md): nothing lies over what has to be seen, and all of it is on the screen. */
class PhoneTableTest {
    private val phones = listOf(PhoneTable(1560), PhoneTable(1600), PhoneTable(1560, 60), PhoneTable(1600, 60), PhoneTable(1500), PhoneTable(1680, 70))

    /** What is there all the time. */
    private fun PhoneTable.always() = mapOf("back" to Box(14, keys, 96, 104), "keys" to Box(506, keys, 200, 104), "clock" to clock, "frame" to frame, "bar" to bar, "resign" to resign, "draw" to draw, "pile" to pile,
        "gems" to gems, "lying" to lying, "fire" to fire, "cards" to cards)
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

    @Test fun `the cards can be read and the board is large`() { for (t in phones.filter { it.high >= 1560 }) { assertTrue(t.card >= 146); assertEquals(606, t.frame.w); assertTrue(t.cards.h >= t.card * 3 / 2) } }

    @Test fun `the end has room for its rows and the board of the lesson`() { for (t in phones) { assertTrue(t.endRow(0).bottom <= t.high - 16); for (n in 1..3) assertTrue(!t.endRow(n).hits(t.endRow(n - 1)))
        for (four in listOf(false, true)) assertTrue("${t.high}/${t.top} $four ${t.endBoard(four)}", t.endBoard(four) >= 300) } }
}
