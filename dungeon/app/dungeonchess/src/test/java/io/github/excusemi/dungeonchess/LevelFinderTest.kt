package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.PieceColor.BLACK
import io.github.excusemi.evo.chesscore.PieceColor.WHITE
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor
import kotlin.random.Random

/** How strong somebody is by his own moves. */
class LevelFinderTest {
    private val want = JSONObject(File("src/test/resources/level_games.json").readText())
    private val games = want.getJSONArray("games").let { a -> (0 until a.length()).map(a::getJSONObject) }
    private fun sums(o: JSONObject) = o.getJSONArray("sums").let { a -> DoubleArray(a.length()) { a.getDouble(it) } }
    private fun plus(l: List<DoubleArray>) = DoubleArray(10) { i -> l.sumOf { it[i] } }
    private fun line(u: String): Pair<List<ChessPosition>, List<ChessMove>> { val p = arrayListOf(ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")); val m = ArrayList<ChessMove>(); for (x in u.split(' ')) { m += p.last().move(x)!!; p += p.last().play(m.last()) }; return p to m }

    @Test fun theSumsSayWhatTheScriptSays() {
        for (g in games) assertEquals(g.getDouble("level"), LevelFit.raw(sums(g)), 1.0)
        assertEquals(want.getDouble("two"), LevelFit.raw(plus(games.take(2).map(::sums))), 1.0); assertEquals(want.getDouble("three"), LevelFit.raw(plus(games.map(::sums))), 1.0)
        // A player of 1003: three games together, put right.
        assertEquals(1003.0, LevelFit.level(plus(games.map(::sums)), 3.0).toDouble(), 60.0)
    }
    /** The app's own network and choice of moves, against the script's. */
    @Test fun theSameMovesAndNumbersAsTheScript() {
        val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia.dir") ?: "../../../maia", "maia3-5m.onnx")))
        val g = games[0]; val (p, m) = line(g.getString("moves")); val c = if (g.getInt("side") == 0) WHITE else BLACK
        val n = LevelFit.own(m.indices.toList(), { p[it].sideToMove }, c) { p[it].legalMoves.size > 1 }; assertEquals(g.getInt("n"), n.size)
        val t = System.nanoTime(); val s = plus(n.map { LevelFit.row(maia, p[it], m[it])!! }); println("level: ${(System.nanoTime() - t) / 1_000_000} ms for ${n.size} moves")
        // The script used the network with rounded numbers.
        for ((a, b) in sums(g).zip(s)) assertEquals(a, b, 1.5); assertEquals(g.getDouble("level"), LevelFit.raw(s), 60.0)
    }

    private fun setup(cards: Boolean = false) = NewGame(who1 = "me", side = Side.WHITE, level = 800).with(if (cards) Mode.ALLIES else Mode.CLASSIC).build(Rules())
    private fun state(n: Int, back: Boolean = false, runs: Boolean = false) = JSONObject().put("k", "state").put("n", n).put("state", JSONObject().put("plies", n).put("tookBack", back).put("WHITE", JSONObject().apply { if (runs) put("runs", JSONObject().put("spy", 1)) }))
    private fun ev(id: String, side: PieceColor = WHITE, vararg d: Pair<String, Any>) = JSONObject().put("k", "ev").put("id", id).put("side", side.name).apply { for ((k, v) in d) put(k, v) }
    private fun replay(cards: Boolean = false, more: Map<Int, List<Pair<PieceColor, String>>> = emptyMap()) = line(games[2].getString("moves")).let { (p, m) -> Replay(JSONObject(), setup(cards), p, m, more, emptySet()) }

    @Test fun onlyHisOwnMoves() {
        val r = replay(); val all = LevelFit.of(r, emptyList(), WHITE)
        assertEquals("the first six half moves are everybody's", 7, all.first()); assertTrue(all.size <= LevelFit.MOST); assertTrue(all.all { r.mover(it) == WHITE })
        assertTrue("the opponent is no player", LevelFit.of(r, emptyList(), BLACK).isEmpty())
        // A card for move 9, one that goes on for move 13, a warning at 15, the book at 11; the purse helps no move.
        val l = listOf(state(8), ev(Ev.CARD_PLAY, WHITE, "card" to "advisor"), state(10), ev("book", WHITE, "moves" to r.moves[10].uci + ",a2a3"), state(12, runs = true), state(14), ev(Ev.BLUNDER_GUARD_FIRE, WHITE, "square" to "e4"), state(16), ev(Ev.CARD_PLAY, WHITE, "card" to "payday"), ev(Ev.CARD_PLAY, BLACK, "card" to "advisor"), state(17))
        val some = LevelFit.of(replay(true), l, WHITE); assertTrue(7 in some); assertTrue(17 in some); for (n in listOf(9, 11, 13, 15)) assertFalse("$n", n in some)
        assertTrue("another move than the book's is his own", 11 in LevelFit.of(r, listOf(state(10), ev("book", WHITE, "moves" to "a2a3")), WHITE))
        assertFalse(9 in LevelFit.of(replay(true, mapOf(9 to listOf(WHITE to "spy+"))), emptyList(), WHITE))
        // Nothing after a move was taken back: twelve were made, two went back.
        assertEquals(listOf(7, 9), LevelFit.of(r, listOf(state(12), state(10, back = true), state(20, back = true)), WHITE).filter { it <= 40 })
    }
    @Test fun aGameFromItsRecording() {
        val d = java.nio.file.Files.createTempDirectory("level").toFile().apply { deleteOnExit() }; val now = Executor { it.run() }
        val s = Sim(setup(true), FallbackEngine(Random(3)), 3, latency = 100); s.tape = Tape.open(d, "g", s.setup, s.dg, now, { s.time }, 1L)!!; s.run(60); if (s.dg.ended == null) { s.dg.resign(WHITE); s.step(1000) }
        val r = Replay.open(d, "g")!!; val n = LevelFit.of(r, Tape.read(d, "g"), WHITE)
        assertTrue(n.all { r.mover(it) == WHITE && it > LevelFit.SKIP }); assertTrue("not in the moves with a card", n.none { k -> r.cards[k].orEmpty().any { it.first == WHITE && it.second.startsWith("advisor") } })
    }
    @Test fun whereItSaysNothing() {
        for (s in listOf(setup().copy(battle = true), setup().copy(practice = true), setup().let { it.copy(white = it.white.copy(who = "")) }, setup().let { it.copy(white = it.white.copy(help = it.white.help.copy(guardMax = 3))) })) assertFalse(LevelFit.tells(s, WHITE))
        assertTrue(LevelFit.tells(setup(), WHITE)); assertTrue(LevelFit.tells(setup(true), WHITE)); assertFalse(LevelFit.tells(setup(), BLACK))
    }

    @Test fun gamesAddUpAndOldOnesFade() {
        val l = Levels(); assertNull(l.found("me", Mode.CLASSIC)); l.add("a", "me", Mode.CLASSIC, sums(games[1]), 5); assertNull("too little", l.found("me", Mode.CLASSIC))
        l.add("b", "me", Mode.CLASSIC, sums(games[2]), 30); val one = l.found("me", Mode.CLASSIC)!!; assertTrue("$one", one in 800..1200)
        l.add("b", "me", Mode.CLASSIC, sums(games[2]), 30); assertEquals("never twice", 1.85, l.of("me", Mode.CLASSIC)!!.games, 1e-9)
        assertEquals("another kind of game: from all of them", one, l.found("me", Mode.ALLIES)); assertNull(l.found("", Mode.CLASSIC)); assertNull(l.found("you", Mode.CLASSIC))
        // Kept.
        val x = Levels(l.json().toString()); assertEquals(one, x.found("me", Mode.CLASSIC)); assertArrayEquals(l.of("me", null)!!.sums, x.of("me", null)!!.sums, 1e-9); x.add("b", "me", Mode.CLASSIC, sums(games[2]), 30); assertEquals(1.85, x.of("me", Mode.CLASSIC)!!.games, 1e-9)
        // Suddenly much stronger: a step at a time, and after enough games all the way.
        val strong = DoubleArray(10) { -60.0 + it * 3 }; var was = one
        for (i in 1..20) { x.add("s$i", "me", Mode.CLASSIC, strong, 30); val v = x.found("me", Mode.CLASSIC)!!; assertTrue(v - was in 0..Levels.STEP); was = v }
        assertTrue("$was", was > 2000); assertTrue(x.of("me", Mode.CLASSIC)!!.games < 1 / (1 - Levels.FADE)); x.drop("me"); assertNull(x.found("me", Mode.CLASSIC))
    }

    /** What was found is where the numbers begin, only for somebody with few games. */
    @Test fun theStartingNumber() {
        val s = setup(); val r = Ratings(); r.start("new", 900); assertEquals(Ratings.Rating(900, 0), r.told("new", Mode.CLASSIC)); assertNull("still no game", r.level("new", Mode.CLASSIC)); assertEquals("Battle has its own rules", 600, r.told("new", Mode.BATTLE)!!.value)
        val a = r.count("1", s.copy(white = s.white.copy(who = "new")), WHITE, 900, false)[WHITE]!!; assertEquals(940, a.value)
        // What the games did stays; the start under it moves.
        r.start("new", 1000); assertEquals(Ratings.Rating(1040, 1), r.of("new")!!.get(Mode.CLASSIC)); val x = Ratings(r.json().toString()); assertEquals(1000, x.told("new", Mode.ALLIES)!!.value); assertEquals(1040, x.level("new", Mode.CLASSIC))
        for (i in 2..5) r.count("$i", s.copy(white = s.white.copy(who = "new")), null, 1000, false); val v = r.of("new")!!.get(Mode.CLASSIC); assertEquals(5, v.games); r.start("new", 1500); assertEquals("they stand on their own now", v, r.of("new")!!.get(Mode.CLASSIC))
    }

    /** Card Chess against the computer: his number has the plain cards in it, and nothing counts them twice (measured 12-31, CARDS-ELO.md). */
    @Test fun theCardsAreCountedOnce() {
        val m = Rules.parse(File("src/main/assets/rules.json").readText()); val worth = m.helpWorth(Helping.CARDS, 1200); assertEquals(1200, m.withoutCards(1200 + worth)); assertEquals("nothing measured", 1200, rules.withoutCards(1200))
        for (l in listOf(500, 800, 900, 1000, 1100, 1600)) assertEquals("$l", l.toDouble(), m.withoutCards(l + m.helpWorth(Helping.CARDS, l)).toDouble(), 2.0)
        val r = Ratings(); r.start("a", 1200, worth); assertEquals(1200, r.told("a", Mode.CLASSIC)!!.value); assertEquals(1200 + worth, r.told("a", Mode.ALLIES)!!.value); assertEquals(1200, r.told("a", Mode.FREESTYLE)!!.value); assertEquals(Ratings.START, r.told("a", Mode.BATTLE)!!.value)
        assertEquals("kept", 1200 + worth, Ratings(r.json().toString()).told("a", Mode.ALLIES)!!.value); r.start("a", 1300, 150); assertEquals(1450, r.told("a", Mode.ALLIES)!!.value)
        val p = Players("""{"list":[{"id":"a","name":"Emma","pic":"x"}]}"""); val k = Known(p, Ratings("""{"players":[{"id":"a","ALLIES":{"value":${1200 + worth},"games":20},"CLASSIC":{"value":1200,"games":20}}]}"""), Levels())
        assertEquals(1200, k.bare("a", Mode.ALLIES, m)); assertEquals(1200, k.bare("a", Mode.CLASSIC, m))
        fun game(level: Int) = NewGame(who1 = "a", name1 = "Emma", level = level, side = Side.WHITE).with(Mode.ALLIES).let { n -> n.build(m).stronger(m, k, Pairs(), n) }
        assertEquals("the hints look above him, not above his cards", 1200, game(1600).white.elo); assertEquals("400 points need all there is", m.advised(400, false, 1200), Helping.MOST); assertEquals(Aid(1, m.helpWorth(Helping.MOST, 1200) - worth, true), game(1600).aid)
        fun young(games: Int, plus: String) = Known(p, Ratings("""{"players":[{"id":"a","begin":700$plus,"ALLIES":{"value":900,"games":$games}}]}"""), Levels()).bare("a", Mode.ALLIES, m)
        assertEquals("a few games from 600: no cards in it yet", 900, young(1, "")); assertTrue(young(1, ",\"plus\":290")!! < 650); assertTrue(young(5, "")!! < 650)
        // Freestyle has one number for with and without cards: there plain cards are help.
        NewGame(who1 = "a", name1 = "Emma", level = 1200, side = Side.WHITE, freestyle = true).with(Mode.ALLIES).let { n -> val g = n.build(m).stronger(m, Known(p, Ratings("""{"players":[{"id":"a","FREESTYLE":{"value":1200,"games":20}}]}"""), Levels()), Pairs(), n); assertEquals(Mode.FREESTYLE, g.kind); assertEquals(Aid(1, worth, false), g.aid?.copy(fits = false)) }
        assertNull("his own level with his cards: just cards", game(1200 + worth).aid)
    }

    /** By hand goes first, until it is changed; else what was found, else the number. */
    @Test fun whatIsKnownOfAPlayer() {
        val p = Players(); val a = p.add("Emma"); val b = p.add("Tom"); val r = Ratings(); val l = Levels(); val s = setup()
        fun all() = Known(Players(p.json().toString()), r, l)
        assertNull(all().cards(a.id, Mode.ALLIES)); assertNull(all().chess(a.id, Mode.ALLIES)); assertNull(all().hand("")); assertNull(all().chess("", Mode.CLASSIC))
        l.add("g", a.id, Mode.CLASSIC, sums(games[2]), 30); val f = l.found(a.id, Mode.CLASSIC)!!; assertEquals(f, all().cards(a.id, Mode.ALLIES)); assertEquals(f, all().chess(a.id, Mode.ALLIES))
        p.put(a.copy(level = 1200)); assertEquals(1200, all().hand(a.id)); assertEquals(1200, all().cards(a.id, Mode.ALLIES)); assertEquals(1200, all().chess(a.id, Mode.CLASSIC)); assertNull(all().hand(b.id))
        p.put(a.copy(level = null)); assertEquals(f, all().chess(a.id, Mode.CLASSIC))
        // Tom has played, and nobody looked at his moves: his number.
        r.count("1", s.copy(white = s.white.copy(who = b.id)), WHITE, 600, false); assertEquals(640, all().cards(b.id, Mode.CLASSIC)); assertEquals(640, all().chess(b.id, Mode.CLASSIC)); assertEquals(null, all().chess(b.id, Mode.ALLIES))
        // Enough games of real chess weigh a third.
        val x = Ratings("""{"players":[{"id":"${a.id}","CLASSIC":{"value":${f + 300},"games":20},"ALLIES":{"value":2000,"games":20}}]}"""); assertEquals(f + 100, Known(p, x, l).chess(a.id, Mode.ALLIES)); assertEquals("his cards are in this number", 2000, Known(p, x, l).cards(a.id, Mode.ALLIES))
        assertEquals(900, Known.about(912)); assertEquals(950, Known.about(930)); assertTrue(Known.BY_HAND.all { it % 100 == 0 })
    }

    /** As before anything was measured: round steps of 200. */
    private val rules = Rules(helpWorth = emptyMap())
    private fun known(a: Int?, b: Int?) = Known(Players("""{"list":[{"id":"a","name":"Emma","pic":"x"${a?.let { ",\"level\":$it" } ?: ""}},{"id":"b","name":"Tom","pic":"y"${b?.let { ",\"level\":$it" } ?: ""}}]}"""), Ratings(), Levels())
    private fun two(m: Mode = Mode.ALLIES, side: Side = Side.WHITE) = NewGame(two = true, who1 = "a", name1 = "Emma", who2 = "b", name2 = "Tom", side = side).with(m)

    @Test fun theDifferenceGivesTheWeakerOneCards() {
        fun advice(a: Int?, b: Int?, n: NewGame = two()) = n.advice(known(a, b), rules)
        assertEquals(Edge(1, 2), advice(900, 1100)); assertEquals(Edge(2, 3), advice(1300, 900)); assertEquals(Edge(1, 4), advice(900, 1500)); assertEquals("never twice by itself", Edge(1, Helping.ALL), advice(600, 1900)); assertEquals(Edge(1, 0), advice(900, 1000))
        for ((a, b) in listOf(900 to null, null to 900, null to null)) assertNull(advice(a, b)); assertNull("a guest", advice(600, 1900, two().copy(who2 = "", name2 = ""))); assertNull(advice(600, 1900, two(Mode.BATTLE)))
        for (m in listOf(Mode.ALLIES, Mode.CLASSIC)) for (side in listOf(Side.WHITE, Side.BLACK)) { val n = two(m, side); val s = n.build(rules).stronger(rules, known(900, 1300), Pairs(), n); val all = listOf(s.white, s.black); val weak = all.first { it.who == "a" }; val strong = all.first { it.who == "b" }
            assertTrue(weak.help.cards); assertEquals(6, Hand.versions(weak.versions).size); assertTrue(Hand.versions(weak.versions).values.all { it == 2 }); assertFalse(strong.help.cards); assertEquals("", strong.versions); assertEquals(Aid(1, 400, true), s.aid); assertEquals(Mode.ALLIES, s.kind); assertTrue(s.allies)
            assertEquals(s, GameSetup.parse(s.toJson().toString()))
            // A rematch after they came closer: as the game is without help.
            val r = s.stronger(rules, known(1000, 1100), Pairs(), n); assertEquals(m, r.mode); assertEquals(m == Mode.ALLIES, r.white.help.cards && r.black.help.cards); assertNull(r.aid); assertEquals("", r.white.versions + r.black.versions) }
        // Without two known levels nothing changes, and neither does a game of others or a rematch of another kind.
        val plain = two().build(rules); fun same(s: GameSetup) { assertEquals(plain.white.help to plain.black.help, s.white.help to s.black.help); assertNull(s.aid); assertEquals("", s.white.versions + s.black.versions) }
        same(plain.stronger(rules, known(900, null), Pairs(), two())); same(plain.stronger(rules, known(900, 1300), Pairs(), two().copy(who1 = "z"))); same(plain.stronger(rules, known(900, 1300), Pairs(), two(Mode.CLASSIC)))
    }
    @Test fun theSteps() {
        assertEquals(listOf(0, 0, 3, 6, 10, 15, 15), (0..6).map { rules.helpCount(it, false) }); assertEquals(setOf(3), Hand.versions(rules.helpCards(Helping.MOST, false, emptyList())).values.toSet())
        assertEquals("not measured yet: what each is meant for", listOf(0, 0, 200, 400, 600, 800, 1000), (0..6).map(rules::helpWorth)); Rules.parse(File("src/main/assets/rules.json").readText()).let { r -> assertEquals(setOf(800, 1200), r.helpWorth.keys); for (l in r.helpWorth.values) { assertEquals(7, l.size); assertEquals("more help is worth more", l.sorted().distinct(), l) }
            // As measured on 12-31: cards for 200 points, more for 400, and from about 600 no help is enough.
            assertEquals(listOf(1, 3, 6), listOf(200, 400, 600).map { r.advised(it, false, 800) }); assertEquals(listOf(2, 6, 6), listOf(200, 400, 600).map { r.advised(it, false, 1200) }); assertEquals(listOf(false, true), listOf(600, 800).map { r.tooFar(it, 800) }); assertTrue(r.tooFar(600, 1200)) }
        val m = Rules.parse("""{"helpWorth":{"800":[0,150,250,330,420,500,700],"1200":[0,50,150,230,320,400,500],"900":[1,2]}}"""); assertEquals("a row that is not whole does not count", setOf(800, 1200), m.helpWorth.keys)
        assertEquals("below, at, between, above", listOf(330, 330, 280, 230, 230), listOf(500, 800, 1000, 1200, 2000).map { m.helpWorth(3, it) }); assertEquals(listOf(0, 1, 3, 6), listOf(40, 180, 350, 2000).map { m.advised(it, false, 800) })
        assertEquals("the stronger one needs more for the same difference", listOf(4, 5), listOf(800, 1200).map { m.advised(400, false, it) }); assertEquals(listOf(false, false, true), listOf(400, 600, 601).map { m.tooFar(it, 1200) }); assertFalse(rules.tooFar(3000, 600))
        // Too far apart: all the help there is, and the game counts for what is left.
        val n = two(); val k = known(1200, 2000); val a = n.advice(k, m)!!; assertEquals(Edge(1, Helping.MOST), a); assertTrue(a.tooFar); assertEquals(Aid(1, 500, false), n.build(m).stronger(m, k, Pairs(), n).aid)
        val near = known(1200, 1600); assertEquals(Aid(1, 400, true), n.build(m).stronger(m, near, Pairs(), n).aid)
    }
    /** The slider: what was chosen for two players goes before the advice, until that is another one. */
    @Test fun theChoiceIsRememberedForThesePlayers() {
        val p = Pairs(); val n = two(); val k = known(900, 1300); val a = n.advice(k, rules); assertEquals(Edge(1, 3), n.edge(k, p, rules)); p.put(n, Edge(1, 1), a)
        val x = Pairs(p.json().toString()); assertEquals(Edge(1, 1), n.edge(k, x, rules)); assertEquals("the other way round at the table", Edge(2, 1), n.copy(who1 = "b", who2 = "a").edge(k, x, rules)); assertEquals(Edge(1, 1), n.edge(known(920, 1330), x, rules))
        assertEquals("a step more is needed now", Edge(1, 4), n.edge(known(900, 1500), x, rules)); assertEquals(Edge(1, 3), n.copy(who2 = "c").copy(who2 = "b").edge(known(900, 1300), Pairs(), rules))
        x.cards(n, Edge(1, 2), a, listOf(CardType.SPY)); val s = n.build(rules).stronger(rules, k, x, n); assertTrue(CardType.SPY in Hand.versions(s.white.versions)); assertEquals("not what the levels asked for", Aid(1, 200, false), s.aid)
        x.put(n, Edge(1, 0), a); n.build(rules).stronger(rules, k, x, n).let { assertTrue(it.white.help.cards && it.black.help.cards); assertNull(it.aid) }
        x.drop("b"); assertEquals(Edge(1, 3), n.edge(k, x, rules))
        // Nobody known: no help, and one can be chosen; cards for one of them from before the slider stay.
        assertEquals(Edge(2, 0), n.edge(known(null, null), p.also { it.drop("a") }, rules)); assertEquals(Edge(1, 1), n.copy(amount2 = Amount.NONE).edge(known(null, null), Pairs(), rules))
    }
    @Test fun againstTheComputer() {
        val n = NewGame(who1 = "a", level = 1300, side = Side.WHITE).with(Mode.ALLIES); val k = known(900, null); val p = Pairs(); fun game() = n.build(rules).stronger(rules, k, p, n)
        assertEquals(6, Hand.versions(game().white.versions).size); assertEquals(Aid(1, 400, true), game().aid); assertFalse(game().black.help.cards)
        val even = n.copy(level = 900); even.build(rules).stronger(rules, k, p, even).let { assertNull("as it always was", it.aid); assertTrue(it.white.help.cards) }
        p.put(n, Edge(1, 0), n.advice(k, rules)); assertEquals(Mode.CLASSIC, game().mode); p.put(n, Edge(1, 1), n.advice(k, rules)); assertTrue(game().white.help.cards); assertNull(game().aid)
        assertNull("Classic has no slider", n.with(Mode.CLASSIC).let { it.build(rules).stronger(rules, k, p, it) }.aid)
    }
    /** What is expected of a game with help: even when it fits, else what the help leaves of the difference. */
    @Test fun whatAHelpedGameCounts() {
        val s = two().build(rules); fun by(aid: Aid?): Int { val r = Ratings("""{"players":[{"id":"a","ALLIES":{"value":800,"games":20}},{"id":"b","ALLIES":{"value":1400,"games":20}}]}"""); return r.count("1", s.copy(aid = aid), WHITE, 0, false)[WHITE]!!.by }
        assertEquals("the bare difference", 31, by(null)); assertEquals("even", 8, by(Aid(1, 600, true))); assertEquals("just even too", 8, by(Aid(1, 600, false))); assertEquals("200 left", 12, by(Aid(1, 400, false))); assertEquals("200 too much", 4, by(Aid(1, 800, false)))
    }

    /** Winning with help is not getting better (owner, 12-30). Emma stays 800, Tom 1400; with help each wins half. */
    @Test fun thirtyHelpedGamesLeaveTheLevelWhereItWas() {
        val s = two().build(rules).helped(rules, two(), Edge(1, 4), Edge(1, 4), emptyList()); assertTrue(s.aid!!.fits)
        fun start() = Ratings("""{"players":[{"id":"a","ALLIES":{"value":800,"games":20}},{"id":"b","ALLIES":{"value":1400,"games":20}}]}""")
        fun value(r: Ratings, id: String) = r.of(id)!!.get(Mode.ALLIES).value
        // As many won as lost, and by the throw of a coin.
        val even = start(); for (i in 1..30) even.count("$i", s, if (i % 2 == 0) WHITE else BLACK, 0, false); assertEquals(800.0, value(even, "a").toDouble(), 10.0); assertEquals(1400.0, value(even, "b").toDouble(), 10.0)
        val before = start(); var a = Ratings.Rating(800, 20); var b = Ratings.Rating(1400, 20); for (i in 1..30) { val w = if (i % 2 == 0) 1.0 else 0.0; val x = a; a = Ratings.Rating(Ratings.next(a, b.value, w), 20); b = Ratings.Rating(Ratings.next(b, x.value, 1 - w), 20) }
        println("thirty helped games: a ${value(even, "a")} b ${value(even, "b")}, without the rule a ${a.value} b ${b.value}"); assertTrue("without the rule he runs away", a.value > 950); assertEquals(800, value(before, "a"))
        val off = (1..400).map { seed -> val rnd = Random(seed); val r = start(); for (i in 1..30) r.count("$i", s, if (rnd.nextBoolean()) WHITE else BLACK, 0, false); Math.abs(value(r, "a") - 800) }.sorted()
        println("by coin: usual ${off[200]}, 95 % within ${off[380]}, worst ${off.last()}"); assertTrue(off.count { it <= 100 } >= 380)
        // What decides the help: his own moves, judged with the error that was measured (135 after one game), and never more than a step a game.
        val worst = (1..200).map { seed -> val rnd = java.util.Random(seed.toLong()); val l = Levels(); var last: Int? = null; var most = 0
            for (i in 1..30) { val at = 800 + 200 * rnd.nextGaussian(); l.add("$i", "a", Mode.ALLIES, DoubleArray(10) { k -> val z = (LevelFit.LEVELS[k] - at) / 230.0; -40 - z * z / 2 }, 25)
                val f = l.found("a", Mode.ALLIES)!!; last?.let { most = maxOf(most, Math.abs(f - it)) }; last = f }
            assertTrue(most <= Levels.STEP); Math.abs(last!! - 800) }.sorted()
        println("found after thirty games: usual ${worst[100]} off, 95 % within ${worst[190]}")
    }

    // "Make it even"

    @Test fun whatItAdvises() {
        val s = two(Mode.CLASSIC).build(rules); assertEquals(Edge(2, 3), s.evenAdvice(rules, 1300, 900)); assertEquals(Edge(1, 2), s.evenAdvice(rules, 900, 1100)); assertEquals(0, s.evenAdvice(rules, 900, 950)!!.step); assertNull(s.evenAdvice(rules, null, 900))
        val b = NewGame(who1 = "a", level = 1300, side = Side.BLACK).with(Mode.CLASSIC).build(rules); assertEquals(Edge(1, 3), b.evenAdvice(rules, 1300, 900)); assertEquals("cards at least", Edge(1, 1), b.evenAdvice(rules, 1300, 1600))
        assertNull("nine moves are too few", LevelFit.now(List(9) { DoubleArray(10) { i -> i / 10.0 } })); assertNotNull(LevelFit.now(List(10) { DoubleArray(10) { i -> i / 10.0 } }))
        assertTrue(s.canEven); assertTrue(b.canEven); for (x in listOf(two().build(rules), s.copy(practice = true), s.copy(battle = true), s.madeEven(rules, Edge(1, 2), null, 10))) assertFalse(x.canEven)
    }
    /** From the same position, with clock, moves and recording; the cards begin as in a new game, and it counts no more. */
    @Test fun theGameGoesOnWithHelp() {
        for (computer in listOf(false, true)) { val d = java.nio.file.Files.createTempDirectory("even").toFile().apply { deleteOnExit() }; val now = Executor { it.run() }
            val n = if (computer) NewGame(who1 = "a", level = 1300, side = Side.WHITE, clock = true).with(Mode.CLASSIC) else two(Mode.CLASSIC).copy(clock = true)
            val s = Sim(n.build(rules), FallbackEngine(Random(5)), 5, latency = 100); s.tape = Tape.open(d, "g", s.setup, s.dg, now, { s.time }, 1L)!!; s.run(14); assertNull(s.dg.ended); val moves = s.dg.game.moves.map { it.move.uci }; val plies = s.dg.pliesPlayed; assertTrue(plies >= 10)
            val next = s.setup.madeEven(rules, Edge(1, 3), Edge(1, 3), plies); assertEquals(plies, next.joined); assertEquals(next, GameSetup.parse(next.toJson().toString()))
            val fen = s.dg.saveFen; val state = s.dg.saveState(); s.tape!!.state(fen, state, s.dg); s.tape!!.leave(); val went = s.setup.evenState(state, next); val clock = state.getJSONObject("WHITE").getLong("clock")
            val x = Sim(next, FallbackEngine(Random(6)), 6, latency = 100); x.board = fen.substringBefore(' '); x.dg.game.newGame(fen); x.dg.restore(JSONObject(went.toString())); x.tape = Tape.open(d, "g", next, x.dg, now, { x.time }, 2L)!!; x.dg.goOn(x.time); x.step(1500)
            assertEquals("the same position", fen, x.dg.saveFen); assertEquals(plies, x.dg.pliesPlayed); assertTrue("nothing to move", x.dg.game.setupDifferences.isEmpty())
            val h = x.dg.hands.getValue(WHITE); assertTrue(h.enabled); assertTrue("the Shield from the start", CardType.SHIELD in h.cards); assertEquals(6, h.versions.size); assertFalse(x.dg.hands.getValue(BLACK).enabled)
            assertTrue("his own clock", clock - x.dg.saveState().getJSONObject("WHITE").getLong("clock") in 0L..3000L)
            x.run(8); if (x.dg.ended == null) { x.dg.resign(WHITE); x.step(1000) }
            val r = Replay.open(d, "g")!!; assertEquals("one game", moves, r.moves.take(moves.size).map { it.uci }); assertTrue(r.last > plies); assertEquals(Mode.CLASSIC, r.setup.mode); assertEquals(Mode.ALLIES, r.setupAt(plies).mode); assertEquals(Mode.CLASSIC, r.setupAt(plies - 1).mode)
            // The plain part tells how strong they are, the rest does not; for the numbers it counts no more.
            val own = LevelFit.of(r, Tape.read(d, "g"), WHITE); assertTrue(own.isNotEmpty()); assertTrue(own.all { it <= plies })
            assertTrue(Ratings().count("g", next, WHITE, 1300, false).isEmpty()); assertEquals("even", Ratings.whyNot(next, false, true))
            // The next game is what it was, and begins with what their levels ask for.
            val k = known(900, null); next.stronger(rules, k, Pairs(), n).let { assertEquals(-1, it.joined); assertNull(it.aid); assertEquals(Mode.CLASSIC, it.mode) } }
    }
}
