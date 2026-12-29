package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import java.io.File
import org.json.JSONObject

/**
 * Not a test: how often Maia plays her Battle cards, and why not. Whole games of the real [DungeonGame] with the real Maia and deck
 * against a sensible player of the same level who chooses as 0.7.0 did ([OldBot]).
 * Arguments: level, white|black (Maia's side), first seed, last seed, file for the lines.
 */
object BotStats {
    @JvmStatic fun main(args: Array<String>) {
        val elo = args[0].toInt(); val her = if (args[1] == "white") PieceColor.WHITE else PieceColor.BLACK
        val rules = Rules.parse(File(System.getProperty("rules.json")).readText()); val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia")), 1))
        val seen = HashMap<String, Analysis>()
        val engine = object : Engine { override fun analyze(position: io.github.excusemi.evo.chesscore.ChessPosition, e: Int, oppoElo: Int): Analysis { if (seen.size > 4000) seen.clear(); return seen.getOrPut("$e $oppoElo ${position.fen}") { maia.analyze(position, e, oppoElo) } } }
        val out = File(args[4]); val asked = ArrayList<Pair<Int, Int>>()
        for (seed in args[2].toInt()..args[3].toInt()) {
            val ng = NewGame(battle = true, level = elo, side = if (her == PieceColor.WHITE) Side.BLACK else Side.WHITE, clock = false).build(rules, kotlin.random.Random(seed))
            val s = Sim(ng, engine, seed, rules, latency = 200, playElo = elo, sensible = true); s.looks = OldBot::notices; s.chooser = { p, o, c, a, w, f, n, v ->
                // The network is the slow part of her turn: how often each choice asks it, on the same positions.
                var old = 0; var new = 0; val t = BattleBot.trace; BattleBot.trace = null
                BattleBot.choose(p, o, c, a, w, f, n, { x -> new++; v(x) }); BattleBot.trace = t
                OldBot.choose(p, o, c, a, w, f, n, { x -> old++; v(x) }).also { asked += old to new }
            }
            val h = s.dg.hands.getValue(her); var looked = false; var worth = -1f; val gains = HashMap<CardType, Float>()
            BattleBot.trace = { c, g -> if (s.dg.sideToMove == her) { if (c == null) { looked = true; worth = g } else gains[c] = maxOf(g, gains[c] ?: -9f) } }
            var row: JSONObject? = null; val rows = ArrayList<JSONObject>(); var from = 0
            fun close() { row?.let { r -> val ev = s.events.drop(from).map { it.e }.filter { it.side == her }
                r.put("played", ev.filter { it.id == Ev.CARD_PLAY }.map { it.data["card"] }); r.put("burnt", s.events.count { it.e.id == Ev.CARD_SWAP && it.e.side == her && it.ply == r.getInt("ply") }); r.put("looked", looked); r.put("base", worth.toDouble()); r.put("gain", JSONObject(gains.map { it.key.id to Math.round(it.value * 1000) / 1000.0 }.toMap())); rows += r }; row = null }
            var ply = -1
            s.onStep = {
                val d = s.dg
                if (d.game.moves.size != ply && d.ended == null && d.isBot(d.sideToMove) && d.sideToMove == her && d.status.key == "bot_thinking") {
                    close(); ply = d.game.moves.size; from = s.events.size; looked = false; worth = -1f; gains.clear()
                    from = s.events.indexOfLast { it.e.id == Ev.CARD_SWAP && it.ply == ply && it.e.side == her }.let { if (it >= 0) it else s.events.size }
                    row = JSONObject().put("ply", ply).put("check", d.game.position.inCheck).put("mana", h.mana).put("hand", h.cards.map { c -> JSONObject().put("c", c.id).put("pay", h.affordable(c)).put("why", d.whyNot(her, c)?.key ?: "") })
                }
            }
            s.run(160); close()
            val win = s.events.lastOrNull { it.e.id == Ev.GAME_END }?.e?.side
            out.appendText(JSONObject().put("elo", elo).put("her", args[1]).put("seed", seed).put("plies", s.dg.game.moves.size).put("score", if (win == null) 0.5 else if (win == her) 1.0 else 0.0).put("ended", s.dg.ended != null).put("rows", rows).toString() + "\n")
        }
        fun line(l: List<Int>) = l.sorted().let { "average ${"%.1f".format(it.average())}, half under ${it[it.size / 2]}, 9 of 10 under ${it[it.size * 9 / 10]}, most ${it.last()}" }
        if (asked.isNotEmpty()) println("network asked per choice, ${asked.size} times: 0.7.0 ${line(asked.map { it.first })}; now ${line(asked.map { it.second })}")
    }
}
