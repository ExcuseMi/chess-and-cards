package io.github.excusemi.dungeonchess

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import java.io.File

/** What is chosen under Options. */
object AppPrefs {
    fun of(c: Context): SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /**
     * Up to 0.7 there were sound packs and music: what the app downloaded goes, a zip the player chose himself stays.
     * Up to 0.11 a volume, a mute and a brightness of the screen: the device does those.
     */
    fun leaveOld(c: Context) {
        val fx = c.getSharedPreferences("fx", Context.MODE_PRIVATE); val dir = File(c.filesDir, "soundpacks")
        if (dir.isDirectory) {
            for (n in downloaded(dir.list()?.toList() ?: emptyList(), fx.all.keys)) File(dir, n).deleteRecursively()
            if (dir.list().isNullOrEmpty()) dir.delete()
        }
        if (fx.all.isNotEmpty()) fx.edit().clear().apply()
        val s = of(c); val old = OLD.filter { s.contains(it) }
        if (old.isNotEmpty()) s.edit().apply { old.forEach { remove(it) } }.apply()
        val bags = c.getSharedPreferences("bags", Context.MODE_PRIVATE); val gone = bags.all.keys.filter { !it.startsWith("dungeon-default/") }
        if (gone.isNotEmpty()) bags.edit().apply { gone.forEach { remove(it) } }.apply()
    }
    /** Of the pack folders those the app fetched: only these have a version. */
    fun downloaded(folders: List<String>, keys: Set<String>) = folders.filter { "ver_$it" in keys }
    private val OLD = listOf("music", "music_last", "memes", "pack_pictures", "sound_on", "volume", "screen_light")
}

/** What holds for every screen of ours. */
object EveryScreen {
    /** The volume keys and the slider of the device are our only volume: they mean our sounds, also while nothing plays. What [io.github.excusemi.dungeonchess.fx.sound.SoundEngine] plays on: USAGE_GAME belongs to this stream. */
    const val STREAM = AudioManager.STREAM_MUSIC
    fun watch(app: Application) = Hidden.watch(app).also { _ -> app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        /** Screens in sight: while there is one the board is ours, and dark. */
        private var started = 0
        override fun onActivityCreated(a: Activity, b: Bundle?) { a.volumeControlStream = STREAM; Hidden.page(a) }
        /** Another screen may have chosen other pieces: everything is drawn once more. */
        override fun onActivityStarted(a: Activity) { started++; AidlBoard.ours(true); again(a.window.decorView) }
        override fun onActivityResumed(a: Activity) { Hidden.page(a) }
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityStopped(a: Activity) { if (--started <= 0) { started = 0; AidlBoard.ours(false) } }
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }) }
    private fun again(v: View) { v.invalidate(); if (v is ViewGroup) for (i in 0 until v.childCount) again(v.getChildAt(i)) }
}
