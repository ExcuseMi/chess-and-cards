package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

class PuzzlesTest {
    private val books = (4..25).associateWith { b -> File("src/main/assets/puzzles/%02d.txt".format(b)).readLines().map { Puzzle.parse(it)!! } }
    private val book = { b: Int -> books[b].orEmpty() }

    @Test fun enoughOfEveryKind() {
        assertEquals(55000, books.values.sumOf { it.size }); assertEquals("no doubles", 55000, books.values.flatten().map { it.id }.toSet().size)
        for ((b, l) in books) { assertTrue(l.all { it.moves.size % 2 == 0 && PuzzleState.band(it.level) == b }); if (b in 9..20) for (k in Kind.entries) assertTrue("$b $k", l.count { k.letter in it.kinds } >= 130) }
        assertEquals(Kind.entries.size, Kind.entries.map { it.letter }.toSet().size); assertEquals(Kind.entries.toSet(), (Kind.PAGE + Kind.MORE).toSet())
    }

    /** Every fifth puzzle, played by the rules of the app; the whole set was checked when it was made (tools/puzzles.py). */
    @Test fun theRulesOfTheAppPlayThem() {
        for (p in books.values.flatten().filterIndexed { i, _ -> i % 5 == 0 }) {
            val r = PuzzleRun(p); var n = 0; var last = r.now
            while (true) { val m = r.best ?: break; assertTrue(p.id, r.right(m)); assertTrue(p.id, m.promotion == null || m.promotion!!.lowercaseChar() == 'q'); last = r.now.play(m); r.play(m); n++ }
            assertEquals(p.id, p.moves.size / 2, n); if (Kind.MATE.letter in p.kinds) assertTrue(p.id, last.isCheckmate)
        }
    }

    /** The one of the sketch: a fork, and its word is found. */
    @Test fun aFork() {
        val p = books.values.flatten().first { it.kinds == "f" && it.level in 1100..1300 && PuzzleRun(it).let { r -> while (true) { r.play(r.best ?: break) }; r.idea()?.name == "fork" } }; val r = PuzzleRun(p)
        assertEquals(Kind.FORK, p.kind); val wrong = r.now.legalMoves.first { it.uci != r.best!!.uci && !r.now.play(it).isCheckmate }; assertFalse(r.right(wrong)); assertNotNull(r.play(r.best!!)); assertNull(r.missed.takeIf { it })
    }

    @Test fun theLevelFollows() {
        fun end(skill: Int): Int { val s = PuzzleState(begin = 800); val rnd = Random(5); repeat(150) { val p = s.next(book, null, rnd)!!; assertEquals("near his level", s.level.toFloat(), p.level.toFloat(), 250f); s.ended(p, rnd.nextDouble() < Ratings.expected(skill, p.level)) }; return s.level }
        for (skill in listOf(700, 1200, 1800)) assertEquals(skill.toFloat(), end(skill).toFloat(), 160f)
        val s = PuzzleState(begin = 1200); repeat(10) { s.ended(s.next(book, null, Random(it))!!, it % 2 == 0) }; val p = book(12).first { it.level == s.level || it.level > 1200 }; assertTrue(s.ended(p, true) in 8..16)
    }

    @Test fun missedOnesComeBackAndSolvedOnesDoNot() {
        val s = PuzzleState(begin = 1000); val rnd = Random(3); val bad = s.next(book, null, rnd)!!; assertTrue(s.ended(bad, false) < 0); assertEquals(1, s.waiting); val seen = HashSet<String>()
        repeat(PuzzleState.LATER) { val p = s.next(book, null, rnd)!!; assertNotEquals(bad.id, p.id); assertTrue(seen.add(p.id)); s.ended(p, true) }
        val t = PuzzleState(s.json()); assertEquals(s.level, t.level); assertEquals(s.solved, t.solved); val again = t.next(book, null, rnd)!!; assertEquals(bad.id, again.id)
        assertTrue(t.back(again)); assertEquals("says nothing new", 0, t.ended(again, true)); assertEquals(0, t.waiting)
    }

    /** Who practises one kind knows what to look for: the level stays. */
    @Test fun practisingOneKind() {
        val s = PuzzleState(begin = 1000)
        for (k in Kind.entries) { val p = s.next(book, k, Random(1))!!; assertTrue(k.letter in p.kinds); val was = s.level; assertEquals(0, s.ended(p, true, k)); assertEquals(was, s.level) }
        for (l in listOf(400, 2600)) for (k in Kind.entries) assertNotNull("$l $k", PuzzleState(begin = l).next(book, k, Random(2)))
    }

    /** "?" says what to look at and then which piece; solved with it the level stays, missed it still goes down. */
    @Test fun aHintOnlyWhenAsked() {
        for (p in book(11).take(300)) { val r = PuzzleRun(p); assertFalse(r.hinted); val b = r.best!!; val one = r.hint(); assertEquals(r.now.play(b).inCheck, one == "puzzle_hint_check"); assertEquals("puzzle_hint_piece", r.hint()); if (r.play(b) != null) { assertEquals(0, r.hints); assertTrue(r.hinted) } }
        val s = PuzzleState(begin = 1000); val p = s.next(book, null, Random(1))!!; assertEquals(0, s.ended(p, true, hint = true)); assertEquals(1, s.solved); assertEquals(1000, s.level); assertTrue(s.ended(s.next(book, null, Random(2))!!, false, hint = true) < 0)
    }

    /** What the page of his puzzles shows: everything stays after saving, a kind he misses comes first, practice and hints do not count in it. */
    @Test fun theHistory() {
        val s = PuzzleState(begin = 1000); val rnd = Random(4); repeat(120) { val p = s.next(book, null, rnd)!!; s.ended(p, Kind.PIN.letter !in p.kinds, time = it.toLong()) }
        s.ended(s.next(book, Kind.PIN, rnd)!!, true, Kind.PIN, time = 500); s.ended(s.next(book, null, rnd)!!, true, hint = true, time = 501)
        assertEquals(122, s.log.size); assertEquals(1000, s.line().first()); assertEquals(s.level, s.line().last()); assertEquals(123, s.line().size); assertTrue(s.wrong > 0)
        assertEquals(Kind.PIN to 0, s.strength().first()); assertTrue(s.strength().all { it.second in 0..100 }); val t = PuzzleState(s.json()); assertEquals(s.log, t.log); assertEquals(s.strength(), t.strength()); assertEquals(listOf(s.began, s.wrong, s.level), listOf(t.began, t.wrong, t.level))
        repeat(1000) { s.ended(s.next(book, null, rnd)!!, true) }; assertEquals(PuzzleState.KEEP, s.log.size); assertTrue(s.json().length < 120_000)
    }

    /** The small pictures on the page are real positions. */
    @Test fun thePictures() { for (k in Kind.entries) { assertEquals(8, k.fen.split('/').size); io.github.excusemi.evo.chesscore.BoardFen.expand(k.fen)!!.forEachIndexed { i, c -> if (c != ' ') assertTrue("$k: all of it in sight", i % 8 in k.left until k.left + 4 && i / 8 in k.top until k.top + 4) }; for (a in k.arrows) { val b = io.github.excusemi.evo.chesscore.BoardFen.expand(k.fen)!!; assertNotEquals(k.name, ' ', b[io.github.excusemi.evo.chesscore.BoardFen.index(a.take(2))]) } } }
}
