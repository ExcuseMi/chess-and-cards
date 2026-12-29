package io.github.excusemi.evo.chesscore

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Scripted placement sequences, including the transient states of real hands. */
class OtbGameTest {
    private fun started(config: OtbConfig = OtbConfig()): Hand = Hand(OtbGame(config)).setup().also { it.settle(); it.clear() }
    private fun Hand.move(edits: String) = step(edits).settle()
    private fun Hand.play(vararg moves: String) = moves.forEach { move(it) }

    private val italian = arrayOf("-e2 +e4P", "-e7 +e5p", "-g1 +f3N", "-b8 +c6n", "-f1 +c4B", "-f8 +c5b")

    // ------------------------------------------------------------ setup

    @Test fun `setup lights missing and wrong squares until correct then starts`() {
        val h = Hand(placement = "8/8/8/8/8/8/8/8").hold()
        assertEquals(OtbPhase.SETUP, h.game.phase)
        val f = h.game.frame(h.t)
        assertEquals(32, f.lit.size)
        assertEquals(Led.BLUE, f["e1"])
        h.raw("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR")
        val g = h.game.frame(h.t)
        assertEquals(setOf("e2", "e4"), g.litSquares().keys)
        assertEquals(Led.BLUE, g["e2"])
        assertEquals(Led.RED, g["e4"])
        assertTrue(h.of<OtbEvent.MovePlayed>().isEmpty(), "no moves while setting up")
        h.step("-e4 +e2P")
        assertEquals(listOf<OtbEvent>(OtbEvent.GameStarted), h.events.filter { it !is OtbEvent.PieceLifted && it !is OtbEvent.PiecePlaced })
        assertEquals(OtbPhase.PLAYING, h.game.phase)
        // Start signal pulses on ranks 5 and 4, then goes dark.
        val pulses = (0 until 1200 step 50).map { h.game.frame(h.t - 170 + it).lit.size }
        assertTrue(16 in pulses && 0 in pulses)
        assertTrue(h.game.frame(h.t + 2000).lit.isEmpty())
    }

    @Test fun `a fast reply commits the pending move instead of flagging both`() {
        val h = started()
        // White's pawn lands; 340 ms later (before the move counts) Black lifts its d-pawn and plays it.
        h.step("-e2 +e4P").step("-d7").step("+d5p").settle()
        h.step("-e4").step("-d5 +d5P").settle()
        assertEquals(listOf("e4", "d5", "exd5"), h.sans())
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
    }

    @Test fun `setup from a chosen position`() {
        val fen = "4k3/8/8/8/8/8/4P3/4K3 b - - 0 17"
        val h = Hand(OtbGame(OtbConfig(startFen = fen)), "8/8/8/8/8/8/8/8").hold()
        h.raw("4k3/8/8/8/8/8/4P3/4K3")
        assertEquals(OtbPhase.PLAYING, h.game.phase)
        assertEquals(PieceColor.BLACK, h.game.sideToMove)
        h.move("-e8 +d7k")
        assertEquals(listOf("Kd7"), h.sans())
        assertTrue("17... Kd7 *" in h.game.pgn())
    }

    // ------------------------------------------------------------ ported Chessnut game room cases

    @Test fun `records legal moves from physical board FEN`() {
        val h = started()
        h.raw("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR", 340)
        assertTrue(h.game.moves.isEmpty(), "waits fenDelay")
        h.hold(850)
        assertEquals(listOf("e4"), h.sans())
        assertEquals(PieceColor.BLACK, h.game.sideToMove)
    }

    @Test fun `ignores transient physical board FEN while moving`() {
        val h = started()
        h.raw("rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR", 400)
        h.raw("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR", 1200)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
        assertEquals(listOf("e4"), h.sans())
    }

