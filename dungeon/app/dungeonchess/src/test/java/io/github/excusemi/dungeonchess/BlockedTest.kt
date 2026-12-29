package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** A move the own king forbids: after the try the board and the screen say who is behind it. */
class BlockedTest {
    private fun table(fen: String): Sim {
        // Help off: this is rules, so it works all the same.
        val h = Help(ThreatHelp.OFF, cards = false)
        val s = Sim(GameSetup(PlayerSetup(help = h, slot = 1), PlayerSetup(PlayerKind.HUMAN, help = h, slot = 2)), FallbackEngine(kotlin.random.Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(3000); return s
    }
    /** The same position with the colours turned round. */
    private fun turned(fen: String): String {
        val p = fen.split(' ')
        fun flip(s: String) = s.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("")
        return listOf(p[0].split('/').reversed().joinToString("/", transform = ::flip), if (p[1] == "w") "b" else "w", flip(p[2]), if (p[3] == "-") "-" else sq(p[3]), p[4], p[5]).joinToString(" ")
    }
    private fun sq(s: String) = "${s[0]}${'9' - s[1]}"
    private fun Sim.put(from: String, to: String, gone: String? = null) {
        val b = BoardFen.expand(dg.game.position.placement)!!; b[BoardFen.index(to)] = b[BoardFen.index(from)]; b[BoardFen.index(from)] = ' '; gone?.let { b[BoardFen.index(it)] = ' ' }
        board = BoardFen.compress(b)
    }
    private fun Sim.color(s: String): Int = dg.frame(LedTiming.BEAT_MS * 1000).colors[BoardFen.index(s)]
    private val all = mapOf("en" to "", "nl" to "-nl").mapValues { (_, d) ->
        File("src/main/res/values$d").listFiles()!!.filter { it.extension == "xml" }.flatMap { f -> Regex("<string name=\"(\\w+)\"[^>]*>(.*?)</string>").findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2].replace("\\'", "'") } }.toMap()
    }
    /** The sentence; every attacker in it has the dot of its light, in order. */
    private fun read(l: String, m: Msg): String {
        val t = MsgText.text(m, all.getValue(l)::get); val n = m.args.filterIsInstance<Pieces>().single().list.size
        assertEquals((0 until n).joinToString("") { Dots.of(it).take(1) }, t.filter { it in '\uE000'..'\uE0FF' })
        return t.replace(Regex("[\uE000-\uE0FF]\u00A0"), "")
    }

    /** Tries [from] to [to] for both colours; returns White's sentences. */
    private fun both(fen: String, from: String, to: String, kind: Blocked.Kind, attackers: Set<String>, gone: String? = null, check: (Sim, (String) -> String) -> Unit = { _, _ -> }): Pair<String, String> {
        var said = "" to ""
        for (black in listOf(false, true)) {
            val t: (String) -> String = { if (black) sq(it) else it }
            val s = table(if (black) turned(fen) else fen); val home = s.board
            val side = s.dg.sideToMove
            s.board = s.without(home, t(from)); s.step(800)
            assertNull("nothing on the lift", s.dg.blocked); assertTrue(attackers.none { s.color(t(it)) in Colors.ATTACKERS })
            s.put(t(from), t(to), gone?.let(t)); s.step(4000)
            val b = s.dg.blocked!!
            assertEquals(kind, b.kind); assertEquals(attackers.map(t).toSet(), b.attackers.toSet())
            for ((i, a) in b.attackers.withIndex()) assertEquals(a, Colors.attacker(i), s.color(a))
            assertEquals(Status.ILLEGAL.color, s.color(t(to))); assertEquals(Status.LIFTED.color, s.color(t(from)))
            assertEquals(b.msg, s.dg.noteFor(side, s.time))
            if (!black) said = read("en", b.msg) to read("nl", b.msg)
            check(s, t)
            s.step(20_000); assertNotNull("as long as it stands there", s.dg.blocked); for ((i, a) in b.attackers.withIndex()) assertEquals(Colors.attacker(i), s.color(a))
            s.board = s.without(home, t(from)); s.step(1000); assertNotNull("in the hand", s.dg.blocked)
            s.board = home; s.step(1500); assertNotNull("time to look", s.dg.blocked); for ((i, a) in b.attackers.withIndex()) assertEquals(Colors.attacker(i), s.color(a))
            s.step(3000); assertNull(s.dg.blocked); assertNull(s.dg.noteFor(side, s.time)); for (a in attackers) assertEquals("off again", 0, s.color(t(a)))
        }
        return said
    }
    private val knight = "4k3/8/8/8/1b6/2N5/8/4K3 w - - 0 1"
    private val rook = "4r1k1/8/8/8/8/8/4R3/4K3 w - - 0 1"

    @Test fun pinnedKnight() = assertEquals("The bishop on B4 would take your king. Your knight has to stay in between. Put your knight back." to
        "De loper op B4 zou je koning slaan. Je paard moet ertussen blijven. Zet je paard terug.",
        both(knight, "c3", "d5", Blocked.Kind.PIN, setOf("b4")) { s, t ->
            assertEquals(Colors.KING, s.color(t("e1"))); assertEquals(listOf("blocked_pin", "now_pin"), s.dg.nowLines(s.dg.sideToMove).map { it.key })
        })

