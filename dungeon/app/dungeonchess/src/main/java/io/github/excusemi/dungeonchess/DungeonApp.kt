package io.github.excusemi.dungeonchess

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate

class DungeonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        StartLog.prepare(this); LedLog.file = java.io.File(filesDir, "board.log")
        // Dark dungeon, whatever the system says.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        io.github.excusemi.dungeonchess.fx.sound.BuiltInSounds.prepare(this)
        io.github.excusemi.dungeonchess.fx.sound.TableSounds.prepare(this)
        EveryScreen.watch(this); PieceArt.choose(this)
        PastBook.fill(this)
        kotlin.concurrent.thread(name = "leave-old") { runCatching { AppPrefs.leaveOld(this) } }
    }
}
