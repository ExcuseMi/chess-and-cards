package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.Led
import io.github.excusemi.evo.chesscore.LedPalette

/** Blinking has one meaning: pick this piece up (owner 2026-12-28). All else is steady; a square without a piece never blinks. */
enum class Pattern { STEADY, BLINK }

/**
 * The one table of LED/screen statuses (DESIGN.md "Status legend"): a colour of [Meaning] and a pattern each; only Battle has colours of its own.
 * [id] names the strings status_<id> / status_<id>_info and the icon art status_<id>.
 * [onLeds] false: shown on the screen only.
 */
enum class Status(val id: String, val color: Int, val pattern: Pattern, val onLeds: Boolean = true, val icon: String? = null) {
    // Equal-looking colours differ by a step or so in the value ([Meaning.nuance]) (so a lit LED maps back to its status) and by pattern.
    LAST_MOVE("last_move", Meaning.YOURS.nuance(2), Pattern.STEADY, onLeds = false, icon = "status_last_move"),
    CHECK("check", Meaning.DANGER.led, Pattern.STEADY, icon = "status_check"),
    THREAT_RED("threat_red", Meaning.DANGER.nuance(1), Pattern.STEADY, icon = "status_threat_undefended"),
    THREAT_LOWER("threat_lower", Meaning.DANGER.nuance(7), Pattern.STEADY, icon = "status_threat_cheaper"),
    DANGER_PULSE("danger_sense", Meaning.DANGER.nuance(9), Pattern.STEADY, onLeds = false, icon = "status_danger_sense"),
    /** The whole back row, once ([LedTiming.ON_MS]): a new danger. */
    DANGER_ROW("danger_row", Meaning.DANGER.nuance(5), Pattern.STEADY, icon = "status_danger_sense"),
    GUARD("blunder_guard", Meaning.DANGER.nuance(2), Pattern.STEADY, icon = "status_blunder_guard"),
    ILLEGAL("illegal", Meaning.DANGER.nuance(3), Pattern.BLINK, icon = "status_illegal_move"),
    SETUP_MISSING("setup_missing", Meaning.HIS_MOVE.nuance(2), Pattern.STEADY, icon = "status_setup_missing"),
    SETUP_WRONG("setup_wrong", Meaning.DANGER.nuance(4), Pattern.BLINK, icon = "status_setup_wrong"),
    /** chesscore's own start signal; off here, the wave says it. */
    START("start", Meaning.GOOD.nuance(7), Pattern.STEADY),
    LIFTED("lifted", Meaning.YOURS.led, Pattern.STEADY),
    /** A piece that was captured and still has to come off. */
    TAKE("take", Meaning.YOURS.nuance(4), Pattern.BLINK),
    LEGAL("legal", Meaning.YOURS.dim(80 / 255f), Pattern.STEADY),
    BOT_MOVE("bot_move", Meaning.HIS_MOVE.led, Pattern.BLINK, icon = "status_bot_move"),
    BOT_TO("bot_to", Meaning.HIS_MOVE.nuance(1), Pattern.STEADY, icon = "status_bot_move"),
    SHIELD("shield", Meaning.GOOD.nuance(8), Pattern.STEADY, onLeds = false, icon = "status_shield"),
    HINT_PIECE("hint_piece", Meaning.GOOD.led, Pattern.BLINK, icon = "status_hint"),
    HINT_MOVE("hint_move", Meaning.GOOD.nuance(1), Pattern.STEADY, icon = "status_hint"),
    DANGER_AREA("danger_area", Meaning.A.dim(LedTiming.WAY_SOFT), Pattern.STEADY, icon = "status_danger_area"),
    ATTACKER("attacker", Meaning.A.nuance(1), Pattern.STEADY, icon = "status_danger_area"),
    /** The second and third attacker of one picture, and what each aims at: the same colour, dimmer ([Colors.attacker], [Colors.area]). */
    ATTACKER_2("attacker", Meaning.B.led, Pattern.STEADY, icon = "status_danger_area"),
    ATTACKER_3("attacker", Meaning.C.led, Pattern.STEADY, icon = "status_danger_area"),
    AREA_2("danger_area", Meaning.B.dim(LedTiming.WAY_SOFT), Pattern.STEADY, icon = "status_danger_area"),
    AREA_3("danger_area", Meaning.C.dim(LedTiming.WAY_SOFT), Pattern.STEADY, icon = "status_danger_area"),
    /** Stable Boy: a piece that still sleeps and where it can go (dimmer), each piece in its own colour ([Colors.sleeper], [Colors.wake]). */
    SLEEPER("sleeper", Meaning.A.nuance(3), Pattern.STEADY, icon = "status_hint"),
    SLEEPER_2("sleeper", Meaning.B.nuance(2), Pattern.STEADY, icon = "status_hint"),
    SLEEPER_3("sleeper", Meaning.C.nuance(2), Pattern.STEADY, icon = "status_hint"),
    WAKE("sleeper", Meaning.A.dim(0.38f), Pattern.STEADY, icon = "status_hint"),
    WAKE_2("sleeper", Meaning.B.dim(0.38f), Pattern.STEADY, icon = "status_hint"),
    WAKE_3("sleeper", Meaning.C.dim(0.38f), Pattern.STEADY, icon = "status_hint"),
    /** Three Choices: each of the moves in its own colour, start and end; the sign of its frog has the same ([Colors.door]). */
    DOOR("lifted", Meaning.A.nuance(5), Pattern.STEADY),
    DOOR_2("lifted", Meaning.B.nuance(5), Pattern.STEADY),
    DOOR_3("lifted", Meaning.C.nuance(5), Pattern.STEADY),
    /** The own king behind a pinned piece: not in check, but he would be. */
    OWN_KING("own_king", Meaning.DANGER.nuance(8), Pattern.STEADY),
    /** After the game: the king that won (green steady); [THREAT_RED] marks the one that lost. */
    REVIEW_BETTER("better", Meaning.GOOD.nuance(2), Pattern.STEADY),
    DRAW_KING("draw_king", Meaning.YOURS.nuance(3), Pattern.STEADY),
    /** Battle: what the lifted piece can take, by the chance to hit (80 % and more, 65 to 75, less). */
    FIGHT_GOOD("fight_good", 0x00D900, Pattern.STEADY),
    FIGHT_FAIR("fight_fair", 0xFFD300, Pattern.STEADY),
    FIGHT_POOR("fight_poor", 0xF90000, Pattern.STEADY),
    /** Battle, a hit: the attacker goes here. */
    FIGHT_LAND("fight_land", 0x00D800, Pattern.STEADY),
    /** Battle, a miss: this piece goes back here, in the colours of the setup. */
    BACK_WHITE("back_white", 0xFEFEFE, Pattern.STEADY),
    BACK_BLACK("back_white", 0x0012FF, Pattern.STEADY),
    /** Battle cards: a piece with armour; where a piece can come back. */
    ARMOUR("armour", 0x6B00FF, Pattern.STEADY, icon = "status_armour"),
    RAISE("raise", 0x00D700, Pattern.STEADY),
    NINE_LIVES("nine_lives", 0xFFCC00, Pattern.STEADY, icon = "status_nine_lives"),
    PORCUPINE("porcupine", 0xFF2FA0, Pattern.STEADY, icon = "status_porcupine"),
    FREEZE("freeze", 0x00C4FF, Pattern.STEADY, icon = "status_frozen"),
    /** Marching Orders: this piece can come out now and pays a gem. */
    MARCH("march", Meaning.GEM.led, Pattern.STEADY, icon = "status_hint"),
    /** Loose Pieces: yours that can be taken, and the other's that you can take. */
    LOOSE_YOURS("loose_yours", Meaning.DANGER.nuance(10), Pattern.STEADY, icon = "status_threat_undefended"),
    /** Yours, protected, but the trade costs you. */
    LOOSE_TRADE("loose_trade", Meaning.WARN.led, Pattern.STEADY, icon = "status_threat_undefended"),
    LOOSE_HIS("loose_his", Meaning.GOOD.nuance(6), Pattern.STEADY, icon = "status_hint"),
    /** True Colors: where the piece in the hand may go, from the best to the worst ([Shades]). */
    SHADE_1("true_colors", Meaning.GOOD.nuance(9), Pattern.STEADY, icon = "status_hint"),
    SHADE_2("true_colors", Meaning.LIME.led, Pattern.STEADY, icon = "status_hint"),
    SHADE_3("true_colors", Meaning.C.nuance(8), Pattern.STEADY, icon = "status_hint"),
    SHADE_4("true_colors", Meaning.WARN.nuance(4), Pattern.STEADY, icon = "status_hint"),
    SHADE_5("true_colors", Meaning.DANGER.nuance(11), Pattern.STEADY, icon = "status_hint"),
    ;

