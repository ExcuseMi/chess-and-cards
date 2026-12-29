package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.LedFrame

/**
 * All timing of the board's lights. The Evo disturbs its own picture when a new one arrives while it refreshes (owner's
 * video of 0.4: dark flashes, a ring one square off), so there are few updates, on one beat, and no fades.
 */
object LedTiming {
    /** At least this long between two pictures in normal play. */
    const val GAP_MS = 250L
    /** The board never says whether it got a picture, so the same one goes again after this long. */
    const val AGAIN_MS = 2000L
    /** From this many squares on a picture is a big one: a moved piece makes it go again only once, this long after, and not when a new picture came in between. */
    const val BIG = 10
    const val BIG_AGAIN_MS = 1000L
    /** One step of the light along a move: at most about 8 pictures a second. */
    const val TRAIL_STEP_MS = 120L
    /** The same for a trail frame, with room for a late timer. */
    const val TRAIL_GAP_MS = 110L
    /** A move that still has to be done: a light runs along it this often, and the squares between stay lit this much. Below [LOW] a ring falls apart. */
    const val WAY_EVERY_MS = 10_000L
    const val WAY_SOFT = 0.4f
    /** King and rook in gold after castling. */
    const val CASTLE_MS = 800L
    /** Everything that blinks does so on this beat, so two blinking lights change together. */
    const val BEAT_MS = 1000L
    const val ON_MS = 600L
    /** The tail of a running light: below about 0.4 a ring falls apart into segments. */
    const val LOW = 0.45f

    /** The lit part of the beat. */
    fun on(now: Long) = now % BEAT_MS < ON_MS
}

/** How bright the lights on the board are: the colour times this. The whole way up is the player's own choice; the battery pays for it. */
object Bright {
    const val KEY = "brightness"
    const val DEFAULT = 0.35f
    /** The player chooses 1 to [STEPS]: tenths of the full light. */
    const val STEPS = 10
    /** The step nearest to [b], halves up. What was saved in between stays as it is until the player moves the slider. */
    fun step(b: Float) = ((kotlin.math.round(b * 100).toInt() + 5) / 10).coerceIn(1, STEPS)
    fun light(step: Int) = step / 10f
    /** What goes to the board. */
    fun of(f: LedFrame, k: Double): LedFrame {
        fun part(c: Int, s: Int): Int { val v = ((c shr s) and 255) * k + 1e-4; return v.toInt().coerceIn(0, 255) shl s }
        return LedFrame(IntArray(64) { i -> val c = f[i]; part(c, 16) or part(c, 8) or part(c, 0) })
    }
}

/**
 * Decides when a picture goes to the board: when it differs from the last one sent, or that one is [LedTiming.AGAIN_MS] old, or a piece moved ([touched]);
 * never sooner than the gap allows, and the newest one always goes in the end. Pure logic; [BoardLink] owns the clock and the wire.
 */
class LedGate {
    private var sent: LedFrame? = null
    private var sentAt = -1_000_000L
    private var waiting: LedFrame? = null
    private var gap = LedTiming.GAP_MS
    /** What the last picture that went was: a change, a step of a running light, or the same one again. */
    var kind = ""; private set
    /** A piece was lifted or put down: at that moment something else on the device may draw over our picture (seen on the Evo, 0.9.0; not proven what). */
    private var touchedAt = -1L; private var atOnce = false; private var later = false

    /** The pieces changed: the picture goes again at once and once more [LedTiming.GAP_MS] later, also when it is the same one. A big one only once, later ([LedTiming.BIG]). */
    fun touched(now: Long) {
        val f = waiting ?: sent ?: return
        if (f.lit.size >= LedTiming.BIG) { if (!big || !later) touchedAt = now; big = true; atOnce = false } else { touchedAt = now; big = false; atOnce = true }
        later = true
    }
    private var big = false; private val wait get() = if (big) LedTiming.BIG_AGAIN_MS else LedTiming.GAP_MS

    /** When the picture that is there has to go again. */
    private fun due(): Long = minOf(sentAt + LedTiming.AGAIN_MS, if (atOnce) sentAt + LedTiming.GAP_MS else Long.MAX_VALUE, if (later) (if (big) touchedAt + wait else maxOf(touchedAt, sentAt) + wait) else Long.MAX_VALUE)

    /** [f] is what the board should show now. Returns the picture to send at once, or null. */
    fun offer(f: LedFrame, now: Long, quick: Boolean = false): LedFrame? {
        if (f == sent) { waiting = null; return flush(now) }
        waiting = f; gap = if (quick) LedTiming.TRAIL_GAP_MS else LedTiming.GAP_MS
        return flush(now)
    }

    /** How long until [flush] has something to send: the waiting picture, else the same one again. Null when nothing was ever sent. */
    fun wait(now: Long): Long? = if (waiting != null) (sentAt + gap - now).coerceAtLeast(0) else sent?.let { (due() - now).coerceAtLeast(0) }

