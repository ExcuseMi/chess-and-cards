package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.*
import io.github.excusemi.dungeonchess.fx.ui21.U

/** The pictures of the players: the animals of our own cards, their heads in a round bronze frame. */
object PlayerPics {
    /** The middle of the head and the width around it, as parts of the card's width and height. */
    class Crop(val card: String, val x: Float, val y: Float, val w: Float)
    val ALL = linkedMapOf(
        "fox" to Crop("ambush", .60f, .38f, .62f), "owl" to Crop("advisor", .52f, .21f, .56f), "tortoise" to Crop("shield", .72f, .47f, .50f), "raven" to Crop("ravens", .56f, .32f, .46f),
        "dragon" to Crop("fire_dragon", .60f, .36f, .50f), "cheetah" to Crop("haste", .80f, .28f, .40f), "cat" to Crop("nine_lives", .52f, .28f, .44f), "rooster" to Crop("marching_orders", .68f, .22f, .52f),
        "mouse" to Crop("spy", .50f, .43f, .56f), "fish" to Crop("lucky_throw", .72f, .28f, .56f), "rabbit" to Crop("bunny_hop", .70f, .26f, .46f), "butterfly" to Crop("second_chance", .47f, .32f, .84f))
    private const val S = 170
    private val made = HashMap<String, Bitmap>()

    /** [pic] null: a guest or no picture yet, the white king. */
    fun of(c: Context, pic: String?): Bitmap = made.getOrPut(pic ?: PieceArt.look.dir) {
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val m = S / 2f; val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = 0xFF14100C.toInt(); cv.drawCircle(m, m, m - 6, p)
        val k = ALL[pic]; val art = k?.let { x -> c.resources.getIdentifier("card_" + x.card, "drawable", c.packageName).takeIf { it != 0 }?.let { BitmapFactory.decodeResource(c.resources, it, BitmapFactory.Options().apply { inScaled = false }) } }
        if (k != null && art != null) {
            val w = k.w * art.width; val l = (k.x * art.width - w / 2).coerceIn(0f, art.width - w); val t = (k.y * art.height - w / 2).coerceIn(0f, art.height - w); val z = (S - 20) / w
            p.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setTranslate(-l, -t); postScale(z, z); postTranslate(10f, 10f) }) }
            cv.drawCircle(m, m, m - 10, p); p.shader = null; art.recycle()
        } else PieceArt.draw(cv, c, 'K', m, m, S * 0.70f)
        p.style = Paint.Style.STROKE; p.strokeWidth = 9f
        p.shader = LinearGradient(0f, 0f, S.toFloat(), S.toFloat(), intArrayOf(0xFFE0B770.toInt(), 0xFF8A5F2C.toInt(), 0xFFB98A48.toInt(), 0xFF5C3D1A.toInt()), null, Shader.TileMode.CLAMP)
        cv.drawCircle(m, m, m - 7, p); p.shader = null; p.strokeWidth = 2f; p.color = 0xFF1A1008.toInt(); cv.drawCircle(m, m, m - 13, p); cv.drawCircle(m, m, m - 2, p)
        b
    }
}
