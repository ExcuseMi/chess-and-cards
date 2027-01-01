package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.CardType
import io.github.excusemi.dungeonchess.DungeonGame
import io.github.excusemi.dungeonchess.fx.fire.BurnCard
import io.github.excusemi.dungeonchess.fx.fire.Fire
import io.github.excusemi.dungeonchess.fx.hand.CardFaces
import io.github.excusemi.dungeonchess.fx.sound.TableSounds
import io.github.excusemi.dungeonchess.fx.table.LyingItems.S
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * The cards of one side that stay on the table (V062): the fox that waits in the grass, Shield and Marching
 * Orders. A card with a number of turns ([DungeonGame.Lying.left]) shows it on a badge. Flat on the wood: narrower at the far end, a shadow under them.
 */
class LyingRow(context: Context, /** One card, mockup pixels. */ private val cardW: Int, /** Under each other, along the side of the table. */ private val down: Boolean = false, /** Seen by its own player. */ private val mine: Boolean = true,
               /** On a phone: a stack in the column beside the board, each card tucked under the one above it, with its name and its number in sight. */ private val stack: Boolean = false) : View(context) {
    /** Touched, and where it lies in this view; held long. */
    var onTouch: ((DungeonGame.Lying, RectF) -> Unit)? = null
    var onHold: ((DungeonGame.Lying) -> Unit)? = null
    private var hold = Runnable {}
    /** Where a card comes from (the slot in the middle) and where the fox leaps to, in this view. */
    var middle: (() -> PointF?)? = null

    /** Place n: its middle and size, when somebody else lays the cards out (the row of her hand). */
    var spot: ((Int) -> FloatArray?)? = null
    /** How many lie there. */
    val count get() = items.count { it.s == S.LIE || it.s == S.IN }

    /** As wide as the cards on it. */
    val wide get() = if (stack) (if (count == 0) 0 else width) else (count * step).toInt()

    private val row = LyingItems(); private val items get() = row.items
    private val tidy = Runnable { row.tidy(android.os.SystemClock.uptimeMillis()); tell(); invalidate(); onLeap() }
    /** Something lies over the table (a question, the die, a big card): a card that works waits for it. */
    var covered: () -> Boolean = { false }
    /** Where the gems of this side are, in this view: they fly there from the card. Null: the row of gems does that itself. */
    var gems: (() -> PointF?)? = null
    private val next = object : Runnable { override fun run() { removeCallbacks(this); start() } }

    /** [card] does something now: it lifts and shakes, so that you see which one it was. [gems]: these fly to [LyingRow.gems]. */
    fun work(card: CardType, gems: Int = 0) { if (row.work(card, gems, android.os.SystemClock.uptimeMillis()) != null) next.run() }
    /** One after the other, also when the other side's card works at the same time. */
    private fun start() {
        val i = items.firstOrNull { it.due } ?: return; val now = android.os.SystemClock.uptimeMillis()
        if (i.s == S.IN || covered()) { if (i.leaves) i.left = now; postDelayed(next, 120); return }
        if (i.workAt > 0 || now < free) { postDelayed(next, maxOf(free - now, 60)); return }
        free = now + APART; i.due = false; i.workAt = now
        android.util.Log.i("DungeonQA", "card_shakes ${i.l.card.id}")
        invalidate(); postDelayed(next, APART); removeCallbacks(tidy); postDelayed(tidy, LyingItems.GONE_MS + 20)
    }
    /** The middle of [card] in this view: the gem of Marching Orders comes from there. */
    fun at(card: CardType): PointF? { if (stack) return items.firstOrNull { it.l.card == card }?.at?.let { PointF(it[0], it[1]) }; val n = items.filter { it.s == S.LIE || it.s == S.IN || it.s == S.OUT }.indexOfFirst { it.l.card == card }; return if (n < 0) null else PointF(xOf(n), yOf(n)) }
    private var last = 0L
    private val faces = CardFaces(context)
    private val fine = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val w get() = U.px(cardW); private val h get() = w * CardFaces.BODY_H / CardFaces.BODY_W * FLAT
    /** Four at once is rare: then they lie closer. */
    private val step get() = if (spot == null && count > 3) minOf(w * 1.12f, (width - w) / (count - 1)) else w * 1.12f

    /** What the game says lies there. */
    fun set(now: List<DungeonGame.Lying>) {
        if (row.set(now, android.os.SystemClock.uptimeMillis())) { removeCallbacks(tidy); postDelayed(tidy, LyingItems.GONE_MS + 20) }
        tell()
        if (items.isNotEmpty() && now != shown) invalidate()
        shown = now
    }
    private var shown: List<DungeonGame.Lying>? = null
    private fun tell() { val say = items.joinToString(",") { "${it.l.card.id}:${it.l.left ?: "-"}:${it.s.name.lowercase()}" }; if (contentDescription != say) contentDescription = say }

    /** Told when the fox leaps, and when that is over. */
    var onLeap: () -> Unit = {}
    val leaping get() = items.any { it.s == S.SPRING }
    /** The fox leaps. */
    fun spring() { val now = android.os.SystemClock.uptimeMillis(); if (row.spring(now)) {
        // The leap has its own time and sound; another card waits for the shake before it.
        free = now + APART; android.util.Log.i("DungeonQA", "card_shakes ambush")
        last = 0L; removeCallbacks(tidy); postDelayed(tidy, LyingItems.GONE_MS + 20); invalidate(); post { onLeap() } } }

    private val made = HashMap<String, Bitmap>()
    private fun face(l: DungeonGame.Lying) = l.card.ordinal.let { kind -> made.getOrPut("f$kind-${l.version}") { faces.card(kind, w.toInt().coerceAtLeast(1), false, "card_" + io.github.excusemi.dungeonchess.fx.hand.CardInfo.IDS[kind], words = stack, room = if (stack) LyingStack.ROOM else 0f, v = l.version) } }
    /** The fox in the grass, close by so that ears and cheeks can be read in this size; eyes open or shut. The other side's is a little darker, but still orange. */
    private fun fox(eyes: Boolean) = made.getOrPut("g$eyes") {
        val b = faces.card(CardType.AMBUSH.ordinal, w.toInt().coerceAtLeast(1), false, "card_ambush_asleep")
        val art = TableView.load(context, "card_ambush_asleep") ?: return@getOrPut b
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); val c = Canvas(out); val bw = b.width.toFloat(); val bh = b.height.toFloat()
        c.drawBitmap(b, 0f, 0f, null); val t = bw * 0.03f
        c.save(); c.clipRect(t, t, bw - t, bh - t)
        c.drawBitmap(art, android.graphics.Rect(NEAR.left.toInt(), NEAR.top.toInt(), NEAR.right.toInt(), NEAR.bottom.toInt()), RectF(0f, 0f, bw, bh), Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = if (mine) BRIGHT else DIM })
        if (!eyes) for (e in EYES) { val x = e.x * bw; val y = e.y * bh; val r = bw * 0.085f
            // The lid: fur, and the dark line of the lashes.
            c.save(); c.scale(1f, 0.62f, x, y); fill.shader = RadialGradient(x, y, r, intArrayOf(FUR, FUR, FUR and 0xFFFFFF), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP); fill.color = -1; c.drawCircle(x, y, r, fill); fill.shader = null; c.restore()
            c.drawArc(RectF(x - r * 0.7f, y - r * 0.45f, x + r * 0.7f, y + r * 0.35f), 15f, 150f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = r * 0.2f; color = 0xE0180A06.toInt() })
        }
        if (stack) faces.title(c, CardType.AMBUSH.ordinal, bw, bh, LyingStack.ROOM)
        c.restore(); if (stack) faces.edge(c, CardType.AMBUSH.ordinal, bw, bh); out
    }
    private val blade = android.graphics.Path()
    /** A few blades of grass before the fox, moving a little. */
    private fun blades(c: Canvas, x: Float, y: Float, now: Long) {
        val t = if (Fire.calm) 0f else now % 100_000 / 1000f; val l = x - w * 0.45f; val base = y + h * 0.47f
        c.save(); c.clipRect(x - w * 0.46f, y - h * 0.5f, x + w * 0.46f, y + h * (if (stack) 0.35f else 0.47f))
        for (n in 0..7) {
            val bx = l + w * 0.9f * (n + 0.5f) / 8f; val tall = h * (0.30f + 0.13f * ((n * 5) % 4) / 3f) * (if (n in 3..4) 0.72f else 1f); val lean = w * (((n * 3) % 5 - 2) * 0.045f + 0.035f * sin(t * 1.1f + n * 0.9f)); val r = w * 0.022f
            blade.rewind(); blade.moveTo(bx - r, base); blade.quadTo(bx - r + lean * 0.2f, base - tall * 0.6f, bx + lean, base - tall); blade.quadTo(bx + r + lean * 0.2f, base - tall * 0.5f, bx + r, base); blade.close()
            fill.shader = null; fill.color = BLADES[n % BLADES.size]; c.drawPath(blade, fill)
        }
        c.restore()
    }
    private val leap by lazy { faces.card(CardType.AMBUSH.ordinal, CardFaces.BODY_W * 3 / 4, false, "card_ambush_leap") }

    private val m = Matrix(); private val from = FloatArray(8); private val to = FloatArray(8)
    /** [b] lying at [x], [y] (its middle), [k] times as big, [flat] 1 = on the wood .. 0 = held up to the player. */
    private fun lie(c: Canvas, b: Bitmap, x: Float, y: Float, k: Float, flat: Float, alpha: Float) {
        val hw = w * k / 2; val hh = w * CardFaces.BODY_H / CardFaces.BODY_W * k / 2 * (1 - (1 - FLAT) * flat); val inset = hw * 0.09f * flat
        val bw = b.width.toFloat(); val bh = b.height.toFloat()
        floatArrayOf(0f, 0f, bw, 0f, bw, bh, 0f, bh).copyInto(from)
        floatArrayOf(x - hw + inset, y - hh, x + hw - inset, y - hh, x + hw, y + hh, x - hw, y + hh).copyInto(to)
        m.setPolyToPoly(from, 0, to, 0, 4)
        // Its shadow on the wood, wider the higher it is.
        val up = (1 - flat) * hw * 0.5f + hw * 0.06f; val sh = faces.shadow
        fine.alpha = (alpha * (190 - 80 * (1 - flat))).toInt().coerceIn(0, 255)
        c.drawBitmap(sh, null, RectF(x - hw * 1.52f + up * 0.6f, y - hh * 1.36f + up, x + hw * 1.52f + up * 0.6f, y + hh * 1.36f + up), fine)
        fine.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawBitmap(b, m, fine); fine.alpha = 255
    }

    // ---- the stack ----
    private var placed: List<FloatArray> = emptyList(); private var placedFor: Any? = null
    /** Where the cards that lie there have their places: middle and size of each. */
    private fun places(): List<FloatArray> {
        val l = items.filter { it.s == S.LIE || it.s == S.IN }.map { it.l }; val key = Triple(l, width, height); if (key == placedFor || width == 0) return placed
        placedFor = key; placed = LyingStack.of(width / U.u, height / U.u, cardW.toFloat(), l.map { faces.lines(it.card.ordinal, LyingStack.ROOM, it.version) }).map { floatArrayOf(U.px(it.x), U.px(it.y), it.w / cardW) }; return placed
    }
    /** It slides to its place when another card comes or goes. True: on its way. */
    private fun slide(i: LyingItems.Item, to: FloatArray?, dt: Float): Boolean {
        to ?: return false; val a = i.at; if (a == null || Fire.calm) { i.at = to.copyOf(); return false }
        var far = false; val e = 1f - kotlin.math.exp(-9f * dt)
        for (k in 0..2) { val d = to[k] - a[k]; if (abs(d) > (if (k == 2) 0.004f else 0.6f)) { a[k] += d * e; far = true } else a[k] = to[k] }
        return far
    }
    private fun sizeOf(i: Int) = if (stack) places().getOrNull(i)?.get(2) ?: 1f else spot?.invoke(i)?.get(2)?.div(w) ?: 1f
    private fun xOf(i: Int) = if (stack) places().getOrNull(i)?.get(0) ?: w / 2 else spot?.invoke(i)?.get(0) ?: w / 2 + i * step
    private fun yOf(i: Int) = if (stack) places().getOrNull(i)?.get(1) ?: h / 2 else spot?.invoke(i)?.get(1) ?: height / 2f
    override fun onDraw(c: Canvas) {
        if (items.isEmpty()) { last = 0L; return }
        val now = android.os.SystemClock.uptimeMillis(); row.tidy(now); val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.1f); last = now
        var moving = false; var fox = false; var place = 0
        // In a stack the front card is drawn last, and over it the one that works or leaves.
        val order = if (!stack) items.toList() else { val to = places(); var n = 0; for (i in items) if (slide(i, if (i.s == S.LIE || i.s == S.IN) to.getOrNull(n++) else null, dt)) moving = true
            items.reversed().sortedBy { if (it.workAt > 0 || it.s == S.OUT || it.s == S.SPRING) 1 else 0 } }
        for (i in order) {
            i.age += dt; i.shown += dt
            val at = if (stack) i.at else null
            val x = at?.get(0) ?: xOf(place); val y = at?.get(1) ?: yOf(place); val z = at?.get(2) ?: sizeOf(place)
            if (i.s == S.LIE || i.s == S.IN) place++
            val mid = middle?.invoke()
            c.save(); if (i.s == S.LIE || stack && i.s == S.OUT) c.scale(z, z, x, y)
            val busy = if (i.s == S.SPRING) i.age * 1000 / SHAKE else if (i.workAt > 0) (now - i.workAt) / SHAKE else 1f
            if (busy < 1f) { moving = true; shake(c, i.l.card, x, y, busy) }
            when (i.s) {
                S.IN -> {
                    val q = (i.age / IN_S).coerceAtMost(1f); val e = 1 - (1 - q) * (1 - q); moving = true
                    val fx = mid?.x ?: x; val fy = mid?.y ?: (y - h)
                    lie(c, face(i.l), fx + (x - fx) * e, fy + (y - fy) * e - sin(e * PI.toFloat()) * h * 0.3f, z * (1.55f - 0.55f * e), e * e, 1f)
                    if (q >= 1f) { i.s = S.LIE; i.age = 0f; TableSounds.cardDown() }
                }
                S.LIE -> if (i.l.card == CardType.AMBUSH) {
                    fox = true
                    val sink = (i.age / 1.1f).coerceIn(0f, 1f)
                    if (sink < 1f) { moving = true; lie(c, face(i.l), x, y, 1f, 1f, 1f); lie(c, fox(true), x, y, 1f, 1f, sink) }
                    else {
                        // A slow blink about every six seconds.
                        val t = (i.shown + i.blink) % 6f; val shut = if (t < 0.36f) sin(t / 0.36f * PI.toFloat()) else 0f; if (t < 0.36f || t > 5.8f) moving = true
                        lie(c, fox(shut < 0.5f), x, y, 1f, 1f, 1f); blades(c, x, y, now)
                        if (shut < 0.5f) for (e in EYES) Fire.glow(c, context, x + (e.x - 0.5f) * w, y + (e.y - 0.5f) * h, w * 0.10f, w * 0.08f, 0.35f + 0.12f * sin(now % 100_000 / 700f))
                        if (badge(c, i, x, y, now, z)) moving = true
                    }
                } else { lie(c, face(i.l), x, y, 1f, 1f, 1f); if (badge(c, i, x, y, now, z)) moving = true }
                S.SPRING -> {
                    moving = true
                    // The eyes flare up, at [JUMP] it leaps over the table, then the card burns up in gold.
                    val tx = mid?.x ?: x; val ty = mid?.y ?: (y - h)
                    if (i.age < JUMP) {
                        val f = (i.age / JUMP); lie(c, fox(true), x, y, (if (stack) z else 1f) + 0.06f * f, 1f, 1f)
                        for (e in EYES) Fire.glow(c, context, x + (e.x - 0.5f) * w, y + (e.y - 0.5f) * h, w * (0.10f + 0.34f * f), w * (0.08f + 0.22f * f), 0.5f + 0.5f * f)
                    } else {
                        val q = ((i.age - JUMP) / 0.32f).coerceAtMost(1f); val e = 1 - (1 - q) * (1 - q); val k0 = if (stack) z else 1f; val k = k0 + (BIG / cardW - k0) * e
                        val cx = x + (tx - x) * e; val cy = y + (ty - y) * e - sin(e * PI.toFloat()) * h * 0.6f
                        if (!i.swapped) { i.swapped = true; TableSounds.cardDown(0.9f, 320) }
                        val b = ((i.age - JUMP - HOLD) / 1.05f).coerceAtLeast(0f)
                        Fire.glow(c, context, cx, cy, w * k * 0.75f, w * k * 1.0f, 0.35f * (1 - b.coerceAtMost(1f)))
                        if (b <= 0f) lie(c, leap, cx, cy, k, 1f - e, 1f)
                        else {
                            val bw = w * k; val bh = bw * CardFaces.BODY_H / CardFaces.BODY_W; val p = b.coerceAtMost(1f)
                            val f = (i.burn as BurnCard?) ?: BurnCard(leap).also { i.burn = it }; f.step(dt, p)
                            c.save(); c.translate(cx, cy)
                            if (p < 1f) { f.update(p, i.age); c.drawBitmap(f.bitmap, null, RectF(-bw / 2, -bh / 2, bw / 2, bh / 2), fine) }
                            val fierce = min(1f, p * 9f) * min(1f, (1f - p) * 5f); Fire.glow(c, context, 0f, bh * (0.5f - p), bw * 0.9f, bh * 0.36f, 0.8f * fierce); f.drawBits(c, bw); c.restore()
                        }
                        if (b > 1.13f) items.remove(i)
                    }
                }
                // Its turns are over: it opens its eyes, turns away and walks off the table, step by step.
                S.OUT -> if (i.l.card == CardType.AMBUSH) {
                    moving = true; val q = (i.age / WALK_S).coerceAtMost(1f); val e = q * q * (3 - 2 * q); val step = if (Fire.calm) 0f else sin(q * 7 * PI.toFloat())
                    c.save(); c.translate(-e * away(x, 0.8f), -abs(step) * h * 0.07f); c.rotate(step * 5f * min(1f, q * 6f), x, y + h / 2); lie(c, fox(true), x, y, 1f, 1f, 1f); c.restore()
                    if (q >= 1f) items.remove(i)
                } else {
                    moving = true; val q = (i.age / 0.55f).coerceAtMost(1f)
                    lie(c, face(i.l), x - q * q * away(x, 1f), y, 1f, 1f, 1f - q * 0.4f)
                    if (q >= 1f) items.remove(i)
                }
            }
            c.restore()
            if (i.workAt > 0) {
                val age = now - i.workAt; moving = true
                if (i.gems > 0) gems?.invoke()?.let { to -> fly(c, x, y, to, (age - GEM_AT) / GEM_MS, i.gems) }
                if (age >= (if (i.gems > 0 && gems != null) GEM_AT + GEM_MS else SHAKE)) { row.worked(i, now); if (!i.lies) { removeCallbacks(tidy); postDelayed(tidy, LyingItems.GONE_MS + 20) } }
            }
        }
        tell()
        if (moving) postInvalidateOnAnimation() else if (fox) postInvalidateDelayed(if (Fire.calm) 200 else Fire.wait()) else last = 0L
    }

    /** [q] 0..1: it lifts, shakes from side to side, less and less, with a glow in its own colour around it. Without animations only the glow. */
    private fun shake(c: Canvas, card: CardType, x: Float, y: Float, q: Float) {
        val a = sin(q * PI.toFloat()); val col = COLOURS[card] ?: 0xFFC060; val r = h * 0.95f
        fill.shader = RadialGradient(x, y, r, intArrayOf(((230 * a).toInt() shl 24) or col, ((150 * a).toInt() shl 24) or col, col), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP); fill.color = -1
        c.save(); c.scale(0.86f, 1f, x, y); c.drawCircle(x, y, r, fill); c.restore(); fill.shader = null
        if (Fire.calm) return
        val up = 1f + 0.08f * min(1f, min(q / 0.15f, (1f - q) / 0.25f)); c.scale(up, up, x, y); c.rotate(5f * (1f - q) * sin(q * 7f * PI.toFloat()), x, y)
    }
    private fun fly(c: Canvas, x: Float, y: Float, to: PointF, q: Float, n: Int) {
        val b = U.raw(context, "gem_full") ?: return; if (q !in 0f..1f || Fire.calm) return
        val e = q * q * (3 - 2 * q); val s = w * (0.62f - 0.30f * e); val g = s * b.height / b.width
        for (k in 0 until n) { val cx = x + (to.x - x) * e + (k - (n - 1) / 2f) * s * 0.5f; val cy = y + (to.y - y) * e - sin(e * PI.toFloat()) * h * 0.25f; c.drawBitmap(b, null, RectF(cx - s / 2, cy - g / 2, cx + s / 2, cy + g / 2), fine) }
    }

    /** How many turns it still works, at its lower corner; a card without a number waits for something. True: it still pulses. */
    /** How far to the left a card goes that leaves the table; in the column beside the board it goes to the right, off the screen. */
    private fun away(x: Float, k: Float) = if (stack) -(width - x + w) else x + w * k
    private fun badge(c: Canvas, i: LyingItems.Item, x: Float, y: Float, now: Long, z: Float = 1f): Boolean {
        val n = i.l.left ?: return false; val q = if (i.pulseAt == 0L) 1f else (now - i.pulseAt) / TurnBadge.PULSE.toFloat(); val r = U.px(TurnBadge.R)
        if (stack) { // Beside the name, as large as elsewhere however small the card is.
            val s = LyingStack.badge(count) / TurnBadge.R / z; val bx = x + w / 2 - U.px(LyingStack.inset(cardW * z, count)) / z; val by = y + h / 2 - r * s - U.px(1) / z
            c.save(); c.scale(s, s, bx, by); TurnBadge.draw(c, context, bx, by, n, last = n == 1, pulse = q); c.restore(); return q < 1f }
        TurnBadge.draw(c, context, x + w / 2 - r * 0.75f, y + h / 2 - r * 0.85f, n, last = n == 1, pulse = q); return q < 1f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val lying = items.filter { it.s == S.LIE || it.s == S.IN }
        val i = lying.withIndex().firstOrNull { (k, _) -> abs(e.x - xOf(k)) < w * 0.55f * sizeOf(k) && abs(e.y - yOf(k)) < h * 0.55f * sizeOf(k) }?.value ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { val k = lying.indexOf(i); val a = w * sizeOf(k) / 2; val b = h * sizeOf(k) / 2; performClick(); onTouch?.invoke(i.l, RectF(xOf(k) - a, yOf(k) - b, xOf(k) + a, yOf(k) + b))
                removeCallbacks(hold); hold = Runnable { onHold?.invoke(i.l) }; postDelayed(hold, 480) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    companion object {
        /** Seen from the seat a lying card is less tall. */
        private const val FLAT = 0.90f
        private const val IN_S = 0.38f; private const val WALK_S = 2.4f
        private const val SHAKE = 600f; private const val APART = 300L
        /** The gem leaves the card while it still shakes. */
        const val GEM_AT = 300f; private const val GEM_MS = 520f
        /** When the next card may begin, for the whole table. */
        private var free = 0L
        private val COLOURS = mapOf(CardType.MARCHING_ORDERS to 0xFFB648, CardType.TREASURE_CHEST to 0xFFD75A, CardType.PAYDAY to 0x7CC4FF, CardType.AMBUSH to 0xFF8A3C)
        /** The jump in the fox's sound (art/sound/README.md). */
        const val JUMP = 0.86f
        private const val HOLD = 0.92f
        /** The leaping fox over the table, mockup pixels wide. */
        private const val BIG = 300f
        /** The part of card_ambush_asleep that is shown in the row, 2:3, and the eyes in it. */
        private val NEAR = RectF(48f, 84f, 440f, 672f)
        private val EYES = listOf(PointF((185f - 48f) / 392f, (364f - 84f) / 588f), PointF((303f - 48f) / 392f, (366f - 84f) / 588f))
        private val FUR = 0xFF8A4A22.toInt()
        private val BLADES = intArrayOf(0xFF1D2A24.toInt(), 0xFF34402A.toInt(), 0xFF16211F.toInt(), 0xFF46482C.toInt())
        private val BRIGHT = ColorMatrixColorFilter(ColorMatrix().apply { setScale(1.15f, 1.12f, 1.10f, 1f) })
        private val DIM = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.80f, 0.74f, 0.74f, 1f) })
        /** The height of a row of these cards, mockup pixels. */
        fun heightOf(cardW: Int) = (cardW * CardFaces.BODY_H / CardFaces.BODY_W * FLAT).toInt() + 14
        fun widthOf(cardW: Int) = (cardW * 3.24f).toInt()
        fun columnOf(cardW: Int) = (cardW * CardFaces.BODY_H / CardFaces.BODY_W * FLAT * 3.4f).toInt()
    }
}
