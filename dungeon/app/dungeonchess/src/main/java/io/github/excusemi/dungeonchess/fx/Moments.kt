package io.github.excusemi.dungeonchess.fx

import io.github.excusemi.dungeonchess.Ev
import io.github.excusemi.dungeonchess.GameEvent

/**
 * One moment per move. Everything a move causes is collected here; when it is judged (or after [WINDOW_MS]) the event that
 * fits best leads: its clip, banner and line start together and the other events of that move stay silent. Only the
 * touch of the pieces (lift, put down, the knock of a capture) sounds at once. Pure logic, times in ms.
 */
class Moments(val every: Int = 5) {
    private var ply = 0
    private var openedAt = 0L
    private var best: GameEvent? = null
    private var judged = false
    private var led = false
    private var ledAt = Long.MIN_VALUE / 2
    private var lastLinePly = -1000
    /** A throw or a question is on: no moments, nothing is kept for later. */
    var busy = false
    var open = false
        private set

    /** A move was made. */
    fun begin(now: Long) { ply++; open = true; openedAt = now; best = null; judged = false; led = false }

    /** Everything known about the move, the engine's verdict too. */
    fun judged() { judged = true }

    /** True when [e] belongs to the open move: it leads later or stays silent, nobody else has to react to it. */
    fun offer(e: GameEvent): Boolean {
        if (!open || e.id in TOUCH) return false
        if (rank(e.id) > (best?.let { rank(it.id) } ?: 0)) best = e
        return true
    }

    fun due(now: Long) = open && (judged || now - openedAt >= WINDOW_MS)

    /** Ends the collecting; the one event to show, or null. */
    fun close(now: Long): GameEvent? { open = false; return best.also { best = null }?.takeIf { !busy }?.also { led = true; ledAt = now } }

    /** The engine's verdict came after the window: only when the move had no moment yet. */
    fun late(now: Long): Boolean { if (open || led || busy) return false; led = true; ledAt = now; return true }

    /** Something bigger (the end, the guard) takes over: nothing of this move is shown any more. */
    fun cancel() { open = false; best = null; led = true }

    /** Handouts and missions keep quiet while a moment is on. */
    fun quiet(now: Long) = open || now - ledAt < 2500

    /** The Rat King says something at most once in [every] moves. */
    fun maySpeak(): Boolean {
        if (ply - lastLinePly < every * 2) return false
        lastLinePly = ply; return true
    }

    companion object {
        /** So long the engine may take before a move's moment goes on without it. */
        const val WINDOW_MS = 700L
        /** The piece in the hand: heard at once, whatever else happens. */
        val TOUCH = setOf(Ev.PLACE, Ev.TURN_CHANGE, Ev.CLOCK_SWITCH)
        /** The engine's reactions to a move. */
        val VERDICTS = setOf(Ev.EVAL_BIG_DROP, Ev.BLUNDER, Ev.EVAL_SOFT_DROP, Ev.EVAL_BIG_RISE, Ev.GOOD_MOVE, Ev.GOOD_TRADE, Ev.GOOD_SACRIFICE, Ev.COMEBACK)
        /** What fits a move best, highest first. Not in the list: silent. */
        private val RANK = listOf(
            Ev.PROMOTION_QUEEN, "underpromotion_knight", "underpromotion_rook", "underpromotion_bishop", Ev.UNDERPROMOTION, Ev.EVAL_BIG_DROP, Ev.BLUNDER,
            Ev.GOOD_SACRIFICE, Ev.BRILLIANT, "capture_queen", Ev.EN_PASSANT, Ev.DOUBLE_CHECK, Ev.DISCOVERED_CHECK, Ev.CASTLE_LONG, Ev.CASTLE_SHORT,
            Ev.COMEBACK, Ev.EVAL_BIG_RISE, "capture_rook", Ev.CHECK, "streak_5plus", "streak_4", Ev.DOMINATION, Ev.FIRST_BLOOD, Ev.GOOD_TRADE, Ev.MISSION_DONE,
            "streak_3", Ev.EVAL_SOFT_DROP, Ev.THREAT_FOUND_SELF, "streak_2", "capture_bishop", "capture_knight", Ev.PAWN_ON_7TH, Ev.KING_WALK, Ev.MISSION_FAILED, Ev.GOOD_MOVE,
            Ev.CHECK_ESCAPE, "capture_pawn", Ev.CASTLE_LOST_RIGHTS, Ev.QUICK_MOVE,
        ).reversed().withIndex().associate { it.value to it.index + 1 }
        fun rank(id: String) = RANK[id] ?: 0

        /** The sounds that fit [id], best first: the next one when there is no such sound. */
        fun sounds(id: String, attacker: String?): List<String> = when (id) {
            Ev.EVAL_BIG_DROP -> listOf(id, Ev.BLUNDER)
            Ev.BLUNDER -> listOf(id, Ev.EVAL_BIG_DROP)
            Ev.GOOD_SACRIFICE -> listOf(id, Ev.CAPTURE_SACRIFICE, Ev.BRILLIANT, Ev.EVAL_BIG_RISE, Ev.GOOD_MOVE)
            Ev.GOOD_TRADE -> listOf(id, Ev.CAPTURE_TRADE, Ev.GOOD_MOVE)
            Ev.EVAL_BIG_RISE -> listOf(id, Ev.GOOD_MOVE, Ev.BRILLIANT)
            Ev.DOUBLE_CHECK, Ev.DISCOVERED_CHECK -> listOf(id, Ev.CHECK)
            Ev.CASTLE_LONG -> listOf(id, Ev.CASTLE_SHORT)
            Ev.CASTLE_SHORT -> listOf(id, Ev.CASTLE_LONG)
            Ev.FIRST_BLOOD -> listOf(id) + listOfNotNull(attacker?.let { "attack_$it" })
            else -> if (id.startsWith("underpromotion_")) listOf(id, Ev.UNDERPROMOTION)
                else if (id.startsWith("capture_")) listOfNotNull(id, attacker?.let { "attack_$it" }) else listOf(id)
        }
    }
}
