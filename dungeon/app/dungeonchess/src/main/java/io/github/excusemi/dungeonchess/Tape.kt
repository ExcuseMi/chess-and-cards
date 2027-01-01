package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executor
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Everything that happens in one game, for watching it again (dungeon/REPLAY.md, "What is recorded"). One file with a line of JSON per moment,
 * and a small one beside it for the list. Texts are kept as key and values, throws with their numbers. It stays on this device.
 * Nothing here may ever stop a game: a fault ends the recording only.
 *
 * Lines: "t" is the time in ms since the start, "k" the kind:
 *  start (setup, position, plies already played), again (gone on after a pause), state (position and [DungeonGame.saveState]: enough to play on from here),
 *  ev (an event), see (what changed on the board, in the lights and in the texts), say, mood, sound, end.
 */
class Tape private constructor(private val dir: File, val id: String, private val run: Executor, private val clock: () -> Long, private val wall: Long) {
    private val live = File(dir, "$id.jsonl"); private val info = File(dir, "$id.json")
    private val opened = clock()
    private var before = 0L
    private var meta = JSONObject()
    private val wait = StringBuilder(); private var size = 0L; private var over = false
    /** Moves from before this sitting. */
    private var had = emptyList<Pair<String, String>>()

    private fun safe(f: () -> Unit) { if (!over) try { f() } catch (e: Exception) { over = true; fault = e } }
    private fun line(kind: String, fill: JSONObject.() -> Unit) = safe {
        val s = JSONObject().put("t", before + clock() - opened).put("k", kind).apply(fill).toString()
        synchronized(wait) { size += s.length + 1; if (size < MOST || kind == "state" || kind == "end") wait.append(s).append('\n') }
        if (synchronized(wait) { wait.length } > 32_000) flush()
    }
    /** To the disk, on the writing thread. */
    fun flush() { val s = synchronized(wait) { wait.toString().also { wait.setLength(0) } }; if (s.isNotEmpty()) run.execute { runCatching { live.appendText(s) } } }

    fun event(e: GameEvent) = line("ev") { put("id", e.id); e.side?.let { put("side", it.name) }; for ((k, v) in e.data) if (k != "title" && k != "text") plain(v)?.let { put(k, it) } }
    /** The Dungeon Master or the boss says a line because of [e]: entry [i] of the list at [path] in the texts, or a text of the app that follows from the event. */
    fun say(e: GameEvent, path: String?, i: Int?) = line("say") { put("id", e.id); e.side?.let { put("side", it.name) }; path?.let { put("path", it) }; i?.let { put("i", it) } }
    private var mood = ""
    fun mood(m: String) { if (m != mood) { mood = m; line("mood") { put("mood", m) } } }
    fun sound(event: String, set: String) = line("sound") { put("id", event); put("set", set) }

    private val seen = HashMap<String, Any?>(); private var begun = false
    /** What there is to see now: only what changed since the last time is written. */
    fun look(dg: DungeonGame, now: Long) = safe {
        if (!begun && dg.game.phase != OtbPhase.SETUP && dg.ended == null) { begun = true; state(dg.saveFen, dg.saveState(), dg) }
        val change = JSONObject()
        fun <T> note(key: String, v: T, json: (T & Any) -> Any) { if (seen[key] != v || key !in seen && v != null) { seen[key] = v; change.put(key, if (v == null) JSONObject.NULL else json(v)) } }
        note("board", dg.game.boardPlacement) { it }
        note("lights", dg.active(now)) { l -> JSONArray(l.map { a -> JSONArray().put(a.status.id).put(a.squares.joinToString(" ")).put(a.count ?: 0).put(a.turnsLeft ?: 0) }) }
        note("marks", dg.marks) { l -> JSONArray(l.map { m -> JSONArray().put(m.from ?: "").put(m.to).put(m.color) }) }
        note("status", dg.status) { it.save() }; note("detail", dg.detail) { it.save() }
        note("task", dg.task()) { JSONObject().put("side", it.side.name).put("card", it.card.id).put("msg", it.msg.save()) }
        note("move", dg.carry?.first) { it.uci }
        note("doors", dg.doorAnswer?.let { a -> Triple(a.moves.map { it.uci }, a.best, a.taken) }) { (m, b, t) -> JSONObject().put("moves", JSONArray(m)).put("best", b).put("taken", t ?: -1) }
        for (c in PieceColor.entries) { note("note_${c.name}", dg.noteFor(c, now)) { it.save() }; note("next_${c.name}", dg.nextCard(c)) { it } }
        if (change.length() > 0) line("see") { for (k in change.keys()) put(k, change.get(k)) }
    }

    /** Everything needed to go on from here: the same as is saved to continue the game. */
    fun state(fen: String, state: JSONObject, dg: DungeonGame) = safe {
        begun = true
        val moves = had + dg.game.moves.map { it.move.uci to it.pgn }
        line("state") { put("fen", fen); put("n", dg.pliesPlayed); moves.lastOrNull()?.let { put("uci", it.first) }; put("state", state) }
        dg.opening?.let { meta.put("opening", it.name).put("eco", it.eco) }; keep(moves); flush()
    }
    private fun keep(moves: List<Pair<String, String>>) {
        meta.put("ms", before + clock() - opened).put("plies", meta.optInt("from") + moves.size).put("moves", moves.joinToString(" ") { it.first }).put("san", JSONArray(moves.map { it.second }))
        val s = meta.toString(); run.execute { runCatching { write(info, s) } }
    }

