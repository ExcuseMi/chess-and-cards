package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.Mark
import kotlin.random.Random

/** [cost]: mana to play a card of this rarity. */
enum class Rarity(val cost: Int) { COMMON(1), RARE(2), EPIC(3) }

enum class CardType(val id: String, val rarity: Rarity, val clockOnly: Boolean = false) {
    SEER("seer", Rarity.COMMON),
    DANGER_SENSE("danger_sense", Rarity.COMMON),
    ADVISOR("advisor", Rarity.COMMON),
    SHIELD("shield", Rarity.RARE),
    HOURGLASS("hourglass", Rarity.RARE, clockOnly = true),
    TIME_TRAVELLER("time_traveller", Rarity.EPIC),
    // 0.4, from CARDS-V2 (append only: the ordinal is the face number in fx/hand/CardFaces).
    FREE_LUNCH("free_lunch", Rarity.COMMON),
    STABLE_BOY("stable_boy", Rarity.COMMON),
    PITCHFORK("pitchfork", Rarity.RARE),
    MOAT("moat", Rarity.RARE),
    // 0.6.1, only in Battle ([battle]).
    ARMOUR("armour", Rarity.COMMON),
    HASTE("haste", Rarity.RARE),
    RESURRECT("resurrect", Rarity.EPIC),
    LUCKY_THROW("lucky_throw", Rarity.COMMON),
    SECOND_CHANCE("second_chance", Rarity.RARE),
    /** Normal mode: 1 gem now, 2 more at the start of the next own turn. */
    TREASURE_CHEST("treasure_chest", Rarity.COMMON),
    // 0.6.2, CARDS-V3: these replace seven hint cards ([now]).
    /** Lies on the table until there is something to win ([Hunt]). */
    AMBUSH("ambush", Rarity.COMMON),
    /** The move Maia wants to play if nothing changes. */
    SPY("spy", Rarity.COMMON),
    /** Three moves, one of them the best: found it, 2 gems back. */
    THREE_DOORS("three_doors", Rarity.COMMON),
    /** For three turns a gem for every piece that comes out for the first time. */
    MARCHING_ORDERS("marching_orders", Rarity.COMMON),
    /** Try a move, see Maia's answer, keep it or take it back. */
    CRYSTAL_BALL("crystal_ball", Rarity.RARE),
    FIRE_DRAGON("fire_dragon", Rarity.RARE),
    DOUBLE_OR_NOTHING("double_or_nothing", Rarity.RARE),
    // 0.7, BUILD-14: Battle (rules in chesscore's BattleCards).
    DUEL("duel", Rarity.COMMON),
    WOLVERINE("wolverine", Rarity.EPIC),
    RAM("ram", Rarity.COMMON),
    HAWK("hawk", Rarity.RARE),
    TELEPORT("teleport", Rarity.RARE),
    BUNNY_HOP("bunny_hop", Rarity.COMMON),
    FREEZE("freeze", Rarity.RARE),
    SPEAR("spear", Rarity.COMMON),
    BODYGUARD("bodyguard", Rarity.EPIC),
    RESCUE("rescue", Rarity.COMMON),
    PEGASUS("pegasus", Rarity.COMMON),
    NINE_LIVES("nine_lives", Rarity.RARE),
    PORCUPINE("porcupine", Rarity.COMMON),
    // 0.10, LEARN-WHY 2 and 5.
    /** This turn: lift a piece and see where it gives check, takes or attacks something ([Tracks]). */
    TRACKER("tracker", Rarity.COMMON),
    /** Make your move: good, fine or look again, and then one take-back ([Advice.weigh]). */
    SECOND_OPINION("second_opinion", Rarity.RARE),
    // 0.14, CARD-IDEAS.
    /** For three turns every piece you take pays gems ([Rules.payFor]). */
    PAYDAY("payday", Rarity.COMMON),
    // 0.15, CARD-IDEAS.
    /** Every piece of both sides that can be taken at a profit ([Tactics.dangers]). */
    LOOSE_PIECES("loose_pieces", Rarity.COMMON),
    /** Three cards on the table: the chosen one takes the place of this one in the hand. */
    PICK_A_CARD("pick_a_card", Rarity.COMMON),
    /** A full pouch buys one place more, up to [Rules.gemsMost], and an extra gem every second own turn. */
    BIGGER_POUCH("bigger_pouch", Rarity.RARE),
    // 0.15.18.
    /** This turn every piece you pick up shows how good each of its squares is ([Shades]). */
    TRUE_COLORS("true_colors", Rarity.RARE),
    // 0.16, UPGRADES.md.
    /** A card in the hand goes one version up for the rest of the game ([Hand.make]). */
    UPGRADE("upgrade", Rarity.RARE);

