package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.Ratings.Rating
import io.github.excusemi.evo.chesscore.PieceColor.BLACK
import io.github.excusemi.evo.chesscore.PieceColor.WHITE
import org.junit.Assert.*
import org.junit.Test

class RatingsTest {
    private fun two(a: String, b: String, battle: Boolean = false) = GameSetup(PlayerSetup(name = a, who = a, help = NewGame.NONE), PlayerSetup(name = b, who = b, slot = 2, help = NewGame.NONE), preset = null, battle = battle)
    private fun maia(name: String, elo: Int = 600) = GameSetup(PlayerSetup(name = name, who = name, help = NewGame.NONE), PlayerSetup(PlayerKind.MAIA, elo, NewGame.NONE, slot = 2), preset = null)

    @Test fun formula() {
        assertEquals(0.5, Ratings.expected(600, 600), 1e-9); assertEquals(1 / 11.0, Ratings.expected(600, 1000), 1e-9)
        assertEquals(640, Ratings.next(Rating(600, 0), 600, 1.0)); assertEquals(560, Ratings.next(Rating(600, 4), 600, 0.0))
        assertEquals(616, Ratings.next(Rating(600, 5), 600, 1.0)); assertEquals(600, Ratings.next(Rating(600, 9), 600, 0.5))
        assertEquals(100, Ratings.next(Rating(110, 0), 110, 0.0))
    }
    @Test fun againstMaia() {
        val r = Ratings(); val c = r.count("a", maia("Emma"), WHITE, 600, false)
        assertEquals(mapOf(WHITE to Ratings.Change(Mode.CLASSIC, 640, 40)), c)
        assertEquals(Rating(640, 1), r.of("Emma")!!.get(Mode.CLASSIC)); assertEquals(Rating(600, 0), r.of("Emma")!!.get(Mode.BATTLE))
        // Maia's level is the one given, not the one in the setup.
        assertEquals(673, Ratings().count("b", maia("Emma", 2200), WHITE, 1000, false)[WHITE]!!.value)
    }
    @Test fun twoPlayersChangeBothFromTheirOldNumbers() {
        val r = Ratings(); r.count("a", two("Emma", "Tom"), BLACK, 800, false)
        assertEquals(560, r.of("Emma")!!.get(Mode.CLASSIC).value); assertEquals(640, r.of("Tom")!!.get(Mode.CLASSIC).value)
        val c = r.count("b", two("Emma", "Tom"), null, 800, false); assertEquals(0, c[WHITE]!!.by + c[BLACK]!!.by); assertTrue(c[WHITE]!!.by > 0)
        r.count("c", two("Emma", "Tom", battle = true), WHITE, 800, false); assertEquals(Rating(640, 1), r.of("Emma")!!.get(Mode.BATTLE)); assertEquals(2, r.of("Emma")!!.get(Mode.CLASSIC).games)
    }
    /** Over the opponents: who plays, with the number of this kind of game. */
    @Test fun whatIsToldOfAPlayer() {
        val r = Ratings(); r.count("a", maia("Emma"), WHITE, 600, false); r.count("b", two("Emma", "Tom", battle = true), BLACK, 800, false)
        assertEquals(Rating(640, 1), r.told("Emma", Mode.CLASSIC)); assertEquals(Rating(560, 1), r.told("Emma", Mode.BATTLE)); assertEquals(Rating(640, 1), r.told("Tom", Mode.BATTLE))
        // No games: only a starting number, the page says so.
        assertEquals(0, r.told("Emma", Mode.ALLIES)!!.games); assertEquals(0, r.told("Tom", Mode.CLASSIC)!!.games); assertEquals(0, r.told("new", Mode.CLASSIC)!!.games)
        // A guest, also with numbers from before there were players.
        val old = Ratings("""{"players":[{"id":"","CLASSIC":{"value":800,"games":9}}]}"""); assertEquals(9, old.of(Ratings.OLD)!!.games); assertNull(old.told("", Mode.CLASSIC))
    }
    @Test fun whatDoesNotCount() {
        val r = Ratings()
        for ((i, s) in listOf(two("Emma", ""), two("Emma", "Emma"), two("", "")).withIndex()) assertTrue(r.count("$i", s, WHITE, 600, false).isEmpty())
        assertTrue(r.count("x", maia("Emma"), WHITE, 600, true).isEmpty()); assertTrue(r.players.isEmpty())
    }
    @Test fun aGameThatWasNeverPlayedDoesNotCount() {
        assertFalse(Ratings.played(Ev.RESIGN, 0)); assertFalse(Ratings.played(Ev.RESIGN, 9)); assertTrue(Ratings.played(Ev.RESIGN, 10)); assertTrue(Ratings.played(Ev.CHECKMATE, 4))
        val r = Ratings(); assertTrue(r.count("a", maia("Emma"), BLACK, 600, false, played = false).isEmpty()); assertNull(r.of("Emma"))
    }
    @Test fun neverTwiceAlsoAfterARestart() {
        val r = Ratings(); val c = r.count("a", maia("Emma"), WHITE, 600, false)
        val again = Ratings(r.json().toString())
        assertEquals(c, again.count("a", maia("Emma"), WHITE, 600, false)); assertEquals(Rating(640, 1), again.of("Emma")!!.get(Mode.CLASSIC))
        for (i in 1..30) again.count("g$i", maia("Emma"), null, 600, false); assertEquals(31, again.of("Emma")!!.get(Mode.CLASSIC).games)
    }
    @Test fun aMoveTakenBackIsKeptWithTheGame() {
        val set = maia("Emma", 1000); val s = Sim(set, FallbackEngine(kotlin.random.Random(1)), 3, latency = 100)
        s.step(3000); assertFalse(s.dg.tookBack); s.dg.change(set.copy(black = set.black.copy(elo = 800))); assertEquals(800, s.dg.level); s.dg.change(set); assertEquals("the lowest she had", 800, s.dg.level)
        s.dg.takeBackButton(1); assertFalse("nothing to take back", s.dg.tookBack)
        s.board = s.dg.game.position.play("e2e4").placement; s.step(3000); s.dg.takeBackButton(1); assertTrue(s.dg.tookBack)
        val n = Sim(set, FallbackEngine(kotlin.random.Random(1)), 3, latency = 100); n.dg.restore(org.json.JSONObject(s.dg.saveState().toString()))
        assertTrue(n.dg.tookBack); assertEquals(800, n.dg.level); assertTrue(n.dg.continued)
    }
    @Test fun aGuestDoesNotCount() {
        val r = Ratings(); assertTrue(r.count("a", maia(""), WHITE, 600, false).isEmpty()); assertTrue(r.count("b", two("Emma", ""), WHITE, 600, false).isEmpty()); assertTrue(r.players.isEmpty())
    }
    @Test fun whyAGameDoesNotCount() {
        assertEquals("guest", Ratings.whyNot(two("", ""), false, true)); assertEquals("guest", Ratings.whyNot(two("Emma", ""), true, false)); assertEquals("guest", Ratings.whyNot(maia(""), false, true))
        assertEquals("back", Ratings.whyNot(maia("Emma"), true, true)); assertEquals("short", Ratings.whyNot(maia("Emma"), false, false)); assertNull(Ratings.whyNot(maia("Emma"), false, true)); assertNull(Ratings.whyNot(two("Emma", "Tom"), false, true))
    }
    /** Back after the game's own warning, or by a card: the game still counts. */
    @Test fun onlyTheMenuKeyStopsTheCount() {
        val set = NewGame(help = HelpChoice.ALLIES, level = 1000).build(Rules())
        fun played(): Sim { val s = Sim(set, FallbackEngine(kotlin.random.Random(1)), 3, latency = 100); s.step(3000); s.board = s.dg.game.position.play("e2e4").placement; s.step(3000); assertTrue(s.dg.game.moves.isNotEmpty()); return s }
        played().let { s -> s.dg.takeBackButton(1, card = true); assertFalse(s.dg.tookBack) }
        played().let { s -> DungeonGame::class.java.getDeclaredField("guardSquare").apply { isAccessible = true }.set(s.dg, "e4"); s.dg.takeBackButton(1); assertTrue(s.dg.game.moves.isEmpty()); assertFalse(s.dg.tookBack) }
        played().let { s -> s.dg.takeBackButton(1); assertTrue(s.dg.tookBack) }
    }
    @Test fun reset() { val r = Ratings(); r.count("a", maia("Emma"), WHITE, 600, false); r.reset("Emma"); assertNull(r.of("Emma")) }
    @Test fun theBossThatFits() {
        assertNull(Ratings.fits(null)); assertNull("no game counted yet", Ratings.fits(Rating(1000, 0)))
        assertEquals(1000, Ratings.fits(Rating(1010, 1))); assertEquals(1100, Ratings.fits(Rating(1080, 5))); assertEquals(600, Ratings.fits(Rating(150, 9))); assertEquals(GameSetup.ELO_MAX, Ratings.fits(Rating(3100, 9)))
        // Each kind of game its own.
        val r = Ratings(); val id = r.count("g", maia("Emma"), WHITE, 700, false).values.single(); val m = maia("Emma").mode; assertNotNull(Ratings.fits(r.told("Emma", m))); assertEquals((id.value + 49) / 100 * 100, Ratings.fits(r.told("Emma", m))); assertNull(Ratings.fits(r.told("Emma", Mode.entries.first { it != m })))
    }
    /** The exact level, also one between two animals, is what counts and what a saved game, the list and Look back know. */
    @Test fun theExactLevelIsKept() {
        for (l in MaiaLevel.STEPS) { val s = NewGame().copy(level = l).build(Rules()); val b = listOf(s.white, s.black).single { it.kind == PlayerKind.MAIA }
            assertEquals(l, b.elo); assertEquals(l, GameSetup.parse(s.toJson().toString()).let { x -> if (x.white.kind == PlayerKind.MAIA) x.white.elo else x.black.elo }); assertEquals(l, NewGame().own(NewGame(level = l).own()).level) }
    }
}
