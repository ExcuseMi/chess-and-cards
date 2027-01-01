package io.github.excusemi.dungeonchess

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.input.InputManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How long the thinking took in the game that is played, with the wait for its turn. One line for the whole game, or the lines of a day would push out everything else. */
object Took {
    private val all = LinkedHashMap<String, MutableList<Long>>()
    @Synchronized fun add(what: String, ms: Long) { all.getOrPut(what) { ArrayList() } += ms }
    /** "opponent, medium network: 31 times, usually 410 ms, at most 1900 ms"; null: nothing since the last time. */
    @Synchronized fun line(): String? = all.entries.joinToString("; ") { (k, l) -> "$k: ${l.size} times, usually ${l.sorted()[l.size / 2]} ms, at most ${l.max()} ms" }.ifEmpty { null }
    @Synchronized fun write(c: Context) { line()?.let { StartLog.add(c, it) }; all.clear() }
}

/** Why the game screen started: a new process, a changed configuration, a crash; and what comes and goes beside it: USB and input devices, power, the board's service. The last [MAX] lines stay on the device, to read under About. No personal data. */
object StartLog {
    private const val MAX = 60
    /** The game started over without anybody asking: the menu offers to send the log. */
    @Volatile var unexpected = false
    /** The next one is on purpose: another page for another board. */
    @Volatile var asked = false
    private var last: Configuration? = null; private var starts = 0
    private val time get() = SimpleDateFormat("dd-MM HH:mm:ss", Locale.ROOT)
    private fun file(c: Context) = File(c.filesDir, "starts.log")

    @Synchronized fun add(c: Context, s: String) {
        android.util.Log.i("DungeonQA", "start_log $s")
        runCatching { val f = file(c); f.writeText(((if (f.exists()) f.readLines() else emptyList()) + (time.format(Date()) + " " + s.replace('\n', ' '))).takeLast(MAX).joinToString("\n")) }
    }
    @Synchronized fun text(c: Context): String = file(c).let { if (it.exists()) it.readLines().reversed().joinToString("\n") else "" }

