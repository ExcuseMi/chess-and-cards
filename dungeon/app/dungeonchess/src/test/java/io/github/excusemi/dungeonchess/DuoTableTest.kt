package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.PhoneTable.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places of two players on one phone: nothing lies over another thing, all of it is on the screen, and both halves are the same. */
class DuoTableTest {
    private val phones = listOf(1500, 1560, 1600, 1680, 1733).flatMap { h -> listOf(0, 40, 87).map { DuoTable(h, it) } }
    private fun DuoTable.always(clock: Boolean) = mapOf("gems" to gems(clock), "lying" to lying) + if (clock) mapOf("clock" to clock()) else emptyMap()
    private fun DuoTable.moves() = mapOf("resign" to resign, "draw" to draw, "pile" to pile, "fire" to fire, "cards" to cards)
    private fun DuoTable.waits() = mapOf("back" to back, "name" to name, "help" to help, "taken" to taken, "bar" to bar, "told" to told)
    private fun apart(t: DuoTable, m: Map<String, Box>) { val l = m.toList(); for (i in l.indices) for (j in 0 until i) assertTrue("${t.high}/${t.top}: ${l[i]} and ${l[j]}", !l[i].second.hits(l[j].second)) }

    @Test fun `nothing overlaps, with cards and without`() { for (t in phones) for (c in listOf(true, false)) { apart(t, t.always(c) + t.moves()); apart(t, t.always(c) + t.waits()) } }

    @Test fun `everything is in its own half`() { for (t in phones) for (c in listOf(true, false)) { val all = Box(0, 0, 720, t.half)
        for ((k, b) in t.always(c) + t.moves() + (t.waits() - "name") + mapOf("said" to t.said, "answers" to t.answers, "question" to t.question)) assertTrue("${t.high}/${t.top}: $k $b in $all", all.holds(b))
        assertTrue(t.name.bottom <= t.half + 4) } }

    @Test fun `the board is as wide as the phone and lies between two equal halves`() { for (t in phones) { assertEquals(712, t.frame.w); assertEquals(t.half, t.frame.y); assertEquals(t.half, t.page - t.frame.bottom); assertTrue(t.frame.h - 712 in 0..1) } }

    @Test fun `words leave the gems in sight, a question the keys`() { for (t in phones) for (c in listOf(true, false)) {
        apart(t, mapOf("gems" to t.gems(c), "said" to t.said, "cards" to t.cards)); apart(t, mapOf("gems" to t.gems(c), "question" to t.question, "answers" to t.answers)); apart(t, mapOf("lights" to t.lights(1), "draw" to t.draw, "fire" to t.fire)); apart(t, mapOf("lights" to t.lights(2), "lying" to t.lying, "fire" to t.fire)) } }

    @Test fun `the cards can be read`() { for (t in phones) { assertTrue("${t.high}/${t.top} ${t.card}", t.card >= if (t.high < 1560) 118 else 145); assertTrue(t.card * 3 <= 700); assertTrue(t.question.h >= 90) }; assertTrue(DuoTable(1560).card >= 200) }

    @Test fun `a label of who waits stays in his half, of who moves off his row`() { for (t in phones) { assertEquals(t.told.bottom, t.half - t.tipFoot(true)); assertTrue(t.tipFoot(false) >= t.half) } }
}