    /** Only Maia's next move can be known: never dealt when two people play. */
    val botOnly get() = this == SPY || this == CRYSTAL_BALL
    /** Stays on the table after it is played. */
    val stays get() = this == AMBUSH || this == SHIELD || this == MARCHING_ORDERS || this == PAYDAY
    /** The card that took the place of one from before 0.6.2 (a saved game); itself for the others. */
    val now get() = when (this) {
        FREE_LUNCH, PITCHFORK -> AMBUSH
        DANGER_SENSE, MOAT -> SHIELD
        SEER -> THREE_DOORS
        STABLE_BOY -> MARCHING_ORDERS
        TIME_TRAVELLER -> TREASURE_CHEST
        LUCKY_THROW -> SECOND_CHANCE
        else -> this
    }

    /** Battle has its own deck; none of these come in a normal game, and none of the others in Battle. */
    val battle get() = ordinal in ARMOUR_AT..ARMOUR_AT + 4 || ordinal in DUEL_AT..PORCUPINE.ordinal
    /** What it puts on a piece, for the cards that do. */
    val mark get() = when (this) { ARMOUR -> Mark.ARMOUR; NINE_LIVES -> Mark.NINE_LIVES; PORCUPINE -> Mark.PORCUPINE; FREEZE -> Mark.FREEZE; else -> null }
    /** It asks for a move or a place on the board ([io.github.excusemi.evo.chesscore.BattleCards]). */
    val moves get() = this in setOf(HASTE, RESURRECT, DUEL, WOLVERINE, RAM, HAWK, TELEPORT, BUNNY_HOP, SPEAR, BODYGUARD, RESCUE, PEGASUS)
    /** It is the move of this turn; the others leave you your own. */
    val isMove get() = moves && this != RAM && this != BODYGUARD && this != RESCUE
    /** Its answer is something on the board now ([CardSense]). */
    val looks get() = ordinal in LOOKS_AT until ARMOUR_AT
    /** Works only in some positions, so it can lie idle in a hand ([CardAnswers.useful]). */
    val position get() = looks || this == DANGER_SENSE || this == MARCHING_ORDERS || battle && mark == null && this != TELEPORT

    /** Luck cards roll the d20: low gives something small, high everything, 20 a bonus. All others work at once. */
    val luck get() = this == ADVISOR || this == AMBUSH || this == HOURGLASS || this == DOUBLE_OR_NOTHING

    private companion object { const val ARMOUR_AT = 10; const val LOOKS_AT = 6; const val DUEL_AT = 23 }
}

/** Draws random cards, rarer ones less often (weights in [Rules.cardWeights]). */
class Deck(private val rules: Rules, private val clock: Boolean, private val rnd: Random, private val battle: Boolean = false, private val people: Boolean = false) {
    /**
     * A card for a hand that holds [have]: never a type that is already there, not [gone] (just played or swapped away)
     * while there is another; of those one that is [useful] now if there is any, and of these one that is [wanted]. By weight.
     */
    fun draw(have: List<CardType> = emptyList(), gone: Set<CardType> = emptySet(), wanted: (CardType) -> Boolean = { true }, positions: Int = have.count { it.position }, useful: (CardType) -> Boolean = { true }): CardType {
        val all = rules.deck(battle, clock, people)
        // Cards that wait for the right position go stale: a hand gets no more than [Rules.positionMax] of them while another type is left.
        val free = all.filter { it !in have }.ifEmpty { all }.let { l -> if (positions < (if (battle) rules.positionMaxBattle else rules.positionMax)) l else l.filter { !it.position }.ifEmpty { l } }
        val other = free.filter { it !in gone }.ifEmpty { free }
        val good = other.filter(useful).ifEmpty { other }
        return pick(good.filter(wanted).ifEmpty { good })
    }

    /** Another card for [old]: useful and payable at once if there is one, then useful. */
    fun swap(old: CardType, have: List<CardType>, gone: Set<CardType> = emptySet(), useful: (CardType) -> Boolean, payable: (CardType) -> Boolean, positions: Int = have.count { it.position } - (if (old in have && old.position) 1 else 0)): CardType =
        draw(have + old, gone, payable, positions, useful)

    /** [n] different cards out of [from] by weight; of [gone] only when there is too little else. */
    fun offer(from: List<CardType>, gone: Set<CardType>, n: Int): List<CardType> {
        val pool = from.distinct().let { l -> l.filter { it !in gone }.takeIf { it.size >= n } ?: l }.toMutableList()
        return List(minOf(n, pool.size)) { pick(pool).also { pool -= it } }
    }

