package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.Ratings.Rating
import io.github.excusemi.evo.chesscore.PieceColor.WHITE
import org.junit.Assert.*
import org.junit.Test

class PlayersTest {
    private fun old(vararg p: Pair<String, Pair<Int, Int>>) = """{"players":[${p.joinToString { (n, r) -> """{"name":"$n","ALLIES":{"value":${r.first},"games":${r.second}}}""" }}],"done":[]}"""
    private fun game(p: Person?, name: String = p?.name ?: "") = GameSetup(PlayerSetup(name = name, who = p?.id ?: "", help = NewGame.NONE), PlayerSetup(PlayerKind.MAIA, 600, NewGame.NONE, slot = 2), preset = null)

    /** 0.7.2 with only "Jij": the number waits, nobody gets it by playing. */
    @Test fun aNumberWithoutANameWaits() {
        val (p, r) = Players.from(old("" to (598 to 12)), emptyList()); assertTrue(p.list.isEmpty()); assertFalse(p.asked)
        assertEquals(Rating(598, 12), r.of(Ratings.OLD)!!.get(Mode.ALLIES))
        val saar = p.add("Saar"); r.count("a", game(saar), WHITE, 600, false)
        val again = Ratings(r.json().toString()); assertEquals("not taken by who plays first", Rating(598, 12), again.of(Ratings.OLD)!!.get(Mode.ALLIES)); assertEquals(Rating(640, 1), again.of(saar.id)!!.get(Mode.CLASSIC))
        // A guest does not add to it either.
        assertTrue(again.count("b", game(null), WHITE, 600, false).isEmpty()); assertEquals(12, again.of(Ratings.OLD)!!.games)
        assertTrue(again.clash(saar.id).isEmpty()); again.give(saar.id, emptySet()); assertNull(again.of(Ratings.OLD)); assertEquals(Rating(598, 12), again.of(saar.id)!!.get(Mode.ALLIES)); assertEquals(Rating(640, 1), again.of(saar.id)!!.get(Mode.CLASSIC))
    }
    @Test fun namesKeepTheirNumbers() {
        val (p, r) = Players.from(old("Emma" to (640 to 3), "" to (598 to 12), "Tom" to (560 to 1)), listOf("emma ", "Oma"))
        assertEquals(listOf("Emma", "Tom", "Oma"), p.list.map { it.name }); assertEquals(3, p.list.map { it.pic }.toSet().size)
        assertEquals(640, r.of(p.named("Emma")!!.id)!!.get(Mode.ALLIES).value); assertEquals(560, r.of(p.named("tom")!!.id)!!.get(Mode.ALLIES).value); assertNull(r.of(p.named("Oma")!!.id))
        // Both have games: he says which one stays, and never loses one unasked.
        val e = p.named("Emma")!!.id; assertEquals(listOf(Mode.ALLIES), r.clash(e))
        val b = Ratings(r.json().toString()); b.give(e, emptySet()); assertEquals(Rating(640, 3), b.of(e)!!.get(Mode.ALLIES))
        r.give(e, setOf(Mode.ALLIES)); assertEquals(Rating(598, 12), r.of(e)!!.get(Mode.ALLIES))
    }
    @Test fun nothingAtAll() { val (p, r) = Players.from(null, emptyList()); assertTrue(p.list.isEmpty()); assertTrue(r.players.isEmpty()) }
    @Test fun aNewNameKeepsEverything() {
        val p = Players(); val e = p.add("Emma"); val r = Ratings(); r.count("a", game(e), WHITE, 600, false)
        p.put(e.copy(name = "Em", pic = "owl")); val q = Players(p.json().toString()); assertEquals("Em", q.of(e.id)!!.name); assertEquals("owl", q.of(e.id)!!.pic)
        // The saved game has the old name and the same player.
        val s = q.resolve(GameSetup.parse(game(e).toJson().toString())); assertEquals("Em", s.white.name); assertEquals(e.id, s.white.who)
        r.count("b", s, WHITE, 600, false); assertEquals(2, r.of(e.id)!!.games)
    }
    @Test fun noNameTwice() {
        val p = Players(); val e = p.add("Emma"); assertEquals("same", p.wrong(" EMMA ")); assertEquals("empty", p.wrong("  ")); assertNull(p.wrong("emma", e.id)); assertNull(p.wrong("Tom"))
        p.add("Tom"); assertEquals("same", p.wrong("tom", e.id))
    }
    @Test fun whoIsGoneIsAGuest() {
        val p = Players(); val e = p.add("Emma"); val s = game(e); p.remove(e.id); val x = p.resolve(s); assertEquals("", x.white.who); assertEquals("", x.white.name)
        val n = p.resolve(NewGame(name1 = "Emma", who1 = e.id)); assertEquals("", n.who1 + n.name1)
    }
    /** From before 0.8: a name without an id. */
    @Test fun aSavedGameFindsItsPlayer() {
        val p = Players(); val e = p.add("Emma"); val s = p.resolve(game(null, "emma")); assertEquals(e.id, s.white.who); assertEquals("Emma", s.white.name); assertEquals("", p.resolve(game(null, "Tom")).white.who)
        assertEquals("resume_" + e.id, Saved.key(s)); assertEquals("resume", Saved.key(game(null)))
    }
    @Test fun eightPlayers() {
        val p = Players(); for (i in 1..8) { assertFalse(p.full); p.add("P$i") }; assertTrue(p.full); assertEquals(8, p.list.map { it.pic }.toSet().size); assertEquals(8, p.list.map { it.id }.toSet().size)
        assertEquals(p.list, Players(p.json().toString()).list)
    }
    @Test fun twoPlayers() {
        val p = Players(); val e = p.add("Emma"); val t = p.add("Tom")
        val n = p.resolve(NewGame(two = true, who1 = e.id, who2 = t.id)); val s = n.build(Rules()); assertEquals(e.id to t.id, s.white.who to s.black.who); assertEquals("Tom", s.black.name); assertTrue(Ratings.counts(s))
        assertEquals("not the same one twice", "", p.resolve(NewGame(two = true, who1 = e.id, who2 = e.id)).who2)
        assertFalse("one is a guest", Ratings.counts(p.resolve(NewGame(two = true, who1 = e.id)).build(Rules())))
        assertEquals(n.who1 to n.who2, NewGame.from(s).let { it.who1 to it.who2 }); assertEquals(n, NewGame.parse(n.toJson().toString()))
    }
    @Test fun hisOwnChoicesComeBack() {
        val a = NewGame.FIRST.with(Mode.CLASSIC).copy(level = 1000, side = Side.BLACK, amount1 = Amount.NONE, bar = EvalMode.OFF, board = "on")
        val b = NewGame.FIRST.own(org.json.JSONObject(a.own().toString())); assertEquals(Mode.CLASSIC, b.mode); assertEquals(1000, b.level); assertEquals(Side.BLACK, b.side); assertEquals(Amount.NONE, b.amount1); assertEquals(EvalMode.OFF, b.bar)
        assertEquals("a new player starts at the first opponent", GameSetup.ELO_MIN to Mode.ALLIES, a.own(null).let { it.level to it.mode })
    }
    /** The recording knows who played, by id. */
    @Test fun theRecordingHasTheId() { val p = Players(); val e = p.add("Emma"); assertEquals(e.id, game(e).toJson().getJSONObject("white").getString("who")) }
}
