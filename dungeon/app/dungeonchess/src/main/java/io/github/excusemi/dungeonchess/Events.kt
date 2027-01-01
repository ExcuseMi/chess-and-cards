package io.github.excusemi.dungeonchess

import android.widget.FrameLayout
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.PieceKind
import kotlin.random.Random

/** Event ids from dungeon/SCENARIOS.md. Sounds and visuals key on these strings. */
object Ev {
    // 1. Board and setup
    const val BOARD_CONNECTED = "board_connected"; const val BOARD_LOST = "board_lost"
    const val SETUP_START = "setup_start"; const val SETUP_PROGRESS = "setup_progress"; const val SETUP_DONE = "setup_done"
    const val ORIENTATION_FLIP = "orientation_flip"; const val PIECE_KNOCKED = "piece_knocked"
    // 2. Moves
    fun lift(kind: PieceKind) = "lift_" + kindName(kind)
    fun attack(kind: PieceKind) = "attack_" + kindName(kind)
    fun capture(kind: PieceKind) = "capture_" + kindName(kind)
    const val PLACE = "place"; const val MOVE_QUIET = "move_quiet"
    const val CAPTURE_TRADE = "capture_trade"; const val CAPTURE_FREE = "capture_free"; const val CAPTURE_SACRIFICE = "capture_sacrifice"
    const val FIRST_BLOOD = "first_blood"
    fun streak(n: Int) = if (n >= 5) "streak_5plus" else "streak_$n"
    const val CASTLE_SHORT = "castle_short"; const val CASTLE_LONG = "castle_long"; const val CASTLE_LOST_RIGHTS = "castle_lost_rights"
    const val EN_PASSANT = "en_passant"; const val DOUBLE_PAWN_PUSH = "double_pawn_push"
    const val PROMOTION_QUEEN = "promotion_queen"; const val UNDERPROMOTION = "underpromotion"
    fun underpromotion(kind: PieceKind) = "underpromotion_" + kindName(kind); const val PAWN_ON_7TH = "pawn_on_7th"
    const val CHECK = "check"; const val DOUBLE_CHECK = "double_check"; const val DISCOVERED_CHECK = "discovered_check"; const val CHECK_ESCAPE = "check_escape"
    const val KING_WALK = "king_walk"; const val ILLEGAL_MOVE = "illegal_move"; const val ILLEGAL_IN_CHECK = "illegal_in_check"
    const val TAKEBACK = "takeback"; const val WRONG_BOT_MOVE = "wrong_bot_move"; const val LONG_THINK = "long_think"; const val QUICK_MOVE = "quick_move"
    // 3. Tactics and quality
    const val THREAT_SENSE = "threat_sense"; const val THREAT_FOUND_SELF = "threat_found_self"; const val HANGING_PIECE = "hanging_piece"
    const val FORK = "fork"; const val PIN = "pin"; const val SKEWER = "skewer"; const val DISCOVERED_ATTACK = "discovered_attack"
    const val BACK_RANK = "back_rank"; const val TRAPPED_PIECE = "trapped_piece"
    const val BLUNDER = "blunder"; const val EVAL_BIG_DROP = "eval_big_drop"; const val EVAL_BIG_RISE = "eval_big_rise"
    const val GOOD_MOVE = "good_move"; const val BRILLIANT = "brilliant"; const val MISSED_WIN = "missed_win"
    const val COMEBACK = "comeback"; const val DOMINATION = "domination"
    const val BLUNDER_GUARD_FIRE = "blunder_guard_fire"; const val BLUNDER_GUARD_IGNORED = "blunder_guard_ignored"
    // 4. Game end
    const val CHECKMATE = "checkmate"; const val SMOTHERED_MATE = "smothered_mate"; const val MATE_WITH_PAWN = "mate_with_pawn"
    const val BACK_RANK_MATE = "back_rank_mate"; const val MATE_WITH_KNIGHT = "mate_with_knight"; const val STALEMATE = "stalemate"
    const val DRAW_REPETITION = "draw_repetition"; const val DRAW_50 = "draw_50"; const val DRAW_MATERIAL = "draw_material"; const val DRAW_AGREED = "draw_agreed"
    const val RESIGN = "resign"; const val TIMEOUT = "timeout"; const val GAME_REVIEW = "game_review"; const val REMATCH = "rematch"
    const val GAME_START = "game_start"; const val GAME_END = "game_end"
    // 5. Clock
    const val CLOCK_START = "clock_start"; const val CLOCK_SWITCH = "clock_switch"; const val LOW_TIME_30 = "low_time_30s"; const val LOW_TIME_10 = "low_time_10s"
    // 6. Cards
    const val DECK_SHUFFLE = "deck_shuffle"; const val DEAL = "deal"; const val CARD_DRAW = "card_draw"; const val CARD_DRAW_RARE = "card_draw_rare"
    const val CARD_DRAW_EPIC = "card_draw_epic"; const val CARD_PLAY = "card_play"; const val CARD_BLOCKED = "card_blocked"; const val CARD_SWAP = "card_swap"
    fun cardEffect(c: CardType) = "card_effect_" + c.id
    const val HAND_FULL = "hand_full"; const val CARD_EARNED_MISSION = "card_earned_mission"; const val CARD_EARNED_FOUND = "card_earned_found"
    const val EVAL_SOFT_DROP = "eval_soft_drop"; const val MANA_GAIN = "mana_gain"; const val MANA_SPEND = "mana_spend"; const val HANDOUT = "handout"
    const val TURN_CHANGE = "turn_change"; const val REVEAL_CAP = "reveal_cap"; const val HAND_NEXT = "hand_next"
    const val QUESTION_OPEN = "question_open"; const val QUESTION_WRONG = "question_wrong"; const val QUESTION_RIGHT = "question_right"
    const val THINK_FIRST_HIT = "think_first_hit"; const val OPPONENT_CARD_PLAY = "opponent_card_play"
    // 7. d20
    const val DICE_THROW = "dice_throw"; const val DICE_LAND = "dice_land"
    const val ROLL_LOW = "roll_low"; const val ROLL_MID = "roll_mid"; const val ROLL_HIGH = "roll_high"; const val CRIT = "crit"; const val FUMBLE = "fumble"
    // 8. Missions
    const val MISSION_SHOWN = "mission_shown"; const val MISSION_PROGRESS = "mission_progress"; const val MISSION_DONE = "mission_done"; const val MISSION_FAILED = "mission_failed"
    // 9. Bot
    /** A trade that wins something; a piece given for something better. */
    const val GOOD_TRADE = "good_trade"; const val GOOD_SACRIFICE = "good_sacrifice"
    /** Of two brothers the other one plays on. */
    const val CATS_TURN = "cats_turn"
    const val BOT_THINKING = "bot_thinking"; const val BOT_MOVE_SHOWN = "bot_move_shown"; const val BOT_MOVE_DONE = "bot_move_done"
    const val BOT_CARD_PLAY = "bot_card_play"; const val BOT_TAUNT = "bot_taunt"; const val BOT_PRAISE = "bot_praise"
    // 10. Meta
    const val APP_START = "app_start"; const val MENU_SELECT = "menu_select"; const val TOGGLE = "toggle"; const val UPDATE_AVAILABLE = "update_available"