    private fun pick(pool: List<CardType>): CardType {
        var r = rnd.nextInt(pool.sumOf { rules.cardWeights.getValue(it) }.coerceAtLeast(1))
        for (c in pool) { val w = rules.cardWeights.getValue(c); if (r < w) return c; r -= w }
        return pool.first()
    }
}

/** One side's hand: cap, cooldown in own moves, limited earning. */
class Hand(val help: Help, private val rules: Rules) {
    val cards = mutableListOf<CardType>()
    /** Gems: one at the start of each own turn, up to [Help.manaMax]; [Help.manaStart] is what lies there in the first turn, that one included. */
    var mana = (help.manaStart - 1).coerceIn(0, help.manaMax)
        private set
    /** How strong each card is in this game: 2 or 3, a plain one is not here. It belongs to the type (a hand never holds two of one), so a card keeps it in the pile too. */
    val versions = HashMap<CardType, Int>()
    fun version(card: CardType) = versions[card] ?: 1
    fun make(card: CardType, v: Int) { if (v > 1) versions[card] = v.coerceAtMost(TOP) else versions -= card }
    /** Places a Bigger Pouch has added. */
    var extra = 0
    val manaMax get() = help.manaMax + extra
    /** What [card] costs in this hand: a Bigger Pouch takes all a pouch can hold. */
    fun price(card: CardType) = if (card == CardType.BIGGER_POUCH) manaMax else rules.cost(card, version(card))
    /** The place that is kept for the card that is being chosen ([CardType.PICK_A_CARD]). */
    var hold: Int? = null
    /** No room for another card. */
    val full get() = cards.size + (if (hold != null) 1 else 0) >= help.cap
    /** The chosen card comes in the kept place. */
    fun fill(card: CardType) { if (card !in cards) cards.add((hold ?: cards.size).coerceAtMost(cards.size), card); hold = null }
    /** One more chosen card has a place: in the hand, or it waits for one. */
    val room get() = !full || next == null
    /** The next chosen card: in the kept place, at the end, or it waits. */
    fun take(card: CardType) { if (hold != null || !full) fill(card) else park(card) }
    /** A chosen card goes back to the table. */
    fun drop(card: CardType) = lose(card) || (next == card).also { if (it) next = null }
    /** A continued game: the hand as it was, also one of five from before 0.6.1; no new card comes until there is room. */
    fun restore(saved: List<CardType>, m: Int) { cards.clear(); cards += saved.take(MAX_OLD); mana = m.coerceIn(0, manaMax) }
    fun copySwap(o: Hand) { swapped = o.swapped }
    /** The card at [index] burns, and [new] comes in its place (null: an old hand that was too full). */
    fun swap(index: Int, new: CardType?) { swapped = cards[index]; if (new != null) cards[index] = new else cards.removeAt(index) }
    var foundCards = 0
        private set

    val enabled get() = help.cards
    companion object {
        private const val MAX_OLD = 5
        /** The best version there is of a card (dungeon/UPGRADES.md). */
        const val TOP = 3
        /** "spy:2,shield:3" for a saved game. */
        fun save(v: Map<CardType, Int>) = v.entries.filter { it.value > 1 }.sortedBy { it.key }.joinToString(",") { "${it.key.id}:${it.value}" }
        fun versions(s: String?): Map<CardType, Int> = s.orEmpty().split(',').mapNotNull { x -> val (id, n) = x.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            CardType.entries.firstOrNull { it.id == id }?.let { c -> n.toIntOrNull()?.coerceIn(1, TOP)?.takeIf { it > 1 }?.let { c to it } } }.toMap()
        /** What stands after the name of version [v]: nothing, "+" or "++". */
        fun plus(v: Int) = "+".repeat((v - 1).coerceIn(0, TOP - 1))
    }

    /** Why [card] cannot be paid yet and in how many moves it can, or null. */
    fun short(card: CardType, /** On the own turn the next gem comes after a move, else at once. */ mine: Boolean = true): Msg? {
        val c = price(card); val wait = c - mana; val moves = if (mine) wait else wait - 1
        return if (wait <= 0) null else if (c > manaMax) Msg("gems_never", "card_" + card.id, c, manaMax) else if (wait == 1) Msg(if (moves == 0) "gems_short_next" else "gems_short_one", "card_" + card.id) else if (moves == 1) Msg("gems_short_soon", "card_" + card.id, wait) else Msg("gems_short", "card_" + card.id, wait, moves)
    }
    fun affordable(card: CardType) = price(card) <= mana

