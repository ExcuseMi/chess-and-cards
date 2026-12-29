package io.github.excusemi.dungeonchess.fx.hand

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What happens to the cards in the hands (dealt, thrown out, played, grey, hidden) to read back after a problem: Settings > About, five taps on the title. No personal data. */
object HandLog {
    private const val MAX = 400
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    @Synchronized fun add(s: String) {
        lines += time.format(Date()) + " " + s
        while (lines.size > MAX) lines.removeFirst()
        android.util.Log.d("HandLog", s)
    }

    /** Newest first; this run, then what the last runs left on disk. */
    @Synchronized fun text(context: Context): String = io.github.excusemi.dungeonchess.Look.real + "\n\n" + (lines.reversed() + file(context).let { if (it.exists()) it.readLines().reversed() else emptyList() }).distinct().joinToString("\n")

    /** Kept for after a restart of the app. */
    @Synchronized fun save(context: Context) {
        runCatching { val f = file(context); val old = if (f.exists()) f.readLines() else emptyList(); f.writeText((old + lines).distinct().takeLast(MAX * 2).joinToString("\n")) }
    }

    private fun file(context: Context) = File(context.filesDir, "hand.log")
}
