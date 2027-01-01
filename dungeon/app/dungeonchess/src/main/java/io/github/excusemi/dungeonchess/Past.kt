package io.github.excusemi.dungeonchess

import android.content.Context
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** One finished game of a player: small, and kept for good, also when its [Tape] has gone. */
data class Past(val id: String, /** When it ended. */ val time: Long, val mode: Mode,
                /** The other player's id; empty: a guest; null: the opponent of the app. */
                val other: String?,
                /** What the opponent counted as; 0: not known. */
                val level: Int,
                /** 1 won, 0 draw, -1 lost. */
                val result: Int, val plies: Int, val mate: Boolean,
                /** The player's level after it and the difference; null: it did not count. */
                val value: Int? = null, val by: Int? = null,
                /** Why it did not count ([Ratings.whyNot], "first"; up to 0.11 "off": levels were switched off); empty: it did, or nobody knows. */
                val why: String = "",
                /** Who the opponent of the app was; empty: a game from before 0.14, then the level tells ([Boss.old]). */
                val boss: String = "") {
    fun json(): JSONObject = JSONObject().put("v", 1).put("id", id).put("t", time).put("mode", mode.name).put("level", level).put("res", result).put("plies", plies)
        .apply { other?.let { put("other", it) }; if (mate) put("mate", true); value?.let { put("value", it).put("by", by ?: 0) }; if (why.isNotEmpty()) put("why", why); if (boss.isNotEmpty()) put("boss", boss) }
    val foe: Boss? get() = if (other != null) null else Boss.byId(boss) ?: Boss.old(level)
    /** Long enough to say something, as in the list of games. */
    val real get() = mate || plies > Replay.SHORT

    companion object {
        /** Null for a line that says nothing. */
        fun of(line: String): Past? = runCatching { val o = JSONObject(line)
            Past(o.getString("id").also { require(it.isNotEmpty()) }, o.getLong("t"), Mode.valueOf(o.getString("mode")), if (o.has("other")) o.getString("other") else null, o.optInt("level"), o.getInt("res").coerceIn(-1, 1), o.optInt("plies"), o.optBoolean("mate"),
                if (o.has("value")) o.getInt("value") else null, if (o.has("value")) o.optInt("by") else null, o.optString("why"), o.optString("boss")) }.getOrNull()

        /** What a game was for each player of this device in it; a guest keeps nothing. [did]: what [Ratings] made of it; [level]: what the app's opponent counts as; [levels]: of the two players before it. */
        fun of(id: String, time: Long, s: GameSetup, winner: PieceColor?, reason: String, plies: Int, did: Map<PieceColor, Ratings.Change>, why: String, level: (PieceColor) -> Int): Map<String, Past> =
            // A practice game is in the list by its tape only: it is no part of anybody's record.
            PieceColor.entries.filter { c -> !s.practice && s[c == PieceColor.WHITE].let { it.kind == PlayerKind.HUMAN && it.who.isNotEmpty() } }.associate { c ->
                val o = s[c != PieceColor.WHITE]; val x = did[c]
                s[c == PieceColor.WHITE].who to Past(id, time, s.kind, if (o.kind == PlayerKind.MAIA) null else o.who, level(c.opposite), if (winner == null) 0 else if (winner == c) 1 else -1, plies, reason == Ev.CHECKMATE, x?.value, x?.by, if (x == null) why else "", s.boss(c != PieceColor.WHITE)?.id.orEmpty()) }
    }
}

/**
 * The record of every player: a file per player with a line per game, only ever added to. A line that cannot be read is skipped, a file that cannot be
 * written is left alone: it never stops a game. It holds what happened, not the numbers of now ([Ratings]): taking over old numbers or starting again changes nothing here; it goes with its player.
 */
class PastBook(private val dir: File) {
    private fun file(who: String) = File(dir, who.filter { it.isLetterOrDigit() } + ".jsonl")
    /** Oldest first, every game once; with its level where one of the lines has it. */
    @Synchronized fun of(who: String): List<Past> = if (who.isEmpty()) emptyList() else runCatching { file(who).takeIf { it.isFile }?.useLines { l -> l.mapNotNull(Past::of).toList() } }.getOrNull().orEmpty()
        .groupBy { it.id }.map { (_, l) -> l.firstOrNull { it.value != null } ?: l.first() }.sortedBy { it.time }
    @Synchronized fun add(who: String, p: Past): Boolean = runCatching {
        if (who.isEmpty() || of(who).any { it.id == p.id && (it.value != null || p.value == null) }) return false
        dir.mkdirs(); val f = file(who)
        // Cut off in the middle of a line: that line is lost, not the next one too.
        val open = f.length() > 0 && java.io.RandomAccessFile(f, "r").use { it.seek(it.length() - 1); it.read() } != 10
        java.io.FileOutputStream(f, true).use { it.write(((if (open) "\n" else "") + p.json() + "\n").toByteArray()); it.fd.sync() }; true
    }.getOrDefault(false)
    @Synchronized fun drop(who: String) { if (who.isNotEmpty()) runCatching { file(who).delete() } }

