package io.github.excusemi.dungeonchess.fx.sound

import io.github.excusemi.dungeonchess.BuildConfig
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Every sound event, by its file name in sounds/dungeon-default/pack.
 * The views play these; the active [SoundSet] decides what they sound like.
 */
enum class Sfx(val event: String) {
    BOARD_CONNECTED("board_connected"),
    BOARD_LOST("board_lost"),
    SETUP_START("setup_start"),
    SETUP_PROGRESS("setup_progress"),
    SETUP_DONE("setup_done"),
    ORIENTATION_FLIP("orientation_flip"),
    PIECE_KNOCKED("piece_knocked"),
    SENSOR_GLITCH("sensor_glitch"),
    CUSTOM_POSITION("custom_position"),
    LIFT_PAWN("lift_pawn"),
    LIFT_KNIGHT("lift_knight"),
    LIFT_BISHOP("lift_bishop"),
    LIFT_ROOK("lift_rook"),
    LIFT_QUEEN("lift_queen"),
    LIFT_KING("lift_king"),
    PLACE("place"),
    MOVE_QUIET("move_quiet"),
    ATTACK_PAWN("attack_pawn"),
    ATTACK_KNIGHT("attack_knight"),
    ATTACK_BISHOP("attack_bishop"),
    ATTACK_ROOK("attack_rook"),
    ATTACK_QUEEN("attack_queen"),
    ATTACK_KING("attack_king"),
    CAPTURE_PAWN("capture_pawn"),
    CAPTURE_KNIGHT("capture_knight"),
    CAPTURE_BISHOP("capture_bishop"),
    CAPTURE_ROOK("capture_rook"),
    CAPTURE_QUEEN("capture_queen"),
    CAPTURE_KING("capture_king"),
    CAPTURE_TRADE("capture_trade"),
    CAPTURE_FREE("capture_free"),
    CAPTURE_SACRIFICE("capture_sacrifice"),
    FIRST_BLOOD("first_blood"),
    STREAK_2("streak_2"),
    STREAK_3("streak_3"),
    STREAK_4("streak_4"),
    STREAK_5PLUS("streak_5plus"),
    CASTLE_SHORT("castle_short"),
    CASTLE_LONG("castle_long"),
    CASTLE_LOST_RIGHTS("castle_lost_rights"),
    EN_PASSANT("en_passant"),
    DOUBLE_PAWN_PUSH("double_pawn_push"),
    PROMOTION_QUEEN("promotion_queen"),
    UNDERPROMOTION("underpromotion"),
    PAWN_ON_7TH("pawn_on_7th"),
    CHECK("check"),
    DOUBLE_CHECK("double_check"),
    DISCOVERED_CHECK("discovered_check"),
    CHECK_ESCAPE("check_escape"),
    KING_WALK("king_walk"),
    ILLEGAL_MOVE("illegal_move"),
    ILLEGAL_IN_CHECK("illegal_in_check"),
    TAKEBACK("takeback"),
    WRONG_BOT_MOVE("wrong_bot_move"),
    LONG_THINK("long_think"),
    QUICK_MOVE("quick_move"),
    THREAT_SENSE("threat_sense"),
    THREAT_FOUND_SELF("threat_found_self"),
    HANGING_PIECE("hanging_piece"),
    FORK("fork"),
    PIN("pin"),
    SKEWER("skewer"),
    DISCOVERED_ATTACK("discovered_attack"),
    BACK_RANK("back_rank"),
    TRAPPED_PIECE("trapped_piece"),
    BLUNDER("blunder"),
    EVAL_BIG_DROP("eval_big_drop"),
    EVAL_BIG_RISE("eval_big_rise"),
    GOOD_MOVE("good_move"),
    BRILLIANT("brilliant"),
    MISSED_WIN("missed_win"),
    COMEBACK("comeback"),
    DOMINATION("domination"),
    BLUNDER_GUARD_FIRE("blunder_guard_fire"),
    BLUNDER_GUARD_IGNORED("blunder_guard_ignored"),
    CHECKMATE_WIN("checkmate_win"),
    CHECKMATE_LOSE("checkmate_lose"),
    SMOTHERED_MATE("smothered_mate"),
    MATE_WITH_PAWN("mate_with_pawn"),
    BACK_RANK_MATE("back_rank_mate"),
    MATE_WITH_KNIGHT("mate_with_knight"),
    STALEMATE("stalemate"),
    DRAW_REPETITION("draw_repetition"),
    DRAW_50("draw_50"),
    DRAW_MATERIAL("draw_material"),
    DRAW_AGREED("draw_agreed"),
    RESIGN("resign"),
    TIMEOUT("timeout"),
    GAME_REVIEW("game_review"),
    REMATCH("rematch"),
    CLOCK_START("clock_start"),
    CLOCK_SWITCH("clock_switch"),
    LOW_TIME_30S("low_time_30s"),
    LOW_TIME_10S("low_time_10s"),
    INCREMENT("increment"),
    DECK_SHUFFLE("deck_shuffle"),
    DEAL("deal"),
    CARD_DRAW("card_draw"),
    CARD_DRAW_RARE("card_draw_rare"),
    CARD_DRAW_EPIC("card_draw_epic"),
    CARD_HOVER("card_hover"),
    CARD_DRAG("card_drag"),
    CARD_PLAY("card_play"),
    CARD_CANCEL("card_cancel"),
    CARD_BLOCKED("card_blocked"),
    CARD_EFFECT_SEER("card_effect_seer"),
    CARD_EFFECT_DANGER_SENSE("card_effect_danger_sense"),
    CARD_EFFECT_ADVISOR("card_effect_advisor"),
    CARD_EFFECT_SHIELD("card_effect_shield"),
    CARD_EFFECT_HOURGLASS("card_effect_hourglass"),
    CARD_EFFECT_TIME_TRAVELLER("card_effect_time_traveller"),
    HAND_FULL("hand_full"),
    CARD_EARNED_MISSION("card_earned_mission"),
    CARD_EARNED_FOUND("card_earned_found"),
    THINK_FIRST_HIT("think_first_hit"),
    OPPONENT_CARD_PLAY("opponent_card_play"),
    DICE_PICKUP("dice_pickup"),
    DICE_DRAG("dice_drag"),
    DICE_THROW("dice_throw"),
    DICE_TOO_WEAK("dice_too_weak"),
    DICE_BOUNCE("dice_bounce"),
    DICE_TUMBLE("dice_tumble"),
    DICE_LAND("dice_land"),
    ROLL_LOW("roll_low"),
    ROLL_MID("roll_mid"),
    ROLL_HIGH("roll_high"),
    CRIT("crit"),
    FUMBLE("fumble"),
    MISSION_SHOWN("mission_shown"),
    MISSION_PROGRESS("mission_progress"),
    MISSION_DONE("mission_done"),
    MISSION_FAILED("mission_failed"),
    BOT_THINKING("bot_thinking"),
    BOT_MOVE_SHOWN("bot_move_shown"),
    BOT_MOVE_DONE("bot_move_done"),
    BOT_CARD_PLAY("bot_card_play"),
    BOT_TAUNT("bot_taunt"),
    BOT_PRAISE("bot_praise"),
    BOT_LEVEL_CHANGE("bot_level_change"),
    APP_START("app_start"),
    MENU_SELECT("menu_select"),
    MENU_BACK("menu_back"),
    TOGGLE("toggle"),
    UPDATE_AVAILABLE("update_available"),
    ACHIEVEMENT("achievement"),
    BADGE("badge"),
    IDLE_ATTRACT("idle_attract"),
    FX_DING("fx_ding"),
    FX_CRACK("fx_crack"),
    FX_CLANG("fx_clang"),
    FX_SHATTER("fx_shatter"),
    FX_SHATTER_BIG("fx_shatter_big"),
    FX_WHOOSH("fx_whoosh"),
    FX_SLASH("fx_slash"),
    FX_SPARKLE("fx_sparkle"),
    FX_SINK("fx_sink"),
    FX_CARD_FLIP("fx_card_flip"),
    FX_CARD_BURN("fx_card_burn"),
    FX_DRUM("fx_drum"),
    FX_TICK("fx_tick"),
    // BUILD-SPEC 6: new ids, each falls back to an older sound until the default set has a file.
    MANA_GAIN("mana_gain"), MANA_SPEND("mana_spend"), QUESTION_OPEN("question_open"), QUESTION_WRONG("question_wrong"),
    HANDOUT("handout"), EVAL_SOFT_DROP("eval_soft_drop"), TURN_CHANGE("turn_change"),
    // From the built-in set (SOUND-DIRECTION 6): looped beds (off by default) and the three underpromotions.
    AMBIENT_LOOP("ambient_loop"), DM_BED("dm_bed"), UNDERPROMOTION_KNIGHT("underpromotion_knight"), UNDERPROMOTION_ROOK("underpromotion_rook"),
    UNDERPROMOTION_BISHOP("underpromotion_bishop");

