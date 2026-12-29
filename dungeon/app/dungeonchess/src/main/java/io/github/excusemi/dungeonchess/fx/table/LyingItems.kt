package io.github.excusemi.dungeonchess.fx.table

import io.github.excusemi.dungeonchess.CardType
import io.github.excusemi.dungeonchess.DungeonGame

/** What a [LyingRow] shows, without the drawing: it follows [DungeonGame.lying]. A card that is not there any more plays its end and is gone after [GONE_MS] at most, drawn or not. */
class LyingItems {
    enum class S { IN, LIE, SPRING, OUT }
    class Item(var l: DungeonGame.Lying) { var s = S.IN; var age = 0f; val blink = 3f + 3f * Math.random().toFloat(); var burn: Any? = null; var shown = 0f; var swapped = false; /** Since when it does not lie there any more. */ var left = -1L
        /** It works since [workAt] (0: not now); [due]: it still has to; [leaves]: after that it is used up; [gems] fly from it. */
        var workAt = 0L; /** Where it is drawn now, in a stack: x, y and size; it slides when another comes or goes. */ var at: FloatArray? = null; /** Since when its number is one lower. */ var pulseAt = 0L; var due = false; var leaves = false; var gems = 0
        val works get() = due || workAt > 0
        val lies get() = (s == S.IN || s == S.LIE) && !leaves }
    val items = ArrayList<Item>()

    /** What the game says lies there. True: something is on its way out. */
    fun set(now: List<DungeonGame.Lying>, at: Long): Boolean {
        for (i in items) if (i.lies && now.none { it.card == i.l.card }) { if (i.works) { i.leaves = true; i.left = at } else end(i, S.OUT, at) }
        for (l in now) {
            val i = items.firstOrNull { it.l.card == l.card && it.lies }
            if (i == null) { items.removeAll { it.l.card == l.card && (it.s == S.OUT || it.leaves) }; items += Item(l) } else if (i.l != l) { if ((l.left ?: 0) < (i.l.left ?: 0)) i.pulseAt = at; i.l = l }
        }
        items.sortBy { it.l.card != CardType.AMBUSH }
        return tidy(at) || items.any { !it.lies }
    }

    /** The fox leaps: the one that lies there, or that was just told to go; never one that leaps already. */
    fun spring(at: Long): Boolean {
        val foxes = items.filter { it.l.card == CardType.AMBUSH }
        end(foxes.firstOrNull { it.lies } ?: foxes.firstOrNull { it.s == S.OUT } ?: return false, S.SPRING, at); return true
    }

    /** [card] does something now ([gems]: that many come from it). One that was just used up with this lies there until it has shaken. Null: it is not there. */
    fun work(card: CardType, gems: Int, at: Long): Item? {
        val i = items.firstOrNull { it.l.card == card && it.lies } ?: items.firstOrNull { it.l.card == card && it.s != S.SPRING } ?: return null
        if (i.s == S.OUT) { i.s = S.LIE; i.age = 0f; i.leaves = true; i.left = at }
        i.due = true; i.gems += gems; return i
    }
    /** The shake is over. */
    fun worked(i: Item, at: Long) { i.workAt = 0; i.gems = 0; if (i.leaves && !i.due) { i.leaves = false; end(i, S.OUT, at) } }

    private fun end(i: Item, s: S, at: Long) { i.s = s; i.age = 0f; i.left = at }

    /** Takes away what should have been gone. */
    fun tidy(at: Long): Boolean = items.removeAll { !it.lies && at - it.left >= GONE_MS }

    companion object { const val GONE_MS = 3000L }
}
