package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.LedFrame

/**
 * The one connection to the board for the whole app: one bind, one registration, one [LedGate]. A screen only borrows it ([Seat]) while it is in front; from one screen
 * to the next the board's service sees nothing but pictures. Only when no screen is left for [RELEASE_MS] (the app went to the background) the lights are given back.
 * No Android in here: [Wire] is the service, [Timer] the main thread. Main thread only.
 */
class BoardLink(private val wire: Wire, private val timer: Timer, private val note: (String) -> Unit = {}) {
    interface Wire {
        /** Asks for the service; [connected] or [refused] follows. False: not allowed, or it is not there. */
        fun bind(): Boolean
        fun unbind()
        /** From now on the pieces come to [pieces]. What stands there now, or null. */
        fun register(): String?
        fun unregister()
        /** Throws when the service cannot take it. */
        fun lights(f: LedFrame, kind: String, who: String)
        /** The board draws its own lights again. */
        fun give()
    }
    interface Timer { val now: Long; fun after(ms: Long, what: Runnable); fun cancel(what: Runnable) }

    /** A screen's place at the board: it hears the pieces and has the lights while it is in front. */
    abstract class Seat(val who: String) {
        internal var told: Boolean? = null
        /** The picture it wants, in the brightness it is shown. */
        internal var picture: LedFrame? = null
        abstract fun up(up: Boolean)
        abstract fun pieces(placement: String, now: Long)
    }

    /** A screen of the app is in front. Then the board stays ours, and dark, also when that screen has no seat: given back, it draws its own lights for every piece that moves. */
    private var ours = false
    fun ours(on: Boolean) { if (ours == on) return; ours = on; say(if (on) "app in front" else "app away"); if (on) timer.cancel(release) else if (seats.isEmpty()) { timer.cancel(release); timer.after(RELEASE_MS, release) } }

    private val seats = LinkedHashSet<Seat>()
    private var front: Seat? = null
    private val gate = LedGate()
    private var bound = false; private var boundAt = 0L
    /** The service is there and we are registered. */
    var up = false; private set
    private var last: String? = null
    private var failedAt = -60_000L

    private val flush = Runnable { gate.flush(timer.now)?.let(::send); plan() }
    private val release = Runnable { if (seats.isEmpty() && !ours) letGo() }
    private val reopen = Runnable { if (seats.isNotEmpty()) open() }
    private val again = Runnable { retry() }
    private val lost = Runnable { tell(false) }
    /** The service may report only changes; chesscore wants repeated readings, so the last one is repeated. */
    private val repeat = object : Runnable { override fun run() { last?.let { front?.pieces(it, timer.now) }; timer.after(REPEAT_MS, this) } }

    private fun say(s: String) = note("$s; front ${front?.who ?: "nobody"}, screens ${seats.size}, ${if (up) "connected" else if (bound) "bound" else "not bound"}")

    /** [s] is in front now: the pieces and the lights are its own. */
    fun enter(s: Seat) {
        timer.cancel(release); seats += s
        if (front !== s) { front = s; dark(); say("${s.who} in front") }
        // The service does not come: do not wait for it any longer.
        if (bound && !up && timer.now - boundAt > RETRY_MS) drop()
        if (!bound) open() else if (up || s.told == true) timer.after(0, Runnable { if (s in seats) tell(s, up) })
    }

    /** [s] is not seen any more. Often the next one is in front already: then nothing happens to the lights. */
    fun leave(s: Seat) {
        if (!seats.remove(s)) return
        if (front === s) { front = null; dark(); say("${s.who} left") }
        if (seats.isEmpty() && !ours) { timer.cancel(release); timer.after(RELEASE_MS, release) }
    }

    /** The one way to the lights: call it as often as you like, [LedGate] decides what goes and when. [quick]: a step of a trail. */
    fun show(s: Seat, f: LedFrame, quick: Boolean) { s.picture = f; if (front === s) offer(f, quick) }

    private fun dark() = offer(LedFrame(), false)
    private fun offer(f: LedFrame, quick: Boolean) { if (!up) return; gate.offer(f, timer.now, quick)?.let(::send); plan() }
    private fun plan() { timer.cancel(flush); if (up) gate.wait(timer.now)?.let { timer.after(it, flush) } }
    private fun send(f: LedFrame) { try { wire.lights(f, gate.kind, front?.who ?: "nobody") } catch (e: Exception) { refused(e) } }

    /** The service says the pieces stand like this. */
    fun pieces(fen: String) {
        if (!bound) return
        val moved = last != null && last != fen; if (last != fen) note("pieces $fen")
        last = fen
        if (moved) gate.touched(timer.now)
        front?.pieces(fen, timer.now)
        if (moved && up) flush.run()
    }

    /** The service is there. */
    fun connected() {
        for (r in listOf(reopen, again, lost)) timer.cancel(r)
        if (!bound) return
        val fen = wire.register(); up = true; gate.forget(); say("connected, registered")
        fen?.let(::pieces)
        offer(front?.picture ?: LedFrame(), false); tell(true)
    }

    /** The service's process is gone. Android brings it back by itself; when it does not, bind again. */
    fun dropped() { up = false; say("dropped"); timer.cancel(flush); tell(false); timer.cancel(again); timer.after(RETRY_MS, again) }

    /** This binding will never work (again). */
    fun retry() { drop(); tell(false); timer.cancel(reopen); if (seats.isNotEmpty()) timer.after(RETRY_MS, reopen) }

    /** The board refused a picture: without a new connection the lights would stay wrong. Quick the first time, and the screen only hears of it when it lasts. */
    private fun refused(e: Exception) {
        say("refused the lights: ${e.javaClass.simpleName}")
        if (up) wire.unregister(); drop()
        val first = timer.now - failedAt > 10_000; failedAt = timer.now
        timer.cancel(reopen); if (seats.isNotEmpty()) timer.after(if (first) 500 else RETRY_MS, reopen)
        timer.cancel(lost); timer.after(1500, lost)
    }

    private fun open() {
        if (bound) return
        bound = wire.bind(); boundAt = timer.now; say(if (bound) "bind" else "bind refused")
        if (!bound) { retry(); return }
        timer.cancel(repeat); timer.after(0, repeat)
    }

    private fun drop() { up = false; timer.cancel(flush); timer.cancel(repeat); timer.cancel(again); if (bound) { wire.unbind(); bound = false; say("unbind") } }

    /** Another kind of board takes over: this one is let go of at once. */
    fun shut() { ours = false; seats.clear(); front = null; timer.cancel(release); letGo() }

    private fun letGo() {
        for (r in listOf(reopen, again, lost)) timer.cancel(r)
        if (up) { try { wire.lights(LedFrame(), "last", "nobody"); wire.give() } catch (e: Exception) { say("could not give back: ${e.javaClass.simpleName}") }; wire.unregister(); say("lights given back") }
        gate.forget(); drop(); last = null
    }

    private fun tell(up: Boolean) { for (s in seats.toList()) tell(s, up) }
    private fun tell(s: Seat, up: Boolean) { if (s.told != up) { s.told = up; s.up(up) } }

    companion object {
        /** Nobody at the board for so long: the app is in the background. Android starts the next screen before it stops the last one. */
        const val RELEASE_MS = 1500L
        const val RETRY_MS = 3000L
        const val REPEAT_MS = 200L
    }
}
