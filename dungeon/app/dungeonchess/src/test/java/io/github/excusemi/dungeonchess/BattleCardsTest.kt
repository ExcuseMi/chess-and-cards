package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The cards of Battle (dungeon/BUILD-14.md) with the hands at the table; the rules by themselves are in chesscore. */
class BattleCardsTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val dull = FallbackEngine(Random(1))
    private fun wants(vararg uci: String) = object : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val m = position.legalMoves.filter { it.uci in uci }.ifEmpty { return dull.analyze(position, elo, oppoElo) }
            return Analysis(m.map { it to 1f / m.size }, floatArrayOf(0.3f, 0.4f, 0.3f))
        }
    }
    /** Counts the pieces, and what the side to move can win at once. */
    private val counts = object : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val b = position.board; val own = position.sideToMove
            val v = b.filter { it != ' ' }.sumOf { p -> Tactics.value(p) * if (io.github.excusemi.evo.chesscore.pieceColor(p) == own) 1 else -1 } +
                0.8 * ((0 until 64).filter { b[it] != ' ' && io.github.excusemi.evo.chesscore.pieceColor(b[it]) != own && b[it].lowercaseChar() != 'k' }.maxOfOrNull { Tactics.exchange(b, it, own) } ?: 0)
            val e = 1 / (1 + Math.exp(-v / 4.0)).toFloat()
            return Analysis(dull.analyze(position, elo, oppoElo).moves, floatArrayOf(1 - e, 0f, e))
        }
    }
    private fun setup(two: Boolean = true, side: Side = Side.WHITE, level: Int = 1400) = NewGame(two = two, side = side, battle = true, clock = false, level = level).build(Rules(), Random(1))
    private fun table(fen: String, vararg hand: CardType, s: GameSetup = setup(), engine: Engine = dull, to: PieceColor = W): Sim =
        Sim(s, engine, 3, latency = 100).also { it.dg.game.newGame(fen); it.board = BoardFen.boardOnly(fen); if (s[to == W].kind == PlayerKind.HUMAN) { it.step(1500); it.dg.hands.getValue(to).restore(hand.toList(), 5) } }
    private fun Sim.off(vararg sq: String) { for (q in sq) board = without(board, q) }
    private fun Sim.put(sq: String, p: Char) { val b = BoardFen.expand(board)!!; b[BoardFen.index(sq)] = p; board = BoardFen.compress(b) }
    private fun Sim.go(from: String, to: String, p: Char) { off(from); step(600); put(to, p); step(1600) }
    private fun Sim.led(sq: String): Int = dg.frame(time).colors[BoardFen.index(sq)]
    private fun Sim.hand(c: PieceColor = W) = dg.hands.getValue(c).let { it.cards.map { k -> k } to it.mana }
    private fun Sim.play(card: CardType, c: PieceColor = W): Boolean = dg.playCard(c, dg.hands.getValue(c).cards.indexOf(card)).also { step(600) }
    private fun Sim.wear(sq: String) { assertTrue(play(CardType.ARMOUR)); val p = BoardFen.expand(board)!![BoardFen.index(sq)]; off(sq); step(800); put(sq, p); step(1000) }
    private fun Sim.key(c: PieceColor = W) = dg.noteFor(c, time)?.key
    private val open = "rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"

    // ---------------------------------------------------------------- Armour

    @Test fun armourMakesAPieceHarderToHit() {
        val s = table(open, CardType.ARMOUR); assertTrue(s.play(CardType.ARMOUR)); assertEquals("use_armour", s.key())
        assertEquals(Status.LEGAL.color, s.led("b1")); assertEquals("not the king", 0, s.led("e1"))
        s.off("e1"); s.step(800); assertEquals("use_armour_king", s.key()); s.put("e1", 'K'); s.step(800); assertTrue(s.dg.armour().isEmpty())
        s.off("e4"); s.step(800); assertEquals("use_armour_back", s.key()); assertEquals(Status.ARMOUR.color, s.led("e4")); s.put("e4", 'P'); s.step(1000)
        assertEquals(mapOf("e4" to 3), s.dg.armour()); assertEquals("armour_on", s.key()); assertEquals(0, s.dg.game.moves.size); assertNull(s.dg.inPlay)
        assertEquals("steady", setOf(Status.ARMOUR.color), (0 until 10).map { s.step(200); s.led("e4") }.toSet()); assertEquals(3, s.hand().second)
        s.go("g1", "f3", 'N')
        s.off("d5", "e4"); s.next += 6; s.step(5000)
        assertEquals(15, s.lastFight!!.need); assertEquals(1, s.lastFight!!.armour); assertEquals("fight_miss", s.lastOutcome!!.key)
    }

    @Test fun armourEndsAtTheThirdTurn() {
        val s = table(open, CardType.ARMOUR); s.wear("a2")
        for ((i, m) in listOf("g1f3" to 'N', "g8f6" to 'n', "f3g1" to 'N', "f6g8" to 'n', "g1f3" to 'N').withIndex()) { s.go(m.first.take(2), m.first.drop(2), m.second); assertEquals("after ${i + 1}", mapOf("a2" to 3 - (i + 1) / 2), s.dg.armour()) }
        s.go("g8", "f6", 'n'); assertTrue(s.dg.armour().isEmpty()); assertEquals(0, s.led("a2"))
    }

    @Test fun armourFollowsItsPiece() {
        // A double step, and then taken in passing.
        table("4k3/8/8/8/4p3/8/3P4/4K3 w - - 0 1", CardType.ARMOUR).let { s -> s.wear("d2"); s.go("d2", "d4", 'P'); assertEquals(setOf("d4"), s.dg.armour().keys)
            s.off("e4", "d4"); s.next += 6; s.step(5000); assertEquals(15, s.lastFight!!.need); assertTrue(s.lastFight!!.move.enPassant); s.put("e4", 'p'); s.step(600); s.put("d4", 'P'); s.step(1500); assertEquals("missed: it stays", setOf("d4"), s.dg.armour().keys) }
        // Castling: the rook takes it along.
        table("4k3/p7/8/8/8/8/8/4K2R w K - 0 1", CardType.ARMOUR).let { s -> s.wear("h1"); s.off("e1"); s.step(600); s.put("g1", 'K'); s.step(600); s.off("h1"); s.step(600); s.put("f1", 'R'); s.step(2000)
            assertEquals(listOf("O-O"), s.dg.game.moves.map { it.san }); assertEquals(setOf("f1"), s.dg.armour().keys)
            s.dg.takeBackButton(1); s.step(300); assertTrue("a quiet move goes back, the armour goes home", s.dg.armour().isEmpty()); assertTrue(CardType.ARMOUR in s.hand().first) }
        // A pawn that becomes a queen keeps it.
        table("8/P5k1/8/8/8/8/8/4K3 w - - 0 1", CardType.ARMOUR).let { s -> s.wear("a7"); s.off("a7"); s.step(600); s.put("a8", 'Q'); s.step(2000); assertEquals(setOf("a8"), s.dg.armour().keys) }
        // Taken: gone.
        table(open, CardType.ARMOUR).let { s -> s.wear("e4"); s.go("g1", "f3", 'N'); s.off("d5", "e4"); s.next += 20; s.step(5000); s.put("e4", 'p'); s.step(1500); assertTrue(s.dg.armour().isEmpty()) }
    }

    @Test fun armourCanBePutBackInTheHandAndIsNeverPlayedTwice() {
        val s = table(open, CardType.ARMOUR, CardType.HASTE); val was = s.hand(); s.play(CardType.ARMOUR); assertFalse("one at a time", s.dg.playCard(W, 0))
        assertTrue(s.dg.cancelCard()); s.step(400); assertEquals(was, s.hand()); assertNull(s.dg.inPlay)
        s.wear("d2"); assertFalse(s.dg.cancelCard())
        // Undo gives the card and its gems back, once.
        s.go("g1", "f3", 'N'); s.dg.takeBackButton(1); s.step(600); assertEquals(0, s.dg.game.moves.size); s.dg.takeBackButton(1); assertTrue(s.dg.armour().isEmpty())
        s.board = BoardFen.boardOnly(open); s.step(1500); assertEquals(was.first.toSet(), s.hand().first.toSet()); assertEquals(minOf(5, was.second + 1), s.hand().second)
    }

    // ---------------------------------------------------------------- Haste

    @Test fun hasteIsTheMove() {
        val s = table(open, CardType.HASTE); assertTrue(s.play(CardType.HASTE)); assertEquals("use_haste", s.key()); assertEquals(Status.LEGAL.color, s.led("g1")); assertEquals(0, s.led("d1"))
        // A normal move does not count now.
        s.off("d2"); s.step(600); s.put("d3", 'P'); s.step(1500); assertEquals(0, s.dg.game.moves.size); s.off("d3"); s.step(400); s.put("d2", 'P'); s.step(1000)
        s.go("g1", "g5", 'N'); assertEquals(listOf("Ng1-g5"), s.dg.game.moves.map { it.san }); assertEquals(B, s.dg.sideToMove); assertTrue(s.dg.thrown(1)); s.dg.takeBackButton(1); assertEquals(1, s.dg.game.moves.size)
        assertTrue(s.dg.game.options.none { it.card != null }); assertNull(s.dg.inPlay)
    }

    // ---------------------------------------------------------------- Resurrect

    private val poor = "rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/R1BQKB1R w KQkq - 0 9"
    @Test fun resurrectAndThenTheDoubleStep() {
        val s = table(poor, CardType.RESURRECT); s.step(600); assertTrue(s.play(CardType.RESURRECT)); assertEquals("use_resurrect", s.key())
        assertEquals(setOf(Status.RAISE.color), (0 until 10).map { s.step(200); s.led("e2") }.toSet()); assertTrue(s.dg.active(s.time).any { it.status == Status.RAISE && "b1" in it.squares })
        s.put("e2", 'P'); s.step(1600); assertEquals(listOf("P@e2"), s.dg.game.moves.map { it.san }); assertEquals(B, s.dg.sideToMove)
        s.go("a7", "a6", 'p'); s.go("e2", "e4", 'P'); assertEquals(listOf("P@e2", "a6", "e4"), s.dg.game.moves.map { it.san }); assertEquals("no pawn left to come back", "nn", s.dg.taken(B).pieces); assertEquals("a pawn costs one", 4, minOf(4, s.hand().second))
    }
    @Test fun resurrectOnlyWhenBehind() {
        val s = table(open, CardType.RESURRECT); s.step(600); assertFalse(s.play(CardType.RESURRECT)); assertEquals("no_use_resurrect", s.key()); assertEquals(5, s.hand().second)
    }

    /** Putting the pieces back before the throw and lifting them again gives the same numbers. */
    @Test fun callingOffGivesNoOtherNumbers() {
        val s = table(open, s = setup().copy(dice = true)).also { it.lookMs = 9000 }; s.dg.hands.getValue(W).restore(emptyList(), 0); s.next += listOf(7, 13); s.off("e4", "d5"); s.step(1500); assertEquals(listOf(7), s.dg.fight!!.rolls)
        s.put("d5", 'p'); s.step(600); s.put("e4", 'P'); s.step(900); assertNull(s.dg.fight); s.off("e4", "d5"); s.step(1500); assertEquals(listOf(7), s.dg.fight!!.rolls)
    }

    // ---------------------------------------------------------------- Second chance

    private val lost = "rnbqkbnr/pppp1ppp/8/4p3/8/8/PPPPPPPP/R1BQKBNR b KQkq - 0 3"
    /** White's knight on f3 has just been taken by the bishop on g4. */
    private fun robbed(vararg hand: CardType, s: GameSetup = setup()): Sim { val f = "rn1qkbnr/ppp1pppp/3p4/8/4P1b1/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 3"
        return table(f, s = s).also { it.off("f3", "g4"); it.step(600); it.put("f3", 'b'); it.step(2000); it.dg.hands.getValue(W).restore(hand.toList(), 5) } }
    @Test fun secondChanceBringsAPieceBack() {
        for (roll in listOf(8, 9)) {
            val s = robbed(CardType.SECOND_CHANCE); assertEquals(W, s.dg.sideToMove); assertEquals("n", s.dg.taken(B).pieces); s.next += roll; assertTrue(s.play(CardType.SECOND_CHANCE)); s.step(6000)
            assertEquals(9, s.lastFight!!.need); assertEquals(3, s.hand().second); assertEquals(W, s.dg.sideToMove); assertEquals(1, s.dg.game.moves.size)
            if (roll == 9) { assertEquals("second_back", s.key()); assertEquals("second_back", s.dg.status?.key); assertEquals(setOf("g1"), s.dg.game.setupDifferences); s.put("g1", 'N'); s.step(1500); assertEquals("", s.dg.taken(B).pieces) } else assertEquals("n", s.dg.taken(B).pieces)
            s.go("d2", "d4", 'P'); assertEquals(2, s.dg.game.moves.size); assertEquals(B, s.dg.sideToMove)
        }
        val s = table(open, CardType.SECOND_CHANCE); assertFalse("nothing was taken", s.play(CardType.SECOND_CHANCE)); assertEquals("no_use_second_chance", s.key())
    }

    // ---------------------------------------------------------------- the new cards

    private fun Sim.sync() { board = dg.game.position.placement; step(1600) }
    private fun Sim.at(sq: String) = dg.game.position.board[BoardFen.index(sq)]
    @Test fun aNormalCaptureJustWorks() { val s = table(open); s.off("e4", "d5"); s.step(400); s.put("d5", 'P'); s.step(1600); assertEquals(listOf("exd5"), s.dg.game.moves.map { it.san }); assertEquals(0, s.rolls.values.sum()) }
    @Test fun aNormalCaptureOfArmourNeedsFifteen() {
        val s = table(open, CardType.ARMOUR); s.wear("e4"); s.go("g1", "f3", 'N'); s.off("d5", "e4"); s.next += 15; s.step(5000); assertEquals("fight_hit", s.lastOutcome!!.key); s.put("e4", 'p'); s.step(1500); assertEquals('p', s.at("e4"))
    }

    private val pairs = "3rk3/8/8/8/8/8/8/R3K3 w - - 0 1"
    @Test fun duel() {
        // You throw first, then the other: 8+2 and 10 is a draw.
        for ((mine, end) in listOf(9 to "hit", 8 to "tie", 7 to "miss")) {
            val s = table(pairs, CardType.DUEL); assertTrue(s.play(CardType.DUEL)); assertEquals("use_duel", s.key()); s.next += listOf(mine, 10); s.off("a1", "d8"); s.step(10000)
            assertEquals(10, s.lastFight!!.duel); assertEquals("both throw their own, the challenger first", listOf(W, B), s.duelThrows); assertEquals(mapOf("hit" to "duel_you_win", "tie" to "duel_tie", "miss" to "duel_you_lose")[end], s.duelEnds[0].key); s.sync()
            assertEquals(1, s.dg.game.moves.size); assertEquals(B, s.dg.sideToMove); assertEquals(3, s.hand().second); assertNull(s.dg.inPlay)
            assertEquals(end, if (s.at("d8") == ' ') "hit" else if (s.at("a1") == ' ') "miss" else "tie"); assertEquals("nobody walks", if (end == "miss") ' ' else 'R', s.at("a1"))
            s.go("e8", "e7", 'k'); assertEquals(2, s.dg.game.moves.size)
        }
    }
    /** All 400 throws, armour on neither, one or both: the highest total wins. Up to 0.7.1 the needed number was cut to 1 to 20, which went wrong with armour on the challenged piece only. */
    @Test fun duelComparesTheTotals() {
        val wrong = mutableListOf<String>()
        for (a in listOf(false, true)) for (b in listOf(false, true)) for (x in 1..20) for (y in 1..20) {
            val mine = listOfNotNull(2, 3.takeIf { a }); val f = Fight(ChessPosition.fromFen(pairs).let { io.github.excusemi.evo.chesscore.BattleCards.options("duel", it, emptyMap()).first() }, 0, 0, listOf(x), false, y, mine, listOfNotNull(3.takeIf { b }))
            val l = x + 2 + (if (a) 3 else 0); val r = y + (if (b) 3 else 0); assertEquals(l > r, f.hit); assertEquals(l == r, f.tie)
            val need = (y - 2 + 1 + (if (b) 3 else 0) - (if (a) 3 else 0)).coerceIn(1, 20); if ((x >= need) != f.hit || (x == need - 1) != f.tie) wrong += "$x-$y $a $b"
        }
        assertEquals(listOf("19-19 false true", "19-20 false true", "20-19 false true", "20-20 false true"), wrong.sorted())
    }
    @Test fun duelIsNotForKings() { val s = table("4k3/p7/8/8/8/8/8/N3K3 w - - 0 1", CardType.DUEL); assertFalse(s.play(CardType.DUEL)); assertEquals("no_use_duel", s.key()) }

    @Test fun oneMoveCards() {
        table(open.replace("3p4/4P3", "4p3/4P3"), CardType.SPEAR).let { s -> assertTrue(s.play(CardType.SPEAR)); s.off("e4", "e5"); s.step(500); s.put("e5", 'P'); s.step(1600); assertEquals('P', s.at("e5")); assertEquals(1, s.dg.game.moves.size); assertEquals(4, s.hand().second); assertEquals(0, s.rolls.values.sum()) }
        table(open, CardType.PEGASUS).let { s -> assertTrue(s.play(CardType.PEGASUS)); s.go("b1", "c4", 'N'); assertEquals('N', s.at("c4")); assertEquals(B, s.dg.sideToMove) }
        table(open, CardType.TELEPORT).let { s -> assertTrue(s.play(CardType.TELEPORT)); s.go("h1", "h3", 'R'); assertEquals('R', s.at("h3")); assertEquals(B, s.dg.sideToMove); assertFalse("no castling with it any more", s.dg.game.position.fen.contains("K")  && s.dg.game.position.fen.split(' ')[2].contains('K')) }
        table(open, CardType.BUNNY_HOP).let { s -> assertTrue(s.play(CardType.BUNNY_HOP)); s.go("a1", "a3", 'R'); assertEquals('R', s.at("a3")) }
    }
    @Test fun cardsBeforeTheMove() {
        table("4k3/8/8/8/8/8/P7/N3K3 w - - 0 1", CardType.RESCUE).let { s -> assertTrue(s.play(CardType.RESCUE)); s.go("a1", "d2", 'N'); assertEquals('N', s.at("d2")); assertEquals("her own move is left", W, s.dg.sideToMove); assertEquals(0, s.dg.game.moves.size); assertNull(s.dg.inPlay)
            s.go("a2", "a4", 'P'); assertEquals(1, s.dg.game.moves.size); assertTrue("no way back past it", s.dg.thrown(2)) }
        table("4k3/8/8/4p3/4R3/8/8/4K3 w - - 0 1", CardType.RAM).let { s -> assertTrue(s.play(CardType.RAM)); s.off("e4", "e5"); s.step(600); s.put("e6", 'p'); s.step(400); s.put("e5", 'R'); s.step(1600); assertEquals('R', s.at("e5")); assertEquals('p', s.at("e6")); assertEquals(W, s.dg.sideToMove); assertEquals(0, s.count(Ev.ILLEGAL_MOVE)) }
        table("3rk3/8/8/8/8/8/3N4/3QK3 w - - 0 1", CardType.BODYGUARD).let { s -> assertTrue(s.play(CardType.BODYGUARD)); run { val m = s.dg.game.options.first(); s.step(500); assertEquals("in danger", Colors.HANGING, s.led(m.to)); assertEquals("the guard", Status.LEGAL.color, s.led(m.from))
            s.off(m.from, m.to); s.step(600); assertEquals("both squares, both in the hand", listOf(Status.LEGAL.color, Status.LEGAL.color), listOf(s.led(m.from), s.led(m.to))); s.board = m.placementAfter; s.step(1600); assertEquals(m.placementAfter, s.dg.game.position.placement); assertEquals(W, s.dg.sideToMove) } }
    }
    @Test fun hawkStaysWhereItIs() {
        for (roll in listOf(19, 2)) { val s = table(open, CardType.HAWK); assertTrue(s.play(CardType.HAWK)); s.next += roll; s.off("e4", "d5"); s.step(6000); s.sync()
            assertEquals('P', s.at("e4")); assertEquals(if (roll == 19) ' ' else 'p', s.at("d5")); assertEquals(1, s.dg.game.moves.size); assertEquals(B, s.dg.sideToMove); assertEquals(2, s.hand().second); assertEquals(if (roll == 19) "p" else "", s.dg.taken(W).pieces) }
    }
    private val feast = "6k1/8/8/8/R2p3p/8/8/4K3 w - - 0 1"
    @Test fun wolverineBitesTwice() {
        for (how in listOf("hit", "miss", "stop")) {
            val s = table(feast, CardType.WOLVERINE); assertTrue(s.play(CardType.WOLVERINE)); s.off("a4", "d4"); s.step(500); s.put("d4", 'R'); s.step(1600)
            assertEquals("d4", s.dg.wolf); assertEquals(W, s.dg.biting); assertEquals("use_wolverine_again", s.key()); assertEquals(0, s.dg.game.moves.size)
            if (how == "stop") { assertTrue(s.dg.cancelCard()); s.step(1000) } else { s.next += if (how == "hit") 20 else 2; s.off("d4", "h4"); s.step(6000); if (how == "hit") s.put("h4", 'R') else { s.put("d4", 'R'); s.put("h4", 'p') }; s.step(1800) }
            assertEquals(how, 1, s.dg.game.moves.size); assertEquals(how, B, s.dg.sideToMove); assertNull(s.dg.wolf); assertEquals(if (how == "hit") 'R' else 'p', s.at("h4")); assertEquals(if (how == "hit") 8 else 7, s.dg.taken(W).pieces.count { it == 'p' }); assertEquals(1, s.hand().second)
            s.go("g8", "g7", 'k'); assertEquals(2, s.dg.game.moves.size)
        }
    }
    /** Tapped at once after the other's move, before anything is worked out (the owner's Wolverine, 27 December): no option, so nothing is paid and the reason is said. */
    @Test fun aCardWithoutAnOptionStaysInTheHand() {
        val all = CardType.entries.filter { it.battle && (FULL_BATTLE.cardWeights[it] ?: 0) > 0 }; assertTrue(all.size >= 15); val bad = ArrayList<String>()
        fun late(s: Sim, card: CardType, what: String) { val had = s.hand(); val yes = s.dg.playCard(W, had.first.indexOf(card)); val said = s.key(); s.step(400)
            if (yes || s.hand() != had || said?.startsWith("no_use_") != true || s.dg.inPlay != null || s.dg.sideToMove != W) bad += "$what ${card.id}: $yes ${s.hand()} $said" }
        for (card in all) { val s = table(if (card == CardType.FREEZE) "4k3/8/8/8/8/8/P7/4K3 b - - 0 1" else "4k3/7p/8/8/8/8/8/4K3 b - - 0 1", card); s.checkMs = 1_000_000
            if (card == CardType.FREEZE) s.go("e8", "e7", 'k') else s.go("h7", "h6", 'p'); late(s, card, "bare") }
        // Nothing worked out at all yet: the very first answer is still on its way.
        for (card in all) { val fen = if (card == CardType.FREEZE) "4k3/8/8/8/8/8/P7/4K3 w - - 0 1" else "4k3/7p/8/8/8/8/8/4K3 w - - 0 1"
            val s = Sim(setup(), dull, 3, latency = 100).also { it.checkMs = 1_000_000; it.dg.game.newGame(fen); it.board = BoardFen.boardOnly(fen); it.step(1500); it.dg.hands.getValue(W).restore(listOf(card), 5) }; late(s, card, "first") }
        // What could be done before his mark can not be done after it.
        for ((card, fen) in listOf(CardType.SPEAR to "4k3/8/8/4p3/4P3/8/8/4K3 b - - 0 1", CardType.BUNNY_HOP to "4k3/8/4p3/4p3/8/8/8/K3R3 b - - 0 1", CardType.PEGASUS to "4k3/8/8/2p5/8/8/8/1N2K3 b - - 0 1")) {
            val s = table(fen, card); s.dg.hands.getValue(B).restore(listOf(CardType.ARMOUR), 5); s.step(500); val sq = BoardFen.square((0 until 64).first { BoardFen.expand(s.board)!![it] == 'p' }.let { if (card == CardType.BUNNY_HOP) it else it })
            s.checkMs = 1_000_000; assertTrue(s.play(CardType.ARMOUR, B)); s.off(sq); s.step(800); s.put(sq, 'p'); s.step(1000); assertEquals(setOf(sq), s.dg.armour().keys); s.go("e8", "f8", 'k'); if (card != CardType.PEGASUS) late(s, card, "marked")
        }
        assertEquals(emptyList<String>(), bad)
    }
    /** The owner's position: only an armoured bishop to take. The card gives two throws. */
    private val goat = "rnbqk1nr/1p1p1ppp/p3p3/6b1/4P2P/6P1/PPP2P2/RN1QKBNR b KQkq - 0 1"
    private fun wolf(): Sim = table(goat, CardType.WOLVERINE).also { s -> s.dg.hands.getValue(B).restore(listOf(CardType.ARMOUR), 5); s.step(500); assertTrue(s.play(CardType.ARMOUR, B)); s.off("g5"); s.step(800); s.put("g5", 'b'); s.step(1000); s.checkMs = 1_000_000; s.go("a6", "a5", 'p'); assertEquals(W, s.dg.sideToMove) }
    @Test fun wolverineHasTwoThrowsAtArmour() {
        for (how in listOf("miss,hit", "miss,miss", "miss,stop", "hit")) {
            val s = wolf(); assertTrue(how, s.play(CardType.WOLVERINE)); assertEquals("use_wolverine", s.key()); assertEquals(Status.LEGAL.color, s.led("h4")); assertEquals("the queen would give check", 0, s.led("d1"))
            s.next += if (how == "hit") 15 else 14; s.off("h4", "g5"); s.step(6000); assertEquals(15, s.lastFight!!.need); assertEquals(1, s.hand().second)
            if (how == "hit") { s.put("g5", 'P'); s.step(2500); assertEquals("nothing left to take: his turn", B, s.dg.sideToMove); assertNull(s.dg.wolf); assertEquals(1, s.dg.taken(W).pieces.count { it == 'b' }); assertTrue(s.dg.armour().isEmpty()) }
            else {
                assertEquals("still my turn", W, s.dg.sideToMove); assertEquals("h4", s.dg.wolf); s.put("h4", 'P'); s.put("g5", 'b'); s.step(1800); assertEquals(W, s.dg.biting); assertEquals("use_wolverine_missed", s.key()); assertEquals(setOf("g5"), s.dg.armour().keys)
                if (how == "miss,stop") { assertTrue(s.dg.cancelCard()); s.step(1000); assertEquals('b', s.at("g5")) }
                else { val hit = how == "miss,hit"; s.next += if (hit) 15 else 14; s.off("h4", "g5"); s.step(6000); assertEquals(15, s.lastFight!!.need); if (hit) s.put("g5", 'P') else { s.put("h4", 'P'); s.put("g5", 'b') }; s.step(2500); assertEquals(if (hit) 'P' else 'b', BoardFen.expand(s.dg.game.position.placement)!![BoardFen.index("g5")]) }
            }
            assertEquals(how, B, s.dg.sideToMove); assertNull(s.dg.wolf); assertNull(s.dg.inPlay); assertEquals(how, 0, s.count("illegal_move")); assertEquals(1, s.hand().second); assertFalse(CardType.WOLVERINE in s.hand().first)
            s.go("b7", "b6", 'p'); assertEquals(how, W, s.dg.sideToMove)
        }
    }
    @Test fun wolverineAtArmourAndClosed() {
        val set = setup()
        // During the first throw: the same number. After the miss: still one try.
        for (roll in listOf(3, 18)) wolf().let { s -> s.keeps = true; s.play(CardType.WOLVERINE); s.next += roll; s.off("h4", "g5"); s.step(2600); assertNotNull(s.dg.fight); val b = reopen(s, set, s.kept!!); b.next.clear(); b.step(7000); assertEquals(listOf(roll), b.lastFight!!.rolls)
            if (roll == 3) { b.put("h4", 'P'); b.put("g5", 'b'); b.step(2000); assertEquals(W, b.dg.biting) } else { b.put("g5", 'P'); b.step(2500); assertEquals(B, b.dg.sideToMove) } }
        wolf().let { s -> s.keeps = true; s.play(CardType.WOLVERINE); s.next += 3; s.off("h4", "g5"); s.step(6000); s.put("h4", 'P'); s.put("g5", 'b'); s.step(1800)
            val b = reopen(s, set, s.kept!!); b.step(2500); assertEquals(W, b.dg.biting); assertEquals(setOf("g5"), b.dg.armour().keys); b.next.clear(); b.next += 16; b.off("h4", "g5"); b.step(6000); b.put("g5", 'P'); b.step(2500); assertEquals(B, b.dg.sideToMove); assertEquals('P', b.at("g5")) }
    }
    @Test fun porcupineTakesTheTakerAlong() {
        val s = table(open, CardType.PORCUPINE); assertTrue(s.play(CardType.PORCUPINE)); s.off("e4"); s.step(800); s.put("e4", 'P'); s.step(1000); assertEquals("porcupine_on", s.key()); assertEquals(Status.PORCUPINE.color, s.led("e4"))
        s.go("g1", "f3", 'N'); s.off("d5"); s.step(800); assertEquals("the taker sees the spikes", Status.PORCUPINE.color, s.led("e4")); s.off("e4"); s.step(600); s.put("e4", 'p'); s.step(1500)
        assertEquals("both read what to do, with the square: there are more pawns", "porcupine_hit_at", s.dg.status.key); s.sync(); s.step(500); assertNotEquals("done, so gone", "porcupine_hit_at", s.dg.status.key); assertEquals(' ', s.at("e4")); assertEquals(' ', s.at("d5")); assertEquals(2, s.dg.game.moves.size); assertEquals("p", s.dg.taken(W).pieces); assertEquals("p", s.dg.taken(B).pieces)
        // Until the next own turn only.
        val u = table(open, CardType.PORCUPINE); u.play(CardType.PORCUPINE); u.off("e4"); u.step(800); u.put("e4", 'P'); u.step(1000); u.go("g1", "f3", 'N'); u.go("g8", "f6", 'n'); assertTrue(u.dg.armour().isEmpty())
    }
    /** The piece that is taken goes up first: as good as the other way round, with or without a card on it. */
    @Test fun theTakenPieceUpFirst() {
        for (c in listOf(CardType.PORCUPINE, CardType.NINE_LIVES)) for (wait in listOf(400L, 1300L, 2500L)) {
            val s = table(open.replace("PPPPRNBQKBNR", ""), c); s.play(c); s.off("e4"); s.step(800); s.put("e4", 'P'); s.step(1000); s.go("g1", "f3", 'N')
            s.off("e4"); s.step(wait); s.off("d5"); s.step(wait); s.put("e4", 'p'); s.step(1500); assertEquals("$c $wait", 0, s.count("illegal_move")); assertEquals("$c $wait", 2, s.dg.game.moves.size)
        }
    }
    @Test fun nineLivesGoesHome() {
        val s = table(open.replace("PPPPRNBQKBNR", ""), CardType.NINE_LIVES); s.play(CardType.NINE_LIVES); s.off("e4"); s.step(800); s.put("e4", 'P'); s.step(1000); assertEquals("nine_lives_on", s.key())
        s.go("g1", "f3", 'N'); s.off("d5"); s.step(800); assertEquals(Status.NINE_LIVES.color, s.led("e4")); s.off("e4"); s.step(600); s.put("e4", 'p'); s.step(1500); assertEquals("nine_lives_hit", s.dg.status.key)
        val seen = HashSet<Int>(); repeat(12) { s.step(100); seen += s.led("e2") }; assertFalse("an empty square never blinks", 0 in seen); assertTrue("white: a white piece comes back", Status.BACK_WHITE.color in seen); s.sync(); assertEquals('P', s.at("e2")); assertEquals('p', s.at("e4")); assertEquals("", s.dg.taken(B).pieces); assertTrue(s.dg.armour().isEmpty())
    }
    @Test fun freezeHoldsAPiece() {
        val s = table(open, CardType.FREEZE, CardType.ARMOUR); assertTrue(s.play(CardType.FREEZE)); s.off("d5"); s.step(800); s.put("d5", 'p'); s.step(1000); assertEquals("freeze_on", s.key()); assertFalse("alone in its turn", s.play(CardType.ARMOUR)); assertEquals("no_use_freeze_alone", s.key())
        s.go("g1", "f3", 'N'); assertEquals(Status.FREEZE.color, s.led("d5")); assertTrue(s.dg.game.options.none { it.from == "d5" }); assertTrue(s.dg.game.options.isNotEmpty())
        s.off("d5"); s.step(1500); assertEquals("frozen_lift", s.key(B)); s.put("d5", 'p'); s.step(1000)
        s.go("g8", "f6", 'n'); s.go("b1", "c3", 'N'); assertTrue("one turn only", s.dg.game.options.any { it.from == "d5" })
    }
    @Test fun dragonBurnsOneWithoutAThrow() {
        val s = table(open, CardType.FIRE_DRAGON); s.dg.hands.getValue(B).restore(listOf(CardType.HAWK, CardType.RAM, CardType.DUEL), 2); assertTrue(s.play(CardType.FIRE_DRAGON)); s.step(12_000)
        assertEquals(2, s.hand(B).first.size); assertEquals(0, s.rolls.values.sum()); assertEquals(W, s.dg.sideToMove)
    }

    // ---------------------------------------------------------------- closing the app

    private fun reopen(s: Sim, set: GameSetup, state: org.json.JSONObject) = Sim(set, dull, 5, latency = 100).also { it.dg.game.newGame(s.dg.game.position.fen); it.dg.restore(org.json.JSONObject(state.toString())); it.board = s.board; it.next += 20 }

    @Test fun theOnlyPieceWearsSomethingAlready() {
        val s = table("4k3/8/8/3p4/4N3/8/8/4K3 w - - 0 1", CardType.ARMOUR, CardType.NINE_LIVES); assertTrue(s.play(CardType.ARMOUR)); s.off("e4"); s.step(600); s.put("e4", 'N'); s.step(1500)
        assertEquals("no_use_nine_lives", s.dg.whyNot(W, CardType.NINE_LIVES)?.key)
    }

    @Test fun everyWaitingCardHasItsOwnIcon() {
        val icons = io.github.excusemi.evo.chesscore.Mark.entries.map { m -> Status.valueOf(m.name).icon }
        assertEquals(icons.size, icons.filterNotNull().toSet().size)
        for (i in icons) assertTrue("$i", java.io.File("src/main/res").walk().any { it.nameWithoutExtension == i })
    }

    /** Ram changes the board and is no move: it has to be saved as well, or leaving brings the card and the old board back. */
    @Test fun leavingAfterRamKeepsTheBoard() {
        val set = NewGame(two = true, battle = true, battleCards = true).build(Rules(), Random(1))
        val s = table("4k3/8/8/4p3/4R3/8/8/4K3 w - - 0 1", CardType.RAM, s = set); s.play(CardType.RAM); s.step(1500); val key = s.dg.saveKey()
        s.off("e4", "e5"); s.step(600); s.put("e6", 'p'); s.step(400); s.put("e5", 'R'); s.step(1600); assertNotEquals(key, s.dg.saveKey())
        val b = reopen(s, set, s.dg.saveState()); b.step(3000); b.sync(); assertEquals('R', b.at("e5")); assertEquals(0, b.count(Ev.ILLEGAL_MOVE)); assertFalse(CardType.RAM in b.dg.hands.getValue(W).cards)
    }

    @Test fun leavingDuringTheRollGivesTheSameNumber() {
        for (cards in listOf(true, false)) for (roll in listOf(2, 15)) {
            val set = NewGame(two = true, battle = true, battleCards = cards).build(Rules(), Random(1))
            val s = table(open, s = set.copy(dice = true)); s.keeps = true; s.off("e4", "d5"); s.next += roll; s.step(2600); assertNotNull(s.dg.fight); assertNotNull("saved at once", s.kept)
            val b = reopen(s, set.copy(dice = true), s.kept!!); b.step(7000); assertEquals(listOf(roll), b.lastFight!!.rolls); assertEquals(if (roll == 2) "fight_miss" else "fight_hit", b.lastOutcome!!.key)
        }
    }
    @Test fun cardsSurviveClosingTheApp() {
        val set = setup(); val s = table(open, CardType.ARMOUR, CardType.HASTE, s = set); s.wear("e4"); val b = reopen(s, set, s.dg.saveState()); b.step(2500)
        assertEquals(mapOf("e4" to 3), b.dg.armour()); assertEquals(s.hand(), b.hand()); assertTrue("three gems left: the next card may go", b.play(CardType.HASTE))
        // A card that waits for the board is back in the hand.
        val o = table(open, CardType.HASTE, s = set); o.play(CardType.HASTE); val c = reopen(o, set, o.dg.saveState()); c.step(2500); assertEquals(listOf(CardType.HASTE) to 5, c.hand()); assertNull(c.dg.inPlay)
    }
    @Test fun halfwayACardAndClosed() {
        val set = setup()
        // Wolverine after the first bite.
        table(feast, CardType.WOLVERINE, s = set).let { s -> s.play(CardType.WOLVERINE); s.off("a4", "d4"); s.step(500); s.put("d4", 'R'); s.step(1600); val b = reopen(s, set, s.dg.saveState()); b.next.clear(); b.next += 20; b.step(2500); assertEquals(W, b.dg.biting); b.off("d4", "h4"); b.step(6000); b.put("h4", 'R'); b.step(1800); assertEquals('R', b.at("h4")); assertEquals(B, b.dg.sideToMove) }
        // In the middle of a duel: only what was thrown is kept, and it counts.
        table(pairs, CardType.DUEL, s = set).let { s -> s.keeps = true; s.play(CardType.DUEL); s.next += listOf(9, 10); s.off("a1", "d8"); s.step(2800); assertNotNull(s.dg.fight); val o = s.kept!!.getJSONObject("fight"); assertEquals("[9]", o.getJSONArray("rolls").toString()); assertFalse(o.has("duel"))
            val b = reopen(s, set, s.kept!!); b.next.clear(); b.next += 4; b.step(8000); assertEquals(listOf(B), b.duelThrows); assertEquals(4, b.lastFight!!.duel); assertEquals(listOf(9), b.lastFight!!.rolls); b.sync(); assertEquals(' ', b.at("d8")); assertEquals(1, b.dg.game.moves.size) }
        table(pairs, CardType.DUEL, s = set).let { s -> s.keeps = true; s.play(CardType.DUEL); s.next += listOf(9, 10); s.off("a1", "d8"); s.step(6200); assertNotNull(s.dg.fight); val b = reopen(s, set, s.kept!!); b.step(3000); assertTrue(b.duelThrows.isEmpty()); assertEquals(10, b.lastFight!!.duel); b.sync(); assertEquals(' ', b.at("d8")) }
        // Marks, and a frozen piece.
        for ((c, sq) in listOf(CardType.NINE_LIVES to "e4", CardType.PORCUPINE to "e4", CardType.FREEZE to "d5")) table(open, c, s = set).let { s -> s.play(c); val p = s.at(sq); s.off(sq); s.step(800); s.put(sq, p); s.step(1000); s.go("g1", "f3", 'N'); val b = reopen(s, set, s.dg.saveState()); b.step(2500); assertEquals(mapOf(sq to c.mark), b.dg.marksOn()); if (c == CardType.FREEZE) assertTrue(b.dg.game.options.none { it.from == sq }) }
        // During the throw of Second Chance.
        robbed(CardType.SECOND_CHANCE, s = set).let { s -> s.keeps = true; s.next += 14; s.play(CardType.SECOND_CHANCE); s.step(1200); assertNotNull(s.dg.fight); val b = reopen(s, set, s.kept!!); b.step(8000); assertEquals(listOf(14), b.lastFight!!.rolls); b.sync(); assertEquals('N', b.at("g1")); assertEquals(W, b.dg.sideToMove) }
    }

    // ---------------------------------------------------------------- Maia

    /** Maia is White with [card] in her hand and wants [uci]; the number of cards she played after one turn, and the table. */
    private fun maia(fen: String, card: CardType, vararg uci: String, rolls: List<Int> = emptyList(), engine: Engine = wants(*uci), until: (Sim) -> Boolean): Sim {
        for (seed in 1..12) {
            val set = setup(two = false, side = Side.BLACK, level = 1900)
            val s = Sim(set, engine, seed, latency = 100).also { it.dg.game.newGame(fen); it.board = BoardFen.boardOnly(fen); it.next += rolls }
            s.dg.restore(org.json.JSONObject("""{"plies":4,"WHITE":{"cards":"${card.id}","mana":5},"BLACK":{"cards":"","mana":0}}""")); var n = 0
            while (n++ < 60 && !until(s)) s.step(400)
            if (until(s)) return s
        }
        throw AssertionError("Maia never played ${card.id}")
    }
    @Test fun maiaPlaysHerCards() {
        maia("rnbqkbnr/ppp1pppp/8/8/3p4/2N5/PPPP1PPP/R1BQKBNR w KQkq - 0 4", CardType.ARMOUR, "g1f3") { it.dg.armour().isNotEmpty() && it.dg.expectedShown() }.let { s -> assertEquals(1, s.count(Ev.BOT_CARD_PLAY)) }
        maia(poor, CardType.RESURRECT, "d2d4") { it.dg.status.key == "bot_resurrect_move" }.let { s -> val m = s.dg.game.options.first { o -> s.dg.marks.any { it.from == o.from } }; s.board = m.placementAfter; s.step(2000); assertEquals("resurrect", s.dg.game.moves[0].move.card); assertEquals(B, s.dg.sideToMove) }
    }
    /** Every card: she plays it by herself in some game, the hands do what the lights say, and the game goes on to its end. */
    @Test fun maiaPlaysEveryCard() {
        val never = CardType.entries.filter { (FULL_BATTLE.cardWeights[it] ?: 0) > 0 && it.battle }.filter { card ->
            (1..14).none { seed ->
                val r = FULL_BATTLE.let { r -> r.copy(cardWeights = r.cardWeights.mapValues { (c, w) -> if (c == card) 400 else if (c.battle && w > 0) 1 else w }) }
                val s = Sim(NewGame(battle = true, side = if (seed % 2 == 0) Side.BLACK else Side.WHITE, level = 1900).build(r, Random(seed)), counts, seed, r, latency = 50); s.run(90)
                s.events.any { it.e.id == Ev.BOT_CARD_PLAY && it.e.data["card"] == card.id }
            }
        }
        assertEquals(emptyList<CardType>(), never)
    }
    /** Her Rescue changes the board: the line says which piece goes where, not only how many squares differ. */
    @Test fun herRescueSaysWhatToMove() {
        val s = maia("N2qk3/3q4/8/8/8/8/8/3RK3 w - - 0 1", CardType.RESCUE, engine = counts) { it.dg.status.key == "bot_rescue_move" }
        assertEquals("a8", s.dg.status.args[1]); s.step(1000)
        val seen = (0 until 12).map { s.step(150); s.led("a8") to s.led(s.dg.status.args[2] as String) }
        assertEquals("her knight blinks blue, never red", setOf(0, Status.BOT_MOVE.color), seen.map { it.first }.toSet()); assertEquals("its square is steady", setOf(Status.BOT_TO.color), seen.map { it.second }.toSet()); assertEquals("bot_rescue_move", s.dg.status.key)
        s.board = BoardFen.boardOnly(s.dg.game.position.fen); s.step(1500); assertTrue(s.dg.game.setupDifferences.isEmpty()); assertFalse(s.dg.status.key == "bot_rescue_move")
    }

    /** Taking the piece that Maia gave spikes or an extra life: whichever goes up first. */
    @Test fun herMarkedPieceCanBeTaken() {
        for (c in listOf(CardType.PORCUPINE, CardType.NINE_LIVES)) for (first in listOf("e4", "d5")) {
            val s = maia("4r1k1/p7/8/3p4/4N3/8/8/4K3 w - - 0 1", c, "e1d2") { it.dg.armour().isNotEmpty() && it.dg.expectedShown() }
            s.off("e1"); s.step(600); s.put("d2", 'K'); s.step(2500); assertEquals(B, s.dg.sideToMove); val n = s.dg.game.moves.size
            s.off(first); s.step(1300); s.off("d5", "e4"); s.step(1300); s.put("e4", 'p'); s.step(2500)
            assertEquals("$c $first", 0, s.count("illegal_move")); assertEquals("$c $first ${s.board}", n + 1, s.dg.game.moves.size)
        }
    }

    private fun DungeonGame.expectedShown() = status.key.startsWith("bot_move")
    @Test fun aHandHasOnlyBattleCardsAndALowMaiaFewer() {
        val s = table(BoardFen.START_PLACEMENT + " w KQkq - 0 1", s = setup(two = false, level = 600)); assertTrue(s.dg.hands.values.flatMap { it.cards }.all { it.battle })
        val r = Rules(); assertTrue(NewGame(two = false, battle = true, level = 600).helps(r).let { (you, her) -> her.startCards < you.startCards && her.drawEvery > you.drawEvery }); assertEquals(r.battleHelp, NewGame(two = false, battle = true, level = 1400).helps(r).second)
    }
}
