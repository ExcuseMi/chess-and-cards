package io.github.excusemi.dungeonchess

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import io.github.excusemi.dungeonchess.fx.hand.CardInfo
import io.github.excusemi.dungeonchess.fx.hand.Frame

/** What version v of a card says about itself: `card_face_up_<id>` and `card_help_up_<id>` with its number ([Rules.power]); without those the words of the plain card.
 * A version that costs less says so: `card_face_less_<id>`, and one small line on its page. */
object CardText {
    /** `*what got better*` in a text of the face. */
    private const val STAR = '*'
    private fun has(c: Context, key: String) = c.resources.getIdentifier(key, "string", c.packageName) != 0
    /** A cheaper version: "2 gems" and the price of the plain card; null when it costs the same. */
    private fun price(c: Context, card: CardType, v: Int): Pair<String, Int>? { val now = CardInfo.cost(card.ordinal, v); val was = CardInfo.cost(card.ordinal, 1)
        return if (v < 2 || now >= was) null else (if (now == 1) c.getString(R.string.gems_one) else c.getString(R.string.gems_n, now)) to was }
    private fun text(c: Context, what: String, card: CardType, v: Int): String {
        // The lower price is what got better: the face says so.
        val less = "card_${what}_less_" + card.id; price(c, card, v)?.takeIf { has(c, less) }?.let { (now, was) -> return c.str(less, now.replace(' ', '\u00A0'), was) }
        val up = "card_${what}_up_" + card.id
        return if (v > 1 && has(c, up)) c.str(up, CardInfo.power(card, v)) else c.str("card_${what}_" + card.id)
    }
    fun name(c: Context, card: CardType, v: Int) = c.str("card_" + card.id) + Hand.plus(v)
    fun face(c: Context, card: CardType, v: Int) = text(c, "face", card, v).filter { it != STAR }
    fun help(c: Context, card: CardType, v: Int) = text(c, "help", card, v) + (price(c, card, v)?.let { (now, was) -> "\nnote|" + c.getString(R.string.card_less, now, was) } ?: "")
    /** The words of the face; what got better in the light of its kind. */
    fun lit(c: Context, card: CardType, v: Int): CharSequence = SpannableStringBuilder().also { b ->
        text(c, "face", card, v).split(STAR).forEachIndexed { i, s -> val from = b.length; b.append(s); if (i % 2 == 1) b.setSpan(ForegroundColorSpan(Frame.of(card.ordinal).light), from, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
}
