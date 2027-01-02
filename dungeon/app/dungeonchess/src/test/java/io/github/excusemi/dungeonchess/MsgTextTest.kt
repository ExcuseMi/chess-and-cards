package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every sentence of the game as the player reads it, in both languages, without a raw key in it. */
class MsgTextTest {
    private fun strings(dir: String): Map<String, String> = File("src/main/res/$dir").listFiles()!!.filter { it.extension == "xml" }.flatMap { f ->
        val l = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string")
        (0 until l.length).map { i -> l.item(i).let { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'").replace("\\n", "\n") } }
    }.toMap()
    private val all = mapOf("nl" to strings("values-nl"), "en" to strings("values"))
    private val raw = Regex("[a-z]+_[a-z_]+|%[0-9a-z]|\\bnull\\b")
    private fun check(m: Msg) { for ((lang, s) in all) { val t = MsgText.text(m) { k -> s[k]?.let { Boss.fill(it) { s.getValue("boss_boar") } } }; assertTrue("$lang ${m.key}${m.args}: $t", !raw.containsMatchIn(t)) } }
    private fun read(lang: String, m: Msg) = MsgText.text(m, all.getValue(lang)::get)

    @Test fun everyKeyInTheCodeExists() {
        val src = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val keys = Regex("Msg\\(\"([a-z0-9_]+)\"[,)]").findAll(src).map { it.groupValues[1] }.toSet() - "none"
        assertTrue("${keys.size}", keys.size > 40)
        for ((lang, s) in all) assertEquals(lang, emptyList<String>(), keys.filter { "msg_$it" !in s })
        for (p in PieceColor.entries) for (c in "kqrbnp") for ((_, s) in all) assertTrue("piece_$c" in s)
        // The arguments the code puts in as names.
        val args = Regex("\"((?:piece|card)_[a-z_]+)\"").findAll(File("src/main/java/io/github/excusemi/dungeonchess/DungeonGame.kt").readText()).map { it.groupValues[1] }.filter { !it.endsWith("_") }.toSet()
        for (c in CardType.entries) for ((lang, s) in all) assertTrue("$lang card_${c.id}", "card_" + c.id in s || "card_" + c.id !in args)
    }

    /** Every sentence with a player's name in it: no name (you), an own name, Maia, player 2. */
    @Test fun namesAndVerbs() {
        val you = GameSetup(PlayerSetup(), PlayerSetup(PlayerKind.MAIA, elo = 600)); val named = GameSetup(PlayerSetup(PlayerKind.MAIA, elo = 600), PlayerSetup(name = "Emma"))
        val two = GameSetup(PlayerSetup(slot = 1), PlayerSetup(PlayerKind.HUMAN, slot = 2)); val twoNamed = GameSetup(PlayerSetup(name = "Emma", slot = 2), PlayerSetup(PlayerKind.HUMAN, slot = 1))
        fun wins(lang: String, s: GameSetup, white: Boolean) = s.winsLine(white) { all.getValue(lang).getValue(it) }
        fun both(s: GameSetup, white: Boolean) = wins("en", s, white) to wins("nl", s, white)
        assertEquals("You win" to "Jij wint", both(you, true)); assertEquals("The Rat King wins" to "De Rattenkoning wint", both(you, false))
        assertEquals("Emma wins" to "Emma wint", both(named, false)); assertEquals("The Rat King wins" to "De Rattenkoning wint", both(named, true))
        assertEquals("Player 1 wins" to "Speler 1 wint", both(two, true)); assertEquals("Player 2 wins" to "Speler 2 wint", both(two, false))
        assertEquals("Emma wins" to "Emma wint", both(twoNamed, true)); assertEquals("Player 1 wins" to "Speler 1 wint", both(twoNamed, false))
        // Nowhere else is "you" put before a verb: the other sentences take a colour or Maia, or are not sentences ("You vs Maia").
        val src = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val filled = Regex("R\\.string\\.([a-z_]+)(?:, [^,\n]*pair == true\\))?, (?:nameOf|setup\\.nameOf|who)\\(").findAll(src).map { it.groupValues[1] }.toSet()
        // tip_lead_other: only for the other player, the player himself reads tip_lead_you. stronger_line_of: "For Emma", only with two players.
        assertEquals(setOf("vs", "tip_lead_other", "clock_of", "stronger_line_of"), filled)
    }

    /** The sounds of the app come with plain words. */
    @Test fun plainWordsOnTheBanners() {
        val name = io.github.excusemi.dungeonchess.R.string::class.java.fields.associate { it.getInt(null) to it.name }
        val ids = io.github.excusemi.dungeonchess.fx.SpecialMove.entries.map { it.text } + io.github.excusemi.dungeonchess.fx.Announce.entries.map { io.github.excusemi.dungeonchess.fx.RiddleBanner.textOf(it) }
        for (id in ids) for (l in listOf("en", "nl")) all.getValue(l).getValue(name.getValue(id)).let { assertTrue(it, !Regex("croissant|glow|emotion|damage|blood|bloed|quadra", RegexOption.IGNORE_CASE).containsMatchIn(it)) }
    }

    /** All messages of whole games: status, detail, bubble, die. */
    @Test fun wholeGames() {
        val seen = HashSet<Msg>(); val dull = sober
        for (seed in 1..10) {
            val r = Rules()
            val s = Sim(r.apply(if (seed % 2 == 0) Preset.EQUAL else Preset.LEARNER, GameSetup(PlayerSetup(), PlayerSetup(if (seed % 3 == 0) PlayerKind.MAIA else PlayerKind.HUMAN))), dull, seed, r)
            s.onStep = { listOfNotNull(s.dg.status, s.dg.detail, s.dg.note?.msg, s.lastOutcome).forEach { seen += it } }
            s.run(90)
        }
        println("${seen.size} messages, keys ${seen.map { it.key }.toSet().size}")
        assertTrue(seen.any { it.key.startsWith("guard_") })
        seen.filter { it.key != "none" }.forEach(::check)
    }

    /** Sees nothing good in giving material away. */
    private val sober = object : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int) = Analysis(FallbackEngine(kotlin.random.Random(1)).analyze(position, elo, oppoElo).moves, floatArrayOf(0.1f, 0f, 0.9f))
    }

