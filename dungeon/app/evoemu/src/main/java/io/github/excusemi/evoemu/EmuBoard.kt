package io.github.excusemi.evoemu

import android.os.Handler
import android.os.Looper
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import com.chessnutech.chessnutevo.ChessnutServiceChessBoardCallback
import java.io.File
import kotlin.random.Random

/** The emulated board: pieces, LEDs and the scripted hand. Main thread only (the service posts to it). */
object EmuBoard {
    const val TAG = "EvoEmu"
    private val main = Handler(Looper.getMainLooper())
    val callbacks = RemoteCallbackList<ChessnutServiceChessBoardCallback>()

    var squares: CharArray = Placement.expand(Placement.START)!!
        private set
    /** Last LED colours from setLed, 0xRRGGBB, 0 = off. */
    val leds = IntArray(64)
    var flicker = false
    /** That many setLed calls fail (test of the reconnect). */
    @Volatile var failLeds = 0
    var ledCommands = 0L
        private set
    private val listeners = mutableListOf<() -> Unit>()
    private val queue = ArrayDeque<Step>()
    private var running = false
    private val rnd = Random(System.nanoTime())

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun changed() { listeners.toList().forEach { it() } }

    val placement: String get() = Placement.format(squares)

    /** Sets the pieces now (a drag on screen, a SET command, a replay step). */
    fun set(b: CharArray) {
        squares = b.copyOf()
        send(placement)
        changed()
    }

    fun move(from: Int, to: Int) {
        val b = squares.copyOf()
        if (b[from] == ' ' || from == to) return
        if (to >= 0) b[to] = b[from]
        b[from] = ' '
        set(b)
    }

    /** Plays [uci] with a scripted hand, after whatever is already queued. */
    fun play(uci: String, style: Style) {
        val base = queue.lastOrNull()?.placement ?: squares
        val steps = Hands.steps(base, uci, style, rnd)
        if (steps.isEmpty()) Log.w(TAG, "no piece for $uci")
        queue.addAll(steps)
        Log.i(TAG, "play $uci $style (${steps.size} steps)")
        if (!running) next()
    }

    fun replay(file: File) {
        queue.clear()
        var last = -1L
        file.forEachLine { line ->
            val parts = line.trim().split(' ')
            val t = parts.getOrNull(0)?.toLongOrNull() ?: return@forEachLine
            val p = parts.getOrNull(1)?.let(Placement::expand) ?: return@forEachLine
            if (last >= 0 && queue.isNotEmpty()) queue.add(Step(queue.removeLast().placement, (t - last).coerceIn(0, 10_000)))
            queue.add(Step(p, 300))
            last = t
        }
        Log.i(TAG, "replay ${file.name}: ${queue.size} readings")
        if (!running) next()
    }

    private fun next() {
        val s = queue.removeFirstOrNull()
        if (s == null) { running = false; return }
        running = true
        set(s.placement)
        main.postDelayed(::next, s.holdMs)
    }

    fun setLed(on: BooleanArray?, r: ByteArray?, g: ByteArray?, b: ByteArray?) {
        for (i in 0 until 64) {
            leds[i] = if (on == null || r == null || g == null || b == null || !on[i]) 0
            else ((r[i].toInt() and 255) shl 16) or ((g[i].toInt() and 255) shl 8) or (b[i].toInt() and 255)
        }
        ledCommands++
        changed()
    }

    /** The real board streams 5 to 6 readings a second; so do we, with an occasional glitch when [flicker] is on. */
    private val stream = object : Runnable {
        override fun run() {
            var p = placement
            if (flicker && rnd.nextInt(12) == 0) {
                val b = squares.copyOf()
                val i = rnd.nextInt(64)
                b[i] = if (b[i] == ' ') 'P' else ' '
                p = Placement.format(b)
            }
            send(p)
            main.postDelayed(this, 180)
        }
    }
    init { main.post(stream) }

    private fun send(p: String) {
        val n = callbacks.beginBroadcast()
        for (i in 0 until n) {
            try { callbacks.getBroadcastItem(i).onFenChanged(p) } catch (e: RemoteException) { Log.w(TAG, "callback", e) }
        }
        callbacks.finishBroadcast()
    }
}
