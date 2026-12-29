package io.github.excusemi.evoemu

import kotlin.random.Random

/** 64 squares, index 0 = a8, ' ' = empty, like the Evo streams it. */
object Placement {
    const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"

    fun expand(fen: String): CharArray? {
        val ranks = fen.trim().substringBefore(' ').split('/')
        if (ranks.size != 8) return null
        val out = CharArray(64) { ' ' }
        ranks.forEachIndexed { y, rank ->
            var x = 0
            for (c in rank) {
                if (c in '1'..'8') x += c - '0'
                else if (c in "pnbrqkPNBRQK" && x < 8) out[y * 8 + x++] = c
                else return null
            }
            if (x != 8) return null
        }
        return out
    }

    fun format(b: CharArray): String = (0 until 8).joinToString("/") { r ->
        val sb = StringBuilder()
        var empty = 0
        for (f in 0 until 8) {
            val c = b[r * 8 + f]
            if (c == ' ') empty++ else { if (empty > 0) sb.append(empty); empty = 0; sb.append(c) }
        }
        if (empty > 0) sb.append(empty)
        sb.toString()
    }

    fun index(sq: String) = (8 - (sq[1] - '0')) * 8 + (sq[0] - 'a')
}

/** How a scripted hand plays a move. */
enum class Style { INSTANT, HANDS, SLIDE, VICTIM_FIRST, ATTACKER_FIRST, ROOK_FIRST, KNOCK, RANDOM }

/** One reading of the scripted hand: hold [placement] for [holdMs]. */
class Step(val placement: CharArray, val holdMs: Long)

/** Turns a UCI move into the placements a real hand goes through. Plain Kotlin, no Android. */
object Hands {
    fun steps(start: CharArray, uci: String, style: Style, rnd: Random = Random.Default): List<Step> {
        val s = if (style == Style.RANDOM) listOf(Style.HANDS, Style.SLIDE, Style.VICTIM_FIRST, Style.ATTACKER_FIRST, Style.ROOK_FIRST, Style.KNOCK, Style.HANDS).random(rnd) else style
        val from = Placement.index(uci.substring(0, 2))
        val to = Placement.index(uci.substring(2, 4))
        val b = start.copyOf()
        val piece = b[from]
        if (piece == ' ') return emptyList()
        val white = piece.isUpperCase()
        val promo = uci.getOrNull(4)?.let { if (white) it.uppercaseChar() else it.lowercaseChar() }
        val placed = promo ?: piece
        val out = mutableListOf<Step>()
        fun snap(hold: Long) = out.add(Step(b.copyOf(), hold))
        val fromF = from % 8; val toF = to % 8
        val castle = piece.lowercaseChar() == 'k' && kotlin.math.abs(fromF - toF) == 2
        val ep = piece.lowercaseChar() == 'p' && fromF != toF && b[to] == ' '
        val victim = when { ep -> (from / 8) * 8 + toF; b[to] != ' ' -> to; else -> -1 }

        if (s == Style.INSTANT) {
            b[from] = ' '
            if (victim >= 0) b[victim] = ' '
            b[to] = placed
            if (castle) moveRook(b, to)
            snap(400)
            return out
        }
        if (castle) {
            val rookFirst = s == Style.ROOK_FIRST
            if (rookFirst) { liftRook(b, to); snap(300); placeRook(b, to); snap(1100) }
            b[from] = ' '; snap(300)
            b[to] = piece; snap(if (rookFirst) 400 else 1100)
            if (!rookFirst) { liftRook(b, to); snap(300); placeRook(b, to); snap(400) }
            return out
        }
        if (victim >= 0 && s == Style.VICTIM_FIRST) { b[victim] = ' '; snap(500) }
        b[from] = ' '; snap(if (s == Style.SLIDE) 1200 else 350)
        if (victim >= 0 && b[victim] != ' ') { b[victim] = ' '; snap(400) }
        if (s == Style.KNOCK) {
            // Knock a neighbour off its square, then put it back.
            val near = neighbours(to).filter { b[it] != ' ' }
            val empty = near.flatMap { neighbours(it) }.filter { b[it] == ' ' && it != to }
            if (near.isNotEmpty() && empty.isNotEmpty()) {
                val n = near.random(rnd); val e = empty.random(rnd)
                val c = b[n]; b[n] = ' '; b[e] = c; snap(600)
                b[e] = ' '; b[n] = c; snap(250)
            }
        }
        b[to] = placed; snap(400)
        return out
    }

    private fun neighbours(i: Int): List<Int> {
        val f = i % 8; val r = i / 8
        return (-1..1).flatMap { dr -> (-1..1).map { df -> df to dr } }
            .filter { (df, dr) -> (df != 0 || dr != 0) && f + df in 0..7 && r + dr in 0..7 }
            .map { (df, dr) -> (r + dr) * 8 + f + df }
    }

    private fun rookSquares(kingTo: Int): Pair<Int, Int> {
        val row = kingTo / 8 * 8
        return if (kingTo % 8 == 6) (row + 7) to (row + 5) else (row + 0) to (row + 3)
    }
    private fun liftRook(b: CharArray, kingTo: Int) { val (f, _) = rookSquares(kingTo); rook = b[f]; b[f] = ' ' }
    private fun placeRook(b: CharArray, kingTo: Int) { val (_, t) = rookSquares(kingTo); b[t] = rook }
    private fun moveRook(b: CharArray, kingTo: Int) { liftRook(b, kingTo); placeRook(b, kingTo) }
    private var rook = 'R'
}