    fun end(r: Review, dg: DungeonGame) = safe {
        line("state") { put("fen", dg.game.position.fen); put("n", dg.pliesPlayed); put("state", dg.saveState()) }
        line("end") {
            put("result", r.result); put("reason", r.reason); r.winner?.let { put("winner", it.name) }
        }
        meta.put("result", r.result).put("reason", r.reason); r.winner?.let { meta.put("winner", it.name) }
        keep(had + dg.game.moves.map { it.move.uci to it.pgn }); flush(); over = true
        run.execute { runCatching { pack(live); tidy(dir) } }
    }
    /** The game is left: it can go on later. */
    fun leave() { safe { flush() }; over = true; if (on === this) on = null }

    companion object {
        const val VERSION = 1; const val KEEP = 100; /** Practice games, beside those. */ const val KEEP_PRACTICE = 30; private const val MOST = 8_000_000L
        /** The game on the screen, for those who only know what they show or play. */
        @Volatile var on: Tape? = null
        /** The last thing that went wrong (tests, QA). */
        @Volatile var fault: Exception? = null
        /** One thread for all tapes, so that nothing is written out of order. */
        val writer: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "tape").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

        /** Begins the tape of game [id], or goes on with it. Call it after the game was restored. */
        fun open(dir: File, id: String, setup: GameSetup, dg: DungeonGame, run: Executor = writer, clock: () -> Long = System::nanoTime.let { n -> { n() / 1_000_000 } }, wall: Long = System.currentTimeMillis(), app: Int = 0): Tape? = try {
            dir.mkdirs()
            Tape(dir, id, run, clock, wall).apply {
                val old = runCatching { JSONObject(info.readText()) }.getOrNull()?.takeIf { it.optInt("v") == VERSION }
                val packed = File(dir, "$id.jsonl.gz")
                if (old != null) {
                    meta = old; before = old.optLong("ms"); val u = old.optString("moves").split(' ').filter { it.isNotEmpty() }; val s = old.optJSONArray("san")
                    had = u.mapIndexed { i, m -> m to (s?.optString(i) ?: m) }.take((dg.pliesPlayed - dg.game.moves.size - old.optInt("from")).coerceAtLeast(0))
                    run.execute { runCatching { if (packed.exists() && !live.exists()) { GZIPInputStream(packed.inputStream()).use { i -> live.outputStream().use { o -> i.copyTo(o) } }; packed.delete() }
                        // Cut off in the middle of a line: that line is lost, not the next one too.
                        if (live.length() > 0 && java.io.RandomAccessFile(live, "r").use { it.seek(it.length() - 1); it.read() } != 10) live.appendText("\n") } }
                    // Made even on the way: what it was stays, and from where it is another game now.
                    if (setup.joined >= 0) meta.put("even", setup.toJson())
                    line("again") { put("wall", wall); put("n", dg.pliesPlayed) }
                } else {
                    meta = JSONObject().put("v", VERSION).put("id", id).put("app", app).put("started", wall).put("setup", setup.toJson()).put("fen", dg.game.position.fen).put("from", dg.pliesPlayed)
                    line("start") { for (k in meta.keys()) put(k, meta.get(k)) }
                }
                // Games that were left and will not come back.
                run.execute { runCatching { dir.listFiles { f -> f.name.endsWith(".jsonl") && f != live }?.forEach(::pack) } }
            }
        } catch (e: Exception) { fault = e; null }

        private fun plain(v: Any?): Any? = when (v) { null -> null; is Number, is Boolean, is String -> v; is Msg -> v.save(); is Enum<*> -> v.name; is Collection<*> -> JSONArray(v.mapNotNull(::plain)); else -> v.toString() }
        private fun write(f: File, s: String) { val t = File(f.path + ".new"); t.writeText(s); t.renameTo(f) }
        private fun pack(f: File) { val t = File(f.path + ".gz.new"); GZIPOutputStream(t.outputStream()).use { o -> f.inputStream().use { it.copyTo(o) } }; if (t.renameTo(File(f.path + ".gz"))) f.delete() }

        /** The games on this device, the last one first, as their small files say. */
        fun list(dir: File): List<JSONObject> = (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f -> runCatching { JSONObject(f.readText()) }.getOrNull() }.sortedByDescending { it.optLong("started") }
        fun practice(o: JSONObject) = o.optJSONObject("setup")?.optBoolean("practice") == true
        /** Half moves played in this recording itself: a practice game begins in the middle of another one. */
        fun own(o: JSONObject) = o.optInt("plies") - (if (practice(o)) o.optInt("from") else 0)
        /** The last [KEEP] stay, and those with a star; practice games never push out others. One without a move is not kept. Called when a game is over. */
        fun tidy(dir: File) {
            val (l, empty) = list(dir).filter { !it.optBoolean("star") }.partition { own(it) > 0 }; val (tried, real) = l.partition(::practice)
            for (g in real.drop(KEEP) + tried.drop(KEEP_PRACTICE) + empty) { val id = g.optString("id"); if (id.isNotEmpty()) for (e in listOf(".json", ".jsonl", ".jsonl.gz", ".eval")) File(dir, id + e).delete() }
            dir.listFiles { f -> f.name.endsWith(".jsonl.gz") && !File(dir, f.name.removeSuffix("l.gz")).exists() }?.forEach { it.delete() }
        }
        /** Every line of a game that can be read, in order. */
        fun read(dir: File, id: String): List<JSONObject> {
            val f = File(dir, "$id.jsonl"); val s = if (f.exists()) f.inputStream() else GZIPInputStream(File(dir, "$id.jsonl.gz").inputStream())
            return s.bufferedReader().useLines { l -> l.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.toList() }
        }
    }
}
