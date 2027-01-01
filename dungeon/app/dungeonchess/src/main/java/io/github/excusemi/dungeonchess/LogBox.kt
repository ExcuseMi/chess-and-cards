package io.github.excusemi.dungeonchess

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent

/** The technical log, for the maker's letterbox, the clipboard or an app of the player's choice: only when somebody taps, never sent by itself (owner, 12-29). The last finished game goes along. No players' names, wifi data or serial numbers in it. */
object LogBox {
    /** What passes from one app to another at once is limited. */
    private const val MOST = 100_000

    fun text(c: Context): String {
        val m = android.app.ActivityManager.MemoryInfo().also { c.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }
        return "memory free ${m.availMem shr 20} of ${m.totalMem shr 20} MB${if (m.lowMemory) ", LOW" else ""}, app ${android.os.Debug.getPss() / 1024} MB\nreads the screen (accessibility): ${Hidden.told(AidlBoard.installed(c, AidlBoard.EVO_PACKAGE), Hidden.readers(c))}\n${Took.line()?.let { "this game so far: $it\n" }.orEmpty()}\n" + Replay.record(java.io.File(c.filesDir, "replays")) + StartLog.text(c) + "\n\nthe board (time, screen, squares, kind; newest first), battery now ${Power.line(c) ?: "unknown"}\n" + LedLog.text() + "\n\nthe connection, also from before (newest first)\n" + LedLog.kept() + "\n\n" +
            io.github.excusemi.dungeonchess.fx.hand.HandLog.text(c).lineSequence().take(200).joinToString("\n")
    }

    private fun short(c: Context) = text(c.applicationContext).take(MOST)

    fun copy(c: Context): Boolean = runCatching { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Chess & Cards log", short(c))) }.onFailure { android.util.Log.w("Dungeon", "log not copied", it) }.isSuccess

    fun share(c: Context): Boolean = runCatching { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Chess & Cards ${BuildConfig.VERSION_NAME}").putExtra(Intent.EXTRA_TEXT, short(c)), null)) }.onFailure { android.util.Log.w("Dungeon", "log not shared", it) }.isSuccess

    // The letterbox (owner, 12-30): write only, nobody can list or read it there. A code tells which one it is.
    private const val BOX = "https://chess.bettens.dev/log/"
    /** Nothing that looks like something else: no 0 O 1 I L. */
    const val LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    fun code(r: java.util.Random = java.security.SecureRandom()) = String(CharArray(8) { LETTERS[r.nextInt(LETTERS.length)] })
    /** As it is read out: "K7M4-QXPA". */
    fun spoken(code: String) = code.take(4) + "-" + code.drop(4)
    /** Never in the middle of a letter; the box takes 200 kB. */
    fun bytes(s: String, most: Int = 190_000): ByteArray { val b = s.toByteArray(); if (b.size <= most) return b; var n = most; while (n > 0 && b[n].toInt() and 0xC0 == 0x80) n--; return b.copyOf(n) }

    /** One at a time; [done] on the screen's thread with the code, or null. */
    fun send(c: Context, done: (String?) -> Unit) {
        val app = c.applicationContext; val main = android.os.Handler(android.os.Looper.getMainLooper())
        kotlin.concurrent.thread(name = "log") {
            val sent = runCatching {
                val t = text(app)
                generateSequence { code() }.take(3).firstOrNull { k -> put(java.net.URL("$BOX$k.txt"), bytes("code ${spoken(k)}\n$t")) }
            }.onFailure { android.util.Log.w("Dungeon", "log not sent", it) }.getOrNull()
            sent?.let { StartLog.add(app, "log sent: ${spoken(it)}") }
            main.post { done(sent?.let(::spoken)) }
        }
    }
    /** False: that code is taken, another one may do. */
    internal fun put(to: java.net.URL, b: ByteArray): Boolean {
        val con = (to.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 15_000; requestMethod = "PUT"; doOutput = true; setFixedLengthStreamingMode(b.size); setRequestProperty("Content-Type", "text/plain; charset=utf-8"); setRequestProperty("User-Agent", "ChessAndCards") }
        try { con.outputStream.use { it.write(b) }; return when (val n = con.responseCode) { 201 -> true; 409 -> false; else -> error("answer $n") } } finally { con.disconnect() }
    }
}
