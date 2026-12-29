package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** The three games (0.6.3): Classic is plain chess, in Allies the cards are the only help, Battle has the dragon. */
class AlliesTest {
    private val rules = Rules()
    private fun allies(a: Amount = Amount.ON, b: Amount = Amount.ON, two: Boolean = false, level: Int = 600) = NewGame(help = HelpChoice.ALLIES, amount1 = a, amount2 = b, two = two, level = level)

    @Test fun onlyTheCardsHelp() {
        for (two in listOf(false, true)) for (a in Amount.entries) for (b in if (two) Amount.entries else listOf(Amount.ON)) {
            val s = allies(a, b, two).build(rules)
            for (p in listOf(s.white, s.black)) { assertEquals(ThreatHelp.OFF, p.help.threats); assertEquals(0, p.help.guardMax); assertEquals(0, p.attack) }
            // Against the computer you always have them, whatever was chosen with two.
            assertEquals(if (two) a else Amount.ON, s.white.help.amount); assertEquals(if (two) b else Amount.NONE, s.black.help.amount)
            assertEquals(if (two && a == Amount.NONE && b == Amount.NONE) Mode.CLASSIC else Mode.ALLIES, s.mode)
            assertEquals(s, GameSetup.parse(s.toJson().toString()))
        }
        // A whole game: no warning but the Shield's, no danger light, no dragon, and Maia plays without cards or gems.
        for (seed in 1..6) {
            val n = allies().copy(side = if (seed % 3 == 0) Side.BLACK else Side.WHITE)
            val sim = Sim(n.build(rules), FallbackEngine(kotlin.random.Random(seed)), seed, latency = 50).run(300); val dg = sim.dg
            val her = PieceColor.entries.first { dg.isBot(it) }
            assertFalse(dg.hands.getValue(her).enabled); assertEquals(0, sim.count(Ev.CARD_PLAY, her))
            assertEquals(0, sim.count(Ev.THREAT_SENSE)); assertEquals(0, sim.count(Ev.HANGING_PIECE))
            assertTrue(sim.events.filter { it.e.id == Ev.BLUNDER_GUARD_FIRE }.all { it.e.data["shield"] == true })
            assertTrue(sim.events.none { it.e.data["card"] == CardType.FIRE_DRAGON.id })
        }
    }

    @Test fun classicIsPlainChess() {
        for (two in listOf(false, true)) {
            val n = NewGame(two = two).with(Mode.CLASSIC); assertEquals(Mode.CLASSIC, n.mode)
            val sim = Sim(n.build(rules), FallbackEngine(kotlin.random.Random(3)), 3, latency = 50).run(300)
            assertEquals(Mode.CLASSIC, sim.dg.setup.mode)
            for (id in listOf(Ev.CARD_PLAY, Ev.DEAL, Ev.THREAT_SENSE, Ev.BLUNDER_GUARD_FIRE, Ev.MISSION_SHOWN, Ev.DICE_THROW)) assertEquals(id, 0, sim.count(id))
        }
    }

    @Test fun theDragonLivesInBattle() {
        assertTrue(CardType.FIRE_DRAGON in rules.deck(true, false)); for (p in listOf(false, true)) assertFalse(CardType.FIRE_DRAGON in rules.deck(false, true, p))
        // It is dealt, thrown by both, and the game goes on to its end.
        var hers = 0; var yours = 0
        val r = rules.copy(cardWeights = rules.cardWeights + (CardType.FIRE_DRAGON to 200))
        for (seed in 1..10) {
            val sim = Sim(NewGame(battle = true).build(r), FallbackEngine(kotlin.random.Random(seed)), seed, r, latency = 50).run(500)
            assertNotNull("game $seed ${sim.dg.game.moves.size} ${sim.dg.game.position.fen} ${sim.board} ${sim.dg.status.key} play ${sim.dg.inPlay?.card} fight ${sim.dg.fight?.move?.uci} last ${sim.dg.game.lastMove?.move?.uci} ${sim.events.takeLast(8).map { it.e.id }}", sim.dg.ended ?: sim.dg.game.moves.size.takeIf { it >= 500 })
            for (e in sim.events) if (e.e.id == Ev.CARD_PLAY && e.e.data["card"] == CardType.FIRE_DRAGON.id) if (sim.dg.isBot(e.e.side!!)) hers++ else yours++
        }
        println("dragon in battle: she $hers, you $yours"); assertTrue(hers > 0); assertTrue(yours > 0)
    }

    /** Left while the dragon still flies: the card is back in the hand with its gems. */
    @Test fun leavingWhileTheDragonFlies() {
        val s = NewGame(battle = true).build(rules); val sim = Sim(s, FallbackEngine(kotlin.random.Random(1)), 1, latency = 50)
        sim.dg.forcedHand = listOf(CardType.FIRE_DRAGON); sim.step(2000); sim.dragonHangs = true
        val h = sim.dg.hands.getValue(PieceColor.WHITE); val gems = h.mana
        assertTrue(sim.dg.playCard(PieceColor.WHITE, 0)); val o = sim.dg.saveState().getJSONObject("WHITE")
        assertEquals(CardType.FIRE_DRAGON.id, o.getString("cards")); assertEquals(gems, o.getInt("mana"))
    }

