// Maia3 (5M and 23M) port per maia/SPEC.md: board encoding, legal-move mask and move decoding.
package io.github.excusemi.dungeonchess

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.random.Random

/** Moves with probabilities (highest first) and [Loss, Draw, Win] for the side to move. */
class Analysis(val moves: List<Pair<ChessMove, Float>>, val wdl: FloatArray) {
    val best: ChessMove? get() = moves.firstOrNull()?.first
    /** Expected score for the side to move, 0..1. */
    val expected: Float get() = wdl[2] + wdl[1] / 2

    fun sample(rnd: Random, temperature: Float = 1f): ChessMove? {
        if (moves.isEmpty()) return null
        if (temperature <= 0f) return best
        val w = moves.map { Math.pow(it.second.toDouble(), 1.0 / temperature) }
        var r = rnd.nextDouble() * w.sum()
        for (i in moves.indices) { r -= w[i]; if (r <= 0) return moves[i].first }
        return moves.last().first
    }
}

interface Engine {
    fun analyze(position: ChessPosition, elo: Int, oppoElo: Int = elo): Analysis
    /** What the opponent goes by for its own moves: the medium network. Cards, hints and the review stay with the small one, which they were tuned on: the medium one's scores before and after a move cannot be compared (LEVELS.md). */
    fun opponent(position: ChessPosition, elo: Int): Analysis = analyze(position, elo, elo)
}

/** The raw network: tokens [64*96], Elos in; logits [4352] and value logits [3] out. */
interface MaiaNet {
    fun run(tokens: FloatArray, selfElo: Float, oppoElo: Float): Pair<FloatArray, FloatArray>
}

object MaiaCodec {
    const val POLICY = 4352

    /** Our square index (a8 = 0) to Maia's (a1 = 0), in the side-to-move frame. */
    fun maiaSquare(index: Int, black: Boolean): Int {
        val sq = (7 - index / 8) * 8 + index % 8
        return if (black) sq xor 56 else sq
    }

    fun square(name: String) = (8 - (name[1] - '0')) * 8 + (name[0] - 'a')

    fun encode(position: ChessPosition): FloatArray {
        val black = position.sideToMove == PieceColor.BLACK
        val out = FloatArray(64 * 96)
        val b = position.board
        for (i in 0 until 64) {
            val p = b[i]
            if (p == ' ') continue
            val own = p.isUpperCase() != black
            val c = "pnbrqk".indexOf(p.lowercaseChar()) + if (own) 0 else 6
            val sq = maiaSquare(i, black)
            for (h in 0 until 8) out[sq * 96 + 12 * h + c] = 1f
        }
        return out
    }

    fun moveIndex(move: ChessMove, black: Boolean): Int {
        val from = maiaSquare(square(move.from), black)
        val to = maiaSquare(square(move.to), black)
        val promo = move.promotion
        if (promo == null) return from * 64 + to
        val piece = "qrbn".indexOf(promo.lowercaseChar())
        return 4096 + (from % 8) * 32 + (to % 8) * 4 + piece
    }

    fun decode(position: ChessPosition, logits: FloatArray, value: FloatArray): Analysis {
        val black = position.sideToMove == PieceColor.BLACK
        val legal = position.legalMoves
        val l = legal.map { if (it.rook == null) logits[moveIndex(it, black)] else Float.NaN }.toMutableList()
        // Freestyle: the network does not know this castling. It counts as much as the third best move: rarely when one move stands out, often enough in a quiet position.
        if (l.any(Float::isNaN)) { val third = l.filterNot(Float::isNaN).sortedDescending().let { it.getOrNull(2) ?: it.lastOrNull() ?: 0f }; for (i in l.indices) if (l[i].isNaN()) l[i] = third }
        val max = l.maxOrNull() ?: 0f
        val e = l.map { exp((it - max).toDouble()) }
        val sum = e.sum()
        val moves = legal.indices.map { legal[it] to (e[it] / sum).toFloat() }.sortedByDescending { it.second }
        val vm = value.max()
        val ve = value.map { exp((it - vm).toDouble()) }
        val vs = ve.sum()
        return Analysis(moves, FloatArray(3) { (ve[it] / vs).toFloat() })
    }
}

class Maia(private val net: MaiaNet) : Engine {
    override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
        if (position.legalMoves.isEmpty()) return Analysis(emptyList(), floatArrayOf(if (position.inCheck) 1f else 0f, if (position.inCheck) 0f else 1f, 0f))
        val (logits, value) = net.run(MaiaCodec.encode(position), elo.toFloat(), oppoElo.toFloat())
        return MaiaCodec.decode(position, logits, value)
    }
}

/** ONNX Runtime session over the model bytes. One call at a time. */
class OrtMaiaNet(model: ByteArray) : MaiaNet, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) })

    @Synchronized
    override fun run(tokens: FloatArray, selfElo: Float, oppoElo: Float): Pair<FloatArray, FloatArray> {
        val t = OnnxTensor.createTensor(env, FloatBuffer.wrap(tokens), longArrayOf(1, 64, 96))
        val s = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(selfElo)), longArrayOf(1))
        val o = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(oppoElo)), longArrayOf(1))
        try {
            session.run(mapOf("tokens" to t, "self_elo" to s, "oppo_elo" to o)).use { r ->
                @Suppress("UNCHECKED_CAST")
                val logits = (r.get("move_logits").get().value as Array<FloatArray>)[0]
                @Suppress("UNCHECKED_CAST")
                val value = (r.get("value_logits").get().value as Array<FloatArray>)[0]
                return logits to value
            }
        } finally { t.close(); s.close(); o.close() }
    }

    override fun close() { session.close() }
}

/** Used when the model does not load: captures first, else any move. */
class FallbackEngine(private val rnd: Random = Random.Default) : Engine {
    override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
        val legal = position.legalMoves.shuffled(rnd).sortedByDescending { m -> m.captured?.let { "pnbrqk".indexOf(it.lowercaseChar()) + 1 } ?: 0 }
        val p = if (legal.isEmpty()) 0f else 1f / legal.size
        return Analysis(legal.map { it to p }, floatArrayOf(0.3f, 0.4f, 0.3f))
    }
}

object Score {
    /** Expected score to pawns (logistic, 400 Elo per factor 10 ~ centipawns). */
    fun pawns(expected: Float): Double {
        val p = expected.toDouble().coerceIn(0.001, 0.999)
        return -4.0 * log10(1 / p - 1)
    }
    @Suppress("unused") fun logit(p: Double) = ln(p / (1 - p))
}