    fun kindName(k: PieceKind) = when (k) {
        PieceKind.PAWN -> "pawn"; PieceKind.KNIGHT -> "knight"; PieceKind.BISHOP -> "bishop"
        PieceKind.ROOK -> "rook"; PieceKind.QUEEN -> "queen"; PieceKind.KING -> "king"
    }
}

/** One game event: [id] from [Ev], the side it belongs to, and details (squares, kinds, numbers). */
data class GameEvent(val id: String, val side: PieceColor? = null, val data: Map<String, Any?> = emptyMap()) {
    override fun toString() = buildString {
        append(id); side?.let { append(" ").append(it.name.lowercase()) }
        if (data.isNotEmpty()) append(" ").append(data.entries.joinToString(",") { "${it.key}=${it.value}" })
    }
}

/** Where the effects layer may put its views. Nothing persistent goes over the board. */
class FxSlots(
    /** Full-screen layer above everything, for short moments only (the d20 throw). */
    val stage: FrameLayout,
    val handWhite: FrameLayout,
    val handBlack: FrameLayout,
    /** Next to the board edge. */
    val evalBar: FrameLayout,
    /** Behind everything (stone, torches). */
    val background: FrameLayout,
    /** In the rail: announcer banners, rhymes. */
    val banner: FrameLayout,
    /** The Dungeon Master: portrait and speech line. */
    val dm: FrameLayout,
    /** Small rows of captured pieces. */
    val graveyardWhite: FrameLayout,
    val graveyardBlack: FrameLayout,
    /** Two-sided screen: the angle each player's half faces (the d20 result turns to the thrower). */
    val seat: (PieceColor) -> Int = { 0 },
    /** The stronger (parent) side, for the Dungeon Master's gentle teasing; null when nobody is. */
    val parentSide: PieceColor? = null,
    /** Two-sided screen: Black's half has its own Dungeon Master and banner. */
    /** Two players: Black's own score bar; the name at the far end of a side's bar (null: the rat); what to do when it comes to another step. */
    val evalBar2: FrameLayout? = null, val barStep: (PieceColor, Int, Boolean) -> Unit = { _, _, _ -> },
    /** A banner comes: what else stands there goes. */
    val bannerStarts: () -> Unit = {},
    val dm2: FrameLayout? = null,
    val banner2: FrameLayout? = null,
    /** The deck every new card comes from; for how many players the start hands are dealt, 0 when a game goes on. */
    val deck: io.github.excusemi.dungeonchess.fx.table.Deck? = null, val deals: () -> Int = { 0 },
    /** What the card in this place (in the view) does, while it is read; not when something else is said there. The place under it, empty or not. */
    val words: (PieceColor, android.view.View, android.graphics.RectF, String, () -> Unit) -> Unit = { _, _, _, _, _ -> }, val clear: (PieceColor, Boolean) -> Unit = { _, _ -> },
    /** Two-sided screen: the orb in the shared middle. */
    val dmOrb: FrameLayout? = null,
    /** The cards that stay on the table, per side. */
    val lying: Map<PieceColor, io.github.excusemi.dungeonchess.fx.table.LyingRow> = emptyMap(),
    /** The d20 arena (middle of the card table); null = the whole stage. */
    val arena: FrameLayout? = null,
    /** Window point of a square on the screen board, null when no board is shown. */
    val squarePoint: ((String) -> android.graphics.PointF?)? = null,
    /** The dice of this side roll by themselves ([Device.DICE]). */
    val rolls: (PieceColor) -> Boolean = { false },
    /** v2.1 table (art/mockups/v21_*): the tray with its ladder, the card slot, the mana row and the side at the bottom. */
    val tray: io.github.excusemi.dungeonchess.fx.ui21.Tray? = null,
    val cardSlot: android.view.View? = null,
    /** Where each side's played card lies, and a card of [side] is out of its hand (held, or on its way there). */
    val places: Map<PieceColor, io.github.excusemi.dungeonchess.fx.table.CardPlace> = emptyMap(),
    val cardOut: (PieceColor, Boolean) -> Unit = { _, _ -> },
    val manaRow: io.github.excusemi.dungeonchess.fx.ui21.ManaRow? = null,
    /** What a card costs and why it cannot be played now. */
    val cardLines: (PieceColor, CardType) -> String = { _, _ -> "" },
    /** What a card does, in a few words. */
    val cardHelp: (CardType, Boolean, Int) -> String = { _, _, _ -> "" },
    /** Each player's fire bowl; [burn] throws a card in (false: it says why not), [fireKey] is the key for it in the card zoom and whether it burns now. */
    val fires: Map<PieceColor, io.github.excusemi.dungeonchess.fx.ui21.FireBowl> = emptyMap(),
    val burn: (PieceColor, CardType) -> Boolean = { _, _ -> false },
    val fireKey: (PieceColor, io.github.excusemi.dungeonchess.CardType) -> Pair<String, Boolean>? = { _, _ -> null },
    /** The cards a low fire takes now: they can do nothing in this position. */
    /** The one small label: on whose side, at which view and where in it, what it says, the play key, and what happens when it goes. */
    val label: (PieceColor, android.view.View, android.graphics.RectF, String, (() -> Unit)?, () -> Unit) -> Unit = { _, _, _, _, _, _ -> },
    val unlabel: () -> Unit = {},
    /** Who sits at the far end when there is one player. */
    val boss: () -> io.github.excusemi.dungeonchess.fx.table.Boss = { io.github.excusemi.dungeonchess.fx.table.Boss.RAT },
    /** One player: the point under the boss's paw, or behind the edge of the table, that holds her cards, in the window. */
    val paw: (() -> android.graphics.PointF)? = null,
    /** How many cards and gems she has, in words. */
    val herLine: () -> String = { "" },
    val order: (PieceColor, List<io.github.excusemi.dungeonchess.CardType>) -> Unit = { _, _ -> },
    /** Why a card cannot be played now, one line; blank: only because it is not the moment. */
    val whyNot: (PieceColor, io.github.excusemi.dungeonchess.CardType) -> String = { _, _ -> "" },
    /** The Menu lies over the game: a throw waits until it is closed. */
    val menuOpen: () -> Boolean = { false },
    val you: PieceColor? = null,
    /** Two players: a mana row in each half. */
    val manaRows: Map<PieceColor, io.github.excusemi.dungeonchess.fx.ui21.ManaRow> = emptyMap(),
    /** A card shown large lies over the table: how back closes it. */
    val opened: (android.view.View, () -> Unit) -> Unit = { _, _ -> },
    /** Single player: Maia's side, whose mission the human never sees. */
    val secretMission: (PieceColor) -> Boolean = { false },
    /** Played by Maia: the Dungeon Master talks about her, never to her. */
    val isBot: (PieceColor) -> Boolean = { false },
)