    @Test fun pinnedRookMayStillGoAlongTheLine() {
        both(rook, "e2", "a2", Blocked.Kind.PIN, setOf("e8"))
        for (fen in listOf(rook, turned(rook))) {
            val s = table(fen); val w = fen == rook; val from = if (w) "e2" else "e7"; val to = if (w) "e5" else "e4"
            s.board = s.without(s.board, from); s.step(800); assertNull("it can move", s.dg.note); assertTrue(to in s.dg.game.liftedPiece!!.targetSquares)
            s.put(from, to); s.step(2000); assertEquals(1, s.dg.game.moves.size); assertNull(s.dg.blocked)
        }
        // First the wrong square, then straight to a good one: the lights go off.
        val s = table(rook); s.put("e2", "a2"); s.step(4000); assertNotNull(s.dg.blocked); s.put("e2", "e4"); s.step(1500); assertNull(s.dg.blocked); assertEquals(1, s.dg.game.moves.size)
    }

    @Test fun pinnedPieceThatTakes() { both("4r1k1/8/8/8/8/8/p3R3/4K3 w - - 0 1", "e2", "a2", Blocked.Kind.PIN, setOf("e8")) }

    @Test fun twoAttackers() {
        val two = both("3rk3/8/8/7b/8/8/8/4K3 w - - 0 1", "e1", "d1", Blocked.Kind.KING, setOf("d8", "h5"))
        assertEquals(setOf("The rook on D8 and the bishop on H5 attack that square. Your king can't go there. Put your king back."), setOf(two.first))
        assertEquals("De toren op D8 en de loper op H5 vallen dat veld aan. Daar mag je koning niet heen. Zet je koning terug.", two.second)
    }

    @Test fun kingOntoAnAttackedSquare() = assertEquals("The rook on D8 attacks that square. Your king can't go there. Put your king back." to
        "De toren op D8 valt dat veld aan. Daar mag je koning niet heen. Zet je koning terug.", both("3rk3/8/8/8/8/8/8/4K3 w - - 0 1", "e1", "d1", Blocked.Kind.KING, setOf("d8")))

    @Test fun checkNotSolved() = assertEquals("The rook on E8 still gives check. Put your knight back and save your king." to
        "De toren op E8 geeft nog schaak. Zet je paard terug en red je koning.", both("4r1k1/8/8/8/8/8/8/N3K3 w - - 0 1", "a1", "b3", Blocked.Kind.CHECK, setOf("e8")) { s, t ->
            assertEquals("the king keeps his check light", Status.CHECK.color, s.color(t("e1")))
        })

    @Test fun enPassantThatOpensALine() {
        // King and rook on the same row with both pawns between them.
        val fen = "4k3/8/8/K2pP2r/8/8/8/8 w - d6 0 1"
        for (gone in listOf("d5", null)) both(fen, "e5", "d6", Blocked.Kind.PASSANT, setOf("h5"), gone).let { assertTrue(it.first, it.first.startsWith("The rook on H5 would take")) }
    }

    @Test fun withoutAMoveOneLineAndNoLights() {
        for (fen in listOf(knight, turned(knight))) {
            val s = table(fen); val sq = if (fen == knight) "c3" else "c6"; s.board = s.without(s.board, sq); s.step(1000)
            assertEquals("no_moves", s.dg.noteFor(s.dg.sideToMove, s.time)?.key); assertNull(s.dg.blocked); assertTrue(s.dg.frame(s.time).litSquares().isEmpty())
            s.step(8000); assertNull("in the hand, not fallen over", s.dg.trouble); assertTrue(s.dg.frame(s.time).litSquares().isEmpty()); s.step(9000); assertEquals(DungeonGame.TroubleKind.KNOCKED, s.dg.trouble?.kind)
        }
    }

    @Test fun anImpossibleMoveKeepsTheGeneralLine() {
        val s = table(knight); s.put("c3", "c4"); s.step(4000); assertNull(s.dg.blocked); assertEquals("illegal", s.dg.noteFor(s.dg.sideToMove, s.time)?.key)
        s.board = s.dg.game.position.placement; s.step(1500); assertNull(s.dg.note)
        // From a square it can never reach to one the pin forbids, without going home first.
        s.put("c3", "c4"); s.step(4000); s.put("c3", "d5"); s.step(4000); assertEquals(Blocked.Kind.PIN, s.dg.blocked?.kind)
        s.put("c3", "c4"); s.step(4000); assertNull(s.dg.blocked); assertEquals("illegal", s.dg.note?.msg?.key)
    }

    @Test fun theNextLiftEndsIt() {
        val s = table(rook); val home = s.board; s.put("e2", "a2"); s.step(4000); s.board = home; s.step(800); assertNotNull(s.dg.blocked)
        s.board = s.without(home, "e1"); s.step(300); assertNull(s.dg.blocked); assertEquals(0, s.color("e8"))
    }
}
