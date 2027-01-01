package io.github.excusemi.dungeonchess

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.json.JSONArray
import org.json.JSONObject

/** Somebody who plays on this device. [id] never changes and is what his numbers, games and saved game hang on; the name can change. */
data class Person(val id: String, val name: String, val pic: String,
    /** His last opponent, side and help ([NewGame.own]); null: nothing chosen yet. */
    val choices: JSONObject? = null,
    /** Language, brightness and sound as he left them ([Device]). */
    val device: JSONObject? = null,
    /** How strong he is, said by hand; null: the app finds out ([Known]). */
    val level: Int? = null)

/** The players of this device, at most [MAX]. A guest is nobody: the id is empty and nothing is kept. */
class Players(text: String? = null) {
    private val all = LinkedHashMap<String, Person>()
    /** Whose the numbers from before there were players are ([Ratings.OLD]) was asked; the page still shows them. */
    var asked = false

    init {
        runCatching { JSONObject(text ?: "{}") }.getOrNull()?.let { o ->
            asked = o.optBoolean("asked")
            o.optJSONArray("list")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { p -> val id = p.optString("id")
                if (id.isNotEmpty()) all[id] = Person(id, p.optString("name"), p.optString("pic"), p.optJSONObject("choices"), p.optJSONObject("device"), if (p.has("level")) p.optInt("level") else null) } }
        }
    }

    fun json(): JSONObject = JSONObject().put("asked", asked).put("list", JSONArray(all.values.map { p ->
        JSONObject().put("id", p.id).put("name", p.name).put("pic", p.pic).also { o -> p.choices?.let { o.put("choices", it) }; p.device?.let { o.put("device", it) }; p.level?.let { o.put("level", it) } } }))

    val list: List<Person> get() = all.values.toList()
    val full get() = all.size >= MAX
    fun of(id: String): Person? = all[id]
    fun named(name: String): Person? = all.values.firstOrNull { key(it.name) == key(name) }
    /** Why [name] cannot be the name of [id] (null: a new player), as the end of a string name; null: it can. */
    fun wrong(name: String, id: String? = null): String? = if (name.isBlank()) "empty" else named(name)?.takeIf { it.id != id }?.let { "same" }
    fun add(name: String, pic: String = freePic()): Person = Person("p" + java.util.UUID.randomUUID().toString().take(8), name.trim(), pic).also { all[it.id] = it }
    fun put(p: Person) { if (p.id in all) all[p.id] = p }
    fun remove(id: String) { all.remove(id) }
    /** A picture nobody has yet. */
    fun freePic() = PlayerPics.ALL.keys.let { k -> k.firstOrNull { p -> all.values.none { it.pic == p } } ?: k.first() }

    /** Who [id] is now: with the name he has today; one who was removed is a guest. Without an id a known [name] still counts (from before 0.8). */
    fun who(id: String, name: String): Pair<String, String> = (of(id) ?: (if (id.isEmpty() && name.isNotBlank()) named(name) else null))?.let { it.id to it.name } ?: ("" to (if (id.isEmpty()) name else ""))
    private fun one(p: PlayerSetup): PlayerSetup { if (p.kind == PlayerKind.MAIA) return p; val w = who(p.who, p.name); return p.copy(who = w.first, name = w.second) }
    fun resolve(s: GameSetup) = s.copy(white = one(s.white), black = one(s.black))
    fun resolve(n: NewGame): NewGame { val a = who(n.who1, n.name1); var b = who(n.who2, n.name2); if (b.first.isNotEmpty() && b.first == a.first) b = "" to ""; return n.copy(who1 = a.first, name1 = a.second, who2 = b.first, name2 = b.second) }

    companion object {
        const val MAX = 8
        fun key(n: String) = n.trim().lowercase()

        /** From 0.7: every name that has numbers or was filled in becomes a player and keeps them; numbers without a name stay apart. */
        fun from(ratings: String?, names: List<String>): Pair<Players, Ratings> {
            val r = Ratings(ratings); val p = Players()
            for (x in r.players) x.name?.takeIf { it.isNotBlank() }?.let { n -> r.move(x.id, p.add(n).id) }
            for (n in names) if (p.wrong(n) == null) p.add(n)
            return p to r
        }

        private fun prefs(c: Context) = c.getSharedPreferences("ratings", Context.MODE_PRIVATE)
        @Synchronized fun load(c: Context): Players {
            prefs(c).getString("players", null)?.let { return Players(it) }
            val old = NewGame.names(c)
            val (p, r) = from(prefs(c).getString("ratings", null), old)
            // Who played here before knows the first explanation.
            val first = First.prefs(c); val games = maxOf(first.getInt("games_seat_white", 0), first.getInt("games_seat_black", 0))
            first.edit().also { e -> for (x in p.list) e.putInt("games_" + x.id, games) }.commit()
            Saved.move(c, p)
            // Both at once: never the players without their numbers.
            prefs(c).edit().putString("players", p.json().toString()).putString("ratings", r.json().toString()).commit()
            return p
        }
        @Synchronized fun save(c: Context, p: Players) { prefs(c).edit().putString("players", p.json().toString()).apply() }

        /** The old numbers without a name are [id]'s; [old]: the kinds of game where they replace his own. A game that waits without a name goes along. */
        @Synchronized fun claim(c: Context, id: String, old: Set<Mode>) {
            val p = load(c); val who = p.of(id) ?: return
            Ratings.load(c).let { it.give(id, old); Ratings.save(c, it) }
            First.same(c, id); Saved.give(c, who)
        }
        /** Everything of [id] goes: his numbers, his choices and the game that waits. */
        @Synchronized fun drop(c: Context, id: String) {
            Ratings.load(c).let { it.reset(id); Ratings.save(c, it) }; Levels.load(c).let { it.drop(id); Levels.save(c, it) }; Pairs.load(c).let { it.drop(id); Pairs.save(c, it) }
            load(c).let { it.remove(id); save(c, it) }
            First.prefs(c).edit().remove("stage_$id").remove("games_$id").apply(); Saved.drop(c, id); PastBook.open(c).drop(id); FactBook.open(c).drop(id)
        }
    }
}

