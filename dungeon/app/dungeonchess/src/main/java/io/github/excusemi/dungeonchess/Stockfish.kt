package io.github.excusemi.dungeonchess

import android.content.Context
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.Writer
import kotlin.concurrent.withLock
import kotlin.math.exp

/** Calculates instead of guessing what people play: judges the moves of a finished game. Never an opponent (owner, 2026-12-30). */
interface Judge : Closeable {
    /** [score]: what the side to move may expect, 0 to 1; [line]: the best moves from here, never empty while there is a legal move. */
    class Look(val score: Float, val line: List<ChessMove>)
    val name: String
    fun look(p: ChessPosition, nodes: Int): Look
    /** What the side to move may expect after each of its moves. */
    fun each(p: ChessPosition, nodes: Int): Map<String, Float> = p.legalMoves.associate { it.uci to 1 - look(p.play(it), nodes / p.legalMoves.size).score }
    /** What the side to move may expect after [m], and how the game goes on from there. */
    fun after(p: ChessPosition, m: ChessMove, nodes: Int): Look = look(p.play(m), nodes).let { Look(1 - it.score, it.line) }

    /** What the best move and the played one are worth, and the best [answer] to the played one; empty when it was the best. */
    data class Weighed(val top: Float, val mine: Float, val answer: List<ChessMove> = emptyList())

    companion object {
        private const val WORSE = 0.05f; private const val FAR = 8
        /** [line] is sometimes only a move or two, too short to see what goes: then it is thought on from its end. */
        fun further(j: Judge, from: ChessPosition, line: List<ChessMove>, nodes: Int): List<ChessMove> {
            val l = ArrayList(line); var q = line.fold(from) { p, x -> p.play(x) }
            for (i in 1..4) { if (l.size >= FAR || q.legalMoves.isEmpty()) break; for (x in j.look(q, nodes).line) { l += x; q = q.play(x) } }
            return l
        }
        /**
         * What the best move and [m] are worth, each with half of the [nodes]: all moves in one search are looked at too shallowly to say how bad one is
         * (UPGRADES.md, "Shield"). Two judges at once, each new from [open]: the same question gets the same answer.
         */
        fun compare(p: ChessPosition, m: ChessMove, nodes: Int, open: () -> Judge?): Weighed? {
            val mine = java.util.concurrent.FutureTask { open()?.use { it.after(p, m, nodes / 2) } }; Thread(mine, "judge").start()
            val top = open()?.use { it.look(p, nodes / 2) } ?: return null
            if (top.line.first().uci == m.uci) return Weighed(top.score, top.score)
            return mine.get()?.let { Weighed(maxOf(top.score, it.score), it.score, if (top.score - it.score < WORSE && Shades.pawns(top.score) - Shades.pawns(it.score) < 2f) it.line else runCatching { open()?.use { j -> further(j, p.play(m), it.line, nodes / 8) } }.getOrNull() ?: it.line) }
        }
    }
}

/**
 * One judge for everybody who asks for one: after a game there were three at once, each with 20 to 170 MB and its own threads. One question at a time, in the order they
 * came, so a question of Look back waits for one position at most. [rest]: the opponent thinks; that and [first] go before.
 */
class OneJudge(private val start: () -> Judge?, private val rest: () -> Boolean = { false }) {
    private class Running(val judge: Judge) { var users = 0; var broken = false }
    private val turn = java.util.concurrent.locks.ReentrantLock(true); private val playing = java.util.concurrent.atomic.AtomicInteger()
    private var now: Running? = null
    val busy get() = turn.isLocked

    fun open(): Judge? = turn.withLock { val r = now ?: start()?.let(::Running)?.also { now = it }; r?.let { it.users++; Seat(it) } }
    fun <T> first(what: () -> T): T { playing.incrementAndGet(); try { return what() } finally { playing.decrementAndGet() } }