    @Test fun `accepts reversed physical board FEN moves`() {
        val h = Hand(OtbGame())
        h.raw("RNBKQBNR/PPPPPPPP/8/8/8/8/pppppppp/rnbkqbnr", 900)
        assertTrue(h.game.orientation.isReversed)
        assertTrue(h.of<OtbEvent.OrientationChanged>().isNotEmpty())
        h.raw("RNBKQBNR/PPP1PPPP/8/3P4/8/8/pppppppp/rnbkqbnr", 1200)
        h.raw("RNBKQBNR/PPP1PPPP/8/3P4/8/5n2/pppppppp/rnbkqb1r", 1200)
        assertEquals(listOf("e4", "Nc6"), h.sans())
        // LEDs come out in physical order: last move b8-c6 is physical g1 (62) and f3 (45).
        assertEquals(setOf(62, 45), h.game.frame(h.t).lit)
    }

    @Test fun `lights wrong physical board squares`() {
        val h = started()
        h.raw("rnbqkbnr/pppppppp/8/4P3/8/8/PPPP1PPP/RNBQKBNR", 2500)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty(), "not before fenDelay + moveRestoreDelay")
        h.hold(600)
        assertEquals(setOf("e2", "e5"), h.of<OtbEvent.Illegal>().single().squares)
        val on = h.game.frame(h.t)
        val off = h.game.frame(h.t + 250)
        assertTrue(setOf(on["e2"], off["e2"]) == setOf(Led.RED, Led.OFF), "flashes")
        // Put it back: flashing stops.
        h.step("-e5 +e2P")
        assertNotNull(h.of<OtbEvent.IllegalCleared>().singleOrNull())
        assertNull(h.game.illegal)
        assertTrue(h.game.frame(h.t).lit.isEmpty())
    }

    @Test fun `lifted piece shows its legal targets`() {
        val h = started()
        h.step("-g1")
        val lift = assertNotNull(h.game.liftedPiece)
        assertEquals("g1", lift.sourceSquare)
        assertEquals(setOf("f3", "h3"), lift.targetSquares)
        val f = h.game.frame(h.t)
        assertEquals(Led.GREEN, f["f3"]); assertEquals(Led.GREEN, f["h3"])
        assertEquals(setOf("g1", "f3", "h3"), f.litSquares().keys)
        assertEquals(OtbEvent.PieceLifted("g1", 'N'), h.of<OtbEvent.PieceLifted>().single())
        assertEquals(PieceKind.KNIGHT, h.of<OtbEvent.PieceLifted>().single().kind)
        // Thinking with the piece in hand never counts as illegal.
        h.hold(5000)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
        h.step("+f3N").settle()
        assertEquals(listOf("Nf3"), h.sans())
        assertNull(h.game.liftedPiece)
        assertEquals(setOf("g1", "f3"), h.game.frame(h.t).litSquares().keys, "last move glow")
        assertEquals(LedPalette().lastMove, h.game.frame(h.t)["f3"])
    }

    // ------------------------------------------------------------ captures

    @Test fun `capture lifting the captured piece first`() {
        val h = started()
        h.play("-e2 +e4P", "-d7 +d5p")
        h.clear()
        h.step("-d5")
        assertNull(h.game.liftedPiece, "an opponent piece in the hand is no lift guidance")
        h.step("-e4")
        assertEquals("e4", h.game.liftedPiece?.sourceSquare, "own piece lifted while the captured one is off")
        h.step("+d5P").settle()
        assertEquals(listOf("e4", "d5", "exd5"), h.sans())
        assertEquals(OtbEvent.Capture("d5", 'p'), h.of<OtbEvent.Capture>().single())
        assertEquals(PieceKind.PAWN, h.of<OtbEvent.Capture>().single().kind)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
    }

    @Test fun `capture lifting own piece first and sliding onto the captured one`() {
        val h = started()
        h.play("-e2 +e4P", "-d7 +d5p")
        h.step("-e4")
        h.step("-d5")
        h.step("+d5P").settle()
        assertEquals("exd5", h.sans().last())
    }

    @Test fun `capture where the board reports both squares changing at once`() {
        val h = started()
        h.play("-e2 +e4P", "-d7 +d5p")
        h.step("-e4 -d5 +d5P", 1200)
        assertEquals("exd5", h.sans().last())
        // Ordinary move in a single reading too.
        h.step("-d8 +d5q", 1200)
        assertEquals("Qxd5", h.sans().last())
        assertEquals('P', h.of<OtbEvent.Capture>().last().captured)
    }

    // ------------------------------------------------------------ castling

    @Test fun `castling king first`() {
        val h = started()
        h.play(*italian)
        h.step("-e1")
        h.step("+g1K", 500)
        h.step("-h1")
        h.step("+f1R").settle()
        assertEquals("O-O", h.sans().last())
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
    }

    @Test fun `castling rook first`() {
        val h = started()
        h.play(*italian)
        h.step("-h1")
        h.step("+f1R", 300)
        h.step("-e1")
        h.step("+g1K").settle()
        assertEquals("O-O", h.sans().last())
        assertTrue(h.of<OtbEvent.MoveCorrected>().isEmpty())
    }

    @Test fun `castling rook first with a long pause is amended`() {
        val h = started()
        h.play(*italian)
        h.move("-h1 +f1R")
        assertEquals("Rf1", h.sans().last())
        h.step("-e1")
        h.step("+g1K").settle()
        assertEquals("O-O", h.sans().last())
        assertEquals(7, h.game.moves.size)
        val c = h.of<OtbEvent.MoveCorrected>().single()
        assertEquals("Rf1", c.old.san); assertEquals("O-O", c.new.san)
        assertEquals(PieceColor.BLACK, h.game.sideToMove)
    }

    @Test fun `king sliding over f1 with a pause is amended to castling`() {
        val h = started()
        h.play(*italian)
        h.move("-e1 +f1K")
        assertEquals("Kf1", h.sans().last())
        h.step("-f1 +g1K", 3500) // wrong for a while: flagged
        assertTrue(h.of<OtbEvent.Illegal>().isNotEmpty())
        h.step("-h1 +f1R").settle()
        assertEquals("O-O", h.sans().last())
        assertNull(h.game.illegal)
        assertTrue(h.game.position.castling.none { it.isUpperCase() })
    }

    @Test fun `king sliding over f1 without a pause is not a king move`() {
        val h = started()
        h.play(*italian)
        h.step("-e1")
        h.step("+f1K", 340)
        h.step("-f1 +g1K", 340)
        h.step("-h1")
        h.step("+f1R").settle()
        assertEquals("O-O", h.sans().last())
        assertTrue(h.of<OtbEvent.MoveCorrected>().isEmpty())
    }

    @Test fun `queenside castling for black`() {
        val h = started()
        h.play("-d2 +d4P", "-d7 +d5p", "-c2 +c4P", "-b8 +c6n", "-b1 +c3N", "-c8 +f5b", "-g1 +f3N", "-d8 +d7q", "-e2 +e3P")
        h.step("-e8"); h.step("+c8k"); h.step("-a8"); h.step("+d8r").settle()
        assertEquals("O-O-O", h.sans().last())
    }

    // ------------------------------------------------------------ en passant

    private fun epPosition() = started().also { it.play("-e2 +e4P", "-a7 +a6p", "-e4 +e5P", "-d7 +d5p") }

    @Test fun `en passant moving the pawn first`() {
        val h = epPosition()
        h.step("-e5"); h.step("+d6P", 600); h.step("-d5").settle()
        assertEquals("exd6", h.sans().last())
        assertEquals(OtbEvent.Capture("d5", 'p'), h.of<OtbEvent.Capture>().last())
    }

    @Test fun `en passant removing the captured pawn first`() {
        val h = epPosition()
        h.step("-d5"); h.step("-e5"); h.step("+d6P").settle()
        assertEquals("exd6", h.sans().last())
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
    }

    // ------------------------------------------------------------ promotion

    private fun promoPosition(): Hand {
        val h = Hand(OtbGame(OtbConfig(startFen = "1n2k3/P7/8/8/8/8/8/4K3 w - - 0 1")), "1n2k3/P7/8/8/8/8/8/4K3").hold(400)
        assertEquals(OtbPhase.PLAYING, h.game.phase)
        h.clear()
        return h
    }

    @Test fun `promotion detects the piece put down`() {
        val h = promoPosition()
        h.step("-a7"); h.step("+a8N").settle()
        assertEquals("a8=N", h.sans().last())
        val h2 = promoPosition()
        h2.step("-a7 -b8"); h2.step("+b8R").settle()
        assertEquals("axb8=R+", h2.sans().last())
        assertEquals('n', h2.of<OtbEvent.Capture>().single().captured)
    }

    @Test fun `pawn left on the last rank is a queen and may stay a pawn`() {
        val h = promoPosition()
        h.step("-a7"); h.step("+a8P").settle()
        assertEquals("a8=Q", h.sans().last())
        assertTrue(h.game.lastMove!!.promotionAssumed)
        assertEquals('Q', h.game.position.board[BoardFen.index("a8")])
        h.hold(4000)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty(), "the pawn stands in for the queen")
        // Swapping the pawn for a real queen changes nothing.
        h.step("-a8"); h.step("+a8Q").settle()
        assertEquals(listOf("a8=Q"), h.sans())
        assertTrue(h.of<OtbEvent.MoveCorrected>().isEmpty())
    }

    @Test fun `pawn swapped for a knight corrects the promotion`() {
        val h = promoPosition()
        h.step("-a7"); h.step("+a8P").settle()
        h.step("-a8"); h.step("+a8N").settle()
        assertEquals(listOf("a8=N"), h.sans())
        val c = h.of<OtbEvent.MoveCorrected>().single()
        assertEquals("a8=Q", c.old.san); assertEquals("a8=N", c.new.san)
    }

    @Test fun `promotion corrected from the app keeps the physical pawn`() {
        val h = promoPosition()
        h.step("-a7"); h.step("+a8P").settle()
        val ev = h.game.correctPromotion('r')
        assertTrue(ev.first() is OtbEvent.MoveCorrected)
        assertEquals("a8=R", h.sans().last())
        h.hold(4000)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
    }

    @Test fun `a queen that is physically a pawn can keep playing`() {
        val h = promoPosition()
        h.step("-a7"); h.step("+a8P").settle()
        h.move("-e8 +d7k")
        h.step("-a8"); h.step("+a4P").settle()
        assertEquals("Qa4+", h.sans().last())
        assertTrue(h.of<OtbEvent.Check>().isNotEmpty())
    }

    // ------------------------------------------------------------ knocked pieces, illegal moves

    @Test fun `knocked piece flashes on its own and the move counts once it is put back`() {
        val h = started()
        h.step("-e2"); h.step("+e4P -b1 +b3N", 3500)
        assertTrue(h.sans().isEmpty())
        assertEquals(setOf("b1", "b3"), h.game.illegal)
        h.step("-b3 +b1N").settle()
        assertEquals(listOf("e4"), h.sans())
        assertNull(h.game.illegal)
        assertTrue(h.of<OtbEvent.IllegalCleared>().isNotEmpty())
    }

    @Test fun `knocked over piece reading as missing does not flash`() {
        val h = started()
        h.move("-e2 +e4P")
        h.step("-d2", 5000)
        assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
        h.step("+d2P")
        assertEquals(listOf("e4"), h.sans())
    }

    @Test fun `wrong side moving is illegal until undone`() {
        val h = started()
        h.step("-e7 +e5p", 3500)
        assertEquals(setOf("e7", "e5"), h.game.illegal)
        assertTrue(h.sans().isEmpty())
        h.step("-e5 +e7p")
        assertNull(h.game.illegal)
        h.move("-e2 +e4P")
        assertEquals(listOf("e4"), h.sans())
    }

    @Test fun `illegal move then a legal one from there`() {
        val h = started()
        h.step("-g1"); h.step("+e2N", 3500) // knight onto own pawn: reads as a knight on e2
        assertNotNull(h.game.illegal)
        h.step("-e2 +f3N").settle()
        // Board shows N on f3 but the e2 pawn is gone: still wrong, flash points at e2.
        assertEquals(setOf("e2"), h.game.illegal)
        h.step("+e2P").settle()
        assertEquals(listOf("Nf3"), h.sans())
        assertNull(h.game.illegal)
    }

    @Test fun `a move that leaves the king in check is illegal`() {
        val h = started()
        h.play("-f2 +f3P", "-e7 +e5p", "-e1 +f2K", "-d8 +h4q")
        assertEquals("Qh4+", h.sans().last())
        h.step("-a2 +a3P", 3500)
        assertEquals(setOf("a2", "a3"), h.game.illegal)
        assertEquals(Led.RED, h.game.frame(h.t)["f2"], "king in check stays red")
        h.step("-a3 +a2P")
        h.move("-f2 +e3K")
        assertEquals("Ke3", h.sans().last())
    }

    // ------------------------------------------------------------ take-back

    @Test fun `physically reversing the last move takes it back`() {
        val h = started()
        h.play("-e2 +e4P", "-e7 +e5p")
        h.step("-e5"); h.step("+e7p").settle()
        assertEquals(listOf("e4"), h.sans())
        assertEquals("e5", h.of<OtbEvent.TakeBack>().single().move.move.to)
        assertEquals(PieceColor.BLACK, h.game.sideToMove)
        h.step("-e4"); h.step("+e2P").settle()
        assertTrue(h.sans().isEmpty())
        assertEquals(PieceColor.WHITE, h.game.sideToMove)
    }

    @Test fun `take back a capture by putting the captured piece back`() {
        val h = started()
        h.play("-e2 +e4P", "-d7 +d5p", "-e4 -d5 +d5P")
        assertEquals("exd5", h.sans().last())
        h.step("-d5"); h.step("+e4P"); h.step("+d5p").settle()
        assertEquals(listOf("e4", "d5"), h.sans())
    }

    @Test fun `take back from the app guides the board back`() {
        val h = started()
        h.play("-e2 +e4P")
        val ev = h.game.takeBack(h.t)
        assertTrue(ev.single() is OtbEvent.TakeBack)
        assertEquals(setOf("e2", "e4"), h.game.frame(h.t).litSquares().keys)
        assertEquals(Led.BLUE, h.game.frame(h.t)["e2"])
        h.move("-e4 +e2P")
        assertTrue(h.of<OtbEvent.BoardSynced>().isNotEmpty())
        h.move("-d2 +d4P")
        assertEquals(listOf("d4"), h.sans())
    }

    @Test fun `take back disabled`() {
        val h = started(OtbConfig(allowTakeback = false))
        h.play("-e2 +e4P")
        h.step("-e4 +e2P", 3500)
        assertEquals(listOf("e4"), h.sans())
        assertNotNull(h.game.illegal)
    }

    // ------------------------------------------------------------ check and game ends

    @Test fun `check lights the king red and is announced`() {
        val h = started()
        h.play("-e2 +e4P", "-f7 +f6p", "-d2 +d4P", "-g7 +g5p")
        h.clear()
        h.move("-d1 +h5Q")
        assertEquals("Qh5#", h.sans().last())
        assertEquals(OtbEvent.Check("e8", PieceColor.BLACK), h.of<OtbEvent.Check>().single())
        val end = h.of<OtbEvent.GameEnded>().single().result
        assertEquals(GameResult(GameEndReason.CHECKMATE, PieceColor.WHITE), end)
        assertEquals(OtbPhase.GAME_OVER, h.game.phase)
        val f = h.game.frame(h.t)
        assertEquals(Led.RED, f["e8"]); assertEquals(Led.GREEN, f["e1"])
        assertTrue("1. e4 f6 2. d4 g5 3. Qh5# 1-0" in h.game.pgn())
        assertTrue("[Result \"1-0\"]" in h.game.pgn())
    }

    @Test fun `check without mate`() {
        val h = started()
        h.play("-e2 +e4P", "-d7 +d6p")
        h.move("-f1 +b5B")
        assertEquals("Bb5+", h.sans().last())
        assertEquals(Led.RED, h.game.frame(h.t)["e8"])
        assertEquals(OtbPhase.PLAYING, h.game.phase)
    }

    @Test fun `after the game ends moves are ignored but take-back reopens it`() {
        val h = started()
        h.play("-f2 +f3P", "-e7 +e5p", "-g2 +g4P", "-d8 +h4q")
        assertEquals(OtbPhase.GAME_OVER, h.game.phase)
        h.step("-a2 +a3P", 4000)
        assertEquals(4, h.sans().size)
        assertNull(h.game.illegal, "no flashing after the end")
        h.step("-a3 +a2P")
        h.step("-h4"); h.step("+d8q").settle()
        assertEquals(OtbPhase.PLAYING, h.game.phase)
        assertNull(h.game.result)
        assertEquals(3, h.sans().size)
    }

    @Test fun `stalemate`() {
        val h = Hand(OtbGame(OtbConfig(startFen = "7k/8/8/6K1/8/8/8/5Q2 w - - 0 1")), "7k/8/8/6K1/8/8/8/5Q2").hold(400)
        h.move("-f1 +f7Q")
        assertEquals(GameEndReason.STALEMATE, h.game.result?.reason)
        assertEquals(LedPalette().drawKing, h.game.frame(h.t)["h8"])
        assertTrue("1/2-1/2" in h.game.pgn())
    }

    @Test fun `threefold repetition`() {
        val h = started()
        repeat(2) { h.play("-g1 +f3N", "-g8 +f6n", "-f3 +g1N", "-f6 +g8n") }
        assertEquals(GameEndReason.THREEFOLD_REPETITION, h.game.result?.reason)
    }

    @Test fun `insufficient material after the last capture`() {
        val h = Hand(OtbGame(OtbConfig(startFen = "4k3/8/8/8/8/8/4n3/4K3 w - - 0 1")), "4k3/8/8/8/8/8/4n3/4K3").hold(400)
        h.move("-e1 -e2 +e2K")
        assertEquals(GameEndReason.INSUFFICIENT_MATERIAL, h.game.result?.reason)
    }

    @Test fun `fifty move rule`() {
        val h = Hand(OtbGame(OtbConfig(startFen = "4k3/8/8/8/8/8/R7/4K3 w - - 99 80")), "4k3/8/8/8/8/8/R7/4K3").hold(400)
        h.move("-a2 +a3R")
        assertEquals(GameEndReason.FIFTY_MOVE_RULE, h.game.result?.reason)
    }

    // ------------------------------------------------------------ events, coach, debounce, LEDs

    @Test fun `sound events for lift place and capture`() {
        val h = started()
        h.play("-e2 +e4P", "-d7 +d5p")
        h.clear()
        h.step("-e4"); h.step("-d5"); h.step("+d5P").settle()
        val kinds = h.events.map { it::class.simpleName }
        assertEquals(listOf("PieceLifted", "PieceLifted", "PiecePlaced", "MovePlayed", "Capture"), kinds)
        assertEquals(PieceKind.PAWN, (h.events[2] as OtbEvent.PiecePlaced).kind)
    }

    @Test fun `a matching placement held shorter than fenDelay is not a move`() {
        val h = started()
        h.step("-g1"); h.step("+f3N", 500); h.step("-f3"); h.step("+h3N").settle()
        assertEquals(listOf("Nh3"), h.sans())
    }

    @Test fun `coach mode lights threatened pieces of the side to move`() {
        val h = started(OtbConfig(coach = true, showLastMove = false))
        h.play("-e2 +e4P", "-d7 +d5p")
        // White e4 pawn is attacked by d5 (defended by nothing): hanging.
        assertEquals(setOf("e4"), h.game.threats().white.hanging.map { it.square }.toSet())
        assertEquals(LedPalette().coachThreat, h.game.frame(h.t)["e4"])
        assertTrue(h.game.threats().freeCaptures.isEmpty(), "exd5 is answered by Qxd5")
        h.step("-g1")
        assertEquals(Led.OFF, h.game.frame(h.t)["e4"], "lift guidance replaces coach lights")
    }

    @Test fun `evo commands only for changed LEDs`() {
        val h = started()
        val a = h.game.frame(h.t)
        h.move("-e2 +e4P")
        val b = h.game.frame(h.t)
        val cmds = EvoProtocol.ledCommands(b, a, 0.4)
        assertEquals(listOf("led 36 true 102 64 0", "led 52 true 102 64 0"), cmds)
        assertEquals(listOf("led 36 false 0 0 0", "led 52 false 0 0 0"), EvoProtocol.ledCommands(LedFrame(), b))
        assertTrue(EvoProtocol.ledCommands(b, b).isEmpty())
    }

    @Test fun `invalid readings are ignored`() {
        val h = started()
        h.raw("garbage", 1000)
        h.raw("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBN", 1000)
        assertTrue(h.events.isEmpty())
        h.raw("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR", 1200)
        assertEquals(listOf("e4"), h.sans())
    }

    @Test fun `new game resets`() {
        val h = started()
        h.play("-e2 +e4P")
        h.game.newGame()
        assertEquals(OtbPhase.SETUP, h.game.phase)
        assertTrue(h.game.moves.isEmpty())
        h.hold(400)
        assertEquals(setOf("e2", "e4"), h.game.setupDifferences)
    }
}

