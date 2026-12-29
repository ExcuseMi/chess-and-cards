package io.github.excusemi.dungeonchess

/** What Maia knows when it considers a card. Expected scores are its own, 0..1. */
data class BotView(
    val hand: List<CardType>,
    val mayPlay: Boolean,
    val expected: Float,
    /** Its expected score before its own last move (null on the first move). */
    val expectedBefore: Float?,
    val dangers: Int,
    /** Its intended move fails the blunder check. */
    val riskyMove: Boolean,
    val shieldActive: Boolean,
    val clock: Boolean,
    val secondsLeft: Int?,
    /** Position cards of its hand with something to show now ([CardSense.useful]). */
    val useful: Set<CardType> = emptySet(),
    /** Treasure Chest fits, and a card in the hand costs more than she has. */
    val saving: Boolean = false,
)

/**
 * Simple card policy for Maia: Hourglass when low on time, Shield before a risky move, a fork or a free piece when there
 * is one, Advisor when the eval is dropping or bad, Three Choices when not better, Ambush as soon as none sleeps, then
 * Fire Dragon, Payday when there is something to take, and Marching Orders; Treasure Chest and Double or Nothing when she saves for a dearer card. ([BotView.useful]:
 * the game says which do something; the seven old cards are only in games with an own deck.)
 */
object BotPolicy {
    fun choose(v: BotView): CardType? {
        if (!v.mayPlay || v.hand.isEmpty()) return null
        fun has(c: CardType) = c in v.hand
        fun use(c: CardType) = has(c) && c in v.useful
        val dropping = v.expectedBefore != null && v.expectedBefore - v.expected >= 0.10f
        return when {
            v.clock && has(CardType.HOURGLASS) && (v.secondsLeft ?: Int.MAX_VALUE) < 60 -> CardType.HOURGLASS
            v.riskyMove && !v.shieldActive && has(CardType.SHIELD) -> CardType.SHIELD
            use(CardType.PITCHFORK) -> CardType.PITCHFORK
            use(CardType.FREE_LUNCH) -> CardType.FREE_LUNCH
            has(CardType.ADVISOR) && (dropping || v.expected < 0.40f) -> CardType.ADVISOR
            has(CardType.DANGER_SENSE) && v.dangers > 0 -> CardType.DANGER_SENSE
            use(CardType.MOAT) && v.expected < 0.5f -> CardType.MOAT
            use(CardType.STABLE_BOY) -> CardType.STABLE_BOY
            has(CardType.SEER) && v.expected < 0.45f -> CardType.SEER
            use(CardType.THREE_DOORS) && v.expected < 0.5f -> CardType.THREE_DOORS
            has(CardType.TREASURE_CHEST) && v.saving -> CardType.TREASURE_CHEST
            use(CardType.AMBUSH) -> CardType.AMBUSH
            use(CardType.FIRE_DRAGON) -> CardType.FIRE_DRAGON
            use(CardType.PAYDAY) -> CardType.PAYDAY
            use(CardType.MARCHING_ORDERS) -> CardType.MARCHING_ORDERS
            use(CardType.DOUBLE_OR_NOTHING) && v.saving -> CardType.DOUBLE_OR_NOTHING
            else -> null
        }
    }

    /**
     * Another one after [first] in the same turn, only when it clearly helps: more time and then a card as usual, or, far
     * behind, a Shield after a hint. Never more than two.
     */
    fun second(v: BotView, first: CardType): CardType? = when {
        first == CardType.HOURGLASS -> choose(v.copy(clock = false))
        v.mayPlay && first != CardType.SHIELD && v.expected < 0.35f && !v.shieldActive && CardType.SHIELD in v.hand -> CardType.SHIELD
        else -> null
    }
}
