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
    fun fixedScale(base: Context): Context {
        val m = base.resources.displayMetrics; val c = base.resources.configuration
        real = "screen ${m.widthPixels}x${m.heightPixels}, ${m.densityDpi} dpi, font scale ${c.fontScale}, Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MODEL}, app ${BuildConfig.VERSION_NAME}"
        val wide = minOf(m.widthPixels, m.heightPixels)
        val o = android.content.res.Configuration(c)
        o.densityDpi = (160f * wide / 720).toInt().coerceAtLeast(1); o.fontScale = 1f
        fun dp(px: Int) = px * 160 / o.densityDpi
        o.screenWidthDp = dp(m.widthPixels); o.screenHeightDp = dp(m.heightPixels); o.smallestScreenWidthDp = dp(wide)
        return base.createConfigurationContext(o)
    }
    /** The device's own numbers, for the diagnostic page. */
    var real = ""; private set

    /** Fullscreen immersive: no status bar, gesture bar or clock over the table. */
    fun immersive(a: Activity) {
        WindowCompat.setDecorFitsSystemWindows(a.window, false)
        WindowInsetsControllerCompat(a.window, a.window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // Android 15 and later draw under the camera, whatever a page asks: it starts below it.
        if (android.os.Build.VERSION.SDK_INT >= 28) a.findViewById<View>(android.R.id.content)?.setOnApplyWindowInsetsListener { v, i -> v.setPadding(0, if (a.window.attributes.layoutInDisplayCutoutMode == android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) 0 else i.displayCutout?.safeInsetTop ?: 0, 0, 0); i }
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

    /** A view-local point in window coordinates (follows view transforms and [RotateLayout]s). */
    fun toWindow(v: View, x: Float, y: Float): android.graphics.PointF {
        val pt = floatArrayOf(x, y)
        var cur: View? = v
        while (cur != null) {
            cur.matrix.takeIf { !it.isIdentity }?.mapPoints(pt)
            pt[0] += cur.left - cur.scrollX; pt[1] += cur.top - cur.scrollY
            val p = cur.parent as? View ?: break
            if (p is RotateLayout) p.contentMatrix().mapPoints(pt)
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
    val id = resources.getIdentifier(name, "string", packageName)
    // Without arguments the text itself, also when it has places to fill in (GameSetup.winsLine does that).
    return if (id == 0) name else say(id, *args)
}

/** A text that may name the boss ([Boss.fill]); every string with {boss} goes through here or through [str] or [MsgText]. */
fun Context.say(id: Int, vararg args: Any): String = Boss.fill(getString(id), this).let { if (args.isEmpty()) it else String.format(resources.configuration.locales[0], it, *args) }
