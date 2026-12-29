package io.github.excusemi.dungeonchess

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sends the technical log to the letterbox at home, only when somebody taps "Send". The last finished game goes along. No names, wifi data or serial numbers in it. The public version has no [HOME]: then there is no button. */
object LogBox {
    private val HOME = BuildConfig.HOME_LOG
    private const val MOST = 256 * 1024
    /** Debug builds only: another address for a test. */
    var testHome: String? = null
    val there get() = HOME.isNotEmpty()

    fun text(c: Context): String {
        val m = android.app.ActivityManager.MemoryInfo().also { c.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }
        return "memory free ${m.availMem shr 20} of ${m.totalMem shr 20} MB${if (m.lowMemory) ", LOW" else ""}, app ${android.os.Debug.getPss() / 1024} MB\nreads the screen (accessibility): ${Hidden.readers(c)}\n\n" + Replay.record(java.io.File(c.filesDir, "replays")) + StartLog.text(c) + "\n\nthe board (time, screen, squares, kind; newest first), battery now ${Power.line(c) ?: "unknown"}\n" + LedLog.text() + "\n\n" +
            io.github.excusemi.dungeonchess.fx.hand.HandLog.text(c).lineSequence().take(200).joinToString("\n")
    }

    /** [done] on the screen's thread: did it arrive? */
    fun send(c: Context, done: (Boolean) -> Unit) {
        val app = c.applicationContext
        Thread({
            val ok = runCatching {
                val body = text(app).toByteArray().let { if (it.size > MOST) it.copyOf(MOST) else it }
                val u = URL((testHome ?: HOME) + "dungeon-${BuildConfig.VERSION_CODE}-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.txt")
                (u.openConnection() as HttpURLConnection).run {
                    try { requestMethod = "PUT"; doOutput = true; connectTimeout = 8000; readTimeout = 8000; setRequestProperty("Content-Type", "text/plain; charset=utf-8"); setFixedLengthStreamingMode(body.size)
                        outputStream.use { it.write(body) }; responseCode == 201 || responseCode == 204 } finally { disconnect() }
                }
            }.onFailure { android.util.Log.w("Dungeon", "log not sent", it) }.getOrDefault(false)
            android.util.Log.i("DungeonQA", "log_sent $ok")
            if (ok) StartLog.unexpected = false
            Handler(Looper.getMainLooper()).post { done(ok) }
        }, "logbox").start()
    }
}
