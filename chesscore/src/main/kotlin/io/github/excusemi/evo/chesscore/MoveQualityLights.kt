// Ported from ChessnutNext (GPL-3.0), lib/services/move_quality_lights_service.dart.
// Colours follow MoveQualityLightColor (green / blue / red) as RGB values.
package io.github.excusemi.evo.chesscore

enum class MoveQualityLight { BEST, GREAT, GOOD, INACCURACY, MISTAKE, BLUNDER;
    val ledColor: Int get() = when (this) {
        BEST, GREAT, GOOD -> Led.GREEN
        INACCURACY -> Led.BLUE
        MISTAKE, BLUNDER -> Led.RED
    }
}

/** EngineMoveCandidate (stockfish_analysis_service.dart): one multipv line. */
data class EngineMoveCandidate(val moveUci: String, val scoreCentipawns: Int? = null, val scoreMate: Int? = null)

data class LiftedPieceTargets(val sourceSquare: String, val targetSquares: Set<String>)

object MoveQualityLightsService {
    /** A single lifted piece (any colour, as in Chessnut) and its legal targets. */
    fun detectLiftedPieceTargets(position: ChessPosition, boardOnlyFen: String): LiftedPieceTargets? {
        val compare = BoardFen.expand(boardOnlyFen) ?: return null
        var lifted: Int? = null
        for (i in 0 until 64) {
            val expected = position.board[i]
            val actual = compare[i]
            if (expected == actual) continue
            if (expected != ' ' && actual == ' ') { if (lifted != null) return null; lifted = i; continue }
            return null
        }
        val sq = BoardFen.square(lifted ?: return null)
        val targets = position.legalMoves.filter { it.from == sq }.map { it.to }.toSet()
        if (targets.isEmpty()) return null
        return LiftedPieceTargets(sq, targets)
    }

    fun classifyTargetSquares(sourceSquare: String, targetSquares: Set<String>, candidateMoves: List<EngineMoveCandidate>): Map<String, MoveQualityLight> {
        val qualities = legacyMoveQualities(candidateMoves)
        return targetSquares.associateWith { bestQualityForTarget(sourceSquare, it, qualities) ?: MoveQualityLight.GOOD }
    }

    fun classifyLegalTargetsBySource(position: ChessPosition, candidateMoves: List<EngineMoveCandidate>): Map<String, Map<String, MoveQualityLight>> =
        position.legalMoves.groupBy { it.from }.mapValues { (from, ms) ->
            classifyTargetSquares(from, ms.map { it.to }.toSet(), candidateMoves)
        }

    private fun bestQualityForTarget(source: String, target: String, qualities: Map<String, MoveQualityLight>): MoveQualityLight? {
        val prefix = source + target
        var best: MoveQualityLight? = null
        for ((uci, q) in qualities) {
            if (!uci.startsWith(prefix)) continue
            if (best == null || score(q) > score(best)) best = q
        }
        return best
    }

    private fun legacyMoveQualities(candidates: List<EngineMoveCandidate>): Map<String, MoveQualityLight> {
        if (candidates.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, MoveQualityLight>()
        var maxCp = -0x7fffffff
        var minCp = 0x7fffffff
        var maxIndex = candidates.size - 1
        var minIndex = 0
        candidates.forEachIndexed { i, c ->
            val mate = c.scoreMate
            if (mate != null) { result[c.moveUci] = if (mate > 0) MoveQualityLight.BEST else MoveQualityLight.BLUNDER; return@forEachIndexed }
            val cp = c.scoreCentipawns ?: return@forEachIndexed
            if (cp > maxCp) { maxCp = cp; maxIndex = i }
            if (cp < minCp) { minCp = cp; minIndex = i }
        }
        if (maxCp == -0x7fffffff || minCp == 0x7fffffff) return result
        val diff = maxCp - minCp
        for (c in candidates) {
            if (c.scoreMate != null) continue
            val cp = c.scoreCentipawns ?: continue
            result[c.moveUci] = if (maxIndex <= minIndex) qualityForLegacyScore(legacyScore(maxCp, cp, diff)) else MoveQualityLight.GOOD
        }
        return result
    }

    private fun legacyScore(maxCp: Int, cp: Int, diff: Int): Int {
        if (diff <= 0) return 5
        val loss = maxCp - cp
        return when {
            loss < 0.05 * diff -> 5
            loss < 0.1 * diff -> 4
            loss < 0.2 * diff -> 3
            loss < 0.3 * diff -> 2
            loss < 0.5 * diff -> 1
            else -> 0
        }
    }

    private fun qualityForLegacyScore(s: Int) = when (s) {
        5 -> MoveQualityLight.BEST; 4 -> MoveQualityLight.GREAT; 3 -> MoveQualityLight.GOOD
        2 -> MoveQualityLight.INACCURACY; 1 -> MoveQualityLight.MISTAKE; else -> MoveQualityLight.BLUNDER
    }

    private fun score(q: MoveQualityLight) = 5 - q.ordinal
}
