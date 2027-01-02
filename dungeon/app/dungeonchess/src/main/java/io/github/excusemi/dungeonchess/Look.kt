package io.github.excusemi.dungeonchess

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.random.Random

/**
 * The theme in one place (dungeon/ART-DIRECTION.md "Cards on the table"): palette, table surface, cardstock objects,
 * fonts and window mode. Swap a direction by editing this file.
 */
object Look {
    const val BAIZE = 0xFF17362F.toInt()
    const val CARDSTOCK = 0xFFF3E6C4.toInt()
    const val INK = 0xFF3A2414.toInt()
    const val AUBERGINE = 0xFF1C0D2C.toInt()
    const val GOLD = 0xFFD19A2E.toInt()
    const val WAX = 0xFFB3322C.toInt()
    const val SQUARE_LIGHT = 0xFFBCA077.toInt()
    const val SQUARE_DARK = 0xFF4A3428.toInt()
    const val PIECE_IVORY = 0xFFFBF3DE.toInt()
    const val PIECE_BLACK = 0xFF1A1A1E.toInt()
    /** Text on bare baize (three words at most). */
    const val ON_BAIZE = CARDSTOCK

    fun display(c: Context) = c.resources.getFont(R.font.cinzel)

    /**
     * Every activity draws at the scale of the screen's width: 720 dp wide, font scale 1. The real Evo is about 280 dpi,
     * where anything in dp or sp came out 1.75 times too large. For attachBaseContext.
     */
    /**
     * How wide the game is on a screen of [wide] x [high] pixels: all of it on the Evo and on a phone; on anything broader, such as a tablet, upright or lying,
     * a column in the middle with the shape of a phone, between dark walls (owner 2026-12-30).
     */
    fun column(wide: Int, high: Int): Int = if (high * 720L >= wide * 1440L) wide else (high * 720L / 1560).toInt().coerceIn(1, wide)
    /** A screen that stands on its side by itself and is low, such as that of a chess clock (1280 x 480): twice as wide as high or more. [turned]: the picture is a quarter turn off how the device stands. A phone on its side is not one. */
    fun low(wide: Int, high: Int, turned: Boolean): Boolean = if (turned) high >= wide * 2L else wide >= high * 2L
    fun low(c: Context): Boolean { val p = android.graphics.Point(); return runCatching { val d = (c.applicationContext ?: c).getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION") d.getRealSize(p); p.x > 0 && low(p.x, p.y, d.rotation % 2 == 1) }.getOrDefault(false) }
    /** An activity that has a page for the whole width of a low screen ([WideTable]); the others are a column there. */
    interface Broad { val broad: Boolean }
    fun broad(c: Context) = (c as? Broad)?.broad == true
    /** How much of a window [all] wide the game has. */
    fun span(c: Context, all: Int) = if (broad(c)) all else column(c).coerceAtMost(all)
    /** A page of a menu is higher than a low screen: there it scrolls. */
    const val PAGE = 1560
    fun page(a: Activity, page: View): View {
        if (!low(a)) return page
        val high = View.MeasureSpec.makeMeasureSpec(io.github.excusemi.dungeonchess.fx.ui21.U.ipx(PAGE), View.MeasureSpec.EXACTLY)
        val inner = object : android.widget.FrameLayout(a) { override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, high) }.apply { clipChildren = false; addView(page, android.widget.FrameLayout.LayoutParams(-1, -1)) }
        return android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; contentDescription = "low_page"; addView(inner)
            // A list inside the page scrolls first, then the page.
            fun lists(v: View) { if (v is android.widget.ScrollView && v !== this) v.isNestedScrollingEnabled = true; (v as? android.view.ViewGroup)?.let { g -> for (i in 0 until g.childCount) lists(g.getChildAt(i)) } }
            viewTreeObserver.addOnGlobalLayoutListener { lists(inner) } }
    }
    /** [column] of the screen, or of the window when it shares the screen. */
    fun column(c: Context): Int { val m = c.resources.displayMetrics; val p = android.graphics.Point()
        // The bars of the system are hidden: the real height counts, not what is left beside them.
        @Suppress("DEPRECATION") runCatching { (c.applicationContext ?: c).getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealSize(p) }
        if (low(c) && p.x > 0) return minOf(p.x, p.y)
        val whole = p.x > 0 && m.widthPixels >= p.x * 9 / 10 && m.heightPixels >= p.y * 8 / 10; return column(if (whole) p.x else m.widthPixels, if (whole) p.y else m.heightPixels) }
    fun fixedScale(base: Context): Context {
        val m = base.resources.displayMetrics; val c = base.resources.configuration
        realDpi = m.densityDpi.coerceAtLeast(1)
        real = "screen ${m.widthPixels}x${m.heightPixels}, ${m.densityDpi} dpi, font scale ${c.fontScale}, Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MODEL}, app ${BuildConfig.VERSION_NAME}"
        val wide = column(base)
        val o = android.content.res.Configuration(c)
        o.densityDpi = (160f * wide / 720).toInt().coerceAtLeast(1); o.fontScale = 1f
        fun dp(px: Int) = px * 160 / o.densityDpi
        o.screenWidthDp = dp(m.widthPixels); o.screenHeightDp = dp(m.heightPixels); o.smallestScreenWidthDp = dp(wide)
        // The column stands upright, also on a tablet that lies down.
        o.orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
        return base.createConfigurationContext(o)
    }
    /** The device's own numbers, for the diagnostic page. */
    var real = ""; private set

