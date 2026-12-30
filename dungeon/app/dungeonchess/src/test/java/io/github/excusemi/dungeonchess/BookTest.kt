package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The opening book at the board (dungeon/OPENINGS.md). */
class BookTest {
    private val w = PieceColor.WHITE; private val b = PieceColor.BLACK
    private val book = Book.parse(File("src/main/assets/book.txt").readText())
    @Before fun open() { Book.book = book; Openings.book = Openings.parse(File("src/main/assets/openings.txt").readText()); OpeningsNext.book = NEXT }
    @After fun close() { Book.book = null; Openings.book = null; OpeningsNext.book = null }

    private fun sim(two: Boolean = true, white: Boolean = true, mode: Mode = Mode.ALLIES, on: Boolean = true, seed: Int = 3) =
        Sim(NewGame(two = two).with(mode).build(Rules()).copy(clock = false).let { if (white || two) it else it.swapped() }, FallbackEngine(Random(seed)), seed, latency = 100).also { it.dg.bookOn = on; it.step(3000) }
    private fun Sim.play(uci: String) { val m = dg.game.option(uci)!!; board = without(board, m.from); step(600); board = m.placementAfter; step(9000) }
    private fun Sim.go(vararg uci: String) { for (u in uci) play(u) }
    private fun Sim.answers() = dg.pageNow()?.moves?.map { it.uci }.orEmpty()

    /** In every position of the book its move is there. */
    @Test fun everyMoveIsLegal() {
        val l = book.positions; assertTrue("${l.size}", l.size > 800)
        for ((k, u) in l) assertNotNull("$k $u", ChessPosition.fromFen("$k KQkq - 0 1").move(u))
        for (x in listOf(ChessPosition.START)) assertTrue(book.at(x, book.ids).size <= 3)
    }

    private companion object { val OPEN = Openings.parse(File("src/main/assets/openings.txt").readText()); val NEXT = OpeningsNext.parse(File("src/main/assets/openings_next.txt").readText()) }
    private fun Sim.lift(sq: String, ms: Long = 1000) { board = without(board, sq); step(ms) }
    private fun Sim.home(ms: Long = 1500) { board = dg.game.position.placement; step(ms) }
    private fun Sim.up() = dg.bookLift?.steps?.map { it.first.uci }

    /** Every move of the list of what goes on can be played, the most played one first, and it leads to a name. */
    @Test fun whatGoesOnIsLegal() {
        for (l in File("src/main/assets/openings_next.txt").readText().substringAfter("\n\n").lineSequence().filter { it.isNotEmpty() }) {
            val p = ChessPosition.fromFen(l.substringBefore('\t') + " KQkq - 0 1"); val s = NEXT.of(p); assertTrue(l, s.isNotEmpty())
            // (Taking a pawn in passing depends on the move before, which the list does not hold.)
            for (x in s) { assertTrue("$l ${x.uci}", p.move(x.uci) != null || x.uci[0] != x.uci[2] && p.board[io.github.excusemi.evo.chesscore.BoardFen.index(x.uci.take(2))] in "Pp"); assertTrue(l, x.name != null || x.then.isNotEmpty() || OPEN.of(ChessPosition.fromFen(l.substringBefore('\t') + " KQkq - 0 1")) != null); assertTrue(l, x.then.size <= 2 && x.then.none { "Variation" in it }) }
            val n = l.substringAfter('\t').split(' ').map { it.split('=')[1].toInt() }; assertEquals(l, n.sortedDescending(), n)
        }
    }

    /** Classic with its own setting on (owner, 12-30): the same openings, in the hand too, against the app and for two; and no cards by it. */
    @Test fun classicHasThemWhenAskedFor() {
        for (two in listOf(true, false)) { val x = sim(two = two, mode = Mode.CLASSIC); assertEquals(Mode.CLASSIC, x.dg.setup.mode); assertEquals(sim(two = two).answers(), x.answers()); x.lift("e2"); assertEquals(listOf("e2e4"), x.up()); x.home()
            assertTrue(x.dg.hands.values.all { it.cards.isEmpty() }) }
        val x = sim(mode = Mode.CLASSIC); x.go("e2e4", "e7e5", "g1f3"); assertTrue(x.answers().isNotEmpty()); x.dg.bookOn = false; assertEquals(emptyList<String>(), x.answers()); assertNull(x.dg.pageTurn(x.time))
    }

