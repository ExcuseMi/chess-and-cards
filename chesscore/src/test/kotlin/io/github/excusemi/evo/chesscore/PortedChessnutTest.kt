// Ported from ChessnutNext (GPL-3.0) tests: test/physical_board_orientation_test.dart,
// test/move_quality_lights_service_test.dart, test/board_editor_led_feedback_test.dart (pure part),
// test/game_notation_service_test.dart (buildPgn cases).
package io.github.excusemi.evo.chesscore

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhysicalBoardOrientationTest {
    private val logicalStart = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    private val reversedStart = "RNBKQBNR/PPPPPPPP/8/8/8/8/pppppppp/rnbkqbnr"

    @Test fun `normalizes reversed physical FEN and maps output squares`() {
        val r = BoardOrientationResolver()
        assertEquals(logicalStart.split(' ')[0], r.normalize(reversedStart, listOf(logicalStart)))
        assertTrue(r.isReversed)
        assertEquals(setOf("d7", "d5"), r.toPhysicalSquares(setOf("e2", "e4")))
    }

    @Test fun `auto flip and flip permission settings are respected`() {
        val manual = BoardOrientationResolver(autoFlip = false)
        val disabled = BoardOrientationResolver(allowFlip = false)
        assertEquals(reversedStart, manual.normalize(reversedStart, listOf(logicalStart)))
        assertEquals(reversedStart, disabled.normalize(reversedStart, listOf(logicalStart)))
        assertFalse(manual.isReversed)
        assertFalse(disabled.isReversed)
    }

    @Test fun `manual Move action sets the physical orientation explicitly`() {
        val r = BoardOrientationResolver(allowFlip = false)
        assertTrue(r.setManualMapping(BoardMapping.REVERSED))
        assertEquals(logicalStart.split(' ')[0], r.normalize(reversedStart, listOf(logicalStart)))
        assertTrue(r.isReversed)
    }

    @Test fun `locked mapping is not replaced by automatic FEN detection`() {
        val r = BoardOrientationResolver()
        r.setManualMapping(BoardMapping.REVERSED)
        assertEquals(logicalStart.split(' ')[0], r.normalizeWithLockedMapping(logicalStart, listOf(logicalStart)))
        assertTrue(r.isReversed)
    }

    @Test fun `keeps a resolved mapping for lifted-piece intermediate FENs`() {
        val r = BoardOrientationResolver()
        r.normalize(reversedStart, listOf(logicalStart))
        assertEquals(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR",
            r.normalize("RNBKQBNR/PPP1PPPP/8/8/8/8/pppppppp/rnbkqbnr", listOf(logicalStart)),
        )
    }

    @Test fun `keeps identity mapping for ordinary setup differences`() {
        assertEquals(BoardMapping.IDENTITY, closestBoardMapping("rnbqkbnr/pppppppp/8/4P3/8/8/PPPP1PPP/RNBQKBNR", listOf(logicalStart)))
    }
}

class MoveQualityLightsServiceTest {
    @Test fun `detects a single lifted piece and returns its legal targets`() {
        val s = MoveQualityLightsService.detectLiftedPieceTargets(ChessPosition.START, "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKB1R")
        assertNotNull(s)
        assertEquals("g1", s.sourceSquare)
        assertTrue(s.targetSquares.containsAll(setOf("f3", "h3")))
    }

    @Test fun `classifies lifted-piece target squares into five LED qualities`() {
        val q = MoveQualityLightsService.classifyTargetSquares(
            "g1", setOf("f3", "h3", "e2", "e4", "d5", "a1"),
            listOf(
                EngineMoveCandidate("g1f3", 100), EngineMoveCandidate("g1h3", 91), EngineMoveCandidate("g1e2", 84),
                EngineMoveCandidate("g1e4", 72), EngineMoveCandidate("g1d5", 52), EngineMoveCandidate("g1a1", 0),
            ),
        )
        assertEquals(MoveQualityLight.BEST, q["f3"])
        assertEquals(MoveQualityLight.GREAT, q["h3"])
        assertEquals(MoveQualityLight.GOOD, q["e2"])
        assertEquals(MoveQualityLight.INACCURACY, q["e4"])
        assertEquals(MoveQualityLight.MISTAKE, q["d5"])
        assertEquals(MoveQualityLight.BLUNDER, q["a1"])
    }

