package io.github.excusemi.dungeonchess

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** The one dialog about a new version: looking, what was found, the download, and what went wrong. Always an answer. */
class UpdateDialog(private val a: AppCompatActivity, private val sheets: Sheets, private val host: FrameLayout) {
    private val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private var view: View? = null
    private var shown: String? = null
    val open get() = view?.parent != null

    fun show() {
        if (!open) { shown = null; (col.parent as? android.view.ViewGroup)?.removeView(col); view = sheets.dialog(host, a.getString(R.string.update_title), null, emptyList(), body = col) }
        refresh()
    }

    /** By hand: always asks the server again. */
    fun check() { Updater.check(a.applicationContext, manual = true); show() }

    /** What [Updater] knows now, in words. */
    fun refresh() {
        if (!open) return
        val info = Updater.available(a); val state = Updater.state
        val step = if (state == Updater.State.IDLE) (if (info != null) Updater.State.READY else Updater.State.LATEST) else state
        val key = "$step ${info?.versionCode} ${Updater.waiting(a)}"
        if (key == shown) { (col.findViewWithTag<View>("bar") as? Bar)?.percent = Updater.progress ?: 0; line?.text = a.getString(R.string.update_downloading, Updater.progress ?: 0); return }
        shown = key; col.removeAllViews(); line = null
        android.util.Log.i("DungeonQA", "update ${step.name.lowercase()}")
        when (step) {
            Updater.State.CHECKING -> say(a.getString(R.string.update_checking))
            Updater.State.LATEST -> { say(a.getString(R.string.update_none)); note(a.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME) }
            Updater.State.OFFLINE -> { say(a.getString(R.string.update_offline)); button(a.getString(R.string.update_again), "update_again") { check() } }
            Updater.State.DOWNLOADING -> {
                line = say(a.getString(R.string.update_downloading, Updater.progress ?: 0))
                col.addView(Bar(a).apply { tag = "bar"; percent = Updater.progress ?: 0 }, LinearLayout.LayoutParams(-1, U.ipx(44)).apply { topMargin = U.ipx(20) })
            }
            Updater.State.ASKING -> { say(a.getString(R.string.update_asking)); note(a.getString(R.string.update_reopen, a.getString(R.string.app_name))) }
            Updater.State.FAILED -> { say(a.getString(R.string.update_failed)); button(a.getString(R.string.update_again), "update_again") { install() } }
            else -> if (info != null) {
                say(a.getString(R.string.update_ready, info.versionName))
                note(info.note(a.resources.configuration.locales[0].language))
                if (Updater.waiting(a)) { note(a.getString(R.string.update_allow)); button(a.getString(R.string.open_settings), "open_settings") { allow() } }
                else button(a.getString(R.string.update_install), "update_install") { install() }
            }
        }
    }

    private var line: android.widget.TextView? = null
    private fun say(t: String) = kitText(a, U.px(40), U.BONE, true).apply { text = t; gravity = Gravity.CENTER; contentDescription = "update_line" }.also { col.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(14) }) }
    private fun note(t: String) { if (t.isNotBlank()) col.addView(kitText(a, U.px(32), U.BONE).apply { text = t; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(18) }) }
    private fun button(t: String, desc: String, go: () -> Unit) = col.addView(Key(a, Key.Kind.GOLD, t, labelSize = 48f).apply { contentDescription = desc; setOnClickListener { go() } }, LinearLayout.LayoutParams(-1, U.ipx(124)).apply { topMargin = U.ipx(28) })

    private fun install() {
        if (a.packageManager.canRequestPackageInstalls()) Updater.download(a.applicationContext)
        else { Updater.wait(a, true); refresh() }
    }

    private fun allow() = a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))

    /** Back on the screen. Android 11 closes the app when the permission is given: the wish to install is remembered. */
    fun resumed() {
        if (Updater.waiting(a) && a.packageManager.canRequestPackageInstalls() && Updater.available(a) != null) { Updater.wait(a, false); show(); Updater.download(a.applicationContext) }
        else refresh()
    }

    private class Bar(c: Context) : View(c) {
        var percent = 0; set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val h = height.toFloat(); val r = h / 2
            p.color = 0xFF0C0D12.toInt(); c.drawRoundRect(RectF(0f, 0f, width.toFloat(), h), r, r, p)
            p.color = 0xFFE8B54A.toInt(); if (percent > 0) c.drawRoundRect(RectF(U.px(6), U.px(6), (width * percent / 100f - U.px(6)).coerceAtLeast(h - U.px(6)), h - U.px(6)), r, r, p)
        }
    }
}
