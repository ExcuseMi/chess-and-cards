package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import java.io.File
import kotlin.random.Random
import org.json.JSONObject

/**
 * Not a test: what a new card does to the score and to the other cards. As [FoxStats]: whole games of the card mode with the real Maia, a
 * player who does what her cards show against an opponent of the same level without cards; the same seeds and colours for every deck.
 * Arguments: today|tracker|opinion|both (+"-eager": plays the likeliest coloured move), level, first seed, last seed, file.
 * Or: eye, level, first seed, last seed, file: how badly she judges, against how badly she plays.
 */
object DeckStats {
    private val NEW = 14
    @JvmStatic fun main(args: Array<String>) {
        val me = args[1].toInt(); val now = Rules.parse(File(System.getProperty("rules.json")).readText()); val deck = args[0].substringBefore('-')
        val rules = now.copy(cardWeights = now.cardWeights + mapOf(CardType.TRACKER to (if (deck == "tracker" || deck == "both") NEW else 0), CardType.SECOND_OPINION to (if (deck == "opinion" || deck == "both") NEW else 0)))
        val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia")), 1)); val seen = HashMap<String, Analysis>()
        val engine = object : Engine { override fun analyze(position: ChessPosition, e: Int, oppoElo: Int): Analysis { if (seen.size > 4000) seen.clear(); return seen.getOrPut("$e $oppoElo ${position.fen}") { maia.analyze(position, e, oppoElo) } } }
        val out = File(args[4]); if (deck == "eye") { eye(engine, me, args[2].toInt()..args[3].toInt(), out); return }
        for (seed in args[2].toInt()..args[3].toInt()) {
            val c = if (seed % 2 == 0) PieceColor.WHITE else PieceColor.BLACK
            val s = Sim(NewGame(level = me, side = if (c == PieceColor.WHITE) Side.WHITE else Side.BLACK, help = HelpChoice.ALLIES, clock = false).build(rules, Random(seed)), engine, seed, rules, latency = 200, playElo = me)
                .apply { follows = true; eager = args[0].endsWith("-eager"); System.getProperty("eye")?.let { eye = it.toFloat() } }
            s.run(240)
            val win = s.events.lastOrNull { it.e.id == Ev.GAME_END }?.e?.side; val mine = s.events.filter { it.e.side == c }
            fun count(l: List<Sim.Seen>) = JSONObject(l.groupingBy { "${it.e.data["card"]}" }.eachCount() as Map<*, *>)
            out.appendText(JSONObject().put("deck", args[0]).put("seed", seed).put("plies", s.dg.game.moves.size).put("ended", s.dg.ended != null).put("score", if (win == null) 0.5 else if (win == c) 1.0 else 0.0)
                .put("cards", count(mine.filter { it.e.id == Ev.CARD_PLAY })).put("came", count(mine.filter { it.e.id == Ev.DEAL || it.e.id == Ev.CARD_DRAW || it.e.id == Ev.CARD_DRAW_RARE || it.e.id == Ev.CARD_DRAW_EPIC })).put("back", s.count("ball_back", c))
                .put("tracks", s.trackTurns).put("changed", s.trackChanged).put("weighed", org.json.JSONArray(mine.filter { it.e.id == "weighed" }.map { "${it.ply} ${it.e.data["verdict"]}" })).toString() + "\n")
        }
    }

    /** Loss in expected score at 1900 of the move she plays, and of the one she picks out of five when her eye is off by so much. */
    private fun eye(engine: Engine, me: Int, seeds: IntRange, out: File) {
        val eyes = listOf(0f, .05f, .1f, .15f, .2f, .3f, .4f); val sum = DoubleArray(eyes.size + 1); var n = 0
        for (seed in seeds) { val rnd = java.util.Random(seed.toLong()); val r = Random(seed); var p = ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"); var ply = 0
            while (p.legalMoves.isNotEmpty() && ply++ < 120) {
                val a = engine.analyze(p, me); val own = a.sample(r)!!
                if (ply > 6 && ply % 5 == 0 && p.legalMoves.size > 4) {
                    fun v(m: ChessMove, e: Int) = p.play(m).let { if (it.isCheckmate) 1f else 1 - engine.analyze(it, e).expected }
                    val five = (listOf(own) + a.moves.map { it.first }.take(5)).distinctBy { it.uci }.take(5); val strong = five.associateWith { v(it, 1900) }; val hers = five.associateWith { v(it, me) }; val top = strong.values.max()
                    n++; sum[0] += (top - strong.getValue(own)).toDouble()
                    eyes.forEachIndexed { i, e -> sum[i + 1] += (0 until 8).sumOf { (top - strong.getValue(five.maxByOrNull { hers.getValue(it) + e * rnd.nextGaussian() }!!)).toDouble() } / 8 }
                }
                p = p.play(own)
            } }
        out.appendText("$n positions, plays ${"%.4f".format(sum[0] / n)}; picks " + eyes.mapIndexed { i, e -> "$e: ${"%.4f".format(sum[i + 1] / n)}" }.joinToString(", ") + "\n")
    }
}
