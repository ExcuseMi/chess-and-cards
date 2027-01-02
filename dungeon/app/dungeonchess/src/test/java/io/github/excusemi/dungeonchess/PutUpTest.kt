package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

class PutUpTest {
    @Test fun theStartCanBePlayedWithCastling() { val p = PutUp(); assertNull(p.wrong); assertTrue(p.position!!.fen.contains(" w KQkq ")); assertEquals(20, p.position!!.legalMoves.size) }
    @Test fun whatChessDoesNotAllowIsNamed() {
        val p = PutUp(); p.empty(); assertEquals(PutUp.Wrong.WHITE_KING, p.wrong); p.put("e1", 'K'); assertEquals(PutUp.Wrong.BLACK_KING, p.wrong)
        p.put("e8", 'k'); assertEquals(PutUp.Wrong.OVER, p.wrong); p.put("a8", 'P'); assertEquals(PutUp.Wrong.PAWN, p.wrong); assertNull(p.position)
        p.move("a8", null); p.put("e5", 'R'); assertEquals("Black is in check, so White cannot be to move", PutUp.Wrong.CHECK, p.wrong)
        p.turn = PieceColor.BLACK; assertNull(p.wrong)
    }
    @Test fun aSecondKingTakesThePlaceOfTheFirst() { val p = PutUp(); p.put("e4", 'K'); assertEquals(1, p.board.count { it == 'K' }); assertEquals(' ', p.board[60]) }
    @Test fun mateIsNotAPositionToPlayFrom() { val p = PutUp("R5k1/5ppp/8/8/8/8/8/6K1", PieceColor.BLACK); assertEquals(PutUp.Wrong.OVER, p.wrong) }
    @Test fun piecesAreMovedTakenAndReadFromTheBoard() { val p = PutUp(); p.move("e2", "e7"); assertEquals('P', p.board[12]); assertEquals(' ', p.board[52])
        assertTrue(p.take("4k3/8/8/8/8/8/4P3/4K3")); assertEquals("4k3/8/8/8/8/8/4P3/4K3", p.placement); assertNull(p.wrong) }
    @Test fun playingOnFromItKeepsPositionSideAndCards() { val rules = Rules.parse(java.io.File("src/main/assets/rules.json").readText()); val fen = "4k3/8/8/8/8/8/4P3/4K3 b - - 0 1"
        for (m in listOf(Mode.ALLIES, Mode.CLASSIC)) { val n = NewGame(level = 1400).with(m); val p = PlayOn.parse(PlayOn.own(fen, PieceColor.BLACK, n, rules).json().toString())!!
            assertTrue(p.own); assertNull(p.missing); assertEquals(fen, p.fen); val c = p.choices(); assertEquals(1400, c.level); assertEquals(Side.BLACK, c.side); val s = p.setup(c, rules)
            assertEquals(PlayerKind.HUMAN, s.black.kind); assertEquals(PlayerKind.MAIA, s.white.kind); assertEquals(m == Mode.ALLIES, s.black.help.cards); assertFalse(s.white.help.cards); assertTrue(s.practice) }
        val q = PlayOn.own(PlayOn.own(fen, PieceColor.BLACK, NewGame().with(Mode.ALLIES), rules), NewGame(), Mode.CLASSIC, rules); assertFalse(q.setup(q.choices(), rules).black.help.cards) }
    @Test fun whoIsBetterIsToldFromWhitesSide() { val w = io.github.excusemi.evo.chesscore.ChessPosition.START; val b = w.play("e2e4")
        assertEquals(.8f, PositionActivity.whiteScore(w, Judge.Look(.8f, emptyList())), .001f); assertEquals(.2f, PositionActivity.whiteScore(b, Judge.Look(.8f, emptyList())), .001f)
        assertEquals(listOf(-2, -1, 0, 1, 2), listOf(.05f, .3f, .5f, .7f, .95f).map(PositionActivity::standing)) }
}