    companion object {
        /** The cards of 0.4 and the free throws borrow existing sounds. */
        private val SAME = mapOf("card_effect_free_lunch" to "card_effect_seer", "card_effect_stable_boy" to "card_effect_advisor",
            "card_effect_pitchfork" to "card_effect_danger_sense", "card_effect_moat" to "card_effect_shield",
            "card_effect_armour" to "card_effect_shield", "card_effect_haste" to "card_effect_hourglass", "card_effect_resurrect" to "card_effect_seer", "card_effect_lucky_throw" to "card_effect_advisor", "card_effect_second_chance" to "card_effect_time_traveller", "card_effect_treasure_chest" to "card_effect_seer",
            // 0.7: the cards of Battle.
            "card_effect_tracker" to "card_effect_seer", "card_effect_second_opinion" to "card_effect_danger_sense", "card_effect_nine_lives" to "card_effect_shield", "card_effect_wolverine" to "card_effect_danger_sense", "card_effect_ram" to "card_effect_danger_sense", "card_effect_hawk" to "card_effect_seer", "card_effect_bunny_hop" to "card_effect_hourglass", "card_effect_spear" to "card_effect_danger_sense", "card_effect_bodyguard" to "card_effect_shield", "card_effect_rescue" to "card_effect_shield", "card_effect_pegasus" to "card_effect_hourglass", "card_effect_porcupine" to "card_effect_shield", "card_effect_freeze" to "card_effect_time_traveller", "card_effect_teleport" to "card_effect_time_traveller", "card_effect_duel" to "card_effect_danger_sense",
            // 0.6.2: until the animals have their own recordings.
            "card_effect_ambush" to "card_effect_seer", "ambush_spring" to "card_effect_danger_sense", "card_effect_spy" to "card_effect_danger_sense", "card_effect_three_doors" to "card_effect_seer", "card_effect_marching_orders" to "card_effect_advisor",
            "card_effect_crystal_ball" to "card_effect_time_traveller", "card_effect_fire_dragon" to "card_effect_danger_sense", "card_effect_double_or_nothing" to "card_effect_hourglass", "march_gem" to "mana_gain", "payday_gem" to "mana_gain", "card_effect_payday" to "card_effect_seer", "card_effect_loose_pieces" to "card_effect_seer", "card_effect_true_colors" to "card_effect_seer", "card_effect_pick_a_card" to "card_draw", "card_effect_bigger_pouch" to "mana_gain", "card_effect_upgrade" to "card_effect_danger_sense", "loot_roll" to "handout", "loot" to "mana_gain")
        fun of(event: String) = (SAME[event] ?: event).let { e -> entries.find { it.event == e } }
        val FALLBACK = mapOf("mana_gain" to "fx_ding", "mana_spend" to "fx_shatter", "question_open" to "threat_sense", "question_wrong" to "card_blocked",
            "handout" to "card_draw", "eval_soft_drop" to "fx_sink", "turn_change" to "fx_tick")
    }
}

/** A source of sounds for the named events: mono at [Synth.RATE] Hz, or null if it has none (yet). */
interface SoundSet {
    val id: String
    /** The sound that comes next for [event]; asking again gives the same one until it was heard. */
    fun sample(event: String): Pcm?
    fun has(event: String): Boolean = sample(event) != null
}

/** The default set: everything synthesized at runtime. Has every event. */
object SynthSet : SoundSet {
    override val id = "synth"
    private val cache = ConcurrentHashMap<String, Pcm>()
    private fun c(key: String, make: () -> FloatArray) = cache.getOrPut(key) { Pcm(make()) }

