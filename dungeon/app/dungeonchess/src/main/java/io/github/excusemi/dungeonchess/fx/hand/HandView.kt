package io.github.excusemi.dungeonchess.fx.hand

import io.github.excusemi.dungeonchess.fx.fire.Fire
import android.content.Context
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.fx.Ease
import io.github.excusemi.dungeonchess.fx.FrameLoop
import io.github.excusemi.dungeonchess.fx.Haptics
import io.github.excusemi.dungeonchess.fx.Particles
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine
import io.github.excusemi.dungeonchess.fx.sound.TableSounds
import io.github.excusemi.dungeonchess.fx.table.Deal
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The card hand, Balatro style (DESIGN.md "Hand at the bottom, Balatro motion"): a slight fan in which every card
 * can be read (0.6.1), every motion on springs. Touch or slide across them to browse (the card under the finger pops, tilts
 * toward the finger and shows its rule text), drag a card up into the arena to play it; it flies in, spins,
 * flashes and burns away. Same interface as the old HintHandView, so DungeonFx and BotInput drive it unchanged:
 * the bot's synthesized MotionEvents go through exactly this touch path.
 *
 * Kinds are CardType.ordinal. Everything is in view-local coordinates, so it also works inside a rotated
 * RotateLayout (two-player top half). The arena drop zone lies above the view; the parent must not clip children.
 */
