package io.github.excusemi.dungeonchess

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.chessnutech.chessnutevo.ChessnutServiceChessBoardCallback
import com.chessnutech.chessnutevo.ChessnutServiceInterface
import io.github.excusemi.evo.chesscore.Board
import io.github.excusemi.evo.chesscore.BoardCapabilities
import io.github.excusemi.evo.chesscore.LedColors
import io.github.excusemi.evo.chesscore.LedFrame

/**
 * A screen's place at the board: it borrows the one connection ([BoardLink]) from [open] to [leave]. [EvoBoard] is the real Evo
 * launcher; [EmuBoard] the evoemu app, which implements the same service for the Android emulator.
 * Main thread only.
 */
open class AidlBoard(context: Context, val pkg: String, private val onConnected: (Boolean) -> Unit) : Board {
    override val capabilities = BoardCapabilities(when (pkg) { EVO_PACKAGE -> "Chessnut Evo"; AIR -> "Chessnut Air"; TOUCH -> "screen"; else -> "Evo emulator" }, if (pkg == AIR) LedColors.SINGLE else LedColors.RGB, 10.0, mayBeReversed = false)
    var brightness = Bright.DEFAULT.toDouble()
    private var listener: ((String, Long) -> Unit)? = null
    private var closed = false
    private val link = link(context, pkg)
    private val seat = object : BoardLink.Seat(context.javaClass.simpleName.removeSuffix("Activity") + "#" + Integer.toHexString(System.identityHashCode(this) and 0xFFFF)) {
        override fun up(up: Boolean) = onConnected(up)
        override fun pieces(placement: String, now: Long) { listener?.invoke(placement, now) }
    }
    val connected get() = link.up

    /** The screen comes to the front: the lights and the pieces are its own from now on. */
    fun open() { if (!closed) link.enter(seat) }
    /** It is not seen any more; [open] takes it back. */
    fun leave() = link.leave(seat)
    /** For good. */
    fun close() { closed = true; listener = null; link.leave(seat) }

    override fun setPlacementListener(listener: ((String, Long) -> Unit)?) { this.listener = listener }
    override fun setLeds(frame: LedFrame) = show(frame, quick = false)
    /** The one way to the lights: call it as often as you like, [LedGate] decides what goes and when. [quick]: a step of a trail. */
    open fun show(frame: LedFrame, quick: Boolean) = put(Bright.of(frame, brightness), quick)
    /** A Chessnut Move: its pieces go by themselves. */
    open val drives get() = false
    open fun drive(placement: String) = false
    protected fun stand(placement: String) { if (!closed) link.pieces(placement) }
    protected fun put(frame: LedFrame, quick: Boolean) { if (!closed) link.show(seat, frame, quick) }

    companion object {
        const val TAG = "DungeonBoard"
        const val EVO_PACKAGE = "com.chessnutech.chessnutevo.launcher"
        const val EMU_PACKAGE = "io.github.excusemi.evoemu"
        /** Not a package: a Chessnut Air over Bluetooth ([AirBoard]). */
        const val AIR = "air"
        /** The drawn board on a phone ([TouchBoard]). */
        const val TOUCH = "touch"
        const val SERVICE = "com.chessnutech.chessnutevo.chessnutservice.ChessnutService"

        /** One for the whole process. */
        private var link: BoardLink? = null
        private fun link(c: Context, pkg: String) = link?.takeIf { linked == pkg } ?: run {
            link?.shut(); linked = pkg
            when (pkg) { AIR -> AirWire(c.applicationContext).link; TOUCH -> TouchBoard.link(); else -> AidlWire(c.applicationContext, pkg).link }.also { link = it; it.ours(true) } }
        private var linked: String? = null
        /** A screen of the app is in front, or none any more ([BoardLink.ours]). */
        fun ours(on: Boolean) { StartLog.front = on; link?.ours(on) }

        /** The screen goes dark: only the Evo plays on, its board is the table itself. */
        fun playsOn(screenOn: Boolean, evo: Boolean) = evo && !screenOn
        fun installed(context: Context, pkg: String) = try { context.packageManager.getPackageInfo(pkg, 0); true } catch (e: PackageManager.NameNotFoundException) { false }

        /** The real Evo when its launcher is there, else the emulator board, else an Air. */
        fun kind(there: (String) -> Boolean) = listOf(EVO_PACKAGE, EMU_PACKAGE).firstOrNull(there) ?: AIR
        fun kind(context: Context) = if (touch(context)) TOUCH else kind { installed(context, it) }
        /** The Evo itself: its board is the table, so that is where a game starts until somebody chooses the screen (owner, 2027-01-02). */
        fun evo(context: Context) = installed(context, EVO_PACKAGE) || BuildConfig.DEBUG && installed(context, EMU_PACKAGE)
        /** The pieces are moved on the screen. */
        fun touch(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("touch", false)
        fun touch(context: Context, on: Boolean) = context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("touch", on).apply()
        /** The board as the player knows it. */
        fun name(context: Context) = when (kind { installed(context, it) }) { AIR -> AirWire.name ?: "Chessnut Air"; EVO_PACKAGE -> "Chessnut Evo"; else -> "Evo emulator" }
        /** This device is no Evo, so the board is an Air, connected or not. */
        fun air(context: Context) = kind(context) == AIR
        /** An Air's lights are only on or off: there is no brightness to choose. */
        fun dims(kind: String) = kind != AIR && kind != TOUCH
        fun dims(context: Context) = dims(kind(context))
        fun create(context: Context, onConnected: (Boolean) -> Unit): AidlBoard =
            create(context, kind(context), onConnected)
        /** Two people sit around a real board: their table has no drawn one. */
        fun real(context: Context, onConnected: (Boolean) -> Unit): AidlBoard = create(context, kind { installed(context, it) }, onConnected)
        private fun create(context: Context, kind: String, onConnected: (Boolean) -> Unit): AidlBoard =
            when (kind) { TOUCH -> TouchBoard(context, onConnected); EVO_PACKAGE -> EvoBoard(context, onConnected); EMU_PACKAGE -> EmuBoard(context, onConnected); else -> AirBoard(context, onConnected) }
    }
}

/** The launcher's service over AIDL (as ExcuseMi Evo's BoardLink), for [link] alone. */
private class AidlWire(private val app: Context, private val pkg: String) : BoardLink.Wire, BoardLink.Timer {
    private val handler = Handler(Looper.getMainLooper())
    private var service: ChessnutServiceInterface? = null
    val link = BoardLink(this, this) { s -> LedLog.note(System.currentTimeMillis(), s); if (BuildConfig.DEBUG) Log.d("DungeonQA", "board_note $s") }

