package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** "You can play the game the way you set it up": the dialog's choices against the running game. */
class NewGameTest {
    private val rules = Rules()

    /** Answers at once and remembers which strengths were asked for. */
    private class Spy(seed: Int) : Engine {
        val inner = FallbackEngine(Random(seed)); val elos = mutableSetOf<Pair<Boolean, Int>>()
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis { elos += (position.sideToMove == PieceColor.WHITE) to elo; return inner.analyze(position, elo, oppoElo) }
    }

    /** Every combination of the dialog. */
    private fun all(): List<NewGame> {
        val out = mutableListOf<NewGame>()
        for (two in listOf(false, true)) for (side in Side.entries) for (battle in listOf(false, true)) for (level in if (two) listOf(600) else listOf(600, 2200))
            for (help in HelpChoice.entries) for (to in if (two) listOf(1, 2) else listOf(1)) for (hers in listOf(true, false)) for (clock in listOf(false, true))
                out += NewGame(two = two, name1 = "Saar", name2 = "Tom", side = side, battle = battle, level = level, help = help, helpTo = to, bonusTo = if (battle) to else 0,
                    custom1 = Help(startCards = 4, manaMax = 6), custom2 = NewGame.NONE.copy(threats = ThreatHelp.ALWAYS), clock = clock, clockMinutes = 10, botSpeed = "fast", maiaCards = hers, amount1 = if (to == 1) Amount.ON else Amount.NONE, amount2 = if (to == 1) Amount.NONE else Amount.ON)
        return out
    }

    private fun check(n: NewGame, s: GameSetup) {
        val oneWhite = s.white.slot == 1
        val p1 = s[oneWhite]; val p2 = s[!oneWhite]
        assertEquals("$n", n.two, s.twoHumans)
        if (n.side != Side.RANDOM) assertEquals("$n", n.side == Side.WHITE, oneWhite)
        assertEquals(PlayerKind.HUMAN, p1.kind); assertEquals("Saar", p1.name)
        if (n.two) assertEquals("Tom", p2.name) else { assertEquals(PlayerKind.MAIA, p2.kind); assertEquals(n.level, p2.elo) }
        assertEquals(n.battle, s.battle)
        assertEquals(n.clock, s.clock); assertEquals("fast", s.botSpeed)
        val (h1, h2) = n.helps(rules)
        assertEquals(h1, p1.help); assertEquals(h2, p2.help)
        // Who gets help is who was chosen.
        if (n.battle) assertTrue(p1.help.cards == n.battleCards && p2.help.cards == n.battleCards && p1.help.threats == ThreatHelp.OFF && p2.help.threats == ThreatHelp.OFF && p1.help.guardMax == 0)
        else when (n.help) {
            HelpChoice.LEARNER, HelpChoice.TOUGH -> { val one = !n.two || n.helpTo == 1; assertEquals(one, p1.help.cards); assertEquals(if (n.two) !one else n.maiaCards, p2.help.cards) }
            HelpChoice.EQUAL -> assertTrue(p1.help.cards && (p2.help.cards || !n.two && !n.maiaCards))
            HelpChoice.ALLIES -> { assertEquals(n.amount(1), p1.help.amount); assertEquals(if (n.two) n.amount2 else Amount.NONE, p2.help.amount) }
            HelpChoice.NONE -> assertTrue(!p1.help.cards && !p2.help.cards)
            HelpChoice.CUSTOM -> { assertEquals(if (n.two) 3 else 4, p1.help.startCards); assertEquals(ThreatHelp.ALWAYS, p2.help.threats) }
        }
        assertEquals(if (n.battle && n.dice && n.bonusTo == 1) 2 else 0, p1.attack); assertEquals(if (n.battle && n.dice && n.bonusTo == 2) 2 else 0, p2.attack)
        assertEquals(!n.two && !oneWhite, s.flipScreen)
    }

    @Test fun everyChoiceReachesTheSetup() {
        val list = all()
        for (n in list) {
            assertEquals(n, NewGame.parse(n.toJson().toString()))
            val s = n.build(rules, Random(3))
            check(n, s)
            // Into the game and back out: nothing lost, and the dialog shows the same choices for this game.
            assertEquals(s, GameSetup.parse(s.toJson().toString()))
            val back = if (n.two && !n.battle && n.help == HelpChoice.CUSTOM) n.copy(custom1 = n.custom1.capped(3), custom2 = n.custom2.capped(3)) else n  // two players: three cards
            assertEquals("$n", back, NewGame.from(s, n))
        }
        println("${list.size} combinations")
    }

