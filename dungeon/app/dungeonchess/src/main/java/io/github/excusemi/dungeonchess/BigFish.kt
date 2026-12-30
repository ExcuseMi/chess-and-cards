package io.github.excusemi.dungeonchess

import android.content.Context
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** The network of the newest Stockfish: fetched once from Stockfish's own site when somebody asks for it (owner, 2026-12-30), kept through updates of the game. */
object BigFish {
    const val NAME = "nn-1a298aa575a0.nnue"; const val SHA = "1a298aa575a085434d29027978dc36867fe9c5bcea9376654b7a8eba1e52dfc2"; const val SIZE = 98_511_183L
    private const val FROM = "https://data.stockfishchess.org/nn/$NAME"
    enum class State { NONE, DOWNLOADING, READY, FAILED, NO_ROOM }
    @Volatile var state = State.NONE; private set
    @Volatile var percent = 0; private set
    @Volatile private var stopped = false
    var listener: (() -> Unit)? = null

    fun file(c: Context) = File(c.filesDir, NAME)
    /** The newest one is built for 64 bits and Android 10. */
    fun fits() = Build.VERSION.SDK_INT >= 29 && Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    fun look(c: Context) { if (state != State.DOWNLOADING) state = if (file(c).exists()) State.READY else if (state == State.READY) State.NONE else state }
    fun remove(c: Context) { file(c).delete(); state = State.NONE; listener?.invoke() }
    fun stop() { stopped = true }

    fun fetch(context: Context) {
        val c = context.applicationContext; if (state == State.DOWNLOADING) return
        if (c.filesDir.usableSpace < SIZE * 2) { state = State.NO_ROOM; listener?.invoke(); return }
        state = State.DOWNLOADING; percent = 0; stopped = false; listener?.invoke()
        thread(name = "big fish") {
            val part = File(c.filesDir, "$NAME.part")
            val ok = runCatching {
                val con = (URL(FROM).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 20_000 }
                try { check(con.responseCode == 200) { "answer ${con.responseCode}" }
                    con.inputStream.use { i -> part.outputStream().use { o -> val b = ByteArray(65536); var done = 0L
                        while (true) { check(!stopped) { "stopped" }; val n = i.read(b); if (n < 0) break; o.write(b, 0, n); done += n; check(done <= SIZE) { "too long" }; val p = (done * 100 / SIZE).toInt(); if (p != percent) { percent = p; listener?.invoke() } } } }
                } finally { con.disconnect() }
                check(Updater.sha256(part) == SHA) { "not the file it should be" }; check(part.renameTo(file(c)))
            }.onFailure { android.util.Log.w("Dungeon", "big fish: ${it.message}") }.isSuccess
            if (!ok) part.delete(); state = if (ok) State.READY else if (stopped) State.NONE else State.FAILED; listener?.invoke()
        }
    }
}
