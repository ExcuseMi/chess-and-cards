package io.github.excusemi.dungeonchess

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The slider "Help" (UPGRADES.md, owner 2026-12-30): one control for all the help a player gets from cards.
 * Steps: none, cards, so many of them upgraded ([Rules.upgradeGap]), all of them, all of them twice.
 */
object Helping {
    const val NONE = 0; const val CARDS = 1; const val SOME = 2; const val ALL = 5; const val MOST = 6
}
/** Player [player] (1 or 2, [PlayerSetup.slot]) is helped: [step] of [Helping]. */
data class Edge(val player: Int, val step: Int) {
    /** Of an advice only, and no part of what is chosen: the level of the one who is helped, and that no help is enough. */
    var level = Rules.HELP_LEVEL; private set
    var tooFar = false; private set
    /** The levels asked for less than what everybody has: then the help does not make it even. */
    var raised = false; private set
    companion object { fun advice(rules: Rules, player: Int, level: Int, gap: Int, clock: Boolean, least: Int = Helping.NONE) =
        rules.advised(gap, clock, level).let { n -> Edge(player, n.coerceAtLeast(least)).also { it.raised = n < least } }.also { it.level = level; it.tooFar = rules.tooFar(gap, level) } }
}

/** In a game's setup: who is helped, what that is worth in points (against the computer: more than plain cards, which are in the number already), and whether it is just what the levels asked for ([Ratings.count]). */
data class Aid(val player: Int, val worth: Int, val fits: Boolean) {
    fun json(): JSONObject = JSONObject().put("player", player).put("worth", worth).put("fits", fits)
    companion object { fun of(o: JSONObject?) = o?.let { Aid(it.optInt("player", 1), it.optInt("worth"), it.optBoolean("fits")) } }
}

/** What was chosen on the slider for every pair of players (or a player and the computer), for as long as the advice is still the one it was chosen against. */
class Pairs(text: String? = null) {
    /** [who]: the id of the one who is helped, or his number for a guest. [advice]: what the levels said then. [cards]: which begin upgraded. */
    class Pick(val who: String, val step: Int, val advice: String, val cards: List<CardType> = emptyList())
    private val all = LinkedHashMap<String, Pick>()
    init { runCatching { JSONObject(text ?: "{}") }.getOrNull()?.let { o -> for (k in o.keys()) o.optJSONObject(k)?.let { p -> all[k] = Pick(p.optString("who"), p.optInt("step"), p.optString("advice"), p.optString("cards").split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }) } } }
    fun json(): JSONObject = JSONObject().also { o -> for ((k, p) in all) o.put(k, JSONObject().put("who", p.who).put("step", p.step).put("advice", p.advice).put("cards", p.cards.joinToString(",") { it.id })) }

    private fun key(n: NewGame) = if (n.two) listOf(n.who1, n.who2).sorted().joinToString("|") else n.who1 + "|" + MAIA
    private fun id(n: NewGame, player: Int) = (if (player == 1) n.who1 else n.who2).ifEmpty { "$player" }
    private fun said(n: NewGame, a: Edge?) = if (a == null || a.step == Helping.NONE) "-" else id(n, a.player) + " " + a.step
    /** What was chosen for the players of [n]; null: nothing, or the advice [a] is another one now. */
    fun of(n: NewGame, a: Edge?): Edge? = all[key(n)]?.takeIf { it.advice == said(n, a) }?.let { p -> (1..2).firstOrNull { id(n, it) == p.who }?.let { Edge(it, p.step) } }
    fun cards(n: NewGame): List<CardType> = if (n.two) all[key(n)]?.cards.orEmpty() else n.ups
    fun put(n: NewGame, e: Edge, a: Edge?) { val k = key(n); val was = all.remove(k); all[k] = Pick(id(n, e.player), e.step, said(n, a), was?.cards.orEmpty()); while (all.size > 40) all.remove(all.keys.first()) }
    fun cards(n: NewGame, e: Edge, a: Edge?, l: List<CardType>) { put(n, e, a); val k = key(n); all[k] = all.getValue(k).let { Pick(it.who, it.step, it.advice, l) } }
    fun drop(who: String) { all.keys.removeAll { who in it.split('|') } }

    companion object {
        private const val MAIA = "computer"
        private fun prefs(c: Context) = c.getSharedPreferences("ratings", Context.MODE_PRIVATE)
        fun load(c: Context) = Pairs(prefs(c).getString("help", null))
        fun save(c: Context, p: Pairs) { prefs(c).edit().putString("help", p.json().toString()).apply() }
    }
}

