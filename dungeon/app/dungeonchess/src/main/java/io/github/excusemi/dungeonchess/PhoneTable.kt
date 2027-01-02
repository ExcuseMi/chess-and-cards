package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.Boss

/**
 * One player against the computer on a phone (dungeon/AIR.md): a screen less high than the Evo's, and a board without colours beside it. The board is
 * always there, with the colours the Evo's own board would show. Every place is here, in 1/720 of the width; [high] is the height of the screen,
 * [top] what a camera takes at the top edge. From top to bottom: opponent, board with the column of what lies on the table beside it, gems, hand.
 */
open class PhoneTable(val high: Int, val top: Int = 0, /** The camera is in a corner, where the keys are. */ corner: Boolean = false,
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
    open val card = minOf(224, 200 + more * 2 / 3) - less / 6
    /** [big]: where the board begins, and how much of the cards sticks out. */
    private val far = 638 + more / 3 - less * 36 / 100 - (if (free) HIGHER else 0)
    private val peek = maxOf(110, high - 712 - 94 - far).let { if (high >= BELOW) minOf(it, card * 3 / 2 + UNDER + 12) else it }
    private val size = if (big) minOf(712, high - peek - 94 - far) else 500 - less * 36 / 100

    /** The upper edge of the keys: back, "?" and pause. */
    open val keys = if (corner) top + 8 else 14

    /** Where words may begin: right under a camera, so that the clock ends above ears and horns. */
    private val first = maxOf(14, top + 2)

    /** The cards themselves, and the view they are drawn in: it goes a little under the edge. */
    private val whole = Box(0, high - card * 3 / 2 - UNDER, 720, card * 3 / 2 + UNDER)
    open val cards = if (big) Box(0, high - peek, 720, peek) else whole
    /** The hand with its cards standing whole, and how far it goes down to rest. */
    open val hand = Box(0, whole.y - 20, 720, high - whole.y + 20)
    open val rest = cards.y - whole.y
    /** [big]: a card at rest is smaller, so that its picture is in sight and not only its edge (owner 2026-12-30). */
    open val restScale = if (big) ((peek - 6) / (card * 1.5f * SEEN)).coerceIn(0.5f, 1f) else 1f
    /** Between board and hand: gems, lights, fire; or, in its place, what there is to do. */
    open val strip = Box(8, cards.y - 90, 704, 84)
    /** The iron plate the board lies in, and the board with its letters. */
    open val frame = Box(if (big) (720 - size) / 2 else 4, strip.y - 4 - size, size, size)
    val board = Box(frame.x + 8, frame.y + 8, frame.w - 16, frame.h - 16)

    /** The table top, from its far edge down: the opponent sits behind it. */
    open val wood = Box(0, frame.y - 4, 720, high - frame.y + 4)

    open val gems = Box(10, strip.y, 324, 84)
    /** The gems while something else has their place (owner 2026-12-29: always in sight): one stone with their number, where the pile lies, which steps back; [big]: at the left under it, beside the cards. */
    open val gemsAside get() = if (big) Box(8, cards.y + 12, 160, 72) else Box(side + (sideW - 160) / 2, pile.y + (pile.h - 72) / 2, 160, 72)
    /** [big]: so many resting cards leave room for them there. */
    fun besideCards(n: Int) = 360 - n * card * restScale / 2 >= gemsAside.right
    /** [big]: more cards than that make room: how much smaller all [n] are, and how far to the right. They never leave the screen for it (owner, 2027-01-02). */
    fun besideGems(n: Int): Pair<Float, Int> { val from = gemsAside.right + 8; val wide = minOf(720f, n.toFloat() * card) * restScale; return minOf(1f, (712 - from) / wide) to (712 + from) / 2 - 360 }
    /** [big]: where they go when that is taken too: at the wall, beside his chest. */
    val gemsHigh get() = Box(8, frame.y - 2 - TALK - 54, 132, 50)
    /** The lights on the board, or one sign of the opening book. */
    open val lights = Box(340, strip.y, 270, 84)
    open val fire = Box(618, strip.y - 4, 94, 88)

    /** Right of the board: who is better with your cards on the table beside it, under them resign and draw, then the pile. */
    private val side = frame.right + 4; private val sideW = 720 - side - 4
    open val pile = if (big) Box(502, strip.y - 4, 78, 88) else Box(side + (sideW - 100) / 2, frame.bottom - 120, 100, 112)
    open val resign = if (big) Box(336, strip.y + 4, 76, 76) else Box(side + sideW / 2 - 88, pile.y - 90, 80, 80)
    open val draw = if (big) Box(412, strip.y + 4, 76, 76) else Box(side + sideW / 2 + 8, resign.y, 80, 80)
    open val bar = if (big) Box(8, keys + 112, 46, 276) else Box(side, frame.y, 46, resign.y - 8 - frame.y)
    open val lying = if (big) Box(640, keys + 112, 76, frame.y - 2 - TALK - 4 - keys - 112) else Box(bar.right + 4, frame.y, 720 - bar.right - 8, bar.h)
    /** [big]: the cards on the table lie at the wall, as wide as his ears and horns allow. */
    open fun lyingAt(id: String) = if (!big) lying else maxOf(612, (HEAD[id]?.right ?: 636) + 4).let { lying.copy(x = it, w = 716 - it) }
    /** [big]: resign, draw and the pile lie where a sign or a light comes; they step aside for it. */
    open val aside = Box(resign.x, strip.y, pile.right - resign.x, strip.h)

    /** On the upper edge of the frame: the name under his chin, what was taken beside it. */
    open val name = Box(200, frame.y - 46, 300, 52)
    open val takenHis = Box(8, frame.y - 40, name.x - 16, 36)
    open val takenYours = Box(name.right + 8, frame.y - 40, 720 - name.right - 16, 36)

    /** What the opponent says, and every label: before his chest, over his name. It grows up from [talk]'s lower edge; more than [TALK] is rare. */
    open val talk = Box(10, frame.y - 2 - TALK, 700, TALK)
    /** For who holds his head so low that there is no room under it: between his horns, in the place of the clock. */
    open val talkHigh = Box(180, first, 318, 240)

    /** The middle of the board: a card that is played, for its moment. */
    open val slot = Box(frame.x + frame.w / 2 - 125, frame.y + frame.h / 2 - 172, 250, 345)
    /** Under the board, where the gems and the hand make room: setting up, a question, a note. */
    open val low = Box(8, strip.y, 704, high - strip.y - 6)
    open val answers = Box(14, high - 116, 692, 100)
    open val clock = Box(117, first, 382, 56)
    /** Both clocks, each on its own plate: White and Black. */
    fun clocks() = clock.let { c -> if (wide) ((c.h - 6) / 2).let { h -> c.copy(h = h) to c.copy(y = c.bottom - h, h = h) } else ((c.w - 8) / 2).let { w -> c.copy(w = w) to c.copy(x = c.right - w, w = w) } }

    /** The end: how far its page starts under the upper edge (its first plate stands between the keys), its rows from the lower edge, the board of the lesson. */
    val endTop = top - 38
    fun endRow(n: Int): Box { val h = intArrayOf(92, 124, 88, 84); return Box(20, high - 16 - (0..n).sumOf { h[it] } - n * 10, 680, h[n]) }
    fun endBoard(four: Boolean) = endRow(if (four) 3 else 2).y - 10 - (endTop + 556 - 256) - MomentsView.height(0)

    /** [b] as he sits here: chin above [talk], ears and horns in the picture and clear of the keys. */
    open fun seat(b: Boss) = b.raised(((UP[b.id] ?: b.up) + (639 - frame.y)).let { up -> val h = HEAD[b.id]
        // Higher without a clock, but horns and ears stay under the keys.
        if (!free || h == null || h.right <= 506 && h.x >= 110) up else minOf(up, maxOf(up - HIGHER, h.y - keys - 104f)) })
    open fun talkOf(id: String) = if (id in LOW_HEAD) talkHigh else talk

    /** The whole table is beside the opponent instead of under him ([WideTable]). */
    open val wide get() = false
    /** Where "?" and the gear stand. */
    open val keysAt get() = 506
    /** The stage: from the upper edge of the board down. */
    open val tray get() = Box(0, frame.y, 720, high - frame.y)
    /** How far the middle of what is said, and of what is asked, lies from the middle of the screen. */
    open val talkOff get() = 0
    open val stripOff get() = 0
    /** Where [x] of the opponent's picture is. */
    open fun onScreen(x: Float) = x

    companion object {
        const val TALK = 104
        /** How much higher he sits without a clock; the part of a resting card that is seen: number and picture, not the name. */
        const val HIGHER = 50; private const val SEEN = 0.8f
        /** Free under the cards: the name stays clear of the edge and of the phone's own stripe there. */
        private const val UNDER = 28
        /** For this screen; null on the Evo and on anything as high as that. */
        fun of(a: android.app.Activity, big: Boolean = false, clock: Boolean = true, /** Two players: a low screen lies upright between them. */ two: Boolean = false): PhoneTable? {
            if (Look.low(a)) return if (two) PhoneTable(1920, big = big, clock = clock) else WideTable()
            val wide: Int; val high: Int; val top: Int; var holes = emptyList<android.graphics.Rect>()
            if (android.os.Build.VERSION.SDK_INT >= 30) { val m = a.windowManager.currentWindowMetrics; wide = m.bounds.width(); high = m.bounds.height(); m.windowInsets.displayCutout.let { top = it?.safeInsetTop ?: 0; holes = it?.boundingRects.orEmpty() } }
            else { val p = android.graphics.Point(); @Suppress("DEPRECATION") a.windowManager.defaultDisplay.getRealSize(p); wide = p.x; high = p.y; top = 0 }
            val col = Look.column(wide, high); if (col < wide) holes = emptyList(); val u = col / 720f; val h = (high / u).toInt()
            // On a screen as high as the Evo's the same table, when the pieces are moved there.
            return if (h >= BELOW && !big) null else PhoneTable(h, Math.ceil((top / u).toDouble()).toInt(), holes.any { it.top < 110 * u && (it.left < 114 * u || it.right > 502 * u) }, big, clock)
        }
        /** What a page has under the camera, mockup pixels; null: the Evo's page. */
        fun page(a: android.app.Activity) = if (Look.low(a)) Look.PAGE else of(a)?.let { it.high - it.top }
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

/**
 * A low screen that stands on its side, such as that of a chess clock (1280 x 480; owner 2026-12-30): 1920 x 720, in 1/720 of the height. The opponent
 * on the left, the board in the middle as high as the screen, on the right gems, pile and fire, under them what is told and asked, and the hand.
 */
class WideTable : PhoneTable(HIGH) {
    override val wide get() = true
    override val keysAt get() = 400
    override val tray get() = TRAY
    override val card get() = CARD
    override val keys get() = 14
    override val cards get() = CARDS
    override val hand get() = Box(CARDS.x, CARDS.y - 20, CARDS.w, HIGH - CARDS.y + 20)
    override val rest get() = 0
    override val restScale get() = 1f
    override val strip get() = STRIP
    override val frame get() = FRAME
    override val wood get() = Box(PANE, 0, WIDE - PANE, HIGH)
    /** The edge of the table before him. */
    val ledge = Box(0, 604, PANE, HIGH - 604)
    override val gems get() = Box(STRIP.x, 14, 350, 84)
    override val gemsAside get() = gems
    override val pile get() = Box(1690, 4, 92, 104)
    override val fire get() = Box(1796, 6, 116, 102)
    override val lights get() = Box(STRIP.x, 306, STRIP.w, 104)
    override val resign get() = Box(1500, 150, 100, 100)
    override val draw get() = Box(1628, 150, 100, 100)
    override val aside get() = STRIP
    override val bar get() = Box(PANE - 50, 126, 46, 470)
    override val lying get() = Box(8, 126, 160, 470)
    /** Left of his ears and horns. */
    // The Bull's horns fill the width: there they lie under them.
    override fun lyingAt(id: String) = if (id == "bull") Box(8, 304, 128, 294) else lying.copy(w = minOf(lying.w, ((HEAD[id]?.x ?: 200) * SCALE).toInt() - 4 - lying.x))
    override val name get() = Box(PANE / 2 - 150, 660, 300, 52)
    override val takenHis get() = Box(8, 620, 290, 36)
    override val takenYours get() = Box(308, 620, 290, 36)
    override val talk get() = SAID
    override val talkHigh get() = NEVER
    override fun talkOf(id: String) = SAID
    override val slot get() = Box(FRAME.x + FRAME.w / 2 - 125, FRAME.y + FRAME.h / 2 - 172, 250, 345)
    override val low get() = STRIP
    override val answers get() = Box(STRIP.x, 308, STRIP.w, 100)
    override val clock get() = Box(116, 12, 278, 106)
    override val talkOff get() = PANE / 2 - WIDE / 2
    override val stripOff get() = STRIP.x + STRIP.w / 2 - WIDE / 2
    override fun onScreen(x: Float) = x * SCALE
    /** His whole picture is as wide as his part of the screen; his ears and horns begin under the keys. */
    override fun seat(b: Boss) = b.raised(((HEAD[b.id]?.y ?: 200) - 126 / SCALE).coerceAtLeast(0f))

    companion object {
        const val WIDE = 1920; const val HIGH = 720
        /** How wide the opponent's part is, and how much smaller than on a phone that makes him. */
        const val PANE = 606; const val SCALE = PANE / 720f
        const val CARD = 184
        private val FRAME = Box(608, 14, 692, 692)
        private val STRIP = Box(1316, 112, 596, 298)
        private val TRAY = Box(PANE, 0, WIDE - PANE, HIGH)
        private val CARDS = Box(1304, HIGH - CARD * 3 / 2 - 28, 616, CARD * 3 / 2 + 28)
        private val SAID = Box(8, 712 - TALK, PANE - 16, TALK)
        private val NEVER = Box(0, 0, 0, 0)
    }
}
