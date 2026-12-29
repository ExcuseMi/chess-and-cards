package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Poe and Sky, the two brothers at 1600 and 1700: who plays when, and what becomes of the Bull's old games there. */
class CatsTest {
    private val r = Rules(); private val B = PieceColor.BLACK
    private fun set(level: Int = 1600, side: Side = Side.WHITE, seed: Int = 1) = NewGame(level = level, side = side).build(r, Random(seed))

    @Test fun tenMovesEach() {
        // The opponent is Black: his moves come after 1, 3, 5 half moves.
        for (first in 0..1) for (white in listOf(false, true)) for (n in 0 until 45) {
            val ply = 2 * n + (if (white) 0 else 1); val who = (first + n / 10) % 2
            assertEquals("move ${n + 1}", who, Turns.at(first, ply, white)); assertEquals("while you think after it", who, Turns.at(first, ply + 1, white))
        }
        assertEquals(0, Turns.at(0, 0, false))
    }

    @Test fun drawnForEveryGame() {
        val firsts = (1..40).map { set(seed = it).first }; assertTrue(firsts.toSet() == setOf(0, 1)); assertTrue(firsts.count { it == 0 } in 10..30)
        assertEquals(-1, set(1500).first); assertEquals(-1, set(1800).first); assertEquals(0, set().copy(first = 0).turn(0))
        for (n in 0..1) assertEquals(n, GameSetup.parse(set().copy(first = n).toJson().toString()).first)
        assertNull(set(1500).turn(3)); assertNull(NewGame(two = true, level = 1600).build(r, Random(1)).turn(3))
    }

    /** What was played or begun before they came was against the Bull, and stays so; a new game is theirs. */
    @Test fun theOldGamesAreTheBulls() {
        for (level in listOf(1600, 1700)) {
            val old = GameSetup.parse(set(level).toJson().apply { remove("first"); remove("foe") }.toString())
            assertEquals("bull", old.boss!!.id); assertNull(old.turn(25)); assertEquals(level, old.black.elo); assertEquals("cats", old.drawn(Random(1)).boss!!.id); assertEquals("cats", set(level).boss!!.id)
            val p = Past.of("""{"v":1,"id":"a","t":1,"mode":"ALLIES","level":$level,"res":1,"plies":40}""")!!; assertEquals("bull", p.foe!!.id)
            val s = set(level).let { it.copy(white = it.white.copy(who = "e")) }
            val now = Past.of("b", 2, s, null, Ev.RESIGN, 40, emptyMap(), "") { level }.getValue("e"); assertEquals("cats", now.foe!!.id); assertEquals("cats", Past.of(now.json().toString())!!.foe!!.id)
        }
        assertEquals("lion", Past.of("""{"v":1,"id":"a","t":1,"mode":"ALLIES","level":1800,"res":1,"plies":40}""")!!.foe!!.id)
        // The level chosen for a new game stays the same number.
        assertEquals(1700, NewGame.parse(NewGame(level = 1700).toJson().toString())!!.level)
    }

    /** Another level during a game: they come, stay or go. */
    @Test fun anotherLevelInTheGame() {
        val a = NewGame(level = 1500); val s = a.build(r, Random(1)); val c = s.live(a, a.copy(level = 1600), r); assertEquals("cats", c.boss!!.id); assertTrue(c.first in 0..1)
        val d = c.copy(first = 1).live(a.copy(level = 1600), a.copy(level = 1700), r); assertEquals(1, d.first); assertEquals(1700, d.black.elo); assertEquals("bear", d.live(a.copy(level = 1700), a.copy(level = 1800), r).boss!!.id)
        val old = s.let { it.copy(black = it.black.copy(elo = 1600), foe = "") }; assertEquals("still the Bull", "bull", old.live(a.copy(level = 1600), a.copy(level = 1700), r).boss!!.id)
    }