/** How far each player is with the first explanation; a guest by the side he plays, as before there were players. */
object First {
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("first", Context.MODE_PRIVATE)
    fun key(s: GameSetup, white: Boolean) = s[white].who.ifEmpty { if (white) "seat_white" else "seat_black" }
    /** The line [key] of "ui.first" for pieces that are moved on the [screen], not lifted; null: nothing to say there. */
    fun line(key: String, screen: Boolean): String? = if (!screen) key else when (key) { "lift", "targets", "danger" -> key + "_screen"; "bot" -> null; else -> key }
    /** A phone, the very first start: the game waits until it is known where it is played ([BoardChoice]). */
    fun waits(c: Context) = prefs(c).getBoolean("waits", false)
    fun waits(c: Context, on: Boolean) = prefs(c).edit().putBoolean("waits", on).apply()
    /** [id] has not seen it yet. */
    fun fresh(c: Context, id: String) = prefs(c).edit().putInt("stage_$id", 0).putInt("games_$id", 0).apply()
    /** [id] is the one who played here without a name. */
    fun same(c: Context, id: String) = prefs(c).let { p -> p.edit().putInt("stage_$id", p.getInt("stage_seat_white", 2)).putInt("games_$id", maxOf(p.getInt("games_seat_white", 0), p.getInt("games_seat_black", 0))).apply() }
}

