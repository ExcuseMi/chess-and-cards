package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.Boss

/**
 * One player against the computer on a phone (dungeon/AIR.md): a screen less high than the Evo's, and a board without colours beside it. The board is
 * always there, with the colours the Evo's own board would show. Every place is here, in 1/720 of the width; [high] is the height of the screen,
 * [top] what a camera takes at the top edge. From top to bottom: opponent, board with the column of what lies on the table beside it, gems, hand.
 */
class PhoneTable(val high: Int, val top: Int = 0, /** The camera is in a corner, where the keys are. */ corner: Boolean = false,
                 /** The pieces are moved on the screen: the board as wide as the phone, the cards stick out under it and stand up when tapped (owner 2026-12-29, sketch B). */ val big: Boolean = false,
                 /** Without a clock the opponent may sit higher, and more of the cards is seen. */ clock: Boolean = true) {
    private val free = big && !clock
    data class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
        val right get() = x + w; val bottom get() = y + h
        fun hits(o: Box) = x < o.right && o.x < right && y < o.bottom && o.y < bottom
        fun holds(o: Box) = o.x >= x && o.y >= y && o.right <= right && o.bottom <= bottom
    }
    private val more = (high - 1560).coerceAtLeast(0); private val less = (1560 - high).coerceAtLeast(0)
    /** One card in the hand, up to three beside each other; higher phones get larger ones. */
    val card = minOf(224, 200 + more * 2 / 3) - less / 6
    /** [big]: where the board begins, and how much of the cards sticks out. */
    private val far = 638 + more / 3 - less * 36 / 100 - (if (free) HIGHER else 0)
    private val peek = maxOf(110, high - 712 - 94 - far)
    private val size = if (big) minOf(712, high - peek - 94 - far) else 500 - less * 36 / 100

    /** The upper edge of the keys: back, "?" and pause. */
    val keys = if (corner) top + 8 else 14

    /** Where words may begin: right under a camera, so that the clock ends above ears and horns. */
    private val first = maxOf(14, top + 2)

    /** The cards themselves, and the view they are drawn in: it goes a little under the edge. */
    private val whole = Box(0, high - card * 3 / 2 - UNDER, 720, card * 3 / 2 + UNDER)
    val cards = if (big) Box(0, high - peek, 720, peek) else whole
    /** The hand with its cards standing whole, and how far it goes down to rest. */
    val hand = Box(0, whole.y - 20, 720, high - whole.y + 20)
    val rest = cards.y - whole.y
    /** [big]: a card at rest is smaller, so that its picture is in sight and not only its edge (owner 2026-12-30). */
    val restScale = if (big) ((peek - 6) / (card * 1.5f * SEEN)).coerceIn(0.5f, 1f) else 1f
    /** Between board and hand: gems, lights, fire; or, in its place, what there is to do. */
    val strip = Box(8, cards.y - 90, 704, 84)
    /** The iron plate the board lies in, and the board with its letters. */
    val frame = Box(if (big) (720 - size) / 2 else 4, strip.y - 4 - size, size, size)
    val board = Box(frame.x + 8, frame.y + 8, size - 16, size - 16)

    /** The table top, from its far edge down: the opponent sits behind it. */
    val wood = Box(0, frame.y - 4, 720, high - frame.y + 4)

    val gems = Box(10, strip.y, 324, 84)
    /** The gems while something else has their place (owner 2026-12-29: always in sight): where the pile lies, which steps back. */
    val gemsAside get() = if (big) Box(8, frame.y - 2 - TALK - 46, 148, 38) else Box(side, pile.y + (pile.h - gems.h * sideW / gems.w) / 2, sideW, gems.h * sideW / gems.w)
    /** The lights on the board, or one sign of the opening book. */
    val lights = Box(340, strip.y, 270, 84)
    val fire = Box(618, strip.y - 4, 94, 88)

    /** Right of the board: who is better with your cards on the table beside it, under them resign and draw, then the pile. */
    private val side = frame.right + 4; private val sideW = 720 - side - 4
    val pile = if (big) Box(502, strip.y - 4, 78, 88) else Box(side + (sideW - 100) / 2, frame.bottom - 120, 100, 112)
    val resign = if (big) Box(336, strip.y + 4, 76, 76) else Box(side + sideW / 2 - 88, pile.y - 90, 80, 80)
    val draw = if (big) Box(412, strip.y + 4, 76, 76) else Box(side + sideW / 2 + 8, resign.y, 80, 80)
    val bar = if (big) Box(8, keys + 112, 46, 276) else Box(side, frame.y, 46, resign.y - 8 - frame.y)
    val lying = if (big) Box(640, keys + 112, 76, frame.y - 2 - TALK - 4 - keys - 112) else Box(bar.right + 4, frame.y, 720 - bar.right - 8, bar.h)
    /** [big]: the cards on the table lie at the wall, as wide as his ears and horns allow. */
    fun lyingAt(id: String) = if (!big) lying else maxOf(612, (HEAD[id]?.right ?: 636) + 4).let { lying.copy(x = it, w = 716 - it) }
    /** [big]: resign, draw and the pile lie where a sign or a light comes; they step aside for it. */
    val aside = Box(resign.x, strip.y, pile.right - resign.x, strip.h)

    /** On the upper edge of the frame: the name under his chin, what was taken beside it. */
    val name = Box(200, frame.y - 46, 300, 52)
    val takenHis = Box(8, frame.y - 40, name.x - 16, 36)
    val takenYours = Box(name.right + 8, frame.y - 40, 720 - name.right - 16, 36)

    /** What the opponent says, and every label: before his chest, over his name. It grows up from [talk]'s lower edge; more than [TALK] is rare. */
    val talk = Box(10, frame.y - 2 - TALK, 700, TALK)
    /** For who holds his head so low that there is no room under it: between his horns, in the place of the clock. */
    val talkHigh = Box(180, first, 318, 240)

    /** The middle of the board: a card that is played, for its moment. */
    val slot = Box(frame.x + frame.w / 2 - 125, frame.y + frame.h / 2 - 172, 250, 345)
    /** Under the board, where the gems and the hand make room: setting up, a question, a note. */
    val low = Box(8, strip.y, 704, high - strip.y - 6)
    val answers = Box(14, high - 116, 692, 100)
    val clock = Box(140, first, 336, 56)

    /** The end: how far its page starts under the upper edge (its first plate stands between the keys), its rows from the lower edge, the board of the lesson. */
    val endTop = top - 38
    fun endRow(n: Int): Box { val h = intArrayOf(92, 124, 88, 84); return Box(20, high - 16 - (0..n).sumOf { h[it] } - n * 10, 680, h[n]) }
    fun endBoard(four: Boolean) = endRow(if (four) 3 else 2).y - 10 - (endTop + 556 - 256) - MomentsView.height(0)

    /** [b] as he sits here: chin above [talk], ears and horns in the picture and clear of the keys. */
    fun seat(b: Boss) = b.raised(((UP[b.id] ?: b.up) + (639 - frame.y)).let { up -> val h = HEAD[b.id]
        // Higher without a clock, but horns and ears stay under the keys.
        if (!free || h == null || h.right <= 506 && h.x >= 110) up else minOf(up, maxOf(up - HIGHER, h.y - keys - 104f)) })
    fun talkOf(id: String) = if (id in LOW_HEAD) talkHigh else talk

    companion object {
        const val TALK = 104
        /** How much higher he sits without a clock; the part of a resting card that is seen: number and picture, not the name. */
        const val HIGHER = 50; private const val SEEN = 0.8f
        /** Free under the cards: the name stays clear of the edge and of the phone's own stripe there. */
        private const val UNDER = 28
        /** For this screen; null on the Evo and on anything as high as that. */
        fun of(a: android.app.Activity, big: Boolean = false, clock: Boolean = true): PhoneTable? {
            val wide: Int; val high: Int; val top: Int; var holes = emptyList<android.graphics.Rect>()
            if (android.os.Build.VERSION.SDK_INT >= 30) { val m = a.windowManager.currentWindowMetrics; wide = m.bounds.width(); high = m.bounds.height(); m.windowInsets.displayCutout.let { top = it?.safeInsetTop ?: 0; holes = it?.boundingRects.orEmpty() } }
            else { val p = android.graphics.Point(); @Suppress("DEPRECATION") a.windowManager.defaultDisplay.getRealSize(p); wide = p.x; high = p.y; top = 0 }
            val col = Look.column(wide, high); if (col < wide) holes = emptyList(); val u = col / 720f; val h = (high / u).toInt()
            return if (h >= BELOW) null else PhoneTable(h, Math.ceil((top / u).toDouble()).toInt(), holes.any { it.top < 110 * u && (it.left < 114 * u || it.right > 502 * u) }, big, clock)
        }
        /** What a page has under the camera, mockup pixels; null: the Evo's page. */
        fun page(a: android.app.Activity) = of(a)?.let { it.high - it.top }
        /** Less high than this (in 1/720 of the width): a phone. The Evo has 1920. */
        const val BELOW = 1800
        /** Holds his head so low that he cannot sit higher. */
        val LOW_HEAD = setOf("bull")
        /** How much higher each picture is than it is painted. */
        val UP = mapOf("rat" to 120f, "boar" to 245f, "goat" to 205f, "toad" to 225f, "bull" to 142f, "cats" to 176f, "lion" to 240f, "bear" to 110f, "tiger" to 180f, "dragon" to 82f)
        /** What has to be seen of each: top, chin, left and right of the head with ears and horns, in pixels of the picture; the point of the Toad's hat may go behind the clock. */
        val HEAD = mapOf("rat" to Box(230, 345, 270, 295), "boar" to Box(200, 410, 330, 365), "goat" to Box(160, 390, 445, 335), "toad" to Box(155, 432, 420, 270), "bull" to Box(105, 262, 525, 465),
            "cats" to Box(180, 492, 370, 198), "lion" to Box(180, 360, 390, 410), "bear" to Box(215, 315, 300, 310), "tiger" to Box(200, 312, 322, 390), "dragon" to Box(180, 203, 456, 398))
    }
}