/** The slider belongs to this game: two players, or Card Chess against the computer. */
val NewGame.helping get() = !battle && (help == HelpChoice.ALLIES || two && help == HelpChoice.NONE)
/** What the levels ask for; null: they are not known. Against the computer never less than the cards everybody has. */
fun NewGame.advice(known: Known, rules: Rules): Edge? {
    if (!helping) return null
    if (!two) return known.bare(who1, kind, rules)?.let { Edge.advice(rules, 1, it, level - it, hourglass, Helping.CARDS) }
    val a = known.chess(who1, kind) ?: return null; val b = known.chess(who2, kind) ?: return null
    return Edge.advice(rules, if (a <= b) 1 else 2, minOf(a, b), kotlin.math.abs(a - b), hourglass)
}
/** Where the slider stands: what was chosen, else the advice, else as it always was. */
fun NewGame.edge(known: Known, pairs: Pairs, rules: Rules): Edge { val a = advice(known, rules)
    return pairs.of(this, a) ?: a ?: if (!two) Edge(1, Helping.CARDS)
        // One of the two had the cards, chosen before there was a slider.
        else if (help == HelpChoice.ALLIES && amount1 != amount2) Edge(if (amount1 == Amount.ON) 1 else 2, Helping.CARDS) else Edge(2, Helping.NONE) }

/** This game with step [e] of the slider; [cards]: which ones begin upgraded, as far as they were chosen. */
fun GameSetup.helped(rules: Rules, ng: NewGame, e: Edge, advice: Edge?, cards: List<CardType>): GameSetup {
    if (battle || practice) return this
    val v = rules.helpCards(e.step, hourglass, cards); val none = e.step == Helping.NONE
    fun one(p: PlayerSetup): PlayerSetup { val bar = p.help.eval; val his = p.slot == e.player && p.kind == PlayerKind.HUMAN
        // Without help both have what the game itself gives: in Card Chess of two that is cards for both.
        val on = if (none) twoHumans && ng.help == HelpChoice.ALLIES else his
        return p.copy(help = if (!on) rules.allies(Amount.NONE).copy(eval = bar) else if (p.help.cards) p.help else rules.allies(Amount.ON).copy(eval = bar), versions = if (his && !none) v else "") }
    // Freestyle has one number, with and without cards: there the plain cards count as help too.
    val inIt = !twoHumans && kind == Mode.ALLIES
    val aid = if (none || inIt && e.step == Helping.CARDS) null else Aid(e.player, (advice?.level ?: Rules.HELP_LEVEL).let { l -> rules.helpWorth(e.step, l) - if (inIt) rules.helpWorth(Helping.CARDS, l) else 0 }, advice == e && !advice.tooFar && !advice.raised)
    return copy(white = one(white), black = one(black), preset = null, aid = aid).capped()
}

/** "Make it even" can be asked in a plain game: chess without cards that counts like any other. */
val GameSetup.canEven get() = !battle && !practice && aid == null && joined < 0 && !white.help.cards && !black.help.cards
/** What two levels ask for in a game that is going on; null: one of them is not known. Against the computer at least cards. */
fun GameSetup.evenAdvice(rules: Rules, white: Int?, black: Int?): Edge? {
    if (white == null || black == null) return null
    if (!twoHumans) { val me = this.white.kind == PlayerKind.HUMAN; return Edge.advice(rules, this[me].slot, if (me) white else black, if (me) black - white else white - black, hourglass, Helping.CARDS) }
    return Edge.advice(rules, this[white <= black].slot, minOf(white, black), kotlin.math.abs(white - black), hourglass)
}
/** This plain game after [plies] half moves, from there on with help. */
fun GameSetup.madeEven(rules: Rules, e: Edge, advice: Edge?, plies: Int): GameSetup =
    helped(rules, NewGame(two = twoHumans, help = HelpChoice.NONE), e, advice, emptyList()).let { s -> s.copy(aid = s.aid ?: Aid(e.player, 0, false), joined = plies) }
/** The kept moment of the plain game for [next]: whoever gets cards begins with them as in a new game, his clock and what he took stay. */
fun GameSetup.evenState(state: JSONObject, next: GameSetup): JSONObject = JSONObject(state.toString()).also { o ->
    for (c in io.github.excusemi.evo.chesscore.PieceColor.entries) { val white = c == io.github.excusemi.evo.chesscore.PieceColor.WHITE; if (!next[white].help.cards || this[white].help.cards) continue
        val was = o.optJSONObject(c.name) ?: JSONObject(); o.put(c.name, JSONObject().put("fresh", true).also { n -> for (k in listOf("clock", "taken")) if (was.has(k)) n.put(k, was.get(k)) }) }
}
/** As what the game counts: made even and still lost by the one who got the help is a plain loss (owner, 01-01), so the key does not save a level. Else itself. */
fun GameSetup.counted(winner: io.github.excusemi.evo.chesscore.PieceColor?): GameSetup = if (joined < 0 || winner == null || aid == null || this[winner != io.github.excusemi.evo.chesscore.PieceColor.WHITE].slot != aid.player) this else plain()
/** Without the help that came on the way: the game that was begun. */
fun GameSetup.plain(): GameSetup {
    fun one(p: PlayerSetup) = p.copy(help = NewGame.NONE.copy(eval = p.help.eval), versions = "")
    return copy(white = one(white), black = one(black), aid = null, joined = -1)
}
