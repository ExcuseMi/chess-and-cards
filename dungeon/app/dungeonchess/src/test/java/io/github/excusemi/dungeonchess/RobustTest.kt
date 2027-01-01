package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/** One large judge at a time, a program that hangs, and what may go in the log or come from outside (review of 0.15.20). */
class RobustTest {
    private val p = ChessPosition.START; private val main = "src/main/java/io/github/excusemi/dungeonchess"
    private fun src(f: String) = File("$main/$f").readText()
    private class Slow(val at: AtomicInteger, val ms: Long = 20, val asked: MutableList<String>? = null) : Judge {
        var shut = 0; override val name = "slow"
        override fun look(p: ChessPosition, nodes: Int): Judge.Look { assertEquals("one question at a time", 1, at.incrementAndGet()); asked?.let { synchronized(it) { it += "$nodes" } }; Thread.sleep(ms); at.decrementAndGet(); if (nodes < 0) error("hangs")
            return Judge.Look(.5f, p.legalMoves.take(1)) }
        override fun close() { shut++ }
    }

    @Test fun everybodySharesOneJudge() {
        val at = AtomicInteger(); val made = ArrayList<Slow>(); val one = OneJudge({ Slow(at).also { made += it } })
        val a = one.open()!!; val b = one.open()!!; assertEquals(1, made.size)
        val l = listOf(a, b).map { j -> thread { repeat(5) { j.look(p, 1) } } }; l.forEach { it.join() }
        a.close(); a.close(); assertEquals("b still has it", 0, made[0].shut); b.look(p, 1); b.close(); assertEquals(1, made[0].shut)
        // One that failed is not asked again, a new one is made.
        val c = one.open()!!; val d = one.open()!!; assertTrue(runCatching { c.look(p, -1) }.isFailure); assertTrue(runCatching { d.look(p, 1) }.isFailure); val e = one.open()!!; e.look(p, 1); assertEquals(3, made.size)
        c.close(); d.close(); e.look(p, 1); e.close(); assertEquals(listOf(1, 1, 1), made.map { it.shut })
    }

    @Test fun theGameThatIsPlayedGoesFirst() {
        val asked = ArrayList<String>(); val one = OneJudge({ Slow(AtomicInteger(), 30, asked) }); val j = one.open()!!; val started = java.util.concurrent.CountDownLatch(1)
        val t = thread { started.await(); j.look(p, 7) }
        one.first { started.countDown(); Thread.sleep(200); synchronized(asked) { assertTrue("$asked", asked.isEmpty()) } }
        t.join(); assertEquals(listOf("7"), asked)
    }

    /** It answers nothing any more: its program is ended, and the one who asked gets his thread back. */
    @Test fun aProgramThatHangsIsStopped() {
        val out = java.io.PipedWriter(); val input = java.io.BufferedReader(java.io.PipedReader(out, 1000)); out.write("uciok\nreadyok\n"); out.flush()
        val s = Stockfish("s", java.io.StringWriter(), input, emptyMap()) { out.close() }; s.limit = 200
        val t = System.nanoTime(); assertTrue(runCatching { s.look(p, 1) }.isFailure); assertTrue((System.nanoTime() - t) / 1_000_000 in 150..3000)
    }

    /** The end screen and Look back have the same game in hand: what one works out the other has. */
    @Test fun aGameIsNotJudgedTwice() {
        val d = java.nio.file.Files.createTempDirectory("one").toFile().apply { deleteOnExit() }
        Sim(NewGame().with(Mode.ALLIES).build(Rules()), FallbackEngine(Random(3)), 3, latency = 100).also { s -> s.tape = Tape.open(d, "g", s.setup, s.dg, { it.run() }, { s.time }, 1L)!!; s.run(20); if (s.dg.ended == null) { s.dg.resign(io.github.excusemi.evo.chesscore.PieceColor.WHITE); s.step(1000) } }
        val a = Replay.same(d, "g", Replay.open(d, "g")!!); val b = Replay.same(d, "g", Replay.open(d, "g")!!); assertSame(a, b)
        val other = java.nio.file.Files.createTempDirectory("two").toFile(); assertNotSame(a, Replay.same(other, "g", Replay.open(d, "g")!!))
        val asked = ArrayList<String>(); val j = Slow(AtomicInteger(), 2, asked); val l = listOf(a, b).map { r -> thread { r.work(FallbackEngine(Random(1)), Rules(), judge = j) } }; l.forEach { it.join() }
        assertTrue(a.done); assertEquals("every position once", a.positions.count { it.legalMoves.isNotEmpty() }, asked.count { it == "20000" })
        // Whoever waits can be stopped.
        assertTrue("Replay.same(dir, id, it)" in src("ReplayActivity.kt"))
    }

    @Test fun onlyTheEvoPlaysOnInTheDark() { assertTrue(AidlBoard.playsOn(screenOn = false, evo = true)); assertFalse(AidlBoard.playsOn(true, true)); assertFalse(AidlBoard.playsOn(false, false)) }

    @Test fun noNamesInTheLog() {
        assertEquals("05ac:0220", StartLog.device(false, "Anna's headphones", 0x5ac, 0x220)); assertEquals("Chessnut 2d80:8000", StartLog.device(true, "Chessnut", 0x2d80, 0x8000))
        assertEquals("2", Hidden.told(false, "com.a/.B, com.c/.D")); assertEquals("com.a/.B", Hidden.told(true, "com.a/.B")); assertEquals("none", Hidden.told(false, "none"))
    }

    @Test fun theLogSaysHowLongTheThinkingTook() {
        for (ms in listOf(400L, 300L, 1900L)) Took.add("opponent", ms); Took.add("shield", 700); assertEquals("opponent: 3 times, usually 400 ms, at most 1900 ms; shield: 1 times, usually 700 ms, at most 700 ms", Took.line())
    }

    /** The start page can be opened by every app: none of them chooses a game, its cards or its dice. */
    @Test fun testExtrasOnlyInADebugBuild() {
        val s = src("SetupActivity.kt")
        assertTrue("if (BuildConfig.DEBUG) intent.getStringExtra(\"setup64\")" in s); assertTrue("intent.takeIf { BuildConfig.DEBUG && savedInstanceState == null }?.getStringExtra(EXTRA_SETUP)" in s)
        val own = s.substringAfter("        if (BuildConfig.DEBUG) {\n").substringBefore("\n        }"); for (k in listOf("demo_hand", "demo_rolls", "resume_fen", "demo_sleep", "demo_bot_card")) assertTrue(k, "\"$k\"" in own)
        assertEquals("nowhere else", 1, Regex("\"demo_hand\"").findAll(s).count())
    }

    @Test fun aCheckWithoutAnswerDoesNotCount() {
        val s = src("Updater.kt"); assertEquals(1, Regex("putLong\\(\"checked\"").findAll(s).count()); assertTrue(s.lines().single { "putLong(\"checked\"" in it }.contains("if (info != null)"))
    }
}
