package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import java.io.File

/**
 * Playing on from a moment of a recorded game (REPLAY.md, point 4): the position [fen] after [plies] half moves and what was kept of that moment
 * ([DungeonGame.saveState]; null: nothing). It only reads the old game. [me]: the side of the player whose page it was; he is player 1 in the choices.
 */
class PlayOn(val old: GameSetup, val fen: String, val plies: Int, val state: JSONObject?, val me: PieceColor, /** Put up by himself, not from a game. */ val own: Boolean = false) {
    private fun was(c: PieceColor) = old[c == PieceColor.WHITE]
    private fun person(c: PieceColor) = was(c).kind == PlayerKind.HUMAN

    /** As it was in that game; the opponent, the sides and the players can be changed from here. */
    fun choices(): NewGame { val a = was(me); val b = was(me.opposite); val cards = old.mode == Mode.ALLIES
        return NewGame(two = old.twoHumans, name1 = a.name, who1 = a.who, name2 = if (old.twoHumans) b.name else "", who2 = if (old.twoHumans) b.who else "", side = if (me == PieceColor.WHITE) Side.WHITE else Side.BLACK,
            level = if (old.twoHumans) GameSetup.ELO_MIN else b.elo, help = if (cards) HelpChoice.ALLIES else HelpChoice.NONE, clock = old.clock, clockMinutes = old.minutes(me == PieceColor.WHITE), clockOther = if (old.clockBlack == 0) 0 else old.minutes(me != PieceColor.WHITE), clockBonus = old.clockBonus, blackSeat = old.blackSeat, board = old.board, botSpeed = old.botSpeed, bar = a.help.eval,
            amount1 = if (a.help.cards || !old.twoHumans) Amount.ON else Amount.NONE, amount2 = if (b.help.cards || !old.twoHumans) Amount.ON else Amount.NONE) }

    /** Who sits there with these choices: the same animal as in that game while the level is the same, also one that left the list since. */
    fun boss(n: NewGame): Boss = old.boss?.takeIf { n.level == bot?.elo } ?: Boss.of(n.level)
    private val bot get() = PieceColor.entries.firstOrNull { !person(it) }?.let(::was)

    private fun white(n: NewGame) = n.side != Side.BLACK
    private fun sideOf(n: NewGame, player: Int) = if ((player == 1) == white(n)) PieceColor.WHITE else PieceColor.BLACK

    /**
     * Whose hand, gems, clock and cards on the table come to each player: his own, on whatever side he was. Somebody who was not in that game takes over
     * those of the place he sits down in. No entry: he had none, so he begins as in a new game.
     */
    fun hands(n: NewGame): Map<PieceColor, PieceColor> {
        val out = HashMap<PieceColor, PieceColor>(); val seat = mapOf(1 to me, 2 to me.opposite)
        for (k in if (n.two) 1..2 else 1..1) { val who = if (k == 1) n.who1 else n.who2
            (if (who.isEmpty()) seat.getValue(k).takeIf { person(it) && was(it).who.isEmpty() } else PieceColor.entries.firstOrNull { person(it) && was(it).who == who })?.let { out[sideOf(n, k)] = it } }
        for (k in if (n.two) 1..2 else 1..1) { val c = sideOf(n, k); if (c in out) continue
            listOf(seat.getValue(k), c).firstOrNull { person(it) && it !in out.values }?.let { out[c] = it } }
        return out
    }

    /** The practice game for these choices. */
    fun setup(n: NewGame, rules: Rules): GameSetup {
        val s = n.copy(side = if (white(n)) Side.WHITE else Side.BLACK).build(rules); val from = hands(n)
        fun one(c: PieceColor): PlayerSetup { val p = s[c == PieceColor.WHITE]; val w = from[c]?.let(::was) ?: return p; val o = w.help
            // His cards keep the rules they had: how many, how often, how many gems.
            return if (p.kind != PlayerKind.HUMAN || old.mode != Mode.ALLIES) p else p.copy(help = (if (o.cards) rules.allies(Amount.ON).withCardsOf(o) else rules.allies(Amount.NONE)).copy(eval = p.help.eval), versions = w.versions) }
        return s.copy(white = one(PieceColor.WHITE), black = one(PieceColor.BLACK), practice = true, random = false)
            .let { if (n.two || boss(n) != old.boss || n.level != bot?.elo) it else it.copy(foe = old.foe, first = old.first) }.capped()
    }

    /** For [DungeonGame.restore]: the moment as it was kept, each hand with its player, and without what belonged to that one try of the turn. */
    fun start(n: NewGame): JSONObject {
        val o = JSONObject((state ?: JSONObject()).toString()).put("plies", plies); val from = hands(n); val same = from.all { (a, b) -> a == b }
        // A move that was half made, and what opened in this turn. How a new move is answered is thought out again.
        for (k in listOf("level", "tookBack", "tail", "guard", "promotion", "swap", "expected", "landing", "moveCard", "fight", "back", "doors", "hints", "question", "plays")) o.remove(k)
        if (!same || n.two || n.level != bot?.elo) for (k in listOf("spied", "spiedPly", "kept")) o.remove(k)
        if (!same) for (k in listOf("book_want", "book_line", "luck", "offers")) o.remove(k)
        val prey = o.optJSONObject("prey"); if (!same) o.remove("prey")
        if (state == null) return o.also { x -> for (c in PieceColor.entries) x.put(c.name, JSONObject().put("fresh", true)) }
        for (c in PieceColor.entries) {
            val src = from[c]; val here = state.optJSONObject(c.name) ?: JSONObject()
            val b = JSONObject((src?.let { state.optJSONObject(it.name) } ?: JSONObject().put("fresh", true)).toString())
            // The clock goes with the player; whoever comes new gets the one that is left.
            (if (src != null) src else listOf(c, c.opposite).first { it !in from.values })?.let { state.optJSONObject(it.name) }?.takeIf { it.has("clock") }?.let { b.put("clock", it.optLong("clock")) }
            if (here.has("taken")) b.put("taken", here.optString("taken")) else b.remove("taken")
            // These hang on the pieces of one colour, or on this one turn.
            b.remove("ball"); b.remove("scales")
            if (src != c) { b.remove("mission"); b.remove("marched"); if (prey != null && prey.optString("side") == src?.name) b.put("fox", prey.optInt("ply")) }
            o.put(c.name, b)
        }
        return o
    }