    /** The status this one is only another colour of: one chip and one line of explanation for all. */
    val same: Status get() = when (this) { ATTACKER_2, ATTACKER_3 -> ATTACKER; AREA_2, AREA_3 -> DANGER_AREA; BACK_BLACK -> BACK_WHITE; SLEEPER_2, SLEEPER_3, WAKE, WAKE_2, WAKE_3 -> SLEEPER; DOOR_2, DOOR_3 -> DOOR; SHADE_2, SHADE_3, SHADE_4, SHADE_5 -> SHADE_1; else -> this }

    /** Only in Battle. */
    val battle get() = this in setOf(FIGHT_GOOD, FIGHT_FAIR, FIGHT_POOR, FIGHT_LAND, BACK_WHITE, BACK_BLACK, ARMOUR, RAISE, NINE_LIVES, PORCUPINE, FREEZE)
    /** The help that is off in Battle, so its help page leaves them out. */
    val help get() = this in setOf(THREAT_RED, THREAT_LOWER, DANGER_ROW, GUARD, HINT_PIECE, HINT_MOVE, DANGER_AREA, SLEEPER, MARCH, LOOSE_YOURS, LOOSE_TRADE, LOOSE_HIS, SHADE_1, SHADE_2, SHADE_3, SHADE_4, SHADE_5)

