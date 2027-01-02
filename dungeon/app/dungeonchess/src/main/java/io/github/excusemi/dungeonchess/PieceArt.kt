package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable

/**
 * The pictures of the pieces and of their board, from one place, in two paints ([Look]): the shapes of chess diagrams (owner 2026-12-30), 320 x 320 each, all on one foot line. The set is a choice under Options ([Device.EVO]) and holds for everything drawn from here. [onSquare]: on a board, inside a marked square's frame. [draw]: straight on a plate; the black ones have a bronze edge for that.
 */
object PieceArt {
    /** [dir]: its folder in the assets. [size]: how large a picture is on a square, of its side. */
    enum class Look(val dir: String, val size: Float) {
        /** Bone and dark wood on a wooden board (art/look/pieces_flat). */
        WOOD("pieces", 0.83f),
        /** As the owner's Evo: satin white and black on white and grey (art/look/pieces_evo). */
        EVO("pieces_evo", 0.83f)
    }
    @Volatile var look = Look.WOOD; private set
    fun choose(c: Context) { look = if (AppPrefs.of(c).getBoolean(Device.EVO, Device.evo(c))) Look.EVO else Look.WOOD }
    private val NAMES = mapOf('p' to "pawn", 'n' to "knight", 'b' to "bishop", 'r' to "rook", 'q' to "queen", 'k' to "king")
    fun file(k: Char) = "piece_" + (if (k.isUpperCase()) "white_" else "black_") + NAMES.getValue(k.lowercaseChar()) + ".webp"
    /** The picture: where the foot stands in it, of its side. */
    const val FOOT = 316f / 320
    /** How wide each really is in it, of its side; all stand in the middle. */
    fun wide(k: Char) = when (k.lowercaseChar()) { 'p' -> 0.613f; 'r' -> 0.71f; 'n' -> 0.831f; 'b' -> 0.85f; 'k' -> 0.856f; else -> 0.95f }
    /** On a square, of its side: the foot above the bottom edge. */
    const val RISE = 0.105f
    /** A marked square, all of its side: the frame in from the edge, its thickness and its corners. */
    const val FRAME_IN = 0.03f; const val FRAME = 0.045f; const val ROUND = 0.09f
    /** Where the picture lies on a square from ([x], [y]) with side [s]: left, top, side. */
    fun place(x: Float, y: Float, s: Float, of: Look = look) = floatArrayOf(x + s * (1 - of.size) / 2, y + s * (1 - RISE - of.size * FOOT), s * of.size)
    /** The screen colour [c] of a mark or an arrow as this board needs it: on the light squares red, green and blue are deeper. */
    fun ink(c: Int) = if (look == Look.WOOD) c else Meaning.entries.firstOrNull { it.screen == c }?.deep ?: c
    /** A light colour is lost on the light squares: this dark line goes round it then; 0: none needed. */
    fun rim(c: Int) = if (look == Look.WOOD || 0.30f * Color.red(c) + 0.59f * Color.green(c) + 0.11f * Color.blue(c) < 150) 0 else 0xFF26282E.toInt()
    /** How strongly a marked square is filled, 0 to 255. */
    val fill get() = if (look == Look.WOOD) 77 else 105