    /** The menu and the end screen name both seats; an unnamed second player crashed them on the emulator (25 December). */
    @Test fun everyNameOnBothSeats() {
        val names = listOf("", "Jan Piet", "Wilhelmina12", "100% Emma", "%1\$d")
        for (lang in listOf("en", "nl")) { val get = { k: String -> all.getValue(lang).getValue(k) }
            for (a in names) for (b in names) for (slots in listOf(1 to 2, 2 to 1)) {
                val two = GameSetup(PlayerSetup(name = a, slot = slots.first), PlayerSetup(PlayerKind.HUMAN, name = b, slot = slots.second))
                val player = if (lang == "en") "Player" else "Speler"
                assertEquals(a.ifEmpty { "$player ${slots.first}" }, two.nameOf(true, false, get)); assertEquals(b.ifEmpty { "$player ${slots.second}" }, two.nameOf(false, false, get))
                for (white in listOf(true, false)) assertEquals(two.nameOf(white, false, get) + if (lang == "en") " wins" else " wint", two.winsLine(white, get))
            }
            for (a in names) for (youWhite in listOf(true, false)) {
                val you = PlayerSetup(name = a); val maia = PlayerSetup(PlayerKind.MAIA, elo = 600)
                val one = if (youWhite) GameSetup(you, maia) else GameSetup(maia, you)
                assertEquals(a.ifEmpty { get("you") }, one.nameOf(youWhite, false, get)); assertEquals(get("boss_rat"), one.nameOf(!youWhite, false, get))
                assertEquals(if (a.isEmpty()) get("end_you_win") else String.format(get("end_wins"), a), one.winsLine(youWhite, get))
            }
        }
    }