    /** Dimmer than its piece: on the drawn board too. */
    val soft get() = same == DANGER_AREA || this in setOf(LEGAL, WAKE, WAKE_2, WAKE_3)

    companion object {
        fun of(m: io.github.excusemi.evo.chesscore.Mark) = when (m) { io.github.excusemi.evo.chesscore.Mark.ARMOUR -> ARMOUR; io.github.excusemi.evo.chesscore.Mark.NINE_LIVES -> NINE_LIVES; io.github.excusemi.evo.chesscore.Mark.PORCUPINE -> PORCUPINE; io.github.excusemi.evo.chesscore.Mark.FREEZE -> FREEZE }
        private val byColor = entries.associateBy { it.color }
        fun of(color: Int): Status? = byColor[color]

        /** chesscore's colours, taken from this table. */
        val palette = LedPalette(
            setupMissing = SETUP_MISSING.color, setupWrong = SETUP_WRONG.color, startSignal = START.color,
            lastMove = LAST_MOVE.color, liftSource = LIFTED.color, legalTarget = LEGAL.color, check = CHECK.color,
            illegal = ILLEGAL.color, coachThreat = THREAT_RED.color,
            winnerKing = REVIEW_BETTER.color, loserKing = CHECK.color, drawKing = DRAW_KING.color,
        )

        /** Whether [p] is lit at [now], 1 or 0, on one beat ([LedTiming]). */
        fun level(p: Pattern, now: Long): Float = when (p) {
            Pattern.STEADY -> 1f
            Pattern.BLINK -> if (LedTiming.on(now)) 1f else 0f
        }

        /** More pieces than this on a wrong square: somebody is putting up the board, and that never blinks. */
        private const val MANY = 3
        /** Applies each status's pattern to a frame of table colours; with [have], what stands on the board, an empty square stays steady whatever it says. */
        fun animate(colors: IntArray, now: Long, have: CharArray? = null): IntArray { val wrong = colors.count { it == ILLEGAL.color || it == SETUP_WRONG.color } > MANY; return IntArray(64) { i ->
            val c = colors[i]
            val s = of(c) ?: return@IntArray c
            if (!s.onLeds) return@IntArray Led.OFF
            if (have != null && have[i] == ' ' || wrong && (s == ILLEGAL || s == SETUP_WRONG)) c else if (level(s.pattern, now) == 0f) Led.OFF else c
        } }
    }
}

/** One line of the rail's "Active" panel: a status now on the board, where, and for how long. */
data class ActiveStatus(val status: Status, val squares: List<String>, val count: Int? = null, val turnsLeft: Int? = null)