    /** Once: the games from before there was a record, from the tapes that are still there; the last ones with what they did to the level. */
    @Synchronized fun fill(tapes: List<JSONObject>, ratings: Ratings, known: (String) -> Boolean) {
        val mark = File(dir, "filled"); if (mark.exists()) return
        for (o in tapes.sortedBy { it.optLong("started") }) runCatching {
            if (!o.has("result")) return@runCatching
            val s = GameSetup.parse(o.getJSONObject("setup").toString()); val id = o.getString("id"); val w = o.optString("winner")
            val by = Past.of(id, o.getLong("started") + o.optLong("ms"), s, PieceColor.entries.firstOrNull { it.name == w }, o.optString("reason"), o.optInt("plies"), ratings.did(id), "") { c -> s[c == PieceColor.WHITE].let { if (it.kind == PlayerKind.MAIA) it.elo else 0 } }
            for ((who, p) in by) if (known(who)) add(who, p)
        }
        runCatching { dir.mkdirs(); mark.writeText("1") }
    }

    companion object {
        fun open(c: Context) = PastBook(File(c.filesDir, "past"))
        /** Before the first game after the update: a tape may go when a game is over. */
        fun fill(c: Context) = Tape.writer.execute { runCatching { val p = Players.load(c); open(c).fill(Tape.list(File(c.filesDir, "replays")), Ratings.load(c)) { p.of(it) != null } } }
    }
}

/** The chart of [games] (one kind, oldest first): one column per game, week or month. [start]: where the number really began ([Ratings.Player.begun]). Without Android, for the tests. */
class Course(games: List<Past>, val zoom: Zoom, private val zone: TimeZone = TimeZone.getDefault(), private val monday: Int = Calendar.MONDAY, start: Int? = null) {
    enum class Zoom(/** Columns on the screen. */ val wide: Int) { GAMES(20), WEEKS(12), MONTHS(12) }
    /** [level] after it, or as it was where nothing counted ([fresh] false); null before the first. */
    class Column(val start: Long, val games: List<Past>, val level: Int?, val fresh: Boolean) { val won = games.count { it.result > 0 }; val lost = games.count { it.result < 0 }; val drawn = games.size - won - lost }
    val columns: List<Column>
    /** The level before the first counted game: where the line begins. */
    val began: Int?
    init {
        val games = if (start == null) games else moved(games, start)
        began = games.firstOrNull { it.value != null }?.let { it.value!! - (it.by ?: 0) }
        val out = ArrayList<Column>(); var level: Int? = null
        fun column(start: Long, l: List<Past>) { val v = l.lastOrNull { it.value != null }?.value; level = v ?: level; out += Column(start, l, level, v != null) }
        if (zoom == Zoom.GAMES) for (g in games) column(g.time, listOf(g))
        else if (games.isNotEmpty()) {
            val by = games.groupBy { start(it.time) }; val c = Calendar.getInstance(zone).apply { timeInMillis = start(games.first().time) }; val last = start(games.last().time)
            // Also those without a game: time goes on. Never endless, whatever the clock once said.
            var n = 0; while (c.timeInMillis <= last && n++ < 2000) { column(c.timeInMillis, by[c.timeInMillis].orEmpty()); c.add(if (zoom == Zoom.WEEKS) Calendar.WEEK_OF_YEAR else Calendar.MONTH, 1) }
        }
        columns = out
    }
    /** The level was found from the first games, and the number moved there: they are drawn as if it had begun there. Not when the later ones do not fit on that. */
    private fun moved(l: List<Past>, start: Int): List<Past> {
        var run = start; var n = 0; val out = ArrayList<Past>()
        for ((i, g) in l.withIndex()) { val v = g.value; if (v == null) { out += g; continue }
            if (v - (g.by ?: 0) == run) return out + l.drop(i)
            if (++n > Ratings.FIRST) return l
            run += g.by ?: 0; out += g.copy(value = run) }
        return out
    }
    private fun start(t: Long): Long = Calendar.getInstance(zone).apply {
        firstDayOfWeek = monday; timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (zoom == Zoom.MONTHS) set(Calendar.DAY_OF_MONTH, 1) else add(Calendar.DAY_OF_YEAR, -((get(Calendar.DAY_OF_WEEK) - monday + 7) % 7))
    }.timeInMillis
    /** The first column to show when [back] columns are swiped away at the right end. */
    fun first(back: Int) = (columns.size - zoom.wide - back).coerceAtLeast(0)
    val far get() = (columns.size - zoom.wide).coerceAtLeast(0)
}