    @Test fun oldChoicesBecomeOneOfTheThree() {
        fun m(n: NewGame) = n.modern().also { assertEquals(it, it.modern()); assertEquals(it, NewGame.parse(it.toJson().toString())) }
        assertEquals(NewGame.FIRST, m(NewGame()))
        assertEquals(listOf(Mode.ALLIES, Amount.ON), m(NewGame(help = HelpChoice.TOUGH)).let { listOf(it.mode, it.amount(1)) })
        assertEquals(Mode.CLASSIC, m(NewGame(help = HelpChoice.NONE)).mode); assertEquals(Mode.BATTLE, m(NewGame(battle = true)).mode)
        assertEquals(listOf(Amount.NONE, Amount.ON), m(NewGame(two = true, helpTo = 2)).let { listOf(it.amount(1), it.amount(2)) })
        assertEquals(listOf(Amount.ON, Amount.ON), m(NewGame(two = true, help = HelpChoice.EQUAL)).let { listOf(it.amount(1), it.amount(2)) })
        assertEquals(Mode.CLASSIC, m(NewGame(help = HelpChoice.CUSTOM)).mode)
        // Somebody always has cards in Allies.
        val n = allies(Amount.ON, Amount.NONE, true); assertEquals(Amount.ON, n.with(1, Amount.NONE).amount(2)); assertEquals(Amount.NONE, n.with(2, Amount.NONE).amount(2))
    }

    /** 0.8 had "a few": a saved choice becomes on, a game that was begun goes on with its own cards, the next one has those of now. */
    @Test fun aFewFromBefore() {
        val old = NewGame.FIRST.toJson().put("amount1", "FEW").put("amount2", "NONE").put("two", true).toString()
        val n = NewGame.parse(old)!!.modern(); assertEquals(Amount.ON, n.amount(1)); assertEquals(Amount.NONE, n.amount(2)); assertEquals(rules.alliesLots.copy(cap = Help.CAP_TWO), n.build(rules).white.help.copy(eval = EvalMode.OFF))
        val off = NewGame.FIRST.copy(two = true, amount1 = Amount.NONE); assertEquals(Amount.ON, off.own(org.json.JSONObject("""{"mode":"ALLIES","amount":"FEW"}""")).amount1)
        assertEquals(Amount.NONE, off.own(org.json.JSONObject("""{"mode":"ALLIES","amount":"NONE"}""")).amount1)
        val few = NewGame.NONE.copy(cards = true, startCards = 1, cap = 3, manaStart = 1, manaMax = 5, earning = true, drawEvery = 6)
        val s = NewGame.FIRST.build(rules).let { it.copy(white = it.white.copy(help = few)) }; val back = GameSetup.parse(s.toJson().toString())
        assertEquals(s, back); assertEquals(Mode.ALLIES, back.mode); assertEquals(Amount.ON, NewGame.from(back).amount(1))
        val sim = Sim(back, FallbackEngine(kotlin.random.Random(2)), 2, latency = 50); sim.step(2000); assertEquals(1, sim.dg.hands.getValue(PieceColor.WHITE).cards.size); sim.run(60)
        assertEquals(rules.alliesLots, back.offered(rules).white.help.copy(eval = EvalMode.OFF)); assertEquals(Side.WHITE, NewGame.from(back.offered(rules)).side)
        val now = NewGame.FIRST.build(rules); assertSame(now, now.offered(rules))
    }

    /** The score of a child of 600 with and without cards, with the real network (ALLIES=games). */
    @Test fun score() {
        val n = System.getenv("ALLIES")?.toInt() ?: return
        val maia = Maia(MaiaTest.JvmNet(java.io.File(System.getProperty("maia.dir") ?: "../../../maia", "maia3-5m.onnx")))
        fun h(k: String, d: Help) = System.getenv(k)?.split("/")?.map(String::toInt)?.let { (s, e, g) -> d.copy(startCards = s, drawEvery = e, manaStart = g) } ?: d
        val r = rules.copy(alliesLots = h("CARDS", rules.alliesLots))
        val out = java.io.File(System.getenv("OUT") ?: "build/allies.txt")
        for (level in (System.getenv("LEVELS") ?: "600").split(",").map(String::toInt)) for (a in (System.getenv("AMOUNTS") ?: "NONE,ON").split(",").map(Amount::valueOf)) {
            var cards = 0
            val pts = (1..n).map { seed ->
                val s = Sim(NewGame(help = HelpChoice.ALLIES, amount1 = a, side = if (seed % 2 == 0) Side.BLACK else Side.WHITE, level = level).build(r), maia, seed, r, latency = 100, playElo = 600).also { it.saves = true; it.follows = true }.run(160)
                val you = PieceColor.entries.first { !s.dg.isBot(it) }; val e = s.dg.ended; cards += s.count(Ev.CARD_PLAY, you)
                if (e != null) (if (e.winner == null) 0.5 else if (e.winner == you) 1.0 else 0.0)
                else maia.analyze(s.dg.game.position, 2200).expected.let { x -> val mine = if (s.dg.game.sideToMove == you) x else 1 - x; if (mine > 0.6f) 1.0 else if (mine < 0.4f) 0.0 else 0.5 }
            }
            val m = pts.average()
            out.appendText("$a ${r.alliesLots.let { "${it.startCards}/${it.drawEvery}/${it.manaStart}" }}, child 600 against $level, $n games: ${"%.2f".format(m)} (+-${"%.2f".format(kotlin.math.sqrt(pts.map { (it - m) * (it - m) }.average() / n))}), ${"%.1f".format(cards / n.toDouble())} cards a game\n")
        }
    }
}