    private inner class Seat(private val on: Running) : Judge {
        private var closed = false
        override val name get() = on.judge.name
        private fun <T> ask(what: (Judge) -> T): T {
            while (playing.get() > 0 || rest()) Thread.sleep(50)
            return turn.withLock { check(!on.broken && !closed) { "$name is gone" }
                // After an error nobody knows what it answers next: whoever opens it again gets a new one.
                try { what(on.judge) } catch (e: Exception) { on.broken = true; end(); throw e } }
        }
        private fun end() { on.judge.close(); if (now === on) now = null }
        override fun look(p: ChessPosition, nodes: Int) = ask { it.look(p, nodes) }
        override fun each(p: ChessPosition, nodes: Int) = ask { it.each(p, nodes) }
        override fun after(p: ChessPosition, m: ChessMove, nodes: Int) = ask { it.after(p, m, nodes) }
        override fun close() = turn.withLock { if (!closed) { closed = true; if (--on.users == 0 && !on.broken) end() } }
    }
}

/** Stockfish as a program of its own beside the app, spoken to in UCI. Not for the screen's thread, one question at a time. */
class Stockfish(override val name: String, private val out: Writer, private val input: BufferedReader, options: Map<String, String>, private val end: () -> Unit) : Judge {
    /** So long an answer may take, in ms: then the program is stopped. */
    internal var limit = LIMIT
    init { say("uci"); until("uciok", START); for ((k, v) in options) say("setoption name $k value $v"); say("isready"); until("readyok", START) }
    private fun say(s: String) { out.write(s + "\n"); out.flush() }
    private var free = false
    /** The lines up to the one that begins with [word]; a program that stopped is an error. */
    private fun until(word: String, most: Long = limit): List<String> = ArrayList<String>().also { l ->
        // One that hangs would hold the thread that asks for the rest of the game: without its program the reading ends.
        val t = clock.schedule(end, most, java.util.concurrent.TimeUnit.MILLISECONDS)
        try { while (true) { val s = input.readLine() ?: error("$name stopped: ${l.lastOrNull()}"); l += s; if (s.startsWith(word)) break } } finally { t.cancel(false) } }

    override fun look(p: ChessPosition, nodes: Int): Judge.Look {
        if (p.isCheckmate) return Judge.Look(0f, emptyList()); if (p.legalMoves.isEmpty()) return Judge.Look(0.5f, emptyList())
        if (p.freestyle != free) { free = p.freestyle; say("setoption name UCI_Chess960 value $free") }
        // The time is a net under it: a slow device answers with what it has.
        say("position fen ${p.fen}"); say("go nodes $nodes movetime $LONGEST"); val l = until("bestmove")
        val info = l.lastOrNull { " pv " in it && " score " in it && "bound" !in it }
        val line = line(p, info?.substringAfter(" pv ")?.trim()?.split(' ') ?: listOf(l.last().split(' ')[1]))
        check(line.isNotEmpty()) { "$name: ${l.last()}" }
        return Judge.Look(info?.let(::score) ?: 0.5f, line)
    }
    /** All moves in one search, so they are compared at the same depth. */
    override fun each(p: ChessPosition, nodes: Int): Map<String, Float> {
        val n = p.legalMoves.size; if (n == 0) return emptyMap()
        if (p.freestyle != free) { free = p.freestyle; say("setoption name UCI_Chess960 value $free") }
        val l = try { say("setoption name MultiPV value $n"); say("position fen ${p.fen}"); say("go nodes $nodes movetime $LONGEST"); until("bestmove") } finally { say("setoption name MultiPV value 1") }
        val out = HashMap<String, Float>(); var depth = -1; val round = HashMap<String, Float>()
        // Only whole rounds: one that was cut off has some moves deeper than others.
        for (s in l) { if (" multipv " !in s || " pv " !in s || "bound" in s) continue
            val d = s.substringAfter(" depth ").substringBefore(' ').toInt(); if (d != depth) { round.clear(); depth = d }
            p.move(s.substringAfter(" pv ").trim().substringBefore(' '))?.let { round[it.uci] = score(s) }; if (round.size == n) out.putAll(round) }
        check(out.size == n) { "$name: ${out.size} of $n moves" }; return out
    }
    private fun line(p: ChessPosition, ucis: List<String>): List<ChessMove> { var q = p; val line = ArrayList<ChessMove>(); for (u in ucis) { val m = q.move(u) ?: break; line += m; q = q.play(m) }; return line }
    override fun after(p: ChessPosition, m: ChessMove, nodes: Int): Judge.Look {
        if (p.freestyle != free) { free = p.freestyle; say("setoption name UCI_Chess960 value $free") }
        say("position fen ${p.fen}"); say("go nodes $nodes movetime $LONGEST searchmoves ${m.uci}")
        val info = until("bestmove").last { " pv " in it && " score " in it && "bound" !in it }
        return Judge.Look(score(info), line(p, info.substringAfter(" pv ").trim().split(' ')).drop(1))
    }
    override fun close() { runCatching { say("quit") }; end() }

