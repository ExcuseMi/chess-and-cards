package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.PhoneTable.Box
import io.github.excusemi.dungeonchess.fx.table.Boss
import io.github.excusemi.dungeonchess.fx.table.LyingStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places on a phone (dungeon/AIR.md): nothing lies over what has to be seen, and all of it is on the screen. */
class PhoneTableTest {
    private val phones = listOf(PhoneTable(1560), PhoneTable(1600), PhoneTable(1560, 60), PhoneTable(1600, 60), PhoneTable(1500), PhoneTable(1680, 70))

    /** What is there all the time. */
    private fun PhoneTable.always() = mapOf("back" to Box(14, keys, 96, 104), "keys" to Box(506, keys, 200, 104), "clock" to clock, "frame" to frame, "bar" to bar, "resign" to resign, "draw" to draw, "pile" to pile,
        "gems" to gems, "lights" to lights, "lying" to lying, "fire" to fire, "cards" to cards)
    private fun PhoneTable.edge() = mapOf("name" to name, "his" to takenHis, "yours" to takenYours)
    private fun apart(t: PhoneTable, m: Map<String, Box>) { val l = m.toList(); for (i in l.indices) for (j in 0 until i) assertTrue("${t.high}/${t.top}: ${l[i]} and ${l[j]}", !l[i].second.hits(l[j].second)) }

    @Test fun `nothing on the table overlaps`() { for (t in phones) { apart(t, t.always()); apart(t, t.edge()) } }

    @Test fun `everything is on the screen`() { for (t in phones) { val all = Box(0, t.top, 720, t.high - t.top)
        for ((k, b) in t.always().filterKeys { it != "back" && it != "keys" } + t.edge() + mapOf("talk" to t.talk, "high" to t.talkHigh, "low" to t.low, "answers" to t.answers, "slot" to t.slot, "strip" to t.strip)) assertTrue("${t.high}: $k $b", all.holds(b)) } }

    @Test fun `the name is on the frame and off the board`() { for (t in phones) { assertTrue(t.name.hits(t.frame)); for (b in t.edge().values + t.talk) assertTrue("$b", !b.hits(t.board)); assertTrue(t.frame.holds(t.board)) } }

    @Test fun `what is asked has its place between board and lower edge`() { for (t in phones) { for (b in listOf(t.low, t.strip, t.answers)) assertTrue(!b.hits(t.frame)); assertTrue(!t.answers.hits(t.strip)); assertTrue(t.low.holds(t.answers)) } }

    @Test fun `a face with ears and horns is free of keys, names and words`() {
        val all = PhoneTable.HEAD.keys.map { Boss.of(it) }
        assertEquals(PhoneTable.HEAD.keys, all.map { it.id }.toSet()); assertEquals(PhoneTable.HEAD.keys, PhoneTable.UP.keys); assertTrue(PhoneTable.HEAD.keys.containsAll(io.github.excusemi.dungeonchess.Boss.ALL.map { it.id }))
        for (t in phones.filter { it.top <= 60 && it.high >= 1560 }) for (b in all) {
            val h = PhoneTable.HEAD.getValue(b.id); val up = t.seat(b).up.toInt(); assertTrue("${b.id} ends above the bend of the picture", h.bottom < b.fix); val on = h.copy(y = h.y - up)
            for ((k, x) in t.always().filterKeys { it == "back" || it == "keys" || it == "clock" || it == "frame" } + t.edge()) assertTrue("${t.high}: ${b.id} $on and $k $x", !on.hits(x))
            if (t.talkOf(b.id) === t.talk) assertTrue("${t.high}: ${b.id} $on and words ${t.talk}", !on.hits(t.talk))
        }
    }

    @Test fun `the cards can be read and the board is large`() { for (t in phones.filter { it.high >= 1560 }) { assertTrue(t.card >= 200); assertTrue(t.card * 3 <= 700); assertEquals(500, t.frame.w); assertTrue(t.cards.h >= t.card * 3 / 2 + 24)
        assertTrue("the opponent keeps his height", t.frame.y >= 637) } }

