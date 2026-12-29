package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** What a card can say is worked out off the screen's thread, once per position, fast, and says what it said before 0.5.0.1. */
class CardChecksTest {
    private val frozen = "r2q1rk1/pb3ppp/1p2pn2/2p1n2P/Pbp1P3/5PP1/3P1K1R/RNBQ1BN1 b - - 0 12"

    @After fun off() { Tactics.onSearch = null; CardAnswers.onAnswer = null }

    /** The search of 0.5: a new position for every step. The answers must not change. */
    private class Old {
        var nodes = 0; var first: ChessMove? = null
        fun search(pos: ChessPosition, me: PieceColor, alpha0: Int, beta: Int, depth: Int): Int {
            val stand = Tactics.material(pos.board, me); val check = pos.inCheck
            if (depth >= 10 || nodes++ > 1500) return stand
            var alpha = alpha0
            if (!check) { if (stand >= beta) return stand; alpha = maxOf(alpha, stand) }
            val all = pos.legalMoves
            if (all.isEmpty()) return if (check) -90 else 0
            val moves = (if (check && depth < 4) all else all.filter { it.captured != null || it.promotion == 'q' || it.promotion == 'Q' })
                .sortedByDescending { m -> (m.captured?.let { Tactics.value(it) * 10 - Tactics.value(m.piece) } ?: 0) + (if (m.promotion != null) 80 else 0) }
            if (moves.isEmpty()) return stand
            var best = if (check) -99 else stand
            for (m in moves) {
                val v = -search(pos.play(m), me.opposite, -beta, -alpha, depth + 1)
                if (v > best) { best = v; if (depth == 0) first = m }
                if (best > alpha) alpha = best
                if (alpha >= beta) break
            }
            return best
        }
        companion object {
            fun loss(p: ChessPosition, m: ChessMove, n: Int): Int {
                val a = p.play(m)
                if (a.isCheckmate) return 0
                for (r in a.legalMoves) if (a.play(r).isCheckmate) return 100
                return (Tactics.material(p.board, p.sideToMove) + Old().search(a, a.sideToMove, -99, 99, 0)).takeIf { it >= n } ?: 0
            }
        }
    }

    @Test fun theFastSearchSaysTheSame() {
        val rnd = Random(5); var n = 0
        val starts = listOf(ChessPosition.START.fen, "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", "8/P5k1/8/3pP3/8/8/1p3K2/8 w - d6 0 1")
        for (g in 0 until 40) {
            var p = ChessPosition.fromFen(starts[g % starts.size])
            for (ply in 0 until 24) {
                if (p.legalMoves.isEmpty()) break
                if (ply % 3 == 0) for (m in p.legalMoves.shuffled(rnd).take(6)) {
                    assertEquals("${p.fen} ${m.uci}", Old.loss(p, m, 1), Tactics.blunderLoss(p, m, 1)); n++
                    val a = p.play(m); val old = Old(); val v = old.search(a, a.sideToMove, -99, 99, 0)
                    assertEquals("outcome ${p.fen} ${m.uci}", -v - Tactics.material(p.board, p.sideToMove), Tactics.outcome(p, m))
                    val t = Tactics.threat(p, m)
                    assertEquals("threat ${p.fen} ${m.uci}", old.first?.takeIf { it.captured != null }?.let { it.from }, t?.from)
                }
                p = p.play(p.legalMoves.random(rnd))
            }
        }
        assertTrue("$n moves", n > 1000)
    }

