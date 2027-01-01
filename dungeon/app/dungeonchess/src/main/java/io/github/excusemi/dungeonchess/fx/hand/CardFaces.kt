package io.github.excusemi.dungeonchess.fx.hand

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import io.github.excusemi.dungeonchess.CardType

/** Card kinds are CardType.ordinal: 0 seer, 1 danger_sense, 2 advisor, 3 shield, 4 hourglass, 5 time_traveller, 6 free_lunch, 7 stable_boy, 8 pitchfork, 9 moat. */
enum class Tier(val color: Int) { COMMON(0xFFF2EEE6.toInt()), RARE(0xFFB48CFF.toInt()), EPIC(0xFFE8B54A.toInt()) }

object CardInfo {
    val IDS = arrayOf("seer", "danger_sense", "advisor", "shield", "hourglass", "time_traveller", "free_lunch", "stable_boy", "pitchfork", "moat",
        "armour", "haste", "resurrect", "lucky_throw", "second_chance", "treasure_chest",
        "ambush", "spy", "three_doors", "marching_orders", "crystal_ball", "fire_dragon", "double_or_nothing",
        "duel", "wolverine", "ram", "hawk", "teleport", "bunny_hop", "freeze", "spear", "bodyguard", "rescue", "pegasus", "nine_lives", "porcupine", "tracker", "second_opinion", "payday", "loose_pieces", "pick_a_card", "bigger_pouch", "true_colors", "upgrade")
    // As printed on the serious card art (cards_serious.py FACES): advisor and shield rare, hourglass common.
    val TIERS = arrayOf(Tier.COMMON, Tier.COMMON, Tier.RARE, Tier.RARE, Tier.COMMON, Tier.EPIC, Tier.COMMON, Tier.COMMON, Tier.RARE, Tier.RARE,
        Tier.COMMON, Tier.RARE, Tier.EPIC, Tier.COMMON, Tier.RARE, Tier.COMMON,
        Tier.COMMON, Tier.COMMON, Tier.COMMON, Tier.COMMON, Tier.EPIC, Tier.RARE, Tier.RARE,
        Tier.COMMON, Tier.EPIC, Tier.COMMON, Tier.RARE, Tier.RARE, Tier.COMMON, Tier.RARE, Tier.COMMON, Tier.EPIC, Tier.COMMON, Tier.COMMON, Tier.RARE, Tier.COMMON)
    fun tier(kind: Int) = TIERS[kind.coerceIn(0, TIERS.size - 1)]
    /** Mana cost per kind, set from rules.json cardCosts (BUILD-SPEC); by tier until then. */
    @Volatile var costs: IntArray? = null
    /** The numbers of the stronger versions, set with [costs]. */
    @Volatile var rules: io.github.excusemi.dungeonchess.Rules? = null
    fun power(card: CardType, v: Int) = (rules ?: io.github.excusemi.dungeonchess.Rules()).power(card, v)
    /** From this number on the die of version [v] gives the most. */
    fun top(v: Int) = (rules ?: io.github.excusemi.dungeonchess.Rules()).luck(v).second + 1
    /** What version [v] costs: the price of the plain card, or a lower one. */
    fun cost(kind: Int, v: Int) = if (v < 2) cost(kind) else rules?.cost(CardType.entries[kind], v) ?: cost(kind)
    fun cost(kind: Int) = costs?.getOrNull(kind) ?: (tier(kind).ordinal + 1)
}