    override fun sample(event: String): Pcm? {
        val s = Sfx.of(event) ?: return null
        return when (s) {
            Sfx.BOARD_CONNECTED -> c("board_connected") { Synth.revealRare() }
            Sfx.BOARD_LOST -> c("board_lost") { Synth.scale(Synth.uhOh(), 0.6f) }
            Sfx.SETUP_START -> c("setup_start") { Synth.mix(Synth.drum(70.0, 40.0, 0.12) to 0, Synth.ding() to 60, gains = floatArrayOf(0.8f, 0.4f)) }
            Sfx.SETUP_PROGRESS -> c("setup_progress") { Synth.tick(0) }
            Sfx.SETUP_DONE -> c("setup_done") { Synth.chord() }
            Sfx.ORIENTATION_FLIP -> c("orientation_flip") { Synth.whoosh() }
            Sfx.PIECE_KNOCKED -> c("piece_knocked") { Synth.scale(Synth.bonk(), 0.6f) }
            Sfx.SENSOR_GLITCH -> c("sensor_glitch") { Synth.scale(Synth.tick(0), 0.1f) }
            Sfx.CUSTOM_POSITION -> c("custom_position") { Synth.scale(Synth.ding(), 0.6f) }
            Sfx.LIFT_PAWN -> c("lift_pawn") { Synth.hup() }
            Sfx.LIFT_KNIGHT -> c("lift_knight") { Synth.clipClop() }
            Sfx.LIFT_BISHOP -> c("lift_bishop") { Synth.bell() }
            Sfx.LIFT_ROOK -> c("lift_rook") { Synth.creak() }
            Sfx.LIFT_QUEEN -> c("lift_queen") { Synth.chime() }
            Sfx.LIFT_KING -> c("lift_king") { Synth.fanfare() }
            Sfx.PLACE -> c("place") { Synth.plop() }
            Sfx.MOVE_QUIET -> c("move_quiet") { Synth.scale(Synth.plop(), 0.5f) }
            Sfx.ATTACK_PAWN -> c("attack_pawn") { Synth.mix(Synth.hup() to 0, Synth.whoosh(0.16, 1500.0, 5000.0) to 60, gains = floatArrayOf(0.6f, 1f)) }
            Sfx.ATTACK_KNIGHT -> c("attack_knight") { Synth.mix(Synth.clipClop() to 0, Synth.whoosh(0.16, 1500.0, 5000.0) to 120, gains = floatArrayOf(0.5f, 1f)) }
            Sfx.ATTACK_BISHOP -> c("attack_bishop") { Synth.mix(Synth.whoosh(0.2, 1200.0, 5500.0) to 0, Synth.ding() to 0, gains = floatArrayOf(1f, 0.25f)) }
            Sfx.ATTACK_ROOK -> c("attack_rook") { Synth.mix(Synth.whoosh(0.22, 500.0, 2500.0) to 0, Synth.thud() to 100) }
            Sfx.ATTACK_QUEEN -> c("attack_queen") { Synth.mix(Synth.whoosh(0.25, 1000.0, 6000.0) to 0, Synth.chime() to 0, gains = floatArrayOf(1f, 0.35f)) }
            Sfx.ATTACK_KING -> c("attack_king") { Synth.mix(Synth.whoosh(0.25, 700.0, 4000.0) to 0, Synth.drum(65.0, 35.0, 0.2) to 80) }
            Sfx.CAPTURE_PAWN -> c("capture_pawn") { Synth.mix(Synth.clang() to 0, Synth.bubbles() to 150, gains = floatArrayOf(0.4f, 1f)) }
            Sfx.CAPTURE_KNIGHT -> c("capture_knight") { Synth.mix(Synth.clang() to 0, Synth.shatter(1, 1) to 20, gains = floatArrayOf(0.6f, 1f)) }
            Sfx.CAPTURE_BISHOP -> c("capture_bishop") { Synth.mix(Synth.clang() to 0, Synth.shatter(3, 2) to 20, gains = floatArrayOf(0.6f, 1f)) }
            Sfx.CAPTURE_ROOK -> c("capture_rook") { Synth.mix(Synth.clang() to 0, Synth.shatter(2, 5) to 20, Synth.thud() to 60) }
            Sfx.CAPTURE_QUEEN -> c("capture_queen") { Synth.mix(Synth.clang() to 0, Synth.shatter(2, 5) to 20, Synth.chime() to 400, Synth.drum(55.0, 30.0, 0.25) to 0) }
            Sfx.CAPTURE_KING -> c("capture_king") { Synth.mix(Synth.clang() to 0, Synth.shatter(2, 5) to 20, Synth.fanfare() to 350) }
            Sfx.CAPTURE_TRADE -> c("capture_trade") { Synth.mix(Synth.clang() to 0, Synth.clang() to 180, gains = floatArrayOf(0.8f, 0.6f)) }
            Sfx.CAPTURE_FREE -> c("capture_free") { Synth.mix(Synth.plop() to 0, Synth.sparkle() to 60, gains = floatArrayOf(1f, 0.5f)) }
            Sfx.CAPTURE_SACRIFICE -> c("capture_sacrifice") { Synth.mix(Synth.drum(55.0, 30.0, 0.3) to 0, Synth.chime() to 150) }
            Sfx.FIRST_BLOOD -> c("first_blood") { Synth.mix(Synth.drum(60.0, 30.0, 0.3) to 0, Synth.clang() to 0, Synth.sting(0) to 120) }
            Sfx.STREAK_2 -> c("streak_2") { Synth.mix(Synth.drum(70.0, 40.0, 0.15) to 0, Synth.sting(1) to 60) }
            Sfx.STREAK_3 -> c("streak_3") { Synth.mix(Synth.drum(70.0, 40.0, 0.15) to 0, Synth.sting(2) to 60) }
            Sfx.STREAK_4 -> c("streak_4") { Synth.mix(Synth.drum(70.0, 40.0, 0.15) to 0, Synth.sting(3) to 60, Synth.sparkle() to 300) }
            Sfx.STREAK_5PLUS -> c("streak_5plus") { Synth.mix(Synth.drum(60.0, 30.0, 0.3) to 0, Synth.sting(4) to 60, Synth.chord() to 400, Synth.sparkle() to 400) }
            Sfx.CASTLE_SHORT -> c("castle_short") { Synth.mix(Synth.creak() to 0, Synth.thud() to 500, Synth.plop() to 650) }
            Sfx.CASTLE_LONG -> c("castle_long") { Synth.mix(Synth.creak() to 0, Synth.creak() to 350, Synth.thud() to 900, Synth.plop() to 1050) }
            Sfx.CASTLE_LOST_RIGHTS -> c("castle_lost_rights") { Synth.mix(Synth.creak() to 0, Synth.bonk() to 500, gains = floatArrayOf(0.5f, 0.4f)) }
            Sfx.EN_PASSANT -> c("en_passant") { Synth.mix(Synth.hup() to 0, Synth.plop() to 180, Synth.ding() to 300, gains = floatArrayOf(1f, 1f, 0.5f)) }
            Sfx.DOUBLE_PAWN_PUSH -> c("double_pawn_push") { Synth.mix(Synth.hup() to 0, Synth.hup() to 150, gains = floatArrayOf(0.6f, 0.8f)) }
            Sfx.PROMOTION_QUEEN -> c("promotion_queen") { Synth.mix(Synth.hup() to 0, Synth.revealEpic() to 150) }
            Sfx.UNDERPROMOTION -> c("underpromotion") { Synth.mix(Synth.hup() to 0, Synth.clipClop() to 200, Synth.uhOh() to 750, gains = floatArrayOf(1f, 1f, 0.6f)) }
            Sfx.PAWN_ON_7TH -> c("pawn_on_7th") { Synth.mix(Synth.drum(70.0, 42.0, 0.09) to 0, Synth.drum(70.0, 42.0, 0.09) to 350, Synth.tick(5) to 600) }
            Sfx.CHECK -> c("check") { Synth.check() }
            Sfx.DOUBLE_CHECK -> c("double_check") { Synth.mix(Synth.check() to 0, Synth.check() to 200, Synth.clang() to 0, gains = floatArrayOf(1f, 0.8f, 0.4f)) }
            Sfx.DISCOVERED_CHECK -> c("discovered_check") { Synth.mix(Synth.whoosh() to 0, Synth.check() to 250) }
            Sfx.CHECK_ESCAPE -> c("check_escape") { Synth.mix(Synth.whoosh() to 0, Synth.ding() to 200, gains = floatArrayOf(0.6f, 0.5f)) }
            Sfx.KING_WALK -> c("king_walk") { Synth.mix(Synth.hup() to 0, Synth.hup() to 180, Synth.hup() to 360) }
            Sfx.ILLEGAL_MOVE -> c("illegal_move") { Synth.uhOh() }
            Sfx.ILLEGAL_IN_CHECK -> c("illegal_in_check") { Synth.mix(Synth.uhOh() to 0, Synth.check() to 550, gains = floatArrayOf(1f, 0.6f)) }
            Sfx.TAKEBACK -> c("takeback") { Synth.mix(Synth.reverse(Synth.whoosh()) to 0, Synth.plop() to 330) }
            Sfx.WRONG_BOT_MOVE -> c("wrong_bot_move") { Synth.mix(Synth.uhOh() to 0, Synth.ding() to 600, gains = floatArrayOf(0.6f, 0.5f)) }
            Sfx.LONG_THINK -> c("long_think") { Synth.scale(Synth.mix(Synth.drum(60.0, 36.0, 0.12) to 0, Synth.drum(60.0, 36.0, 0.12) to 900), 0.6f) }
            Sfx.QUICK_MOVE -> c("quick_move") { Synth.whoosh(0.16, 1500.0, 5000.0) }
            Sfx.THREAT_SENSE -> c("threat_sense") { Synth.mix(Synth.drum(60.0, 36.0, 0.12) to 0, Synth.bell() to 150, gains = floatArrayOf(0.8f, 0.4f)) }
            Sfx.THREAT_FOUND_SELF -> c("threat_found_self") { Synth.revealRare() }
            Sfx.HANGING_PIECE -> c("hanging_piece") { Synth.mix(Synth.bell() to 0, Synth.bonk() to 200, gains = floatArrayOf(0.5f, 0.3f)) }
            Sfx.FORK -> c("fork") { Synth.idea(0) }
            Sfx.PIN -> c("pin") { Synth.idea(1) }
            Sfx.SKEWER -> c("skewer") { Synth.idea(2) }
            Sfx.DISCOVERED_ATTACK -> c("discovered_attack") { Synth.idea(3) }
            Sfx.BACK_RANK -> c("back_rank") { Synth.idea(4) }
            Sfx.TRAPPED_PIECE -> c("trapped_piece") { Synth.idea(5) }
            Sfx.BLUNDER -> c("blunder") { Synth.mix(Synth.crack() to 0, Synth.bonk() to 80) }
            Sfx.EVAL_BIG_DROP -> c("eval_big_drop") { Synth.mix(Synth.crack() to 0, Synth.bonk() to 60, Synth.wahWah() to 350, gains = floatArrayOf(0.8f, 1f, 0.7f)) }
            Sfx.EVAL_BIG_RISE -> c("eval_big_rise") { Synth.mix(Synth.sting(3) to 0, Synth.sparkle() to 250, gains = floatArrayOf(1f, 0.6f)) }
            Sfx.GOOD_MOVE -> c("good_move") { Synth.ding() }
            Sfx.BRILLIANT -> c("brilliant") { Synth.mix(Synth.revealEpic() to 0, Synth.chord() to 200, gains = floatArrayOf(1f, 0.6f)) }
            Sfx.MISSED_WIN -> c("missed_win") { Synth.scale(Synth.wahWah(), 0.6f) }
            Sfx.COMEBACK -> c("comeback") { Synth.mix(Synth.wahWah() to 0, Synth.sting(2) to 900, gains = floatArrayOf(0.5f, 1f)) }
            Sfx.DOMINATION -> c("domination") { Synth.mix(Synth.drum(55.0, 28.0, 0.35) to 0, Synth.drum(55.0, 28.0, 0.35) to 300, Synth.fanfare() to 550, Synth.clang() to 550) }
            Sfx.BLUNDER_GUARD_FIRE -> c("blunder_guard_fire") { Synth.mix(Synth.clang() to 0, Synth.chime() to 100, gains = floatArrayOf(0.5f, 0.6f)) }
            Sfx.BLUNDER_GUARD_IGNORED -> c("blunder_guard_ignored") { Synth.scale(Synth.bonk(), 0.5f) }
            Sfx.CHECKMATE_WIN -> c("checkmate_win") { Synth.mix(Synth.fanfare() to 0, Synth.chord() to 520, Synth.sparkle() to 600) }
            Sfx.CHECKMATE_LOSE -> c("checkmate_lose") { Synth.mix(Synth.drum(55.0, 28.0, 0.4) to 0, Synth.wahWah() to 200) }
            Sfx.SMOTHERED_MATE -> c("smothered_mate") { Synth.mix(Synth.clipClop() to 0, Synth.bonk() to 450, Synth.chord() to 800, gains = floatArrayOf(1f, 0.8f, 0.6f)) }
            Sfx.MATE_WITH_PAWN -> c("mate_with_pawn") { Synth.mix(Synth.hup() to 0, Synth.hup() to 220, Synth.fanfare() to 450) }
            Sfx.BACK_RANK_MATE -> c("back_rank_mate") { Synth.mix(Synth.clang() to 0, Synth.fanfare() to 300) }
            Sfx.MATE_WITH_KNIGHT -> c("mate_with_knight") { Synth.mix(Synth.clipClop() to 0, Synth.fanfare() to 450) }
            Sfx.STALEMATE -> c("stalemate") { Synth.wahWah() }
            Sfx.DRAW_REPETITION -> c("draw_repetition") { Synth.mix(Synth.tick(0) to 0, Synth.tick(0) to 220, Synth.tick(0) to 440, Synth.plop() to 700) }
            Sfx.DRAW_50 -> c("draw_50") { Synth.mix(Synth.tick(0) to 0, Synth.tick(2) to 150, Synth.tick(4) to 300, Synth.ding() to 500, gains = floatArrayOf(1f, 1f, 1f, 0.5f)) }
            Sfx.DRAW_MATERIAL -> c("draw_material") { Synth.mix(Synth.ding() to 0, Synth.ding() to 250, gains = floatArrayOf(0.5f, 0.4f)) }
            Sfx.DRAW_AGREED -> c("draw_agreed") { Synth.mix(Synth.plop() to 0, Synth.plop() to 150, Synth.ding() to 350, gains = floatArrayOf(1f, 1f, 0.5f)) }
            Sfx.RESIGN -> c("resign") { Synth.mix(Synth.whoosh(0.4, 2400.0, 500.0) to 0, Synth.bonk() to 350, gains = floatArrayOf(0.8f, 0.5f)) }
            Sfx.TIMEOUT -> c("timeout") { Synth.mix(Synth.bell() to 0, Synth.bell() to 200, Synth.bell() to 400) }
            Sfx.GAME_REVIEW -> c("game_review") { Synth.scale(Synth.ding(), 0.5f) }
            Sfx.REMATCH -> c("rematch") { Synth.cardShuffle() }
            Sfx.CLOCK_START -> c("clock_start") { Synth.mix(Synth.tick(0) to 0, Synth.ding() to 80, gains = floatArrayOf(1f, 0.4f)) }
            Sfx.CLOCK_SWITCH -> c("clock_switch") { Synth.scale(Synth.tick(-5), 0.6f) }
            Sfx.LOW_TIME_30S -> c("low_time_30s") { Synth.mix(Synth.drum(70.0, 42.0, 0.09) to 0, Synth.drum(58.0, 36.0, 0.12) to 200) }
            Sfx.LOW_TIME_10S -> c("low_time_10s") { Synth.mix(Synth.drum(70.0, 42.0, 0.09) to 0, Synth.drum(58.0, 36.0, 0.12) to 150, Synth.drum(70.0, 42.0, 0.09) to 400, Synth.drum(58.0, 36.0, 0.12) to 550) }
            Sfx.INCREMENT -> c("increment") { Synth.scale(Synth.tick(7), 0.6f) }
            Sfx.DECK_SHUFFLE -> c("deck_shuffle") { Synth.cardShuffle() }
            Sfx.DEAL -> c("deal") { Synth.cardDraw() }
            Sfx.CARD_DRAW -> c("card_draw") { Synth.cardDraw() }
            Sfx.CARD_DRAW_RARE -> c("card_draw_rare") { Synth.revealRare() }
            Sfx.CARD_DRAW_EPIC -> c("card_draw_epic") { Synth.revealEpic() }
            Sfx.CARD_HOVER -> c("card_hover") { Synth.cardLift() }
            Sfx.CARD_DRAG -> c("card_drag") { Synth.scale(Synth.cardFlip(), 0.6f) }
            Sfx.CARD_PLAY -> c("card_play") { Synth.cardPlay() }
            Sfx.CARD_CANCEL -> c("card_cancel") { Synth.scale(Synth.reverse(Synth.cardFlip()), 0.6f) }
            Sfx.CARD_BLOCKED -> c("card_blocked") { Synth.mix(Synth.cardFlip() to 0, Synth.bonk() to 60, gains = floatArrayOf(0.6f, 0.5f)) }
            Sfx.CARD_EFFECT_SEER -> c("card_effect_seer") { Synth.mix(Synth.note(784.0, 0.5) to 0, Synth.note(1175.0, 0.6) to 110, Synth.sparkle() to 200, gains = floatArrayOf(1f, 1f, 0.4f)) }
            Sfx.CARD_EFFECT_DANGER_SENSE -> c("card_effect_danger_sense") { Synth.mix(Synth.drum(60.0, 36.0, 0.12) to 0, Synth.check() to 120, gains = floatArrayOf(0.8f, 0.6f)) }
            Sfx.CARD_EFFECT_ADVISOR -> c("card_effect_advisor") { Synth.mix(Synth.rattle(7) to 0, Synth.note(988.0, 0.5) to 200) }
            Sfx.CARD_EFFECT_SHIELD -> c("card_effect_shield") { Synth.mix(Synth.clang() to 0, Synth.note(659.0, 0.7) to 100, gains = floatArrayOf(0.6f, 0.8f)) }
            Sfx.CARD_EFFECT_HOURGLASS -> c("card_effect_hourglass") { Synth.mix(Synth.tick(0) to 0, Synth.tick(0) to 250, Synth.tick(0) to 500, Synth.ding() to 700, gains = floatArrayOf(1f, 1f, 1f, 0.5f)) }
            Sfx.CARD_EFFECT_TIME_TRAVELLER -> c("card_effect_time_traveller") { Synth.mix(Synth.reverse(Synth.whoosh()) to 0, Synth.revealRare() to 300) }
            Sfx.HAND_FULL -> c("hand_full") { Synth.shimmer() }
            Sfx.CARD_EARNED_MISSION -> c("card_earned_mission") { Synth.mix(Synth.cardDraw() to 0, Synth.note(1047.0, 0.6) to 200) }
            Sfx.CARD_EARNED_FOUND -> c("card_earned_found") { Synth.mix(Synth.cardDraw() to 0, Synth.note(1319.0, 0.6) to 200) }
            Sfx.THINK_FIRST_HIT -> c("think_first_hit") { Synth.mix(Synth.ding() to 0, Synth.sparkle() to 150, gains = floatArrayOf(0.7f, 0.5f)) }
            Sfx.OPPONENT_CARD_PLAY -> c("opponent_card_play") { Synth.mix(Synth.drum(60.0, 36.0, 0.15) to 0, Synth.cardPlay() to 80) }
            Sfx.DICE_PICKUP -> c("dice_pickup") { Synth.scale(Synth.rattle(3), 0.4f) }
            Sfx.DICE_DRAG -> c("dice_drag") { Synth.scale(Synth.rattle(5), 0.2f) }
            Sfx.DICE_THROW -> c("dice_throw") { Synth.whoosh(0.2, 800.0, 3000.0) }
            Sfx.DICE_TOO_WEAK -> c("dice_too_weak") { Synth.uhOh() }
            Sfx.DICE_BOUNCE -> c("dice_bounce${Random.nextInt(4)}") { Synth.rattle(Random.nextInt()) }
            Sfx.DICE_TUMBLE -> c("dice_tumble") { Synth.scale(Synth.rattle(9), 0.4f) }
            Sfx.DICE_LAND -> c("dice_land") { Synth.thud() }
            Sfx.ROLL_LOW -> c("roll_low") { Synth.note(523.0, 0.5) }
            Sfx.ROLL_MID -> c("roll_mid") { Synth.note(784.0, 0.6) }
            Sfx.ROLL_HIGH -> c("roll_high") { Synth.mix(Synth.note(784.0, 0.5) to 0, Synth.note(1175.0, 0.7) to 100) }
            Sfx.CRIT -> c("crit") { Synth.chord() }
            Sfx.FUMBLE -> c("fumble") { Synth.bonk() }
            Sfx.MISSION_SHOWN -> c("mission_shown") { Synth.mix(Synth.cardDraw() to 0, Synth.revealRare() to 300, gains = floatArrayOf(0.8f, 0.7f)) }
            Sfx.MISSION_PROGRESS -> c("mission_progress") { Synth.mix(Synth.tick(0) to 0, Synth.tick(4) to 120, Synth.tick(7) to 240) }
            Sfx.MISSION_DONE -> c("mission_done") { Synth.mix(Synth.fanfare() to 0, Synth.sparkle() to 450) }
            Sfx.MISSION_FAILED -> c("mission_failed") { Synth.scale(Synth.wahWah(), 0.6f) }
            Sfx.BOT_THINKING -> c("bot_thinking") { Synth.scale(Synth.whoosh(0.8, 300.0, 900.0), 0.4f) }
            Sfx.BOT_MOVE_SHOWN -> c("bot_move_shown") { Synth.scale(Synth.ding(), 0.6f) }
            Sfx.BOT_MOVE_DONE -> c("bot_move_done") { Synth.scale(Synth.plop(), 0.7f) }
            Sfx.BOT_CARD_PLAY -> c("bot_card_play") { Synth.mix(Synth.drum(60.0, 36.0, 0.15) to 0, Synth.cardPlay() to 80) }
            Sfx.BOT_TAUNT -> c("bot_taunt") { Synth.mix(Synth.hup() to 0, Synth.uhOh() to 200, gains = floatArrayOf(0.8f, 0.5f)) }
            Sfx.BOT_PRAISE -> c("bot_praise") { Synth.mix(Synth.ding() to 0, Synth.sparkle() to 120, gains = floatArrayOf(0.7f, 0.4f)) }
            Sfx.BOT_LEVEL_CHANGE -> c("bot_level_change") { Synth.mix(Synth.whoosh() to 0, Synth.chord() to 200, gains = floatArrayOf(0.6f, 0.4f)) }
            Sfx.APP_START -> c("app_start") { Synth.scale(Synth.chord(), 0.5f) }
            Sfx.MENU_SELECT -> c("menu_select") { Synth.scale(Synth.cardLift(), 0.5f) }
            Sfx.MENU_BACK -> c("menu_back") { Synth.scale(Synth.cardFlip(), 0.4f) }
            Sfx.TOGGLE -> c("toggle") { Synth.scale(Synth.tick(3), 0.35f) }
            Sfx.UPDATE_AVAILABLE -> c("update_available") { Synth.scale(Synth.ding(), 0.5f) }
            Sfx.ACHIEVEMENT -> c("achievement") { Synth.revealEpic() }
            Sfx.BADGE -> c("badge") { Synth.revealRare() }
            Sfx.IDLE_ATTRACT -> c("idle_attract") { Synth.scale(Synth.sparkle(), 0.5f) }
            Sfx.FX_DING -> c("fx_ding") { Synth.ding() }
            Sfx.FX_CRACK -> c("fx_crack") { Synth.crack() }
            Sfx.FX_CLANG -> c("fx_clang") { Synth.clang() }
            Sfx.FX_SHATTER -> c("fx_shatter") { Synth.shatter(1, 1) }
            Sfx.FX_SHATTER_BIG -> c("fx_shatter_big") { Synth.shatter(2, 5) }
            Sfx.FX_WHOOSH -> c("fx_whoosh") { Synth.whoosh() }
            Sfx.FX_SLASH -> c("fx_slash") { Synth.whoosh(0.16, 1500.0, 5000.0) }
            Sfx.FX_SPARKLE -> c("fx_sparkle") { Synth.sparkle() }
            Sfx.FX_SINK -> c("fx_sink") { Synth.bubbles() }
            Sfx.FX_CARD_FLIP -> c("fx_card_flip") { Synth.cardFlip() }
            Sfx.FX_CARD_BURN -> c("fx_card_burn") { Synth.shimmer() }
            Sfx.FX_DRUM -> c("fx_drum") { Synth.drum(70.0, 42.0, 0.09) }
            Sfx.FX_TICK -> c("fx_tick") { Synth.tick(0) }
            Sfx.MANA_GAIN, Sfx.MANA_SPEND, Sfx.QUESTION_OPEN, Sfx.QUESTION_WRONG, Sfx.HANDOUT, Sfx.EVAL_SOFT_DROP, ->
                sample(Sfx.FALLBACK.getValue(s.event))
            Sfx.TURN_CHANGE -> c("turn_change") { Synth.scale(Synth.tick(0), 0.35f) }
            Sfx.AMBIENT_LOOP, Sfx.DM_BED -> c("silence") { FloatArray(1) }
            Sfx.UNDERPROMOTION_KNIGHT, Sfx.UNDERPROMOTION_ROOK, Sfx.UNDERPROMOTION_BISHOP -> sample("underpromotion")
        }
    }
}

