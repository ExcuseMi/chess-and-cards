package io.github.excusemi.dungeonchess

import android.content.Context
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.Writer
import kotlin.math.exp

/** Calculates instead of guessing what people play: judges the moves of a finished game. Never an opponent (owner, 2026-12-30). */
interface Judge : Closeable {
    /** [score]: what the side to move may expect, 0 to 1; [line]: the best moves from here, never empty while there is a legal move. */
    class Look(val score: Float, val line: List<ChessMove>)
    val name: String
    fun look(p: ChessPosition, nodes: Int): Look
    /** What the side to move may expect after each of its moves. */
    fun each(p: ChessPosition, nodes: Int): Map<String, Float> = p.legalMoves.associate { it.uci to 1 - look(p.play(it), nodes / p.legalMoves.size).score }
}

/** Stockfish as a program of its own beside the app, spoken to in UCI. Not for the screen's thread, one question at a time. */
class Stockfish(override val name: String, private val out: Writer, private val input: BufferedReader, options: Map<String, String>, private val end: () -> Unit) : Judge {
    init { say("uci"); until("uciok"); for ((k, v) in options) say("setoption name $k value $v"); say("isready"); until("readyok") }
    private fun say(s: String) { out.write(s + "\n"); out.flush() }
    private var free = false
    /** The lines up to the one that begins with [word]; a program that stopped is an error. */
    private fun until(word: String): List<String> = ArrayList<String>().also { l -> while (true) { val s = input.readLine() ?: error("$name stopped: ${l.lastOrNull()}"); l += s; if (s.startsWith(word)) break } }

    override fun look(p: ChessPosition, nodes: Int): Judge.Look {
        if (p.isCheckmate) return Judge.Look(0f, emptyList()); if (p.legalMoves.isEmpty()) return Judge.Look(0.5f, emptyList())
        if (p.freestyle != free) { free = p.freestyle; say("setoption name UCI_Chess960 value $free") }
        // The time is a net under it: a slow device answers with what it has.
        say("position fen ${p.fen}"); say("go nodes $nodes movetime $LONGEST"); val l = until("bestmove")
        val info = l.lastOrNull { " pv " in it && " score " in it && "bound" !in it }
        var q = p; val line = ArrayList<ChessMove>(); for (u in info?.substringAfter(" pv ")?.trim()?.split(' ') ?: listOf(l.last().split(' ')[1])) { val m = q.move(u) ?: break; line += m; q = q.play(m) }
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
    override fun close() { runCatching { say("quit") }; end() }

    companion object {
        private const val LONGEST = 3000
        /** "score cp 35" or "score mate -3" as the chance to win of the one to move (the curve Lichess uses). */
        fun score(info: String): Float { val w = info.substringAfter(" score ").split(' '); val n = w[1].toInt()
            return if (w[0] == "mate") (if (n > 0) 1f else 0f) else (1 / (1 + exp(-0.00368208 * n))).toFloat() }

        /** The large file of the newest one, when somebody fetched it ([BigFish]). */
        private fun big(c: Context): Pair<File, File>? = BigFish.file(c).takeIf { it.exists() }?.let { net -> File(c.applicationInfo.nativeLibraryDir, "libstockfish19.so").takeIf { it.exists() && BigFish.fits() }?.let { it to net } }
        /** Which one would judge now; it goes with what was worked out, so another one looks again. */
        fun which(c: Context): String = if (big(c) != null) "stockfish 19" else "stockfish 11"

        private fun start(name: String, program: File, options: Map<String, String>): Stockfish {
            val p = ProcessBuilder(program.path).redirectErrorStream(true).start()
            return try { Stockfish(name, p.outputStream.bufferedWriter(), p.inputStream.bufferedReader(), options + ("Threads" to "${(Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)}"), p::destroy) } catch (e: Exception) { p.destroy(); throw e }
        }
        /** The small one, that is there at once: for a question during the game. */
        fun quick(c: Context): Judge? = runCatching { start("stockfish 11", File(c.applicationInfo.nativeLibraryDir, "libstockfish.so"), mapOf("Hash" to "16")) }.onFailure { android.util.Log.w("Dungeon", "stockfish 11", it) }.getOrNull()
        /** Null: it does not run here, and the game judges as before. Close it after use: it takes 20 to 170 MB. */
        fun open(c: Context): Judge? {
            big(c)?.let { (program, net) -> runCatching { return start("stockfish 19", program, mapOf("Hash" to "16", "EvalFile" to net.path)) }.onFailure { android.util.Log.w("Dungeon", "stockfish 19", it) } }
            return quick(c)
        }
    }
}