/** The metal of a card's edge, dark to light (art/src/look_materials.py). */
enum class Metal(vararg val ramp: Int) {
    GOLD(0x180C06, 0x603814, 0xBE8438, 0xFAD480, 0xFFFAE2), IRON(0x08090C, 0x24272F, 0x585E6E, 0xA0A8BA, 0xECF0FA), COPPER(0x1A0804, 0x622614, 0xBC5832, 0xF4A070, 0xFFE8D4),
    JADE(0x02120E, 0x0A3E30, 0x228060, 0x78CEA4, 0xE2FFF0), EMBER(0x0A0303, 0x2E0A08, 0x70180E, 0xD6461C, 0xFFC46E), IVORY(0x281E14, 0x705E46, 0xBEAC8C, 0xECE0C6, 0xFFFCF2);
    companion object {
        /** What a card is made of tells what it does: copper lays a trap, jade protects, iron looks ahead, gold gives. */
        fun of(kind: Int) = when (CardType.entries[kind]) {
            CardType.AMBUSH, CardType.THREE_DOORS, CardType.DOUBLE_OR_NOTHING, CardType.HASTE, CardType.RAM, CardType.BUNNY_HOP, CardType.SPEAR, CardType.PEGASUS -> COPPER
            CardType.SHIELD, CardType.LUCKY_THROW, CardType.BODYGUARD, CardType.RESCUE, CardType.NINE_LIVES, CardType.PORCUPINE -> JADE
            CardType.FIRE_DRAGON, CardType.RESURRECT, CardType.WOLVERINE, CardType.DUEL, CardType.UPGRADE -> EMBER
            CardType.SPY, CardType.CRYSTAL_BALL, CardType.ARMOUR, CardType.FREEZE, CardType.HAWK, CardType.TELEPORT, CardType.LOOSE_PIECES, CardType.TRUE_COLORS -> IRON
            CardType.TREASURE_CHEST, CardType.MARCHING_ORDERS, CardType.PAYDAY, CardType.BIGGER_POUCH -> GOLD
            else -> IVORY
        }
    }
}

/**
 * What a stronger card has round its picture, by what the card does (owner, 2027-01-01: "way over the top", "they should still look like cards"): the same thin metal
 * edge as the plain one and inside it one line in [light] for +, two for ++. The words that got better have that colour too.
 */
enum class Frame(val light: Int) {
    LOOK(0xFFCDA0FF.toInt()), GUARD(0xFF78F096.toInt()), TRAP(0xFFFFAA46.toInt()), GEMS(0xFFFFD65A.toInt()), ADVICE(0xFF8CD7FF.toInt());
    companion object {
        fun of(kind: Int) = when (CardType.entries[kind]) {
            CardType.SPY, CardType.CRYSTAL_BALL, CardType.LOOSE_PIECES, CardType.TRUE_COLORS -> LOOK
            CardType.SHIELD -> GUARD
            CardType.AMBUSH, CardType.THREE_DOORS, CardType.DOUBLE_OR_NOTHING -> TRAP
            CardType.PAYDAY, CardType.TREASURE_CHEST, CardType.BIGGER_POUCH, CardType.MARCHING_ORDERS -> GEMS
            else -> ADVICE
        }
        /** How far line [i] lies inside the edge, as a part of the width. */
        fun line(i: Int) = 0.036f + 0.026f * i
        /** The part of the width words may take on version [v]: [plain] on the normal card. */
        fun room(v: Int, plain: Float) = if (v < 2) plain else minOf(plain, 0.93f - 2 * line(v - 2))
    }
}

/**
 * Card bitmaps (0.6.2, art/look): the picture fills the card, a thin stepped metal edge, one large gem with the cost and the
 * name; the large face also says what the card does. The hand draws [hand]: one immutable picture per kind at the size it
 * has on the screen, so a card at rest is one plain bitmap (Android 11 on the Evo lost cards with clip paths and blending
 * per frame). [front] is the large face for the zoom and the table; only the last two are kept. Every face has [PAD]
 * transparent pixels round the [BODY_W] x [BODY_H] card.
 */