    /** Every number of cards that can lie there, with names of one and of two lines: all in the column, and each keeps its name and its number in sight. */
    @Test fun `cards on the table show their name and number`() {
        for (t in phones) for (n in 1..5) for (m in 0 until (1 shl n)) {
            val two = List(n) { if (m shr it and 1 == 1) 2 else 1 }; val l = LyingStack.of(t.lying.w.toFloat(), t.lying.h.toFloat(), 144f, two); val r = LyingStack.badge(n); val what = "${t.high} $two $l"
            assertEquals(what, n, l.size)
            for ((i, c) in l.withIndex()) {
                assertTrue(what, c.x - c.w / 2 >= 0 && c.y - c.h / 2 >= 0 && c.x + c.w / 2 - LyingStack.inset(c.w, n) + r <= t.lying.w && c.bottom <= t.lying.h)
                assertTrue("$what large enough", c.w >= (if (n < 3) 136 else if (n < 4) 125 else if (n < 5) 110 else 86) - (if (t.high < 1560) 16 else 0))
                // The name ends 4.5 % above the lower edge; two lines begin at 76 % of the height, one at 84 %.
                if (i > 0) { val name = c.y - c.h / 2 + c.h * (if (two[i] > 1) 0.76f else 0.84f); assertTrue("$what name", name >= l[i - 1].bottom); assertTrue("$what number", c.bottom - 2 * r - 1 >= l[i - 1].bottom) }
                assertTrue("the name ends before the number", c.w * (LyingStack.MID + LyingStack.ROOM / 2) <= c.w - LyingStack.inset(c.w, n) - r)
            }
        }
        assertEquals(emptyList<LyingStack.Lies>(), LyingStack.of(160f, 300f, 144f, emptyList()))
    }

    /** The digits can be read from a chair: each side its own plate, apart and inside the place of the clocks. */
    @Test fun `each side has its own clock`() { for (t in phones + wide + low) { val (w, b) = t.clocks(); assertTrue(!w.hits(b)); assertTrue(t.clock.holds(w) && t.clock.holds(b)); assertTrue("$w", w.h >= 50 && w.w >= 180) } }

    /** Brighter while it runs, red near the end; nothing that blinks. */
    @Test fun `a clock shows who is to move and when it is nearly over`() { val f = io.github.excusemi.dungeonchess.fx.ui21.ClockPlate.Companion::face; val p = io.github.excusemi.dungeonchess.fx.ui21.Painted.Face.entries.associateBy { it.name }
        assertEquals(p["BRONZE"], f(true, false)); assertEquals(p["IRON"], f(false, false)); assertEquals(p["RED"], f(true, true)); assertEquals(p["RED"], f(false, true)) }

    /** The gems stay in sight when a sign or a word takes their place (owner, 12-29). */
    @Test fun `the gems have a second place`() { for (t in phones) { val g = t.gemsAside; for (o in listOf(t.frame, t.strip, t.resign, t.draw, t.bar, t.lying, t.fire, t.cards)) assertTrue("${t.high} $o", !g.hits(o)); assertTrue(g.x >= 0 && g.right <= 720 && g.h >= 50) } }

    /** Screen pictures are only refused on the Evo, where Vision reads along. */
    @Test fun `a phone allows screenshots`() { assertTrue(!Hidden.hides(false, "some.keeper/.Service")); assertTrue(Hidden.hides(true, "some.vision/.Service")); assertTrue(!Hidden.hides(true, "none")) }

    @Test fun `the end has room for its rows and the board of the lesson`() { for (t in phones) { assertTrue(t.endRow(0).bottom <= t.high - 16); for (n in 1..3) assertTrue(!t.endRow(n).hits(t.endRow(n - 1)))
        for (four in listOf(false, true)) assertTrue("${t.high}/${t.top} $four ${t.endBoard(four)}", t.endBoard(four) >= 300) } }

    /** The pieces are moved on the screen (owner, 12-29, sketch B): the board as wide as the phone, the cards stick out under it. */
    private val wide = listOf(PhoneTable(1560, big = true), PhoneTable(1600, big = true), PhoneTable(1560, 60, big = true), PhoneTable(1600, 60, big = true), PhoneTable(1500, big = true), PhoneTable(1680, 70, big = true), PhoneTable(1733, 70, corner = true, big = true)) + free()
    /** Without a clock. */
    private fun free() = listOf(PhoneTable(1560, big = true, clock = false), PhoneTable(1600, 60, big = true, clock = false), PhoneTable(1500, big = true, clock = false), PhoneTable(1680, 70, big = true, clock = false), /* The Evo, played on its screen. */ PhoneTable(1920, big = true, clock = false))

    @Test fun `a resting card shows its picture`() { for (t in free()) { assertTrue("${t.high} ${t.cards.h}", t.cards.h >= (if (t.high < 1560) 125 else 150)); assertTrue("${t.high} ${t.restScale}", t.card * t.restScale >= (if (t.high < 1560) 100 else 130) && t.cards.h >= t.card * 1.5f * t.restScale * 0.79f) } }

