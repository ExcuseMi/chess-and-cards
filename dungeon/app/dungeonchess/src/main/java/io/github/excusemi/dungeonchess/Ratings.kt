package io.github.excusemi.dungeonchess

import android.content.Context
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** A number for every player ([Person.id]), one for each kind of game, kept on this device only. Numbers from before there were players, without a name, are under [OLD] until somebody says whose they are. */
class Ratings(text: String? = null) {
    data class Rating(val value: Int = START, val games: Int = 0)
    /** The number a kind of game began with, and how much of it is for the plain cards. */
    data class Begun(val value: Int, val plus: Int)
    /** What one game did: the new number and the difference. */
    data class Change(val mode: Mode, val value: Int, val by: Int)
    /** [name]: only in a file from before there were players. */
    class Player(val id: String, val of: Map<Mode, Rating>, val name: String? = null, /** What a kind of game begins with, instead of [START] ([start]). */ val begin: Int = START, /** What plain cards add to that in Card Chess. */ val plus: Int = 0,
        /** Where the number of a kind that was played really began. */ private val starts: Map<Mode, Begun> = emptyMap()) {
        /** What a kind of game without games begins with: enough games of real chess say more than what was found. */
        fun first(m: Mode) = if (m == Mode.BATTLE) START else (classic(m) ?: begin) + cards(m)
        /** His number of real chess, for a kind [m] without games; null: too few games. */
        fun classic(m: Mode) = of[Mode.CLASSIC]?.takeIf { m != Mode.CLASSIC && m != Mode.BATTLE && it.games >= FIRST }?.value
        private fun cards(m: Mode) = if (m == Mode.ALLIES) plus else 0
        fun begun(m: Mode) = starts[m] ?: Begun(if (m == Mode.BATTLE) START else begin + cards(m), cards(m))
        /** [begun] of every kind that was played: it stays when [begin] changes. */
        fun kept() = of.keys.associateWith(::begun)
        /** [begun] of [m] when a game of it is counted now. */
        fun with(m: Mode) = kept() + (m to (if ((of[m]?.games ?: 0) > 0) begun(m) else Begun(first(m), cards(m))))
        fun get(m: Mode) = of[m] ?: Rating(first(m)); val games get() = of.values.sumOf { it.games } }

    private val all = LinkedHashMap<String, Player>()
    /** The last games that were counted, with what they did: the same game never counts twice. */
    private val done = LinkedHashMap<String, Map<PieceColor, Change>>()