class HandView(context: Context) : View(context) {
    // ---- Interface (as HintHandView) ----
    /** After the play animation of a card the player dropped. */
    var onPlayed: ((kind: Int) -> Unit)? = null
    /** Asked on a drop in the arena: true plays the card, false springs it back. */
    var canPlay: ((kind: Int) -> Boolean)? = null
    /** Touch is on only for the side whose turn it is; switching it on starts a turn (jiggle, one-card lock reset). */
    var playable = true
        // Only a turn that really changes lowers a card: on the other's turn it can still be read, however often the screen is refreshed.
        set(v) { if (v == field) return; endTouch(); pinned = false; focus = null; if (v) turnStart(); field = v }
    var manaMax = 0
        set(v) { if (v != field) { field = v; invalidate() } }
    var mana = 0
        set(v) {
            if (v == field) return
            if (v > field && manaMax > 0 && drawManaRow && isAttachedToWindow) { gainAt = t; gainFrom = field; SoundEngine.play(Sfx.CARD_HOVER, 0.5f, pitch = 1.6f) }
            if (v < field) { drainAt = t; drainFrom = field; burstGems(v, field) }
            field = v; wake()
        }
    /** Demo behaviour: tap empty space to deal. Off in the game. */
    var demo = false
    /** The arena (view-local, may lie outside the view). Null: the band above the hand. */
    var dropZone: (() -> RectF?)? = null
    /** Kinds that would do nothing now: grey, and a try only asks the game for the reason ([onRefused]). */
    var blocked: Set<Int> = emptySet()
        set(v) { if (v != field) { note("grey ${names(v)}"); field = v; wake() } }
    var onRefused: ((kind: Int) -> Unit)? = null
    /** The fire bowl (view-local): a card let go over it burns if [onBurn] takes it. [onBowl]: how near the held card is, while one is held. */
    var bowl: (() -> RectF?)? = null
    /** How near its place on the table the held card is, whether that place waits for it, and whether a card is out of the hand at all. */
    var onHold: ((near: Float, waits: Boolean, out: Boolean) -> Unit)? = null
    /** 0..1: the cards themselves lie in the dark (the other one's turn, a question). */
    var dark = 0f; set(v) { if (v != field) { field = v; invalidate() } }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(0xFF06080C.toInt(), PorterDuff.Mode.SRC_IN) }
    var onBurn: ((kind: Int) -> Boolean)? = null
    var onBowl: ((near: Float, held: Boolean, kind: Int, side: Float) -> Unit)? = null
    /** The iron in front of the fire, drawn over a card that burns in it; [bowlFire]: the height of the fire in the view of the bowl. */
    var bowlFront: ((Canvas, RectF) -> Unit)? = null
    var bowlFire: (() -> Float)? = null
    var bowlMouth: ((RectF) -> RectF)? = null
    private val intoBowl = Path()
    /** The last of a burning card is gone. */
    var onBurnt: (() -> Unit)? = null
    /** A tap ends the show of a burning card. */
    fun skipBurn() { for (c in cards) if (c.s == S.BURN && c.st > 0.1f) c.st = 99f; wake() }
    /** From the zoom. */
    fun burnKind(kind: Int) { cards.firstOrNull { it.kind == kind && it.s == S.HAND }?.let { burn(it) } }
    /** Maia's card burns where it lies. */
    /** [at]: where it lies open now and how wide, when she holds her cards behind the paw. */
    fun burnHere(kind: Int, at: RectF? = null) { cards.firstOrNull { it.kind == kind && it.s == S.HAND }?.let { hole = slots.indexOf(it); it.s = S.BURN; it.st = 0f; it.x.target = it.restX; it.y.target = it.restY; if (paw != null) { hole = -1; it.x.target = width / 2f; it.y.target = height * 1.1f; it.scale.target = 1f; it.flip.target = 1f; at?.let { r -> it.x.value = r.centerX(); it.y.value = r.centerY(); it.x.target = r.centerX(); it.y.target = r.centerY(); it.scale.value = r.width() / (cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD)); it.scale.target = it.scale.value; it.flip.value = 1f } }; wake() } }
    private fun burn(c: Card): Boolean {
        leaving = c; fire = true
        val ok = onBurn?.invoke(c.kind) == true
        leaving = null; fire = false
        if (!ok) { reconcile(); return false }
        note("burn ${CardInfo.IDS[c.kind]}")
        if (focus === c) focus = null
        if (dragged === c) dragged = null
        pinned = false
        val b = bowl?.invoke()
        c.s = S.BURN; c.st = 0f; c.x.k = 420f; c.y.k = 420f; c.x.zeta = 0.9f; c.y.zeta = 0.9f
        if (b != null) { c.inFire = true; c.x.target = b.centerX(); 
            // Narrower than the opening.
            c.scale.target = min(0.85f, (bowlMouth?.invoke(b)?.width() ?: cw) * 0.80f / (cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD))); c.y.target = b.top + (bowlFire?.invoke() ?: 0f) - ch * 0.32f * c.scale.target }
        c.rot.target = 0f; c.tiltX.target = 0f; c.tiltY.target = 0f; c.lift.target = 0.4f
        wake()
        return true
    }
    private var fire = false
    private fun nearBowl(): Float {
        val b = bowl?.invoke() ?: return 0f; val c = dragged ?: return 0f
        fun d(x: Float, y: Float) = hypot(max(max(b.left - x, x - b.right), 0f), max(max(b.top - y, y - b.bottom), 0f))
        return (1f - min(d(fingerX, fingerY), d(c.x.value, c.y.value)) / (cw * 0.35f)).coerceIn(0f, 1f)
    }
    /** False when the mana row is drawn elsewhere (v2.1 table). */
    var drawManaRow = true
    /** Size of a played card relative to the hand card (1.45 = over the arena; v2.1: the tray's card slot). */
    var playScale: (() -> Float)? = null
    fun cardWidth() = cw
    /** The width of one card in pixels, when the hand has less room than on the Evo; 0: the usual one, and one or two cards larger. */
    var cardWide = 0f; set(v) { if (v != field) { field = v; if (width > 0) onSizeChanged(width, height, width, height) } }
    /** How much larger a card is under a finger: on a phone little, the cards are large there and it would cover the gems. */
    private val sharp get() = if (cardWide > 0f) 1.07f else SHARP
    val count get() = cards.count { it.s == S.HAND }
    /** Maia's hand before the boss: a flat row of small upright cards; they are looked at, not dragged. */
    var mini = false
    /** She holds her cards out of sight behind the paw at this point (view-local); a card shows only when she plays or takes one (V062). */
    var paw: PointF? = null
    /** No paw: her cards fall behind the edge of the table, a little below [paw]. */
    var edge = false
    /** The paw is touched: where it is. */
    var onFan: ((RectF) -> Unit)? = null
    /** Your own cards were laid in another order. */
    var onOrder: ((List<Int>) -> Unit)? = null
    private fun underPaw(): RectF { val p = paw!!; val u = io.github.excusemi.dungeonchess.fx.ui21.U.u; return RectF(p.x - 90 * u, p.y - 40 * u, p.x + 90 * u, p.y + 70 * u) }
    /** v2.1 card zoom: a tap opens the full-size card (with SPEEL) instead of pinning it. */
    var onInspect: ((kind: Int, canPlayNow: Boolean) -> Unit)? = null
    /** The face bitmap of a kind (title and rule drawn on). */
    fun face(kind: Int) = faces.front(kind)
    /** The large face; [grand]: where there is room for all that stands out of the frame. */
    fun large(kind: Int, grand: Boolean) = faces.large(kind, grand = grand)
    /** The price of [kind] here: a Bigger Pouch takes a full pouch. */
    fun price(kind: Int) = faces.cost(kind)
    /** What the pouch holds: the number on a Bigger Pouch. */
    var pouch: Int get() = faces.pouch; set(v) { faces.pouch = v }
    /** How strong each kind in this hand is. */
    var versions: Map<Int, Int> get() = faces.versions; set(v) { if (v != faces.versions) { faces.versions = v; wake(); invalidate() } }
    fun version(kind: Int) = faces.version(kind)
    /** Plays [kind] from the zoom: same checks as a drag onto the slot. */
    fun playKind(kind: Int): Boolean {
        val c = cards.firstOrNull { it.kind == kind && it.s == S.HAND } ?: return false
        if (!playable || !affordable(c) || lockedTurn) { deny(c); return false }
        return offer(c)
    }

    /**
     * Hands [c] to the game and plays it when the game takes it. The game answers with a new hand list at once, while the
     * card is still under the finger: until [play] it counts as gone, or its twin would be thrown out instead (0.3 bug).
     */
    private fun offer(c: Card): Boolean {
        leaving = c
        val ok = canPlay?.invoke(c.kind) != false
        leaving = null
        if (ok) play(c, notify = true) else reconcile()
        return ok
    }
    private var leaving: Card? = null
    /** A played card is still in the air or lying on the table (the d20 waits for it). */
    val showing get() = leaving != null || cards.any { it.s == S.PLAY }
    /** The played card has landed and turned: true when the table takes it over (it stays there as a still card). */
    var takeOver: ((kind: Int) -> Boolean)? = null
    /** Where dealt cards come from (view-local). Null: off the right edge. */
    var deckPoint: (() -> PointF?)? = null
    /** How wide a card is there, and how far it leans back with the table (degrees). */
    var deckCard: () -> Float = { cw * 0.7f }
    var deckLean = 0f
    /** The next cards are the start hand: when card i leaves the deck. */
    var opening: ((Int) -> Float)? = null
    /** The next cards simply lie there: a game that goes on. */
    var lie = false
    /** The next card of this kind is read first: it comes large over the hand and stays there until [settle]. */
    fun present(kind: Int, landed: () -> Unit) { toRead = kind; onRead = landed }
    private var toRead = -1; private var onRead: (() -> Unit)? = null; private var reading: Card? = null
    fun settle(): Boolean { toRead = -1; onRead = null; val c = reading ?: return false; reading = null; c.lift.target = 0f; if (c.s == S.DEAL) { c.s = S.HAND; c.landed = false; c.flip.target = 1f }; layoutTargets(); wake(); return true }
    private fun readScale() = if (roomy && cardWide == 0f) 1.85f else 1.35f
    /** A tap: everything that is still on its way is there. */
    fun skipDeal() { val l = cards.filter { it.s == S.DEAL }; if (l.isEmpty()) return; l.forEach { it.s = S.HAND; it.landed = true }; layoutTargets(); l.forEach { there(it) }; wake() }
    private fun there(c: Card) { for (v in listOf(c.x, c.y, c.rot, c.scale)) v.snap(v.target); c.tiltX.snap(0f); (if (paw != null) 0f else 1f).let { c.flip.snap(it); c.flip.target = it } }

    companion object {
        const val MAX_HAND = 5
        /** A card in the hand, as a part of the width of the hand: four side by side, no name under the next card. */
        private const val CARD_W = 0.243f
        /** A held or touched card is this much bigger, and the hand pictures too, so it stays sharp. */
        private const val SHARP = 1.3f
        private const val TAU = (2 * PI).toFloat()
        private const val DEG = (180 / PI).toFloat()
    }

    // ---- State ----
    private enum class S { DEAL, HAND, DRAG, PLAY, LEAVE, BURN }

    private inner class Card(val kind: Int) {
        val tier = CardInfo.tier(kind)
        val cost get() = faces.cost(kind)
        var s = S.HAND
        val x = Spring(0f, 170f, 0.62f); val y = Spring(0f, 170f, 0.62f)
        val rot = Spring(0f, 190f, 0.5f); val scale = Spring(1f, 260f, 0.45f)
        val tiltX = Spring(0f, 150f, 0.45f); val tiltY = Spring(0f, 150f, 0.45f)
        val wig = Spring(0f, 520f, 0.12f); val shake = Spring(0f, 1100f, 0.1f)
        val flip = Spring(1f, 95f, 0.55f); val lift = Spring(0f, 140f, 0.8f)
        val phase = rnd.nextFloat() * TAU
        val period = 2.5f + rnd.nextFloat() * 1.5f
        val sparkSeed = rnd.nextInt()
        var delay = 0f; var age = 0f; var st = 0f
        var landed = false
        /** On the way from the deck, 0..1; below 0: still in it. */
        var fly = -1f; var sx = 0f; var sy = 0f; var s0 = 1f
        var inFire = false; var burnt = false; var dropped = false; var pyre: io.github.excusemi.dungeonchess.fx.fire.BurnCard? = null; var drawnAt = 0f; var burnNs = 0L; var burnFrames = 0
        var sweep = 9f; var nextSweep = 2f + rnd.nextFloat() * 3f
        var flash = 0f
        /** 0 normal .. 1 grey; fades, so a card never flips in one frame. */
        var grey = -1f
        var spin = false
        var burn = -1f
        var notify = true
        var flown = false
        // Shown pose (springs + idle life), rebuilt each frame.
        var px = 0f; var py = 0f; var pr = 0f; var ps = 1f
        var restX = 0f; var restY = 0f
        val springs = arrayOf(x, y, rot, scale, tiltX, tiltY, wig, shake, flip, lift)
    }

    private val rnd = Random(SystemClock.uptimeMillis())
    private val faces = CardFaces(context)
    private val haptics = Haptics(context)
    private val cards = ArrayList<Card>()
    private val embers = Particles()
    private var t = 0f
    private var cw = 0f; private var ch = 0f
    private val dp = resources.displayMetrics.density

    private var focus: Card? = null; set(v) { val was = field != null; field = v; if (was != (v != null)) onFocus?.invoke() }
    /** A card stands up out of the hand. */
    val focused get() = focus != null
    /** One stands up, or none any more. */
    var onFocus: (() -> Unit)? = null
    private var pinned = false; set(v) { val was = field; field = v; if (was && !v) { onLower?.invoke(); onStand?.invoke(false) } }
    /** A tap on your own card: it goes up in the hand; a second tap, or holding it and letting go, opens it large ([onInspect]): never under a finger that may still drag it (owner, 12-29). */
    var onRaise: ((kind: Int, canPlayNow: Boolean) -> Unit)? = null
    var onLower: (() -> Unit)? = null
    /** A tapped card stands up, or no longer: not while the finger is down. */
    var onStand: ((up: Boolean) -> Unit)? = null
    val standing get() = pinned && dragged == null
    /** A card is on its way: the hand itself stays where it is. */
    val moving get() = dragged != null || touching || cards.any { it.s != S.HAND }
    /** The raised card goes back. */
    fun lower() { pinned = false; if (dragged == null && !touching) rise(null) }
    private var held = false; private var up = false
    /** Where the raised card stands. */
    fun cardRect(kind: Int): android.graphics.RectF { layoutTargets(); val c = cards.firstOrNull { it.kind == kind } ?: return android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()); val k = c.scale.target; val w = cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD) * k; val h = w * CardFaces.BODY_H / CardFaces.BODY_W
        return android.graphics.RectF(c.x.target - w / 2, c.y.target - h / 2, c.x.target + w / 2, c.y.target + h / 2) }
    private val hold = Runnable { val f = focus; if (touching && !slid && dragged == null && f != null && !byBot && onRaise != null) held = true }
    private var dragged: Card? = null
    private var lockedTurn = false
    private var jiggleAt = -9f
    private var hoverCombo = 0; private var lastHoverT = -9f
    private var gainAt = -9f; private var gainFrom = 0; private var drainAt = -9f; private var drainFrom = 0

    // Touch.
    private var touching = false
    private var fingerX = 0f; private var fingerY = 0f
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var grabDx = 0f; private var grabDy = 0f
    private var fvx = 0f; private var fvy = 0f; private var lastMoveT = 0L
    private var denied = false
    private var slid = false

    private var target: List<Int>? = null
    private var ringAt = -9f; private var ringX = 0f; private var ringY = 0f; private var ringCol = 0
    private var syncDirty = false

    private val loop = FrameLoop(this, { if (still()) io.github.excusemi.dungeonchess.fx.fire.Fire.wait() else 0L }) { dt -> step(dt); isAttachedToWindow }
    /** The cards only lie there and breathe: that goes on the beat of the fires, not on every picture of the screen. */
    private fun still() = !touching && focus == null && !syncDirty && !drawManaRow && t - ringAt > 2f && !embers.alive && cards.all { c -> c.s == S.HAND && c.landed && c.age > 1.5f && c.flash <= 0f && c.springs.all { it.resting } }
    private fun wake() { if (isAttachedToWindow) loop.start() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); note("attached"); loop.start() }
    override fun onDetachedFromWindow() { note("detached"); loop.stop(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); note(if (isVisible) "visible" else "hidden") }

    /** Which hand this is in the diagnostic log. */
    var logName = "hand"
    private fun note(s: String) = HandLog.add("$logName $s")
    private fun names(k: Collection<Int>) = k.joinToString(",", "[", "]") { CardInfo.IDS[it] }
    private var wrongFor = 0f
    /** Every card of the hand must be on the screen; if not for half a second, that is written down once. */
    private fun watch(dt: Float) {
        val tg = target ?: return
        val busy = syncDirty || cards.any { it.s != S.HAND }
        val seen = cards.count { it.s == S.HAND && it.px in 0f..width.toFloat() && it.py > 0f && it.py < height + ch * 0.2f && it.ps > 0.6f }
        if (busy || seen == tg.size) { if (wrongFor > 0.5f) note("whole again after ${"%.1f".format(wrongFor)} s"); wrongFor = 0f; return }
        val was = wrongFor; wrongFor += dt
        if (was <= 0.5f && wrongFor > 0.5f) note("MISSING: $seen of ${tg.size} seen, " + cards.joinToString { "${CardInfo.IDS[it.kind]}@${it.px.toInt()},${it.py.toInt()}x${"%.2f".format(it.ps)}" })
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        // Every card shows its cost, picture and name without a tap (0.6.1).
        if (mini) { ch = h.toFloat(); cw = ch / CardFaces.RATIO } else { cw = if (cardWide > 0f) cardWide * (CardFaces.BODY_W + 2f * CardFaces.PAD) / CardFaces.BODY_W else min(h.toFloat() / CardFaces.RATIO, w * CARD_W * (CardFaces.BODY_W + 2f * CardFaces.PAD) / CardFaces.BODY_W); ch = cw * CardFaces.RATIO }
        if (mini) faces.warmUp(cw.toInt(), ch.toInt(), plain = true) else faces.warmUp((cw * sharp).toInt(), (ch * sharp).toInt())
        note("size ${w}x$h")
        layoutTargets()
        for (c in cards) if (c.s == S.HAND) { c.x.snap(c.x.target); c.y.snap(c.y.target); c.rot.snap(c.rot.target) }
    }

    // ---- Public API ----

    /** Makes the hand show [kinds]: first time a deal, then new cards are dealt and removed ones discarded. Cheap when unchanged. */
    fun sync(kinds: List<Int>) {
        if (kinds == target && !syncDirty) return
        if (kinds != target) note("game ${names(kinds)}")
        target = ArrayList(kinds); faces.held = kinds.toSet() + cards.map { it.kind }; syncDirty = true; wake()
        reconcile()
    }

    private fun owned() = cards.filter { it.s == S.HAND || it.s == S.DEAL || it.s == S.DRAG }

    private fun reconcile() {
        val tg = target ?: return
        if (width == 0) return
        val old = cards.filter { it.s != S.LEAVE && it.s != S.BURN }
        val d = HandSync.diff(old.map { HandSync.Shown(it.kind, it === leaving || it.s == S.PLAY, it.s == S.DRAG) }, tg)
        // The game's list may still hold the card just played: look again when its show is over.
        syncDirty = d.unsure
        for (c in d.extra.map { old[it] }) { if (c === dragged) { dragged = null; touching = false }; discard(c) }
        val wait = if (fire || cards.any { it.s == S.BURN && it.st < 9f }) 1.45f else 0f
        val o = opening; opening = null
        d.missing.forEachIndexed { i, k -> addCard(k, o?.invoke(i) ?: (wait + i * 0.25f)) }; lie = false
        // In the order of the game: a chosen card, or one that comes home, takes its own place.
        if (d.missing.isNotEmpty() && dragged == null && cards.map { it.kind }.filter { it in tg } != tg) { val at = cards.toList(); cards.clear(); cards += at.sortedBy { c -> tg.indexOf(c.kind).let { if (it < 0) at.size else it } }; layoutTargets() }
    }

    /** For the bot's ghost hand: the resting centre of a card of [kind] (view-local). */
    fun cardPoint(kind: Int): PointF? {
        layoutTargets()
        val c = cards.firstOrNull { it.kind == kind && it.s == S.HAND } ?: return null
        return PointF(c.restX, c.restY + ch * 0.05f)
    }

    fun dropPoint(): PointF = zone().let { PointF(it.centerX(), it.centerY()) }

    /** Deals one card from the deck. False when the hand is full. */
    fun draw(kind: Int? = null): Boolean {
        if (owned().size >= MAX_HAND) { SoundEngine.play(Sfx.HAND_FULL, 0.6f); return false }
        addCard(kind ?: randomKind(), 0f)
        return true
    }

    /** Returns the hand to the deck and deals [n] random cards. */
    fun dealHand(n: Int = MAX_HAND) = dealKinds(List(n.coerceIn(1, MAX_HAND)) { randomKind() })

    /** Returns the hand to the deck, then deals exactly [kinds] one by one. */
    fun dealKinds(kinds: List<Int>) {
        endTouch(); focus = null; pinned = false
        val had = owned()
        had.forEach { discard(it) }
        val wait = if (had.isEmpty()) 0f else 0.45f
        if (had.isNotEmpty()) postDelayed({ SoundEngine.playVaried(Sfx.DECK_SHUFFLE, 0.8f) }, 250)
        kinds.take(MAX_HAND).forEachIndexed { i, k -> addCard(k, wait + i * 0.25f) }
    }

    /** Plays the middle card as if dropped (demos). */
    fun playMiddle() { val h = hand(); if (h.isNotEmpty()) play(h[h.size / 2], notify = true) }

    /** Browses the hand left to right, as a finger sliding across it would. */
    fun hoverSweep() {
        val h = hand()
        h.forEachIndexed { i, c -> postDelayed({ if (c.s == S.HAND) rise(c) }, i * 170L) }
        postDelayed({ rise(null) }, h.size * 170L + 400)
    }

    /** Sends [kind] back to the deck (flips face down on the way). */
    fun discard(kind: Int) { owned().lastOrNull { it.kind == kind }?.let { discard(it) } }

    // ---- Internals ----

    private fun randomKind(): Int { return rnd.nextInt(CardInfo.IDS.size) }

    private fun deck(): PointF = deckPoint?.invoke() ?: PointF(width + cw * 0.7f, height - ch * 0.75f)

    private fun zone(): RectF = dropZone?.invoke() ?: RectF(width * 0.12f, -ch * 1.7f, width * 0.88f, -ch * 0.25f)

    private fun addCard(kind: Int, delay: Float) {
        note("deal ${CardInfo.IDS[kind]}")
        val c = Card(kind)
        c.s = S.DEAL; c.delay = delay; c.flip.snap(0f)
        if (kind == toRead && !SoundEngine.held && !lie && paw == null) reading = c
        toRead = -1
        // After a break they simply lie there.
        if (SoundEngine.held || lie) { hole = -1; c.s = S.HAND; c.landed = true; cards += c; layoutTargets(); there(c); wake(); return }
        cards += c
        wake()
    }

    private fun discard(c: Card) {
        note("throw out ${CardInfo.IDS[c.kind]} (${c.s})")
        if (focus === c) { focus = null; pinned = false }
        c.s = S.LEAVE; c.st = 0f
        c.x.target = width + cw * 0.7f; c.y.target = height - ch * 0.75f; c.rot.target = 40f; c.scale.target = 0.8f; c.flip.target = 0f
        c.tiltX.target = 0f; c.tiltY.target = 0f; c.lift.target = 0.6f
        c.x.kick(-cw * 2f); c.y.kick(-ch * 3f)
        SoundEngine.playVaried(Sfx.FX_CARD_FLIP, 0.5f)
    }

    private fun hand(): List<Card> = cards.filter { it.s == S.HAND }
    private fun affordable(c: Card) = manaMax <= 0 || c.cost <= mana && c.kind !in blocked

    /** Jiggle at every turn start (demo); the game turns it off and calls [jiggle] only when a card is useful. */
    var jiggleOnTurn = true
    private fun turnStart() { if (jiggleOnTurn) jiggleAt = t; lockedTurn = false; wake() }
    fun jiggle() { jiggleAt = t; wake() }

    private val slots = ArrayList<Card>()
    /** The place of a card that burnt here stays empty until the next one comes. */
    private var hole = -1
    /** The gap the others make for the card you hold, and the place it came from. */
    private var gapAt = -1; private var fromAt = 0
    private fun inHand() = fingerY > height - ch * 1.05f && nearBowl() < 0.3f
    private fun place(x: Float): Int { val l = cards.filter { it.s == S.HAND || it.s == S.DEAL }; val n = l.size + 1; val body = cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD); val step = min(body * (if (n <= 2 || cardWide > 0f) fit(n) else 1f), if (n > 1) (width - body * 1.05f * fit(n)) / (n - 1) else body); return ((x - middle(n)) / step + (n - 1) / 2f).roundToInt().coerceIn(0, n - 1) }
    /** Where the cards of [kinds] lie: the card itself, view-local. */
    fun rects(kinds: List<Int>): List<RectF> { layoutTargets(); if (paw != null) { val w = min(cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD), width / (kinds.size * 1.06f)); val h = w * CardFaces.BODY_H / CardFaces.BODY_W; return kinds.indices.map { k -> val x = width / 2f + (k - (kinds.size - 1) / 2f) * w * 1.06f; RectF(x - w / 2, 60f, x + w / 2, 60f + h) } }; val left = slots.toMutableList(); return kinds.mapNotNull { k -> left.firstOrNull { it.kind == k }?.let { left.remove(it); val w = cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD) / 2; RectF(it.restX - w, it.restY - w * 1.5f, it.restX + w, it.restY + w * 1.5f) } } }
    fun card(kind: Int, w: Int) = faces.card(kind, w, false)
    fun cardBack(w: Int) = faces.cardBack(w)
    fun picture(name: String): android.graphics.Bitmap = android.graphics.BitmapFactory.decodeResource(resources, resources.getIdentifier(name, "drawable", context.packageName), android.graphics.BitmapFactory.Options().apply { inScaled = false })

    /** One or two cards are larger; four of the other side a little smaller, so that they lie beside each other. */
    private fun fit(n: Int): Float { val body = cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD); return if (mini) min(1f, (width - gap()) / (body * 1.05f * (n + beside).coerceAtLeast(1))) else if (cardWide > 0f) min(1f, (width - io.github.excusemi.dungeonchess.fx.ui21.U.px(24)) / (body * n.coerceAtLeast(1))) else if (n in 1..2 && roomy) 1.3f else 1f }
    /** Cards of this side that lie on the table: they share the row, after the hand (V062). */
    var beside = 0; set(v) { if (v != field) { field = v; layoutTargets(); wake() } }
    private fun gap() = if (beside > 0) cw * 0.10f else 0f
    /** The middle and width of place [i] among them, in this view. */
    fun besideAt(i: Int): FloatArray { val n = cards.count { it.s == S.HAND || it.s == S.DEAL }; val body = cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD) * fit(n); val step = body * 1.05f; val g = if (n == 0) 0f else gap(); val all = (n + beside) * step + g
        return floatArrayOf(width / 2f - all / 2 + (n + i + 0.5f) * step + g, height / 2f, body) }
    /** Two large cards lie a little to the left: the bowl of fire stands on the right. */
    private fun middle(n: Int) = width / 2f - (if (n == 2 && roomy && cardWide == 0f && !mini && bowl != null) io.github.excusemi.dungeonchess.fx.ui21.U.px(38) else 0f)
    /** The whole foot of the screen is for this hand. */
    var roomy = false

    /** How much smaller the cards lie than one card alone: only on a phone. */
    private var small = 1f
    private fun layoutTargets() {
        slots.clear(); cards.filterTo(slots) { it.s == S.HAND || it.s == S.DEAL && it.fly >= 0f }
        val all = slots.size; val n = all + (if (hole in 0..all) 1 else 0); val wide = if (n == all && gapAt >= 0) n + 1 else n
        val body = cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD)
        // On a phone the gap for the card you hold counts: the others stay beside each other.
        val f = fit(if (cardWide > 0f) wide else n); small = if (cardWide > 0f) f else 1f
        for ((j, c) in slots.withIndex()) {
            val i = if (n > all && j >= hole) j + 1 else if (gapAt >= 0 && n == all) (if (j >= gapAt) j + 1 else j) else j
            // A slight fan, held low: the outer cards a little lower and turned out.
            val step = if (wide <= 1) 0f else min((if (mini) body * 1.05f else body * 1.0f) * (if (mini || n <= 2 || cardWide > 0f) f else 1f), (width - body * 1.05f * f) / (wide - 1))
            val off = (i - (wide - 1) / 2f)
            c.restX = middle(wide) + off * step - if (mini && beside > 0) (beside * body * 1.05f * fit(n) + gap()) / 2 else 0f
            c.restY = if (mini) height / 2f else height - ch * 0.5f - ch * 0.03f + off * off * ch * 0.012f
            c.x.target = c.restX; c.y.target = c.restY
            c.rot.target = if (mini) 0f else off * 2.2f
            c.scale.target = f
            if (!mini) c.y.target = c.restY - (f - 1f) * ch * 0.46f
            c.lift.target = 0f
            paw?.let { p -> val u = io.github.excusemi.dungeonchess.fx.ui21.U.u; c.restX = p.x; c.restY = p.y + 8 * u; c.x.target = c.restX; c.y.target = c.restY; c.scale.target = 50 * u / body; c.rot.target = 0f; if (c.s == S.HAND) c.flip.target = 0f }
            if (c === reading && c !== focus && (c.s == S.HAND || c.s == S.DEAL)) {
                val k = readScale(); c.scale.target = k; c.rot.target = 0f; c.lift.target = 0.7f; c.x.target = width / 2f
                c.y.target = height - ch * (CardFaces.BODY_H / (CardFaces.BODY_H + 2f * CardFaces.PAD)) * k / 2 - io.github.excusemi.dungeonchess.fx.ui21.U.px(32)
            }
            if (c === focus && mini && !byBot && paw == null) { c.scale.target = fit(n) * 1.06f; c.lift.target = 0.25f }
            if (c === focus && !mini) {
                c.y.target = c.restY - ch * (if (cardWide > 0f) (sharp - 1f) * 0.46f else 0.24f)
                c.x.target = c.x.target.coerceIn(cw * sharp * 0.5f, width - cw * sharp * 0.5f)
                c.rot.target = 0f; c.scale.target = max(sharp, f); c.lift.target = 0.55f
            }
        }
    }

    /** The card under a finger, the front ones first; -1 between or outside. */
    private fun slotAt(x: Float, y: Float): Int = slots.indices.reversed().firstOrNull { i -> val c = slots[i]; abs(x - c.restX) <= cw * 0.48f * small && abs(y - c.restY) <= ch * 0.48f } ?: -1

    private fun rise(c: Card?) {
        if (c === focus) return
        focus = c
        if (c != null) {
            hoverCombo = if (t - lastHoverT < 0.8f) (hoverCombo + 1).coerceAtMost(12) else 0
            lastHoverT = t
            SoundEngine.playVaried(Sfx.CARD_HOVER, 0.8f, hoverCombo)
            haptics.tick(0.15f)
            faces.prepare(c.kind)
            c.wig.kick(if (rnd.nextBoolean()) 320f else -320f)
            c.scale.kick(2.2f)
            c.sweep = 0f
        }
        wake()
    }

    private fun deny(c: Card) {
        denied = true
        if (playable && !lockedTurn) onRefused?.invoke(c.kind)
        c.shake.kick(1400f); c.wig.kick(-200f)
        SoundEngine.playVaried(Sfx.CARD_BLOCKED, 0.7f)
        haptics.tick(0.5f)
    }

    private fun startDrag(c: Card) {
        // A card that can not be played can still go into the fire.
        if (lockedTurn || (!playable || !affordable(c)) && onBurn == null) { deny(c); return }
        fromAt = slots.indexOf(c); dragged = c; c.s = S.DRAG
        if (focus === c) focus = null
        pinned = false
        grabDx = c.x.value - fingerX; grabDy = c.y.value - fingerY
        c.lift.target = 1f; c.scale.kick(2.5f)
        SoundEngine.playVaried(Sfx.CARD_DRAG, 0.8f)
        haptics.tick(0.3f)
    }

    private fun play(c: Card, notify: Boolean) {
        if (focus === c) focus = null
        if (dragged === c) dragged = null
        note("play ${CardInfo.IDS[c.kind]}")
        c.s = S.PLAY; c.st = 0f; c.notify = notify; c.burn = -1f; c.flown = false
        val z = zone()
        c.x.k = 210f; c.x.zeta = 0.62f; c.y.k = 210f; c.y.zeta = 0.62f
        c.x.target = z.centerX(); c.y.target = z.centerY()
        c.rot.target = 0f; c.scale.target = playScale?.invoke() ?: 1.45f; c.lift.target = 1f; c.flip.target = 1f
        c.tiltX.target = 0f; c.tiltY.target = 0f
        lockedTurn = true
        SoundEngine.playVaried(Sfx.CARD_PLAY)
        SoundEngine.play(Sfx.FX_WHOOSH, 0.4f)
        haptics.tick(0.6f)
    }

    private var tell: Card? = null
    private fun endTouch() {
        touching = false
        dragged?.let { d -> d.s = S.HAND; d.x.k = 170f; d.y.k = 170f; d.x.zeta = 0.62f; d.y.zeta = 0.62f }
        dragged = null
    }

    // ---- Touch: people and the bot's ghost hand alike ----

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // A card can be looked at on the other's turn too; it only moves on your own.
        if (!playable && onInspect == null) return false
        wake()
        val x = e.x; val y = e.y
        if (paw != null) { val r = underPaw(); if (e.actionMasked != MotionEvent.ACTION_DOWN || !r.contains(x, y)) return false; onFan?.invoke(r); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                skipBurn(); layoutTargets()
                val cur = focus?.let { slots.indexOf(it) } ?: -1
                // A pinned (tapped) card is hit on its whole lifted face first.
                val onPinned = pinned && focus?.let { hitCard(it, x, y) } == true
                val i = if (onPinned) cur else slotAt(x, y)
                val c = slots.getOrNull(i)?.takeIf { it.s == S.HAND }
                if (c == null) {
                    if (pinned) { pinned = false; rise(null) }
                    if (demo) dealHand()
                    return false
                }
                touching = true; denied = false; slid = false; held = false; removeCallbacks(hold); if (onRaise != null) postDelayed(hold, 480)
                fingerX = x; fingerY = y; downX = x; downY = y; downT = e.eventTime; lastMoveT = e.eventTime; fvx = 0f; fvy = 0f
                val wasPinnedSame = pinned && c === focus
                rise(c)
                up = wasPinnedSame; pinned = wasPinnedSame
                if (onRaise != null && !byBot && !pinned) { pinned = true; onRaise?.invoke(c.kind, playable && affordable(c) && !lockedTurn) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touching) return false
                val dtMs = (e.eventTime - lastMoveT).coerceAtLeast(1).toFloat()
                fvx = fvx * 0.6f + 0.4f * (x - fingerX) / dtMs * 1000f
                fvy = fvy * 0.6f + 0.4f * (y - fingerY) / dtMs * 1000f
                fingerX = x; fingerY = y; lastMoveT = e.eventTime
                if (hypot(x - downX, y - downY) > max(cw * 0.08f, io.github.excusemi.dungeonchess.fx.ui21.U.px(20))) slid = true
                val d = dragged
                if (d == null) {
                    val f = focus
                    // Out of the hand: up from the bottom edge, down from the top one.
                    val up = if (mini) y - downY else downY - y
                    if (mini && !byBot) return true
                    if (f != null && !denied && (if (onBowl != null && !mini) hypot(x - downX, y - downY) > cw * 0.2f else up > ch * 0.3f && up > abs(x - downX) * 0.7f)) startDrag(f)
                    // With a fire bowl every card is readable where it lies: a finger that moves takes its card along, whichever way.
                    else if (onBowl != null && !mini) return true
                    // Browsing is sideways: a finger heading up toward the arena keeps its card (no hopping to a neighbour).
                    else if ((!denied || abs(x - downX) > cw * 0.3f) && !(up > ch * 0.1f && up > abs(x - downX) * 0.8f)) {
                        layoutTargets()
                        slots.getOrNull(slotAt(x, y))?.takeIf { it.s == S.HAND }?.let { if (it !== focus) { denied = false; rise(it) } }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!touching) return false
                touching = false; removeCallbacks(hold)
                val long = held; held = false
                if (dragged == null) onBowl?.invoke(0f, false, -1, 0f)
                val d = dragged
                if (d != null) {
                    dragged = null
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    dragged = d; val fire = up && nearBowl() >= 1f; dragged = null
                    onBowl?.invoke(0f, false, -1, 0f)
                    val over = up && !fire && overDrop(x, y)
                    // Let go in the hand: it stays where it was let go.
                    dragged = d; val spot = if (up && !fire && !over && onOrder != null) (if (inHand()) place(d.x.value) else fromAt) else fromAt; dragged = null; gapAt = -1
                    if (onOrder != null) { val hand = cards.filter { it.s == S.HAND || it.s == S.DEAL }.toMutableList(); hand.add(spot.coerceIn(0, hand.size), d); val rest = cards.filter { it !in hand }; cards.clear(); cards.addAll(hand); cards.addAll(rest)
                        if (spot != fromAt && spot >= 0) { target = ArrayList(hand.map { it.kind }); note("order ${names(target!!)}"); onOrder?.invoke(hand.map { it.kind }) } }
                    if (over && (!playable || !affordable(d))) { deny(d); if (d.cost > mana && manaMax > 0) tell = d }
                    if (fire && burn(d)) { /* gone */ } else if (fire || !over || !playable || !affordable(d) || !offer(d)) {
                        d.s = S.HAND; d.x.k = 170f; d.y.k = 170f
                        SoundEngine.playVaried(Sfx.CARD_CANCEL, 0.7f)
                        d.wig.kick(260f)
                    }
                    // Too dear: it stands up in the hand and says why, as after a tap.
                    tell?.let { c -> tell = null; if (onRaise != null && !byBot && c.s == S.HAND) { rise(c); pinned = true; onRaise?.invoke(c.kind, false) } }
                } else {
                    // A tap pins the card up so it can be read; a slide lets it settle back.
                    val f = focus
                    val inspect = onInspect
                    // Where a tap opens the card, a slow press does too (small hands, a busy tablet).
                    val tap = !slid && (inspect != null || e.eventTime - downT < 350)
                    if (tap && inspect != null && f != null && e.actionMasked == MotionEvent.ACTION_UP) {
                        val can = playable && affordable(f) && !lockedTurn
                        if (onRaise != null && !byBot && !up && !long) { /* it stands up, its label is there */ }
                        else { pinned = false; rise(null); if (f.kind in blocked && playable) onRefused?.invoke(f.kind); inspect(f.kind, can) }
                    } else if (tap && !pinned && e.actionMasked == MotionEvent.ACTION_UP) pinned = true
                    else { pinned = false; rise(null) }
                }
                if (standing) onStand?.invoke(true)
                return true
            }
        }
        return false
    }

    private fun hitCard(c: Card, x: Float, y: Float): Boolean {
        val r = -c.pr / DEG
        val dx = x - c.px; val dy = y - c.py
        val lx = (dx * cos(r) - dy * sin(r)) / c.ps; val ly = (dx * sin(r) + dy * cos(r)) / c.ps
        return abs(lx) < cw / 2 && abs(ly) < ch / 2
    }

    private fun nearZone(x: Float, y: Float): Float {
        val z = zone()
        val dx = max(max(z.left - x, x - z.right), 0f); val dy = max(max(z.top - y, y - z.bottom), 0f)
        return (1f - hypot(dx, dy) / (ch * 0.7f)).coerceIn(0f, 1f)
    }

    /** Over the arena, or dragged out of the hand above its top edge (the contract DungeonFx relies on). */
    private fun overDrop(x: Float, y: Float) = nearZone(x, y) >= 1f || y < -ch * 0.2f

    // ---- Simulation ----

    private var slow = 0
    private fun step(dt: Float) {
        t += dt
        if (dt > 0.09f && t > 3f) slow++ else if (slow > 0) { note("$slow slow frames"); slow = 0 }
        embers.step(dt)
        if (cw == 0f) return
        if (syncDirty) reconcile()
        layoutTargets()
        val jig = playable && t - jiggleAt < 1f
        var i = 0
        val it = cards.iterator()
        while (it.hasNext()) {
            val c = it.next()
            when (c.s) {
                S.DEAL -> {
                    c.delay -= dt
                    if (c.delay > 0f) continue
                    val calm = io.github.excusemi.dungeonchess.fx.fire.Fire.calm
                    if (c.fly < 0f) {
                        // The top card: from here on it has a place in the hand, the others make room.
                        hole = -1; c.fly = 0f; val d = deck(); c.sx = d.x; c.sy = d.y; c.s0 = deckCard() / (cw * CardFaces.BODY_W / (CardFaces.BODY_W + 2f * CardFaces.PAD))
                        layoutTargets(); TableSounds.cardDraw()
                    }
                    c.fly += dt / (if (calm) Deal.CALM else Deal.FLY)
                    val p = c.fly.coerceAtMost(1f); val w = Deal.way(p); val x1 = c.x.target; val y1 = c.y.target; val r1 = c.rot.target; val s1 = c.scale.target
                    c.x.snap(c.sx + (x1 - c.sx) * w); c.y.snap(c.sy + (y1 - c.sy) * w - (if (calm || paw != null) 0f else Deal.arc(p) * ch * 0.22f)); c.rot.snap(r1 * w)
                    c.scale.snap(c.s0 + (s1 - c.s0) * w + (if (calm || paw != null) 0f else Deal.arc(p) * 0.08f)); c.lift.snap(if (calm) 0f else Deal.arc(p))
                    c.tiltX.snap(if (calm) 0f else deckLean * Deal.lean(p)); c.flip.snap(if (paw != null) 0f else if (calm) 1f else Deal.turned(p))
                    if (!calm && paw == null && p > 0.6f && c.sweep > 1f) c.sweep = 0f
                    if (p >= 1f) { if (c === reading) { onRead?.invoke(); onRead = null }; c.s = S.HAND; c.landed = true; c.age = 0f; c.flip.target = if (paw != null) 0f else 1f; if (!calm) { c.scale.kick(-1.6f); c.y.kick(ch * 0.5f) } }
                }
                S.HAND -> {
                    c.age += dt
                    val d = hypot(c.x.target - c.x.value, c.y.target - c.y.value)
                    if (!c.landed && c.age > 0.15f && d < ch * 0.06f) {
                        c.landed = true; c.sweep = 0f; c.flash = 0.35f
                        c.scale.kick(-1.2f)
                        TableSounds.cardDown(0.35f)
                    }
                    // Turn start: affordable cards jiggle one after another.
                    if (jig && affordable(c) && !lockedTurn) {
                        val jt = t - jiggleAt - i * 0.07f
                        if (jt >= 0f && jt < 0.02f) { c.wig.kick(260f); c.scale.kick(1.2f) }
                    }
                    // Rare cards catch the light now and then; epic more often.
                    if (c.tier != Tier.COMMON) { c.nextSweep -= dt; if (c.nextSweep <= 0f) { c.sweep = 0f; c.nextSweep = if (c.tier == Tier.EPIC) 3.5f else 5f } }
                    // Tilt toward the finger: the point under it sinks away (pressed), the rest of the card faces it.
                    if (c === focus) {
                        if (touching) {
                            val (lx, ly) = toLocal(c, fingerX, fingerY)
                            c.tiltY.target = (lx / (cw / 2)).coerceIn(-1f, 1f) * 14f
                            c.tiltX.target = -(ly / (ch / 2)).coerceIn(-1f, 1f) * 12f
                        } else { c.tiltY.target = 6f * sin(t * 1.3f); c.tiltX.target = 4f * sin(t * 0.9f + 1f) }
                    } else { c.tiltX.target = 0f; c.tiltY.target = 0f }
                    i++
                }
                S.DRAG -> {
                    val tx = fingerX + grabDx * 0.6f; val ty = fingerY + grabDy * 0.6f
                    val hot = nearBowl(); val near = nearZone(fingerX, fingerY) * (1f - hot)
                    val z = zone()
                    // Lag behind the finger; the arena pulls the card in when it gets close.
                    c.x.k = 420f; c.y.k = 420f; c.x.zeta = 0.75f; c.y.zeta = 0.75f
                    val pull = near * near * 0.45f
                    c.x.target = tx + (z.centerX() - tx) * pull
                    c.y.target = ty + (z.centerY() - ty) * pull
                    c.rot.target = (fvx * 0.012f).coerceIn(-22f, 22f)
                    c.tiltY.target = (fvx * 0.01f).coerceIn(-18f, 18f)
                    c.tiltX.target = (-fvy * 0.01f).coerceIn(-18f, 18f)
                    onBowl?.invoke(hot, true, c.kind, c.x.value - (bowl?.invoke()?.centerX() ?: c.x.value))
                    if (onOrder != null) { val g = if (inHand()) place(c.x.value) else -1; if (g != gapAt) { gapAt = g; layoutTargets(); if (g >= 0) haptics.tick(0.1f) } }
                    c.scale.target = (sharp + 0.1f * near) * (1f - 0.45f * hot)
                    c.lift.target = 1f
                    fvx *= 0.9f; fvy *= 0.9f
                }
                S.PLAY -> {
                    val prev = c.st
                    c.st += dt
                    fun at(s: Float) = prev < s && c.st >= s
                    if (!c.flown && hypot(c.x.target - c.x.value, c.y.target - c.y.value) < ch * 0.08f || at(0.5f) && !c.flown) {
                        // Lands: a full spin with a white flash, squash, sparks in the rarity colour.
                        c.flown = true; c.st = 0.5f
                        c.spin = true; c.tiltY.k = 60f; c.tiltY.zeta = 0.7f; c.tiltY.target = 360f
                        c.flash = 1f; c.scale.kick(-3f)
                        burstAt(c.x.value, c.y.value, 22, c.tier.color)
                        ringAt = t; ringX = c.x.value; ringY = c.y.value; ringCol = c.tier.color
                        TableSounds.cardDown()
                    }
                    if (c.burn < -0.5f && c.st >= 0.95f && takeOver?.invoke(c.kind) == true) {
                        it.remove()
                        if (c.notify) onPlayed?.invoke(c.kind)
                        syncDirty = true
                        continue
                    }
                    if (at(1.0f)) { c.burn = -0.05f; SoundEngine.playVaried(Sfx.FX_CARD_BURN) }
                    if (c.burn >= -0.05f) {
                        c.burn += dt / 0.7f
                        c.scale.target = 1.5f
                        if (c.burn > 1.08f) {
                            it.remove()
                            if (c.notify) onPlayed?.invoke(c.kind)
                            syncDirty = true
                            continue
                        }
                    }
                }
                S.BURN -> {
                    val was = c.st; c.st += dt
                    // Lifted over the rim first, then it stands in the fire.
                    if (c.inFire && !c.dropped && (c.y.value < c.y.target + ch * 0.05f || c.st > 0.26f)) { c.dropped = true; c.y.target += ch * 0.07f }
                    if (c.st > 0.26f) {
                        if (was <= 0.26f) { c.burn = 0f; SoundEngine.playVaried(Sfx.FX_CARD_BURN) }
                        c.burn = if (c.st > 9f) 2f else c.burn + dt / 1.05f
                        if (c.inFire) c.y.target += ch * 0.06f * dt
                        if (c.burn > 1f && !c.burnt) { c.burnt = true; if (c.burnFrames > 0) note("burnt ${c.burnFrames} frames, ${c.burnNs / c.burnFrames / 1000} us each"); onBurnt?.invoke(); if (c.st > 9f) for (n in cards) n.delay = min(n.delay, 0.05f) }
                        // The last flakes go up.
                        if (c.burn > 1.35f) { it.remove(); continue }
                    }
                }
                S.LEAVE -> {
                    c.st += dt
                    if (c.st > 0.9f || hypot(c.x.value - c.x.target, c.y.value - c.y.target) < ch * 0.15f && c.st > 0.25f) { it.remove(); continue }
                }
            }
            for (s in c.springs) s.step(dt)
            val want = if (manaMax > 0 && !affordable(c) && c.s != S.PLAY) 1f else 0f
            c.grey = if (c.grey < 0f) want else c.grey + (want - c.grey).coerceIn(-dt * 3f, dt * 3f)
            if (c.spin && c.tiltY.value > 359f && abs(c.tiltY.v) < 20f) { c.spin = false; c.tiltY.snap(0f); c.tiltY.k = 150f; c.tiltY.zeta = 0.45f }
            if (c.flash > 0f) c.flash = max(0f, c.flash - dt * 2.2f)
            c.sweep += dt
            // Idle life: own phase and period, breathing in y and swaying in rotation (not while held or flying).
            val idle = if (c.s == S.HAND && !mini) 1f else 0f
            val ph = t * TAU / c.period + c.phase
            c.px = c.x.value + c.shake.value * cw * 0.0004f
            c.py = c.y.value + idle * 3f * dp * sin(ph)
            c.pr = c.rot.value + c.wig.value * 0.02f + idle * 1.5f * sin(ph * 0.9f + 1.3f)
            c.ps = c.scale.value
        }
        watch(dt)
    }

    private val tmpPt = FloatArray(2)
    private fun toLocal(c: Card, x: Float, y: Float): Pair<Float, Float> {
        val r = -c.pr / DEG
        val dx = x - c.px; val dy = y - c.py
        return Pair((dx * cos(r) - dy * sin(r)) / c.ps, (dx * sin(r) + dy * cos(r)) / c.ps)
    }

    private fun burstAt(x: Float, y: Float, n: Int, col: Int) {
        embers.burst(x, y, n, cw * 2.2f, col, 4f * dp, 0.9f, streak = true)
        embers.burst(x, y, n / 2, cw * 1.2f, Color.WHITE, 3f * dp, 0.6f, streak = true)
    }

    private fun burstGems(to: Int, from: Int) {
        for (k in to until from) { val (gx, gy) = gemPos(k); embers.burst(gx, gy, 8, cw * 0.9f, GEM, 3f * dp, 0.6f, gravity = 500f) }
    }

    /** Embers fly off where the burn front passes, in the card's current pose. */
    // ---- Drawing ----

    private val camera = Camera()
    private val m3 = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.2f); postConcat(ColorMatrix().apply { setScale(0.75f, 0.75f, 0.78f, 1f) }) })
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN) }
    private val glare = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(0x66FFFFFF, 0x22FFF4DA, 0x00FFFFFF), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
    }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(-1f, 0f, 1f, 0f, intArrayOf(0, 0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF, 0), floatArrayOf(0f, 0.35f, 0.5f, 0.65f, 1f), Shader.TileMode.CLAMP)
    }
    private val gm = Matrix()
    private val cardRect = RectF()
    private val src = Rect(); private val dst = RectF()
    /** An epic card's sparkle. */
    private val spark: android.graphics.Bitmap by lazy {
        val n = (cw * 0.16f).toInt().coerceAtLeast(8); val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        val star = Path().apply { moveTo(0f, -1f); quadTo(0.12f, -0.12f, 1f, 0f); quadTo(0.12f, 0.12f, 0f, 1f); quadTo(-0.12f, 0.12f, -1f, 0f); quadTo(-0.12f, -0.12f, 0f, -1f); close() }
        Canvas(b).apply { translate(n / 2f, n / 2f); scale(n / 2f, n / 2f); drawPath(star, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF2C8.toInt() }) }
        b
    }
    private val GEM = 0xFF2FD6E8.toInt()

    /** Maia's ghost hand drags one of her cards now; a finger only looks at them. */
    var byBot = false
    /** The cards are shown large elsewhere now ([io.github.excusemi.dungeonchess.fx.table.DragonView]). */
    var away = false; set(v) { if (v != field) { field = v; invalidate() } }

    override fun onDraw(canvas: Canvas) {
        if (cw == 0f || away) return
        if (drawManaRow) drawMana(canvas)
        // Over the fire, and for a card that can not be paid, its place on the table stays dark.
        val held = dragged; onHold?.invoke(if (held == null) 0f else nearZone(held.x.value, held.y.value), held != null && affordable(held) && nearBowl() < 0.3f, held != null || cards.any { it.s == S.PLAY })
        // Back to front: the hand (hers is out of sight), then the focused card, cards in flight, the played card, the held card.
        if (paw == null) for (c in cards) if (c.s == S.HAND && c !== focus) drawCard(canvas, c)
        if (paw == null) focus?.let { if (it.s == S.HAND) drawCard(canvas, it) }
        for (c in cards) if (c.s == S.LEAVE || c.s == S.BURN || c.s == S.DEAL && c.fly >= 0f) drawCard(canvas, c)
        for (c in cards) if (c.s == S.BURN && c.dropped) bowl?.invoke()?.let { bowlFront?.invoke(canvas, it) }
        for (c in cards) if (c.s == S.PLAY) drawCard(canvas, c)
        dragged?.let { drawCard(canvas, it) }
        // Landing shockwave: two rings racing out from the played card.
        val ra = t - ringAt
        if (ra < 0.5f) for (k in 0..1) {
            val q = ((ra - k * 0.08f) / 0.42f).coerceIn(0f, 1f)
            if (q <= 0f || q >= 1f) continue
            stroke.color = if (k == 0) Color.WHITE else ringCol; stroke.alpha = (220 * (1f - q)).toInt()
            stroke.strokeWidth = (10f * (1f - q) + 2f) * dp
            canvas.drawCircle(ringX, ringY, ch * (0.35f + 0.75f * Ease.outCubic(q)), stroke)
        }
        embers.draw(canvas)
    }

    private fun drawCard(cv: Canvas, c: Card) {
        val p = paw
        if (p != null && c.s != S.BURN) {
            // What is past the edge of the table is out of sight.
            val u = io.github.excusemi.dungeonchess.fx.ui21.U.u; val y = p.y + (if (edge) 55 else 24) * u; if (c.py < y + 60 * u) { val s = cv.save(); cv.clipRect(-3000f, y, 3000f, 6000f); drawFree(cv, c); cv.restoreToCount(s); return }
        }
        val m = if (c.s == S.BURN && c.inFire && c.dropped) bowl?.invoke()?.let { bowlMouth?.invoke(it) } else null
        if (m != null) {
            // Behind the rim: all above the opening, and below its middle only what is inside.
            intoBowl.reset(); intoBowl.addRect(-3000f, -3000f, 3000f, m.centerY(), Path.Direction.CW); intoBowl.addOval(m, Path.Direction.CW)
            val s = cv.save(); cv.clipPath(intoBowl); drawFree(cv, c); cv.restoreToCount(s); return
        }
        drawFree(cv, c)
    }
    private fun drawFree(cv: Canvas, c: Card) {
        val w = cw; val h = ch
        // Facing: the deal/discard flip and the play spin turn the card around its vertical axis.
        val tyDeg = c.tiltY.value + (1f - c.flip.value.coerceIn(0f, 1.2f)) * 180f
        val a360 = ((tyDeg % 360f) + 360f) % 360f
        val showFront = a360 <= 90f || a360 >= 270f
        val bmp = if (showFront) faces.hand(c.kind) else faces.back()
        val mirrored = !showFront
        // At rest the card is flat: one bitmap, moved, turned and scaled. Perspective only for a card that is held or turning.
        val flat = showFront && abs(c.tiltX.value) < 0.4f && min(a360, 360f - a360) < 0.6f
        val lift = c.lift.value.coerceIn(0f, 1.3f)

        // Contact shadow: lower, wider and softer the higher the card is lifted; it slides away from the tilt.
        val sh = faces.shadow
        val so = w * (0.035f + 0.16f * lift)
        val sw = w * c.ps * (1.5f + 0.18f * lift); val shh = h * c.ps * (1.36f + 0.12f * lift)
        val save0 = cv.save()
        cv.translate(c.px - c.tiltY.value * w * 0.004f, c.py + so - c.tiltX.value * w * 0.002f)
        cv.rotate(c.pr)
        paint.alpha = ((0.62f - 0.26f * lift) * 255 * burnAlpha(c)).toInt().coerceIn(0, 255)
        dst.set(-sw / 2, -shh / 2, sw / 2, shh / 2)
        cv.drawBitmap(sh, null, dst, paint)
        paint.alpha = 255
        cv.restoreToCount(save0)

        val save = cv.save()
        cv.translate(c.px, c.py)
        cv.rotate(c.pr)
        cv.scale(c.ps, c.ps)
        if (!flat) {
            // Perspective tilt (and the deal/discard flip) around the card centre.
            camera.save()
            camera.setLocation(0f, 0f, -14f)
            camera.rotateX(c.tiltX.value)
            camera.rotateY(tyDeg)
            camera.getMatrix(m3)
            camera.restore()
            cv.concat(m3)
        }
        if (mirrored) cv.scale(-1f, 1f)
        cardRect.set(-w / 2, -h / 2, w / 2, h / 2)

        // Bitmaps and plain rectangles only, no clip and no blend mode: that is what the Evo's Android 11 draws reliably.
        if (c.burn >= -0.05f) drawBurning(cv, c, bmp, w, h)
        else {
            if (!mini && showFront && c.s == S.HAND && playable && affordable(c) && !lockedTurn) {
                paint.alpha = (255 * (0.6f + 0.4f * sin(t * 4f + c.phase))).toInt()
                cv.drawBitmap(faces.rim(), null, cardRect, paint)
                paint.alpha = 255
            }
            cv.drawBitmap(bmp, null, cardRect, paint)
            val grey = if (showFront && !mini) c.grey.coerceIn(0f, 1f) else 0f
            if (grey > 0f) { dimPaint.alpha = (255 * grey).toInt(); cv.drawBitmap(bmp, null, cardRect, dimPaint) }
            if (showFront && !mini) drawLight(cv, c, w, h)
            // One that is held or read is in the light.
            if (dark > 0f && c !== focus && c.s != S.DRAG && c.s != S.PLAY) { darkPaint.alpha = (255 * 0.35f * dark).toInt(); cv.drawBitmap(bmp, null, cardRect, darkPaint) }
            // Too dear: the price itself says so.
            if (showFront && !mini && c === focus && manaMax > 0 && c.cost > mana) faces.dear(cv, cardRect, c.cost, 0.6f + 0.4f * sin(t * 6f))
        }
        if (c.flash > 0f) { whitePaint.alpha = (230 * c.flash.coerceIn(0f, 1f)).toInt(); cv.drawBitmap(bmp, null, cardRect, whitePaint) }
        cv.restoreToCount(save)
    }

    private fun burnAlpha(c: Card) = if (c.burn < 0f) 1f else (1f - c.burn).coerceIn(0f, 1f)

    /** The light on a held card, the sweep over a rare one and an epic one's sparkles. */
    private fun drawLight(cv: Canvas, c: Card, w: Float, h: Float) {
        // The frames of upgraded cards have no straight inside: the light would show as a pale rectangle on them.
        if (faces.version(c.kind) > 1) return
        val active = c === focus || c.s == S.DRAG || c.s == S.PLAY
        // Inside the frame, so no clip is needed.
        dst.set(-w * 0.43f, -h * 0.43f, w * 0.43f, h * 0.45f)
        if (active) {
            val gx: Float; val gy: Float
            if (touching && c === focus) { val (lx, ly) = toLocal(c, fingerX, fingerY); gx = lx; gy = ly }
            else { gx = -c.tiltY.value / 14f * w * 0.45f - w * 0.15f; gy = c.tiltX.value / 12f * h * 0.4f - h * 0.25f }
            gm.reset(); gm.setScale(w * 0.75f, w * 0.75f); gm.postTranslate(gx, gy)
            glare.shader.setLocalMatrix(gm); glare.alpha = 110
            cv.drawRect(dst, glare)
        }
        // Light band sweeping across on landing, on focus, and now and then on rare cards.
        if (c.sweep < 0.7f) {
            val p = c.sweep / 0.7f
            gm.reset(); gm.setScale(w * 0.35f, w * 0.35f); gm.postRotate(-28f); gm.postTranslate(-w * 1.1f + p * w * 2.2f, 0f)
            band.shader.setLocalMatrix(gm); band.alpha = (200 * sin(p * PI.toFloat())).toInt()
            cv.drawRect(dst, band)
        }
        if (c.tier == Tier.EPIC && c.grey < 0.5f) {
            val r = Random(c.sparkSeed)
            for (k in 0..2) {
                val per = 2.2f + r.nextFloat(); val q = (t + r.nextFloat() * per) / per
                val rr = Random(c.sparkSeed + k * 31 + q.toInt() * 7)
                val x = (rr.nextFloat() - 0.5f) * w * 0.8f; val y = (rr.nextFloat() - 0.5f) * h * 0.8f
                val a = sin(q % 1f * PI.toFloat()); val sz = w * (0.03f + 0.04f * a)
                paint.alpha = (255 * a).toInt().coerceIn(0, 255)
                dst.set(x - sz, y - sz, x + sz, y + sz); cv.drawBitmap(spark, null, dst, paint)
            }
            paint.alpha = 255
        }
    }

    /** A card burns from the bottom up: a glowing torn edge with char behind it, flames on it, ash and sparks above. */
    private fun drawBurning(cv: Canvas, c: Card, bmp: android.graphics.Bitmap, w: Float, h: Float) {
        val p = c.burn.coerceIn(0f, 1f)
        if (Fire.calm) {
            paint.alpha = (255 * (1f - p)).toInt(); cv.drawBitmap(bmp, null, cardRect, paint); paint.alpha = 255
            Fire.glow(cv, context, 0f, h * 0.3f, w * 0.7f, h * 0.5f, 0.8f * sin(p * PI.toFloat())); return
        }
        val b = c.pyre ?: io.github.excusemi.dungeonchess.fx.fire.BurnCard(bmp).also { c.pyre = it; c.drawnAt = t }
        b.step((t - c.drawnAt).coerceIn(0f, 0.05f), p); c.drawnAt = t
        var y = h * (0.5f - p * 0.98f); if (c.inFire) bowl?.invoke()?.let { r -> y = min(y, (r.top + (bowlFire?.invoke() ?: 0f) - c.py) / c.ps - h * 0.09f) }; val fierce = min(1f, p * 9f) * min(1f, (1f - p) * 5f)
        if (p < 1f) { val n = System.nanoTime(); b.update(p, t); c.burnNs += System.nanoTime() - n; c.burnFrames++; cv.drawBitmap(b.bitmap, null, cardRect, paint) }
        Fire.glow(cv, context, 0f, y, w * 0.85f, h * 0.34f, 0.55f * fierce)
        for (k in 0..3) Fire.flame(cv, context, w * (-0.33f + 0.22f * k), y + h * (0.09f + 0.05f * sin(k * 2.4f + 1f)), w * 0.40f, h * (0.34f + 0.09f * sin(k * 3.1f + t * 5f)) * fierce, t * 27f + k * 8.3f, 0.62f, k % 2 == 1)
        b.drawBits(cv, w)
    }

    private val gemPath = Path()
    private fun gem(cv: Canvas, x: Float, y: Float, r: Float, full: Boolean, alpha: Float) {
        gemPath.reset()
        gemPath.moveTo(x, y - r); gemPath.lineTo(x + r * 0.78f, y - r * 0.45f); gemPath.lineTo(x + r * 0.78f, y + r * 0.45f)
        gemPath.lineTo(x, y + r); gemPath.lineTo(x - r * 0.78f, y + r * 0.45f); gemPath.lineTo(x - r * 0.78f, y - r * 0.45f); gemPath.close()
        val a = (255 * alpha).toInt().coerceIn(0, 255)
        stroke.color = 0xFF0B0A12.toInt(); stroke.alpha = a; stroke.strokeWidth = r * 0.28f
        cv.drawPath(gemPath, stroke)
        fill.color = if (full) GEM else 0xFF1A2230.toInt(); fill.alpha = a
        cv.drawPath(gemPath, fill)
        if (full) {
            // Facets: a dark lower right, a bright upper left and a glint.
            fill.color = 0xFF1593A8.toInt(); fill.alpha = a
            gemPath.reset(); gemPath.moveTo(x, y); gemPath.lineTo(x + r * 0.78f, y - r * 0.45f); gemPath.lineTo(x + r * 0.78f, y + r * 0.45f); gemPath.lineTo(x, y + r); gemPath.close()
            cv.drawPath(gemPath, fill)
            fill.color = 0xFFB8F6FF.toInt(); fill.alpha = a
            gemPath.reset(); gemPath.moveTo(x, y - r); gemPath.lineTo(x - r * 0.78f, y - r * 0.45f); gemPath.lineTo(x, y - r * 0.1f); gemPath.close()
            cv.drawPath(gemPath, fill)
        }
    }

    private fun gemPos(i: Int): Pair<Float, Float> {
        val r = cw * 0.07f
        val x0 = width / 2f - (manaMax - 1) * r * 1.3f
        return Pair(x0 + i * r * 2.6f, height - ch * 0.85f - r * 2.4f)
    }

    /** The mana row just above the fan: gems bob, a new one drops in with a ring flash, spent ones shatter. */
    private fun drawMana(cv: Canvas) {
        if (manaMax <= 0) return
        val r = cw * 0.07f
        for (i in 0 until manaMax) {
            var (x, y) = gemPos(i)
            val full = i < mana
            y += sin(t * 2.2f + i * 0.8f) * 2f * dp
            val ga = t - gainAt
            var s = 1f
            if (full && i >= gainFrom && ga < 0.6f) {
                val k = ga / 0.6f
                y -= (1f - k) * (1f - k) * r * 3f
                s = 1f + 0.35f * sin(k * PI.toFloat())
                stroke.color = GEM; stroke.alpha = (200 * (1f - k)).toInt(); stroke.strokeWidth = 3f * dp
                cv.drawCircle(x, y, r * (1f + 2f * k), stroke)
            }
            gem(cv, x, y, r * s, full, 1f)
        }
    }
}