class OtbSessionTest {
    private class FakeBoard(override val capabilities: BoardCapabilities) : Board {
        var listener: ((String, Long) -> Unit)? = null
        val frames = mutableListOf<LedFrame>()
        override fun setPlacementListener(listener: ((String, Long) -> Unit)?) { this.listener = listener }
        override fun setLeds(frame: LedFrame) { frames.add(frame) }
    }

    @Test fun `session feeds readings and sends changed frames in the board's colours`() {
        val board = FakeBoard(BoardCapabilities("Air", LedColors.SINGLE, maxFrameRate = 5.0))
        val events = mutableListOf<OtbEvent>()
        val s = OtbSession(board, OtbGame()) { events += it }
        s.start()
        var t = 0L
        fun feed(p: String, ms: Long) { val end = t + ms; while (t < end) { board.listener!!(p, t); s.tick(t); t += 170 } }
        feed(BoardFen.START_PLACEMENT, 2000)
        assertTrue(OtbEvent.GameStarted in events)
        feed("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR", 1500)
        assertTrue(events.any { it is OtbEvent.MovePlayed })
        assertEquals(setOf(Led.RED), board.frames.last().colors.filter { it != Led.OFF }.toSet())
        assertEquals(setOf("e2", "e4"), board.frames.last().litSquares().keys)
        assertTrue(board.frames.zipWithNext().none { (a, b) -> a == b }, "only changed frames")
        s.stop()
        assertNull(board.listener)
        assertTrue(board.frames.last().lit.isEmpty())
    }

    @Test fun `boards without LEDs get no frames`() {
        val board = FakeBoard(BoardCapabilities("Plain", LedColors.NONE, 1.0))
        val s = OtbSession(board, OtbGame())
        s.start(); board.listener!!("8/8/8/8/8/8/8/8", 0); board.listener!!("8/8/8/8/8/8/8/8", 170)
        assertTrue(board.frames.isEmpty())
        assertFalse(board.capabilities.hasLeds)
    }
}
