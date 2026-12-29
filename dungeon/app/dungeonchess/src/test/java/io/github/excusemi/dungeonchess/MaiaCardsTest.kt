package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** Maia plays with cards too: by the same rules, and what the screen says of a card is what it did. */
class MaiaCardsTest {
    private val rules = Rules()
    private fun setup(h: HelpChoice, black: Boolean = false, her: Boolean = true) = NewGame(help = h, side = if (black) Side.BLACK else Side.WHITE, maiaCards = her).build(rules)

    @Test fun theSameRulesAsYou() {
        for (h in listOf(HelpChoice.LEARNER, HelpChoice.EQUAL, HelpChoice.TOUGH)) for (black in listOf(false, true)) {
            val s = setup(h, black); val you = s[!black].help; val her = s[black].help
            assertTrue(her.cards); assertEquals(listOf(you.cap, you.manaStart, you.manaMax), listOf(her.cap, her.manaStart, her.manaMax))
            // A pupil gets more cards than her teacher, and the screen says so; everybody else plays with the same rules.
            if (h == HelpChoice.LEARNER) assertEquals(listOf(2, 8, false), listOf(her.startCards, her.drawEvery, her.earning))
            else assertEquals(listOf(you.startCards, you.drawEvery, you.earning), listOf(her.startCards, her.drawEvery, her.earning))
            assertFalse(setup(h, black, her = false)[black].help.cards)
        }
        assertFalse("no cards for you, none for her", setup(HelpChoice.NONE).black.help.cards)
        assertTrue("on by itself, also for choices saved before", NewGame.parse(NewGame().toJson().apply { remove("maiaCards") }.toString())!!.maiaCards)
        assertFalse(NewGame.parse(NewGame(maiaCards = false).toJson().toString())!!.maiaCards)
    }

    @Test fun wholeGames() {
        val seen = HashSet<CardType>(); var swaps = 0
        for (seed in 1..12) {
            val s = Sim(setup(listOf(HelpChoice.LEARNER, HelpChoice.EQUAL, HelpChoice.TOUGH)[seed % 3], seed % 2 == 0), FallbackEngine(kotlin.random.Random(seed)), seed, rules)
            val her = PieceColor.entries.first { s.dg.isBot(it) }; val h = s.dg.hands.getValue(her); var most = 0; var twice = 0
            s.onStep = { most = maxOf(most, h.cards.size); if (h.cards.toSet().size < h.cards.size) twice++; assertTrue(CardType.TIME_TRAVELLER !in h.held); assertTrue(h.mana in 0..h.manaMax) }
            s.run(70)
            assertTrue("$most", most <= h.help.cap); assertEquals("never two of a kind", 0, twice)
            val plays = s.events.filter { it.e.id == Ev.CARD_PLAY && it.e.side == her }; seen += plays.map { p -> CardType.entries.first { it.id == p.e.data["card"] } }
            assertEquals("one a turn", plays.size, plays.map { it.ply }.toSet().size)
            swaps += s.count(Ev.CARD_SWAP, her)
        }
        assertTrue("$seen", seen.size >= 5); assertTrue(swaps > 0); println("Maia played $seen, $swaps swaps")
    }

