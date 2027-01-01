package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.pieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** The cards of 0.6.2 (V062, CARDS-V3). */
class NewCardsTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val maia = NewGame(help = HelpChoice.EQUAL, level = 800, side = Side.WHITE).build(Rules())
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    /** [mana]: on top of the first gem. */
    private fun sim(hand: List<CardType>, setup: GameSetup = maia, black: List<CardType> = emptyList(), mana: Int = 4, seed: Int = 5): Sim {
        val s = Sim(setup, FallbackEngine(Random(seed)), seed, latency = 200); s.step(3000)
        s.dg.hands.getValue(W).restore(hand, 1 + mana); s.dg.hands.getValue(B).restore(black, 1 + mana); s.step(400)
        return s
    }
    private fun Sim.own(uci: String) { val m = dg.game.position.move(uci) ?: error("$uci in ${dg.game.position.fen}"); put(m) }
    private fun Sim.put(m: ChessMove) { board = without(board, m.from); step(600); board = m.placementAfter; step(1400) }
    /** Does Maia's move on the board when she shows one. */
    private fun Sim.bot(): String {
        var n = 0
        while (n++ < 100) { val b = dg.marks.firstOrNull { it.color == Colors.BOT && it.from != null }; if (b != null) { val m = dg.game.position.legalMoves.first { it.from == b.from && it.to == b.to }; put(m); step(1000); return m.uci }; step(400) }
        error("no move from Maia: ${dg.status}")
    }
    private fun Sim.play(c: CardType, roll: Int? = null): Boolean { nextRoll = roll; val i = dg.hands.getValue(dg.sideToMove).cards.indexOf(c); return dg.playCard(dg.sideToMove, i).also { step(5000) } }
    private fun Sim.gems(c: PieceColor = W) = dg.hands.getValue(c).mana

    @Test fun theDecks() {
        val r = Rules(); val solo = r.deck(false, false); val people = r.deck(false, false, true)
        assertEquals(setOf(CardType.ADVISOR, CardType.SHIELD, CardType.TREASURE_CHEST, CardType.AMBUSH, CardType.SPY, CardType.THREE_DOORS, CardType.MARCHING_ORDERS, CardType.CRYSTAL_BALL, CardType.DOUBLE_OR_NOTHING, CardType.SECOND_OPINION, CardType.PAYDAY, CardType.LOOSE_PIECES, CardType.PICK_A_CARD, CardType.BIGGER_POUCH, CardType.TRUE_COLORS, CardType.UPGRADE), solo.toSet())
        assertEquals(solo.toSet() - CardType.SPY - CardType.CRYSTAL_BALL, people.toSet())
        assertEquals(Rules.parse(java.io.File("src/main/assets/rules.json").readText()).cardWeights, r.cardWeights)
        for (c in solo) assertEquals(Rules.parse(java.io.File("src/main/assets/rules.json").readText()).cost(c), r.cost(c))
        assertEquals(listOf(4, 2, 1, 3, 2, 2, 1, 2, 1, 0), listOf(CardType.ADVISOR, CardType.SHIELD, CardType.TREASURE_CHEST, CardType.AMBUSH, CardType.SPY, CardType.THREE_DOORS, CardType.MARCHING_ORDERS, CardType.CRYSTAL_BALL, CardType.FIRE_DRAGON, CardType.DOUBLE_OR_NOTHING).map(r::cost))
    }

    @Test fun whatThereIsToWin() {
        fun find(fen: String, had: Int = Int.MIN_VALUE) = Hunt.find(ChessPosition.fromFen(fen), had)
        // A knight fork of king and rook, nothing takes the knight.
        find("r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1")!!.let { assertEquals(Hunt.Kind.FORK, it.kind); assertEquals("d5c7", it.move.uci); assertEquals(setOf("e8", "a8"), it.targets.toSet()) }
        // The same fork, but a bishop guards c7: nothing.
        assertNull(find("r3kb2/8/3b4/3N4/8/8/8/4K3 w - - 0 1")?.takeIf { it.move.uci == "d5c7" })
        // A free knight; and one that is protected by a pawn.
        find("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1")!!.let { assertEquals(Hunt.Kind.PIECE, it.kind); assertEquals("d1d5", it.move.uci) }
        assertNull(find("4k3/8/2p5/3n4/8/8/8/3RK3 w - - 0 1"))
        // A pin on the king that wins the rook.
        find("4k3/8/8/4r3/8/8/P7/B3K2R w - - 0 1")!!.let { assertTrue(it.kind == Hunt.Kind.PIECE) }
        find("7k/8/8/4r3/8/2P5/1B6/6K1 w - - 0 1").let { assertNull(it?.takeIf { c -> c.kind == Hunt.Kind.PIECE }) }
        // Mate now, and mate in two.
        assertEquals(Hunt.Kind.MATE, find("6k1/5ppp/8/8/8/8/8/R3K3 w - - 0 1")!!.kind)
        assertEquals(Hunt.Kind.MATE_TWO, find("8/7k/R7/8/8/8/8/1R4K1 w - - 0 1")!!.kind)
        // Taking back what was just taken is no catch.
        assertNull(find("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1", had = 5))
        assertNull(find("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))
    }

    @Test fun theFoxWaitsAndSprings() {
        val s = sim(listOf(CardType.AMBUSH, CardType.ADVISOR))
        assertTrue(s.play(CardType.AMBUSH, 20)); assertTrue(s.dg.foxAsleep(W))
        assertEquals(listOf(DungeonGame.Lying(W, CardType.AMBUSH, null)), s.dg.lying(W))
        assertFalse(CardType.AMBUSH in s.dg.hands.getValue(W).cards)
        assertEquals("no_use_ambush", s.dg.whyNot(W, CardType.AMBUSH)!!.key)
        assertEquals(1, s.count("card_effect_ambush"))
        var n = 0
        while (s.dg.foxAsleep(W) && s.dg.ended == null && n++ < 60) { if (s.dg.sideToMove == B) s.bot() else { s.step(1500); if (s.dg.foxAsleep(W)) s.own(s.dg.game.position.legalMoves.let { l -> l[(n * 7) % l.size] }.uci); if (s.dg.guardPrompt) { s.dg.keepMove(); s.step(400) } } }
        assertEquals("ended ${s.dg.ended?.reason} after $n", 1, s.count("ambush_spring", W))
        assertTrue(s.dg.lying(W).isEmpty()); assertNull(s.dg.whyNot(W, CardType.AMBUSH))
        val e = s.events.last { it.e.id == "ambush_spring" }.e
        val uci = e.data["uci"] as String; assertTrue("only the prey", s.dg.marks.isNotEmpty() && s.dg.marks.none { it.from != null || it.to == uci.take(2) } && s.dg.marks.all { pieceColor(s.dg.game.position.board[BoardFen.index(it.to)]) == B })
        // It stays shown until she moves.
        s.step(20_000); assertTrue(s.dg.marks.isNotEmpty()); assertTrue(s.dg.task()!!.let { it.card == CardType.AMBUSH && it.msg.key.startsWith("spring_") && it.msg.args.isEmpty() })
    }

    @Test fun theFoxIsSavedAndReviewed() {
        val s = sim(listOf(CardType.AMBUSH, CardType.SHIELD, CardType.MARCHING_ORDERS))
        assertTrue(s.play(CardType.AMBUSH)); s.dg.hands.getValue(W).gainMana(5); assertTrue(s.play(CardType.SHIELD)); s.dg.hands.getValue(W).gainMana(5); assertTrue(s.play(CardType.MARCHING_ORDERS))
        assertEquals(3, s.dg.lying(W).size)
        val state = JSONObject(s.dg.saveState().toString())
        val t = Sim(maia, FallbackEngine(Random(1)), 3); t.dg.restore(state); t.step(3000)
        assertEquals(s.dg.lying(W), t.dg.lying(W))
        s.dg.resign(W); assertEquals(listOf(W), s.dg.ended!!.asleep)
    }

    @Test fun marchingOrders() {
        val s = sim(listOf(CardType.MARCHING_ORDERS, CardType.ADVISOR), mana = 0)
        assertEquals(1, s.gems()); assertTrue(s.play(CardType.MARCHING_ORDERS)); assertEquals(0, s.gems())
        s.own("g1f3"); assertEquals("the knight", 1, s.gems()); assertEquals(2, s.dg.lying(W).single().left)
        s.bot(); s.own("f3g1"); s.bot(); val before = s.gems(); s.own("g1f3")  // the same knight again
        assertEquals(before, s.gems()); assertTrue(s.dg.lying(W).isEmpty())
    }

    @Test fun marchTakenBackGivesNoGems() {
        val s = sim(listOf(CardType.MARCHING_ORDERS, CardType.ADVISOR), two, mana = 1)
        val had = s.gems(); assertTrue(s.play(CardType.MARCHING_ORDERS)); s.own("g1f3"); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500)
        assertEquals(had, s.gems()); assertTrue(CardType.MARCHING_ORDERS in s.dg.hands.getValue(W).cards); assertTrue(s.dg.lying(W).isEmpty())
    }

    @Test fun shieldThreeTurnsNoRoll() {
        val s = sim(listOf(CardType.SHIELD)); assertTrue(s.play(CardType.SHIELD)); assertEquals(0, s.rolls[W])
        for ((i, m) in listOf("e2e3", "a2a3", "h2h3").withIndex()) { assertEquals(3 - i, s.dg.lying(W).single().left); s.own(m); if (s.dg.guardPrompt) s.dg.keepMove(); s.bot() }
        assertTrue(s.dg.lying(W).isEmpty())
    }

    /** The number on the badge of every card with turns: one lower after each own turn, the same in a continued game, back after an undone move, red only at 1, and up to 20. */
    @Test fun theBadgeCountsTheTurns() {
        for (card in listOf(CardType.SHIELD, CardType.MARCHING_ORDERS)) {
            val s = sim(listOf(card), two, listOf(card)); fun left(c: PieceColor, x: Sim = s) = x.dg.lying(c).singleOrNull { it.card == card }?.left
            fun go(m: String) { s.own(m); if (s.dg.guardPrompt) s.dg.keepMove(); s.step(600) }
            val row = io.github.excusemi.dungeonchess.fx.table.LyingItems(); fun look(at: Long) { row.set(s.dg.lying(W), at) }
            assertTrue(s.play(card)); look(1); assertEquals("$card", 3, left(W)); assertNull(left(B)); go("e2e3"); look(10); assertEquals("$card", 2, left(W)); assertEquals("a pulse", 10L, row.items.single().pulseAt)
            assertTrue(s.dg.playCard(B, 0)); s.step(1500); assertEquals(3, left(B)); go("e7e6"); look(20); assertEquals("only his own turn", 2 to 2, left(W) to left(B)); assertEquals(10L, row.items.single().pulseAt)
            val t = Sim(two, FallbackEngine(Random(1)), 3); t.dg.restore(JSONObject(s.dg.saveState().toString())); t.step(3000); assertEquals("continued", 2 to 2, left(W, t) to left(B, t))
            go("a2a3"); assertEquals(1, left(W)); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500); assertEquals("$card undone", 2, left(W))
            go("a2a3"); go("a7a6"); go("h2h3"); assertNull("$card over", left(W)); assertEquals(1, left(B))
        }
        val long = io.github.excusemi.dungeonchess.fx.table.LyingItems(); long.set(listOf(DungeonGame.Lying(W, CardType.AMBUSH, 20)), 0); assertEquals(20, long.items.single().l.left); assertEquals(0L, long.items.single().pulseAt)
    }

    @Test fun theSpyTellsTheTruth() {
        var kept = 0; var seen = 0
        for (seed in 1..12) {
            val s = sim(listOf(CardType.SPY), seed = seed); assertTrue(s.play(CardType.SPY))
            val shown = s.events.last { it.e.id == "hint_shown" }.e.data["foe"] as String
            assertTrue(s.dg.marks.any { it.from + it.to == shown.take(4) })
            s.own("a2a3"); val m = s.bot(); seen++; if (m == shown) kept++
        }
        assertTrue("$kept of $seen", kept >= 11)
    }

    @Test fun crystalBallTriesAMove() {
        val s = sim(listOf(CardType.CRYSTAL_BALL, CardType.ADVISOR)); assertTrue(s.play(CardType.CRYSTAL_BALL)); val gems = s.gems()
        s.own("e2e4"); s.step(1500)
        val a = s.dg.ball!!.answer!!; assertTrue(s.dg.guardPrompt); assertEquals("ball_answer", s.dg.status.key)
        // Back by hand: the card is used, the gems are gone.
        s.board = BoardFen.START_PLACEMENT; s.step(2000)
        assertNull(s.dg.ball); assertEquals(W, s.dg.sideToMove); assertFalse(CardType.CRYSTAL_BALL in s.dg.hands.getValue(W).cards); assertEquals(gems, s.gems())
        // The same move after all: she gives the same answer.
        s.own("e2e4"); assertFalse(s.dg.guardPrompt); assertEquals(a.uci, s.bot())
    }

    @Test fun crystalBallKeep() {
        val s = sim(listOf(CardType.CRYSTAL_BALL), seed = 9); assertTrue(s.play(CardType.CRYSTAL_BALL)); s.own("d2d4"); s.step(1500)
        val a = s.dg.ball!!.answer!!; s.dg.keepMove(); assertEquals(a.uci, s.bot()); assertNull(s.dg.ball); assertEquals(0, s.count(Ev.BLUNDER_GUARD_IGNORED))
    }

    @Test fun threeDoors() {
        for (right in listOf(true, false)) {
            val s = sim(listOf(CardType.THREE_DOORS), mana = 2); assertTrue(s.play(CardType.THREE_DOORS)); val g = s.gems()
            val d = s.dg.doors!!; assertEquals(3, d.moves.map { it.uci }.toSet().size)
            s.own((if (right) d.right else d.moves.first { it !== d.right }).uci)
            if (s.dg.guardPrompt) s.dg.keepMove()
            assertEquals(g, s.gems()); assertEquals(1, s.count(if (right) "door_right" else "door_wrong"))
            // The best one lights up when it was another.
            if (!right) assertEquals(setOf(d.right.from, d.right.to), s.dg.marks.flatMap { listOfNotNull(it.from, it.to) }.toSet())
            // The way of the best one is green on the board, also when it was yours, and long enough to see.
            var green = 0; while (s.count(Ev.BOT_MOVE_SHOWN) == 0 && green < 100) { for (q in listOf(d.right.from, d.right.to)) assertEquals("$right $q", Meaning.GOOD, Meaning.of(s.dg.frame(s.time).colors[BoardFen.index(q)])); green++; s.step(100) }
            assertTrue("$green", green >= 15)
            // The doors say which one was the best, for a while; the boss just goes on.
            val x = s.dg.doorAnswer!!; assertEquals(right, x.good); assertEquals(d.best, x.best); assertEquals(d.moves.map { it.uci }, x.moves.map { it.uci }); assertNotNull(x.taken)
            s.step(DungeonGame.ANSWER_MS + 500); assertNull(s.dg.doorAnswer)
        }
    }

    /** No die: one card of the other burns, at random. */
    @Test fun fireDragon() {
        fun fly(theirs: List<CardType>): Sim { val s = sim(listOf(CardType.FIRE_DRAGON, CardType.SHIELD), two, theirs, mana = 5); assertTrue(s.play(CardType.FIRE_DRAGON)); s.step(6000); return s }
        fun Sim.hand(c: PieceColor) = dg.hands.getValue(c).cards.toList()
        fly(listOf(CardType.ADVISOR, CardType.TREASURE_CHEST, CardType.SPY)).let { assertEquals(2, it.hand(B).size); assertEquals(1, it.count("dragon_burn")); assertEquals(0, it.count("dice_throw")); assertEquals(listOf(CardType.SHIELD), it.hand(W)); assertNull(it.dg.choice) }
        fly(listOf(CardType.ADVISOR)).let { assertEquals(emptyList<CardType>(), it.hand(B)); assertEquals(1, it.count("dragon_burn")) }
        assertNotNull(sim(listOf(CardType.FIRE_DRAGON), two, emptyList(), mana = 5).dg.whyNot(W, CardType.FIRE_DRAGON))
    }

    @Test fun doubleOrNothing() {
        for ((roll, stake, end) in listOf(Triple(9, 2, 1), Triple(10, 2, 5), Triple(19, 1, 4), Triple(20, 1, 5), Triple(1, 1, 2))) {
            val s = sim(listOf(CardType.DOUBLE_OR_NOTHING), mana = 2); assertEquals(3, s.gems())
            assertTrue(s.play(CardType.DOUBLE_OR_NOTHING)); assertEquals(listOf(1, 2), s.dg.choice!!.options); s.nextRoll = roll; s.dg.choose(stake - 1); s.step(5000)
            assertEquals("$roll $stake", end, s.gems()); assertNull(s.dg.choice)
        }
        // She moves while the question is open: the card stays hers.
        val s = sim(listOf(CardType.DOUBLE_OR_NOTHING), mana = 2); s.play(CardType.DOUBLE_OR_NOTHING); s.own("a2a3"); assertNull(s.dg.choice); assertTrue(CardType.DOUBLE_OR_NOTHING in s.dg.hands.getValue(W).cards)
        assertEquals("no_use_double_or_nothing_full", sim(listOf(CardType.DOUBLE_OR_NOTHING)).dg.whyNot(W, CardType.DOUBLE_OR_NOTHING)!!.key)
    }

    @Test fun twoPlayersGetNoMaiaCards() {
        for (seed in 1..6) { val s = Sim(two, FallbackEngine(Random(seed)), seed).run(60); assertTrue(s.played.keys.none { it.botOnly }); assertTrue(s.played.size >= 5) }
    }

    @Test fun anOldGameGetsTheNewCards() {
        val s = Sim(maia, FallbackEngine(Random(1)), 1); val o = JSONObject(s.also { it.step(3000) }.dg.saveState().toString())
        o.getJSONObject("WHITE").put("cards", "seer,pitchfork,free_lunch,moat")
        val t = Sim(maia, FallbackEngine(Random(1)), 1); t.dg.restore(o); t.step(3000)
        assertEquals(listOf(CardType.THREE_DOORS, CardType.AMBUSH, CardType.SHIELD), t.dg.hands.getValue(W).cards)
    }

    @Test fun wholeGames() {
        for (setup in listOf(maia, two, NewGame(help = HelpChoice.LEARNER, side = Side.BLACK).build(Rules()))) for (seed in 1..8) {
            val s = Sim(setup, FallbackEngine(Random(seed)), seed).also { it.follows = true }.run(120)
            assertTrue("stuck at ${s.dg.game.moves.size} ${s.dg.status} seed $seed", s.dg.ended != null || s.dg.game.moves.size >= 120)
            assertEquals(0, s.doubles)
        }
    }
}
