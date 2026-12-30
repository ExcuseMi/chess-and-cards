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
    /** What one game did: the new number and the difference. */
    data class Change(val mode: Mode, val value: Int, val by: Int)
    /** [name]: only in a file from before there were players. */
    class Player(val id: String, val of: Map<Mode, Rating>, val name: String? = null) { fun get(m: Mode) = of[m] ?: Rating(); val games get() = of.values.sumOf { it.games } }

    private val all = LinkedHashMap<String, Player>()
    /** The last games that were counted, with what they did: the same game never counts twice. */
    private val done = LinkedHashMap<String, Map<PieceColor, Change>>()

    init {
        runCatching { JSONObject(text ?: "{}") }.getOrNull()?.let { o ->
            o.optJSONArray("players")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { p -> val n = p.optString("name"); val id = if (p.has("id")) p.optString("id") else if (n.isBlank()) OLD else "name:" + Players.key(n)
                all[id] = Player(id, Mode.entries.mapNotNull { m -> p.optJSONObject(m.name)?.let { m to Rating(it.optInt("value", START), it.optInt("games")) } }.toMap(), n.takeIf { !p.has("id") }) } }
            o.optJSONArray("done")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { d ->
                done[d.optString("id")] = PieceColor.entries.mapNotNull { c -> d.optJSONObject(c.name)?.let { c to Change(enumOr(it.optString("mode"), Mode.CLASSIC), it.optInt("value"), it.optInt("by")) } }.toMap() } }
        }
    }

    fun json(): JSONObject = JSONObject()
        .put("players", JSONArray(all.values.map { p -> JSONObject().put("id", p.id).also { o -> for ((m, r) in p.of) o.put(m.name, JSONObject().put("value", r.value).put("games", r.games)) } }))
        .put("done", JSONArray(done.map { (id, c) -> JSONObject().put("id", id).also { o -> for ((s, x) in c) o.put(s.name, JSONObject().put("mode", x.mode.name).put("value", x.value).put("by", x.by)) } }))

    /** What game [id] did, while it is among the last ones. */
    fun did(id: String): Map<PieceColor, Change> = done[id].orEmpty()
    val players: List<Player> get() = all.values.toList()
    /** Null: no game yet. */
    fun of(id: String): Player? = all[id]
    /** What a page says of [id] in a kind of game: null for a guest; without games it is only a starting number. */
    fun told(id: String, m: Mode): Rating? = if (id == OLD) null else of(id)?.get(m) ?: Rating()
    fun reset(id: String) { all.remove(id) }
    /** The numbers under [from] are [to]'s. */
    fun move(from: String, to: String) { all.remove(from)?.let { all[to] = Player(to, it.of) } }
    /** The kinds of game for which both [id] and the numbers without a name have games. */
    fun clash(id: String): List<Mode> = Mode.entries.filter { m -> (of(id)?.get(m)?.games ?: 0) > 0 && (of(OLD)?.get(m)?.games ?: 0) > 0 }
    /** The numbers without a name are [id]'s from now on; where he has his own they stay, except for the kinds in [old]. */
    fun give(id: String, old: Set<Mode>) { val o = all.remove(OLD) ?: return; val own = of(id); val c = own?.of.orEmpty(); all[id] = Player(id, o.of + c.filter { (m, r) -> r.games > 0 && (m !in old || (o.of[m]?.games ?: 0) == 0) }) }

    /** Counts game [id]: [winner] null is a draw, [level] what Maia counts as, [played]: see [played]. What it did per side, empty when it does not count. */
    fun count(id: String, s: GameSetup, winner: PieceColor?, level: Int, tookBack: Boolean, played: Boolean = true): Map<PieceColor, Change> {
        done[id]?.let { return it }
        if (tookBack || !played || !counts(s)) return emptyMap()
        fun id(c: PieceColor) = s[c == PieceColor.WHITE].who
        fun human(c: PieceColor) = s[c == PieceColor.WHITE].kind == PlayerKind.HUMAN
        val was = PieceColor.entries.associateWith { c -> if (human(c)) of(id(c))?.get(s.kind) ?: Rating() else Rating(level) }
        val out = PieceColor.entries.filter(::human).associateWith { c ->
            val r = was.getValue(c); val v = next(r, was.getValue(c.opposite).value, if (winner == null) 0.5 else if (winner == c) 1.0 else 0.0)
            all[id(c)] = Player(id(c), (of(id(c))?.of ?: emptyMap()) + (s.kind to Rating(v, r.games + 1)))
            Change(s.kind, v, v - r.value)
        }
        done[id] = out; while (done.size > 20) done.remove(done.keys.first())
        return out
    }

    companion object {
        const val START = 600; const val FLOOR = 100; const val FIRST = 5; const val K_FIRST = 80; const val K = 32; const val MOVES = 5
        fun expected(me: Int, other: Int) = 1 / (1 + 10.0.pow((other - me) / 400.0))
        fun next(r: Rating, other: Int, score: Double) = (r.value + (if (r.games < FIRST) K_FIRST else K) * (score - expected(r.value, other))).roundToInt().coerceAtLeast(FLOOR)
        /** Really played: a mate, or [MOVES] moves by both sides ([plies] counts both). */
        fun played(reason: String, plies: Int) = reason == Ev.CHECKMATE || plies >= 2 * MOVES
        const val OLD = ""
        /** Everybody at the table is a player of this device: a guest does not count, and not the same one twice. */
        fun counts(s: GameSetup): Boolean { if (s.practice) return false; val n = listOf(s.white, s.black).filter { it.kind == PlayerKind.HUMAN }.map { it.who }; return n.isNotEmpty() && n.all { it.isNotEmpty() } && n.toSet().size == n.size }
        /** Why a game does not count, as the end of a string name; null: it does. */
        fun whyNot(s: GameSetup, tookBack: Boolean, played: Boolean): String? = if (s.practice) "practice" else if (!counts(s)) "guest" else if (tookBack) "back" else if (!played) "short" else null
        /** The recommended level: the one nearest to the number, from the first game that counted on. */
        fun fits(r: Rating?): Int? = r?.takeIf { it.games > 0 }?.let { x -> MaiaLevel.STEPS.minByOrNull { abs(it - x.value) } }

        private fun prefs(c: Context) = c.getSharedPreferences("ratings", Context.MODE_PRIVATE)
        fun load(c: Context) = Ratings(prefs(c).getString("ratings", null))
        /** Written at once: the app can stop right after a game. */
        fun save(c: Context, r: Ratings) { prefs(c).edit().putString("ratings", r.json().toString()).commit() }
    }
}