/**
 * Runtime game sounds, mixed into one low-latency streaming AudioTrack.
 * Use: SoundEngine.play(Sfx.DING), event("card_draw"), tick(step), drums(on, bpm).
 */
object SoundEngine {
    /** The app's own sounds, the synth until they are read and for what they lack. */
    val soundSet: SoundSet get() = BuiltInSounds.orSynth()

    private val cache = ConcurrentHashMap<String, Pcm>()
    private val voices = ArrayList<Voice>()
    private class Voice(val data: Pcm, val gain: Float, var delay: Int, val rate: Float = 1f, var pos: Float = 0f,
                        val event: String = "", val tier: Tier = Tier.IMPORTANT, val at: Long = 0L)
    /** Loudness tiers of SOUND-DIRECTION.md, for pitch, ducking and voice limits. */
    enum class Tier { AMBIENT, FREQUENT, IMPORTANT, CLIMAX }
    private val CLIMAX = setOf("checkmate_win", "checkmate_lose", "crit", "fumble", "promotion_queen", "underpromotion", "underpromotion_knight",
        "underpromotion_rook", "underpromotion_bishop", "card_draw_epic", "brilliant", "comeback", "app_start", "smothered_mate", "mate_with_pawn", "stalemate")
    private val AMBIENT = setOf("dm_bed", "ambient_loop", "bot_thinking", "dice_drag", "card_drag")
    private val TONAL = setOf("lift_bishop", "lift_queen", "lift_king", "attack_bishop", "attack_queen", "attack_king", "mana_gain", "mana_spend", "fx_ding", "fx_chime")
    fun tier(e: String) = when {
        e in CLIMAX -> Tier.CLIMAX
        e in AMBIENT -> Tier.AMBIENT
        e.startsWith("lift_") || e == "place" || e.startsWith("card_hover") || e == "card_cancel" || e.startsWith("dice_bounce") || e.startsWith("dice_tumble") ||
            e.startsWith("ui_") || e.startsWith("fx_tick") || e.startsWith("clock") || e == "setup_progress" || e == "turn_change" || e == "deal" || e.startsWith("die_hit") || e.startsWith("card_down") || e == "card_draw_new" -> Tier.FREQUENT
        else -> Tier.IMPORTANT
    }
    /** Pitch spread: stingers 0 (the score stays in tune), tonal +-1 %, noise and impacts +-4 %. */
    private fun spread(e: String) = when { tier(e) == Tier.CLIMAX -> 0f; e in TONAL -> 0.01f; else -> 0.04f }
    private val RATE_LIMIT = mapOf("card_hover" to 70L, "threat_sense" to 20_000L, "hanging_piece" to 20_000L, "good_move" to 20_000L, "quick_move" to 20_000L)
    private val lastPlay = ConcurrentHashMap<String, Long>()
    private var duckClimax = 1f; private var duckAmbient = 1f