    /** Fullscreen immersive: no status bar, gesture bar or clock over the table. */
    /** A tablet is held either way; a phone and the Evo only upright. */
    private fun turn(a: Activity, upright: Boolean) {
        if (low(a)) { a.requestedOrientation = if (upright) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; return }
        if (AidlBoard.choice(a) && column(a).let { c -> val p = android.graphics.Point(); @Suppress("DEPRECATION") a.windowManager.defaultDisplay.getRealSize(p); minOf(p.x, p.y) * 160 / realDpi >= 600 && c < maxOf(p.x, p.y) }) a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }
    private var realDpi = 160
    /** [upright]: two players, also on a low screen: it lies between them. */
    fun immersive(a: Activity, upright: Boolean = false) {
        turn(a, upright)
        WindowCompat.setDecorFitsSystemWindows(a.window, false)
        WindowInsetsControllerCompat(a.window, a.window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // Android 15 and later draw under the camera, whatever a page asks: it starts below it.
        if (android.os.Build.VERSION.SDK_INT >= 28) a.findViewById<View>(android.R.id.content)?.setOnApplyWindowInsetsListener { v, i -> v.setPadding(0, if (a.window.attributes.layoutInDisplayCutoutMode == android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) 0 else i.displayCutout?.safeInsetTop ?: 0, 0, 0); walls(a); i }
        walls(a)
        // A low screen is turned by the page itself, after it was built: its walls, and the bars once more.
        if (low(a)) a.window.decorView.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) v.post { walls(a); WindowInsetsControllerCompat(a.window, v).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) } } }
    }
    /** The place of the game on a broad screen: [column], the rest is wall. */
    fun walls(a: Activity) {
        val v = a.findViewById<android.view.ViewGroup>(android.R.id.content) ?: return; val d = a.window.decorView; val wide = d.width.takeIf { it > 0 } ?: real(a)
        val side = if (broad(a)) 0 else (wide - column(a)).coerceAtLeast(0) / 2; if (v.paddingLeft != side || v.paddingRight != side) v.setPadding(side, v.paddingTop, side, v.paddingBottom)
        if (side > 0 && d.tag != "walls") { d.tag = "walls"; a.window.setBackgroundDrawable(Walls(a)) }
    }
    private fun real(a: Activity): Int { val p = android.graphics.Point(); @Suppress("DEPRECATION") a.windowManager.defaultDisplay.getRealSize(p); return p.x }
    /** The screen was turned or made smaller: everything is built again in its new size. */
    fun refit(a: Activity) { if (kotlin.math.abs(column(a) / 720f - io.github.excusemi.dungeonchess.fx.ui21.U.u) > 0.01f) a.recreate() else walls(a) }
    /** Dark stone beside the game, darker toward it. */
    private class Walls(private val c: Context) : Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG); private val stone by lazy { io.github.excusemi.dungeonchess.fx.ui21.U.raw(c, "bg_quiet") }
        override fun draw(cv: android.graphics.Canvas) { cv.drawColor(0xFF0A0808.toInt()); val b = stone ?: return; val w = bounds.width(); val h = bounds.height(); val k = maxOf(w / b.width.toFloat(), h / b.height.toFloat())
            cv.save(); cv.translate((w - b.width * k) / 2, (h - b.height * k) / 2); cv.scale(k, k); cv.drawBitmap(b, 0f, 0f, p); cv.restore(); cv.drawColor(0x8C060505.toInt()) }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
    }

    /** A cardstock object: cream, 2 dp ink outline, rounded corners. [accent] outlines it in gold (selected). */
    fun cardstock(c: Context, accent: Boolean = false, radiusDp: Float = 10f): Drawable {
        val dp = c.resources.displayMetrics.density
        return GradientDrawable().apply { cornerRadius = radiusDp * dp; setColor(CARDSTOCK); setStroke(((if (accent) 3 else 2) * dp).toInt(), if (accent) GOLD else INK) }
    }

    /** The table: flat baize with fine fibre noise, drifting very slowly. */
    class Table(context: Context) : View(context) {
        private val paint = Paint()
        private val m = Matrix()
        private val start = System.currentTimeMillis()

        init {
            val n = 256
            val px = IntArray(n * n)
            val rnd = Random(7)
            for (i in px.indices) {
                val v = rnd.nextInt(-9, 10)
                px[i] = Color.rgb((0x17 + v).coerceIn(0, 255), (0x36 + v).coerceIn(0, 255), (0x2F + v).coerceIn(0, 255))
            }
            paint.shader = BitmapShader(Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            paint.isFilterBitmap = true
        }

        override fun onDraw(c: Canvas) {
            // Static: a full-screen redraw for a drift costs every frame of the whole window (perf, battery).
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
    }

    /** A view-local point in window coordinates (on a broad screen: from the left side of [column]) (follows view transforms and [RotateLayout]s). */
    fun toWindow(v: View, x: Float, y: Float): android.graphics.PointF {
        val pt = floatArrayOf(x, y)
        var cur: View? = v
        while (cur != null) {
            cur.matrix.takeIf { !it.isIdentity }?.mapPoints(pt)
            pt[0] += cur.left - cur.scrollX; pt[1] += cur.top - cur.scrollY
            val p = cur.parent as? View ?: break
            if (p is RotateLayout) p.contentMatrix().mapPoints(pt)
            // Beside a column there is wall: points count from the game itself.
            if (p.id == android.R.id.content) pt[0] -= p.paddingLeft
            cur = p
        }
        return android.graphics.PointF(pt[0], pt[1])
    }

    /** The other way round: a window point in [v]'s own coordinates. */
    fun fromWindow(v: View, x: Float, y: Float): android.graphics.PointF {
        val o = toWindow(v, 0f, 0f); val a = toWindow(v, 1f, 0f); val b = toWindow(v, 0f, 1f)
        val m = android.graphics.Matrix().apply { setValues(floatArrayOf(a.x - o.x, b.x - o.x, o.x, a.y - o.y, b.y - o.y, o.y, 0f, 0f, 1f)) }
        val inv = android.graphics.Matrix(); if (!m.invert(inv)) return android.graphics.PointF(x, y)
        val p = floatArrayOf(x, y); inv.mapPoints(p); return android.graphics.PointF(p[0], p[1])
    }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The house shadow under an object drawn in [r] (table space: 3 dp down-right, 45 %). */
    fun shadow(c: Canvas, r: RectF, radius: Float, dp: Float, lifted: Boolean = false) {
        shadowPaint.color = 0x73000000
        shadowPaint.maskFilter = android.graphics.BlurMaskFilter((if (lifted) 16 else 8) * dp / 2, android.graphics.BlurMaskFilter.Blur.NORMAL)
        val o = (if (lifted) 12 else 3) * dp
        c.drawRoundRect(r.left + o, r.top + o, r.right + o, r.bottom + o, radius, radius, shadowPaint)
    }
}

fun Context.str(name: String, vararg args: Any): String {
    val id = resources.getIdentifier(MsgText.name(name, AidlBoard.touch(this)), "string", packageName)
    // Without arguments the text itself, also when it has places to fill in (GameSetup.winsLine does that).
    return if (id == 0) name else say(id, *args)
}

/** A text that may name the boss ([Boss.fill]); every string with {boss} goes through here or through [str] or [MsgText]. */
fun Context.say(id: Int, vararg args: Any): String = Boss.fill(getString(id), this).let { if (args.isEmpty()) it else String.format(resources.configuration.locales[0], it, *args) }