    @Test fun theRunningGameStartsWithExactlyThat() {
        val list = all().filter { !it.clock }
        for ((i, n) in list.withIndex()) {
            val s = n.build(rules, Random(i))
            val spy = Spy(i)
            val sim = Sim(s, spy, i, latency = 50)
            sim.step(3000)
            val dg = sim.dg
            check(n, dg.setup)
            assertEquals(1, sim.count(Ev.GAME_START))
            for (c in PieceColor.entries) {
                val p = s[c == PieceColor.WHITE]
                assertEquals(p.kind == PlayerKind.MAIA, dg.isBot(c))
                assertEquals("$n $c", if (p.help.cards) minOf(p.help.startCards, p.help.cap) else 0, sim.count(Ev.DEAL, c))
                assertEquals(p.help.cards, dg.hands.getValue(c).enabled)
            }
            // Maia moves first when she is White, at her own level; a person is waited for.
            sim.step(4000)
            val maiaWhite = !n.two && s.white.kind == PlayerKind.MAIA
            // With cards she may play one first.
            var w = 0
            while (maiaWhite && w++ < 20 && dg.marks.none { it.color == Colors.BOT && it.from != null }) sim.step(1000)
            assertEquals("$n", maiaWhite, dg.marks.any { it.color == Colors.BOT && it.from != null })
            if (maiaWhite) assertTrue("${spy.elos}", true to n.level in spy.elos)
            // Help goes to the chosen player only: the missions follow it.
            if (n.battle || n.help == HelpChoice.NONE) assertTrue("$n", dg.missions.isEmpty())
            if (!n.battle && n.help == HelpChoice.LEARNER) { val you = if (n.two) (if (s.white.help.cards) PieceColor.WHITE else PieceColor.BLACK) else if (dg.isBot(PieceColor.WHITE)) PieceColor.BLACK else PieceColor.WHITE; assertTrue(dg.isHelped(you)); assertFalse(dg.isHelped(you.opposite)) }
        }
        println("${list.size} games started")
    }

    /** Full games over pairs of choices: they end, and with the same setup as they began. */
    @Test fun gamesPlayOnToTheEnd() {
        val out = StringBuilder()
        var i = 0
        for (two in listOf(false, true)) for (side in listOf(Side.WHITE, Side.BLACK)) for (help in HelpChoice.entries) {
            i++
            val n = NewGame(two = two, side = side, help = help, level = if (i % 4 < 2) 600 else 2200, helpTo = 1 + i % 2, clock = i % 5 == 0, custom1 = Help(), custom2 = Help())
            val s = n.build(rules)
            val sim = Sim(s, Spy(i), i, latency = 50).run(1500)
            val r = sim.dg.ended
            assertTrue("game $i did not end after ${sim.dg.game.moves.size} plies, ${sim.dg.status} ${sim.dg.game.position.fen} question=${sim.dg.question != null} guard=${sim.dg.guardPrompt} $n", r != null)
            assertEquals(s, sim.dg.setup)
            val luck = sim.events.filter { e -> e.e.id == Ev.CARD_PLAY && CardType.entries.first { it.id == e.e.data["card"] }.luck }; val rolls = sim.rolls.values.sum()
            // The flag may fall while the last one still waits for a choice.
            val cut = luck.isNotEmpty() && sim.events.first { it.e.id == Ev.GAME_END }.at - luck.last().at < 3000
            assertTrue("only luck cards roll: ${luck.size} played, $rolls rolled", rolls == luck.size || cut && rolls == luck.size - 1)
            out.append("$i two=$two $side $help level=${n.level}: ${r!!.reason} ${r.winner} in ${sim.dg.game.moves.size} plies\n")
        }
        println(out)
        java.io.File("build/games.txt").writeText(out.toString())
    }