    /** A new player: the first guided moves come without openings; with the first card they are there, and in the second game from the start (owner, 12-29). */
    @Test fun aNewPlayerGetsOpenings() {
        val x = sim(); val all = x.answers(); assertTrue(all.size > 1); val f = DungeonGame.FirstRun(w, false)
        x.dg.firstRun = f; assertEquals(emptyList<String>(), x.answers()); x.lift("e2"); assertNull(x.up()); x.home()
        f.cards = true; assertEquals(all, x.answers()); x.lift("e2"); assertEquals(listOf("e2e4"), x.up()); x.home()
        x.dg.firstRun = DungeonGame.FirstRun(w, true); assertEquals(all, x.answers())
    }

    /** A piece in the hand: only what goes on with it; back home the whole list, and no light or judgement more than before. */
    @Test fun aLiftedPieceShowsItsOpenings() {
        val x = sim(); val all = x.answers()
        x.lift("e2"); assertEquals(listOf("e2e4"), x.up()); assertEquals(listOf("French Defence", "Sicilian Defence"), x.dg.bookLift!!.steps[0].second.then)
        x.home(); assertNull(x.up()); assertEquals(all, x.answers())
        x.lift("g1"); assertEquals(listOf("g1f3"), x.up()); val lit = x.dg.frame(x.time).lit.size
        x.dg.bookOn = false; x.step(400); assertNull(x.up()); x.dg.bookOn = true; x.home(); assertTrue(lit <= 4)
        // Rarely played, but it has a name: every pawn and both knights begin an opening.
        x.lift("f2"); assertEquals(setOf("f2f3", "f2f4"), x.up()!!.toSet()); assertTrue(x.dg.bookLift!!.steps.any { it.second.name == "Bird Opening" }); x.home()
        for (q in ('a'..'h').map { "${it}2" } + listOf("b1", "g1")) { x.lift(q); assertNotNull(q, x.up()); assertTrue(q, x.dg.bookLift!!.steps.all { (m, s) -> m.from == q && (s.name != null || s.then.isNotEmpty()) }); x.home() }
        // No opening begins with it: everything stays as it was.
        x.lift("e1"); assertNull(x.up()); x.home(); assertEquals(all, x.answers())
        x.play("e2e4"); assertNull(x.up()); x.lift("c7"); assertTrue(x.up().toString(), x.up()!!.toSet() == setOf("c7c5", "c7c6")); x.home()
        x.go("e7e5", "g1f3"); x.lift("b8"); assertTrue("b8c6" in x.up()!!); x.home(); x.go("b8c6"); x.lift("f1"); assertTrue(x.up().toString(), x.up()!!.containsAll(listOf("f1c4", "f1b5")) && x.up()!!.size <= 4)
    }

    /** Put straight, a capture from either side and a castle: what is shown changes at most once, and is gone with the move. */
    @Test fun liftingDoesNotFlicker() {
        val x = sim(); val seen = ArrayList<List<String>?>(); fun look(ms: Long) { var t = 0L; while (t < ms) { x.step(100); t += 100; val u = x.up(); if (seen.isEmpty() || seen.last() != u) seen += u } }
        x.board = x.without(x.board, "e2"); look(200); x.board = x.dg.game.position.placement; look(1500); assertEquals(listOf<List<String>?>(null), seen)
        x.go("e2e4", "d7d5"); seen.clear(); val m = x.dg.game.option("e4d5")!!
        x.board = x.without(x.board, "e4"); look(1000); x.board = x.without(x.board, "d5"); look(800); x.board = m.placementAfter; look(3000)
        assertEquals("own piece first", 2, seen.filterNotNull().size + 1); assertNull(seen.last()); assertTrue(seen.size <= 3)
        val y = sim(); y.go("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5"); val c = y.dg.game.option("e1g1")!!; val s = ArrayList<List<String>?>()
        fun see(ms: Long) { var t = 0L; while (t < ms) { y.step(100); t += 100; val u = y.up(); if (s.isEmpty() || s.last() != u) s += u } }
        y.board = y.without(y.board, "e1"); see(1000); y.board = y.without(y.board, "h1"); see(600); y.board = c.placementAfter; see(3000); assertTrue("$s", s.size <= 3); assertNull(s.last())
    }

    @Test fun threeAnswersThenTheWayOn() {
        val x = sim(); assertEquals(listOf("e2e4", "d2d4"), x.answers()); x.go("e2e4")
        assertEquals(listOf("e7e5", "c7c6", "d7d5"), x.answers()); assertTrue(x.dg.pageNow()!!.question)
        x.go("e7e5"); assertEquals(listOf("g1f3", "b1c3"), x.answers()); x.go("g1f3", "b8c6")
        assertEquals(listOf("f1c4", "d2d4"), x.answers()); x.go("f1c4", "f8c5"); assertEquals(1, x.answers().size); assertFalse(x.dg.pageNow()!!.question)
    }