    /** A crash is written down first, then goes its usual way. How the last process ended, from Android itself (API 30). */
    fun prepare(c: Context) {
        val then = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { val at = generateSequence(e) { it.cause }.last(); add(c, "CRASH ${t.name}: $at " + at.stackTrace.filter { "dungeonchess" in it.className || "chesscore" in it.className }.take(4).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }.ifEmpty { at.stackTrace.take(3).joinToString(" < ") }) }
            then?.uncaughtException(t, e)
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) runCatching {
            val p = c.getSharedPreferences("starts", Context.MODE_PRIVATE); val seen = p.getLong("exit", 0L)
            val ends = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 5).filter { it.timestamp > seen }
            if (ends.any { it.reason in CRASHES }) unexpected = true
            for (i in ends.reversed()) add(c, "process ended ${time.format(Date(i.timestamp))}: ${reason(i.reason)} ${i.description ?: ""} (importance ${i.importance}, ${i.pss / 1024} MB)")
            ends.maxOfOrNull { it.timestamp }?.let { p.edit().putLong("exit", it).apply() }
        }
        evo = AidlBoard.installed(c, AidlBoard.EVO_PACKAGE)
        // What was written with names before.
        if (!evo) runCatching { val p = c.getSharedPreferences("starts", Context.MODE_PRIVATE); if (!p.getBoolean("nameless", false)) { val f = file(c); if (f.exists()) f.writeText(f.readLines().filter { l -> NAMED.none { it in l } }.joinToString("\n")); p.edit().putBoolean("nameless", true).remove("input").apply() } }
        runCatching { listen(c) }.onFailure { add(c, "not listening: $it") }
        watch(c)
    }

    /** The game is on the screen. */
    @Volatile var front = false
    /** The owner's Evo, 12-30: board and screen did nothing for a while and came back by themselves. Asks the screen's thread every second for a sign of life; when it is silent, what it is doing is written down, and how long it took. */
    private fun watch(c: Context) {
        val main = Handler(Looper.getMainLooper()); fun now() = android.os.SystemClock.uptimeMillis()
        kotlin.concurrent.thread(name = "watch", isDaemon = true) {
            while (true) runCatching {
                val slept = now(); Thread.sleep(1000); val over = now() - slept - 1000
                if (!front) return@runCatching
                // This thread stood still as well: not the game, the whole app or the device.
                if (over > STILL_MS) { add(c, "STILL ${over / 100 / 10f} s: everything, not only the screen; ${load(c)}"); return@runCatching }
                val asked = now(); val sign = java.util.concurrent.CountDownLatch(1); main.post { sign.countDown() }
                if (sign.await(STILL_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) return@runCatching
                val at = Looper.getMainLooper().thread.stackTrace.let { t -> (t.take(3) + t.filter { "excusemi" in it.className }.take(4)).distinct().joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } }
                val l = load(c); sign.await()
                add(c, "STILL ${(now() - asked) / 100 / 10f} s: $at; $l")
            }
        }
    }
    private const val STILL_MS = 2000L
    private fun load(c: Context): String { val m = ActivityManager.MemoryInfo(); c.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
        return "${m.availMem shr 20} of ${m.totalMem shr 20} MB free${if (m.lowMemory) ", low" else ""}, ${Power.line(c) ?: ""}" }

    /** Listening only: no permission is asked, no device is opened. */
    private fun listen(c: Context) {
        val usb = c.getSystemService(UsbManager::class.java); val input = c.getSystemService(InputManager::class.java)
        add(c, "usb: " + (usb?.deviceList?.values?.joinToString("; ", transform = ::usbName)?.ifEmpty { null } ?: "none"))
        val known = HashMap<Int, String>(); input.inputDeviceIds.forEach { id -> input.getInputDevice(id)?.let { known[id] = inputName(it) } }
        // Once, and again only when it is another list.
        val p = c.getSharedPreferences("starts", Context.MODE_PRIVATE); val all = known.values.sorted().joinToString("; ")
        if (all != p.getString("input", null)) { add(c, "input: $all"); p.edit().putString("input", all).apply() }
        input.registerInputDeviceListener(object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) { val n = input.getInputDevice(id)?.let(::inputName) ?: "$id"; known[id] = n; add(c, "input came: $n") }
            override fun onInputDeviceRemoved(id: Int) { add(c, "input went: ${known.remove(id) ?: id}") }
            override fun onInputDeviceChanged(id: Int) { val n = input.getInputDevice(id)?.let(::inputName) ?: "$id"; if (known.put(id, n) != n) add(c, "input changed: $n") }
        }, Handler(Looper.getMainLooper()))
        androidx.core.content.ContextCompat.registerReceiver(c, object : BroadcastReceiver() {
            override fun onReceive(x: Context, i: Intent) {
                @Suppress("DEPRECATION") val d = i.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)?.let(::usbName)
                add(c, when (i.action) { UsbManager.ACTION_USB_DEVICE_ATTACHED -> "usb came: $d"; UsbManager.ACTION_USB_DEVICE_DETACHED -> "usb went: $d"; Intent.ACTION_POWER_CONNECTED -> "power on"; else -> "power off" })
            }
        }, IntentFilter().apply { for (a in listOf(UsbManager.ACTION_USB_DEVICE_ATTACHED, UsbManager.ACTION_USB_DEVICE_DETACHED, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED)) addAction(a) }, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    /** Only on the Evo with its name: elsewhere that is often somebody's own ("Anna's headphones"). */
    internal fun device(evo: Boolean, name: String, vendor: Int, product: Int) = (if (evo) "$name " else "") + "%04x:%04x".format(vendor, product)
    private var evo = false
    private fun usbName(d: UsbDevice) = device(evo, d.productName ?: d.deviceName, d.vendorId, d.productId)
    private fun inputName(d: InputDevice) = "${device(evo, d.name, d.vendorId, d.productId)} 0x${d.sources.toUInt().toString(16)}"

    /** [saved]: Android makes the screen anew. */
    fun started(c: Context, saved: Boolean, now: Configuration) {
        val was = last; last = Configuration(now); if (saved && !asked) unexpected = true; asked = false
        add(c, "game screen ${if (saved) "again" else "opened"}, ${if (starts++ == 0) "new process" else "same process"}, " + (was?.let { "changed: " + names(it.diff(now)) } ?: "first") + ", ${android.os.Debug.getPss() / 1024} MB")
    }
    fun changed(c: Context, now: Configuration) { val was = last ?: return; val d = was.diff(now); last = Configuration(now); if (d != 0) add(c, "changed while playing: ${names(d)}") }

    private val NAMED = listOf(" usb: ", " usb came: ", " usb went: ", " input: ", " input came: ", " input went: ", " input changed: ")
    private val CRASHES get() = setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY)
    private fun names(d: Int) = NAMES.filter { d and it.first != 0 }.joinToString { it.second }.ifEmpty { if (d == 0) "nothing" else "0x${d.toString(16)}" }
    private val NAMES = listOf(0x1 to "mcc", 0x2 to "mnc", 0x4 to "locale", 0x8 to "touchscreen", 0x10 to "keyboard", 0x20 to "keyboardHidden", 0x40 to "navigation", 0x80 to "orientation",
        0x100 to "screenLayout", 0x200 to "uiMode", 0x400 to "screenSize", 0x800 to "smallestScreenSize", 0x1000 to "density", 0x2000 to "layoutDirection", 0x4000 to "colorMode", 0x40000000 to "fontScale", Int.MIN_VALUE to "assets")
    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "crash"; ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"; ApplicationExitInfo.REASON_ANR -> "not responding"; ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "too much used"; ApplicationExitInfo.REASON_SIGNALED -> "signal"; ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by the user"; ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "a service it uses died"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission change"; ApplicationExitInfo.REASON_EXIT_SELF -> "itself"; ApplicationExitInfo.REASON_OTHER -> "other"; else -> "reason $r"
    }
}