    fun flush(now: Long): LedFrame? {
        val f = waiting ?: sent ?: return null
        if (now < if (waiting != null) sentAt + gap else due()) return null
        val change = waiting != null; kind = if (!change) (if (atOnce || later) "touched" else "again") else if (gap == LedTiming.TRAIL_GAP_MS) "quick" else "change"
        waiting = null; sent = f; sentAt = now; atOnce = false; if (now >= touchedAt + wait || big && change) later = false
        return f
    }

    /** Nobody knows what the board shows now (new connection, lights cleared): the next picture always goes. */
    fun forget() { sent = null; atOnce = false; later = false }
}

/** What went to the board and what happened to the connection, for the technical log: a log sent after a flash shows what was asked for, by which screen. In memory only. */
object LedLog {
    const val MOST = 600
    private val l = ArrayDeque<String>()
    /** The same picture again and again is one line that counts. */
    private var same = ""; private var times = 0; private var first = ""
    private fun clock(at: Long) = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date(at))
    private fun put(s: String) { l += s; while (l.size > MOST) l.removeFirst() }
    /** [took]: how long the board's service needed for it, in ms; [who]: the screen that sent it. */
    @Synchronized fun add(at: Long, f: LedFrame, kind: String, took: Long, who: String = "") {
        val what = "$who ${f.lit.size} $kind " + (0 until 64).filter { f[it] != 0 }.joinToString(" ") { io.github.excusemi.evo.chesscore.BoardFen.square(it) }
        if (kind == "again" && what == same) { times++; l[l.size - 1] = "$first to ${clock(at)} x$times $what"; return }
        same = if (kind == "again") what else ""; times = 1; first = clock(at)
        put("$first ${took}ms $what")
    }
    /** Something happened to the connection, or the board says the pieces changed. */
    @Synchronized fun note(at: Long, s: String) { same = ""; put("${clock(at)} -- $s"); if (!s.startsWith("pieces ")) keep(at, s) }
    /** What happened to the connection stays, also when the app is closed. */
    private const val KEEP = 200
    @Volatile var file: java.io.File? = null
    private fun keep(at: Long, s: String) { val f = file ?: return
        runCatching { f.appendText(java.text.SimpleDateFormat("dd-MM HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date(at)) + " " + s.replace('\n', ' ') + "\n"); if (f.length() > 60_000) f.writeText(f.readLines().takeLast(KEEP).joinToString("\n") + "\n") } }
    @Synchronized fun kept(): String = file?.takeIf { it.exists() }?.let { f -> runCatching { f.readLines().takeLast(KEEP).reversed().joinToString("\n") }.getOrNull() }.orEmpty()
    private var power = ""; private var powerAt = 0L
    /** The battery between the pictures, when it became another one; looked at once a minute. */
    @Synchronized fun battery(at: Long, now: () -> String?) { if (powerAt != 0L && at - powerAt < 60_000) return; powerAt = at; now()?.takeIf { it.substringBefore(',') != power.substringBefore(',') }?.let { power = it; same = ""; put("battery $it") } }
    /** The newest first. */
    @Synchronized fun text() = l.reversed().joinToString("\n") { it.trimEnd() }
}

/** Settings > Test ride: five lights to look at on the real board, to choose the timing by. */
object LightTest {
    const val COUNT = 7
    private val RING = listOf("d4", "e5", "g3", "b6").map { io.github.excusemi.evo.chesscore.BoardFen.index(it) }
    fun quick(n: Int) = n == 3 || n == 4

    /** 0 steady, 1 the soft purple of the squares a piece aims at, 2 blink, 3 trail as in the game, 4 a slower trail, 5 the dim white of a lifted piece's targets, 6 the way of a move: soft blue at 0.15, 0.25 and 0.4 (files b, d and f), and the rook's cyan (h). [t] ms since it began. */
    fun frame(n: Int, t: Long): LedFrame {
        val c = IntArray(64)
        when (n) {
            0 -> for (i in RING) c[i] = Status.HINT_MOVE.color
            1 -> for (i in RING) c[i] = Status.DANGER_AREA.color
            2 -> for (i in RING) c[i] = Status.BOT_MOVE.color
            5 -> for (i in RING) c[i] = Status.LEGAL.color
            6 -> for ((f, k) in listOf('b' to 0.15f, 'd' to 0.25f, 'f' to 0.4f, 'h' to 0.4f)) { val v = if (f == 'h') Status.LIFTED.color else Way.BLUE; for (r in 3..6) c[io.github.excusemi.evo.chesscore.BoardFen.index("$f$r")] = Way.soft(v, k); c[io.github.excusemi.evo.chesscore.BoardFen.index("${f}7")] = v }
            else -> {
                val step = if (n == 3) LedTiming.TRAIL_STEP_MS else 200L
                val way = Trail.path("d1", "d8"); val trail = Trail(way, false, 0, step)
                val round = trail.steps * step + 1000
                val at = t % round
                if (trail.running(at)) trail.lit(trail.step(at)).forEach { (i, v) -> c[i] = v }
            }
        }
        return LedFrame(Status.animate(c, t))
    }
}
