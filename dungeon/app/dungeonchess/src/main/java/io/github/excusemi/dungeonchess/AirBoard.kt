package io.github.excusemi.dungeonchess

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.excusemi.evo.chesscore.LedFrame
import java.util.UUID

/** The bytes of a Chessnut Air. Squares: 0 = a8, 63 = h1. Layout from ChessnutNext (GPL-3.0), physical_board_protocol.dart; tried on a real Air (dungeon/AIR.md). */
object AirCodec {
    private const val PIECES = ".qkbpnRPrBNQK"
    val REALTIME = bytes(0x21, 0x01, 0x00)
    fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /** The first field of a FEN; null when this is no position. */
    fun position(data: ByteArray): String? {
        val off = when { data.size >= 34 -> 2; data.size == 33 -> 1; data.size == 32 -> 0; else -> return null }
        val out = ArrayList<String>()
        for (row in 0 until 8) {
            val s = StringBuilder(); var empty = 0
            for (file in 0 until 8) {
                // The board counts each row from h to a.
                val i = row * 8 + 7 - file; val b = data[off + i / 2].toInt() and 0xff
                val p = PIECES.getOrNull(if (i % 2 == 0) b and 0x0f else b shr 4) ?: return null
                if (p == '.') empty++ else { if (empty > 0) s.append(empty); empty = 0; s.append(p) }
            }
            if (empty > 0) s.append(empty); out += s.toString()
        }
        return out.joinToString("/")
    }

