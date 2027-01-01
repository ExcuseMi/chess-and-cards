package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class RulesTest {
    @Test fun d20Table() {
        for (r in 1..9) assertEquals(RollTier.LOW, D20.result(r).tier)
        for (r in 10..19) assertEquals(RollTier.HIGH, D20.result(r).tier)
        assertEquals(RollTier.TOP, D20.result(20).tier)
        assertEquals(listOf(CardType.ADVISOR, CardType.HOURGLASS, CardType.AMBUSH, CardType.DOUBLE_OR_NOTHING), CardType.entries.filter { it.luck })
        for ((v, low, mid) in listOf(Triple(2, 4, 17), Triple(3, 1, 16))) { assertEquals(RollTier.LOW, D20.result(low, version = v).tier); assertEquals(RollTier.HIGH, D20.result(low + 1, version = v).tier); assertEquals(RollTier.HIGH, D20.result(mid, version = v).tier); assertEquals(RollTier.TOP, D20.result(mid + 1, version = v).tier) }
        assertEquals(Ev.FUMBLE, D20.result(1).eventId)
        assertEquals(Ev.CRIT, D20.result(20).eventId)
    }

    @Test fun handCapManaAndEarning() {
        val rules = Rules()
        val h = Hand(Help(manaStart = 2, manaMax = 5), Rules().let { it.copy(cardCosts = it.cardCosts + (CardType.SHIELD to 3)) })
        val deck = Deck(rules, clock = false, rnd = Random(1))
        h.gainMana(1) // the first turn's
        assertEquals(3, h.deal(deck).size)
        h.cards.clear(); h.add(CardType.SEER); h.add(CardType.SHIELD); h.add(CardType.TIME_TRAVELLER); h.add(CardType.SEER)
        assertFalse("cap 4", h.add(CardType.SEER))
        // A full hand parks one card in the "next" slot; it joins after a play.
        assertTrue(h.park(CardType.ADVISOR)); assertFalse(h.park(CardType.SEER))
        assertNull("shield costs 3, two gems", h.play(1))
        assertEquals(CardType.SEER, h.play(0))
        assertEquals(0, h.mana)
        assertTrue(h.gainMana(1) > 0); repeat(2) { h.gainMana(1) }
        assertEquals(CardType.SHIELD, h.play(0))
        assertNull("nothing left for the next", h.play(0))
        repeat(5) { h.gainMana(1) }
        assertEquals("max 5", 5, h.mana)
        assertEquals(CardType.TIME_TRAVELLER, h.play(0))
        assertTrue(h.mayEarnFound()); h.earnedFound(); h.earnedFound(); assertFalse(h.mayEarnFound())
        // Hourglass only with a clock.
        assertTrue((1..500).map { deck.draw() }.none { it == CardType.HOURGLASS })
    }

    @Test fun presets() {
        val rules = Rules()
        val s = rules.apply(Preset.LEARNER, GameSetup(PlayerSetup(PlayerKind.MAIA, 1500), PlayerSetup(PlayerKind.HUMAN, 800)))
        assertFalse(s.white.help.cards); assertTrue(s.black.help.cards)
        assertEquals(true, rules.learnerStrongSide(s))
        val e = rules.apply(Preset.EQUAL, s)
        assertEquals(e.white.help, e.black.help)
        val t = rules.apply(Preset.TOUGH, s)
        // Pittig: the human gets sense and one card, no guard; Maia nothing.
        assertEquals(ThreatHelp.OFF, t.white.help.threats); assertFalse(t.white.help.cards)
        assertEquals(ThreatHelp.SENSE, t.black.help.threats); assertEquals(1, t.black.help.startCards); assertEquals(0, t.black.help.guardMax)
        // Sim guards and favour: Learner 6, Equal 5; the stronger side never gets the favour.
        assertEquals(6, s.black.help.guardMax); assertEquals(5, e.white.help.guardMax)
        assertFalse(s.white.help.favour)
        assertEquals(s, GameSetup.parse(s.toJson().toString()))
    }

    @Test fun cardCosts() {
        val r = Rules()
        assertEquals(listOf(4, 2, 2, 1, 3, 2, 2, 1, 2, 0, 2, 1, 1, 1, 5, 3, 3), r.deck(false, true).map { r.cost(it) })
        val h = Hand(Help(manaStart = 3, manaMax = 5), r)
        h.add(CardType.ADVISOR); h.add(CardType.HOURGLASS)
        assertNull("advisor costs 4", h.play(0)); assertEquals(Msg("gems_short", "card_advisor", 2, 2), h.short(CardType.ADVISOR)); assertEquals("on his turn the next gem is nearer", Msg("gems_short_soon", "card_advisor", 2), h.short(CardType.ADVISOR, mine = false)); assertNull(h.short(CardType.SEER))
        assertEquals(CardType.HOURGLASS, h.play(1))
    }

    @Test fun aGemForEveryTurn() {
        for ((p, hs) in Rules().presets) for (help in listOf(hs.first, hs.second)) if (help.cards) {
            val h = Hand(help, Rules())
            for (i in 1..10) { val was = h.mana; h.gainMana(1); assertEquals("$p", minOf(was + 1, h.manaMax), h.mana) }
            assertEquals("every card can be paid", 5, h.manaMax)
        }
        // A saved setup from before, with a gem every second move.
        val old = org.json.JSONObject(GameSetup().toJson().toString()).also { it.getJSONObject("white").put("manaEvery", 2) }
        assertEquals(GameSetup(), GameSetup.parse(old.toString()))
    }

    @Test fun rulesJsonParses() {
        val f = File("src/main/assets/rules.json")
        val r = Rules.parse(f.readText())
        // The start of Card Chess ([StartTest]) and the Shield's die ([ShieldDieTest]) stand only in the file.
        val d = Rules(); assertEquals(d, r.copy(alliesLots = d.alliesLots, firstCards = d.firstCards, firstGames = d.firstGames, shieldDie = d.shieldDie))
    }

    @Test fun botPolicy() {
        val base = BotView(listOf(CardType.ADVISOR, CardType.SHIELD), true, 0.5f, 0.5f, 0, riskyMove = false, shieldActive = false, clock = false, secondsLeft = null)
        assertNull(BotPolicy.choose(base))
        assertEquals(CardType.SHIELD, BotPolicy.choose(base.copy(riskyMove = true)))
        assertEquals(CardType.ADVISOR, BotPolicy.choose(base.copy(expected = 0.35f)))
        assertNull(BotPolicy.choose(base.copy(expected = 0.2f, mayPlay = false)))
    }

    @Test fun variantsShuffleBag() {
        val v = VariantRotation(Random(3))
        val vs = listOf("a", "b", "c")
        val picks = (0 until 30).map { v.pick("e", vs)!! }
        for (i in 0 until 10) assertEquals(vs.toSet(), picks.subList(i * 3, i * 3 + 3).toSet())
        assertTrue(picks.zipWithNext().none { it.first == it.second })
    }
}
