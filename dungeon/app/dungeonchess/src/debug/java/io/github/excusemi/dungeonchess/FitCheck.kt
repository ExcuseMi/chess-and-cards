package io.github.excusemi.dungeonchess

import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import android.view.View
import android.view.ViewGroup
import io.github.excusemi.dungeonchess.fx.ui21.Tray
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Debug builds only: tools/emu-qa broadcasts ...dungeonchess.FIT and this draws the whole window once more into a canvas
 * that notes every text (custom drawn ones too) and every plate under it, then logs what does not fit:
 * off (screen), panel (over the edge of its plate), rim (over the tray's slanted rim), overlap (two texts),
 * covered (half under a later plate), clip, small (under [MIN] px).
 */
class FitCheck : ContentProvider() {
    /** Puts a line on the boss's parchment, to see the longest ones. */
    private fun say(s: String) { fun walk(v: View) { if (v is io.github.excusemi.dungeonchess.fx.DungeonMasterView) v.say(s); if (v is ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k)) }; roots().forEach { walk(it) } }
    override fun onCreate(): Boolean {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { i.getStringExtra("say")?.let { s -> say(s); return }; runCatching { run(i.getStringExtra("name") ?: "?") }.onFailure { Log.e(TAG, "failed", it) } }
        }
        context!!.registerReceiver(r, IntentFilter("io.github.excusemi.dungeonchess.FIT"), Context.RECEIVER_EXPORTED)
        // Every view with a content description and where it really is: uiautomator does not know the turned halves.
        context!!.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val id = i.getStringExtra("id"); var n = 0
                fun walk(v: View) {
                    if (v.visibility != View.VISIBLE || v.alpha == 0f) return
                    v.contentDescription?.let { d ->
                        val a = Look.toWindow(v, 0f, 0f); val b = Look.toWindow(v, v.width.toFloat(), v.height.toFloat()); val at = IntArray(2); v.rootView.getLocationOnScreen(at)
                        Log.i(TAG, "node $id $d ${(min(a.x, b.x) + at[0]).toInt()} ${(min(a.y, b.y) + at[1]).toInt()} ${abs(a.x - b.x).toInt()} ${abs(a.y - b.y).toInt()}"); n++
                    }
                    if (v is ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k))
                }
                roots().filter { it.windowVisibility == View.VISIBLE }.forEach { walk(it) }
                Log.i(TAG, "nodes $id done $n")
            }
        }, IntentFilter("io.github.excusemi.dungeonchess.NODES"), Context.RECEIVER_EXPORTED)
        // The game screen made anew, as Android does after a change it is not told about; CRASH: an error on the screen's thread.
        context!!.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action!!.endsWith("LOGBOX")) { LogBox.testHome = i.getStringExtra("url"); return }
                if (i.action!!.endsWith("CRASH")) error("a test")
                for (r in roots()) { var x = (r as? ViewGroup)?.getChildAt(0)?.context ?: continue; while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext; (x as? GameActivity)?.let { it.recreate(); return } }
            }
        }, IntentFilter("io.github.excusemi.dungeonchess.ANEW").apply { addAction("io.github.excusemi.dungeonchess.CRASH"); addAction("io.github.excusemi.dungeonchess.LOGBOX") }, Context.RECEIVER_EXPORTED)
        return true
    }

    private class Txt(val s: String, val r: RectF, val size: Float, val clipped: Boolean, val n: Int)
    private class Plate(val r: RectF, val alpha: Int, val n: Int)

    private class Rec(val bmp: Bitmap) : Canvas(bmp) {
        val texts = mutableListOf<Txt>(); val plates = mutableListOf<Plate>(); var n = 0
        private fun note(s: String, x: Float, y: Float, p: Paint) {
            if (s.isBlank() || p.alpha < 60) return
            val b = Rect(); p.getTextBounds(s, 0, s.length, b)
            val w = p.measureText(s)
            val x0 = when (p.textAlign) { Paint.Align.CENTER -> x - w / 2; Paint.Align.RIGHT -> x - w; else -> x }
            val r = RectF(x0 + b.left, y + b.top, x0 + b.right, y + b.bottom)
            val cl = Rect(); val seen = getClipBounds(cl)
            val m = Matrix(); @Suppress("DEPRECATION") getMatrix(m)
            val v = FloatArray(9); m.getValues(v)
            val k = hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y])
            val clipped = !seen || r.left < cl.left - 2 || r.top < cl.top - 2 || r.right > cl.right + 2 || r.bottom > cl.bottom + 2
            m.mapRect(r)
            // Outline, shadow and fill of one word are one text.
            if (texts.none { it.s == s && abs(it.r.left - r.left) < 6 && abs(it.r.top - r.top) < 6 }) texts += Txt(s, r, p.textSize * k, clipped, n++)
        }
        override fun drawText(t: String, x: Float, y: Float, p: Paint) { note(t, x, y, p) }
        override fun drawText(t: String, a: Int, b: Int, x: Float, y: Float, p: Paint) { note(t.substring(a, b), x, y, p) }
        override fun drawText(t: CharSequence, a: Int, b: Int, x: Float, y: Float, p: Paint) { note(t.subSequence(a, b).toString(), x, y, p) }
        override fun drawText(t: CharArray, i: Int, c: Int, x: Float, y: Float, p: Paint) { note(String(t, i, c), x, y, p) }
        override fun drawTextRun(t: CharSequence, a: Int, b: Int, ca: Int, cb: Int, x: Float, y: Float, rtl: Boolean, p: Paint) { note(t.subSequence(a, b).toString(), x, y, p) }
        override fun drawTextRun(t: CharArray, i: Int, c: Int, ci: Int, cc: Int, x: Float, y: Float, rtl: Boolean, p: Paint) { note(String(t, i, c), x, y, p) }
        private fun plate(r: RectF, p: Paint) {
            if (p.style == Paint.Style.STROKE || p.alpha < 100 || p.maskFilter != null) return
            val m = Matrix(); @Suppress("DEPRECATION") getMatrix(m); val q = RectF(r); m.mapRect(q)
            if (q.width() > 40 && q.height() > 30) plates += Plate(q, p.alpha, n++)
        }
        override fun drawRoundRect(r: RectF, rx: Float, ry: Float, p: Paint) { plate(r, p) }
        override fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, p: Paint) { plate(RectF(l, t, r, b), p) }
        override fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) { plate(RectF(l, t, r, b), p) }
        override fun drawRect(r: Rect, p: Paint) { plate(RectF(r), p) }
        override fun drawRect(r: RectF, p: Paint) { plate(r, p) }
        // Nothing is painted (the card shaders cannot run on this kind of canvas), only noted.
        override fun drawPath(p: Path, q: Paint) {}
        override fun drawPaint(p: Paint) {}
        override fun drawCircle(x: Float, y: Float, r: Float, p: Paint) {}
        override fun drawOval(r: RectF, p: Paint) {}
        override fun drawBitmap(b: Bitmap, x: Float, y: Float, p: Paint?) {}
        override fun drawBitmap(b: Bitmap, s: Rect?, d: RectF, p: Paint?) {}
        override fun drawBitmap(b: Bitmap, s: Rect?, d: Rect, p: Paint?) {}
        override fun drawBitmap(b: Bitmap, m: Matrix, p: Paint?) {}
        override fun drawColor(c: Int) { if (Color.alpha(c) > 100) plate(RectF(clipBounds), Paint().apply { color = c }) }
    }

    @Suppress("UNCHECKED_CAST", "PrivateApi", "DiscouragedPrivateApi")
    private fun roots(): List<View> {
        val g = Class.forName("android.view.WindowManagerGlobal"); val i = g.getMethod("getInstance").invoke(null)
        return (g.getDeclaredField("mViews").apply { isAccessible = true }.get(i) as List<View>).filter { it.isShown && it.width > 0 }
    }

    private fun find(v: View): Tray? = if (v is Tray) v.takeIf { it.isShown } else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }

    private fun scrolls(v: View): List<View> = if (!v.isShown) emptyList() else (if (v is android.widget.ScrollView) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { scrolls(g.getChildAt(it)) } } ?: emptyList())
    /** Whether [this] stands on its head (the other player's sheet). */
    private fun View.rotationOnScreen(): Boolean = generateSequence(parent) { it.parent }.filterIsInstance<RotateLayout>().fold(0) { s, l -> s + l.angle } % 360 == 180

    private fun run(name: String) {
        val all = roots(); val screen = all.maxOf { it.width } to all.maxOf { it.height }
        val c = Rec(Bitmap.createBitmap(screen.first, screen.second, Bitmap.Config.ARGB_8888))
        for (v in all) {
            val at = IntArray(2); v.getLocationOnScreen(at)
            c.save(); c.translate(at[0].toFloat(), at[1].toFloat()); v.draw(c); c.restore()
        }
        val full = RectF(0f, 0f, screen.first.toFloat(), screen.second.toFloat()); val area = full.width() * full.height()
        fun hides(p: Plate) = p.alpha > 190 || p.r.width() * p.r.height() > area * 0.45f && p.alpha > 120
        val seen = c.texts.filter { t -> c.plates.none { it.n > t.n && hides(it) && it.r.contains(t.r.centerX(), t.r.centerY()) } }
        var bad = 0
        fun say(kind: String, t: Txt, more: String = "") { bad++; Log.i(TAG, "$name | $kind | ${t.s.replace('\n', ' ')} | ${t.r.left.toInt()},${t.r.top.toInt()}-${t.r.right.toInt()},${t.r.bottom.toInt()} | ${"%.1f".format(t.size)} $more") }
        val tray = all.firstNotNullOfOrNull { find(it) }
        // A long page: the line at the edge that can still be scrolled to is not a mistake.
        val scrolls = all.flatMap { scrolls(it) }
        fun atEdge(t: Txt) = scrolls.any { v ->
            val a = IntArray(2); v.getLocationOnScreen(a); val r = RectF(a[0].toFloat(), a[1].toFloat(), a[0].toFloat() + v.width, a[1].toFloat() + v.height)
            val m = v.rotationOnScreen(); val up = v.canScrollVertically(if (m) 1 else -1); val down = v.canScrollVertically(if (m) -1 else 1)
            if (m) r.offset(-v.width.toFloat(), -v.height.toFloat())
            t.r.centerX() in r.left..r.right && (up && t.r.top < r.top + 2 || down && t.r.bottom > r.bottom - 2)
        }
        // A sheet over the table: its text lies on the sheet, not on the tray.
        val first = c.texts.firstOrNull()?.n ?: 0
        fun onSheet(t: Txt) = c.plates.any { it.n in (first + 1) until t.n && hides(it) && it.r.width() * it.r.height() > area * 0.3f && it.r.contains(t.r.centerX(), t.r.centerY()) }
        for (t in seen) {
            if (atEdge(t)) continue
            if (!full.contains(t.r)) say("off", t)
            else if (t.clipped) say("clip", t)
            if (t.size < MIN) say("small", t)
            val under = c.plates.filter { it.n < t.n && it.r.contains(t.r.centerX(), t.r.centerY()) }.maxByOrNull { it.n }?.takeIf { it.r.width() < full.width() * 0.99f || it.r.height() < full.height() * 0.5f }
            if (under != null && !RectF(under.r).apply { inset(4f, 2f) }.contains(t.r)) say("panel", t, "in ${under.r.toShortString()}")
            c.plates.firstOrNull { it.n > t.n && hides(it) && RectF.intersects(it.r, t.r) }?.let { say("covered", t, "by ${it.r.toShortString()}") }
            if (tray != null && under == null && !onSheet(t)) {
                val a = IntArray(2); tray.floor.getLocationOnScreen(a)
                val f = RectF(a[0].toFloat(), a[1].toFloat(), a[0] + tray.floor.width.toFloat(), a[1] + tray.floor.height.toFloat())
                if (f.contains(t.r.centerX(), t.r.centerY())) {
                    val cut = f.width() * 0.215f
                    val over = listOf(t.r.left to t.r.top, t.r.right to t.r.top, t.r.left to t.r.bottom, t.r.right to t.r.bottom).any { (x, y) ->
                        min(x - f.left, f.right - x) + min(y - f.top, f.bottom - y) < cut || x < f.left || x > f.right }
                    if (over) say("rim", t)
                }
            }
        }
        for ((i, a) in seen.withIndex()) for (b in seen.drop(i + 1)) {
            val x = RectF(a.r); if (x.intersect(b.r) && x.width() > 3 && x.height() > 3) say("overlap", a, "with ${b.s} ${b.r.toShortString()}")
        }
        Log.i(TAG, "$name done texts=${seen.size} problems=$bad smallest=${seen.minOfOrNull { it.size }}")
        c.bmp.recycle()
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object { const val TAG = "Fit"; const val MIN = 27.5f }
}