    /** A byte per row from the 8th down, the a-file in the high bit. */
    fun leds(f: LedFrame): ByteArray = ByteArray(10).also { out ->
        out[0] = 0x0a; out[1] = 0x08
        for (i in 0 until 64) if (f[i] != 0) out[2 + i / 8] = (out[2 + i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
    }
}

/**
 * The Air's lights are on or off. A light stays when it says which piece or square to touch; what only a colour can tell apart (the three
 * moves of Three Choices, what an attacker aims at, whether a loose piece is yours or his) is left to the screen, and so are the soft squares along a move.
 */
object OneColour {
    private val SCREEN = setOf(Status.DOOR, Status.DANGER_AREA, Status.WAKE, Status.WAKE_2, Status.WAKE_3, Status.LOOSE_YOURS, Status.LOOSE_TRADE, Status.LOOSE_HIS)
    /** Less than this is the tail of a running light, or a soft square. */
    private const val LOW = 0.6f
    fun of(c: Int): Boolean {
        if (c == 0) return false
        Status.of(c)?.let { s -> return s !in SCREEN && s.same !in SCREEN }
        return bright(c)
    }
    private fun bright(c: Int) = maxOf(c shr 16 and 255, c shr 8 and 255, c and 255) >= 255 * LOW
    /** Not the tail of a running light or a soft square, whatever it says. */
    fun strong(c: Int) = Status.of(c)?.let { it.same != Status.DANGER_AREA && it.same != Status.WAKE } ?: bright(c)
    fun of(f: LedFrame) = LedFrame(IntArray(64) { if (of(f[it])) 0xFFFFFF else 0 })
}

/** A Chessnut Air over Bluetooth, for [link] alone. Every callback is moved to the main thread. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal class AirWire(private val app: Context) : BoardLink.Wire, BoardLink.Timer {
    private val main = Handler(Looper.getMainLooper())
    val link = BoardLink(this, this) { s -> LedLog.note(System.currentTimeMillis(), s); if (BuildConfig.DEBUG) Log.d("DungeonQA", "board_note $s") }
    private val adapter get() = (app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    override val now get() = SystemClock.uptimeMillis()
    override fun after(ms: Long, what: Runnable) { main.postDelayed(what, ms) }
    override fun cancel(what: Runnable) = main.removeCallbacks(what)

    private var wanted = false; private var scanning = false; private var ready = false
    private var gatt: BluetoothGatt? = null; private var out: BluetoothGattCharacteristic? = null
    private val toSubscribe = ArrayDeque<BluetoothGattCharacteristic>()
    private var last: String? = null; private var lastAt = 0L

    // ---- finding it
    override fun bind(): Boolean { if (!allowed(app) || adapter?.isEnabled != true) return false; wanted = true; scan(); return true }
    override fun unbind() {
        wanted = false; ready = false; found = false; stopScan(); for (r in listOf(tooSlow, wake, pump, stuck)) main.removeCallbacks(r)
        val g = gatt; gatt = null; out = null; toSubscribe.clear(); next = null; way = null; current = null; ask = false; busy = false; last = null
        // The last picture (all dark) still has to get there.
        if (g != null) main.postDelayed({ runCatching { g.disconnect() }; runCatching { g.close() } }, 300)
    }
    private val scanned = object : ScanCallback() {
        override fun onScanResult(type: Int, r: ScanResult) { val name = r.scanRecord?.deviceName ?: r.device.name ?: return; if (isAir(name)) main.post { found(r.device) } }
        override fun onScanFailed(code: Int) { main.post { say("search failed $code"); scanning = false; link.retry() } }
    }
    // Android quietly stops long scans, so it goes in rounds.
    private val round = Runnable { stopScan(); scan() }
    private fun scan() {
        if (!wanted || scanning || gatt != null) return
        val s = adapter?.bluetoothLeScanner ?: run { main.post { if (wanted) link.retry() }; return }
        scanning = true; s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanned)
        main.postDelayed(round, 25_000)
    }
    private fun stopScan() { main.removeCallbacks(round); if (scanning) runCatching { adapter?.bluetoothLeScanner?.stopScan(scanned) }; scanning = false }
    private fun found(d: BluetoothDevice) { if (!wanted || gatt != null) return; stopScan(); found = true; name = runCatching { d.name }.getOrNull()?.trim()?.ifEmpty { null }; gatt = d.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE); main.postDelayed(tooSlow, 15_000) }
    private fun say(s: String) = LedLog.note(System.currentTimeMillis(), "air: $s")
    private val tooSlow = Runnable { say("found, but no answer in 15 s"); link.retry() }

    // ---- talking to it
    private fun uuid(short: String) = UUID.fromString("1b7e$short-2877-41c3-b46e-cf057c562023")
    private val callback = object : BluetoothGattCallback() {
        private fun on(g: BluetoothGatt, block: () -> Unit) { main.post { if (g === gatt) block() } }
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) = on(g) {
            say("state $state status $status, last position ${if (lastAt == 0L) "never" else "${now - lastAt} ms ago"}")
            // A position is 38 bytes and does not fit in the standard 20.
            if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) { if (!g.requestMtu(512)) g.discoverServices() }
            else if (state == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) link.retry()
        }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = on(g) { if (out == null) g.discoverServices() }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = on(g) {
            val all = g.services.flatMap { it.characteristics }; val board = all.find { it.uuid == uuid("8262") }; out = all.find { it.uuid == uuid("8272") }
            if (board == null || out == null) link.retry() else { toSubscribe.clear(); toSubscribe += board; all.find { it.uuid == uuid("8273") }?.let { toSubscribe += it }; subscribe(g) }
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = on(g) { subscribe(g) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = on(g) { written() }
        // Android 13 and up call the second one, older versions the first.
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) c.value?.copyOf()?.let { arrived(g, c, it) } }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = arrived(g, c, value)
        private fun arrived(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray) { if (c.uuid == uuid("8262")) on(g) { AirCodec.position(v)?.let { last = it; lastAt = now; if (ready) link.pieces(it) } } }
    }
    private fun subscribe(g: BluetoothGatt) {
        val c = toSubscribe.removeFirstOrNull()
        if (c == null) { if (!ready) { main.removeCallbacks(tooSlow); ready = true; current = this; ask = true; pump.run(); lastAt = now; main.postDelayed(wake, QUIET_MS); link.connected() }; return }
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")) ?: return subscribe(g)
        d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; if (!g.writeDescriptor(d)) subscribe(g)
    }
    /** Gone quiet: ask for the position again; still nothing: Android calls it connected, but it is not. A real Air sends ten positions a second and never paused longer than 0.2 s (AIR.md), so connect again. */
    private val wake: Runnable = object : Runnable { override fun run() { if (!ready) return; if (dead(now - lastAt)) { say("silent for ${now - lastAt} ms: connect again"); link.retry(); return }; if (now - lastAt > QUIET_MS - 1000) { ask = true; pump.run() }; main.postDelayed(this, QUIET_MS) } }

    override fun register(): String? = last
    override fun unregister() {}

    // ---- lights: one message at a time, [GAP_MS] apart, and only the newest picture waits
    private var next: ByteArray? = null; private var ask = false; private var busy = false; private var wroteAt = 0L
    private val stuck = Runnable { written() }
    private val pump: Runnable = Runnable { send() }
    override fun lights(f: LedFrame, kind: String, who: String) { if (!ready) return; next = leds(f); send(); LedLog.add(System.currentTimeMillis(), f, kind, 0, who) }
    /** The app goes away: dark at once, whatever was still waiting. */
    override fun give() { if (ready) { next = null; write(leds(LedFrame())) } }
    private fun leds(f: LedFrame) = if (moves) MoveCodec.leds(f) else AirCodec.leds(f)
    private var way: ByteArray? = null
    /** A Move: its pieces go to [placement] by themselves. */
    fun drive(placement: String): Boolean { if (!ready || !moves) return false; way = MoveCodec.drive(placement) ?: return false; send(); return true }
    private fun send() {
        main.removeCallbacks(pump); if (busy || !ready || !ask && next == null && way == null) return
        val wait = wroteAt + GAP_MS - now; if (wait > 0) { main.postDelayed(pump, wait); return }
        val data = if (ask) AirCodec.REALTIME.also { ask = false } else if (way != null) way!!.also { way = null } else next!!.also { next = null }
        wroteAt = now; busy = true; main.postDelayed(stuck, 2000); if (!write(data)) written()
    }
    private fun written() { main.removeCallbacks(stuck); busy = false; send() }
    private fun write(data: ByteArray): Boolean {
        val g = gatt ?: return false; val c = out ?: return false
        val type = if (!moves && c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        if (Build.VERSION.SDK_INT >= 33) return g.writeCharacteristic(c, data, type) == BluetoothStatusCodes.SUCCESS
        c.writeType = type; c.value = data; return g.writeCharacteristic(c)
    }

    companion object {
        /** What the board calls itself. */
        var name: String? = null; private set
        /** The board that is connected drives its own pieces. */
        val moves get() = MoveCodec.isMove(name)
        private var current: AirWire? = null
        fun drive(placement: String) = current?.drive(placement) == true
        /** Seen, and asked to connect. */
        var found = false; private set
        const val GAP_MS = 100L
        const val QUIET_MS = 4000L
        fun dead(quiet: Long) = quiet > 2 * QUIET_MS - 1000
        /** What the app has to ask for before it may look for the board. */
        val needed get() = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        fun allowed(c: Context) = needed.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        fun on(c: Context) = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true
        /** Any Chessnut board but the Evo, which may be on in the same room. */
        fun isAir(name: String): Boolean { val n = name.lowercase().filter { it.isLetterOrDigit() }; return ("chessnut" in n || "chessair" in n) && "evo" !in n }
    }
}

/** A screen's place at a Chessnut Air: a phone or tablet without the Evo's own service. */
class AirBoard(context: Context, onConnected: (Boolean) -> Unit) : AidlBoard(context, AIR, onConnected) {
    override fun show(frame: LedFrame, quick: Boolean) = put(if (AirWire.moves) frame else OneColour.of(frame), quick)
    override val drives get() = AirWire.moves
    override fun drive(placement: String) = AirWire.drive(placement)
}