    /** Position with White (Maia) to move, the card, and what must be true of her move. */
    private fun maia(fen: String, card: CardType, roll: Int? = null): Triple<Sim, Msg?, String> {
        val none = Help(ThreatHelp.OFF, cards = false)
        val s = Sim(GameSetup(PlayerSetup(PlayerKind.MAIA, 600, Help(ThreatHelp.OFF, cards = true, startCards = 0, manaStart = 5, manaMax = 6, drawEvery = 0, earning = false)), PlayerSetup(help = none), preset = null), FallbackEngine(kotlin.random.Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.dg.forcedHand = listOf(card); s.dg.botDemo = true; s.nextRoll = roll; s.board = BoardFen.boardOnly(fen)
        var said: Msg? = null; var w = 0
        while (w++ < 200 && s.dg.marks.none { it.color == Colors.BOT && it.from != null }) { s.step(200); s.dg.noteFor(PieceColor.BLACK, s.time)?.takeIf { it.key.startsWith("bot_") }?.let { said = it } }
        val m = s.dg.marks.first { it.color == Colors.BOT }; return Triple(s, said, m.from + m.to)
    }

    @Test fun everyCardDoesWhatItSays() {
        val free = "rnbqkb1r/pppppppp/8/3n4/8/2N5/PPPPPPPP/R1BQKBNR w KQkq - 0 1"
        maia(free, CardType.FREE_LUNCH).let { (s, m, u) -> assertEquals(Msg("bot_card", "bot_free_lunch"), m); assertNotNull("takes something", s.dg.game.position.move(u)!!.captured) }
        maia("r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1", CardType.PITCHFORK).let { (s, m, u) -> assertEquals(Msg("bot_card", "bot_pitchfork"), m); assertTrue(CardSense.forkVictims(s.dg.game.position, s.dg.game.position.move(u)!!).size >= 2) }
        maia("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", CardType.STABLE_BOY).let { (s, m, u) -> assertEquals(Msg("bot_card", "bot_stable_boy"), m); assertTrue(u.take(2) in CardSense.sleepers(s.dg.game.position)) }
        maia("5rk1/8/8/8/4n2q/8/6P1/5RK1 w - - 0 1", CardType.MOAT).let { (s, m, u) ->
            val pos = s.dg.game.position; val mv = pos.move(u)!!
            if (m != null) assertTrue(mv.castle || CardSense.kingAim(pos.play(mv), PieceColor.WHITE).targets.size < CardSense.kingAim(pos).targets.size) else assertEquals("kept", listOf(CardType.MOAT), s.dg.hands.getValue(PieceColor.WHITE).cards)
        }
        maia(free, CardType.SEER).let { (_, m, _) -> assertEquals(Msg("bot_card", "bot_seer"), m) }
        for ((roll, key) in listOf(3 to "bot_advisor_low", 15 to "bot_advisor", 20 to "bot_advisor_top")) maia(free, CardType.ADVISOR, roll).let { (s, m, _) -> assertEquals(key, m!!.key); assertEquals(roll == 20, CardType.ADVISOR in s.dg.hands.getValue(PieceColor.WHITE).cards) }
        maia(free, CardType.SHIELD, 3).let { (s, m, _) -> assertEquals(Msg("bot_shield", s.dg.shieldTurns(PieceColor.WHITE)), m) }
    }

    /** With and without her cards, with the real network: how much harder it gets. Slow, so only when asked (MAIA_CARDS=games). */
    @Test fun score() {
        val n = System.getenv("MAIA_CARDS")?.toInt() ?: return
        val maia = Maia(MaiaTest.JvmNet(java.io.File(System.getProperty("maia.dir") ?: "../../../maia", "maia3-5m.onnx"))); val out = StringBuilder()
        val rules = (System.getenv("BOT_HINT")?.toInt()).let { b -> if (b == null) rules else rules.copy(botHintBonus = b, botHintBonusLearner = b) }
            .let { r -> System.getenv("HER")?.split("/")?.map(String::toInt)?.let { (s, d, e) -> r.copy(learnerBotStart = s, learnerBotDraw = d, learnerBotEarns = e == 1) } ?: r }
            .let { r -> System.getenv("NOT_HERS")?.split(",")?.let { l -> r.copy(botNever = CardType.entries.filter { it.id in l }) } ?: r }
            .let { r -> System.getenv("CHEST")?.let { w -> r.copy(cardWeights = r.cardWeights + (CardType.TREASURE_CHEST to w.toInt())) } ?: r }
        var plays = 0; var games = 0
        for (h in (System.getenv("MAIA_PRESETS") ?: "LEARNER,EQUAL,TOUGH").split(",").map(HelpChoice::valueOf)) for (level in (System.getenv("MAIA_LEVELS") ?: "600,1000").split(",").map(String::toInt)) {
            val r = (if (System.getenv("ONLY_WITH") != null) listOf(true, true) else listOf(false, true)).distinct().map { on ->
                val pts = (1..n).map { seed ->
                    val s = Sim(NewGame(help = h, side = if (seed % 2 == 0) Side.BLACK else Side.WHITE, maiaCards = on, level = level).build(rules), maia, seed, rules, latency = 100, playElo = 800).also { it.saves = true; it.follows = true }.run(120)
                    val you = PieceColor.entries.first { !s.dg.isBot(it) }; val e = s.dg.ended; if (on) { games++; plays += s.count(Ev.CARD_PLAY, you.opposite) }
                    if (e != null) (if (e.winner == null) 0.5 else if (e.winner == you) 1.0 else 0.0)
                    else maia.analyze(s.dg.game.position, 2200).expected.let { x -> val mine = if (s.dg.game.sideToMove == you) x else 1 - x; if (mine > 0.6f) 1.0 else if (mine < 0.4f) 0.0 else 0.5 }
                }
                pts.average() to kotlin.math.sqrt(pts.map { p -> (p - pts.average()).let { it * it } }.average() / n)
            }
            out.append("$h, Maia $level, $n games each: child's score without her cards ${"%.2f".format(r.first().first)} (+-${"%.2f".format(r.first().second)}), with ${"%.2f".format(r.last().first)} (+-${"%.2f".format(r.last().second)}); she plays ${"%.1f".format(plays / maxOf(1, games).toDouble())} cards a game\n"); plays = 0; games = 0
            java.io.File("build/maia-cards.txt").writeText(out.toString())
        }
        println(out)
    }
}
