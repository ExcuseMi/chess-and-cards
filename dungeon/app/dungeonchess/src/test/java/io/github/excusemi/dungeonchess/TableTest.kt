package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The game as the hands at the table make it: captures in either order, late analyses, the lights after the end. */
class TableTest {
    private val none = Help(ThreatHelp.OFF, cards = false, eval = EvalMode.OFF, earning = false)
    private val two = GameSetup(PlayerSetup(help = none), PlayerSetup(PlayerKind.HUMAN, help = none), preset = null)
    private val dull = FallbackEngine(kotlin.random.Random(1))
    /** Always wants [uci] when it is legal. */
    private fun wants(uci: String) = object : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val m = position.legalMoves.firstOrNull { it.uci == uci } ?: return dull.analyze(position, elo, oppoElo)
            return Analysis(listOf(m to 1f), floatArrayOf(0.3f, 0.4f, 0.3f))
        }
    }

    private fun table(fen: String, setup: GameSetup = two, engine: Engine = dull, latency: Long = 100, rules: Rules = Rules()): Sim {
        val s = Sim(setup, engine, 3, latency = latency, rules = rules)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(1500); s.events.clear()
        return s
    }

    private val quiet = { id: String -> id.startsWith("lift_") || id == Ev.PIECE_KNOCKED || id.startsWith("illegal") || id.startsWith("question") }
    private fun Sim.noise() = events.map { it.e.id }.filter(quiet)
    private fun Sim.red() = dg.frame(time).colors.any { it and 0xFF0000 > 0x800000 && it and 0xFFFF == 0 }
    private fun Sim.take(vararg sq: String) { for (q in sq) board = without(board, q) }
    private fun Sim.captured(piece: String) {
        assertEquals("one capture sound", 1, count("capture_$piece"))
        assertEquals("silent but for the own piece", 1, noise().size)
    }

    private val open = "rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"

    @Test fun enemyPieceFirst() {
        val s = table(open)
        s.take("d5"); s.step(9000)  // thinking with the pawn in the hand
        assertTrue("${s.noise()}", s.noise().isEmpty()); assertNull(s.dg.trouble); assertFalse(s.red())
        // The board shows who can take there.
        assertEquals(Status.LEGAL.color, s.dg.frame(s.time).colors[BoardFen.index("e4")])
        s.take("e4"); s.step(800)
        assertEquals("her own lift still sounds", listOf("lift_pawn"), s.noise())
        s.board = s.dg.game.position.move("e4d5")!!.placementAfter; s.step(1500)
        assertEquals(1, s.dg.game.moves.size); s.captured("pawn")
    }

    @Test fun ownPieceFirst() {
        val s = table(open)
        s.take("e4"); s.step(3000); s.take("d5"); s.step(9000)
        assertEquals(listOf("lift_pawn"), s.noise()); assertNull(s.dg.trouble); assertFalse(s.red())
        s.board = s.dg.game.position.move("e4d5")!!.placementAfter; s.step(1500)
        s.captured("pawn")
    }

    @Test fun enPassantInEveryOrder() {
        val fen = "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3"
        fun done(s: Sim) { s.board = s.dg.game.position.move("e5f6")!!.placementAfter; s.step(1500); assertEquals(1, s.dg.game.moves.size); s.captured("pawn"); assertNull(s.dg.trouble) }
        table(fen).let { s -> s.take("f5"); s.step(6000); assertTrue(s.noise().isEmpty()); assertNull(s.dg.trouble); s.take("e5"); s.step(3000); done(s) }
        // Her pawn is already on f6, the taken one still stands: not wrong, its square is lit to say "this one goes".
        table(fen).let { s ->
            s.take("e5"); s.step(600)
            val b = BoardFen.expand(s.board)!!; b[BoardFen.index("f6")] = 'P'; s.board = BoardFen.compress(b); s.step(6000)
            assertEquals(listOf("lift_pawn"), s.noise()); assertNull(s.dg.trouble); assertFalse(s.red())
            assertEquals(setOf(0, Status.TAKE.color), (0..9).map { s.dg.frame(s.time + it * 100).colors[BoardFen.index("f5")] }.toSet())
            done(s)
        }
    }

    @Test fun promotionWithCapture() {
        val s = table("1n2k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        s.take("b8"); s.step(5000); assertTrue(s.noise().isEmpty()); assertNull(s.dg.trouble)
        s.take("a7"); s.step(5000); assertNull(s.dg.trouble); assertFalse(s.red())
        s.board = s.dg.game.position.move("a7b8q")!!.placementAfter; s.step(1500)
        s.captured("knight")
    }

    @Test fun maiasCaptureIsSilentToo() {
        for (first in listOf("e4", "d5")) {
            val maia = GameSetup(PlayerSetup(help = none), PlayerSetup(PlayerKind.MAIA, help = none), preset = null)
            val s = table("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 2", maia, wants("d5e4"))
            s.step(3000)
            assertTrue(s.dg.marks.any { it.from == "d5" && it.to == "e4" })
            s.events.clear()
            s.take(first); s.step(5000)
            assertEquals("lifting $first", if (first == "e4") emptyList<String>() else listOf("lift_pawn"), s.noise())
            assertNull(s.dg.trouble); assertFalse(s.red())
            s.take("e4", "d5"); s.step(1000)
            s.board = s.dg.game.position.move("d5e4")!!.placementAfter; s.step(1500)
            s.captured("pawn")
        }
    }

    @Test fun aFallenPieceIsNoticedLater() {
        // h7 cannot be taken by anything of White's.
        val s = table(open)
        s.take("h7"); s.step(1000)
        assertEquals(0, s.count(Ev.PIECE_KNOCKED)); assertNull(s.dg.trouble)
        s.step(2000)
        assertEquals(1, s.count(Ev.PIECE_KNOCKED)); assertEquals(DungeonGame.TroubleKind.KNOCKED, s.dg.trouble?.kind)
        s.step(5000)
        assertEquals("once", 1, s.count(Ev.PIECE_KNOCKED)); assertEquals("no lift sound", 1, s.noise().size)
        s.board = BoardFen.boardOnly(open); s.step(1000)
        assertNull(s.dg.trouble)
    }

    @Test fun anEnemyPieceIsNoAnswer() {
        val sense = none.copy(threats = ThreatHelp.SENSE)
        // White's knight on e5 hangs; White can take d6.
        val s = table("rnbqkbnr/ppp2ppp/3p4/4N3/8/8/PPPPPPPP/RNBQKB1R w KQkq - 0 1", two.copy(white = PlayerSetup(help = sense)))
        assertTrue(s.dg.openSenseQuestion()); s.events.clear()
        s.take("f7"); s.step(2500)
        assertTrue("${s.noise()}", s.noise().isEmpty()); assertNotNull(s.dg.question)
    }

    // ------------------------------------------------------------------ reactions

    @Test fun staleness() {
        assertTrue(DungeonGame.isFresh(5, 5, 900, 2500, false))
        assertFalse("answered", DungeonGame.isFresh(5, 6, 900, 2500, false))
        assertFalse("too late", DungeonGame.isFresh(5, 5, 2600, 2500, false))
        assertFalse("question, roll, guard or offer open", DungeonGame.isFresh(5, 5, 900, 2500, true))
        // Only a move that loses something while another did not.
        fun real(fen: String, uci: String) = ChessPosition.fromFen(fen).let { DungeonGame.realBlunder(it, it.play(it.move(uci)!!), 3) }
        val quietGame = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"
        assertTrue("queen where a pawn takes it", real(quietGame.replace("8/4p3/4P3", "6p1/4p3/4P3").replace("pppp1ppp", "pppp1p1p"), "d1h5"))
        assertFalse(real(quietGame, "g1f3"))
    }

    /** A blunder whose analysis takes [latency] ms: Equal preset, two players. */
    private fun drops(latency: Long, during: (Sim) -> Unit = {}): List<String> {
        val good = queenGone
        val s = table("rnbqkbnr/pppp1p1p/6p1/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", two, good, latency)
        s.step(latency + 1000); s.events.clear()
        s.board = s.dg.game.position.move("d1h5")!!.placementAfter; s.step(1300); during(s); s.step(latency * 2 + 2000)
        return s.events.filter { it.e.side == PieceColor.WHITE }.map { it.e.id }.filter { it in setOf(Ev.EVAL_BIG_DROP, Ev.EVAL_SOFT_DROP, Ev.BLUNDER, Ev.GOOD_MOVE, Ev.EVAL_BIG_RISE) }
    }
    /** An engine that knows only this: the queen on h5 is lost. */
    private val queenGone = object : Engine {
            override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
                val lost = position.board.none { it == 'Q' } || position.queenOnH5()
                val w = if (lost) 0.05f else 0.5f
                val e = if (position.sideToMove == PieceColor.WHITE) w else 1 - w
                return Analysis(dull.analyze(position, elo, oppoElo).moves, floatArrayOf(1 - e, 0f, e))
            }
        }
    private fun ChessPosition.queenOnH5() = board[BoardFen.index("h5")] == 'Q'

    @Test fun oneReactionOrNone() {
        assertEquals("prompt: one, not two", listOf(Ev.EVAL_BIG_DROP), drops(300))
        assertEquals("a slow answer is dropped", emptyList<String>(), drops(4000))
        assertEquals("the other side has moved", emptyList<String>(), drops(1500) { s -> s.board = s.dg.game.position.move("g6h5")!!.placementAfter; s.step(900) })
    }

    // ------------------------------------------------------------------ the end

    @Test fun onlyTheResultIsLitUntilAsked() {
        val fool = "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2"
        val s = table("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", two, wants("e2e4"))
        s.board = s.dg.game.position.move("g2g4")!!.placementAfter; s.step(1500)
        assertEquals(fool.substringBefore(' '), s.dg.game.position.placement)
        s.board = s.dg.game.position.move("d8h4")!!.placementAfter; s.step(1500)
        val r = s.dg.ended!!
        assertEquals(PieceColor.BLACK, r.winner)
        fun lit(t: Long) = s.dg.frame(t).colors.withIndex().filter { it.value != 0 }.associate { BoardFen.square(it.index) to it.value }
        val result = mapOf("e8" to Colors.BETTER, "e1" to Colors.HANGING)
        // Steady at every moment: the mated king never goes dark.
        for (k in 0..40) assertEquals(result, lit(s.time + k * 90L))
        assertTrue(s.dg.marks.isEmpty()); assertNull(s.dg.lesson)
        val m = Mistake(PieceColor.WHITE, s.dg.game.moves[0].move, ChessPosition.fromFen(s.dg.game.moves[0].fenBefore).move("e2e4")!!, 0.5f, Msg("lesson_mated", 2), s.dg.game.moves[0].fenBefore)
        assertFalse("nothing is said about mistakes before the game was looked at", r.judged)
        s.dg.showLesson(m)
        assertEquals("only from and to", setOf("e2", "e4"), (0..20).flatMap { lit(s.time + it * 100L).keys }.toSet())
        assertTrue("the from-square goes dark in between", (0..20).any { "e2" !in lit(s.time + it * 100L) } && (0..20).all { "e4" in lit(s.time + it * 100L) })
        s.dg.showLesson(null)
        assertEquals(result, lit(s.time))
        s.step(DungeonGame.RESULT_MS); assertEquals("dark until somebody asks", emptyMap<String, Int>(), lit(s.time)); s.dg.showLesson(m); assertTrue("e4" in lit(s.time))
    }

    @Test fun lessonsArePlainAndTrue() {
        fun lesson(fen: String, played: String, better: String): Msg? = ChessPosition.fromFen(fen).let { p -> DungeonGame.lessonOf(7, p, p.move(played)!!, p.move(better)!!) }
        assertEquals(Msg("lesson_mated", 7), lesson("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", "g2g4", "e2e4"))
        assertEquals(Msg("lesson_checkmate", 7), lesson("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "g2g3", "d1d8"))
        assertEquals(Msg("lesson_alone", 7, "piece_r", "d5"), lesson("6k1/8/4p3/8/8/3R4/5PPP/6K1 w - - 0 1", "d3d5", "d3d1"))
        assertNull(lesson("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "a2a3", "e2e4"))
    }

    // ------------------------------------------------------------------ cards and dice

    private val cardHelp = none.copy(cards = true, startCards = 0, manaStart = 5, manaMax = 6, drawEvery = 0)
    private fun played(fen: String, card: CardType, roll: Int?, best: String, setup: GameSetup = two): Sim {
        val s = table(fen, setup.copy(white = PlayerSetup(help = cardHelp)), wants(best))
        s.dg.hands.getValue(PieceColor.WHITE).add(card)
        s.nextRoll = roll
        assertTrue("$card taken", s.dg.playCard(PieceColor.WHITE, 0))
        s.step(6800)
        assertEquals("only luck cards roll", if (card.luck) 1 else 0, s.rolls.getValue(PieceColor.WHITE))
        return s
    }
    private val start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    private fun Sim.lit(c: Int) = dg.marks.filter { it.color == c }.flatMap { listOfNotNull(it.from, it.to) }.toSet()

    private val cases = mapOf(
        CardType.SEER to ("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1" to "g1f3"),
        CardType.STABLE_BOY to ("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1" to "g1f3"),
        CardType.FREE_LUNCH to ("rnbqkb1r/pppppppp/8/3n4/8/2N5/PPPPPPPP/R1BQKBNR w KQkq - 0 1" to "c3d5"),
        CardType.PITCHFORK to ("r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1" to "d5c7"),
        CardType.DANGER_SENSE to ("rnbqkbnr/ppp2ppp/3p4/4N3/8/8/PPPPPPPP/RNBQKB1R w KQkq - 0 1" to "e5f3"),
        CardType.MOAT to ("4k3/8/8/2b5/7q/8/5P2/4K2R w - - 0 1" to "h1h4"),
    )

    @Test fun aSureCardWorksAtOnce() {
        for ((card, c) in cases) {
            val s = played(c.first, card, null, c.second)
            assertTrue("$card lights something", s.dg.marks.isNotEmpty())
            assertNotNull("$card says what", s.dg.noteFor(PieceColor.WHITE, s.time))
            assertNull("no question", s.dg.question)
            assertTrue("it is used up", s.dg.hands.getValue(PieceColor.WHITE).cards.isEmpty())
            assertTrue("no dice events", s.events.none { "dice" in it.e.id || it.e.id.startsWith("roll_") })
        }
        val danger = cases.getValue(CardType.DANGER_SENSE).let { played(it.first, CardType.DANGER_SENSE, null, it.second) }
        assertEquals(setOf("e5"), danger.lit(Colors.HANGING)); assertEquals(setOf("d6"), danger.lit(Colors.ATTACKER))
        assertEquals("the piece you win, not who takes it", setOf("d5"), cases.getValue(CardType.FREE_LUNCH).let { played(it.first, CardType.FREE_LUNCH, null, it.second) }.lit(Colors.HINT_TO))
        val fork = cases.getValue(CardType.PITCHFORK).let { played(it.first, CardType.PITCHFORK, null, it.second) }
        assertEquals(setOf("a8", "e8"), fork.lit(Colors.ATTACKER)); assertEquals(setOf("c7"), fork.lit(Colors.HINT_TO))
        val boy = played(start, CardType.STABLE_BOY, null, "g1f3")
        assertEquals("two knights sleep, one at a time", 1, (0..1).sumOf { boy.lit(Colors.sleeper(it)).size }); assertEquals(2, (0..1).sumOf { boy.lit(Colors.wake(it)).size })
        assertEquals(setOf("g1"), played(start, CardType.SEER, null, "g1f3").lit(Colors.HINT_FROM))
    }

    @Test fun rewardsArePlain() {
        val help = cardHelp.copy(earning = true, manaStart = 1)
        val s = table("rnbqkb1r/pppppppp/8/3n4/8/2N5/PPPPPPPP/R1BQKBNR w KQkq - 0 1", two.copy(white = PlayerSetup(help = help)))
        s.board = s.dg.game.position.move("c3d5")!!.placementAfter; s.step(1500)
        s.board = s.dg.game.position.move("a7a6")!!.placementAfter; s.step(1500)
        val h = s.dg.hands.getValue(PieceColor.WHITE)
        assertEquals("start 1, own move 1, capture 1", 3, h.mana); assertTrue(h.cards.isEmpty())
        assertEquals("loot_capture_mana", s.dg.noteFor(PieceColor.WHITE, s.time)?.key)
        assertEquals(0, s.rolls.getValue(PieceColor.WHITE)); assertNull(s.dg.rolling)
    }

    @Test fun theOldDiceSwitchStillLoads() {
        val old = org.json.JSONObject(GameSetup(clockMinutes = 17).toJson().toString()).put("dice", true).toString()
        assertEquals(GameSetup(clockMinutes = 17), GameSetup.parse(old))
    }

    @Test fun firstAdventureHasOneHighThrow() {
        val setup = Rules().apply(Preset.LEARNER, GameSetup(PlayerSetup(PlayerKind.HUMAN, 800), PlayerSetup(PlayerKind.MAIA, 600)))
        val s = Sim(setup, dull, 4); val said = mutableListOf<String>()
        s.dg.firstRun = DungeonGame.FirstRun(PieceColor.WHITE, false); s.dg.onFirstLine = { k, _ -> said += k; if (k == "throw") s.nextRoll = 10 }
        // While she is shown the way, Maia's cards are out of sight, so they do nothing.
        var guided = 0
        for (i in 0 until 400) { if (s.dg.firstRun?.guided != true) break; guided++; assertEquals(0, s.dg.cardsPlayed.getValue(PieceColor.BLACK)); s.step(250) }
        assertTrue(guided > 3)
        s.run(24)
        assertTrue("$said", "cards" in said && "drag" in said && "tip" in said)
        assertEquals("$said", minOf(1, s.rolls.getValue(PieceColor.WHITE)), said.count { it == "throw" })
    }

    @Test fun luckCardsGiveMoreWhenHigher() {
        for (roll in listOf(1, 9, 10, 19, 20)) {
            val s = played(start, CardType.ADVISOR, roll, "g1f3")
            val h = s.dg.hands.getValue(PieceColor.WHITE)
            if (roll < 10) assertEquals("a low roll still shows the piece", setOf("g1"), s.lit(Colors.HINT_FROM))
            else assertEquals(listOf(Mark("g1", "f3", Colors.HINT_TO)), s.dg.marks)
            assertEquals("back on 20 only", roll == 20, CardType.ADVISOR in h.cards)
            assertEquals("roll_advisor_" + (if (roll < 10) 0 else if (roll < 20) 1 else 2), s.lastOutcome?.key)
        }
        for ((roll, n) in listOf(3 to 3, 20 to 3)) assertEquals(n, played(start, CardType.SHIELD, roll, "e2e4").dg.shieldTurns(PieceColor.WHITE))
        for ((roll, min) in listOf(3 to 1, 12 to 3, 20 to 5)) {
            val c = two.copy(clock = true, clockMinutes = 10)
            val s = played(start, CardType.HOURGLASS, roll, "e2e4", c)
            assertEquals(min, ((s.dg.clockMs.getValue(PieceColor.WHITE) + 59_000) / 60_000 - 10).toInt())
        }
    }

    @Test fun theShieldShowsAtOnceAndWarnsOnLift() {
        val fen = "rnbqkbnr/ppp1pppp/8/3p4/8/2N5/PPPPPPPP/R1BQKBNR w KQkq - 0 2"
        val s = table(fen, two.copy(white = PlayerSetup(help = cardHelp)))
        s.dg.hands.getValue(PieceColor.WHITE).add(CardType.SHIELD); s.nextRoll = 5
        assertTrue(s.dg.playCard(PieceColor.WHITE, 0)); s.step(4000)
        assertTrue("what the enemy attacks", s.lit(Colors.HANGING).containsAll(setOf("e4", "c4")) && "a3" !in s.lit(Colors.HANGING))
        s.step(6000); assertTrue("for a moment", s.dg.marks.isEmpty())
        assertEquals("no second one while it works", "no_use_shield", s.dg.whyNot(PieceColor.WHITE, CardType.SHIELD)?.key)
        s.take("c3"); s.step(1000)
        val f = s.dg.frame(s.time).colors
        fun red(sq: String) = f[BoardFen.index(sq)] == Colors.HANGING
        assertTrue("e4 is guarded by nobody", red("e4")); assertFalse("a safe square", red("a4")); assertFalse("knight for pawn, even or better is not red", red("b1"))
    }

    @Test fun afterThreeWholeMovesTheOwlIsSilent() {
        val s = table(start, two.copy(white = PlayerSetup(help = cardHelp)), wants("g1f3"))
        val h = s.dg.hands.getValue(PieceColor.WHITE)
        s.dg.restore(s.dg.saveState().also { it.getJSONObject("WHITE").put("reveals", 3) })
        h.cards.clear(); h.add(CardType.ADVISOR)
        assertEquals("no_use_advisor", s.dg.whyNot(PieceColor.WHITE, CardType.ADVISOR)?.key)
        assertFalse(s.dg.playCard(PieceColor.WHITE, 0)); assertEquals(1, h.cards.size)
    }

    @Test fun aUselessCardStaysInTheHand() {
        val s = table("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", two.copy(white = PlayerSetup(help = cardHelp)))
        val h = s.dg.hands.getValue(PieceColor.WHITE)
        h.add(CardType.FREE_LUNCH)
        assertFalse(s.dg.playCard(PieceColor.WHITE, 0))
        assertEquals(1, h.cards.size); assertEquals(5, h.mana)
        assertEquals("no_use_free_lunch", s.dg.noteFor(PieceColor.WHITE, s.time)?.key)
    }

    @Test fun onlyUsefulCardsAreDealt() {
        val deck = Deck(OLD_DECK, clock = false, rnd = kotlin.random.Random(4))
        val start = ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
        val seen = (1..400).map { deck.draw(useful = { CardSense.useful(it, start) }) }.toSet()
        assertTrue("$seen", CardType.FREE_LUNCH !in seen && CardType.PITCHFORK !in seen && CardType.MOAT !in seen && CardType.STABLE_BOY in seen)
        assertNotNull("never empty handed", deck.draw(useful = { false }))
    }

    @Test fun theGuardWarningStays() {
        val help = none.copy(threats = ThreatHelp.GUARD, guardMax = 5)
        val s = table("rnbqkbnr/pppp1p1p/6p1/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", two.copy(white = PlayerSetup(help = help)), queenGone)
        s.board = s.dg.game.position.move("d1h5")!!.placementAfter; s.step(2000)
        assertTrue(s.dg.guardPrompt)
        s.step(30_000)
        assertTrue("0.3 closed it after 15 s", s.dg.guardPrompt)
    }
}