    @Volatile private var running = false
    private var thread: Thread? = null

    // Dungeon drum: a low two-beat heartbeat whose tempo can rise.
    @Volatile private var drumsOn = false
    @Volatile private var bpm = 60.0
    private var beatSample = 0L

    private fun sample(key: String, make: () -> FloatArray) = cache.getOrPut(key) { Pcm(make()) }

    private fun own(event: String): Pcm? = soundSet.sample(event) ?: Sfx.FALLBACK[event]?.let { soundSet.sample(it) }
    private fun fire(event: String, d: Pcm) {
        // QA (debug only): where it came from.
        val from = if (d.made) SynthSet.id else soundSet.id
        if (io.github.excusemi.dungeonchess.BuildConfig.DEBUG) android.util.Log.d("SoundEngine", "play $event from $from")
        io.github.excusemi.dungeonchess.Tape.on?.sound(event, from)
    }

    /** The knock of a capture: attack_<attacker> first, then capture_<captured> over its last 150 ms. */
    fun capture(attacker: String, captured: String, gain: Float = 1f) {
        val ae = "attack_$attacker"; val ce = "capture_$captured"
        val vary = { 1f + (Random.nextFloat() * 2 - 1) * 0.03f }
        var a = soundSet.sample(ae); var c = soundSet.sample(ce)
        if (a == null && c == null) { a = SynthSet.sample(ae); c = SynthSet.sample(ce) }
        a?.let { if (add(it, gain, 0, vary(), ae)) fire(ae, it) }
        c?.let { if (add(it, gain, if (a == null) 0 else maxOf(0, a!!.ms.toInt() - 150), vary(), ce)) fire(ce, it) }
    }