    /** A text with places to fill in is never asked for without what goes in them. */
    @Test fun noTextWithoutItsArguments() {
        val open = all.getValue("en").filterValues { Regex("%\\d\\$").containsMatchIn(it) }.keys
        val src = File("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val bare = Regex("\\bstr\\(\"(\\w+)\"\\)").findAll(src).map { it.groupValues[1] } + Regex("(?:getString|setText)\\(R\\.string\\.(\\w+)\\)").findAll(src).map { it.groupValues[1] }
        assertEquals(emptySet<String>(), bare.toSet() intersect open)
    }

    private fun warn(fen: String, uci: String): Pair<Sim, Msg> {
        val s = Sim(GameSetup(PlayerSetup(help = Help(ThreatHelp.GUARD, cards = false, guardMax = 5, earning = false)), PlayerSetup()), sober, 1)
        s.step(3000); s.dg.game.newGame(fen); s.board = fen.substringBefore(' '); s.step(3000)
        s.board = s.dg.game.position.move(uci)!!.placementAfter; s.step(4000)
        return s to s.dg.status
    }
    private fun lit(s: Sim) = s.dg.frame(LedTiming.BEAT_MS * 100).litSquares()

    @Test fun theOwnersQueen() {
        // 25 December, 0.4 said "kost het je cost_r": Qd6+ and the bishop on f8 just takes her.
        val start = ChessPosition.fromFen("1k1B1b1r/1p3ppp/p7/8/3PRnq1/Q2P4/PP4PP/6K1 w - - 0 1"); val uci = "a3d6"
        assertEquals(Tactics.Threat('b', "f8", 'Q', "d6"), Tactics.threat(start, start.move(uci)!!))
        val (s, msg) = warn(start.fen, uci)
        assertEquals("De loper van Zwart kan je dame pakken.", read("nl", msg)); assertEquals("Black's bishop can take your queen.", read("en", msg))
        assertTrue(s.dg.guardPrompt)
        assertEquals(mapOf("d6" to Colors.GUARD, "f8" to Colors.ATTACKER), lit(s).filterKeys { it in setOf("d6", "f8") })
        assertEquals("only these and her check", setOf("d6", "f8", "b8"), lit(s).keys)
    }

    @Test fun aQueenThatTookAKnightFirst() {
        val (_, msg) = warn("3r2k1/5ppp/8/3n4/8/8/3Q1PPP/6K1 w - - 0 1", "d2d5")
        assertEquals("De toren van Zwart kan je dame pakken. Je wint wel een paard.", read("nl", msg))
        assertEquals("Black's rook can take your queen. You do win a knight.", read("en", msg))
    }

    @Test fun aForkNamesThePieceThatFalls() {
        // The knight on c2 hits rook a1 and king e1 and queen d4: a careless pawn move, and the queen falls.
        val p = ChessPosition.fromFen("6k1/5ppp/8/8/3Q4/8/P1n2PPP/R5K1 w - - 0 1")
        assertEquals(Tactics.Threat('n', "c2", 'Q', "d4"), Tactics.threat(p, p.move("h2h3")!!))
        val (s, msg) = warn(p.fen, "h2h3")
        assertEquals("Het paard van Zwart kan je dame pakken.", read("nl", msg)); assertEquals(Colors.ATTACKER, lit(s)["c2"]); assertEquals(Colors.GUARD, lit(s)["d4"])
    }

    @Test fun aMateSaysMate() = assertEquals("guard_mate", warn("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", "g2g4").second.key)

    @Test fun anEvenTradeSaysNothing() {
        val (s, _) = warn("3qr1k1/5ppp/8/8/8/8/5PPP/3QR1K1 w - - 0 1", "d1d8")
        assertTrue(!s.dg.guardPrompt)
    }

    /** An even trade first, and then a pawn that nobody covers. */
    @Test fun afterAnEvenTradeTheRealLossIsNamed() {
        val p = ChessPosition.fromFen("3qr1k1/3b1pp1/3p1n1p/3P4/4p1P1/4B1NP/5P2/6K1 w - - 0 1"); val m = p.move("g3f5")!!
        assertEquals(1, Tactics.blunderLoss(p, m, 1)); assertEquals("f5", Tactics.threat(p, m)!!.to)
        val t = Tactics.realThreat(p, m); assertEquals(Tactics.Threat('n', "f6", 'P', "d5", "f5"), t)
        val msg = Msg("guard_black_after", "piece_n", "piece_p", "piece_the_n", "f5", "d5")
        assertEquals("Na de ruil op F5 kan het paard van Zwart je pion op D5 pakken.", read("nl", msg)); assertEquals("After the trade on F5, Black's knight can take your pawn on D5.", read("en", msg))
        // With the pawn covered the same move costs nothing.
        val q = ChessPosition.fromFen("3qr1k1/3b1pp1/3p1n1p/3P4/2P1p1P1/4B1NP/5P2/6K1 w - - 0 1"); assertEquals(0, Tactics.blunderLoss(q, q.move("g3f5")!!, 1))
    }

    /** The owner, 12-29: "Isn't this a good move?" His knight on f5 was covered, but the queen stood behind the bishop: a pawn in the end, not a knight. (He forked queen and rook next and won.) */
    @Test fun theOwnersKnight() {
        val p = ChessPosition.fromFen("r1q1r1k1/1p1b1pp1/p2p1n1p/3P4/2P1p1P1/1P2B1NP/P1PQ1P2/R3K2R w KQ - 0 17"); val m = p.move("g3f5")!!
        assertEquals(1, Tactics.blunderLoss(p, m, 1)); assertEquals(Tactics.Threat('b', "d7", 'N', "f5"), Tactics.realThreat(p, m))
        assertEquals("Bij de ruil op F5 verlies je een pion.", read("nl", Msg("guard_pawn", "f5"))); assertEquals("You lose a pawn in the trade on F5.", read("en", Msg("guard_pawn", "f5")))
    }

    @Test fun notACaptureIsGeneral() {
        // Black simply promotes: nothing to take.
        val p = ChessPosition.fromFen("6k1/5ppp/8/8/8/8/1p3PPP/B5K1 w - - 0 1")
        val t = Tactics.threat(p, p.move("h2h3")!!)
        assertTrue("$t", t == null || t.piece == 'B')
        assertNull(Tactics.threat(ChessPosition.fromFen("6k1/5ppp/8/8/8/8/p4PPP/6K1 w - - 0 1"), ChessPosition.fromFen("6k1/5ppp/8/8/8/8/p4PPP/6K1 w - - 0 1").move("h2h3")!!))
        check(Msg("guard_loses")); check(Msg("loose_none_back")); for (g in 2..3) check(Msg("guard_grade_$g", Msg("guard_loses"))); for (c in listOf("black", "white")) { check(Msg("guard_grade_2", Msg("guard_${c}_line", "piece_q", "b6", "piece_n", "c7", "piece_the_q"))); check(Msg("guard_${c}_mated", "piece_q", "b6", "piece_the_q")) }
    }

    /** A piece right after "Stekels!" begins a sentence too. */
    @Test fun waitingCardsSayWhatHappens() {
        val nl = all.getValue("nl")::get
        assertEquals("Negen Levens! Het paard gaat terug naar B1.", MsgText.text(Msg("nine_lives_hit", "piece_the_n", "b1"), nl))
        assertEquals("Stekels! De toren gaat er ook af.", MsgText.text(Msg("porcupine_hit", "piece_the_r"), nl))
        assertEquals("Stekels! De toren op D4 gaat er ook af.", MsgText.text(Msg("porcupine_hit_at", "piece_the_r", "d4"), nl))
    }

    /** What you do on the board for Maia's card: every card that changes it has its words (build 14 showed "msg_bot_second_chance_move"). */
    @Test fun herCardsHaveWords() {
        val cards = io.github.excusemi.evo.chesscore.BattleCards.run { listOf(DUEL, WOLVERINE, RAM, HAWK, TELEPORT, BUNNY, SPEAR, BODYGUARD, RESCUE, PEGASUS) }
        for ((lang, t) in all) for (k in cards.map { "msg_bot_${it}_move" } + "msg_bot_second_back" + "msg_second_back") assertTrue("$lang $k", t[k] != null)
    }
}