    /** What has to begin anew because the recording does not have it, as the end of a string name; null: it has everything. */
    val missing: String? get() { if (state != null || own) return null; val cards = old.mode == Mode.ALLIES; return if (cards && old.clock) "both" else if (cards) "cards" else if (old.clock) "clock" else null }

    fun json(): JSONObject = JSONObject().put("setup", old.toJson()).put("fen", fen).put("plies", plies).put("me", me.name).put("own", own).apply { state?.let { put("state", it) } }

    companion object {
        fun parse(text: String?): PlayOn? = runCatching { val o = JSONObject(text!!); PlayOn(GameSetup.parse(o.getJSONObject("setup").toString()), o.getString("fen"), o.getInt("plies"), o.optJSONObject("state"), PieceColor.valueOf(o.getString("me")), o.optBoolean("own")) }.getOrNull()
        /** A position of his own: with the opponent and the kind of game he chose last; he plays the side [me]. */
        fun own(fen: String, me: PieceColor, n: NewGame, rules: Rules): PlayOn = PlayOn(n.offered(rules).let { if (it.battle) it.with(Mode.ALLIES) else it }.copy(freestyle = false, two = false, side = if (me == PieceColor.WHITE) Side.WHITE else Side.BLACK).build(rules), fen, 0, null, me, own = true)
        /** The same position with cards or without. */
        fun own(p: PlayOn, n: NewGame, m: Mode, rules: Rules): PlayOn = PlayOn(n.with(m).copy(side = if (p.me == PieceColor.WHITE) Side.WHITE else Side.BLACK, two = false).build(rules), p.fen, 0, null, p.me, own = true)

        /** Position [n] of [r] can be played on: a game with chess rules only, and not over there. */
        fun can(r: Replay, n: Int): Boolean = !r.setup.battle && r.positions.getOrNull(n)?.let { p -> p.legalMoves.isNotEmpty() && (n < r.last || r.reason !in OVER) } == true
        /** The position itself ended the game, or there is no time left; after giving up, a draw that was agreed or a game that was left the pieces can still move. */
        private val OVER = setOf(Ev.CHECKMATE, Ev.STALEMATE, Ev.DRAW_MATERIAL, Ev.DRAW_REPETITION, Ev.DRAW_50, Ev.TIMEOUT)

        /** From position [n] of game [r] with the [lines] of its tape. */
        fun of(r: Replay, lines: List<JSONObject>, n: Int, me: PieceColor): PlayOn { val fen = r.positions[n].fen; return PlayOn(r.setupAt(n), fen, r.from + n, moment(r, lines, n), me) }
        fun open(dir: File, r: Replay, n: Int, me: PieceColor): PlayOn = of(r, runCatching { Tape.read(dir, r.info.getString("id")) }.getOrDefault(emptyList()), n, me)
        /** Practice game [id] from its own beginning once more, with the moment it began with. */
        fun again(dir: File, id: String): PlayOn? { val r = Replay.open(dir, id) ?: return null; val me = if (r.setup.white.kind == PlayerKind.HUMAN && (!r.setup.twoHumans || r.setup.white.slot == 1)) PieceColor.WHITE else PieceColor.BLACK; return open(dir, r, 0, me) }

        /** What was kept of position [n] the last time the game was there, before a card was played in it. */
        internal fun moment(r: Replay, lines: List<JSONObject>, n: Int): JSONObject? {
            val ply = r.from + n; var found: JSONObject? = null; var here = false; var played = false; var near: Pair<Int, JSONObject>? = null
            for (l in lines) when (l.optString("k")) {
                "state" -> { val s = l.optJSONObject("state") ?: continue; if (s.has("tail")) continue; val k = s.optInt("plies"); val fen = r.positions.getOrNull(k - r.from)?.fen
                    if (k != ply || l.optString("fen") != fen) { here = false; if (k in ply - 2 until ply && l.optString("fen") == fen) near = k to s; continue }
                    if (!here) { here = true; played = false; found = s } else if (!played) found = s }
                "ev" -> if (here && l.optString("id") in setOf(Ev.CARD_PLAY, Ev.CARD_SWAP)) played = true
            }
            return found ?: near?.let { (k, s) -> later(s, k, r, n) }
        }
        /** Two moves that were made on the board as one: the moment before them, with those moves counted. */
        private fun later(s: JSONObject, k: Int, r: Replay, n: Int): JSONObject = JSONObject(s.toString()).also { o ->
            for (i in k - r.from until n) o.optJSONObject(r.positions[i].sideToMove.name)?.let { b -> b.put("moves", b.optInt("moves") + 1); for (x in listOf("burnt", "gemmed", "pouched", "foxEnd", "regrow", "burntAt")) if (b.has(x)) b.put(x, b.optInt(x) - 1); b.optJSONObject("runs")?.let { l -> for (x in l.keys().asSequence().toList()) l.put(x, l.optInt(x) - 1) } }
            for (c in PieceColor.entries) o.optJSONObject(c.name)?.remove("taken"); o.remove("prey") }
    }
}