    /** The other one leaves the small book: the own opening goes on, with the most played move that stays in it (owner, 12-29). Lifting never shows the plain line first. */
    @Test fun theOwnOpeningGoesOn() {
        val x = sim(); x.go("e2e4", "c7c5"); assertEquals("Sicilian Defence", x.dg.openingOf(b)); x.go("f2f4")
        assertEquals(listOf("b8c6"), x.answers()); assertFalse(x.dg.pageNow()!!.question); assertEquals(0, x.tale.count { it.key == "book_over" })
        x.board = x.without(x.board, "b8"); var shown = false
        repeat(60) { x.step(20); if (x.dg.game.liftedPiece != null && !shown) { shown = x.dg.bookLift != null; assertTrue("plain line at $it", shown || x.dg.liftSoon) } }
        assertTrue(shown); x.home(); x.play("b8c6"); x.play("g1f3"); assertEquals(1, x.answers().size)
        // Turned off, nothing is shown.
        val y = sim(on = false); y.go("e2e4", "c7c5", "f2f4"); assertEquals(emptyList<String>(), y.answers())
    }

    /** The owner's game of 12-29: a position without a name of its own, where the next move is called what is being played already. */
    @Test fun theSameNameIsNotAnotherOpening() {
        val x = sim(); x.go("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "d2d3", "g8f6", "e1g1", "e8g8", "c2c3")
        assertEquals("Italian Game", x.dg.openingOf(b)); assertEquals(listOf("d7d6"), x.answers()); assertEquals(0, x.tale.count { it.key == "book_over" })
        x.go("d7d6"); assertEquals(listOf("f1e1"), x.answers())
    }

    @Test fun ownWayIsNeverAskedAgain() {
        val said = mutableListOf<Boolean>(); val x = sim(); x.dg.onBook = { said += it }
        x.go("a2a3"); assertEquals(listOf(false), said); x.go("e7e5"); assertNotEquals(true, x.dg.pageNow()?.question); x.go("e2e4", "a7a6"); assertNotEquals(true, x.dg.pageNow()?.question); assertEquals(listOf(false), said.take(1)); assertTrue(x.answers().size <= 1)
    }

    /** The early queen: the four-move mate has an answer. */
    @Test fun theFourMoveMateIsAnswered() {
        val x = sim(); x.go("e2e4", "e7e5", "f1c4"); assertEquals(listOf("b8c6"), x.answers()); x.go("b8c6", "d1f3"); assertEquals(listOf("g8f6"), x.answers())
        val y = sim(); y.go("e2e4", "e7e5", "d1h5"); assertEquals(listOf("b8c6"), y.answers()); y.go("b8c6", "f1c4"); assertEquals(listOf("g7g6"), y.answers())
    }

    /** "Show openings" with the gear in the middle of a game: off takes the plates and the lights away at once, on brings them back, also after leaving the game. */
    @Test fun turnedOffAndOnInAGame() {
        val x = sim(); x.go("e2e4", "e7e5"); fun lit(s: Sim) = s.dg.frame(s.time).lit.size
        assertEquals(2, x.answers().size); assertTrue(lit(x) > 0)
        x.dg.bookOn = false; assertEquals(emptyList<String>(), x.answers()); assertNull(x.dg.pageTurn(x.time)); assertEquals("dark at once", 0, lit(x)); x.go("g1f3"); assertEquals(0, lit(x))
        val saved = JSONObject(x.dg.saveState().toString()); val fen = x.dg.saveFen
        x.dg.bookOn = true; assertTrue(x.answers().isNotEmpty()); assertTrue(lit(x) > 0); x.go("b8c6"); assertEquals(listOf("f1c4", "d2d4"), x.answers())
        val y = Sim(x.dg.setup, FallbackEngine(Random(3)), 3, latency = 100); y.dg.bookOn = false; y.dg.game.newGame(fen); y.dg.restore(saved); y.board = fen.substringBefore(' '); y.step(6000); assertEquals(emptyList<String>(), y.answers())
        y.dg.bookOn = true; assertTrue("continued with it off", y.answers().isNotEmpty())
    }

    /** With two players White and Black choose for themselves (owner, 12-30). */
    @Test fun eachSideForItself() {
        for (on in listOf(PieceColor.WHITE, PieceColor.BLACK)) for (m in listOf(Mode.ALLIES, Mode.CLASSIC)) { val x = sim(mode = m); x.dg.bookFor = setOf(on)
            for (u in listOf("", "e2e4", "e7e5", "g1f3")) { if (u.isNotEmpty()) x.go(u); assertEquals("$m $on after $u", x.dg.sideToMove == on, x.answers().isNotEmpty()) } }
        // Turned on for the other side later: its place in the book was kept.
        val y = sim(); y.dg.bookFor = setOf(PieceColor.WHITE); y.go("e2e4", "e7e5", "g1f3"); assertEquals(emptyList<String>(), y.answers()); y.dg.bookFor = Book.SIDES[3]; assertTrue(y.answers().isNotEmpty())
        assertEquals(listOf(emptySet(), setOf(PieceColor.WHITE), setOf(PieceColor.BLACK), setOf(PieceColor.WHITE, PieceColor.BLACK)), Book.SIDES)
    }

    @Test fun aGambitIsAChoice() { val x = sim(); x.go("d2d4", "d7d5", "c2c4"); assertEquals(listOf("d5c4", "e7e6"), x.answers()); val y = sim(); y.go("e2e4", "e7e5", "f2f4"); assertEquals(listOf("e5f4", "f8c5"), y.answers()) }

    @Test fun takenBack() {
        val x = sim(); x.go("e2e4", "a7a5"); assertEquals(emptyList<String>(), x.dg.let { it.pageNow()?.moves.orEmpty().map { m -> m.uci } }.filter { it.startsWith("a") })
        val before = x.answers(); x.go("h2h3"); assertEquals(emptyList<String>(), x.answers())
        // h3 back: the board goes back, and the book is where it was.
        x.dg.takeBackButton(1); x.step(500); x.board = x.dg.game.position.placement; x.step(9000); assertEquals(w, x.dg.sideToMove); assertEquals(before, x.answers())
    }

    @Test fun aSavedGameGoesOnInTheOpening() {
        for (moves in listOf(listOf("e2e4", "e7e5", "g1f3", "b8c6"), listOf("e2e4", "c7c6", "d2d4"), listOf("a2a3", "e7e5"))) {
            val x = sim(); x.go(*moves.toTypedArray()); val was = x.answers()
            val y = Sim(x.dg.setup, FallbackEngine(Random(1)), 3, latency = 100); y.dg.game.newGame(x.dg.saveFen); y.board = x.board; y.dg.restore(JSONObject(x.dg.saveState().toString())); y.step(9000)
            assertEquals("$moves", was, y.answers())
        }
    }

    @Test fun anotherPositionHasNoBook() {
        val x = Sim(NewGame(two = true).with(Mode.ALLIES).build(Rules()).copy(clock = false), FallbackEngine(Random(1)), 3, latency = 100)
        x.dg.game.newGame("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"); x.board = x.dg.game.position.placement; x.step(9000); assertEquals(emptyList<String>(), x.answers())
    }

    @Test fun onlyWithCardsAndWhenOn() {
        assertEquals(emptyList<String>(), sim(mode = Mode.BATTLE).answers()); assertEquals("Classic: only when asked for", emptyList<String>(), sim(mode = Mode.CLASSIC, on = false).answers())
        assertEquals(emptyList<String>(), sim(on = false).answers())
        val s = NewGame(two = true).with(Mode.ALLIES).build(Rules()).copy(clock = false); val x = Sim(s.copy(black = s.black.copy(help = s.black.help.copy(cards = false))), FallbackEngine(Random(1)), 3, latency = 100); x.step(3000)
        assertEquals(2, x.answers().size); x.go("e2e4"); assertEquals(emptyList<String>(), x.answers())
    }

    /** The board shows one move at a time in white; a touched one stays. */
    @Test fun oneAtATimeInWhite() {
        val x = sim(); x.go("e2e4"); val seen = HashSet<Set<String>>()
        repeat(80) { x.step(100); val f = x.dg.frame(x.time).colors; seen += f.indices.filter { f[it] == Status.LIFTED.color }.map(io.github.excusemi.evo.chesscore.BoardFen::square).toSet() }
        val ends = seen.filter { it.isNotEmpty() }; assertTrue("$ends", ends.all { l -> listOf("e7" to "e5", "c7" to "c6", "d7" to "d5").count { (a, z) -> a in l && z in l } == 1 })
        x.dg.pickPage(1); repeat(60) { x.step(100); val f = x.dg.frame(x.time).colors; assertTrue(f[io.github.excusemi.evo.chesscore.BoardFen.index("c7")] != 0 && f[io.github.excusemi.evo.chesscore.BoardFen.index("e7")] == 0) }
    }

    /** An opponent who mostly leaves the player in the book: a reply after which it still has a move. */
    private inner class Foe(seed: Int) : Engine { private val r = Random(seed)
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis { val l = position.legalMoves.shuffled(r).sortedByDescending { m -> book.at(ChessPosition.fromFen(m.fenAfter), book.ids).isNotEmpty() }
            return Analysis(l.mapIndexed { i, m -> m to if (i == 0) 0.9f else 0.1f / l.size }, floatArrayOf(0.3f, 0.4f, 0.3f)) } }

    /** Whole games against the machine: whoever follows the book never gets a move that is not there, and it ends once. */
    @Test fun wholeOpenings() {
        var offered = 0; var over = 0
        for (seed in 1..12) { val x = Sim(NewGame(two = false).with(Mode.ALLIES).build(Rules()).copy(clock = false).let { if (seed % 2 == 0) it else it.swapped() }, Foe(seed), seed, latency = 100); x.step(3000); x.listen(); val me = if (seed % 2 == 0) w else b; val r = Random(seed)
            for (n in 1..14) { var wait = 0
                while (x.dg.ended == null && (x.dg.sideToMove != me || x.dg.expecting) && wait++ < 300) { x.step(400); x.dg.marks.firstOrNull { it.color == Colors.BOT && it.from != null }?.let { k -> x.dg.game.option(k.from + k.to) ?: x.dg.game.option(k.from + k.to + "q") }?.let { m -> x.board = x.without(x.board, m.from); x.step(600); x.board = m.placementAfter; x.step(1000) } }
                if (x.dg.ended != null) break; x.step(2500)
                val l = x.answers(); offered += l.size; for (u in l) assertNotNull(u, x.dg.game.option(u))
                x.play(l.randomOrNull(r) ?: x.dg.game.position.legalMoves.random(r).uci) }
            over += x.tale.count { it.key == "book_over" }; assertTrue(x.tale.count { it.key == "book_over" } <= 1) }
        // Twelve games with three to five moves of the book each, one or two answers at a time: 49 with these seeds.
        println("BOOK offered $offered over $over"); assertTrue("$offered", offered > 40)
    }

    // The page of the book
    private fun all(met: Set<String> = emptySet()) = BookEntry.all(Openings.book, met, { it }, { "own $it" })
    @Test fun everyOpeningCanBeFoundAndPlayed() {
        val l = all(); assertTrue("${l.size}", l.size > 3000); assertEquals(10, l.count { it.id != null }); assertTrue(l.take(10).all { it.id != null })
        for (e in BookEntry.TEN) { assertTrue(e.id, e.id in book.ids); assertTrue(e.english, e.id == "london" || Openings.book!!.lines.any { it.name == e.english }); BookEntry.position(e.moves) }
        for (e in l) BookEntry.position(e.moves)
    }
    @Test fun lookingByNameMoveAndKind() {
        val l = all(setOf("Italian Game")); assertEquals("italian", l.first().id)
        assertTrue(BookEntry.find(l, "najdorf", emptyList(), null).isNotEmpty()); assertTrue(BookEntry.find(l, "grunfeld", emptyList(), null).isNotEmpty())
        assertEquals(setOf("e2e4", "d2d4"), BookEntry.next(l, emptyList()).take(2).toSet())
        assertEquals(listOf("scotch"), BookEntry.find(l, "", listOf("e2e4", "e7e5", "g1f3", "b8c6", "d2d4"), null).mapNotNull { it.id })
        for (k in BookEntry.KINDS) assertTrue(k, BookEntry.find(l, "", emptyList(), k).size in 2..6)
    }
    @Test fun aChosenOpeningIsPlayedWithoutQuestions() {
        val x = sim(); var done = 0; x.dg.onWanted = { done++ }; x.dg.bookWant = "scotch"; x.step(400); assertEquals(listOf("e2e4"), x.answers()); x.go("e2e4"); assertEquals(1, done)
        assertEquals(3, x.answers().size); x.go("e7e5"); assertEquals(listOf("g1f3"), x.answers()); x.go("g1f3", "b8c6"); assertEquals(listOf("d2d4"), x.answers())
        // Black wants the Caro-Kann, White begins otherwise: the whole book is open.
        val y = sim(); y.dg.bookWant = "caro"; y.go("d2d4"); assertEquals(listOf("d7d5", "g8f6"), y.answers()); val z = sim(); z.dg.bookWant = "caro"; z.go("e2e4"); assertEquals(listOf("c7c6"), z.answers())
    }

    /** One of which the book has only the name and the moves: those moves, while the other side plays along. It keeps its name and is saved. */
    @Test fun aNameWithMovesIsPlayedToo() {
        val e = all().first { it.id == null && it.side == PieceColor.WHITE && it.moves.size == 5 }; val x = sim(); var done = 0; x.dg.onWanted = { done++ }; x.dg.bookWant = e.want; x.step(400)
        for ((i, m) in e.moves.withIndex()) { if (i % 2 == 0) { assertEquals(listOf(m), x.answers()); assertEquals(setOf(e.want), x.dg.pageNow()!!.answers.single().second.ids) }; x.go(m) }; assertEquals(3, done)
        assertEquals(e.name, BookEntry.nameOf(e.want, { it }, { "own" })); assertEquals("own scotch", BookEntry.nameOf("scotch", { it }, { "own $it" }))
        assertEquals(e.want, x.dg.saveState().optString("book_want"))
        val z = sim(); z.dg.bookWant = e.want; z.go(e.moves[0], e.moves[1]); val again = Sim(z.dg.setup, FallbackEngine(Random(1)), 3, latency = 100); again.dg.game.newGame(z.dg.saveFen); again.board = z.board; again.dg.restore(JSONObject(z.dg.saveState().toString())); again.step(9000); assertEquals(listOf(e.moves[2]), again.dg.pageNow()?.moves?.map { it.uci })
        val y = sim(); y.dg.bookWant = e.want; y.go(e.moves[0], "h7h6"); assertTrue(y.answers().none { it == e.moves[2] } || e.moves[1] == "h7h6")
    }

    /** The head of the book page stays below the title however far the list goes, and the list never comes behind it. */
    @Test fun theHeadStays() {
        val f = BookFold.of { it }; assertEquals(744, f.headTop(0, false)); assertEquals(0f, f.folded(0, false))
        for (typing in listOf(false, true)) for (y in 0..20_000 step 7) {
            val top = f.headTop(y, typing); assertTrue("$y", top in 150..744); val end = top + f.head(typing); assertTrue("$y: the list is cut off below the head", f.listTop(typing) > end - (f.fold(typing) - y).coerceAtLeast(0))
            // The first line of the list, as long as it is in sight.
            val line = f.listTop(typing) + f.fold(typing) - y; if (line >= f.listTop(typing)) assertEquals("$y", 12, line - end)
            if (y >= f.fold(typing)) assertEquals(150, top)
            // Another choice: the first line right under the head, which does not move.
            val z = f.begin(y, typing); assertEquals(top, f.headTop(z, typing)); assertTrue(f.listTop(typing) + f.fold(typing) - z == top + f.head(typing) + 12)
        }
        // Three openings of the ten (122 high, 8 between) under the folded head; as many above a keyboard of 700.
        assertTrue((1920 - f.listTop(false)) / 130 >= 3); assertTrue((1920 - 700 - f.listTop(true)) / 130 >= 3)
    }

    /** Every opening has a Dutch name, but for three that have none; both names find it. */
    @Test fun dutchNames() {
        val nl = JSONObject(File("../../texts/nl.json").readText()).getJSONObject("openings"); val lines = Openings.book!!.lines
        val without = lines.map { Opening(it.eco, it.name).family }.distinct().filter { !nl.has(it) }; assertEquals(setOf("Creepy Crawly Formation", "Global Opening", "Lasker Simul Special"), without.toSet())
        for (k in nl.keys()) for (w in listOf("Opening", "Attack", "Defence", "Game", "System", "Accepted", "Declined")) assertFalse("$k: ${nl.getString(k)}", w in nl.getString(k))
        val all = BookEntry.all(Openings.book, emptySet(), { nl.optString(it, it) }, { it }); fun find(w: String) = BookEntry.find(all, w, emptyList(), null).map { it.english }
        for (w in listOf("damepionspel", "queen's pawn game", "Queens pawn")) assertTrue(w, "Queen's Pawn Game" in find(w)); for (w in listOf("saragossa-opening", "saragossa opening")) assertTrue(w, "Saragossa Opening" in find(w))
    }
}