/** The games that wait: one for every player (a game of two is with the first of them), one for guests. */
object Saved {
    private fun prefs(c: Context) = c.getSharedPreferences("game", Context.MODE_PRIVATE)
    private const val KEY = "resume"
    private fun humans(s: GameSetup) = listOf(s.white, s.black).filter { it.kind == PlayerKind.HUMAN }.sortedBy { it.slot }
    fun key(s: GameSetup) = humans(s).firstOrNull()?.who.orEmpty().let { if (it.isEmpty()) KEY else KEY + "_" + it }
    fun put(c: Context, s: GameSetup, game: JSONObject) = prefs(c).edit().putString(key(s), game.toString()).apply()
    /** Game [id] is over; another one that waits in its place stays. */
    fun remove(c: Context, s: GameSetup, id: String) { if (at(c, s)?.optString("id", id) == id) prefs(c).edit().remove(key(s)).apply() }
    /** The game that a new one of [s] takes the place of once a move is made in it. */
    fun at(c: Context, s: GameSetup): JSONObject? = read(prefs(c).getString(key(s), null))
    private fun read(t: Any?) = (t as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
    private fun setup(o: JSONObject) = GameSetup.parse(o.optJSONObject("setup")?.toString())
    private fun all(c: Context) = prefs(c).all.filterKeys { it == KEY || it.startsWith(KEY + "_") }.mapNotNull { (k, t) -> read(t)?.let { k to it } }
    fun byId(c: Context, id: String): JSONObject? = all(c).firstOrNull { it.second.optString("id") == id }?.second
    /** The game of [who] that waits: his own, else one he plays with somebody; "": a guest's. */
    fun of(c: Context, who: String): JSONObject? = if (who.isEmpty()) read(prefs(c).getString(KEY, null))
        else read(prefs(c).getString(KEY + "_" + who, null)) ?: all(c).firstOrNull { (_, o) -> humans(setup(o)).any { it.who == who } }?.second
    private fun place(c: Context, s: GameSetup, o: JSONObject) { o.put("setup", s.toJson()); prefs(c).edit().remove(KEY).putString(key(s), o.toString()).commit() }
    /** From 0.7: the one saved game goes to the player with that name. */
    fun move(c: Context, p: Players) { val o = of(c, "") ?: return; p.resolve(setup(o)).takeIf { key(it) != KEY }?.let { place(c, it, o) } }
    fun give(c: Context, to: Person) {
        val o = of(c, "") ?: return; val s = setup(o); val me = humans(s).singleOrNull()?.takeIf { it.who.isEmpty() && it.name.isEmpty() } ?: return
        if (prefs(c).contains(KEY + "_" + to.id)) return
        val x = me.copy(who = to.id, name = to.name); place(c, if (s.white === me) s.copy(white = x) else s.copy(black = x), o)
    }
    fun drop(c: Context, who: String) = prefs(c).edit().also { e -> for ((k, o) in all(c)) if (humans(setup(o)).any { it.who == who }) e.remove(k) }.commit()
}

/** What the device itself is set to, kept with the player who set it. */
object Device {
    /** The die rolls by itself. */
    const val DICE = "dice_auto"
    /** The pieces and the board on the screen as the Evo's, not the wooden ones ([PieceArt.Look]). Until somebody chooses: the Evo's on an Evo, wood beside an Air and on a phone (owner 2026-12-30; a new name, so that everybody begins with that). */
    const val EVO = "set_of_evo"
    fun evo(c: Context) = !AidlBoard.choice(c)
    /** For [p]: the one this device is set to ([first]) as it is now, another player as he left it. */
    fun rolls(c: Context, p: PlayerSetup, first: Boolean) = p.kind == PlayerKind.HUMAN && if (first) AppPrefs.of(c).getBoolean(DICE, false) else p.who.isNotEmpty() && Players.load(c).of(p.who)?.device?.optBoolean(DICE) == true
    fun now(c: Context): JSONObject = AppPrefs.of(c).let { s -> JSONObject().put("lang", AppCompatDelegate.getApplicationLocales().toLanguageTags())
        .put("bright", s.getFloat(Bright.KEY, Bright.DEFAULT).toDouble()).put(DICE, s.getBoolean(DICE, false)).put(EVO, s.getBoolean(EVO, evo(c))) }
    fun use(c: Context, o: JSONObject) {
        AppPrefs.of(c).edit().putFloat(Bright.KEY, o.optDouble("bright", Bright.DEFAULT.toDouble()).toFloat()).putBoolean(DICE, o.optBoolean(DICE)).putBoolean(EVO, o.optBoolean(EVO, evo(c))).apply(); PieceArt.choose(c)
        val lang = o.optString("lang"); if (lang != AppCompatDelegate.getApplicationLocales().toLanguageTags()) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
    }
}