    private val made = HashMap<String, Bitmap>()
    private fun load(c: Context, f: String, of: Look = look) = made.getOrPut(of.dir + f) { c.assets.open(of.dir + "/$f").use { BitmapFactory.decodeStream(it)!! }.also { it.setHasMipMap(true) } }
    private const val AIR = 40
    private fun light(c: Context, k: Char) = made.getOrPut("light ${look.dir} $k") { val a = load(c, file(k)).extractAlpha()
        Bitmap.createBitmap(320 + 2 * AIR, 320 + 2 * AIR, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).drawBitmap(a, AIR.toFloat(), AIR.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xC8D9A766.toInt(); maskFilter = BlurMaskFilter(22f, BlurMaskFilter.Blur.NORMAL) }); b.setHasMipMap(true) } }
    private fun shape(c: Context, k: Char) = made.getOrPut("shape ${look.dir} $k") { load(c, file(k)).extractAlpha() }
    private val out = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT) }
    /** Takes the piece on the square around ([x], [y]), with [gap] around it, out of what is drawn in this layer: an arrow never touches a piece. */
    fun cut(cv: Canvas, c: Context, k: Char, x: Float, y: Float, s: Float, gap: Float) {
        val (l, t, d) = place(x - s / 2, y - s / 2, s); val b = shape(c, k)
        for (i in 0 until 12) { val a = i * Math.PI / 6; val dx = gap * Math.cos(a).toFloat(); val dy = gap * Math.sin(a).toFloat(); cv.drawBitmap(b, null, RectF(l + dx, t + dy, l + d + dx, t + d + dy), out) }
    }
    /** Whether the piece, with [gap] around it, covers the point ([x], [y]) from the middle of its square; in squares. */
    fun covers(c: Context, k: Char, x: Float, y: Float, gap: Float): Boolean {
        val b = load(c, file(k)); val (l, t, d) = place(-0.5f, -0.5f, 1f)
        fun at(px: Float, py: Float): Boolean { val u = ((px - l) / d * b.width).toInt(); val v = ((py - t) / d * b.height).toInt(); return u in 0 until b.width && v in 0 until b.height && Color.alpha(b.getPixel(u, v)) > 100 }
        return at(x, y) || (0 until 8).any { val a = it * Math.PI / 4; at(x + gap * Math.cos(a).toFloat(), y + gap * Math.sin(a).toFloat()) }
    }
    private val reaches = HashMap<String, Float>()
    /** How far the piece comes from the middle of its square toward ([dx], [dy]), a direction of length 1, in a lane of [half] to both sides; in squares. */
    fun reach(c: Context, k: Char, dx: Float, dy: Float, half: Float): Float = reaches.getOrPut("${look.dir} $k ${(dx * 100).toInt()} ${(dy * 100).toInt()} ${(half * 100).toInt()}") {
        val b = load(c, file(k)); val (l, t, d) = place(-0.5f, -0.5f, 1f); var far = 0f
        for (py in 0 until b.height step 4) for (px in 0 until b.width step 4) if (Color.alpha(b.getPixel(px, py)) > 100) {
            val x = l + d * px / b.width; val y = t + d * py / b.height
            if (kotlin.math.abs(x * dy - y * dx) <= half) far = maxOf(far, x * dx + y * dy)
        }
        far
    }
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); private val box = RectF()
    private val red = Paint(Paint.ANTI_ALIAS_FLAG); private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    /** Drawn in the set there is at that moment, so a picture that is already on the screen changes with it. */
    fun drawable(c: Context, k: Char): Drawable = object : Drawable() {
        private val q = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        override fun draw(cv: Canvas) = cv.drawBitmap(load(c, file(k)), null, bounds, q)
        override fun getIntrinsicWidth() = 320
        override fun getIntrinsicHeight() = 320
        override fun setAlpha(a: Int) { q.alpha = a; invalidateSelf() }
        override fun setColorFilter(f: ColorFilter?) { q.colorFilter = f; invalidateSelf() }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** The large picture of a pawn or what it can become, 420 x 720, all on one scale and one foot line ([BIG_FOOT]). Not kept: it is only seen for a moment. */
    fun big(c: Context, k: Char): Bitmap = c.assets.open(look.dir + "/" + file(k).replace("piece_", "big_")).use { BitmapFactory.decodeStream(it)!! }.also { it.setHasMipMap(true) }
    const val BIG_FOOT = 714f
    /** The squares, A8 at the top left. */
    fun board(cv: Canvas, c: Context, side: Float, of: Look = look) { box.set(0f, 0f, side, side); cv.drawBitmap(load(c, "board.webp", of), null, box, p) }
    /** On the square of [s] around ([x], [y]). */
    fun onSquare(cv: Canvas, c: Context, k: Char, x: Float, y: Float, s: Float, of: Look = look) { val (l, t, z) = place(x - s / 2, y - s / 2, s, of); box.set(l, t, l + z, t + z); cv.drawBitmap(load(c, file(k), of), null, box, p) }
    /** [s] high around ([x], [y]). [taken]: with a small red cross at its foot; [check]: a red light behind it. */
    fun draw(cv: Canvas, c: Context, k: Char, x: Float, y: Float, s: Float, taken: Boolean = false, check: Boolean = false) {
        if (check) { red.shader = RadialGradient(x, y, s * 0.55f, (Meaning.DANGER.screen and 0xFFFFFF).let { intArrayOf(0xD8000000.toInt() or it, 0x80000000.toInt() or it, it) }, floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); cv.drawCircle(x, y, s * 0.55f, red) }
        // Black on dark iron: a soft warm light behind the piece, in its own shape, so that its outline is seen.
        if (k.isLowerCase()) { val b = light(c, k); val g = s * AIR / 320; box.set(x - s / 2 - g, y - s / 2 - g, x + s / 2 + g, y + s / 2 + g); cv.drawBitmap(b, null, box, p) }
        box.set(x - s / 2, y - s / 2, x + s / 2, y + s / 2); cv.drawBitmap(load(c, file(k)), null, box, p)
        if (!taken) return
        val r = s * 0.11f; val mx = x + s * 0.24f; val my = y + s * 0.34f
        for ((w, col) in listOf(0.13f to 0xF0140C08.toInt(), 0.07f to Meaning.DANGER.screen)) { line.strokeWidth = s * w; line.color = col; cv.drawLine(mx - r, my - r, mx + r, my + r, line); cv.drawLine(mx + r, my - r, mx - r, my + r, line) }
    }
}