/**
 * The effects seam: dice, cards and sounds plug in here (step 2: dungeon fx).
 * Called on the main thread.
 */
/** One due throw: the plain [line] above the die and what a number gives, shown next to it. */
/** Battle: [fight] shows both pieces and the number to throw; [thrown] when the die leaves the hand. */
class Throw(val line: Msg, val card: CardType? = null, val fight: Fight? = null, val thrown: () -> Unit = {}, /** More lines under [line]. */ val extra: List<Msg> = emptyList(), /** The numbers are known: the same throw as before a take-back, or an upgraded card's 2 or 3 dice that roll together. */ val rolls: List<Int> = emptyList(), /** What the numbers do, from low to high: shown under the line, the thrown one lit at rest. */ val odds: List<Pair<IntRange, Msg>> = emptyList(), val outcome: (Int) -> Msg) {
    /** The number that counts, when it is known: the highest. */
    val forced: Int? get() = rolls.maxOrNull()
}

/** A Duel on the table: the challenger (0) throws first, then the other (1). [auto]: thrown for the boss. [already]: dice that lay there before the game was left. */
class DuelThrow(val fight: Fight, val sides: List<PieceColor>, val auto: List<Boolean>, val already: Int, /** This die leaves the hand. */ val thrown: (Int) -> Unit, /** This one is next. */ val turn: (Int) -> Unit, /** The end, as the player of that side reads it. */ val outcome: (PieceColor) -> Msg)