    @Test fun `maps move quality lights to Move RGB colors`() {
        assertEquals(Led.GREEN, MoveQualityLight.BEST.ledColor)
        assertEquals(Led.GREEN, MoveQualityLight.GREAT.ledColor)
        assertEquals(Led.GREEN, MoveQualityLight.GOOD.ledColor)
        assertEquals(Led.BLUE, MoveQualityLight.INACCURACY.ledColor)
        assertEquals(Led.RED, MoveQualityLight.MISTAKE.ledColor)
        assertEquals(Led.RED, MoveQualityLight.BLUNDER.ledColor)
    }

    @Test fun `mate scores and legal targets by source`() {
        val m = MoveQualityLightsService.classifyLegalTargetsBySource(
            ChessPosition.START, listOf(EngineMoveCandidate("e2e4", scoreMate = 3), EngineMoveCandidate("f2f3", scoreMate = -2)),
        )
        assertEquals(20, m.values.sumOf { it.size })
        assertEquals(MoveQualityLight.BEST, m["e2"]!!["e4"])
        assertEquals(MoveQualityLight.BLUNDER, m["f2"]!!["f3"])
        assertEquals(MoveQualityLight.GOOD, m["g1"]!!["f3"])
    }
}

class BoardEditorLedFeedbackTest {
    @Test fun `finds every occupied board editor square`() {
        assertEquals(setOf("e4", "e1"), BoardFen.occupiedSquares("8/8/8/8/4P3/8/8/4K3"))
        assertEquals(setOf("e4"), BoardFen.occupiedSquares("8/8/8/8/4P3/8/8/8"))
        assertNull(BoardFen.occupiedSquares("invalid"))
    }
}

class GameNotationServiceTest {
    @Test fun `builds a playable PGN from SAN history and headers`() {
        val pgn = GameNotation.buildPgn(
            listOf("e4", "e5", "Nf3"), event = "Chessnut Bot Game", site = "Chessnut App", white = "Chessnut Player",
            black = "Maia 1500", result = "*", timeControl = "10+5", startFen = STANDARD_START_FEN,
        )
        assertTrue("[Event \"Chessnut Bot Game\"]" in pgn)
        assertTrue("[White \"Chessnut Player\"]" in pgn)
        assertTrue("[Black \"Maia 1500\"]" in pgn)
        assertTrue("[TimeControl \"10+5\"]" in pgn)
        assertTrue("1. e4 e5 2. Nf3 *" in pgn)
        assertFalse("[FEN" in pgn)
    }

    @Test fun `builds PGN move numbers from a black-to-move FEN`() {
        val start = "4k3/8/8/8/8/8/4P3/4K3 b - - 0 17"
        val pgn = GameNotation.buildPgn(
            listOf("Kd7", "e4", "Ke6"), event = "Black to move", site = "Chessnut App", white = "White", black = "Black",
            result = "*", timeControl = "10+5", startFen = start, date = LocalDate.of(2026, 12, 25),
        )
        assertTrue("17... Kd7 18. e4 Ke6 *" in pgn)
        assertTrue("[SetUp \"1\"]" in pgn && "[FEN \"$start\"]" in pgn)
        assertTrue("[Date \"2026.12.25\"]" in pgn)
        // Replays (Chessnut re-parses the PGN; we replay the SAN on the start position).
        var p = ChessPosition.fromFen(start)
        for (san in listOf("Kd7", "e4", "Ke6")) p = p.play(assertNotNull(p.moveFromSan(san)))
        assertEquals("8/8/4k3/8/4P3/8/8/4K3", p.placement)
    }

    @Test fun `escapes header quotes and backslashes`() {
        val pgn = GameNotation.buildPgn(emptyList(), "a\"b\\c", "s", "w", "b", "*")
        assertTrue("[Event \"a\\\"b\\\\c\"]" in pgn)
        assertTrue(pgn.endsWith("\n\n*"))
    }
}

class StabilityBufferTest {
    @Test fun `reports a placement once after two equal readings`() {
        val b = BoardFenStabilityBuffer()
        assertNull(b.add("a"))
        assertEquals("a", b.add("a"))
        assertNull(b.add("a"))
        assertNull(b.add("b"))
        assertNull(b.add("a"))
        assertNull(b.add("a"), "same stable placement is not reported twice")
        b.reset()
        assertNull(b.add("a"))
        assertEquals("a", b.add("a"))
    }
}