    /** The sound of a move's one moment: the first of [ids] (best fit first) that has one. A capture has knocked already. */
    fun lead(ids: List<String>) {
        if (ids[0].startsWith("capture_")) return
        event(ids.firstOrNull { Sfx.of(it) != null } ?: return)
    }
    fun event(name: String, gain: Float = 1f) { Sfx.of(name)?.let { playVaried(it, gain) } }

    /** A small sound beside whatever leads. */
    fun small(event: String) { (own(event) ?: SynthSet.sample(event))?.let { add(it, 0.8f, 0, 1f, event) } }

    /** Silence at once. */
    private fun quiet() = synchronized(voices) { voices.clear() }

    /** The game screen closes: the audio thread stops by itself when all is silent. */
    fun leave() { drumsOn = false; quiet() }

    /** The board or the app came back (V062): nothing sounds, and what waited is gone, until somebody does something ([release]). The views then also skip their first entrance. */
    @Volatile var held = false; private set
    private var heldAt = 0L
    fun hold() { held = true; heldAt = android.os.SystemClock.uptimeMillis(); quiet() }
    /** Just after coming back the board is still settling: only a finger on the screen counts then. */
    fun release(touch: Boolean = false) { if (held && (touch || android.os.SystemClock.uptimeMillis() - heldAt > SETTLE_MS)) held = false }
    private const val SETTLE_MS = 2500L
    private fun still(event: String) = held.also { if (it && io.github.excusemi.dungeonchess.BuildConfig.DEBUG) android.util.Log.d("SoundEngine", "held $event") }

