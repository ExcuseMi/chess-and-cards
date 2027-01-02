package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Upgraded cards (dungeon/UPGRADES.md). */
class UpgradeTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val rules = Rules.parse(File("src/main/assets/rules.json").readText())
    private val solo = NewGame(help = HelpChoice.ALLIES, level = 800, side = Side.WHITE).build(rules, Random(1))
    /** Against the computer by somebody of [level], who drew [mine]. */
    private fun GameSetup.stronger(rules: Rules, level: Int?, mine: List<CardType>): GameSetup { val s = copy(white = white.copy(who = "me"))
        val k = Known(Players("""{"list":[{"id":"me","name":"Me"${level?.let { ",\"level\":$it" } ?: ""}}]}"""), Ratings(), Levels())
        return s.stronger(rules, k, Pairs(), NewGame(who1 = "me", help = if (s.mode == Mode.ALLIES) HelpChoice.ALLIES else HelpChoice.NONE), mine).let { if (level == null) it else it.copy(white = it.white.copy(elo = NewGame.HUMAN_ELO)) } }
    private val two = NewGame(two = true, help = HelpChoice.ALLIES).build(rules, Random(1))
    private fun Sim.hand() = dg.hands.getValue(W)
    private fun sim(hand: List<CardType>, v: Map<CardType, Int> = emptyMap(), gems: Int = 5, setup: GameSetup = solo, fen: String? = null, seed: Int = 5): Sim {
        val s = Sim(setup, FallbackEngine(Random(seed)), seed, rules, latency = 100); if (fen != null) { s.dg.game.newGame(fen); s.board = s.dg.game.position.placement }
        s.step(3000); s.hand().restore(hand, gems); s.hand().versions += v; s.step(400); return s
    }
    private fun Sim.play(c: CardType, vararg roll: Int): Boolean { if (roll.size == 1) nextRoll = roll[0] else next += roll.toList(); return dg.playCard(dg.sideToMove, dg.hands.getValue(dg.sideToMove).cards.indexOf(c)).also { step(5000) } }
    private fun Sim.put(m: ChessMove) { board = without(board, m.from); step(600); board = m.placementAfter; step(1400) }
    private fun Sim.own(uci: String) { put(dg.game.position.move(uci) ?: error("$uci in ${dg.game.position.fen}")) }
    private fun Sim.bot(): String { var n = 0
        while (n++ < 100) { val b = dg.marks.firstOrNull { it.color == Colors.BOT && it.from != null }; if (b != null) { val m = dg.game.position.legalMoves.first { it.from == b.from && it.to == b.to }; put(m); step(1000); return m.uci }; step(400) }
        error("no move: ${dg.status}") }
    /** The same game after leaving it. */
    private fun Sim.again(seed: Int = 9): Sim { val o = JSONObject().put("s", dg.saveState()).toString(); val fen = dg.saveFen
        return Sim(setup, FallbackEngine(Random(seed)), seed, rules, latency = 100).also { it.dg.game.newGame(fen); it.dg.restore(JSONObject(o).getJSONObject("s")); it.board = board; it.step(3000) } }

    // 1. A card knows its version.

    @Test fun aVersionIsWrittenAndRead() {
        val v = mapOf(CardType.SPY to 2, CardType.SHIELD to 3); assertEquals("shield:3,spy:2", Hand.save(v + (CardType.AMBUSH to 1))); assertEquals(v, Hand.versions(Hand.save(v)))
        assertEquals("what cannot be read is a plain card", mapOf(CardType.SPY to 3), Hand.versions("spy:9,shield,nothing:2,ambush:x,payday:1")); assertTrue(Hand.versions(null).isEmpty())
        assertEquals(listOf("", "+", "++"), (1..3).map(Hand::plus))
    }
    @Test fun itStaysInHandPileAndOnTheTable() {
        val s = sim(listOf(CardType.MARCHING_ORDERS, CardType.SPY), mapOf(CardType.MARCHING_ORDERS to 2)); assertEquals(1, s.hand().version(CardType.SPY))
        assertTrue(s.play(CardType.MARCHING_ORDERS)); assertEquals(2, s.dg.lying(W).single().version); assertEquals("in the pile", 2, s.hand().version(CardType.MARCHING_ORDERS))
        // The one on the table stays as it was played.
        s.hand().make(CardType.MARCHING_ORDERS, 3); assertEquals(2, s.dg.lying(W).single().version)
        val e = s.events.single { it.e.id == Ev.CARD_PLAY }.e; assertEquals(2, e.data["version"])
        val t = s.again(); assertEquals(s.dg.lying(W), t.dg.lying(W)); assertEquals(3, t.hand().version(CardType.MARCHING_ORDERS)); assertEquals(1, t.hand().version(CardType.SPY))
    }
    @Test fun anOldGameHasPlainCards() {
        val s = sim(listOf(CardType.SHIELD, CardType.SPY)); assertFalse("version" in s.dg.saveState().toString()); val t = s.again(); assertTrue(t.hand().versions.isEmpty()); assertEquals(s.hand().cards, t.hand().cards)
    }
    @Test fun aTakenBackCardComesHomeAsStrong() {
        val s = sim(listOf(CardType.MARCHING_ORDERS), mapOf(CardType.MARCHING_ORDERS to 3), setup = two); s.play(CardType.MARCHING_ORDERS); s.own("g1f3"); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500)
        assertTrue(CardType.MARCHING_ORDERS in s.hand().cards); assertEquals(3, s.hand().version(CardType.MARCHING_ORDERS)); assertTrue(s.dg.lying(W).isEmpty())
    }
    @Test fun lookingBackShowsTheVersion() {
        val d = kotlin.io.path.createTempDirectory("up").toFile(); val s = sim(listOf(CardType.MARCHING_ORDERS, CardType.PAYDAY), mapOf(CardType.MARCHING_ORDERS to 3), setup = two)
        s.tape = Tape.open(d, "u", s.setup, s.dg, { it.run() }, { s.time }, 1L)!!; s.play(CardType.MARCHING_ORDERS); s.play(CardType.PAYDAY); s.own("g1f3"); s.dg.resign(W); s.step(1000)
        assertEquals(listOf(W to "marching_orders++", W to "payday"), Replay.open(d, "u")!!.cards.values.flatten())
        // Played on from there the cards are as strong.
        val r = Replay.open(d, "u")!!; val p = PlayOn.open(d, r, 1, W); assertEquals(3, Hand.versions(p.state!!.getJSONObject("WHITE").getString("versions"))[CardType.MARCHING_ORDERS])
        d.deleteRecursively()
    }

    // 2. What the stronger versions do.

    @Test fun theTable() {
        fun row(c: CardType) = (1..3).map { rules.power(c, it) }
        assertEquals(listOf(1, 2, 3), row(CardType.SPY)); assertEquals(listOf(1, 3, 5), row(CardType.CRYSTAL_BALL)); assertEquals(listOf(1, 3, 6), row(CardType.LOOSE_PIECES)); assertEquals(listOf(1, 2, 3), row(CardType.TRUE_COLORS))
        assertEquals(listOf(1, 2, 3), row(CardType.SECOND_OPINION)); assertEquals(listOf(3, 5, 8), row(CardType.MARCHING_ORDERS)); assertEquals(listOf(3, 5, 8), row(CardType.PAYDAY)); assertEquals(listOf(2, 3, 4), row(CardType.TREASURE_CHEST))
        assertEquals(listOf(1, 2, 3), row(CardType.BIGGER_POUCH)); assertEquals(listOf(1, 2, 3), row(CardType.PICK_A_CARD))
        // One die in every version (owner, 01-01); the numbers on the card are those of the throw.
        for (v in 2..3) { for (c in listOf(CardType.ADVISOR, CardType.DOUBLE_OR_NOTHING, CardType.HOURGLASS)) assertEquals(c.id, rules.luck(v).first + 1, rules.power(c, v))
            assertEquals("five turns or more", rules.shieldDie(v).first { it.second == 5 }.let { t -> rules.shieldDie(v).let { d -> d[d.indexOf(t) - 1].first + 1 } }, rules.power(CardType.SHIELD, v)) }
        fun mean(v: Int): Double { val d = rules.shieldDie(v); return (1..20).map { n -> d.first { (top, _) -> n <= top }.second }.average() }
        assertEquals(3.95, mean(1), .01); assertEquals(4.75, mean(2), .01); assertEquals(5.25, mean(3), .01)
        assertEquals(Rules().luckUp, rules.luckUp); assertEquals(Rules().shieldDieUp, rules.shieldDieUp)
        assertEquals(listOf(3, 2, 1), (1..3).map { rules.cost(CardType.AMBUSH, it) }); assertEquals(listOf(2, 2, 1), (1..3).map { rules.cost(CardType.THREE_DOORS, it) }); assertEquals(listOf(2, 2, 2), (1..3).map { rules.cost(CardType.SPY, it) })
        assertEquals("rules.json and the defaults", Rules().upgrades, rules.upgrades); assertEquals(Rules().upgradeCosts, rules.upgradeCosts)
        assertEquals("the sixteen of Card Chess", rules.deck(false, true).toSet() - CardType.FIRE_DRAGON - CardType.UPGRADE, rules.upgrades.keys)
    }
    @Test fun oneDieWithBetterOdds() {
        for ((v, turns) in listOf(1 to 3, 2 to 4, 3 to 5)) { val s = sim(listOf(CardType.SHIELD), mapOf(CardType.SHIELD to v)); assertTrue(s.play(CardType.SHIELD, 8)); assertEquals("$v", turns, s.dg.lying(W).single().left); assertEquals(1, s.rolls[W]); assertEquals(8, s.events.single { it.e.id == Ev.DICE_LAND }.e.data["roll"]) }
    }
    @Test fun theSameDieAfterTakingBack() {
        val s = sim(listOf(CardType.SHIELD), mapOf(CardType.SHIELD to 2), setup = two); s.play(CardType.SHIELD, 18); assertEquals(8, s.dg.lying(W).single().left)
        s.own("e2e3"); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500); s.play(CardType.SHIELD, 1); assertEquals(8, s.dg.lying(W).single().left)
        val t = s.again(); assertEquals(8, t.dg.lying(W).single().left)
    }
    @Test fun doubleOrNothingWithBetterOdds() {
        for ((v, n, left) in listOf(Triple(1, 5, 0), Triple(2, 5, 2), Triple(2, 4, 0), Triple(2, 18, 3), Triple(3, 2, 2), Triple(3, 17, 3))) { val s = sim(listOf(CardType.DOUBLE_OR_NOTHING), mapOf(CardType.DOUBLE_OR_NOTHING to v), gems = 1); s.play(CardType.DOUBLE_OR_NOTHING, n); assertEquals("$v $n", left, s.hand().mana) }
    }
    @Test fun aCheaperCard() {
        val s = sim(listOf(CardType.AMBUSH), mapOf(CardType.AMBUSH to 3), gems = 1, setup = two); assertTrue(s.hand().affordable(CardType.AMBUSH)); s.play(CardType.AMBUSH, 12); assertEquals(0, s.hand().mana)
        s.own("e2e3"); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500); assertEquals("the price it had", 1, s.hand().mana)
    }
    @Test fun marchingOrdersAndPaydayLastLonger() {
        val s = sim(listOf(CardType.MARCHING_ORDERS, CardType.PAYDAY), mapOf(CardType.MARCHING_ORDERS to 2, CardType.PAYDAY to 3)); s.play(CardType.MARCHING_ORDERS); s.play(CardType.PAYDAY)
        assertEquals(listOf(5, 8), s.dg.lying(W).map { it.left })
    }
    @Test fun theChestPaysMore() {
        val s = sim(listOf(CardType.TREASURE_CHEST), mapOf(CardType.TREASURE_CHEST to 3), gems = 1); assertTrue(s.play(CardType.TREASURE_CHEST)); assertEquals(4, s.dg.coming(W)); assertEquals(Msg("task_treasure", 4), s.dg.task()!!.msg)
        s.hand().make(CardType.TREASURE_CHEST, 1); s.own("e2e3"); s.bot(); assertEquals("four and the gem of the turn", 5, s.hand().mana)
        // What does not fit is lost (owner, 01-01); only when nothing fits it stays in the hand.
        for (g in 2..4) { val x = sim(listOf(CardType.TREASURE_CHEST), mapOf(CardType.TREASURE_CHEST to 3), gems = g); assertNull("$g", x.dg.whyNot(W, CardType.TREASURE_CHEST)); assertTrue(x.play(CardType.TREASURE_CHEST)); x.own("e2e3"); x.bot(); assertEquals("$g", 5, x.hand().mana) }
        val full = sim(listOf(CardType.TREASURE_CHEST), mapOf(CardType.TREASURE_CHEST to 3), gems = 5); assertEquals(Msg("no_use_treasure_chest_full", 4), full.dg.whyNot(W, CardType.TREASURE_CHEST))
    }
    @Test fun thePouchGrowsMore() {
        val s = sim(listOf(CardType.BIGGER_POUCH), mapOf(CardType.BIGGER_POUCH to 3), setup = two); s.play(CardType.BIGGER_POUCH); assertEquals(8, s.hand().manaMax)
        assertEquals(8, s.again().hand().manaMax)
        s.own("e2e3"); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500); assertEquals(5, s.hand().manaMax); assertEquals(5, s.hand().mana); assertTrue(CardType.BIGGER_POUCH in s.hand().cards)
        s.hand().extra = 4; s.hand().gainMana(9); s.play(CardType.BIGGER_POUCH); assertEquals("never over ten", 10, s.hand().manaMax)
    }
    private fun Sim.shown(c: CardType) = events.count { it.e.id == "hint_shown" && it.e.data["card"] == c.id }
    @Test fun theSpyGoesOn() {
        val s = sim(listOf(CardType.SPY), mapOf(CardType.SPY to 2)); s.play(CardType.SPY); assertEquals(listOf(DungeonGame.Lying(W, CardType.SPY, 2, 2)), s.dg.lying(W)); assertEquals("no_new", s.dg.whyNot(W, CardType.SPY)!!.key)
        fun plan() = s.events.last { it.e.id == "hint_shown" }.e.data["foe"]
        var foe = plan(); s.own("a2a3"); if (s.dg.guardPrompt) s.dg.keepMove(); assertEquals("he plays what the Spy saw", foe, s.bot()); s.step(3000)
        assertEquals(2, s.shown(CardType.SPY)); assertEquals(1, s.dg.lying(W).single().left); assertEquals(CardType.SPY, s.dg.hintNow!!.card); foe = plan()
        s.own("h2h3"); assertTrue(s.dg.lying(W).isEmpty()); assertEquals(foe, s.bot()); s.step(3000); assertEquals("it is over", 2, s.shown(CardType.SPY))
    }
    @Test fun loosePiecesAndColorsGoOn() {
        val s = sim(listOf(CardType.LOOSE_PIECES, CardType.TRUE_COLORS), mapOf(CardType.LOOSE_PIECES to 2, CardType.TRUE_COLORS to 2), setup = two, fen = "4k3/p6p/8/3n4/8/5N2/P6P/3RK3 w - - 0 1")
        s.play(CardType.LOOSE_PIECES); s.play(CardType.TRUE_COLORS); assertEquals(setOf(3, 2), s.dg.lying(W).map { it.left }.toSet())
        s.own("a2a3"); s.own("h7h6"); s.step(3000); assertEquals(2, s.shown(CardType.LOOSE_PIECES)); assertEquals(2, s.shown(CardType.TRUE_COLORS)); assertEquals(setOf(CardType.LOOSE_PIECES, CardType.TRUE_COLORS), s.dg.hintsNow().map { it.card }.toSet())
        s.board = s.without(s.board, "f3"); s.step(800); assertTrue("the colours of this turn", s.dg.shades().isNotEmpty()); s.board = s.dg.game.position.placement; s.step(1500)
        // Left and gone on with: the same turns, once each.
        val t = s.again(); t.step(3000); assertEquals(s.dg.lying(W), t.dg.lying(W)); assertEquals(2, t.dg.hintsNow().size)
        s.own("a3a4"); s.own("h6h5"); s.step(3000); assertEquals(listOf(CardType.LOOSE_PIECES), s.dg.hintsNow().map { it.card })
        // A move taken back gives its turn back; the turn in which it was played gives the card back.
        s.dg.takeBackButton(2); s.board = s.dg.game.position.placement; s.step(3000); assertEquals(setOf(2, 1), s.dg.lying(W).map { it.left }.toSet())
        s.dg.takeBackButton(2); s.board = s.dg.game.position.placement; s.step(3000); assertTrue(s.dg.lying(W).isEmpty()); assertTrue("${s.hand().cards}", s.hand().cards.containsAll(listOf(CardType.LOOSE_PIECES, CardType.TRUE_COLORS)))
    }
    @Test fun theBallTriesMore() {
        val s = sim(listOf(CardType.CRYSTAL_BALL), mapOf(CardType.CRYSTAL_BALL to 2)); s.play(CardType.CRYSTAL_BALL); val from = s.board; assertEquals(Msg("task_crystal_ball_more", 3), s.dg.task()!!.msg)
        for ((n, m) in listOf("e2e4", "d2d4", "g1f3").withIndex()) { s.own(m); s.step(3000); assertTrue(m, s.dg.guardPrompt); assertNotNull(m, s.dg.ball!!.answer); s.board = from; s.step(2500); if (n == 0) { assertEquals(CardType.CRYSTAL_BALL, s.dg.task()!!.card); assertEquals(2, s.again().dg.ball!!.tries) } }
        assertNull("three were tried", s.dg.ball); assertEquals(3, s.count("ball_answer"))
    }
    @Test fun theScalesTakeBackMore() {
        val fen = "4k3/p6p/8/8/8/5N2/P6P/4K3 w - - 0 1"; val s = sim(listOf(CardType.SECOND_OPINION), mapOf(CardType.SECOND_OPINION to 2), setup = two, fen = fen); s.calc = { p -> p.legalMoves.associate { it.uci to if (it.from == "f3") .3f else .6f } }
        s.play(CardType.SECOND_OPINION); val from = s.board; for (m in listOf("f3d2", "f3h4")) { s.own(m); s.step(3000); assertTrue(m, s.dg.guardPrompt); s.board = from; s.step(2500) }
        assertNull(s.dg.scales); assertEquals(2, s.count("weighed")); s.own("f3d2"); s.step(2000); assertEquals("the third move stands", 1, s.dg.game.moves.size); assertFalse(s.dg.guardPrompt)
    }
    @Test fun theWorstFrogHopsAway() {
        val s = sim(listOf(CardType.THREE_DOORS), mapOf(CardType.THREE_DOORS to 3), gems = 1); assertTrue(s.play(CardType.THREE_DOORS)); s.step(2000); val d = s.dg.doors!!
        assertEquals(3, d.moves.size); assertNotNull(d.away); assertNotEquals(d.best, d.away); assertEquals(2, s.dg.openDoors(s.time).size); assertEquals(4, s.dg.marks.size); assertEquals("task_two_doors", s.dg.task()!!.msg.key)
        assertEquals(d.away, s.again().dg.doors!!.away)
        s.own(d.moves[d.away!!].uci); assertNull("it was no choice any more", s.dg.doorAnswer!!.taken)
    }
    @Test fun moreCardsToPick() {
        val s = sim(listOf(CardType.PICK_A_CARD, CardType.SPY), mapOf(CardType.PICK_A_CARD to 2), setup = solo); s.play(CardType.PICK_A_CARD); val three = s.dg.choice!!.options; assertEquals(3, three.size)
        s.dg.choose(1); s.step(500); assertEquals("two are left", three - three[1], s.dg.choice!!.options); s.dg.choose(0); s.step(500); assertNull(s.dg.choice)
        assertEquals(setOf(CardType.SPY, three[1], three[0]), s.hand().cards.toSet())
        // With a full hand the second one waits for a place.
        val f = sim(listOf(CardType.PICK_A_CARD, CardType.SPY, CardType.PAYDAY, CardType.MARCHING_ORDERS), mapOf(CardType.PICK_A_CARD to 3)); f.play(CardType.PICK_A_CARD); f.dg.choose(0); f.step(300); f.dg.choose(0); f.step(300)
        assertNull("no room for a third", f.dg.choice); assertEquals(4, f.hand().cards.size); assertNotNull(f.hand().next)
        // All of it goes back.
        val b = sim(listOf(CardType.PICK_A_CARD), mapOf(CardType.PICK_A_CARD to 3), setup = two); b.play(CardType.PICK_A_CARD); repeat(3) { b.dg.choose(0); b.step(300) }; assertNull(b.dg.choice); assertEquals(3, b.hand().cards.size)
        b.own("e2e3"); b.dg.takeBackButton(1); b.board = b.dg.game.position.placement; b.step(1500); assertEquals(listOf(CardType.PICK_A_CARD), b.hand().cards)
    }

    // 3. The Upgrade card.

    private val UP = CardType.UPGRADE
    @Test fun aCardGetsStronger() {
        val s = sim(listOf(CardType.SPY, UP, CardType.SHIELD), gems = 5, setup = two); assertTrue(s.play(UP)); assertEquals(listOf(CardType.SPY, CardType.SHIELD), s.dg.choice!!.options); assertEquals(2, s.hand().mana)
        s.dg.choose(1); s.step(500); assertNull(s.dg.choice); assertEquals(2, s.hand().version(CardType.SHIELD)); assertEquals(1, s.hand().version(CardType.SPY)); assertEquals(listOf(CardType.SPY, CardType.SHIELD), s.hand().cards)
        assertEquals("task_upgrade", s.dg.task()!!.msg.key); assertEquals(2, s.events.single { it.e.id == "card_upgraded" }.e.data["version"]); assertEquals(2, s.again().hand().version(CardType.SHIELD))
        // The same turn it can be played, with its better odds.
        s.play(CardType.SHIELD, 18); assertEquals(8, s.dg.lying(W).single().left)
        // The turn taken back: both cards, all gems and the plain Shield again.
        s.own("e2e3"); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500)
        assertEquals(1, s.hand().version(CardType.SHIELD)); assertEquals(5, s.hand().mana); assertTrue(s.hand().cards.containsAll(listOf(CardType.SPY, UP, CardType.SHIELD)))
    }
    @Test fun twiceAndNoMore() {
        val s = sim(listOf(UP, CardType.SPY), mapOf(CardType.SPY to 2)); s.play(UP); s.dg.choose(0); s.step(500); assertEquals(3, s.hand().version(CardType.SPY))
        val full = sim(listOf(UP, CardType.SPY), mapOf(CardType.SPY to 3)); assertEquals(Msg("no_use_upgrade"), full.dg.whyNot(W, UP)); assertFalse(full.dg.playCard(W, 0)); assertEquals(5, full.hand().mana)
        val alone = sim(listOf(UP)); assertEquals("never itself", "no_use_upgrade", alone.dg.whyNot(W, UP)!!.key)
        assertEquals("three gems", 3, rules.cost(UP)); assertFalse(rules.upgrades(UP)); assertTrue(UP in rules.botNever)
    }
    @Test fun notChosenYet() {
        val s = sim(listOf(UP, CardType.SPY), gems = 4); s.play(UP); assertNotNull(s.dg.choice)
        val t = s.again(); assertNull(t.dg.choice); assertEquals(setOf(UP, CardType.SPY), t.hand().cards.toSet()); assertEquals(4, t.hand().mana); assertTrue("it can be played again", t.dg.whyNot(W, UP) == null)
        s.dg.dropChoice(); s.step(500); assertNull(s.dg.choice); assertEquals(setOf(UP, CardType.SPY), s.hand().cards.toSet()); assertEquals(4, s.hand().mana); assertEquals(1, s.hand().version(CardType.SPY))
        s.play(UP); s.own("e2e3"); assertNull("moved instead", s.dg.choice); assertTrue(UP in s.hand().cards); assertEquals(1, s.hand().version(CardType.SPY))
    }
    @Test fun whereItComes() {
        assertTrue(UP in rules.deck(false, false)); assertTrue(UP in rules.deck(false, false, true)); assertFalse(UP in rules.deck(true, false))
        fun drawn(g: Int, start: (Sim) -> Unit) = Sim(solo, FallbackEngine(kotlin.random.Random(g)), g).also(start).let { s -> s.run(60); s.events.any { it.e.data["card"] == UP.id || it.e.data["to"] == UP.id } }
        val came = (1..40).count { g -> drawn(g) {} }; println("UPGRADE came in $came of 40"); assertTrue("it comes", came > 0)
        assertFalse("not in a first game", (1..12).any { g -> drawn(g) { it.dg.startHandFixed = true } })
    }

    // 4. Cards that begin stronger against a much stronger opponent.

    @Test fun theBiggerTheGapTheMoreCards() {
        val all = rules.upgradable(false); assertEquals(15, all.size); assertEquals(16, rules.upgradable(true).size)
        assertEquals(listOf(0, 0, 3, 3, 6, 10, 15, 15), listOf(-300, 199, 200, 399, 400, 600, 800, 1600).map { rules.gapCards(it, false) }); assertEquals(16, rules.gapCards(900, true))
        assertEquals("rules.json and the defaults", Rules().upgradeGap, rules.upgradeGap)
        val mine = listOf(CardType.PAYDAY, CardType.SPY, CardType.BIGGER_POUCH, CardType.SHIELD)
        assertEquals("the first of the draw", mine.take(3).toSet(), rules.helpCards(rules.advised(285, false), false, mine).let(Hand::versions).keys.toSet())
        assertEquals("filled up", 6, rules.helpCards(rules.advised(325, false), false, mine).let(Hand::versions).keys.toList().toSet().size); assertTrue(rules.helpCards(rules.advised(325, false), false, mine).let(Hand::versions).keys.toList().containsAll(mine)); assertTrue(rules.helpCards(rules.advised(0, false), false, mine).let(Hand::versions).keys.toList().isEmpty())
    }
    @Test fun theyBeginStronger() {
        val mine = listOf(CardType.SHIELD, CardType.SPY, CardType.PAYDAY); val g = solo.stronger(rules, 430, mine); assertEquals(mine.associateWith { 2 }, Hand.versions(g.white.versions)); assertEquals("", g.black.versions)
        assertEquals(g, GameSetup.parse(g.toJson().toString()))
        val s = Sim(g, FallbackEngine(Random(3)), 3, rules, latency = 100); s.step(3000); assertEquals(2, s.hand().version(CardType.SHIELD)); assertEquals(1, s.hand().version(CardType.AMBUSH))
        // Left and gone on with, and no Upgrade beside them.
        assertEquals(s.hand().versions, s.again().hand().versions)
        for (n in 1..8) { val x = Sim(g, FallbackEngine(Random(n)), n, rules).run(60); assertTrue(x.events.none { it.e.data["card"] == UP.id || it.e.data["to"] == UP.id }) }
    }
    @Test fun notInOtherGames() {
        val mine = listOf(CardType.SHIELD); fun none(g: GameSetup) = assertEquals("" to "", g.white.versions to g.black.versions)
        none(solo.stronger(rules, null, mine)); none(solo.stronger(rules, 800, mine)); none(two.stronger(rules, 100, mine)); none(NewGame(help = HelpChoice.NONE, level = 2200).build(rules, Random(1)).stronger(rules, 600, mine))
        // The next game is weighed again.
        none(solo.stronger(rules, 300, mine).stronger(rules, 790, mine))
    }
    /** Which cards begin upgraded is chance, another draw for every game; as many as before, each of them as likely (owner 2027-01-02). */
    @Test fun whichCardsIsChance() {
        val all = rules.upgradable(false).toSet(); val draws = (1..600).map { rules.draw(false, Random(it)) }; assertTrue(draws.all { it.toSet() == all && it.size == all.size })
        val sets = draws.map { Hand.versions(rules.helpCards(Helping.SOME, false, it)) }; assertTrue(sets.all { it.size == 3 && it.values.toSet() == setOf(2) }); assertTrue(sets.map { it.keys }.toSet().size > 200)
        for (c in all) assertTrue("${c.id} ${sets.count { c in it }}", sets.count { c in it } in 80..160)
        val src = File("src/main/java/io/github/excusemi/dungeonchess"); assertTrue("a new draw for a new game and a rematch", "it.draw(hourglass, Random.Default)" in File(src, "NewGame.kt").readText())
        File(src, "GameActivity.kt").readText().let { assertTrue("made even on the way", "dg.pliesPlayed, rules().draw(" in it); assertTrue("shown before the first move", "!cameBack) showStronger(::askBook)" in it) }
        val r = Ratings(); assertNull("no game yet", r.level("me", Mode.ALLIES))
    }

    // 5. The faces.

    @Test fun theWordsOfTheStrongerCards() {
        for (lang in listOf("values", "values-nl")) { val t = File("src/main/res/$lang/cards_strings.xml").readText(); fun of(k: String) = Regex("<string name=\"$k\">(.*?)</string>").find(t)?.groupValues?.get(1)
            for (c in rules.upgrades.keys) { val f = of("card_face_up_" + c.id); val h = of("card_help_up_" + c.id)
                // A lower price stands on the face, in the light.
                if (c in rules.upgradeCosts) { val l = of("card_face_less_" + c.id)!!; assertEquals("$lang ${c.id}", "%1\$s", l.split('*')[1]); assertFalse("never the old price", "%2" in l) }
                // Of the Ambush only the price gets better.
                if (c == CardType.AMBUSH) { assertNull(f); assertNull(h); continue }
                assertEquals("$lang ${c.id}: one part in the light", 2, f!!.count { it == '*' }); assertNotNull("$lang ${c.id}", h); assertFalse('*' in h!!)
                if (c != CardType.THREE_DOORS) { assertTrue("$lang ${c.id}", "%1\$d" in f && "%1\$d" in h); assertTrue("the number is in the light", "%1\$d" in f.split('*')[1]) } } }
    }
    @Test fun everyKindHasItsOwnLight() {
        val kinds = rules.upgrades.keys.map { io.github.excusemi.dungeonchess.fx.hand.Frame.of(it.ordinal) }.toSet(); assertEquals(5, kinds.size); val art = File("src/main/res/drawable-nodpi"); for (k in rules.upgrades.keys) for (n in 2..3) assertTrue("${k.id} $n", File(art, "card_${k.id}_$n.webp").isFile); assertEquals(5, kinds.map { it.light }.toSet().size)
        val i = io.github.excusemi.dungeonchess.fx.hand.CardInfo; val was = i.rules to i.costs
        try { i.rules = rules; i.costs = CardType.entries.map { rules.cost(it) }.toIntArray()
            assertEquals(listOf(3, 2, 1), (1..3).map { i.cost(CardType.AMBUSH.ordinal, it) }); assertEquals(listOf(2, 2, 1), (1..3).map { i.cost(CardType.THREE_DOORS.ordinal, it) })
        } finally { i.rules = was.first; i.costs = was.second }
    }

    /** The cards look above the player's own level, not above a fixed 800. */
    @Test fun everyPlayerSitsAtHisOwnLevel() {
        val s = GameSetup(PlayerSetup(who = "a", elo = NewGame.HUMAN_ELO), PlayerSetup(PlayerKind.MAIA, 1800, slot = 2))
        val on = s.leveled { if (it == "a") 1640 else null }
        assertEquals(1640, on.white.elo); assertEquals(1800, on.black.elo)
        assertEquals(NewGame.HUMAN_ELO, s.leveled { null }.white.elo)
        val guest = s.copy(white = s.white.copy(who = "")).leveled { 1640 }
        assertEquals(NewGame.HUMAN_ELO, guest.white.elo)
        val two = GameSetup(PlayerSetup(who = "a"), PlayerSetup(who = "b", slot = 2)).leveled { if (it == "a") 1500 else 900 }
        assertEquals(1500, two.white.elo); assertEquals(900, two.black.elo)
    }

    /** Stronger cards look further above the player (measured 12-31), in the game itself too. */
    @Test fun strongerCardsGiveStrongerHints() {
        assertEquals(listOf(1550, 1800, 2100), (1..3).map { rules.hintElo(1200, it) }); assertEquals(listOf(2350, 2600, 2600), (1..3).map { rules.hintElo(2000, it) })
        assertEquals("never less than the plain card", listOf(2650, 2650, 2650), (1..3).map { rules.hintElo(2300, it) }); assertEquals(1500, rules.hintElo(600, 1))
        for (c in listOf(CardType.ADVISOR, CardType.THREE_DOORS)) for (v in 1..3) { val asked = java.util.Collections.synchronizedList(ArrayList<Int>()); val f = FallbackEngine(Random(1))
            val e = object : Engine { override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, elo: Int, oppoElo: Int): Analysis { asked += elo; return f.analyze(position, elo, oppoElo) } }
            val s = Sim(two, e, 5, rules, latency = 100); s.step(3000); s.hand().restore(listOf(c), 5); s.hand().versions += mapOf(c to v); s.step(400); asked.clear()
            assertTrue(s.play(c, 15)); val me = s.dg.setup.white.elo; assertTrue("$c $v: $asked", rules.hintElo(me, v) in asked); for (o in 1..3) if (rules.hintElo(me, o) != rules.hintElo(me, v)) assertFalse("$c $v: $asked", rules.hintElo(me, o) in asked) }
    }
}