    companion object {
        private const val LONGEST = 3000
        private const val LIMIT = 6_000L; /** The large file has to be read first. */ private const val START = 20_000L
        private val clock = java.util.concurrent.ScheduledThreadPoolExecutor(1) { Thread(it, "judge clock").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
        /** The one large judge of the app: the game that is over, Look back and its questions share it. */
        private var one: OneJudge? = null
        /** "score cp 35" or "score mate -3" as the chance to win of the one to move (the curve Lichess uses). */
        fun score(info: String): Float { val w = info.substringAfter(" score ").split(' '); val n = w[1].toInt()
            return if (w[0] == "mate") (if (n > 0) 1f else 0f) else (1 / (1 + exp(-0.00368208 * n))).toFloat() }

        /** The large file of the newest one, when somebody fetched it ([BigFish]). */
        private fun big(c: Context): Pair<File, File>? = BigFish.file(c).takeIf { it.exists() }?.let { net -> File(c.applicationInfo.nativeLibraryDir, "libstockfish19.so").takeIf { it.exists() && BigFish.fits() }?.let { it to net } }
        /** Which one would judge now; it goes with what was worked out, so another one looks again. */
        fun which(c: Context): String = if (big(c) != null) "stockfish 19" else "stockfish 11"

        private fun start(name: String, program: File, options: Map<String, String>, threads: Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)): Stockfish {
            val p = ProcessBuilder(program.path).redirectErrorStream(true).start()
            return try { Stockfish(name, p.outputStream.bufferedWriter(), p.inputStream.bufferedReader(), options + ("Threads" to "$threads")) { p.destroyForcibly() } } catch (e: Exception) { p.destroy(); throw e }
        }
        /** The small one, that is there at once: for a question during the game. */
        fun quick(c: Context): Judge? = runCatching { start("stockfish 11", File(c.applicationInfo.nativeLibraryDir, "libstockfish.so"), mapOf("Hash" to "16")) }.onFailure { android.util.Log.w("Dungeon", "stockfish 11", it) }.getOrNull()
        /** The same with one thread: more of them answer the same question differently each time. */
        fun steady(c: Context): Judge? = runCatching { start("stockfish 11", File(c.applicationInfo.nativeLibraryDir, "libstockfish.so"), mapOf("Hash" to "16"), 1) }.onFailure { android.util.Log.w("Dungeon", "stockfish 11", it) }.getOrNull()
        /** Null: it does not run here, and the game judges as before. Close it after use: it takes 20 to 170 MB, and the last one who closes it ends it. */
        fun open(c: Context): Judge? { val app = c.applicationContext; return synchronized(this) { one ?: OneJudge({ large(app) }) { LevelFinder.busy }.also { one = it } }.open() }
        /** A question of the game that is played now: everything else waits with its next one. */
        fun <T> first(what: () -> T): T { synchronized(this) { one }.let { o -> if (o == null) return what(); return o.first(what) } }
        /** Something is being judged now. */
        val busy get() = one?.busy == true
        private fun large(c: Context): Judge? {
            big(c)?.let { (program, net) -> runCatching { return start("stockfish 19", program, mapOf("Hash" to "16", "EvalFile" to net.path)) }.onFailure { android.util.Log.w("Dungeon", "stockfish 19", it) } }
            return quick(c)
        }
    }
}
