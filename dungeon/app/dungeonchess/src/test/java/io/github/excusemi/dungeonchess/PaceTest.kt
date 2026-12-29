package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Measures the pace of cards and dice over simulated games (printed; the limits are asserted in the tests of the rules). */
class PaceTest {
    private val dir = File(System.getProperty("maia.dir") ?: "../../../maia")

    @Test fun pace() {
        val maia = Maia(MaiaTest.JvmNet(File(dir, "maia3-5m.onnx")))
        val out = StringBuilder()
        val r = Rules().let { d -> d.copy(emptyDrawAfter = System.getenv("EMPTY_DRAW")?.toInt() ?: d.emptyDrawAfter, cardWeights = System.getenv("CHEST")?.let { w -> d.cardWeights + (CardType.TREASURE_CHEST to w.toInt()) } ?: d.cardWeights, positionMax = System.getenv("POSITIONS")?.toInt() ?: d.positionMax, drawPayable = System.getenv("PAYABLE")?.toBoolean() ?: d.drawPayable) }
        val all = ArrayList<Sim>()
        val solo = GameSetup(PlayerSetup(PlayerKind.HUMAN, 800), PlayerSetup(PlayerKind.MAIA, 900))
        val duo = GameSetup(PlayerSetup(PlayerKind.HUMAN, 800), PlayerSetup(PlayerKind.HUMAN, 1300))
        for ((name, setup) in listOf("learner-maia" to r.apply(Preset.LEARNER, solo), "equal-maia" to r.apply(Preset.EQUAL, solo), "learner-2p" to r.apply(Preset.LEARNER, duo), "equal-2p" to r.apply(Preset.EQUAL, duo)).filter { (n, _) -> System.getenv("PACE")?.let { it in n } ?: true }) {
            val games = (1..8).map { Sim(setup, maia, it, r).also { s -> s.judge = maia; s.saves = true; System.getenv("KEEN")?.let { k -> s.keen = k.toFloat() } }.run() }
            fun avg(f: (Sim) -> Number) = "%.1f".format(games.map { f(it).toDouble() }.average())
            val humans = PieceColor.entries.filter { !games[0].dg.isBot(it) && games[0].dg.hands.getValue(it).enabled }
            out.append("$name: moves ${avg { it.dg.ownMoves(PieceColor.WHITE) }}")
            out.append(", per human hand: cards ${avg { g -> humans.sumOf { g.dg.cardsPlayed.getValue(it) } / humans.size.toDouble() }}, dice ${avg { g -> humans.sumOf { g.rolls.getValue(it) } / humans.size.toDouble() }}")
            out.append(", whole moves shown ${avg { g -> g.events.count { it.e.id == "hint_shown" && it.e.data["tier"].let { t -> t == "high" || t == "top" } } }}")
            assertEquals("$name: only luck cards roll", games.sumOf { g -> g.events.count { e -> e.e.id == Ev.CARD_PLAY && CardType.entries.first { it.id == e.e.data["card"] }.luck } }, games.sumOf { it.rolls.values.sum() })
            all += games
            out.append(", dice all ${avg { it.rolls.values.sum() }}, own turns with a card ${avg { 100.0 * it.turnsWithPlay / maxOf(1, it.turns) }}%, two or more ${avg { 100.0 * it.turnsWithMore / maxOf(1, it.turns) }}%, refused ${avg { it.refused }}")
            for (id in listOf(Ev.BLUNDER, Ev.EVAL_BIG_DROP, Ev.EVAL_BIG_RISE, Ev.GOOD_MOVE, Ev.COMEBACK)) {
                val ev = games.flatMap { g -> g.events.filter { it.e.id == id } }
                // Stale: the other side already answered, or a question, roll or guard is open.
                val stale = ev.count { it.toMove == it.e.side || it.busy }
                assertEquals("$name $id stale", 0, stale)
                out.append(" | $id ${"%.1f".format(ev.size / 8.0)} (stale $stale of ${ev.size})")
            }
            out.append("\n")
            // An eager player who plays all the gems allow: more than every other own move.
            if (!setup.twoHumans) { val p = games.map { 100.0 * it.turnsWithPlay / maxOf(1, it.turns) }.average(); if (System.getenv("KEEN") == null) assertTrue("$name pace $p", p in 28.0..75.0) }
            assertTrue("$name reveals", games.all { g -> PieceColor.entries.all { c -> g.dg.saveState().getJSONObject(c.name).getInt("reveals") <= r.revealsMax } })
        }
        val gt = all.sumOf { it.gemTurns }.toDouble()
        out.append("gems, of ${gt.toInt()} own turns: gems but no card ${"%.0f".format(100 * all.sumOf { it.gemsNoCard } / gt)}%, cards but none payable ${"%.0f".format(100 * all.sumOf { it.cardsNoGems } / gt)}%, row full ${"%.0f".format(100 * all.sumOf { it.gemsFull } / gt)}%, gems on average ${"%.1f".format(all.sumOf { it.gemSum } / gt)}\n")
        fun pc(f: (Sim) -> Int) = "%.0f".format(100 * all.sumOf(f) / gt) + "%"
        out.append("cards that can do nothing in the position: none ${pc { it.idleCards[0] }}, one ${pc { it.idleCards[1] }}, two or more ${pc { it.idleCards[2] }}\n")
        out.append("after a swap: gems but no card ${pc { it.stuckNoCard }}, cards but none payable ${pc { it.stuckNoGems }}; nothing playable at all ${pc { it.stuckBefore }} before the swap, ${pc { it.stuck }} after; swaps ${"%.1f".format(all.sumOf { it.swapped } / all.size.toDouble())} a game\n")
        out.append("start: own turns before anything but Marching Orders can be paid, per hand: ${all.flatMap { it.slowStart.values }.groupingBy { it }.eachCount().toSortedMap()}\n")
        val turns = all.sumOf { it.turns }
        val hands = all.sumOf { g -> PieceColor.entries.count { !g.dg.isBot(it) && g.dg.hands.getValue(it).enabled } }.toDouble()
        val draws = setOf(Ev.DEAL, Ev.CARD_DRAW, Ev.CARD_DRAW_RARE, Ev.CARD_DRAW_EPIC, Ev.CARD_SWAP)
        fun comes(c: CardType) = all.sumOf { g -> g.events.count { it.e.id in draws && it.e.data[if (it.e.id == Ev.CARD_SWAP) "to" else "card"] == c.id && !g.dg.isBot(it.e.side!!) } }
        out.append("most of one type in a hand and game: ${all.flatMap { g -> PieceColor.entries.filter { !g.dg.isBot(it) && g.dg.hands.getValue(it).enabled }.map { s -> CardType.entries.maxOf { c -> g.events.count { it.e.side == s && it.e.id in draws && it.e.data[if (it.e.id == Ev.CARD_SWAP) "to" else "card"] == c.id } } } }.let { "%.1f on average, %d at most".format(it.average(), it.max()) }}, hands with a double ${all.sumOf { g -> g.doubles }}\n")
        for (c in CardType.entries.filter { !it.clockOnly }) {
            val plays = all.sumOf { g -> g.events.count { it.e.id == Ev.CARD_PLAY && it.e.data["card"] == c.id && !g.dg.isBot(it.e.side!!) } }
            val w = all.flatMap { it.worth }.filter { it.first == c }.mapNotNull { it.second }
            out.append("card ${c.id}: does something in ${"%.0f".format(100.0 * all.sumOf { it.could[c] ?: 0 } / turns)}% of own turns, comes ${"%.1f".format(comes(c) / hands)} and is played ${"%.1f".format(plays / hands)} times a hand and game")
            if (w.isNotEmpty()) out.append(", its move is sound (loses at most 0.05) ${"%.0f".format(100.0 * w.count { it <= 0.05f } / w.size)}% of ${w.size}")
            out.append("\n")
        }
        File("build/pace.txt").apply { parentFile.mkdirs() }.writeText(out.toString())
        println(out)
    }
}
