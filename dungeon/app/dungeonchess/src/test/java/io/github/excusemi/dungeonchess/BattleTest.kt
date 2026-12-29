package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Battle (Gevecht), dungeon/MODES.md section 2, with the hands at the table. */
class BattleTest {
    private val rules = FULL_BATTLE
    private val dull = FallbackEngine(Random(1))
    private fun wants(vararg uci: String) = object : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val m = position.legalMoves.filter { it.uci in uci }.ifEmpty { return dull.analyze(position, elo, oppoElo) }
            return Analysis(m.map { it to 1f / m.size }, floatArrayOf(0.3f, 0.4f, 0.3f))
        }
    }
    private fun setup(two: Boolean = true, side: Side = Side.WHITE, clock: Boolean = false, bonus: Int = 0) =
        NewGame(two = two, side = side, battle = true, dice = true, battleCards = false, clock = clock, bonusTo = bonus).build(rules, Random(1))
    private fun table(fen: String, s: GameSetup = setup(), engine: Engine = dull, roll: Int? = null): Sim =
        Sim(s, engine, 3, latency = 100).also { it.dg.game.newGame(fen); it.board = BoardFen.boardOnly(fen); it.nextRoll = roll; it.step(1500) }
    private fun Sim.off(vararg sq: String) { for (q in sq) board = without(board, q) }
    private fun Sim.put(sq: String, p: Char) { val b = BoardFen.expand(board)!!; b[BoardFen.index(sq)] = p; board = BoardFen.compress(b) }
    private fun Sim.led(sq: String): Int = dg.frame(time).colors[BoardFen.index(sq)]
    private fun Sim.lit(sq: String): Set<Int> = (0 until 10).map { step(200); led(sq) }.toSet() - 0

    private val open = "rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"

    @Test fun theOddsAreThoseOfTheTable() {
        val table = mapOf('p' to listOf(85, 75, 75, 70, 65), 'n' to listOf(90, 80, 80, 75, 70), 'b' to listOf(90, 80, 80, 75, 70),
            'r' to listOf(95, 85, 85, 80, 75), 'k' to listOf(95, 85, 85, 80, 75), 'q' to listOf(95, 90, 90, 85, 80))
        for ((a, row) in table) for ((i, t) in "pnbrq".withIndex()) {
            val need = Battle.need(a, t); assertEquals("$a x $t", row[i], Battle.chance(need))
            assertEquals("counted", row[i], (1..20).count { Battle.hits(it, need) } * 5)
            assertEquals("+2", minOf(95, row[i] + 10), Battle.chance(Battle.need(a, t, 2)))
        }
        assertFalse(Battle.hits(1, 2)); assertTrue(Battle.hits(20, 20)); assertEquals(Battle.need('p', 'q'), Battle.need('P', 'Q'))
        assertEquals(Status.FIGHT_GOOD, Battle.light(Battle.need('q', 'q'))); assertEquals(Status.FIGHT_FAIR, Battle.light(Battle.need('p', 'q')))
    }

    @Test fun noHelpNoCardsNoBar() {
        for (two in listOf(true, false)) setup(two).let { s ->
            for (p in listOf(s.white, s.black)) assertEquals(NewGame.NONE.capped(p.help.cap), p.help.copy())
            val sim = table(open, s); assertFalse(sim.dg.evalVisible(sim.time)); assertTrue(sim.dg.missions.isEmpty())
        }
    }

    @Test fun aHit() {
        val s = table(open); s.off("e4"); s.step(600)
        assertEquals("the target in the colour of its chance", Status.FIGHT_GOOD.color, s.led("d5"))
        s.off("d5"); s.nextRoll = 4; s.step(1000)
        assertEquals(Fight(s.dg.game.position.move("e4d5")!!, 4, 0, listOf(4)), s.lastFight); assertEquals(PieceColor.WHITE, s.dg.rolling)
        s.step(3400)
        assertEquals("fight_hit", s.lastOutcome!!.key); assertEquals(Msg("fight_land", "piece_p", "d5"), s.dg.noteFor(PieceColor.WHITE, s.time))
        assertEquals(Status.FIGHT_LAND.color, s.led("d5")); assertEquals(0, s.dg.game.moves.size)
        s.put("d5", 'P'); s.step(1500)
        assertEquals(listOf("exd5"), s.dg.game.moves.map { it.san }); assertEquals(PieceColor.BLACK, s.dg.sideToMove); assertNull(s.dg.noteFor(PieceColor.WHITE, s.time))
        assertEquals("p", s.dg.taken(PieceColor.WHITE).pieces); assertEquals(1, s.count("capture_pawn")); assertEquals(1, s.count("fight_hit"))
    }

    @Test fun aMiss() {
        val s = table(open); s.off("e4", "d5"); s.put("d5", 'P'); s.nextRoll = 3; s.step(5000)
        assertEquals("fight_miss", s.lastOutcome!!.key)
        assertEquals(PieceColor.BLACK, s.dg.sideToMove); assertEquals("nothing taken", "", s.dg.taken(PieceColor.WHITE).pieces)
        assertEquals(Msg("fight_back", "piece_the_p", "e4", "piece_the_p", "d5"), s.dg.noteFor(PieceColor.WHITE, s.time)); assertEquals("two players: for both", "fight_back", s.dg.status.key)
        table(open, setup(two = false)).let { o -> o.off("e4", "d5"); o.nextRoll = 3; o.step(5000); assertEquals("fight_back", o.dg.noteFor(PieceColor.WHITE, o.time)!!.key); assertEquals("one player: said once", "none", o.dg.status.key) }
        assertEquals("a white piece goes here", setOf(Status.BACK_WHITE.color), s.lit("e4")); assertEquals("wrong piece, red", setOf(Status.ILLEGAL.color), s.lit("d5"))
        s.off("d5"); s.step(600); assertEquals(setOf(Status.BACK_BLACK.color), s.lit("d5"))
        // Swapped: both are wrong.
        s.put("e4", 'p'); s.put("d5", 'P'); s.step(4000); assertNotNull(s.dg.backFrom); assertNull(s.dg.trouble)
        s.off("e4", "d5"); s.step(600); s.put("d5", 'p'); s.step(600); s.put("e4", 'P'); s.step(1000)
        assertNull(s.dg.backFrom); assertEquals(0, s.count("capture_pawn")); assertEquals(0, s.count(Ev.ILLEGAL_MOVE)); assertEquals(0, s.count(Ev.PIECE_KNOCKED))
        // Black moves; the missed capture is a turn.
        s.off("g8"); s.step(600); s.put("f6", 'n'); s.step(1500)
        assertEquals(listOf("exd5", "Nf6"), s.dg.game.moves.map { it.san }); assertEquals(PieceColor.WHITE, s.dg.sideToMove)
    }

    @Test fun changedYourMindBeforeTheThrow() {
        // Its number is kept: calling a throw off is no way to another one.
        val s = table(open).also { it.lookMs = 9000; it.next += 1 }; s.off("e4", "d5"); s.step(1500); assertNotNull(s.dg.fight)
        s.put("d5", 'p'); s.step(600); s.put("e4", 'P'); s.step(800)
        assertNull(s.dg.fight); assertNull(s.dg.rolling); assertEquals(0, s.rolling); s.step(12000); assertEquals(0, s.dg.game.moves.size); assertEquals(PieceColor.WHITE, s.dg.sideToMove)
        // Another capture is a new throw. While the die rolls it is too late.
        s.lookMs = 500; s.off("e4", "d5"); s.step(1600); s.put("d5", 'p'); s.put("e4", 'P'); s.step(4000)
        assertEquals(1, s.count("fight_miss")); assertEquals(PieceColor.BLACK, s.dg.sideToMove)
    }

    @Test fun inCheckNoThrow() {
        val s = table("4k3/8/8/8/8/8/4q3/4K3 w - - 0 1"); s.off("e1"); s.step(800)
        assertEquals("fight_check", s.dg.noteFor(PieceColor.WHITE, s.time)!!.key); assertEquals(Status.FIGHT_GOOD.color, s.led("e2"))
        s.off("e2"); s.step(1000); s.put("e2", 'K'); s.step(1500)
        assertEquals(listOf("Kxe2"), s.dg.game.moves.map { it.san }); assertEquals(0, s.count("fight"))
    }

    @Test fun aCaptureThatMatesIsThrownForToo() {
        // Qxf7 mate.
        val fen = "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4"
        table(fen).let { s -> s.off("h5", "f7"); s.nextRoll = 2; s.step(5000); s.put("f7", 'Q'); s.step(1500); assertEquals(Ev.CHECKMATE, s.dg.ended!!.reason); assertEquals(PieceColor.WHITE, s.dg.ended!!.winner); assertTrue(s.dg.ended!!.mistakes.isEmpty()) }
        table(fen).let { s -> s.off("h5", "f7"); s.nextRoll = 1; s.step(5000); s.board = s.dg.game.position.placement; s.step(1500); assertNull(s.dg.ended); assertEquals(PieceColor.BLACK, s.dg.sideToMove) }
    }

    @Test fun theKingFightsWithFourAndStaysWhereHeWas() {
        val s = table("4k3/p7/8/8/8/8/P3n3/3K4 w - - 0 1"); s.off("d1", "e2"); s.nextRoll = 3; s.step(5000)
        assertEquals(4, s.lastFight!!.need); s.board = s.dg.game.position.placement; s.step(1000)
        assertEquals("d1", s.dg.game.position.kingSquare(PieceColor.WHITE)); assertEquals(PieceColor.BLACK, s.dg.sideToMove)
    }

    @Test fun enPassant() {
        val fen = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2"
        table(fen).let { s -> s.off("e5"); s.step(600); s.put("d6", 'P'); s.nextRoll = 4; s.step(5500)
            assertEquals("fight_land_passant", s.dg.noteFor(PieceColor.WHITE, s.time)!!.key); assertEquals("this one goes", setOf(Status.SETUP_WRONG.color), s.lit("d5")); s.off("d5"); s.step(1500); assertEquals(listOf("exd6"), s.dg.game.moves.map { it.san }) }
        table(fen).let { s -> s.off("e5", "d5"); s.nextRoll = 3; s.step(5000); assertEquals(4, s.lastFight!!.need); s.board = BoardFen.boardOnly(fen); s.step(1000)
            s.off("e8"); s.step(600); s.put("e7", 'k'); s.step(1500); assertEquals(2, s.dg.game.moves.size); assertTrue(s.dg.game.position.legalMoves.none { it.captured != null }) }
    }

    @Test fun promotion() {
        val fen = "1n2k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        table(fen).let { s -> s.off("a7", "b8"); s.nextRoll = 20; s.step(5000); assertEquals("fight_land_promote", s.dg.noteFor(PieceColor.WHITE, s.time)!!.key); assertEquals(1, s.count(Ev.CRIT))
            s.put("b8", 'N'); s.step(1500); assertEquals(listOf("axb8=N"), s.dg.game.moves.map { it.san }) }
        table(fen).let { s -> s.off("a7", "b8"); s.nextRoll = 5; s.step(5000); assertEquals(6, s.lastFight!!.need); s.board = BoardFen.boardOnly(fen); s.step(1000); assertEquals("P", "" + s.dg.game.position.board[BoardFen.index("a7")]) }
    }

    @Test fun noTakeBackPastAThrow() {
        for (roll in listOf(1, 20)) {
            val s = table(open); s.off("e4", "d5"); s.nextRoll = roll; s.step(5000)
            assertTrue(s.dg.thrown(1)); s.dg.takeBackButton(1); s.step(400); assertEquals(0, s.count(Ev.TAKEBACK))
            s.board = (if (roll == 20) s.dg.game.landing!!.placementAfter else s.dg.game.position.placement); s.step(1500)
            assertEquals(1, s.dg.game.moves.size); s.dg.takeBackButton(1); s.step(400); assertEquals(1, s.dg.game.moves.size)
            s.off("g8"); s.step(600); s.put("f6", 'n'); s.step(1500); assertFalse("a quiet move after it can go back", s.dg.thrown(1)); assertTrue(s.dg.thrown(2))
            s.dg.takeBackButton(2); assertEquals("not half of it either", 2, s.dg.game.moves.size)
            s.dg.takeBackButton(1); assertEquals(1, s.dg.game.moves.size); s.dg.takeBackButton(1); assertEquals(1, s.dg.game.moves.size)
        }
    }

    @Test fun closingTheAppGivesNoNewThrow() {
        for (two in listOf(true, false)) {
            val set = setup(two)
            // Won, not yet made on the board.
            val s = table(open, set); s.off("e4", "d5"); s.nextRoll = 15; s.step(5000)
            val state = s.dg.saveState(); val fen = s.dg.game.position.fen; val held = s.board
            val b = Sim(set, dull, 5, latency = 100); b.dg.game.newGame(fen); b.dg.restore(org.json.JSONObject(state.toString())); b.board = held; b.step(2500)
            assertEquals("e4d5", b.dg.game.landing!!.uci); assertNotNull(b.dg.noteFor(PieceColor.WHITE, b.time)); b.put("d5", 'P'); b.step(1500)
            assertEquals(listOf("exd5"), b.dg.game.moves.map { it.san }); assertEquals(0, b.count("fight")); assertEquals("p", b.dg.taken(PieceColor.WHITE).pieces)
            // Missed: the turn has passed, whatever the board looks like.
            val m = table(open, set); m.off("e4", "d5"); m.nextRoll = 2; m.step(5000)
            val c = Sim(set, wants("d5e4"), 5, latency = 100); c.dg.game.newGame(m.dg.game.position.fen); c.dg.restore(m.dg.saveState()); c.board = m.board; c.step(3000)
            assertEquals(OtbPhase.SETUP, c.dg.game.phase); c.board = BoardFen.boardOnly(open); c.step(2000); assertEquals(PieceColor.BLACK, c.dg.sideToMove); assertEquals("", c.dg.taken(PieceColor.WHITE).pieces)
        }
    }

    @Test fun maiasFights() {
        val set = setup(two = false, side = Side.BLACK)
        table(open, set, wants("e4d5"), 10).let { s -> s.step(1000); assertNotNull(s.dg.fight); assertEquals("throw_bot_fight", s.rollTitles.last())
            s.step(4500); assertEquals("bot_move_takes", s.dg.status.key); assertEquals("take it off first", setOf(Status.TAKE.color), s.lit("d5"))
            s.off("d5"); s.step(600); s.off("e4"); s.step(600); s.put("d5", 'P'); s.step(1500); assertEquals(listOf("exd5"), s.dg.game.moves.map { it.san }); assertEquals(PieceColor.BLACK, s.dg.sideToMove) }
        table(open, set, wants("e4d5"), 1).let { s -> s.step(4500)
            assertEquals("fight_bot_miss", s.dg.noteFor(PieceColor.BLACK, s.time)!!.key); assertEquals(PieceColor.BLACK, s.dg.sideToMove); assertNull(s.dg.backFrom); assertTrue(s.dg.marks.isEmpty()) }
    }

    /** Maia missed as the side that then waits for a person; a person's miss gives Maia the move at once. */
    @Test fun afterYourMissMaiaMoves() {
        val s = table(open, setup(two = false), wants("g8f6")); s.off("e4", "d5"); s.nextRoll = 1; s.step(5000); s.board = BoardFen.boardOnly(open); s.step(3000)
        assertEquals("bot_move", s.dg.status.key); s.off("g8"); s.step(600); s.put("f6", 'n'); s.step(1500); assertEquals(PieceColor.WHITE, s.dg.sideToMove)
    }

    @Test fun theClockStandsStillDuringAFight() {
        val s = table(open, setup(clock = true)); val w = s.dg.clockMs.getValue(PieceColor.WHITE)
        s.off("e4", "d5"); s.step(1000); val from = s.dg.clockMs.getValue(PieceColor.WHITE); assertTrue(from < w); s.nextRoll = null; s.step(400)
        s.lookMs = 1; val b = s.dg.clockMs.getValue(PieceColor.BLACK); s.step(8000)
        assertTrue(from - s.dg.clockMs.getValue(PieceColor.WHITE) <= 400); assertEquals(b, s.dg.clockMs.getValue(PieceColor.BLACK))
        s.board = s.dg.game.landing?.placementAfter ?: BoardFen.boardOnly(open); s.step(3000); assertTrue(s.dg.clockMs.getValue(PieceColor.BLACK) < b)
    }

    @Test fun aSlideThatStoppedHalfwayIsStillFought() {
        for (two in listOf(true, false)) {
            val s = table("4k3/r7/8/8/8/8/8/R3K3 w - - 0 1", setup(two), wants("e8d8")); s.off("a1"); s.step(400); s.put("a5", 'R'); s.step(1200); assertEquals(1, s.dg.game.moves.size)
            s.off("a5", "a7"); s.put("a7", 'R'); s.nextRoll = 1; s.step(6000)
            assertEquals(1, s.count("fight_miss")); assertEquals(1, s.dg.game.moves.size); assertTrue(s.dg.game.moves[0].missed); assertEquals(PieceColor.BLACK, s.dg.sideToMove)
        }
    }

    @Test fun resignAndDrawInTheMiddle() {
        for (roll in listOf(1, 20)) { val s = table(open); s.off("e4", "d5"); s.nextRoll = roll; s.step(5000); s.dg.resign(PieceColor.WHITE); assertEquals(PieceColor.BLACK, s.dg.ended!!.winner); s.step(3000) }
        val s = table(open); s.lookMs = 60_000; s.off("e4", "d5"); s.step(1500); s.dg.agreeDraw(); assertNull(s.dg.ended!!.winner); assertNull(s.dg.fight); assertEquals(0, s.rolling); s.step(3000)
    }

    // ---------------------------------------------------------------- Maia's choice

    /** [value] of a position for the side to move, by its placement. */
    private fun choose(fen: String, policy: Map<String, Float>, bonus: Int = 0, value: (ChessPosition) -> Float): Map<String, Int> {
        val pos = ChessPosition.fromFen(fen); val l = policy.entries.sortedByDescending { it.value }.map { pos.move(it.key)!! to it.value }
        val rnd = Random(4); return (1..400).groupingBy { Battle.choose(pos, l, { Battle.need(it.piece, it.captured!!, bonus) }, rnd, value)!!.uci }.eachCount()
    }

    @Test fun maiaTakesAFreePieceAndNotABadGamble() {
        val pos = ChessPosition.fromFen(open)
        fun count(p: ChessPosition) = (0.5f + 0.1f * Tactics.material(p.board, p.sideToMove)).coerceIn(0f, 1f)
        // A pawn for nothing: as often as her level takes it, never talked out of it, and the quiet move stays hers too.
        choose(open, mapOf("g1f3" to 0.7f, "e4d5" to 0.3f), value = ::count).let { assertTrue("$it", it.getValue("e4d5") in 80..160) }
        // The capture looks best to the network, but a miss costs: 0.85 x 0.7 + 0.15 x 0 is far less than a sure 0.8.
        val risky = choose(open, mapOf("e4d5" to 0.8f, "g1f3" to 0.2f)) { p -> when (p.placement) { pos.play("e4d5").placement -> 0.3f; pos.placement -> 1f; else -> 0.2f } }
        assertEquals(setOf("g1f3"), risky.keys)
        // About as good: by likelihood.
        val even = choose(open, mapOf("g1f3" to 0.75f, "d2d3" to 0.25f)) { p -> if (p.placement == pos.play("d2d3").placement) 0.48f else 0.5f }
        assertTrue("$even", even.getValue("g1f3") in 260..340 && even.getValue("d2d3") in 60..140)
    }

    @Test fun inCheckMaiaCountsOnTheHit() {
        // A miss is impossible: its position (White in check, Black to move) may never be asked for.
        val fen = "4k3/8/8/8/8/8/4q3/4K3 w - - 0 1"
        assertEquals(setOf("e1e2"), choose(fen, mapOf("e1e2" to 1f)) { it.legalMoves.size; 0.5f }.keys)
    }

    // ---------------------------------------------------------------- whole games

    /** Many games with every kind of hands: they end, no capture without a throw, no throw in check, turns always alternate. */
    @Test fun wholeGames() {
        var games = 0; var plies = 0; var fights = 0; var misses = 0
        val cards = HashMap<CardType, Int>()
        for (seed in 1..54) {
            val set = NewGame(battleCards = seed % 4 != 1, two = seed % 3 == 0, side = if (seed % 2 == 0) Side.BLACK else Side.WHITE, battle = true, dice = seed % 4 == 1, clock = false, level = 600).build(rules, Random(seed))
            val s = Sim(set, FallbackEngine(Random(seed)), seed, if (seed > 48) Rules() else rules, latency = 50).run(200); val g = s.dg.game; s.played.forEach { (c, k) -> cards[c] = (cards[c] ?: 0) + k }; if (!set.white.help.cards) assertTrue(s.played.isEmpty())
            check(s); games++; plies += g.moves.size; fights += g.moves.count { it.rolled }; misses += g.moves.count { it.missed }
            assertTrue("$seed: ${g.moves.size} ${g.position.fen} board ${s.board} key ${s.dg.status.key} play ${s.dg.inPlay?.card} fight ${s.dg.fight?.move} wolf ${s.dg.wolf} sync ${g.setupDifferences} illegal ${g.illegal} options ${g.options.size} last ${g.lastMove?.move} marks ${s.dg.marks} events ${s.events.takeLast(8).map { it.e.id + it.e.data }}", s.dg.ended != null || g.moves.size >= 200)
        }
        println("$games games, $plies plies, $fights throws, $misses misses, cards $cards"); assertEquals("every card", rules.deck(true, false).toSet(), cards.keys); assertTrue(misses > 0)
    }

    private fun check(s: Sim) {
        val g = s.dg.game; val moves = g.moves
        for ((i, m) in moves.withIndex()) {
            val pos = ChessPosition.fromFen(m.fenBefore)
            val after = ChessPosition.fromFen(m.fenAfter)
            assertEquals(m.fenAfter, after.fen); assertTrue("the side that moved stands in check: ${m.san}", Threats.attackers(after.board, BoardFen.index(after.kingSquare(m.color)!!), m.color.opposite).isEmpty())
            if (m.move.card != null && !(m.move.card == "wolverine")) assertFalse("${m.san} ${m.fenBefore}", after.inCheck)
            if (m.move.captured != null && m.move.card == null && s.dg.setup.dice) assertEquals("${m.san} in ${m.fenBefore}", !pos.inCheck, m.rolled)
            if (i > 0) { assertEquals(moves[i - 1].color.opposite, m.color); if (s.count("board_changed") == 0) assertEquals(moves[i - 1].fenAfter, m.fenBefore) }
            if (m.missed) assertEquals(pos.placement, BoardFen.boardOnly(m.fenAfter))
        }
        if (s.dg.setup.dice) assertEquals(moves.count { it.rolled } + (if (g.landing != null) 1 else 0), s.count("fight_hit") + s.count("fight_miss") - (s.played[CardType.SECOND_CHANCE] ?: 0) - (if (s.dg.chance != null) 1 else 0))
        fun near() = s.events.filter { it.e.id in setOf(Ev.PIECE_KNOCKED, Ev.TAKEBACK, Ev.ILLEGAL_MOVE, Ev.ILLEGAL_IN_CHECK) }.map { x -> "${x.e.id} ply ${x.ply}: " + s.events.filter { it.at in x.at - 9000..x.at }.map { it.e.id + it.e.data } }.toString()
        assertEquals(near(), 0, s.count(Ev.PIECE_KNOCKED)); assertEquals(near(), 0, s.count(Ev.TAKEBACK)); assertEquals(near(), 0, s.count(Ev.ILLEGAL_MOVE) + s.count(Ev.ILLEGAL_IN_CHECK))
        for (id in listOf(Ev.THREAT_SENSE, Ev.BLUNDER_GUARD_FIRE, Ev.EVAL_BIG_DROP, Ev.BLUNDER, Ev.GOOD_MOVE, Ev.MISSION_SHOWN)) assertEquals(id, 0, s.count(id))
    }

    /** With the real network, Battle beside normal chess. Slow, so only when asked (BATTLE_GAMES=n). */
    @Test fun maiaGames() {
        val n = System.getenv("BATTLE_GAMES")?.toInt() ?: return
        val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia.dir")!!, "maia3-5m.onnx"))); val out = StringBuilder()
        // BATTLE_KINDS: cards, plain (Battle without cards), normal; BATTLE_LEVELS: Maia's levels.
        for (kind in (System.getenv("BATTLE_KINDS") ?: "cards").split(',')) for (level in (System.getenv("BATTLE_LEVELS") ?: "600,800").split(',').map { it.toInt() }) {
            val battle = kind != "normal"
            val done = (1..n).map { seed ->
                val s = Sim(NewGame(side = if (seed % 2 == 0) Side.BLACK else Side.WHITE, battle = battle, battleCards = kind == "cards", help = HelpChoice.NONE, bar = EvalMode.OFF, level = level).build(rules), maia, seed, rules = Rules().let { d -> d.copy(positionMaxBattle = System.getenv("POSITIONS")?.toInt() ?: d.positionMaxBattle) }, latency = 100, playElo = 800, sensible = System.getenv("BATTLE_CHILD") == "sensible").run(300)
                if (battle) check(s); s
            }
            val l = done.map { it.dg.game.moves.size }.sorted(); val f = done.map { s -> s.dg.game.moves.count { it.rolled } }; val m = done.map { s -> s.dg.game.moves.count { it.missed } }
            val her = done.count { s -> s.dg.ended?.winner?.let(s.dg::isBot) == true }; val you = done.count { s -> s.dg.ended?.winner?.let { !s.dg.isBot(it) } == true }
            if (kind == "cards") {
                val t = done.sumOf { it.gemTurns }.coerceAtLeast(1); val own = done.sumOf { s -> s.dg.game.moves.count { !s.dg.isBot(it.color) } }.toDouble(); val hers = done.sumOf { s -> s.dg.game.moves.count { s.dg.isBot(it.color) } }.toDouble()
                val by = { bot: Boolean -> done.sumOf { s -> s.events.count { it.e.id == Ev.CARD_PLAY && s.dg.isBot(it.e.side!!) == bot } } }
                val kinds = { bot: Boolean -> CardType.entries.filter { it.battle }.joinToString { c -> "${c.id} ${done.sumOf { s -> s.events.count { it.e.id == Ev.CARD_PLAY && it.e.data["card"] == c.id && s.dg.isBot(it.e.side!!) == bot } }}" } }
                out.append("  player: ${"%.1f".format(by(false) / n.toDouble())} cards a game, one per ${"%.1f".format(own / by(false).coerceAtLeast(1))} own moves (${kinds(false)}); Maia: ${"%.1f".format(by(true) / n.toDouble())}, one per ${"%.1f".format(hers / by(true).coerceAtLeast(1))} (${kinds(true)}); " +
                    "turns with a card to play ${100 - done.sumOf { it.stuckBefore } * 100 / t} %, after a swap ${100 - done.sumOf { it.stuck } * 100 / t} %; gems average ${"%.1f".format(done.sumOf { it.gemSum }.toDouble() / t)}, full ${done.sumOf { it.gemsFull } * 100 / t} % of the turns, empty hand ${done.sumOf { it.gemsNoCard } * 100 / t} %, idle cards 0/1/2+ ${(0..2).map { k -> done.sumOf { it.idleCards[k] } * 100 / t }}, two or more cards in ${done.sumOf { it.turnsWithMore } * 100 / t} %\n")
            }
            out.append("$kind Maia $level: $n games, half moves average ${l.average().toInt()}, median ${l[n / 2]}, longest ${l.last()}; throws ${"%.1f".format(f.average())}, misses average ${"%.1f".format(m.average())}, most ${m.max()}; " +
                "Maia won $her, player $you, unfinished ${done.count { it.dg.ended == null }}; ends ${done.groupingBy { it.dg.ended?.reason ?: "open" }.eachCount()}; minutes on the board ${"%.0f".format(done.map { it.time / 60000.0 }.average())}\n")
            File("build/battle-games.txt").writeText(out.toString())
        }
        println(out)
    }
}