    init {
        runCatching { JSONObject(text ?: "{}") }.getOrNull()?.let { o ->
            o.optJSONArray("players")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { p -> val n = p.optString("name"); val id = if (p.has("id")) p.optString("id") else if (n.isBlank()) OLD else "name:" + Players.key(n)
                all[id] = Player(id, Mode.entries.mapNotNull { m -> p.optJSONObject(m.name)?.let { m to Rating(it.optInt("value", START), it.optInt("games")) } }.toMap(), n.takeIf { !p.has("id") }, p.optInt("begin", START), p.optInt("plus"),
                    Mode.entries.mapNotNull { m -> p.optJSONObject(m.name)?.takeIf { it.has("from") }?.let { m to Begun(it.optInt("from"), it.optInt("plus")) } }.toMap()) } }
            o.optJSONArray("done")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { d ->
                done[d.optString("id")] = PieceColor.entries.mapNotNull { c -> d.optJSONObject(c.name)?.let { c to Change(enumOr(it.optString("mode"), Mode.CLASSIC), it.optInt("value"), it.optInt("by")) } }.toMap() } }
        }
    }

    fun json(): JSONObject = JSONObject()
        .put("players", JSONArray(all.values.map { p -> JSONObject().put("id", p.id).also { o -> if (p.begin != START) o.put("begin", p.begin); if (p.plus != 0) o.put("plus", p.plus); for ((m, r) in p.of) o.put(m.name, JSONObject().put("value", r.value).put("games", r.games).apply { if (r.games > 0) p.begun(m).let { put("from", it.value); if (it.plus != 0) put("plus", it.plus) } }) } }))
        .put("done", JSONArray(done.map { (id, c) -> JSONObject().put("id", id).also { o -> for ((s, x) in c) o.put(s.name, JSONObject().put("mode", x.mode.name).put("value", x.value).put("by", x.by)) } }))

    /** What game [id] did, while it is among the last ones. */
    fun did(id: String): Map<PieceColor, Change> = done[id].orEmpty()
    val players: List<Player> get() = all.values.toList()
    /** Null: no game yet. */
    fun of(id: String): Player? = all[id]
    /** What a page says of [id] in a kind of game: null for a guest; without games it is only a starting number. */
    fun told(id: String, m: Mode): Rating? = if (id == OLD) null else of(id)?.get(m) ?: Rating()
    /** The level of [id] in a kind of game; null before the first game that counted. */
    fun level(id: String, m: Mode): Int? = if (id == OLD) null else of(id)?.get(m)?.takeIf { it.games > 0 }?.value
    fun reset(id: String) { all.remove(id) }
    /** The numbers under [from] are [to]'s. */
    fun move(from: String, to: String) { all.remove(from)?.let { all[to] = Player(to, it.of, begin = it.begin, plus = it.plus, starts = it.kept()) } }
    /** The kinds of game for which both [id] and the numbers without a name have games. */
    fun clash(id: String): List<Mode> = Mode.entries.filter { m -> (of(id)?.get(m)?.games ?: 0) > 0 && (of(OLD)?.get(m)?.games ?: 0) > 0 }
    /** The numbers without a name are [id]'s from now on; where he has his own they stay, except for the kinds in [old]. */
    fun give(id: String, old: Set<Mode>) { val o = all.remove(OLD) ?: return; val own = of(id); val c = own?.of.orEmpty(); all[id] = Player(id, o.of + c.filter { (m, r) -> r.games > 0 && (m !in old || (o.of[m]?.games ?: 0) == 0) }, begin = own?.begin ?: START, plus = own?.plus ?: 0, starts = o.kept() + own?.kept().orEmpty().filter { (m, _) -> c.getValue(m).games > 0 && (m !in old || (o.of[m]?.games ?: 0) == 0) }) }
    /** [id] is thought to be [level] strong: that is what his numbers begin with instead of [START], also those of the few games he has. Not any more after [FIRST] games: then they stand on their own, and only a kind of game that is new to him begins there. */
    fun start(id: String, level: Int, /** What plain cards are worth to him. */ cards: Int = 0) { val p = of(id) ?: Player(id, emptyMap()); if (id == OLD || p.begin == level && p.plus == cards) return
        if (p.games >= FIRST) { all[id] = Player(id, p.of, begin = level, plus = cards, starts = p.kept()); return }
        val new = Player(id, emptyMap(), begin = level, plus = cards)
        fun by(m: Mode) = new.first(m) - p.first(m)
        all[id] = Player(id, p.of.mapValues { (m, r) -> r.copy(value = (r.value + by(m)).coerceAtLeast(FLOOR)) }, begin = level, plus = cards, starts = p.kept().mapValues { (m, b) -> Begun(b.value + by(m), new.begun(m).plus) }) }
    /** What was said by hand is taken away, and it was wrong: a number more than [FAR] from what the moves say begins again there. */
    fun again(id: String, level: Int, cards: Int = 0) { val p = of(id) ?: return; if (id == OLD) return; val new = Player(id, emptyMap(), begin = level, plus = cards)
        val far = p.of.filter { (m, r) -> m != Mode.BATTLE && r.games > 0 && abs(r.value - new.first(m)) > FAR }.keys
        all[id] = Player(id, p.of.mapValues { (m, r) -> if (m in far) Rating(new.first(m), 1) else r }, begin = level, plus = cards, starts = p.kept().mapValues { (m, b) -> if (m in far) new.begun(m) else b }) }

    /** Counts game [id]: [winner] null is a draw, [level] what Maia counts as, [played]: see [played]. What it did per side, empty when it does not count. */
    fun count(id: String, s: GameSetup, winner: PieceColor?, level: Int, tookBack: Boolean, played: Boolean = true): Map<PieceColor, Change> {
        done[id]?.let { return it }
        s.counted(winner).let { if (it !== s) return count(id, it, winner, level, tookBack, played) }
        if (tookBack || !played || !counts(s)) return emptyMap()
        fun id(c: PieceColor) = s[c == PieceColor.WHITE].who
        fun human(c: PieceColor) = s[c == PieceColor.WHITE].kind == PlayerKind.HUMAN
        val was = PieceColor.entries.associateWith { c -> if (human(c)) of(id(c))?.get(s.kind) ?: Rating() else Rating(level) }
        val out = PieceColor.entries.filter(::human).associateWith { c ->
            val r = was.getValue(c); val other = was.getValue(c.opposite).value; val score = if (winner == null) 0.5 else if (winner == c) 1.0 else 0.0
            // With help from the cards winning says little about who is stronger (owner, 12-30).
            val v = s.aid?.let { a -> helped(r, if (a.fits) r.value else other + (if (s[c == PieceColor.WHITE].slot == a.player) -a.worth else a.worth), score) } ?: next(r, other, score)
            all[id(c)] = Player(id(c), (of(id(c))?.of ?: emptyMap()) + (s.kind to Rating(v, r.games + 1)), begin = of(id(c))?.begin ?: START, plus = of(id(c))?.plus ?: 0, starts = (of(id(c)) ?: Player(id(c), emptyMap())).with(s.kind))
            Change(s.kind, v, v - r.value)
        }
        done[id] = out; while (done.size > 20) done.remove(done.keys.first())
        return out
    }

    companion object {
        const val START = 600; const val FLOOR = 100; const val FIRST = 5; const val FAR = 200; const val K_FIRST = 80; const val K = 32; /** A game with help counts less. */ const val K_HELPED = 16; const val MOVES = 5
        fun expected(me: Int, other: Int) = 1 / (1 + 10.0.pow((other - me) / 400.0))
        fun next(r: Rating, other: Int, score: Double) = (r.value + (if (r.games < FIRST) K_FIRST else K) * (score - expected(r.value, other))).roundToInt().coerceAtLeast(FLOOR)
        /** After a game with help: [other] is what the opponent counted as with it, when it fitted the levels just as strong. */
        fun helped(r: Rating, other: Int, score: Double) = (r.value + K_HELPED * (score - expected(r.value, other))).roundToInt().coerceAtLeast(FLOOR)
        /** Really played: a mate, or [MOVES] moves by both sides ([plies] counts both). */
        fun played(reason: String, plies: Int) = reason == Ev.CHECKMATE || plies >= 2 * MOVES
        const val OLD = ""
        /** Everybody at the table is a player of this device: a guest does not count, and not the same one twice. */
        fun counts(s: GameSetup): Boolean { if (s.practice || s.joined >= 0) return false; val n = listOf(s.white, s.black).filter { it.kind == PlayerKind.HUMAN }.map { it.who }; return n.isNotEmpty() && n.all { it.isNotEmpty() } && n.toSet().size == n.size }
        /** Why a game does not count, as the end of a string name; null: it does. */
        fun whyNot(s: GameSetup, tookBack: Boolean, played: Boolean): String? = if (s.practice) "practice" else if (s.joined >= 0) "even" else if (!counts(s)) "guest" else if (tookBack) "back" else if (!played) "short" else null
        /** The recommended level: the one nearest to the number, from the first game that counted on. */
        fun fits(r: Rating?): Int? = r?.takeIf { it.games > 0 }?.let { x -> MaiaLevel.STEPS.minByOrNull { abs(it - x.value) } }

        private fun prefs(c: Context) = c.getSharedPreferences("ratings", Context.MODE_PRIVATE)
        fun load(c: Context) = Ratings(prefs(c).getString("ratings", null))
        /** Written at once: the app can stop right after a game. */
        fun save(c: Context, r: Ratings) { prefs(c).edit().putString("ratings", r.json().toString()).apply() }
    }
}