    private val callback = object : ChessnutServiceChessBoardCallback.Stub() {
        override fun onFenChanged(fen: String) { handler.post { link.pieces(fen) } }
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { service = ChessnutServiceInterface.Stub.asInterface(binder); StartLog.add(app, "board service connected"); link.connected() }
        override fun onServiceDisconnected(name: ComponentName) { StartLog.add(app, "board service dropped"); service = null; link.dropped() }
        override fun onBindingDied(name: ComponentName) { StartLog.add(app, "board service binding died"); link.retry() }
        override fun onNullBinding(name: ComponentName) = link.retry()
    }

    override val now get() = SystemClock.uptimeMillis()
    override fun after(ms: Long, what: Runnable) { handler.postDelayed(what, ms) }
    override fun cancel(what: Runnable) = handler.removeCallbacks(what)

    override fun bind(): Boolean {
        val ok = try { app.bindService(Intent().setComponent(ComponentName(pkg, SERVICE)), connection, Context.BIND_AUTO_CREATE) } catch (e: SecurityException) { Log.w(TAG, "bind refused", e); false }
        // Android keeps a connection that was refused, too.
        if (!ok) unbind()
        return ok
    }
    override fun unbind() { service = null; try { app.unbindService(connection) } catch (e: IllegalArgumentException) { Log.w(TAG, "unbound", e) } }
    override fun register(): String? {
        val s = service ?: return null
        try { s.registerChessBoardCallback(callback) } catch (e: Exception) { Log.w(TAG, "callback refused", e) }
        return try { s.fen } catch (e: Exception) { Log.w(TAG, "getFen failed", e); null }
    }
    override fun unregister() { try { service?.unregisterChessBoardCallback(callback) } catch (e: Exception) { Log.w(TAG, "already gone", e) } }
    override fun give() { service?.setLed(null, null, null, null) }

    /** Not only RemoteException comes out: an error inside the launcher comes back as a RuntimeException. */
    override fun lights(f: LedFrame, kind: String, who: String) {
        val s = service ?: return
        if (BuildConfig.DEBUG) Log.d("DungeonQA", "led_send ${f.lit.size}")
        val on = BooleanArray(64); val r = ByteArray(64); val g = ByteArray(64); val b = ByteArray(64)
        for (i in 0 until 64) { val c = f[i]; r[i] = (c shr 16).toByte(); g[i] = (c shr 8).toByte(); b[i] = c.toByte(); on[i] = c != 0 }
        LedLog.battery(now) { Power.line(app) }
        val from = now
        try { s.setLed(on, r, g, b) } catch (e: Exception) { Log.w(TAG, "setLed failed, connecting again", e); StartLog.add(app, "board refused the lights: ${e.javaClass.simpleName}"); throw e }
        LedLog.add(System.currentTimeMillis(), f, kind, now - from, who)
    }

    private companion object { const val TAG = AidlBoard.TAG; const val SERVICE = AidlBoard.SERVICE }
}

/** "41 % not charging, 7600 mV, 31 C": what Android tells everybody, no permission needed. */
object Power {
    fun line(c: Context): String? = runCatching { c.applicationContext.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()?.let { i ->
        fun n(k: String) = i.getIntExtra(k, -1)
        val plug = when (n(android.os.BatteryManager.EXTRA_PLUGGED)) { 0 -> "no plug"; android.os.BatteryManager.BATTERY_PLUGGED_AC -> "plug"; android.os.BatteryManager.BATTERY_PLUGGED_USB -> "usb"; else -> "other plug" }
        val charging = n(android.os.BatteryManager.EXTRA_STATUS) in setOf(android.os.BatteryManager.BATTERY_STATUS_CHARGING, android.os.BatteryManager.BATTERY_STATUS_FULL)
        "${n(android.os.BatteryManager.EXTRA_LEVEL) * 100 / n(android.os.BatteryManager.EXTRA_SCALE).coerceAtLeast(1)} % ${if (charging) "charging" else "not charging"} $plug, ${n(android.os.BatteryManager.EXTRA_VOLTAGE)} mV, ${n(android.os.BatteryManager.EXTRA_TEMPERATURE) / 10} C"
    }
}

class EvoBoard(context: Context, onConnected: (Boolean) -> Unit) : AidlBoard(context, EVO_PACKAGE, onConnected)
class EmuBoard(context: Context, onConnected: (Boolean) -> Unit) : AidlBoard(context, EMU_PACKAGE, onConnected) {
    /** Automation: let the emulator's hand play [uci] (evoemu Control broadcast). */
    fun play(context: Context, uci: String, style: String) {
        context.sendBroadcast(Intent("MOVE").setComponent(ComponentName(EMU_PACKAGE, "$EMU_PACKAGE.Control")).putExtra("uci", uci).putExtra("style", style))
    }
}
