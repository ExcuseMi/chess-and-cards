package io.github.excusemi.dungeonchess.fx

/** Arena-announcer events, by the name of their sound event. */
enum class Announce(val event: String) {
    FIRST_BLOOD("first_blood"), STREAK_2("streak_2"), STREAK_3("streak_3"), STREAK_4("streak_4"), STREAK_5PLUS("streak_5plus"),
    COMEBACK("comeback"), DOMINATION("domination"),
    EVAL_BIG_DROP("eval_big_drop"), EVAL_BIG_RISE("eval_big_rise"),
    GOOD_TRADE("good_trade"), GOOD_SACRIFICE("good_sacrifice")
}

/**
 * Pure game logic for the announcer. Feed every move with [onMove]; it returns the events it triggers,
 * most important first (first blood, comeback, domination, streak).
 * - first_blood: the first capture of the game.
 * - streak_n: the same side captured on n consecutive own moves (5 and more: streak_5plus).
 * - comeback: a capture after that side lost 3+ material in a row without capturing.
 * - domination: a side's material lead reaches 10 (again after it dropped below).
 */
class AnnouncerTracker {
    private var anyCapture = false
    private val streak = IntArray(2)
    private val lostRun = IntArray(2)
    private val won = IntArray(2)
    private val dominating = BooleanArray(2)

    fun reset() { anyCapture = false; streak.fill(0); lostRun.fill(0); won.fill(0); dominating.fill(false) }

    /** [white] moved and captured material worth [captured] (0 for no capture). */
    fun onMove(white: Boolean, captured: Int): List<Announce> {
        val me = if (white) 0 else 1; val other = 1 - me
        if (captured <= 0) { streak[me] = 0; return emptyList() }
        val out = ArrayList<Announce>()
        if (!anyCapture) { anyCapture = true; out += Announce.FIRST_BLOOD }
        if (lostRun[me] >= 3) out += Announce.COMEBACK
        lostRun[me] = 0
        lostRun[other] += captured
        won[me] += captured
        for (s in 0..1) {
            val lead = won[s] - won[1 - s]
            if (lead >= 10 && !dominating[s]) { dominating[s] = true; if (s == me) out += Announce.DOMINATION }
            if (lead < 10) dominating[s] = false
        }
        streak[me]++
        when (streak[me]) {
            1 -> {}
            2 -> out += Announce.STREAK_2
            3 -> out += Announce.STREAK_3
            4 -> out += Announce.STREAK_4
            else -> out += Announce.STREAK_5PLUS
        }
        return out
    }
}