interface GameFx {
    /** The hand of [side] on the table. */
    fun handView(side: PieceColor): io.github.excusemi.dungeonchess.fx.hand.HandView? = null
    fun attach(slots: FxSlots)
    /** Every game event. */
    fun onEvent(event: GameEvent)
    /** Shows [side]'s hand; [onPlay] gets the index of a card dropped in the middle and says whether the game took it. */
    /** [mana] of [manaMax] crystals; cards costing more are dimmed and refuse the drag. So are [blocked] ones, which would do nothing now. */
    fun showHand(side: PieceColor, cards: List<CardType>, playable: Boolean, mana: Int, manaMax: Int, blocked: Set<CardType> = emptySet(), onPlay: (Int) -> Boolean)
    /** How strong [side]'s cards are, for the next [showHand] and all that is drawn of them: 2 or 3, a plain card is not here. */
    fun versions(side: PieceColor, of: Map<CardType, Int>) {}
    /** Throws the d20 over the whole screen. [auto]: thrown for the player (Maia). [onResult] when it lies still. */
    fun showDice(side: PieceColor, auto: Boolean, t: Throw, onResult: (Int) -> Unit)
    /** Both sides of a Duel throw, one after the other; [done] when both numbers lie there. */
    fun showDuel(d: DuelThrow, done: () -> Unit)
    /** The number the next throw has to give (QA, demo); null: chance decides. */
    fun nextRoll(): Int? = null
    /** Maia throws a card in the fire: it burns where it lies. */
    fun burnCard(side: PieceColor, card: CardType) {}
    /** The Fire Dragon looks along [victim]'s [cards] and stops at [at]; [done] when everybody has seen which. */
    fun dragonPick(by: PieceColor, victim: PieceColor, cards: List<CardType>, at: Int, done: () -> Unit) = done()
    /** The played [card] lies on the table for a moment; [onShown] when it has landed (the card works then). */
    fun showCard(side: PieceColor, card: CardType, onShown: () -> Unit) = onShown()
    /** A [card] of [side] that was waiting does its work now: it lies on the table for a moment, and nothing waits for it. */
    fun cardWorks(side: PieceColor, card: CardType) {}
    /** The die on the table rolls by itself now (the player moved on, or the game ended). */
    fun hurryDice() {}
    /** The throw is not needed any more and goes away without a result. */
    fun cancelDice() {}
    /** Maia plays [card] from its hand on the screen the way a person would; [done] false when it did not land. */
    fun botPlayCard(side: PieceColor, card: CardType, done: (Boolean) -> Unit) = done(true)
    /** Maia's ghost hand points at a card's target square (where the mini map shows it); the square is lit. */
    fun botPoint(side: PieceColor, square: String) {}
    /** [side]'s playable cards jiggle once: only when a card is useful now (BUILD-SPEC 8.4). */
    fun jiggle(side: PieceColor) {}
    /** The Dungeon Master says [line] (first adventure beats), outside the moment budget. */
    fun say(line: String, side: PieceColor?) {}
    /** [white]: White's expected score 0..1, or null to hide the bar. */
    fun showEval(white: Float?)
    fun release()
}

