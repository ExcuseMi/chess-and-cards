package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Loose Pieces, Pick a Card and Bigger Pouch (0.15). */
class Cards3Test {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val LOOSE = CardType.LOOSE_PIECES; private val PICK = CardType.PICK_A_CARD; private val POUCH = CardType.BIGGER_POUCH
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = true).build(Rules(), Random(1))
    private val maia = NewGame(help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    /** White: a knight on f6 that a pawn takes; Black: a bishop on c5 that a rook takes. */
    private val fen = "k7/6p1/5N2/2b5/8/8/8/2R1K3 w - - 0 1"
    private val calm = "4k3/p6p/8/8/8/8/P6P/4K3 w - - 0 1"
    private fun table(fen: String, gems: Int, vararg c: CardType, set: GameSetup = two, seed: Int = 3) = Sim(set, FallbackEngine(Random(1)), seed, latency = 100).also { it.dg.game.newGame(fen); it.board = it.dg.game.position.placement; it.step(2500); it.dg.hands.getValue(W).restore(c.toList(), gems) }
    private fun Sim.hand(c: PieceColor = W) = dg.hands.getValue(c)
    private fun Sim.play(k: CardType, c: PieceColor = W, ms: Long = 3000) { assertTrue("$k", dg.playCard(c, hand(c).cards.indexOf(k))); step(ms) }
    private fun Sim.go(uci: String) { val m = dg.game.position.legalMoves.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(2500); if (dg.guardPrompt) { dg.keepMove(); step(600) } }
    private fun Sim.back(n: Int) { dg.takeBackButton(n); step(300); board = dg.game.position.placement; step(1500) }
    private fun Sim.again(set: GameSetup = two): Sim { val st = JSONObject().put("s", dg.saveState()).toString(); val fen = dg.saveFen; val have = board
        return Sim(set, FallbackEngine(Random(1)), 9, latency = 100).also { n -> n.dg.game.newGame(fen); n.dg.restore(JSONObject(st).getJSONObject("s")); n.board = have; n.step(4000) } }
    private fun Sim.three() = dg.choice!!.also { assertEquals(PICK, it.card) }.options.map { it as CardType }
    private fun Sim.turns(n: Int) { val l = listOf("a2a3", "a7a6", "a3a4", "a6a5", "h2h3", "h7h6", "h3h4", "h6h5", "e1e2", "e8e7", "e2e3", "e7e6", "e3e2", "e6e7", "e2e3", "e7e6", "e3e2", "e6e7", "e2e3", "e7e6", "e3e2", "e6e7"); val at = dg.pliesPlayed; for (u in l.drop(at).take(n)) go(u) }

    // Loose Pieces
    @Test fun looseShowsBothSidesUntilTheMove() {
        val s = table(fen, 2, LOOSE); s.play(LOOSE); assertEquals(1, s.hand().mana)
        fun lit(st: Status) = s.dg.marks.filter { it.color == st.color }.map { it.to }.toSet()
        assertEquals(setOf("f6"), lit(Status.LOOSE_YOURS)); assertEquals(setOf("c5"), lit(Status.LOOSE_HIS)); assertEquals(2, s.dg.marks.size); assertTrue("it gives no move away", s.dg.marks.all { it.from == null })
        val m = s.dg.task()!!.msg; assertEquals("loose_both", m.key); assertEquals("loose_yours", (m.args[0] as Msg).key); assertEquals("loose_black", (m.args[1] as Msg).key)
        assertEquals(Msg.of(JSONObject(m.save().toString())), m)
        // Steady: the same light at every moment, and still there after a minute.
        s.step(60_000); val f = (0 until 40).map { s.dg.frame(s.time + it * 97).colors.toList() }.toSet(); assertEquals("steady", 1, f.size)
        assertEquals("once a turn", "no_new", s.dg.whyNot(W, LOOSE)?.key ?: "")
        val n = s.again(); assertEquals(s.dg.marks.toSet(), n.dg.marks.toSet()); assertEquals(m, n.dg.task()!!.msg)
        s.go("e1e2"); assertTrue(s.dg.marks.none { it.color == Status.LOOSE_YOURS.color || it.color == Status.LOOSE_HIS.color })
        s.back(1); assertTrue(LOOSE in s.hand().cards); assertEquals(2, s.hand().mana)
    }
    /** Red: nobody protects it. Orange: the pawn protects the knight, but a knight for a pawn is a bad trade (owner, 12-29). An even trade is no warning. */
    @Test fun aBadTradeIsOrange() {
        fun lit(s: Sim, st: Status) = s.dg.marks.filter { it.color == st.color }.map { it.to }.toSet()
        val s = table("4k3/8/8/3p4/4N3/3P4/8/4K3 w - - 0 1", 1, LOOSE); s.play(LOOSE)
        assertEquals(setOf("e4"), lit(s, Status.LOOSE_TRADE)); assertEquals(emptySet<String>(), lit(s, Status.LOOSE_YOURS)); assertEquals("loose_trade", s.dg.task()!!.msg.key)
        val both = table("4k3/8/8/3p3r/4N3/3P4/8/4K2R w - - 0 1", 1, LOOSE); both.play(LOOSE)
        assertEquals(setOf("e4"), lit(both, Status.LOOSE_TRADE)); assertEquals(setOf("h1"), lit(both, Status.LOOSE_YOURS)); assertEquals(setOf("h5"), lit(both, Status.LOOSE_HIS)); assertEquals("loose_all", both.dg.task()!!.msg.key)
        val even = table("4k3/8/5n2/8/4N3/3P4/8/4K3 w - - 0 1", 1, LOOSE); even.play(LOOSE); assertEquals(emptySet<String>(), lit(even, Status.LOOSE_TRADE))
    }
    @Test fun nothingIsLoose() { val s = table(calm, 1, LOOSE); assertNull(s.dg.whyNot(W, LOOSE)); s.play(LOOSE); assertEquals("the gem comes back", 1, s.hand().mana); assertTrue(s.dg.marks.isEmpty()); assertEquals("loose_none_back", s.dg.task()!!.msg.key) }
    @Test fun looseAgainstHimSaysHis() { val s = table(fen, 1, LOOSE, set = maia); s.play(LOOSE); assertTrue((s.dg.task()!!.msg.args[1] as Msg).key in listOf("loose_his", "loose_their")) }
    @Test fun looseIsOnlyForYourOwnTurn() { val s = table(fen, 1, LOOSE); s.hand(B).restore(listOf(LOOSE), 3); assertFalse(s.dg.playCard(B, 0)); assertEquals(3, s.hand(B).mana) }

    // Pick a Card
    @Test fun threeDifferentUsefulCards() {
        for (seed in 1..25) {
            val s = table(calm, if (seed % 2 == 0) 1 else 4, CardType.SHIELD, PICK, CardType.ADVISOR, seed = seed); s.play(PICK); val l = s.three()
            assertEquals(3, l.toSet().size); assertFalse(PICK in l); assertTrue(l.none { it in s.hand().cards }); assertTrue(l.none { it.battle || it.botOnly })
            assertFalse("nothing is loose here", LOOSE in l); if (s.hand().mana == 0) assertFalse(CardType.DOUBLE_OR_NOTHING in l)
            for (c in l) assertTrue("$c ${s.dg.whyNot(W, c)}", c == CardType.DOUBLE_OR_NOTHING || s.dg.whyNot(W, c) == null)
        }
    }
    @Test fun theChosenOneTakesItsPlace() {
        val s = table(calm, 3, CardType.SHIELD, PICK, CardType.ADVISOR); s.play(PICK); assertEquals(2, s.hand().mana); val l = s.three(); val g = s.hand().mana
        assertTrue("the place is kept", s.hand().cards.size + 1 <= s.hand().help.cap); s.dg.choose(1); s.step(500)
        assertEquals(listOf(CardType.SHIELD, l[1], CardType.ADVISOR), s.hand().cards); assertNull(s.dg.choice); assertEquals(g, s.hand().mana)
        // Taken back: the card and its gem are home, the chosen one is gone, and the same three lie there again.
        s.go("a2a3"); s.back(1); assertEquals(listOf(CardType.SHIELD, PICK, CardType.ADVISOR), s.hand().cards); assertEquals(3, s.hand().mana)
        s.play(PICK); assertEquals(l, s.three())
    }
    @Test fun leftInTheMiddleOfChoosing() {
        val s = table(calm, 3, CardType.SHIELD, PICK, CardType.ADVISOR); s.play(PICK); val l = s.three()
        val n = s.again(); assertEquals(l, n.three()); assertEquals(2, n.hand().mana); assertEquals(listOf(CardType.SHIELD, CardType.ADVISOR), n.hand().cards)
        n.dg.choose(2); n.step(500); assertEquals(listOf(CardType.SHIELD, l[2], CardType.ADVISOR), n.hand().cards)
        val k = n.again(); assertNull(k.dg.choice); assertEquals(n.hand().cards, k.hand().cards); k.go("a2a3"); k.back(1); assertTrue(PICK in k.hand().cards); assertFalse(l[2] in k.hand().cards); k.play(PICK); assertEquals("also after leaving", l, k.three())
    }
    @Test fun leftWhileItLands() { val s = table(calm, 3, PICK); s.cardHangs = true; assertTrue(s.dg.playCard(W, 0)); val n = s.again(); assertNull(n.dg.choice); assertEquals(listOf(PICK), n.hand().cards); assertEquals(3, n.hand().mana); assertNull(n.hand().hold) }
    @Test fun itWaitsWhileSheMoves() {
        val s = table(calm, 3, PICK, CardType.SHIELD, CardType.ADVISOR); s.play(PICK); val l = s.three(); val clock = s.dg.clockMs.getValue(W); s.step(5000); assertTrue("the clock runs on", s.dg.clockMs.getValue(W) < clock - 4000)
        s.go("a2a3"); assertNull("not in the turn of the other", s.dg.choice); val n = s.again(); for (t in listOf(s, n)) { t.go("a7a6"); assertEquals(l, t.three()); assertTrue(t.hand().cards.none { it in l }); assertTrue("room for it", t.hand().cards.size < t.hand().help.cap)
            t.dg.choose(0); t.step(500); assertEquals(l[0], t.hand().cards[0]) }
    }
    @Test fun theOtherTwoStayAwayForTwoDraws() {
        for (seed in 1..12) { val s = table(calm, 5, PICK, seed = seed); s.play(PICK); val l = s.three(); s.dg.choose(0); s.step(500); val rest = l.drop(1)
            val drawn = ArrayList<CardType>(); var had = s.hand().cards.toSet(); var i = 0
            while (drawn.size < 2 && i++ < 12) { s.turns(1); s.hand().cards.toSet().let { drawn += it - had; had = it } }
            assertTrue("$seed $rest $drawn", drawn.take(2).none { it in rest }) }
    }
    @Test fun aBurntChoiceIsNotPaidBack() {
        val s = table(calm, 3, PICK, CardType.SHIELD); s.play(PICK); s.dg.choose(0); s.step(300); val got = s.hand().cards[0]; assertTrue(s.dg.swapCard(W, 0)); s.step(300); assertFalse(got in s.hand().cards)
        s.go("a2a3"); s.back(1); assertFalse(PICK in s.hand().cards); assertEquals(2, s.hand().mana); assertNull(s.dg.choice)
    }
    @Test fun notWhenThereAreNoThree() {
        val few = Rules().let { r -> r.copy(cardWeights = r.cardWeights.mapValues { (c, w) -> if (c in listOf(PICK, CardType.SHIELD, CardType.ADVISOR)) w else 0 }) }
        val s = Sim(two, FallbackEngine(Random(1)), 3, few, latency = 100); s.step(3000); s.hand().restore(listOf(PICK), 3)
        assertEquals("no_use_pick_a_card", s.dg.whyNot(W, PICK)!!.key); assertFalse(s.dg.playCard(W, 0)); assertEquals(3, s.hand().mana)
    }

    // Bigger Pouch
    @Test fun aFullPouchBuysOnePlace() {
        val s = table(calm, 4, POUCH); assertFalse(s.hand().affordable(POUCH)); assertFalse(s.dg.playCard(W, 0)); assertEquals(5, s.hand().price(POUCH)); s.hand().gainMana(1)
        s.play(POUCH); assertEquals(0, s.hand().mana); assertEquals(6, s.hand().manaMax); assertEquals(6, s.hand().price(POUCH)); assertEquals(5, s.hand(B).manaMax)
        s.go("a2a3"); s.back(1); assertEquals(5, s.hand().manaMax); assertEquals(5, s.hand().mana); assertTrue(POUCH in s.hand().cards)
    }
    /** One gem each turn, and one more in every second: 2 1 2 1 after the turn it was played in. */
    @Test fun anExtraGemEverySecondTurn() {
        val s = table(calm, 5, POUCH); s.play(POUCH); val got = ArrayList<Int>(); var n = s
        repeat(4) { val was = n.hand().mana; n.hand().restore(listOf(CardType.SHIELD), was); n.turns(2); got += n.hand().mana - was; if (it == 1) n = n.again() }
        assertEquals(listOf(2, 1, 2, 1), got); assertEquals(6, n.hand().manaMax); assertEquals(6, n.hand().mana)
        // Taken back and moved again: no gem twice.
        val was = n.hand().mana; n.back(1); n.turns(1); assertEquals(was, n.hand().mana)
    }
    @Test fun neverMoreThanTen() {
        val s = table(calm, 5, POUCH); for (n in 5 until 10) { s.hand().restore(listOf(POUCH), n); s.play(POUCH); assertEquals(n + 1, s.hand().manaMax) }
        s.hand().restore(listOf(POUCH), 10); assertEquals("no_use_bigger_pouch", s.dg.whyNot(W, POUCH)!!.key); assertFalse(s.dg.playCard(W, 0)); assertEquals(10, s.hand().mana)
        val n = s.again(); assertEquals(10, n.hand().manaMax); assertEquals(10, n.hand().mana)
        n.hand().restore(listOf(PICK), 10); for (i in 1..12) { n.play(PICK); assertFalse("no longer in the deck", POUCH in n.three()); n.dg.choose(0); n.step(300); n.hand().restore(listOf(PICK), 10); if (i == 1) n.turns(2) }
    }
    @Test fun leftWhileThePouchLands() { val s = table(calm, 5, POUCH); s.cardHangs = true; assertTrue(s.dg.playCard(W, 0)); val n = s.again(); assertEquals(5, n.hand().manaMax); assertEquals(5, n.hand().mana); assertTrue(POUCH in n.hand().cards) }

    // Together
    @Test fun wordsInBothLanguages() {
        fun strings(d: String) = java.io.File("src/main/res/$d").listFiles()!!.filter { it.extension == "xml" }.flatMap { f -> val l = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string"); (0 until l.length).map { l.item(it).attributes.getNamedItem("name").nodeValue to l.item(it).textContent.replace("\\'", "'") } }.toMap()
        val en = strings("values"); val nl = strings("values-nl")
        fun p(vararg a: String, more: Int = 0) = Pieces(a.map { it[0] to it.drop(1) }, bare = true, more = more)
        val one = Msg("loose_both", Msg("loose_yours", p("nf6")), Msg("loose_his", p("bc5")))
        assertEquals("Your knight on F6. His bishop on C5.", Dots.plain(MsgText.text(one, en::get))); assertEquals("Jouw paard op F6. Zijn loper op C5.", Dots.plain(MsgText.text(one, nl::get)))
        fun said(m: Msg, get: (String) -> String?) = Dots.plain(MsgText.text(m, get))
        val many = Msg("loose_yours", p("qd1", "nf6", "pa4", more = 2)); assertEquals("Your queen\u00a0D1, knight\u00a0F6, pawn\u00a0A4 and 2 more", said(many, en::get)); assertEquals("Jouw dame\u00a0D1, paard\u00a0F6, pion\u00a0A4 en nog 2", said(many, nl::get))
    }
    /** A colour in a text is a square in that colour: only names that exist, the same ones in both languages. */
    @Test fun colouredSquaresInTexts() {
        fun strings(d: String) = java.io.File("src/main/res/$d").listFiles()!!.filter { it.extension == "xml" }.flatMap { f -> Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>").findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2] } }.toMap()
        val asked = Regex("\\[([a-z]+)]"); fun of(t: String) = asked.findAll(t).map { it.groupValues[1] }.filter { it in Meaning.WORDS }.toList()
        val en = strings("values"); val nl = strings("values-nl"); assertEquals(listOf("blue", "white", "red"), of(en.getValue("setup_dm")))
        for ((k, v) in en) if (of(v).isNotEmpty()) assertEquals(k, of(v), of(nl.getValue(k)))
        for ((k, v) in en + nl) assertFalse("$k: $v", '[' in Dots.icons(v))
    }
    @Test fun heHasNoneAndBattleNeither() {
        val r = Rules(); for (c in listOf(LOOSE, PICK, POUCH)) { assertTrue(c in r.botNever); assertFalse(c in r.deck(true, true)); assertTrue(c in r.deck(false, false, true)) }
    }
    /** Whole games with the new cards often in the deck: nothing hangs, no card twice in a hand, never above ten. */
    @Test fun wholeGames() {
        val r = Rules().let { r -> r.copy(cardWeights = r.cardWeights + mapOf(LOOSE to 60, PICK to 60, POUCH to 60)) }; val seen = HashMap<CardType, Int>()
        for (seed in 1..10) { val s = Sim(if (seed % 2 == 0) two else maia, FallbackEngine(Random(seed)), seed, r); var top = 0
            s.onStep = { for (h in s.dg.hands.values) { top = maxOf(top, h.manaMax); assertTrue(h.mana <= h.manaMax && h.cards.size + (if (h.hold != null) 1 else 0) <= h.help.cap + 1) } }
            s.run(80); assertEquals("$seed", 0, s.doubles); assertTrue(top <= 10); assertTrue("$seed went on: ${s.dg.pliesPlayed}", s.dg.ended != null || s.dg.pliesPlayed >= 60); for ((c, n) in s.played) seen.merge(c, n, Int::plus) }
        println(seen); for (c in listOf(LOOSE, PICK, POUCH)) assertTrue("$c $seen", (seen[c] ?: 0) > 2)
    }
}
