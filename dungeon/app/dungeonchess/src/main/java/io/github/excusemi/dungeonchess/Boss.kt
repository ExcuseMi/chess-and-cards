package io.github.excusemi.dungeonchess

import android.content.Context
import android.content.ContextWrapper

/**
 * Who sits at the other side of the table: one boss for every few levels of Maia. A game keeps the one it was made with ([GameSetup.foe], [Past.boss]). The picture of each is in [io.github.excusemi.dungeonchess.fx.table.Boss],
 * the name with its article in the string boss_<id> ("de Leeuw", "the Lion"). A text that names him has {boss}, or {Boss} where a sentence begins.
 */
data class Boss(val id: String, val level: Int, /** Two who sit there together and play in turns ([Turns]): their ids. */ val both: List<String> = emptyList()) {
    val medal get() = "medal_boss_$id"
    /** The string with his name. */
    val key get() = "boss_$id"
    val pair get() = both.isNotEmpty()
    /** Without the article, for a plate or a list. Two have only their names: "Poe and Sky". */
    fun label(c: Context) = c.str(key).let { if (pair) it else it.substringAfter(' ') }
    /** The string with the name of one of the two; without a pair his own. */
    fun keyOf(n: Int?) = if (n != null && pair) "boss_" + both[n] else key

    /** A screen that knows who sits there; null with two players. */
    interface Table { val opponent: Boss?; /** The string with the name of who plays now: of two brothers one, so that every sentence about him is right. */ val player: String? get() = opponent?.key }

    companion object {
        val RAT = Boss("rat", 600)
        val BULL = Boss("bull", 1400)
        /** The owner's two cats, brothers: Poe is bold, Sky is calm. */
        val CATS = Boss("cats", 1600, listOf("poe", "sky"))
        private val GOAT = Boss("goat", 1000); private val DRAGON = Boss("dragon", 2200)
        /** Who can be chosen now. */
        val ALL = listOf(RAT, Boss("toad", 800), GOAT, Boss("boar", 1200), BULL, CATS, Boss("bear", 1800), Boss("tiger", 2000), DRAGON)
        /** Up to 0.13: who sat there in a game that does not name him. 1600 and 1700 were the Bull until the brothers took them over ([old]). */
        private val OLD = listOf(RAT, Boss("boar", 800), GOAT, Boss("toad", 1200), BULL, CATS, Boss("lion", 1800), DRAGON)
        /** Also the Lion, who only sits at games from before 0.14. */
        val KNOWN = ALL + OLD.filter { o -> ALL.none { it.id == o.id } }
        fun byId(id: String) = KNOWN.firstOrNull { it.id == id }
        /** Who it was in a game from before 0.14; [pair]: played when the brothers were already there. */
        fun old(elo: Int, pair: Boolean = false) = (OLD.lastOrNull { elo >= it.level } ?: RAT).let { if (it.pair && !pair) BULL else byId(it.id)!! }
        /** The boss of this strength: the strongest that is not above it. */
        fun of(elo: Int) = ALL.lastOrNull { elo >= it.level } ?: RAT

        /** The one place where the name goes into a text. [name]: with its article. */
        fun fill(text: String, name: () -> String): String = if ('{' !in text) text else name().let { text.replace("{boss}", it).replace("{Boss}", it.start()) }
        /** The same with the boss of the game on the screen [c] belongs to; where none is known "your opponent". */
        fun fill(text: String, c: Context): String = fill(text) { c.getString(c.resources.getIdentifier(at(c)?.player ?: "boss_unknown", "string", c.packageName)) }

        private fun at(c: Context): Table? { var x: Context? = c; while (x != null) { if (x is Table) return x; x = (x as? ContextWrapper)?.baseContext }; return null }
    }
}

/** Two at one table: each plays [EACH] of their own moves, then the brother goes on. Only the number of moves counts, so taking back, going on later and looking back all agree. */
object Turns {
    const val EACH = 10
    /** Who (0 or 1) makes the move after [plies] half moves, or made the last one while the other side is to move; [first] began. */
    fun at(first: Int, plies: Int, white: Boolean) = (first + (plies - (if (white) 0 else 1)).coerceAtLeast(0) / 2 / EACH) % 2
}

/** The sentence [id] with a name in it, for two: "Poe and Sky win". */
fun Context.forTwo(id: Int, two: Boolean) = if (two) resources.getIdentifier(resources.getResourceEntryName(id) + "_two", "string", packageName) else id

/** At the start of a sentence. */
fun String.start() = replaceFirstChar { it.uppercase() }