    @Test fun rematchAndSwapKeepTheRest() {
        for (n in all().filter { !it.clock }) {
            val s = n.build(rules, Random(1))
            val again = s.rematch(Random(5))
            if (n.side != Side.RANDOM) assertEquals(s, again) else assertTrue(again == s || again == s.copy(white = s.black, black = s.white))
            val sw = s.swapped()
            assertEquals(s.white, sw.black); assertEquals(s.black, sw.white)
            assertEquals(s.copy(white = sw.white, black = sw.black, random = false), sw)
        }
        // "Verrassing" draws again: both sides come up.
        val s = NewGame(side = Side.RANDOM).build(rules, Random(2))
        assertEquals(setOf(true, false), (1..30).map { s.rematch(Random(it)).white.slot == 1 }.toSet())
    }

    @Test fun aContinuedGameIsTheSameGame() {
        val s = NewGame(side = Side.BLACK, clock = true, level = 1000).build(rules); val withMissions = rules.copy(missions = true)
        val a = Sim(s, Spy(4), 4, withMissions, latency = 50).run(16)
        val saved = JSONObject(JSONObject().put("setup", a.dg.setup.toJson()).put("fen", a.dg.game.position.fen).put("state", a.dg.saveState()).toString())
        val b = Sim(GameSetup.parse(saved.getJSONObject("setup").toString()), Spy(5), 5, withMissions, latency = 50)
        b.dg.game.newGame(saved.getString("fen")); b.dg.restore(saved.getJSONObject("state"))
        b.board = saved.getString("fen").substringBefore(' ')
        b.step(3000)
        assertEquals(a.dg.setup, b.dg.setup)
        assertEquals(a.dg.pliesPlayed, b.dg.pliesPlayed)
        assertEquals(a.dg.guardsUsedBy(PieceColor.BLACK), b.dg.guardsUsedBy(PieceColor.BLACK))
        assertTrue(b.dg.clockMs.getValue(PieceColor.BLACK) <= a.dg.clockMs.getValue(PieceColor.BLACK))
        assertEquals(a.dg.hands.getValue(PieceColor.BLACK).mana, b.dg.hands.getValue(PieceColor.BLACK).mana)
        // The same mission, as far as it was.
        assertTrue(a.dg.missions.isNotEmpty())
        for ((c, m) in a.dg.missions) assertEquals(m.save().toString(), b.dg.missions.getValue(c).save().toString())
        for (c in PieceColor.entries) assertEquals(a.dg.saveState().getJSONObject(c.name).getInt("moves"), b.dg.saveState().getJSONObject(c.name).getInt("moves"))
    }

    /** The short game of up to 0.9 (25 moves each): who had it on gets a normal game, with everything else as he left it. */
    @Test fun aStoredShortGameIsANormalOne() {
        val n = NewGame(name1 = "Emma", side = Side.BLACK, level = 1000, who1 = "p1"); assertEquals(n, NewGame.parse(n.toJson().put("short", true).toString()))
        assertEquals(NewGame().own(n.own()), NewGame().own(n.own().put("short", true)))
        val s = n.build(rules); val old = s.toJson().apply { for (p in listOf("white", "black")) getJSONObject(p).put("shortGame", true) }
        assertEquals(s, GameSetup.parse(old.toString()))
    }

    /** Begun as a short game in 0.9 and put away close to its end: it goes on past 25 moves with the same cards and gems. */
    @Test fun aSavedShortGameGoesOn() {
        for (two in listOf(false, true)) {
            var a: Sim? = null
            for (seed in 1..30) { val s = Sim(NewGame(two = two).with(Mode.ALLIES).build(rules), Spy(seed), seed, latency = 50).run(46); if (s.dg.ended == null && s.dg.pliesPlayed >= 44) { a = s; break } }
            val x = a!!.dg; val setup = x.setup.toJson().apply { for (p in listOf("white", "black")) getJSONObject(p).put("shortGame", true) }; val state = x.saveState().put("minutes", 31.5)
            val b = Sim(GameSetup.parse(setup.toString()), Spy(5), 5, latency = 50); b.dg.game.newGame(x.saveFen); b.board = x.saveFen.substringBefore(' '); b.dg.restore(JSONObject(state.toString())); b.step(3000)
            assertEquals(x.setup, b.dg.setup); assertNull(b.dg.ended)
            for (c in PieceColor.entries) { val was = x.saveState().optJSONObject(c.name); val now = b.dg.saveState().optJSONObject(c.name); for (k in listOf("cards", "mana")) assertEquals("$c $k", was?.opt(k)?.toString(), now?.opt(k)?.toString()); if (c == PieceColor.WHITE || two) assertTrue(b.dg.hands.getValue(c).enabled) }
            b.run(20); assertTrue("two=$two ${b.dg.ended?.reason} at ${b.dg.pliesPlayed}", b.dg.pliesPlayed > 50 || b.dg.ended?.reason in setOf(Ev.CHECKMATE, Ev.STALEMATE, Ev.DRAW_REPETITION))
        }
    }