    /** The hand as it is now, for a card that may still be taken back. */
    class Kept(val cards: List<CardType>, val mana: Int, val next: CardType?, val played: CardType?)
    fun keep() = Kept(cards.toList(), mana, next, played)
    fun back(k: Kept) { cards.clear(); cards += k.cards; mana = k.mana; next = k.next; played = k.played }

    /** As many cards a turn as the gems allow (0.6.1). */
    fun canPlay() = enabled && cards.any(::affordable)

    /** False when the hand is full: the card burns. */
    fun add(card: CardType): Boolean {
        if (!enabled || full) return false
        cards += card
        return true
    }

    fun deal(deck: Deck, never: List<CardType> = emptyList(), useful: (CardType) -> Boolean = { true }): List<CardType> =
        (0 until help.startCards.coerceAtMost(help.cap)).mapNotNull { deck.draw(cards + never, positions = cards.count { it.position }, useful = useful).takeIf { add(it) } }

    /** Crystals from a dice reward; returns how many fitted. */
    fun gainMana(n: Int): Int { val g = n.coerceAtMost(manaMax - mana).coerceAtLeast(0); mana += g; return g }

    /** Gems staked, or paid back after a take-back. */
    fun spend(n: Int) { mana = (mana - n).coerceIn(0, manaMax) }
    /** Fire Dragon: a card leaves this hand, or comes back when the turn is taken back. */
    fun lose(card: CardType) = cards.remove(card)
    fun regain(card: CardType) { if (card !in cards) home(card) }
    /** Where the played cards were: a take-back puts them there again. */
    private val places = HashMap<CardType, Int>()
    private fun home(card: CardType) { cards.add((places[card] ?: cards.size).coerceAtMost(cards.size), card) }

    /** A card earned with a full hand waits here and joins the hand when a place is free. */
    var next: CardType? = null
        private set
    /** Every type that is hers already, the waiting one too: none of them is drawn again. */
    val held get() = cards + listOfNotNull(next)
    /** The types played last and swapped away last: not the next ones to come. */
    var played: CardType? = null; var swapped: CardType? = null
    val gone get() = setOfNotNull(played, swapped)
    fun park(card: CardType): Boolean { if (!enabled || next != null) return false; next = card; return true }

    /** Plays the card at [index]; null when not allowed now. */
    fun play(index: Int): CardType? {
        if (!enabled || index !in cards.indices || !affordable(cards[index])) return null
        mana -= price(cards[index])
        val c = cards.removeAt(index); played = c; places[c] = index
        if (c == CardType.PICK_A_CARD) hold = index
        slid = next?.takeIf { !full }?.also { cards += it; next = null }
        return c
    }
    /** The waiting card that came into the place of the one played last. */
    private var slid: CardType? = null

    /** A card that was played but turned out free (natural 20). The card that took its place waits again; a full hand never eats it. */
    fun giveBack(card: CardType) { if (card == CardType.PICK_A_CARD) hold = null
        if (card !in cards) { slid?.takeIf { full && next == null && it in cards }?.let { cards -= it; next = it }; if (!full || !park(card)) home(card) }; slid = null; mana = (mana + price(card)).coerceAtMost(manaMax) }

    /** A take-back: the card of that turn comes home with its gems, also into a full hand; a twin that came meanwhile stays the only one. */
    fun refund(card: CardType) { if (card == CardType.PICK_A_CARD) hold = null; if (card !in cards) home(card); mana = (mana + price(card)).coerceAtMost(manaMax) }

    /** Earning a card for finding a threat yourself: at most [Rules.foundCardsMax] per game. */
    fun mayEarnFound() = enabled && help.earning && foundCards < rules.foundCardsMax
    fun earnedFound() { foundCards++ }
}

/** What a throw gives: 1-9 [LOW], 10-19 [HIGH], 20 [TOP]. */
enum class RollTier { LOW, HIGH, TOP }

data class RollResult(val roll: Int, val tier: RollTier) {
    val eventId get() = when {
        roll >= 20 -> Ev.CRIT
        roll == 1 -> Ev.FUMBLE
        tier == RollTier.LOW -> Ev.ROLL_LOW
        else -> Ev.ROLL_HIGH
    }
}

/** The d20 of the luck cards. */
object D20 {
    fun result(roll: Int, rules: Rules = Rules(), version: Int = 1): RollResult {
        val r = roll.coerceIn(1, 20)
        val (low, mid) = rules.luck(version)
        return RollResult(r, if (r <= low) RollTier.LOW else if (r <= mid) RollTier.HIGH else RollTier.TOP)
    }
}
