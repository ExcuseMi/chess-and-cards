package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test

/** The settings opened during a game: what works at once, and that nothing else of the game changes. */
class LiveSettingsTest {
    private val rules = Rules()
    private fun GameSetup.of(n: Int) = if (white.slot == n) white else black

    @Test fun nothingChangedNothingMoves() {
        for (h in HelpChoice.entries) for (two in listOf(false, true)) { val n = NewGame(help = h, two = two, side = Side.BLACK); val s = n.build(rules); assertEquals(s, s.live(n, n, rules)) }
    }

    @Test fun whatWorksAtOnce() {
        for (side in listOf(Side.WHITE, Side.BLACK)) {
            val n = NewGame(side = side); val s = n.build(rules)
            assertEquals(1000, s.live(n, n.copy(level = 1000), rules).of(2).elo)
            assertEquals("Emma", s.live(n, n.copy(name1 = "Emma"), rules).of(1).name)
            assertEquals("fast", s.live(n, n.copy(botSpeed = "fast"), rules).botSpeed)
            s.live(n, n.copy(bar = EvalMode.OFF), rules).let { assertTrue(it.white.help.eval == EvalMode.OFF && it.black.help.eval == EvalMode.OFF) }
            val c = n.custom(rules, 1) { it.copy(threats = ThreatHelp.ALWAYS) }
            s.live(n, c, rules).let { assertEquals(ThreatHelp.ALWAYS, it.of(1).help.threats); assertEquals(s.of(2), it.of(2)); assertEquals("the kind of game stays", s.preset, it.preset) }
        }
    }

    @Test fun theRestWaits() {
        val n = NewGame(); val s = n.build(rules)
        for (x in listOf(n.copy(side = Side.BLACK), n.copy(two = true), n.copy(help = HelpChoice.NONE), n.copy(clock = true), n.copy(maiaCards = false), n.copy(board = "mini"), n.copy(blackSeat = 0),
            n.custom(rules, 1) { it.copy(cards = false) }, n.custom(rules, 1) { it.copy(manaMax = 9, startCards = 5) })) assertEquals("$x", s, s.live(n, x, rules))
    }
}