    @Test fun names() {
        for ((d, both) in listOf("values" to "Poe and Sky", "values-nl" to "Poe en Sky")) {
            val x = File("src/main/res/$d").listFiles()!!.filter { it.extension == "xml" }.joinToString("") { it.readText() }; fun s(k: String) = Regex("\"$k\">([^<]*)<").find(x)?.groupValues?.get(1) ?: error("$d $k")
            assertEquals(both, s("boss_cats")); assertEquals("Poe", s(Boss.CATS.keyOf(0))); assertEquals("Sky", s(Boss.CATS.keyOf(1))); assertEquals("boss_cats", Boss.CATS.keyOf(null)); assertEquals("boss_bull", Boss.BULL.keyOf(1))
            assertEquals(if (d == "values") "Poe lets his brother play." else "Poe laat zijn broer spelen.", s("cats_turn").format("Poe"))
            // Two of them: the verb goes along.
            assertEquals(if (d == "values") "$both win" else "$both winnen", set().winsLine(false) { s(it) })
            assertEquals(if (d == "values") "The Bull wins" else "De Stier wint", set(1500).winsLine(false) { s(it) })
            for (k in listOf("end_win", "end_wins", "replay_ahead", "replay_turned", "replay_better", "replay_gave_up", "tip_lead_other", "tip_lead_other_one")) { s(k); assertTrue(k, Regex("%\\d").findAll(s(k)).count() == Regex("%\\d").findAll(s(k + "_two")).count()) }
        }
    }

    private fun Sim.answers() { step(3000); dg.game.options.first { it.uci == events.last { e -> e.e.id == Ev.BOT_MOVE_SHOWN }.e.data["uci"] }.let { m -> board = without(board, m.from); step(600); board = m.placementAfter; step(2500) } }
    private fun Sim.go() { val m = dg.game.options.first { it.captured == null }; board = without(board, m.from); step(600); board = m.placementAfter; step(4000) }
    private fun sim(s: GameSetup, state: JSONObject?, fen: String) = Sim(s, FallbackEngine(Random(1)), 3, latency = 100).also { it.dg.game.newGame(fen); state?.let(it.dg::restore); it.board = it.dg.game.position.placement; it.step(3000) }

    /** The tenth move of Poe, then Sky goes on: said once, kept when the game is left, gone again when the moves are taken back. */
    @Test fun theSwapInAGame() {
        val fen = "r1bqkb1r/pppp1ppp/2n2n2/4p3/4P3/2N2N2/PPPP1PPP/R1BQKB1R w KQkq - 4 10"; val set = NewGame(level = 1600, side = Side.WHITE).build(r, Random(1)).copy(first = 0)
        val s = sim(set, JSONObject().put("plies", 18), fen); assertEquals(0, s.dg.turn)
        s.go(); assertEquals("his tenth", 0, s.dg.turn); assertEquals(0, s.count(Ev.CATS_TURN)); s.answers(); assertEquals(20, s.dg.pliesPlayed); assertEquals("you think: still Poe", 0, s.dg.turn)
        s.go(); assertEquals(21, s.dg.pliesPlayed); assertEquals(1, s.dg.turn); assertEquals(1, s.count(Ev.CATS_TURN)); assertEquals(1, s.events.last { it.e.id == Ev.CATS_TURN }.e.data["who"])
        val left = sim(set, s.dg.saveState(), s.dg.game.position.fen); assertEquals("left and on again", 1, left.dg.turn); assertEquals(21, left.dg.pliesPlayed)
        s.answers(); assertEquals(22, s.dg.pliesPlayed); assertEquals(1, s.dg.turn); assertEquals("once", 1, s.count(Ev.CATS_TURN))
        val later = sim(set, s.dg.saveState(), s.dg.game.position.fen); assertEquals(1, later.dg.turn); assertEquals("no word about it again", 0, later.count(Ev.CATS_TURN))
        s.dg.takeBackButton(2); assertEquals(20, s.dg.pliesPlayed); assertEquals("taken back: Poe made the last one", 0, s.dg.turn)
        assertFalse(s.dg.saveState().toString().isEmpty())
    }
}
