package io.github.excusemi.dungeonchess

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import java.util.WeakHashMap

/**
 * The Evo's own Chessnut Vision (an accessibility service) reads a chessboard on the screen, lights the real board and taps for you: that lit
 * the board in Look back (owner 2026-12-29). While such a service is on, every page of ours is closed to screen pictures. With it off they
 * are open, so that the owner can film the game.
 */
object Hidden {
    private val pages = WeakHashMap<Activity, Boolean>()
    /** A debug build stays open, so that we can take pictures of it, unless files/hidden exists. */
    private fun ours(c: Context) = !BuildConfig.DEBUG || java.io.File(c.filesDir, "hidden").exists()
    fun page(a: Activity) {
        val hide = hides(AidlBoard.dims(a), readers(a)) && ours(a); if (pages[a] == hide) return; pages[a] = hide
        if (hide) a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    /** Only on the Evo: on a phone a password keeper or the like is such a service too, and there is no Vision (owner 2026-12-29: no screenshots there). */
    internal fun hides(evo: Boolean, readers: String) = evo && readers != NONE
    /** Vision can be switched while we are open. */
    fun watch(c: Context) = c.contentResolver.registerContentObserver(Settings.Secure.getUriFor(KEY), false, object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(self: Boolean) { for (a in pages.keys.toList()) page(a) } })
    /** What reads the screen now, also for the log. Not to be found out counts as a reader. */
    fun readers(c: Context): String = runCatching {
        val on = (c.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).mapNotNull { it.id }
        (on + Settings.Secure.getString(c.contentResolver, KEY).orEmpty().split(':')).filter { it.isNotBlank() }.distinct().joinToString().ifEmpty { NONE }
    }.getOrDefault("unknown")
    /** The same for the log: elsewhere only how many, which ones is nobody's business. */
    internal fun told(evo: Boolean, readers: String) = if (evo || readers == NONE || readers == "unknown") readers else "${readers.split(", ").size}"
    private const val KEY = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES; private const val NONE = "none"
}
