package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import java.io.File
import org.json.JSONObject

/**
 * Not a test: what the rules of the fox do to the score. Whole games of the real [DungeonGame] in the card mode with the real Maia:
 * a player of one level with cards, who does what they show, against an opponent without. Both rules get the same seeds and colours.
 * Arguments: old|new, level of the player, level of the opponent, first seed, last seed, file for the lines.
 */
object FoxStats {
    @JvmStatic fun main(args: Array<String>) {
        val me = args[1].toInt(); val now = Rules.parse(File(System.getProperty("rules.json")).readText())
        // Until 0.8: 4 gems, and it waited the whole game.
        val rules = if (args[0] == "new") now else now.copy(cardCosts = now.cardCosts + (CardType.AMBUSH to 4), foxTurnsMin = 1000)
        val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia")), 1)); val seen = HashMap<String, Analysis>()
        val engine = object : Engine { override fun analyze(position: ChessPosition, e: Int, oppoElo: Int): Analysis { if (seen.size > 4000) seen.clear(); return seen.getOrPut("$e $oppoElo ${position.fen}") { maia.analyze(position, e, oppoElo) } } }
        for (seed in args[3].toInt()..args[4].toInt()) {
            val c = if (seed % 2 == 0) PieceColor.WHITE else PieceColor.BLACK
            val s = Sim(NewGame(level = args[2].toInt(), side = if (c == PieceColor.WHITE) Side.WHITE else Side.BLACK, help = HelpChoice.ALLIES, clock = false).build(rules, kotlin.random.Random(seed)), engine, seed, rules, latency = 200, playElo = me).apply { follows = true }
            s.run(240)
            val win = s.events.lastOrNull { it.e.id == Ev.GAME_END }?.e?.side; val cards = s.events.filter { it.e.id == Ev.CARD_PLAY && it.e.side == c }.groupingBy { "${it.e.data["card"]}" }.eachCount()
            File(args[5]).appendText(JSONObject().put("rules", args[0]).put("seed", seed).put("plies", s.dg.game.moves.size).put("ended", s.dg.ended != null).put("score", if (win == null) 0.5 else if (win == c) 1.0 else 0.0)
                .put("leaps", s.count("ambush_spring", c)).put("gone", s.count("fox_gone", c)).put("cards", JSONObject(cards as Map<*, *>)).toString() + "\n")
        }
    }
}