    @Test fun anOldSavedSetupStillLoads() {
        // 0.3: no names, slots, battle or random; Black against Maia, Leerling.
        val old = JSONObject(rules.apply(Preset.LEARNER, GameSetup(PlayerSetup(PlayerKind.MAIA, 1400), PlayerSetup(PlayerKind.HUMAN, 800))).let { s -> s.copy(black = s.black.copy(help = s.black.help.copy())) }.toJson().toString())
        for (k in listOf("battle", "random")) old.remove(k)
        old.put("dice", true)
        for (p in listOf("white", "black")) for (k in listOf("name", "slot", "attack", "drawEvery")) old.getJSONObject(p).remove(k)
        val n = NewGame.from(GameSetup.parse(old.toString()))
        assertEquals(NewGame(side = Side.BLACK, level = 1400), n)
        assertNull(NewGame.parse("rubbish")); assertNull(NewGame.parse(null))
        assertEquals(NewGame(), NewGame.parse("{}"))
        // Two people, help for the second.
        val two = GameSetup.parse(NewGame(two = true, helpTo = 2).build(rules).toJson().apply { for (p in listOf("white", "black")) getJSONObject(p).remove("slot") }.toString())
        assertEquals(2, NewGame.from(two).helpTo)
    }

    @Test fun changingOneValueMakesItYourOwn() {
        val n = NewGame(two = true, help = HelpChoice.EQUAL).custom(rules, 2) { it.copy(cards = false) }
        val s = n.build(rules)
        assertEquals(HelpChoice.CUSTOM, n.help); assertNull(s.preset)
        assertTrue(s.white.help.cards); assertFalse(s.black.help.cards)
        assertEquals(ThreatHelp.GUARD, s.white.help.threats)
    }

    /** What 0.7 stored may still name a sound pack: it opens all the same. */
    @Test fun aStoredPackDoesNoHarm() {
        val n = NewGame(name1 = "Saar", level = 1000); val old = n.toJson().put("soundPack", "mix")
        assertEquals(n, NewGame.parse(old.toString())); val s = n.build(rules)
        assertEquals(s, GameSetup.parse(s.toJson().put("soundPack", "meme-echt-nl").toString()))
    }

    @Test fun battleIsHiddenButKept() {
        val r = Rules(); assertFalse(r.battleShown); assertEquals(listOf(Mode.ALLIES, Mode.CLASSIC), r.modes); assertEquals(Mode.BATTLE, r.copy(battleShown = true).modes.last())
        val n = NewGame(name1 = "Emma", side = Side.BLACK, battle = true, level = 1400)
        val o = n.offered(r); assertEquals(Mode.ALLIES, o.mode); assertEquals(listOf("Emma", Side.BLACK, 1400), listOf(o.name1, o.side, o.level)); assertEquals(n, n.offered(r.copy(battleShown = true)))
        // Again after a Battle: the same people on the same side, with the helping cards.
        val g = n.build(r); assertTrue(g.battle); val next = g.offered(r)
        assertEquals(Mode.ALLIES, next.mode); assertEquals("Emma", next.black.name); assertEquals(1400, next.white.elo); assertEquals(PlayerKind.MAIA, next.white.kind); assertTrue(next.black.help.cards); assertFalse(next.white.help.cards)
        val two = NewGame(two = true, name1 = "Emma", name2 = "Tom", battle = true).build(r).offered(r); assertEquals("Emma" to "Tom", two.white.name to two.black.name); assertTrue(two.white.help.cards && two.black.help.cards)
        val classic = NewGame().with(Mode.CLASSIC).build(r); assertEquals(classic, classic.offered(r))
    }
}