    /** The one soft tone for a board that is gone or back: also while everything else is [held]. */
    fun boardTone(up: Boolean) {
        val was = held; held = false
        add(sample(if (up) "tone_back" else "tone_lost") { Synth.note(if (up) 392.0 else 196.0, 0.7) }, 0.35f, 0, 1f, "tone")
        held = was
        if (io.github.excusemi.dungeonchess.BuildConfig.DEBUG) android.util.Log.d("SoundEngine", "play tone_" + if (up) "back" else "lost")
    }

    /** Builds all samples ahead, off the main thread, so the first play has no delay. */
    fun prewarm() {
        Thread {
            repeat(6) { SynthSet.sample("dice_bounce") }
            Sfx.entries.forEach { SynthSet.sample(it.event) }
            for (i in 0..20) tickData(i)
            heart1; heart2
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    fun play(s: Sfx, gain: Float = 1f, delayMs: Int = 0, pitch: Float = 1f) {
        val d = own(s.event) ?: SynthSet.sample(s.event)!!
        if (add(d, gain, delayMs, pitch, s.event)) fire(s.event, d)
    }

    /**
     * Plays with a small random pitch (+-4 %) and volume (+-12 %) change so repeats never sound the same.
     * [combo] raises the pitch a semitone per step, for runs of cards or counters.
     */
    fun playVaried(s: Sfx, gain: Float = 1f, combo: Int = 0, delayMs: Int = 0) {
        val pitch = (1f + (Random.nextFloat() * 2 - 1) * spread(s.event)) * Math.pow(2.0, combo / 12.0).toFloat()
        val d = own(s.event) ?: SynthSet.sample(s.event)!!
        if (add(d, gain * (0.88f + Random.nextFloat() * 0.24f), delayMs, pitch, s.event)) fire(s.event, d)
    }

    /** A sound of the table ([TableSounds]), with the game's own volume and voices. */
    fun table(name: String, d: Pcm, gain: Float, pitch: Float, delayMs: Int) { if (add(d, gain, delayMs, pitch, name) && io.github.excusemi.dungeonchess.BuildConfig.DEBUG) android.util.Log.d("SoundEngine", "table $name gain=${"%.2f".format(gain)} pitch=${"%.2f".format(pitch)}") }

    /** A short tick, a semitone higher for each [step]: for counters. */
    fun tick(step: Int, gain: Float = 0.7f) {
        val own = soundSet.sample("setup_progress")
        if (own != null) add(own, gain, 0, Math.pow(2.0, step.coerceIn(0, 24) / 12.0).toFloat())
        else add(tickData(step.coerceIn(0, 24)), gain, 0)
    }

    private fun tickData(step: Int) = sample("tick$step") { Synth.tick(step) }

    private val heart1 by lazy { Pcm(Synth.drum(70.0, 42.0, 0.09)) }
    private val heart2 by lazy { Pcm(Synth.drum(58.0, 36.0, 0.12)) }

    /** Low dungeon drum like a heartbeat, [bpm] beats per minute; call again to change the tempo. */
    fun drums(on: Boolean, bpm: Double = this.bpm) {
        this.bpm = bpm.coerceIn(40.0, 200.0)
        if (on && !drumsOn) beatSample = 0
        drumsOn = on
        if (on) ensureRunning()
    }

    val drumsPlaying get() = drumsOn
    val drumBpm get() = bpm

    /**
     * Adds a voice. Engine rules (SOUND-DIRECTION 2): rate limits per event, at most 2 of the same event within 60 ms,
     * at most 12 voices (climax and important are never dropped, frequent first). False when dropped.
     */
    private fun add(d: Pcm, gain: Float, delayMs: Int, pitch: Float = 1f, event: String = ""): Boolean {
        if (still(event)) return false
        val now = android.os.SystemClock.uptimeMillis()
        val t = tier(event)
        RATE_LIMIT[event]?.let { lim -> val last = lastPlay[event] ?: 0L; if (now - last < lim) return false }
        if (event.isNotEmpty()) lastPlay[event] = now
        synchronized(voices) {
            if (event.isNotEmpty() && voices.count { it.event == event && now - it.at < 60 } >= 2) return false
            if (voices.size >= 12) {
                val victim = voices.filter { it.tier == Tier.FREQUENT || it.tier == Tier.AMBIENT }.minByOrNull { it.at }
                if (victim != null) voices.remove(victim) else if (t == Tier.FREQUENT || t == Tier.AMBIENT) return false
            }
            voices += Voice(d, gain, delayMs * Synth.RATE / 1000, pitch, event = event, tier = t, at = now)
        }
        d.used()
        ensureRunning()
        return true
    }

    @Synchronized private fun ensureRunning() {
        if (running) return
        running = true
        thread = Thread(::loop, "fx-audio").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    /** Stops the audio thread (onPause). Sounds start it again. */
    fun stop() { running = false; drumsOn = false; synchronized(voices) { voices.clear() } }

    private fun loop() {
        val rate = Synth.RATE
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(minBuf, 1024 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        track.play()
        val block = FloatArray(256)
        var idle = 0
        try {
            while (running) {
                block.fill(0f)
                if (drumsOn) mixDrums()
                synchronized(voices) {
                    // Ducking: a climax lowers everything else by 9 dB, important lowers ambient by 6 dB (50 ms down, 300 ms back).
                    val climax = voices.any { it.tier == Tier.CLIMAX && it.delay <= 0 }
                    val important = climax || voices.any { it.tier == Tier.IMPORTANT && it.delay <= 0 }
                    val blockMs = 256f * 1000f / rate
                    fun toward(cur: Float, target: Float) = if (target < cur) maxOf(target, cur - (1f - target) * blockMs / 50f) else minOf(target, cur + (1f - 0.355f) * blockMs / 300f)
                    duckClimax = toward(duckClimax, if (climax) 0.355f else 1f)
                    duckAmbient = toward(duckAmbient, if (important) 0.5f else 1f)
                    val it = voices.iterator()
                    while (it.hasNext()) {
                        val v = it.next()
                        val g0 = v.gain * (if (v.tier != Tier.CLIMAX) duckClimax else 1f) * (if (v.tier == Tier.AMBIENT) duckAmbient else 1f)
                        var i = 0
                        if (v.delay > 0) { val skip = minOf(v.delay, block.size); v.delay -= skip; i = skip }
                        val last = v.data.size - 1
                        if (v.rate == 1f) {
                            var p = v.pos.toInt()
                            while (i < block.size && p <= last) { block[i] += v.data[p++] * g0; i++ }
                            v.pos = p.toFloat()
                        } else {
                            // Resampled playback with linear interpolation (pitch change).
                            while (i < block.size && v.pos < last) {
                                val p = v.pos.toInt(); val f = v.pos - p
                                block[i] += (v.data[p] * (1 - f) + v.data[p + 1] * f) * g0
                                v.pos += v.rate; i++
                            }
                        }
                        if (v.pos >= last) it.remove()
                    }
                    idle = if (voices.isEmpty() && !drumsOn) idle + 1 else 0
                }
                for (i in block.indices) block[i] = softClip(block[i] * 0.8f).coerceIn(-1f, 1f)
                track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING)
                if (idle > rate * 3 / block.size && quitIfIdle()) break // 3 s of silence: let the thread go
            }
        } finally {
            track.stop(); track.release()
        }
    }

    @Synchronized private fun quitIfIdle(): Boolean {
        val empty = synchronized(voices) { voices.isEmpty() } && !drumsOn
        if (empty) running = false
        return empty
    }

    private fun mixDrums() {
        val period = (60.0 / bpm * Synth.RATE).toLong()
        val second = period / 4 // lub ... dub
        synchronized(voices) {
            val start = beatSample
            val end = start + 256
            var p = start - start % period
            while (p < end) {
                val own = soundSet.sample("fx_drum")
                if (p >= start) voices += Voice(own ?: heart1, 0.9f, (p - start).toInt())
                val q = p + second
                if (q in start until end) voices += Voice(own ?: heart2, 0.7f, (q - start).toInt(), if (own != null) 0.85f else 1f)
                p += period
            }
            beatSample = end
        }
    }

    private fun softClip(x: Float) = if (x > 1f) 1f else if (x < -1f) -1f else x - x * x * x / 3f * 0.3f
}