    @Test fun `the wide board has everything in its place`() { for (t in wide) {
        val m = t.always() - "lights" + mapOf("gemsHigh" to t.gemsHigh, "talk" to t.talk); apart(t, m)
        // One stone with its number: under what is asked, left of a resting card, and where there are too many those go down.
        t.gemsAside.let { g -> for (o in listOf(t.strip, t.frame, t.fire)) assertTrue("${t.high} $o", !g.hits(o)); assertTrue(g.x >= 0 && g.bottom <= t.high - 12); assertTrue("${t.high} ${g.right}", t.besideCards(1) && !t.besideCards(5)) }; apart(t, t.edge())
        val all = Box(0, t.top, 720, t.high - t.top); for ((k, b) in m.filterKeys { it != "back" && it != "keys" } + t.edge() + mapOf("answers" to t.answers, "slot" to t.slot, "hand" to t.hand.copy(h = 1))) assertTrue("${t.high}: $k $b", all.holds(b))
        for (b in listOf(t.low, t.strip, t.answers)) assertTrue(!b.hits(t.frame)); assertTrue("${t.high}", !t.answers.hits(t.strip)); for (b in t.edge().values + t.talk) assertTrue("$b", !b.hits(t.board))
        // A tapped card stands whole; at rest its number and its picture are there.
        assertTrue(t.cards.h >= 110); assertEquals(t.cards.y, t.hand.y + 20 + t.rest); assertTrue(t.hand.y + 20 + t.card * 3 / 2 <= t.high - 24)
        // Whatever comes in the place of the lights takes only what steps aside.
        for (b in listOf(t.gems, t.fire)) assertTrue(!t.lights.hits(b)); for (b in listOf(t.resign, t.draw, t.pile)) assertTrue(b.x >= t.aside.x && b.right <= t.aside.right)
        if (t.high >= 1560) { assertEquals(712, t.frame.w); assertTrue("the opponent keeps his height", t.frame.y >= 637 - PhoneTable.HIGHER) } else assertTrue(t.frame.w >= 670) } }

    @Test fun `on the wide board a head is free too`() { for (t in wide.filter { it.top <= 60 && it.high in 1560..1600 }) for ((id, h) in PhoneTable.HEAD) { if (t.frame.y < 637 && id in PhoneTable.LOW_HEAD) continue
        val on = h.copy(y = h.y - t.seat(Boss.of(id)).up.toInt())
        for ((k, x) in mapOf("bar" to t.bar, "lying" to t.lyingAt(id), "gems" to t.gemsHigh, "clock" to t.clock, "frame" to t.frame, "keys" to Box(506, t.keys, 200, 104)) + t.edge()) if ((k != "clock" || t.frame.y >= 637) && (id != "bull" || k != "gems" /* under his horn and beside his ear, looked at */)) assertTrue("${t.high}: $id $on and $k $x", !on.hits(x))
        assertTrue("$id", t.lyingAt(id).w >= 76) } }

    // ------------------------------------------------------------------ a low screen on its side (a chess clock, 1280 x 480; owner 2026-12-30)
    private val low = WideTable()
    private val back = Box(BackKey.X, BackKey.Y, BackKey.W, BackKey.H); private val keys = Box(low.keysAt, low.keys, 200, 104)
    private val screen = Box(0, 0, WideTable.WIDE, WideTable.HIGH)

    @Test fun `on a low screen nothing overlaps and all of it is on the screen`() {
        val m = mapOf("back" to back, "keys" to keys, "clock" to low.clock, "bar" to low.bar, "lying" to low.lying, "name" to low.name, "his" to low.takenHis, "yours" to low.takenYours, "frame" to low.frame,
            "gems" to low.gems, "pile" to low.pile, "fire" to low.fire, "resign" to low.resign, "draw" to low.draw, "lights" to low.lights, "cards" to low.cards)
        apart(low, m); for ((k, b) in m) assertTrue("$k $b", screen.holds(b))
        for ((k, b) in mapOf("talk" to low.talk, "strip" to low.strip, "answers" to low.answers, "slot" to low.slot)) assertTrue("$k $b", screen.holds(b))
    }

    @Test fun `on a low screen words and answers cover nothing that stays`() {
        for (b in listOf(low.strip, low.answers, low.low)) for (o in listOf(low.frame, low.gems, low.pile, low.fire, low.cards)) assertTrue("$b $o", !b.hits(o))
        assertTrue(low.strip.holds(low.answers)); assertTrue(low.strip.holds(low.lights)); for (b in listOf(low.resign, low.draw)) assertTrue(low.aside.holds(b))
        // The words lie over the name and what was taken, which wait; never over the board, the bar or the cards on the table.
        for (o in listOf(low.frame, low.bar, low.lying)) assertTrue("$o", !low.talk.hits(o)); for (o in listOf(low.name, low.takenHis, low.takenYours)) assertTrue("$o", low.talk.hits(o))
        assertTrue(low.frame.holds(low.board)); assertEquals(low.frame.w, low.frame.h); assertTrue(low.tray.holds(low.slot) && low.tray.holds(low.strip) && low.tray.holds(low.frame))
    }

