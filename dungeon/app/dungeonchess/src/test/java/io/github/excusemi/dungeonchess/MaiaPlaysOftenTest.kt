package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 0.7.1: in Battle Maia plays a card every 4 to 6 of her turns, on both sides and at every level, and burns what she does not use. */
class MaiaPlaysOftenTest {
    private val rules = Rules()
    /** Judges by material, so no network is needed. */
    private val counts = object : Engine {
        val moves = FallbackEngine(Random(1))
        override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val e = 1 / (1 + Math.exp(-Tactics.material(position.board, position.sideToMove) / 4.0)).toFloat()
            return Analysis(moves.analyze(position, elo, oppoElo).moves, floatArrayOf(1 - e, 0f, e))
        }
    }

    @Test fun aCardEveryFewTurnsAndNoneThatStays() {
        for (level in listOf(600, 1400)) for (her in PieceColor.entries) {
            var turns = 0; var cards = 0; var longest = 0
            for (seed in 1..10) {
                val s = Sim(NewGame(battle = true, level = level, side = if (her == PieceColor.WHITE) Side.BLACK else Side.WHITE, clock = false).build(rules, Random(seed)), counts, seed, rules, latency = 50, playElo = level, sensible = true)
                val h = s.dg.hands.getValue(her); var ply = -1; val had = HashMap<CardType, Int>()
                s.onStep = {
                    if (s.dg.sideToMove == her && s.dg.game.moves.size != ply && s.dg.ended == null) {
                        ply = s.dg.game.moves.size; turns++
                        had.keys.retainAll(h.cards.toSet()); h.cards.filter(h::affordable).forEach { had.merge(it, 1, Int::plus) }; longest = maxOf(longest, had.values.maxOrNull() ?: 0)
                    }
                }
                s.run(120); cards += s.count(Ev.CARD_PLAY, her)
                val burns = s.events.filter { it.e.id == Ev.CARD_SWAP && it.e.side == her }.map { it.ply }
                assertTrue("not one after the other: $burns", burns.zipWithNext().all { (a, b) -> b - a >= 8 })
            }
            println("Maia $level $her: a card every ${"%.1f".format(turns / cards.toDouble())} turns, one in her hand for at most $longest turns")
            assertTrue("$level $her: $cards cards in $turns turns", turns / cards.toDouble() in 3.0..7.5); assertTrue("$level $her: $longest", longest <= 16)
        }
    }

    @Test fun aWeakOneLooksLessAndErrsMore() {
        val l = listOf(600, 800, 1000, 1200, 1400, 1800, 2200)
        assertEquals(l.map(BattleBot::notices).sorted(), l.map(BattleBot::notices)); assertEquals(l.map(BattleBot::misses).sortedDescending(), l.map(BattleBot::misses))
        assertEquals(0f, BattleBot.misses(2200)); assertTrue(BattleBot.notices(600) >= 0.5f)
    }

    /** The line on the screen names no piece, so with another one than a queen the board would never be right. */
    @Test fun aHastyPawnBecomesAQueen() {
        val pos = io.github.excusemi.evo.chesscore.ChessPosition.fromFen("8/8/2P3k1/8/8/8/8/K7 w - - 0 1"); val own = pos.move("a1a2")!!; var n = 0
        assertEquals(4, CardAnswers(pos, PieceColor.WHITE).work().haste.count { it.to == "c8" })
        for (seed in 1..60) BattleBot.choose(pos, own, listOf(CardType.HASTE), CardAnswers(pos, PieceColor.WHITE).work(), emptySet(), true, { 2 }, { 0.5f }, off = 2f, rnd = Random(seed))?.let { n++; assertEquals("c6c8q", it.move.uci) }
        assertEquals(60, n)
    }

    /** The network is slow on the Evo: a turn with a full hand asks it a few times only. */
    @Test fun sheAsksTheNetworkSeldom() {
        val pos = io.github.excusemi.evo.chesscore.ChessPosition.fromFen("r1bqk2r/ppp2ppp/2n2n2/2bpp3/2B1P3/2NP1N2/PPP2PPP/R1BQK2R w KQkq - 0 6"); var asked = 0
        BattleBot.choose(pos, pos.move("c4d5")!!, listOf(CardType.DUEL, CardType.WOLVERINE, CardType.TELEPORT, CardType.HAWK), CardAnswers(pos, PieceColor.WHITE).work(), emptySet(), false, { 8 }, { asked++; 0.5f })
        assertTrue("$asked", asked in 1..8); asked = 0
        BattleBot.choose(pos, pos.move("c4d5")!!, listOf(CardType.DUEL, CardType.TELEPORT, CardType.ARMOUR), CardAnswers(pos, PieceColor.WHITE).work(), emptySet(), false, { 8 }, { asked++; 0.5f }) { true }
        assertEquals("no time left", 0, asked)
    }
}