class CardFaces(private val context: Context) {
    companion object {
        const val PAD = 33; const val BODY_W = 480; const val BODY_H = 720
        /** Height by width of a face with its padding. */
        const val RATIO = (BODY_H + 2f * PAD) / (BODY_W + 2f * PAD)
        /** The height of the plain letter by the width of the card. */
        private const val PLAIN = 0.165f
        private val stops = floatArrayOf(0f, 0.25f, 0.5f, 0.8f, 1.1f)
        private fun metal(m: Metal): IntArray = IntArray(256) { i ->
            val l = (i / 255f * 1.3f).coerceAtMost(1.1f); val k = (stops.indexOfLast { it <= l }).coerceIn(0, 3); val f = (l - stops[k]) / (stops[k + 1] - stops[k])
            fun ch(s: Int) = (((m.ramp[k] shr s) and 255) * (1 - f) + ((m.ramp[k + 1] shr s) and 255) * f).toInt()
            (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
    private val res = context.resources
    /** The edge over a card of [fw] by [fh] at the corner of [c], and the lines of a stronger card. */
    private fun drawEdge(c: Canvas, kind: Int, v: Int, fw: Float, fh: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }; val light = Frame.of(kind).light and 0xFFFFFF
        for (i in 0 until v - 1) { val a = fw * Frame.line(i); val r = fw * 0.03f; val box = RectF(a, a, fw - a, fh - a)
            for ((wide, alpha) in listOf(0.030f to 0x28, 0.018f to 0x48, 0.009f to 0xE6)) { p.strokeWidth = fw * wide; p.color = (alpha shl 24) or light; c.drawRoundRect(box, r, r, p) } }
        c.drawBitmap(edge(Metal.of(kind)), null, RectF(0f, 0f, fw, fh), fine)
    }
    /** The pictures of the stronger versions, a good deal quieter than they were painted. */
    private val calm = ColorMatrix().apply { setSaturation(0.72f); postConcat(ColorMatrix(floatArrayOf(0.82f, 0f, 0f, 0f, 0f, 0f, 0.82f, 0f, 0f, 0f, 0f, 0f, 0.82f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))) }
    /** How strong each kind is here; what is not in it is a plain card. */
    var versions: Map<Int, Int> = emptyMap(); set(v) { if (v == field) return; synchronized(this) { field = v }; make() }
    /** The kinds of which a picture for the hand is kept: those that lie in it. What leaves it goes; what comes is made off the main thread, while it still shows its back. */
    var held: Set<Int> = emptySet(); set(v) { if (v == field) return; synchronized(this) { field = v }; make() }
    private fun make() { if (handW <= 0) return
        maker.execute { runCatching { synchronized(this) { hands.keys.retainAll(held.mapTo(HashSet()) { key(it, version(it)) }) }; for (k in held) hand(k); synchronized(this) { edges.clear() } } } }
    fun version(kind: Int) = versions[kind] ?: 1
    /** A picture is kept per kind and version. */
    private fun key(kind: Int, v: Int) = kind * 4 + v
    private val fronts = object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Bitmap>) = size > 2 }
    private val hands = HashMap<Int, Bitmap>()
    private val edges = HashMap<Metal, Bitmap>()
    private val maker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "faces").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } } }
    private var handW = 0; private var handH = 0
    private var backBmp: Bitmap? = null
    /** Small cards: the name in the plain letter, larger. */
    private var plain = false
    private var rimBmp: Bitmap? = null
    /** What a pouch holds now, the price of a Bigger Pouch; 0: as the rules say. */
    var pouch = 0; set(v) { if (v != field) synchronized(this) { field = v; for (v in 1..3) key(CardType.BIGGER_POUCH.ordinal, v).let { fronts.remove(it); hands.remove(it) } } }
    fun cost(kind: Int, v: Int = version(kind)) = if (pouch > 0 && kind == CardType.BIGGER_POUCH.ordinal) pouch else CardInfo.cost(kind, v)
    val shadow: Bitmap by lazy { makeShadow() }

    /** The size of a card in the hand; the back and the cards that are [held] are made off the main thread, so the first deal never stalls a frame. */
    fun warmUp(w: Int, h: Int, plain: Boolean = false) {
        this.plain = plain
        synchronized(this) { if (w == handW && h == handH || w <= 0 || h <= 0) return; handW = w; handH = h; hands.clear(); backBmp = null; rimBmp = null }
        maker.execute { runCatching { back(); rim() } }; make()
    }

    private fun name(kind: Int, v: Int) = context.getString(res.getIdentifier("card_" + CardInfo.IDS[kind], "string", context.packageName)) + io.github.excusemi.dungeonchess.Hand.plus(v)
    private val fine get() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** The full-size face, made off the main thread (a finger is on this card: the zoom or the table may need it soon). */
    fun prepare(kind: Int) = Thread { runCatching { front(kind) } }.start()

    /** An art picture, halved until it is less than twice [w] wide: drawing it smaller then stays smooth. */
    private fun picture(name: String, w: Int): Bitmap? {
        val id = res.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 } ?: return null
        var b = runCatching { BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false }) }.getOrNull() ?: return null
        while (b.width >= w * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        return b
    }

    /** The edge in its metal: the picture holds light and shape. */
    private fun edge(m: Metal): Bitmap = edges.getOrPut(m) {
        val g = picture("card_edge", BODY_W) ?: return@getOrPut Bitmap.createBitmap(BODY_W, BODY_H, Bitmap.Config.ARGB_8888)
        val px = IntArray(g.width * g.height); g.getPixels(px, 0, g.width, 0, 0, g.width, g.height); val lut = metal(m)
        for (i in px.indices) { val p = px[i]; val a = p ushr 24; px[i] = if (a == 0) 0 else (a shl 24) or lut[p and 255] }
        Bitmap.createBitmap(px, g.width, g.height, Bitmap.Config.ARGB_8888)
    }

    /** Its metal edge over a picture that is drawn already. */
    @Synchronized fun edge(c: Canvas, kind: Int, fw: Float, fh: Float, v: Int = version(kind)) = drawEdge(c, kind, v, fw, fh)

    /** A picture and where the card lies in it. */
    class Face(val b: Bitmap, val card: android.graphics.Rect) {
        /** Draws it so that the card fills [d]. */
        fun draw(c: Canvas, d: RectF, p: Paint) { val x = d.width() / card.width(); val y = d.height() / card.height(); c.drawBitmap(b, null, RectF(d.left - card.left * x, d.top - card.top * y, d.right + (b.width - card.right) * x, d.bottom + (b.height - card.bottom) * y), p) }
    }
    private fun padded(b: Bitmap) = Face(b, android.graphics.Rect(b.width * PAD / (BODY_W + 2 * PAD), b.height * PAD / (BODY_H + 2 * PAD), b.width - b.width * PAD / (BODY_W + 2 * PAD), b.height - b.height * PAD / (BODY_H + 2 * PAD)))

    /** The card alone, [w] pixels wide: with what it does ([big]) or only its name; [art]: another picture than its own, without words. */
    @Synchronized fun card(kind: Int, w: Int, big: Boolean, art: String? = null, words: Boolean = art == null, /** The part of the width for a large plain name; 0: the name as in the hand. */ room: Float = 0f, v: Int = version(kind)): Bitmap {
        val out = body(kind, w, big, art, words, room, v); val c = Canvas(out); val fw = w.toFloat(); val fh = out.height.toFloat()
        drawEdge(c, kind, v, fw, fh); if (words) marks(c, kind, fw, big, v)
        return out
    }
    /** The same with what its frame has outside it, for where there is room. */
    @Synchronized fun whole(kind: Int, w: Int, v: Int = version(kind)): Face = padded(framed(kind, w * (BODY_W + 2 * PAD) / BODY_W, w * (BODY_H + 2 * PAD) / BODY_W, false, false, null, v))

    /** Picture and words, without the edge. */
    private fun body(kind: Int, w: Int, big: Boolean, art: String?, words: Boolean, room: Float, v: Int): Bitmap {
        val h = w * BODY_H / BODY_W; val fw = w.toFloat(); val fh = h.toFloat()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(out); val all = RectF(0f, 0f, fw, fh)
        c.drawRoundRect(all, fw * 0.055f, fw * 0.055f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF100C14.toInt() })
        (art ?: ("card_" + CardInfo.IDS[kind])).let { a -> (if (v > 1) picture("${a}_$v", w) else null) ?: picture(a, w) }?.let { c.drawBitmap(it, null, all, Paint(fine).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP); if (v > 1) colorFilter = ColorMatrixColorFilter(calm) }) }
        if (words) {
            val (lines, mid, lh) = words(c, kind, fw, fh, big, room, v)
            if (big) {
                val y = mid + lh * lines / 2f + fh * 0.008f
                if (v < 2) c.drawLine(fw * 0.2f, y, fw * 0.8f, y, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFBE9248.toInt(); strokeWidth = fw * 0.004f })
                val rule = if (res.getIdentifier("card_face_" + CardInfo.IDS[kind], "string", context.packageName) == 0) "" else io.github.excusemi.dungeonchess.CardText.lit(context, CardType.entries[kind], v)
                val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF6F0E0.toInt(); typeface = io.github.excusemi.dungeonchess.fx.ui21.U.atk(context, bold = true); textSize = fw * 0.083f }
                val room = fh * (if (v < 2) 0.955f else 0.94f) - y; val wide = fw * Frame.room(v, 0.84f)
                fun make() = StaticLayout.Builder.obtain(rule, 0, rule.length, body, wide.toInt()).setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.05f).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
                var sl = make(); while (sl.height > room && body.textSize > 8f) { body.textSize *= 0.95f; sl = make() }
                c.save(); c.translate((fw - wide) / 2, y + (room - sl.height) / 2); sl.draw(c); c.restore()
            }
        }
        return out
    }
    private fun lucky(kind: Int) = CardType.entries[kind].let { it.luck || it == CardType.SHIELD }
    /** Over the edge: the price and the die. */
    private fun marks(c: Canvas, kind: Int, fw: Float, big: Boolean, v: Int) {
        val q = fw * if (big) 0.115f else 0.155f
        val gx = q * 1.12f + fw * 0.012f; val gy = q * 1.2f + fw * 0.012f
        gem(c, gx, gy, q, cost(kind, v))
        if (lucky(kind)) { if (v < 2) drawLuck(c, fw * 0.87f, fw * 0.14f, fw * 0.085f) else drawLuck(c, fw * 0.81f, fw * 0.20f, fw * 0.075f) }
    }

    /** The name on the lower part of the card, darkened for it. How many lines, their middle and the height of one. */
    private fun words(c: Canvas, kind: Int, fw: Float, fh: Float, big: Boolean, room: Float, v: Int): Triple<Int, Float, Float> {
        val plain = room > 0f || plain
        val name = name(kind, v); val lines = if (room > 0f) split(name, fw * room, fw * PLAIN, false, true) else if (plain && !big) split(name, fw * Frame.room(v, 0.90f), fw * PLAIN, big) else split(name, fw * Frame.room(v, 0.80f), fw * 0.135f, big)
        val from = if (big) 0.56f else if (lines.first.size > 1) 0.66f else 0.74f
        c.drawRect(RectF(0f, 0f, fw, fh), Paint().apply { shader = LinearGradient(0f, fh * from, 0f, fh * (from + 0.18f), 0, 0xF0000000.toInt(), Shader.TileMode.CLAMP); xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
        val t = titlePaint(lines.second, plain && !big); val lh = lines.second * 1.02f
        // In the hand the name stays above the edge.
        val mid = if (big) fh * 0.675f else minOf(fh * (if (lines.first.size > 1) 0.875f else 0.90f), fh * 0.965f - lh * lines.first.size / 2)
        val x = if (room > 0f) fw * io.github.excusemi.dungeonchess.fx.table.LyingStack.MID else fw / 2
        lines.first.forEachIndexed { i, l ->
            val y = mid + (i - (lines.first.size - 1) / 2f) * lh - (t.ascent() + t.descent()) / 2
            t.style = Paint.Style.STROKE; t.strokeWidth = lines.second * 0.14f; t.color = 0xFF140A04.toInt(); c.drawText(l, x, y, t)
            t.style = Paint.Style.FILL; t.color = 0xFFFFE2A0.toInt(); c.drawText(l, x, y, t)
        }
        return Triple(lines.first.size, mid, lh)
    }
    /** The large plain name over a picture that is drawn already. */
    @Synchronized fun title(c: Canvas, kind: Int, fw: Float, fh: Float, room: Float, v: Int = version(kind)) { words(c, kind, fw, fh, false, room, v) }
    /** In how many lines the large plain name stands ([card] with room). */
    @Synchronized fun lines(kind: Int, room: Float, v: Int = version(kind)) = split(name(kind, v), 480f * room, 480f * PLAIN, false, true).first.size

    private fun titlePaint(size: Float, small: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { if (small) typeface = io.github.excusemi.dungeonchess.fx.ui21.U.atk(context, bold = true) else typeface = io.github.excusemi.dungeonchess.fx.ui21.U.cinzel(context, 700); textAlign = Paint.Align.CENTER; textSize = size; strokeJoin = Paint.Join.ROUND }

    /** The name in one line, or in two where one would get small. */
    private fun split(name: String, room: Float, size: Float, big: Boolean, plain: Boolean = this.plain): Pair<List<String>, Float> {
        val t = titlePaint(size, plain && !big)
        fun fit(l: List<String>): Float { t.textSize = size; while (l.any { t.measureText(it) > room }) t.textSize *= 0.97f; return t.textSize }
        val one = fit(listOf(name)); val cut = name.indices.filter { name[it] == ' ' }.minByOrNull { kotlin.math.abs(it - name.length / 2) }
        if (cut == null || one >= size * (if (big) 0.68f else 0.85f)) return listOf(name) to one
        return listOf(name.substring(0, cut), name.substring(cut + 1)).let { it to fit(it) }
    }

    private fun lay(c: Canvas, card: Bitmap, w: Int, h: Int, hard: Boolean): RectF {
        val ix = w * PAD / (BODY_W + 2f * PAD); val iy = h * PAD / (BODY_H + 2f * PAD)
        if (hard) c.drawRoundRect(ix + w * 0.012f, iy + w * 0.03f, w - ix + w * 0.012f, h - iy + w * 0.03f, w * 0.05f, w * 0.05f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x9607040D.toInt() })
        return RectF(ix, iy, w - ix, h - iy).also { c.drawBitmap(card, null, it, fine) }
    }
    /** A finished card with the room around it; [hard]: with its shadow. */
    private fun framed(card: Bitmap, w: Int, h: Int, hard: Boolean): Bitmap { val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); lay(Canvas(out), card, w, h, hard); return done(out) }
    /** Card [kind] with the room around it; what the frame of a stronger one has outside the card lies there. */
    private fun framed(kind: Int, w: Int, h: Int, hard: Boolean, big: Boolean, art: String?, v: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val b = body(kind, (w * BODY_W / (BODY_W + 2f * PAD)).toInt().coerceAtLeast(1), big, art, true, 0f, v); val r = lay(c, b, w, h, hard)
        c.translate(r.left, r.top); drawEdge(c, kind, v, r.width(), r.height()); marks(c, kind, r.width(), big, v)
        b.recycle(); return done(out)
    }
    private fun done(b: Bitmap) = b.copy(Bitmap.Config.ARGB_8888, false).also { it.prepareToDraw(); b.recycle() }

    @Synchronized fun front(kind: Int, v: Int = version(kind)): Bitmap = fronts.getOrPut(key(kind, v)) { framed(kind, BODY_W + 2 * PAD, BODY_H + 2 * PAD, false, true, null, v) }
    /** The large face; [art]: another picture than its own. */
    @Synchronized fun large(kind: Int, v: Int = version(kind), art: String? = null): Face = padded(if (art == null) front(kind, v) else framed(kind, BODY_W + 2 * PAD, BODY_H + 2 * PAD, false, true, art, v))

    /** Your own fox while it waits: the card with its words, but the picture of the fox in the grass. */
    fun waiting(v: Int = 1): Face = large(CardType.AMBUSH.ordinal, v, "card_ambush_asleep")
    /** The fox in the grass, large and without words: what the other side has. */
    @Synchronized fun asleep(): Face = padded(framed(card(CardType.AMBUSH.ordinal, BODY_W, true, "card_ambush_asleep"), BODY_W + 2 * PAD, BODY_H + 2 * PAD, false))

    private fun bodyW() = (handW * BODY_W / (BODY_W + 2f * PAD)).toInt().coerceAtLeast(1)

    /** The face as it lies in the hand. */
    @Synchronized fun hand(kind: Int): Bitmap = version(kind).let { v -> hands.getOrPut(key(kind, v)) { framed(kind, handW, handH, true, false, null, v) } }

    /** The back: dark leather in an iron edge with the die on it. */
    @Synchronized fun back(): Bitmap = backBmp ?: run {
        framed(cardBack(bodyW()), handW, handH, true).also { backBmp = it }
    }
    @Synchronized fun cardBack(w: Int): Bitmap {
        val h = w * BODY_H / BODY_W; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        picture("card_back_rat", w)?.let { c.drawBitmap(it, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), fine) }
        return b
    }

    /** The gold glow round a card that can be played; same size as [hand]. */
    @Synchronized fun rim(): Bitmap = rimBmp ?: Bitmap.createBitmap(handW, handH, Bitmap.Config.ARGB_8888).also { b ->
        val w = handW.toFloat(); val h = handH.toFloat(); val ix = w * PAD / (BODY_W + 2f * PAD) - w * 0.007f; val iy = h * PAD / (BODY_H + 2f * PAD) - w * 0.007f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFD36A.toInt() }
        for (k in 0..3) { p.alpha = if (k == 0) 230 else 100 / k; p.strokeWidth = w * (0.012f + k * 0.022f); Canvas(b).drawRoundRect(ix, iy, w - ix, h - iy, w * 0.055f, w * 0.055f, p) }
    }.copy(Bitmap.Config.ARGB_8888, false).also { it.prepareToDraw(); rimBmp = it }

    /** What the card costs: a cut stone in bronze, the number on it. */
    /** The price of the hand card in [r] (with the room around it) in red, [k] 0..1 strong. */
    fun dear(c: Canvas, r: RectF, cost: Int, k: Float) {
        val fw = r.width() * BODY_W / (BODY_W + 2f * PAD); val q = fw * 0.155f; val x = r.left + r.width() * PAD / (BODY_W + 2f * PAD) + q * 1.12f + fw * 0.012f; val y = r.top + r.height() * PAD / (BODY_H + 2f * PAD) + q * 1.2f + fw * 0.012f
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.shader = RadialGradient(x, y, q * 2.6f, (io.github.excusemi.dungeonchess.Meaning.DANGER.screen and 0xFFFFFF).let { intArrayOf(0xD0000000.toInt() or it, 0x70000000 or it, it) }, floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); p.alpha = (255 * k).toInt(); c.drawCircle(x, y, q * 2.6f, p)
        gem(c, x, y, q, cost, io.github.excusemi.dungeonchess.Meaning.DANGER.screen)
    }
    fun gem(c: Canvas, x: Float, y: Float, q: Float, cost: Int, ink: Int = 0xFFFFF4DC.toInt()) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); val s = q * 1.3f; p.colorFilter = android.graphics.ColorMatrixColorFilter(floatArrayOf(1.7f, 0f, 0f, 0f, 14f, 0f, 1.7f, 0f, 0f, 20f, 0f, 0f, 1.7f, 0f, 34f, 0f, 0f, 0f, 1f, 0f))
        io.github.excusemi.dungeonchess.fx.ui21.U.raw(context, "ui_cost")?.let { b -> val hh = s * b.height / b.width; c.drawBitmap(b, null, RectF(x - s, y - hh, x + s, y + hh), p) }
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = io.github.excusemi.dungeonchess.fx.ui21.U.atk(context, bold = true); textAlign = Paint.Align.CENTER; textSize = q * if (cost > 9) 1.05f else 1.25f; strokeJoin = Paint.Join.ROUND }
        val b = android.graphics.Rect(); t.getTextBounds("$cost", 0, 1, b); val ty = y - b.exactCenterY()
        t.style = Paint.Style.STROKE; t.strokeWidth = q * 0.16f; t.color = 0xFF08060C.toInt(); c.drawText("$cost", x, ty, t)
        t.style = Paint.Style.FILL; t.color = ink; c.drawText("$cost", x, ty, t)
    }

    /** The mark of a luck card: a small d20 in the corner of the picture. */
    private fun drawLuck(c: Canvas, x: Float, y: Float, r: Float) {
        fun ring(k: Float, off: Int, n: Int) = (0 until n).map { i -> val a = Math.toRadians(-90.0 + off + 360.0 / n * i); x + r * k * Math.cos(a).toFloat() to y + r * k * Math.sin(a).toFloat() }
        fun path(pts: List<Pair<Float, Float>>) = Path().apply { pts.forEachIndexed { i, (px, py) -> if (i == 0) moveTo(px, py) else lineTo(px, py) }; close() }
        val out = ring(1f, 0, 6); val tri = ring(0.6f, 0, 3)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4E8C6.toInt(); setShadowLayer(r * 0.25f, 0f, r * 0.08f, 0xFF000000.toInt()) }
        c.drawPath(path(out), p); p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.color = 0xFF3A2414.toInt(); p.strokeWidth = r * 0.07f; p.strokeJoin = Paint.Join.ROUND
        c.drawPath(path(out), p); c.drawPath(path(tri), p)
        tri.forEachIndexed { i, (tx, ty) -> for (k in -1..1) out[(i * 2 + k + 6) % 6].let { (ox, oy) -> c.drawLine(tx, ty, ox, oy, p) } }
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A2414.toInt(); textAlign = Paint.Align.CENTER; textSize = r * 0.52f; typeface = io.github.excusemi.dungeonchess.fx.ui21.U.atk(context, true) }
        c.drawText("20", x, y + r * 0.22f, t)
    }

    private fun makeShadow(): Bitmap {
        val b = Bitmap.createBitmap(120, 150, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL) }
        c.drawRoundRect(20f, 20f, 100f, 130f, 8f, 8f, p)
        return b
    }
}