    @Test fun `on a low screen every head is whole and free`() { for ((id, h) in PhoneTable.HEAD) {
        val up = low.seat(Boss.of(id)).up; val k = WideTable.SCALE; assertTrue("$id ends above the bend of the picture", h.bottom < Boss.of(id).fix)
        // Half a unit of rounding on every side.
        val on = Box((h.x * k).toInt() + 1, ((h.y - up) * k).toInt() + 1, (h.w * k).toInt() - 1, (h.h * k).toInt() - 1)
        assertTrue("$id $on", Box(0, 0, WideTable.PANE, WideTable.HIGH).holds(on))
        // The Bull's cards lie under his horns, beside his ears.
        for ((n, x) in mapOf("back" to back, "keys" to keys, "clock" to low.clock, "bar" to low.bar, "talk" to low.talk, "name" to low.name) + (if (id == "bull") emptyMap() else mapOf("lying" to low.lyingAt(id)))) assertTrue("$id $on and $n $x", !on.hits(x))
        assertTrue("$id ${low.lyingAt(id)}", low.lyingAt(id).w >= 115 && low.lyingAt(id).x >= 0) } }

    @Test fun `four cards fit in the hand of a low screen`() { assertTrue(low.hand.y + 20 + low.card * 3 / 2 <= WideTable.HIGH - 24); assertTrue("four of them can be read", low.cards.w / 4 >= 150); assertEquals(0, low.rest) }

    /** Only a screen that stands on its side by itself and is low; the Evo, a phone (also when it is held on its side) and a tablet keep what they have. */
    @Test fun `what a low screen is`() {
        assertTrue(Look.low(1280, 480, false)); assertTrue(Look.low(480, 1280, true)); assertTrue(Look.low(1920, 720, false))
        for ((w, h) in listOf(720 to 1920, 1080 to 2340, 1200 to 1920, 1600 to 2560, 1920 to 1200, 2560 to 1600, 1024 to 768)) assertTrue("$w x $h", !Look.low(w, h, false))
        // Turned: a phone and a tablet on their side, the Evo lying.
        for ((w, h) in listOf(2340 to 1080, 1920 to 1200, 1920 to 720)) assertTrue("$w x $h turned", !Look.low(w, h, true))
    }

    /** With any number of cards the gems have a place beside them and every card stays in sight. */
    @Test fun `the cards step aside for the gems`() { for (t in free().filter { it.big }) for (n in 1..10) if (!t.besideCards(n)) { val (k, x) = t.besideGems(n); val half = minOf(720f, n.toFloat() * t.card) * t.restScale * k / 2
        assertTrue("${t.high} $n", 360 + x - half >= t.gemsAside.right && 360 + x + half <= 720); assertTrue("still to be read: ${t.high} $n $k", k > 0.7f) } }

    /** Nothing is lifted on the screen: each of these has its own words in both languages. */
    @Test fun `on the screen a piece is tapped`() { for (l in listOf("values", "values-nl")) { val all = java.io.File("src/main/res/$l").listFiles()!!.filter { it.extension == "xml" }.joinToString("") { it.readText() }
        for (k in MsgText.SCREEN) { assertTrue("$l $k", "\"$k\"" in all); val t = all.substringAfter("\"${MsgText.name(k, true)}\">", "").substringBefore("<"); assertTrue("$l $k", t.isNotEmpty() && !Regex("(?i)\\b(lift|til)\\b").containsMatchIn(t)) } }
        assertEquals("msg_now_turn", MsgText.name("msg_now_turn", false)) }

    /** On the Evo's screen the cards lie whole under the board, without an empty strip below them. */
    @Test fun `the table fills a screen as high as the Evo's`() { for (c in listOf(true, false)) { val t = PhoneTable(1920, big = true, clock = c); assertEquals(712, t.frame.w); assertTrue(t.cards.h in t.card * 3 / 2..t.card * 3 / 2 + 60); assertEquals(1f, t.restScale, 0f) } }

    /** Everybody may choose, also on the Evo; it starts on its own board (owner, 2027-01-02). */
    @Test fun `the Evo starts on its board and can be played on the screen`() { val src = java.io.File("src/main/java/io/github/excusemi/dungeonchess/EvoBoard.kt").readText()
        assertTrue("fun touch(context: Context) = context.getSharedPreferences(\"settings\", Context.MODE_PRIVATE).getBoolean(\"touch\", false)" in src) }
}