    @Test fun theFrozenPositionWithEveryCard() {
        val pos = ChessPosition.fromFen(frozen)
        fun okOld(p: ChessPosition): (ChessMove) -> Boolean = { Old.loss(p, it, 2) == 0 }
        for (side in PieceColor.entries) {
            val t = System.nanoTime(); val a = CardAnswers(pos, side).work(); val ms = (System.nanoTime() - t) / 1000000
            val p = CardSense.forSide(pos, side)!!; val ok = okOld(p)
            assertEquals(CardSense.lunch(p, ok)?.uci, a.lunch?.uci)
            assertEquals(CardSense.fork(p, ok), a.fork)
            assertEquals(CardSense.sleepers(p, ok), a.sleepers)
            assertEquals(CardSense.kingAim(p, side), a.aim)
            for (c in CardType.entries.filter { !it.battle }) assertEquals("$side $c", when (c) {
                CardType.FREE_LUNCH -> CardSense.lunch(p, ok) != null
                CardType.PITCHFORK -> CardSense.fork(p, ok) != null
                CardType.STABLE_BOY -> CardSense.sleepers(p, ok).isNotEmpty()
                CardType.MOAT -> CardSense.kingAim(p, side).targets.size >= 2
                CardType.DANGER_SENSE -> Tactics.dangers(p, side).isNotEmpty()
                else -> true
            }, a.useful(c))
            println("$side: $ms ms, ${CardType.entries.filter(a::useful)}; as in 0.5: ${System.nanoTime().let { t0 -> CardSense.sleepers(p, ok); CardSense.fork(p, ok); (System.nanoTime() - t0) / 1000000 }} ms")
        }
        // Black has no knight or bishop at home any more.
        assertEquals(false, CardAnswers(pos, PieceColor.BLACK).useful(CardType.STABLE_BOY))
    }

    @Test fun oncePerPositionAndNeverOnTheScreensThread() {
        var searches = 0
        for ((seed, preset) in listOf(1 to Preset.EQUAL, 2 to Preset.LEARNER, 3 to Preset.TOUGH, 4 to Preset.EQUAL)) for (two in listOf(true, false)) {
            val r = Rules(); val seen = HashMap<String, Int>(); var bad = 0
            val s = Sim(r.apply(preset, GameSetup(PlayerSetup(), PlayerSetup(if (two) PlayerKind.HUMAN else PlayerKind.MAIA))), FallbackEngine(Random(seed)), seed, r)
            Tactics.onSearch = { searches++; if (!s.inBack) { bad++; Throwable("on the screen's thread").printStackTrace() } }
            CardAnswers.onAnswer = { fen, side, c -> if (!s.inBack) bad++; seen.merge("$fen $side $c", 1, Int::plus) }
            s.run(60)
            repeat(20) { s.dg.showHands(); s.dg.nowLines(PieceColor.WHITE) }
            s.dg.resign(PieceColor.WHITE)
            assertEquals("$preset two=$two: work on the screen's thread", 0, bad)
            // A move taken back gives the same position a second time.
            val back = s.events.count { it.e.id.startsWith("take") || it.e.id.contains("takeback") || it.e.id == Ev.BLUNDER_GUARD_FIRE }
            if (back == 0) assertEquals("$preset two=$two: worked out twice", emptyMap<String, Int>(), seen.filterValues { it > 1 })
            assertTrue(seen.size > 100)
        }
        assertTrue("$searches searches", searches > 200)
    }

    /** A card played before the answer is there is never lost: it works when the answer comes. */
    @Test fun aCardPlayedAtOnceWaitsForItsAnswer() {
        val r = Rules()
        val p = PlayerSetup(help = Help(ThreatHelp.OFF))
        val s = Sim(GameSetup(p, p.copy(slot = 2), preset = null), FallbackEngine(Random(1)), 1, r)
        s.dg.forcedHand = listOf(CardType.STABLE_BOY, CardType.PITCHFORK)
        fun play(uci: String) { s.board = s.dg.game.position.let { it.play(uci).placement }; s.step(3000) }
        s.step(3000); play("e2e4")
        s.checkMs = 20_000; play("e7e5")
        assertTrue(s.dg.playCard(PieceColor.WHITE, 0)); s.step(4000)
        assertEquals("not yet", 0, s.count("hint_shown"))
        s.step(20_000)
        assertEquals(1, s.count("hint_shown")); assertTrue(s.dg.marks.isNotEmpty())
        // Fork: nothing to say, so the card and its gems come back.
        play("g1f3"); s.checkMs = 100; play("b8c6"); s.checkMs = 20_000; play("f1c4"); play("f8c5")
        val h = s.dg.hands.getValue(PieceColor.WHITE); val gems = h.mana; val i = h.cards.indexOf(CardType.PITCHFORK)
        if (h.affordable(CardType.PITCHFORK)) {
            assertTrue(s.dg.playCard(PieceColor.WHITE, i)); s.step(30_000)
            assertTrue(CardType.PITCHFORK in h.cards); assertEquals(gems, h.mana); assertEquals(1, s.count("hint_shown"))
        } else error("too few gems: $gems")
    }
}
