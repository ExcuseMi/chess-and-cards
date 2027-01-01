package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** How often the Shield speaks, before (a word for every mistake, upgraded also small ones) and now (only a danger it can show). Lines "fen|uci|level" in, a line per move out. */
object ShieldRate { @JvmStatic fun main(a: Array<String>) {
    val rules = Rules.parse(File("src/main/assets/rules.json").readText()); val all = File(a[0]).readLines(); val next = AtomicInteger(); val out = File(a[1]); out.writeText("")
    fun open(): Stockfish { val x = ProcessBuilder(a[2]).redirectErrorStream(true).start(); return Stockfish("sf11", x.outputStream.bufferedWriter(), x.inputStream.bufferedReader(), mapOf("Hash" to "16", "Threads" to "1"), x::destroy) }
    (1..a[3].toInt()).map { thread { while (true) { val l = all.getOrNull(next.getAndIncrement()) ?: break; val (f, u, e) = l.split('|')
        val p = ChessPosition.fromFen(f); val m = p.move(u) ?: continue; val w = Judge.compare(p, m, rules.shieldNodes, ::open)!!; val mate = Tactics.blunderLoss(p, m, 1) >= 100
        val g = if (mate) 3 else shieldGrade(rules, p, m, w.top, w.mine); val now = ShieldWord.of(rules, p, m, w)
        synchronized(out) { out.appendText("$e|$g|${now?.msg?.args?.firstOrNull()?.let { (it as? Msg)?.key } ?: now?.msg?.key ?: "-"}|$f|$u|${now?.msg?.args}|${w.answer.take(5).joinToString(" ") { it.uci }}|${"%.2f".format(java.util.Locale.ROOT, w.top - w.mine)}\n") } } } }.forEach { it.join() }
} }
