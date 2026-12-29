package io.github.excusemi.dungeonchess

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent

/** The technical log, for the clipboard or for an app of the player's choice: only when somebody taps, never sent by itself (owner, 12-29). The last finished game goes along. No players' names, wifi data or serial numbers in it. */
object LogBox {
    /** What passes from one app to another at once is limited. */
    private const val MOST = 100_000

    fun text(c: Context): String {
        val m = android.app.ActivityManager.MemoryInfo().also { c.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }
        return "memory free ${m.availMem shr 20} of ${m.totalMem shr 20} MB${if (m.lowMemory) ", LOW" else ""}, app ${android.os.Debug.getPss() / 1024} MB\nreads the screen (accessibility): ${Hidden.readers(c)}\n\n" + Replay.record(java.io.File(c.filesDir, "replays")) + StartLog.text(c) + "\n\nthe board (time, screen, squares, kind; newest first), battery now ${Power.line(c) ?: "unknown"}\n" + LedLog.text() + "\n\nthe connection, also from before (newest first)\n" + LedLog.kept() + "\n\n" +
            io.github.excusemi.dungeonchess.fx.hand.HandLog.text(c).lineSequence().take(200).joinToString("\n")
    }

    private fun short(c: Context) = text(c.applicationContext).take(MOST)

    fun copy(c: Context): Boolean = runCatching { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Chess & Cards log", short(c))) }.onFailure { android.util.Log.w("Dungeon", "log not copied", it) }.isSuccess

    fun share(c: Context): Boolean = runCatching { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Chess & Cards ${BuildConfig.VERSION_NAME}").putExtra(Intent.EXTRA_TEXT, short(c)), null)) }.onFailure { android.util.Log.w("Dungeon", "log not shared", it) }.isSuccess
}