/**
 * Sound variant choice (for the sound engine in step 2): a shuffle bag per event, so every variant plays once
 * before any repeats and never the same twice in a row.
 */
class VariantRotation(private val rnd: Random = Random.Default, private val load: (String) -> List<String>? = { null }, private val save: (String, List<String>) -> Unit = { _, _ -> }) {
    private val bags = mutableMapOf<String, ArrayDeque<String>>()
    private val last = mutableMapOf<String, String>()

    fun pick(event: String, variants: List<String>): String? {
        val choice = peek(event, variants) ?: return null
        val bag = bags.getValue(event); bag.removeFirst()
        last[event] = choice
        save(event, listOf(choice) + bag)
        return choice
    }

    /** The one [pick] will give; it stays in the bag. The bag of an earlier game is [load]ed: the last one heard, then the rest. */
    fun peek(event: String, variants: List<String>): String? {
        if (variants.isEmpty()) return null
        if (event !in bags) load(event)?.takeIf { it.isNotEmpty() }?.let { last[event] = it[0]; bags[event] = ArrayDeque(it.drop(1)) }
        var bag = bags[event]
        if (bag == null || bag.isEmpty() || bag.any { it !in variants }) {
            val fresh = variants.distinct().shuffled(rnd).toMutableList()
            // A new bag must not start with the one that just played.
            if (fresh.size > 1 && fresh.first() == last[event]) fresh.add(fresh.removeAt(0))
            bag = ArrayDeque(fresh)
            bags[event] = bag
        }
        return bag.first()
    }

    /** Small random pitch for frequent sounds (lift, place): 1 +- 3 %. */
    fun pitch(event: String): Float = if (event.startsWith("lift_") || event == Ev.PLACE || event == Ev.MOVE_QUIET) 0.97f + rnd.nextFloat() * 0.06f else 1f
}
