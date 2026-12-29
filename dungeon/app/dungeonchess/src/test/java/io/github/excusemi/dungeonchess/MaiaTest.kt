package io.github.excusemi.dungeonchess

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import io.github.excusemi.evo.chesscore.ChessPosition
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.FloatBuffer

/** The Kotlin port against maia/testpositions.json (expected moves from PyTorch). */
class MaiaTest {
    private val dir = File(System.getProperty("maia.dir") ?: "../../../maia")

    /** Same as OrtMaiaNet, on the JVM build of ONNX Runtime. */
    class JvmNet(model: File, threads: Int = 0) : MaiaNet {
        val env: OrtEnvironment = OrtEnvironment.getEnvironment()
        val session = env.createSession(model.absolutePath, ai.onnxruntime.OrtSession.SessionOptions().apply { if (threads > 0) setIntraOpNumThreads(threads) })
        override fun run(tokens: FloatArray, selfElo: Float, oppoElo: Float): Pair<FloatArray, FloatArray> {
            val t = OnnxTensor.createTensor(env, FloatBuffer.wrap(tokens), longArrayOf(1, 64, 96))
            val s = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(selfElo)), longArrayOf(1))
            val o = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(oppoElo)), longArrayOf(1))
            session.run(mapOf("tokens" to t, "self_elo" to s, "oppo_elo" to o)).use { r ->
                @Suppress("UNCHECKED_CAST") val l = (r.get("move_logits").get().value as Array<FloatArray>)[0]
                @Suppress("UNCHECKED_CAST") val v = (r.get("value_logits").get().value as Array<FloatArray>)[0]
                return l to v
            }
        }
    }

    @Test fun matchesTestPositions() = matches("maia3-5m.onnx", "testpositions.json", 1e-3)
    /** The opponents' network: compressed, so the chances differ a little from the full one (0.012 on average); another first move only where two are about as likely. */
    @Test fun theMediumOneToo() = matches("maia3-23m-int8.onnx", "testpositions-23m.json", 0.1)

    private fun matches(net: String, positions: String, margin: Double) {
        val maia = Maia(JvmNet(File(dir, net)))
        val cases = JSONArray(File(dir, positions).readText())
        var ok = 0; var off = 0.0
        val bad = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val a = maia.analyze(ChessPosition.fromFen(c.getString("fen")), c.getInt("elo"))
            val (best, p) = a.moves.first()
            val wanted = a.moves.first { it.first.uci == c.getString("expected") }.second
            if (best.uci == c.getString("expected") || margin > 0.01 && p - wanted < 0.05f) ok++ else bad += "${c.getString("name")}@${c.getInt("elo")}: ${best.uci} vs ${c.getString("expected")}"
            assertEquals(c.getDouble("prob"), wanted.toDouble(), margin); off += kotlin.math.abs(c.getDouble("prob") - wanted)
            assertEquals(1f, a.wdl.sum(), 1e-4f)
        }
        assertTrue("argmax must match all: $bad", ok == cases.length()); assertTrue("on average $off", off / cases.length() < margin / 5)
    }
}
