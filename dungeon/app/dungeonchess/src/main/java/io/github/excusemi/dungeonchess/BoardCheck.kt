package io.github.excusemi.dungeonchess

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.fx.ui21.Enamel
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** "Chessnut board" was tapped: the window stays and says whether the board is really there, and what is in the way (owner, 2026-12-30). Only a board that answers is chosen; closed before that, everything stays as it was. */
class BoardCheck(private val a: Activity, private val sheets: Sheets, private val host: FrameLayout, private val angle: Int, /** The screen's own board again: this window borrowed the connection. */ private val back: () -> Unit, private val go: (touch: Boolean) -> Unit) {
    enum class Step { READY, NOT_ALLOWED, OFF, LOCATION, FOUND, LOOKING, NONE }

    private val was = AidlBoard.touch(a)
    private var board: AidlBoard? = null; private var up = false; private var done = false
    private var from = SystemClock.uptimeMillis(); private var shown: Step? = null; private var clear = false
    private val col = object : LinearLayout(a) {
        private val tick = object : Runnable { override fun run() { if (!done) { look(); postDelayed(this, 250) } } }
        // Away to the settings and back: the screen behind may have taken its own board in the meantime.
        override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); removeCallbacks(tick); if (done) return; if (v == View.VISIBLE) post { if (isAttachedToWindow && !done) { seek(); tick.run() } } else drop() }
    }.apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val view = sheets.dialog(host, a.getString(R.string.board_real), null, emptyList(), angle = angle, body = col) { if (!done) { done = true; drop(); back() } }

    private fun drop() { board?.close(); board = null; up = false }
    private fun seek() { drop(); from = SystemClock.uptimeMillis(); board = AidlBoard.real(a) { u -> a.runOnUiThread { if (!done) { up = u; look() } } }.also { it.open() } }

    private fun look() {
        val air = AidlBoard.kind { AidlBoard.installed(a, it) } == AidlBoard.AIR
        // Allowed for this once: the next time Android may be asked again.
        if (asked(a) && AirWire.allowed(a)) asked(a, false)
        val free = !air || AirWire.allowed(a) && AirWire.on(a) && located()
        // Allowed or switched on just now: at once, and the time to look starts here.
        if (free != clear) { clear = free; if (free && !up) { seek(); return } }
        val s = step(up, air, AirWire.allowed(a), AirWire.on(a), located(), AirWire.found, SystemClock.uptimeMillis() - from)
        if (s != shown) { shown = s; LedLog.note(System.currentTimeMillis(), "board check ${s.name.lowercase()}"); draw(s) }
    }
    /** Until Android 11 nothing near is found while location is off. */
    private fun located() = Build.VERSION.SDK_INT >= 31 || a.getSystemService(LocationManager::class.java)?.isLocationEnabled != false

    private fun draw(s: Step) {
        col.removeAllViews()
        col.addView(object : View(a) { override fun onDraw(c: Canvas) = when (s) {
            Step.READY -> Enamel.sign(c, width / 2f, height / 2f, U.px(92), Meaning.GOOD.calm, cut = Enamel.Cut.CHECK)
            Step.LOOKING, Step.FOUND -> Enamel.sign(c, width / 2f, height / 2f, U.px(92), 0xFF50555A.toInt(), cut = Enamel.Cut.DOTS)
            else -> Enamel.sign(c, width / 2f, height / 2f, U.px(92), Meaning.DANGER.calm, cut = Enamel.Cut.CROSS) } }, LinearLayout.LayoutParams(U.ipx(120), U.ipx(116)))
        fun say(t: String, size: Int, bold: Boolean, desc: String) = col.addView(kitText(a, U.px(size), U.BONE, bold).apply { text = t; gravity = Gravity.CENTER; contentDescription = desc }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(12) })
        fun key(t: Int, desc: String, gold: Boolean, tap: () -> Unit) = col.addView(Key(a, if (gold) Key.Kind.GOLD else Key.Kind.SLATE, a.getString(t), labelSize = 44f).apply { contentDescription = desc; setOnClickListener { tap() } }, LinearLayout.LayoutParams(-1, U.ipx(108)).apply { topMargin = U.ipx(18) })
        say(when (s) {
            Step.READY -> a.getString(R.string.board_is_connected, name()); Step.FOUND -> a.getString(R.string.board_found, name())
            else -> a.getString(when (s) { Step.NOT_ALLOWED -> if (LATER) R.string.board_not_allowed else R.string.board_not_allowed_location; Step.OFF -> R.string.board_bluetooth_off; Step.LOCATION -> R.string.board_location_off; Step.LOOKING -> R.string.board_looking; else -> R.string.board_none }) }, 38, true, "board_check")
        when (s) { Step.LOOKING -> R.string.board_tip_on; Step.LOCATION -> R.string.board_tip_location; Step.NONE -> R.string.board_tip_none
            // Android asks no more: the key goes to its page about this app, and this says what to do there.
            Step.NOT_ALLOWED -> if (refused()) (if (LATER) R.string.board_tip_allow else R.string.board_tip_allow_location) else null; else -> null }?.let { say(a.getString(it), 32, false, "board_tip") }
        when (s) {
            Step.NOT_ALLOWED -> key(R.string.board_allow, "board_allow", true, ::allow)
            Step.OFF -> key(R.string.board_turn_on, "board_turn_on", true) { runCatching { @Suppress("DEPRECATION", "MissingPermission") a.startActivityForResult(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), ASK) }.onFailure { open(Settings.ACTION_BLUETOOTH_SETTINGS) } }
            Step.LOCATION -> key(R.string.open_settings, "board_settings", true) { open(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
            Step.NONE -> key(R.string.update_again, "board_again", true) { shown = null; seek(); look() }
            Step.READY -> col.postDelayed({ if (!done && up) finish(false) }, 1400)
            else -> {}
        }
        if (s != Step.READY) key(R.string.board_screen, "board_check_screen", false) { finish(true) }
    }
    private fun name() = AirWire.name?.takeIf { AidlBoard.kind { AidlBoard.installed(a, it) } == AidlBoard.AIR } ?: AidlBoard.name(a)
    /** Refused twice Android asks no more: then only its own page about this app helps. */
    private fun refused() = asked(a) && AirWire.needed.none { a.shouldShowRequestPermissionRationale(it) }
    private fun allow() { if (refused()) a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}"))) else { asked(a, true); a.requestPermissions(AirWire.needed, ASK) } }
    private fun open(page: String) { runCatching { a.startActivity(Intent(page)) } }
    private fun finish(touch: Boolean) { done = true; sheets.close(view); board?.close(); board = null; go(touch); if (touch == was) back() }

    companion object {
        /** So long nothing is wrong yet. */
        const val PATIENCE_MS = 15_000L
        private const val ASK = 9
        /** Bluetooth has a permission of its own; before that a board is found through location. */
        private val LATER = Build.VERSION.SDK_INT >= 31
        private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
        /** Android was asked before, also in an earlier window. */
        fun asked(c: Context) = prefs(c).getBoolean("board_asked", false)
        fun asked(c: Context, on: Boolean) = prefs(c).edit().putBoolean("board_asked", on).apply()
        fun step(up: Boolean, air: Boolean, allowed: Boolean, on: Boolean, located: Boolean, found: Boolean, ms: Long) = when {
            up -> Step.READY; air && !allowed -> Step.NOT_ALLOWED; air && !on -> Step.OFF; air && !located -> Step.LOCATION
            ms >= PATIENCE_MS -> Step.NONE; air && found -> Step.FOUND; else -> Step.LOOKING }
    }
}
