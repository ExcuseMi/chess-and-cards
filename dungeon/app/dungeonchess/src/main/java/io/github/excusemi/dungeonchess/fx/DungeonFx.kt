package io.github.excusemi.dungeonchess.fx

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.CardType
import io.github.excusemi.dungeonchess.Ev
import io.github.excusemi.dungeonchess.FxSlots
import io.github.excusemi.dungeonchess.GameEvent
import io.github.excusemi.dungeonchess.GameFx
import io.github.excusemi.dungeonchess.str
import io.github.excusemi.dungeonchess.fx.sound.Sfx
import io.github.excusemi.dungeonchess.fx.sound.SoundEngine
import io.github.excusemi.evo.chesscore.PieceColor
import java.io.File

/** The game's effects: the fx components (cards, d20, banners, eval bar, graveyards, sounds) behind [GameFx]. */
class DungeonFx(private val context: Context) : GameFx {
    private lateinit var slots: FxSlots
    private val main = Handler(Looper.getMainLooper())
    // Integration (hand agent 2026-12-25): the Balatro hand fx/hand/HandView, same interface as HintHandView.
    private val hands = mutableMapOf<PieceColor, io.github.excusemi.dungeonchess.fx.hand.HandView>()
    private lateinit var bar: EvalBarView
    private var bar2: EvalBarView? = null
    private lateinit var banner: RiddleBanner
    private var banner2: RiddleBanner? = null
    private lateinit var dm: DungeonMasterView
    /** Two-sided screen: the Dungeon Master in Black's half (the one in [dm] is in White's). */
    private var dm2: DungeonMasterView? = null
    private var orb: DungeonMasterView.Orb? = null
    private fun banners(f: (RiddleBanner) -> Unit) { f(banner); banner2?.let(f) }
    private val graves = mutableMapOf<PieceColor, GraveyardView>()
    private var attacker: String? = null

    /** The painted table with the boss (0.6.2). */
    private var table: io.github.excusemi.dungeonchess.fx.table.TableView? = null
    private var bossView: io.github.excusemi.dungeonchess.fx.table.Sitter? = null
    /** For pictures: this face stays. */
    fun feel(m: String) { bossView?.feel(m, 0) }
    /** Which of two brothers plays now. */
    fun turn(n: Int) { bossView?.turn = n }
    private var feelings: io.github.excusemi.dungeonchess.fx.table.Feelings? = null
    private val wonder = Runnable { bossView?.feel("curious", 2400) }
    private val nod = Runnable { bossView?.feel("respect", 0) }
    /** The boss falls asleep before the screen goes out, and wakes with a start. */
    fun drowse(on: Boolean) { if (on) bossView?.sleep() else bossView?.wake() }

    /** The one moment per move ([Moments]). */
    var moments = Moments()
    private var busyDice = false; private var busyQ = false
    private fun busy() { moments.busy = busyDice || busyQ }
    /** What the Dungeon Master wanted to say while a move was still being judged. */
    private var held: (() -> Unit)? = null
    private val clock get() = android.os.SystemClock.uptimeMillis()

    private fun watchMove() {
        if (!moments.open) return
        if (moments.due(clock)) closeMove() else main.postDelayed({ watchMove() }, 40)
    }

    private fun closeMove() {
        val e = moments.close(clock)
        val spoke = e != null && lead(e)
        if (!spoke) held?.invoke()
        held = null
    }

    /** [e] is the moment: clip, banner and line together. True when the Dungeon Master spoke. */
    private fun lead(e: GameEvent): Boolean {
        Log.i("DungeonFx", "moment ${e.id}")
        val ids = Moments.sounds(e.id, e.data["by"] as? String)
        // Taking the first piece stays quiet: one small line, no clang.
        if (e.id == Ev.FIRST_BLOOD) { if (slots.you != null && slots.dm2 == null) say(e, context.getString(io.github.excusemi.dungeonchess.R.string.ann_first_blood), DungeonMasterView.Face.SPEAKING); return true }
        // A new piece has the whole screen ([PromotionView]), and its sound comes with the turning.
        if (e.data["shown"] != true) { SoundEngine.lead(ids); banner(e.id) }
        return master(e)
    }

    private fun banner(id: String) {
        val m = when (id) {
            Ev.EN_PASSANT -> SpecialMove.EN_PASSANT
            Ev.CASTLE_SHORT -> SpecialMove.CASTLE_SHORT
            Ev.CASTLE_LONG -> SpecialMove.CASTLE_LONG
            Ev.PROMOTION_QUEEN -> SpecialMove.PROMOTION
            Ev.UNDERPROMOTION, "underpromotion_knight", "underpromotion_rook", "underpromotion_bishop" -> SpecialMove.UNDERPROMOTION
            Ev.STALEMATE -> SpecialMove.STALEMATE
            Ev.SMOTHERED_MATE -> SpecialMove.SMOTHERED_MATE
            Ev.MATE_WITH_PAWN -> SpecialMove.MATE_WITH_PAWN
            Ev.DRAW_REPETITION -> SpecialMove.DRAW_REPETITION
            else -> null
        }
        if (m != null) banners { it.show(m) } else Announce.entries.firstOrNull { it.event == id }?.let { a -> banners { it.show(a) } }
    }

    override fun handView(side: PieceColor) = hands[side]
    /** On a phone the plate of what is said has another shape. */
    /** The height of a phone, mockup pixels; 0: the Evo. */
    var phone = 0
    /** A low screen: pages of one half, in a column. */
    var wide = false
    fun talkWide(wide: Int, flat: Boolean) { dm.wide = wide; dm.flat = flat; dm.centred() }
    /** Another level was chosen in the game: the boss of that level takes the chair. */
    fun sit() {
        val b = slots.boss(); if (table == null || slots.you == null || table?.boss === b) return
        listOfNotNull(table, bossView, torches).forEach { slots.background.removeView(it) }; seat(b)
        for ((c, h) in hands) if (c != slots.you) { h.edge = b.behind; h.requestLayout() }
    }
    private fun seat(b: io.github.excusemi.dungeonchess.fx.table.Boss) {
        table = io.github.excusemi.dungeonchess.fx.table.TableView(context, b).also { slots.background.addView(it, 0, FrameLayout.LayoutParams(-1, -1)) }
        bossView = io.github.excusemi.dungeonchess.fx.table.Sitter.of(context, b, table?.picture)?.also { slots.background.addView(it, 1, FrameLayout.LayoutParams(-1, -1)) }
        torches = io.github.excusemi.dungeonchess.fx.fire.Torches(context, b.picture, up = b.up).also { slots.background.addView(it, if (bossView == null) 1 else 2, FrameLayout.LayoutParams(-1, -1)) }
    }
    private var torches: io.github.excusemi.dungeonchess.fx.fire.Torches? = null
    /** Nothing at the far end moves: it is covered, or the screen is dark. */
    fun rest(on: Boolean) { torches?.rest = on; bossView?.rest = on }
    override fun attach(slots: FxSlots) {
        this.slots = slots
        seat(if (slots.you == null) io.github.excusemi.dungeonchess.fx.table.Boss.NOBODY else slots.boss())
        feelings = io.github.excusemi.dungeonchess.fx.table.Feelings { s -> s != null && slots.isBot(s) }
        fun gauge(c: PieceColor) = io.github.excusemi.dungeonchess.fx.ui21.Gauge(context, c == PieceColor.WHITE).apply { onStep = { n, first -> slots.barStep(c, n, first) } }
        bar2 = slots.evalBar2?.let { b -> b.removeAllViews(); gauge(PieceColor.BLACK).also { b.addView(it, FrameLayout.LayoutParams(-1, -1)) } }
        bar = if (slots.evalBar.tag == "gauge_you") gauge(slots.you ?: PieceColor.WHITE)
            else if (slots.evalBar.tag == "gauge_v") gauge(PieceColor.WHITE)
            else EvalBarView(context).apply { showNumber = !gaugeOnly }
        slots.evalBar.addView(bar, FrameLayout.LayoutParams(-1, -1))
        banner = RiddleBanner(context).apply { starts = slots.bannerStarts }
        slots.banner.addView(banner, FrameLayout.LayoutParams(-1, -1))
        // Single layout: the hooded portrait with his line. Two-sided: an orb in the middle, his line in each half.
        val split = slots.dm2 != null
        dm = DungeonMasterView(context, lineOnly = split || slots.dmOrb != null || slots.tray != null).apply {
            if (slots.tray != null) kitLine(split, narrow = !split) else if (!split && slots.dmOrb != null) lineSp = 32f
        }
        slots.dm.addView(dm, FrameLayout.LayoutParams(-1, -1))
        slots.dm2?.let { dm2 = DungeonMasterView(context, lineOnly = true).also { v -> if (slots.tray != null) v.kitLine(true); it.addView(v, FrameLayout.LayoutParams(-1, -1)) } }
        slots.dmOrb?.let { orb = DungeonMasterView.Orb(context).also { v -> it.addView(v, FrameLayout.LayoutParams(-1, -1)) } }
        slots.banner2?.let { banner2 = RiddleBanner(context).also { v -> it.addView(v, FrameLayout.LayoutParams(-1, -1)) } }
        for (c in PieceColor.entries) {
            val h = io.github.excusemi.dungeonchess.fx.hand.HandView(context).apply { demo = false; playable = false; jiggleOnTurn = false; logName = c.name.lowercase() }
            // v2.1: the mana row is its own panel; played cards land in the tray's card slot at its size.
            if (slots.manaRows.isNotEmpty()) h.drawManaRow = false
            if (slots.manaRow != null) {
                if (slots.you != null && c != slots.you) h.mini = true else if (slots.you != null) h.roomy = true
                h.drawManaRow = false
            }
            // Its own place on the table: there a card comes down, and there it lies.
            slots.places[c]?.let { slot ->
                h.dropZone = { slot.card().let { r -> val a = io.github.excusemi.dungeonchess.Look.toWindow(slot, r.left, r.top); val b = io.github.excusemi.dungeonchess.Look.toWindow(slot, r.right, r.bottom)
                    val p = io.github.excusemi.dungeonchess.Look.fromWindow(h, a.x, a.y); val q = io.github.excusemi.dungeonchess.Look.fromWindow(h, b.x, b.y); android.graphics.RectF(p.x, p.y, q.x, q.y).apply { sort() } } }
                h.playScale = { slot.card().width() / (h.cardWidth() * (if (h.mini) 1f else FACE)) }
                if (!h.mini) h.onHold = { near, waits, out -> slot.held(near, waits); slots.cardOut(c, out) }
            }
            slots.fires[c]?.let { f ->
                h.bowl = { val a = io.github.excusemi.dungeonchess.Look.toWindow(f, 0f, 0f); val b = io.github.excusemi.dungeonchess.Look.toWindow(f, f.width.toFloat(), f.height.toFloat())
                    val p = io.github.excusemi.dungeonchess.Look.fromWindow(h, a.x, a.y); val q = io.github.excusemi.dungeonchess.Look.fromWindow(h, b.x, b.y); android.graphics.RectF(p.x, p.y, q.x, q.y) }
                h.onBowl = { near, held, _, side -> f.hover(near, held, side) }
                h.bowlFront = f::front; h.bowlMouth = f::mouth; h.bowlFire = { f.originY }
                h.onBurnt = { f.calm(); burnt[c]?.let { r -> main.removeCallbacks(r); r.run() } }
                f.onSkip = { h.skipBurn() }
                h.onBurn = { kind -> burnAt = clock; slots.burn(c, io.github.excusemi.dungeonchess.CardType.entries[kind]).also { ok -> if (ok) f.feed() else { burnAt = 0; f.shake() } } }
            }
            if (slots.tray != null) { h.onInspect = { kind, can -> zoom(c, h, kind, can) }; h.onRaise = { kind, can -> raise(c, h, kind, can) }; h.onLower = { if (raisedOf == c) { raisedOf = null; slots.unlabel() } } }
            slots.paw?.takeIf { c != slots.you }?.let { p -> h.edge = slots.boss().behind; h.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> val w = p(); h.paw = io.github.excusemi.dungeonchess.Look.fromWindow(h, w.x, w.y) }
                h.onFan = { r -> slots.label(c, h, r, slots.herLine(), null) {} } }
            if (!h.mini) h.onOrder = { kinds -> slots.order(c, kinds.map { io.github.excusemi.dungeonchess.CardType.entries[it] }) }
            h.deckPoint = { cardFrom(c) }; slots.deck?.let { d -> h.deckCard = { d.cardW }; if (slots.you != null) h.deckLean = 50f }
            hands[c] = h
            (if (c == PieceColor.WHITE) slots.handWhite else slots.handBlack).addView(h, FrameLayout.LayoutParams(-1, -1))
            // Graveyard of [c]'s captured pieces.
            val g = GraveyardView(context, capturedWhite = c == PieceColor.WHITE)
            graves[c] = g
            (if (c == PieceColor.WHITE) slots.graveyardWhite else slots.graveyardBlack).addView(g, FrameLayout.LayoutParams(-1, -1))
        }
        SoundEngine.prewarm()
    }

    private fun sound(id: String) {
        // underpromotion_<kind> falls back to underpromotion when there is no sound of its own.
        if (id.startsWith("underpromotion_") && (Sfx.of(id) == null || !SoundEngine.soundSet.has(id))) { SoundEngine.event(Ev.UNDERPROMOTION); return }
        SoundEngine.event(id)
    }

    override fun onEvent(event: GameEvent) {
        Log.i("DungeonFx", event.toString())
        val id = event.id
        // The brother goes on: said after what there was to say about the last move.
        if (id == Ev.CATS_TURN) { (event.data["who"] as? Int)?.let { n -> banner.after(context.str("cats_turn", context.str("boss_" + slots.boss().halves[1 - n].id))) }; return }
        if (id.startsWith("lift_") || id in REAL) SoundEngine.release()
        bossView?.let { b ->
            feelings?.of(event)?.let { b.feel(it.mood, it.ms) }
            // A piece in your hand for long makes him curious; after a win of yours he shows respect.
            main.removeCallbacks(wonder)
            if (id.startsWith("lift_") && event.side == slots.you) main.postDelayed(wonder, 3000)
            if (id == Ev.GAME_START) main.removeCallbacks(nod)
            if (id == Ev.GAME_END && event.side != null && event.side == slots.you) main.postDelayed(nod, 3300)
        }
        when (id) {
            Ev.TURN_CHANGE -> { held = null; moments.begin(clock); main.postDelayed({ watchMove() }, 40) }
            "move_judged" -> { moments.judged(); return }
            Ev.QUESTION_OPEN -> { busyQ = true; busy() }
            "question_close", Ev.PLACE, Ev.GAME_END -> if (busyQ) { busyQ = false; busy() }
            Ev.GAME_START -> { moments = Moments(moments.every); held = null }
        }
        // Praise waits until the move is final and looked at; a warning, a question or a loss takes back what was said (V062).
        if (id == Ev.TURN_CHANGE) praise = null
        if (aboutCard && (id == Ev.TURN_CHANGE || id == Ev.BOT_MOVE_SHOWN)) { aboutCard = false; dm.clear(); dm2?.clear() }  // her card is done: its line does not come back
        if (id in SOBER) { praise = null; dm.clear(); dm2?.clear() }
        if (id == "move_settled" || id == "mistake_settled") { praise?.let { if (aboutMistake == (id == "mistake_settled")) it() }; praise = null; return }
        // The end and the guard's question stand alone.
        if (id in ALWAYS && id != Ev.GAME_START || id == Ev.CHECKMATE || id in MATES || id == Ev.BLUNDER_GUARD_FIRE || id == Ev.GAME_END) { moments.cancel(); held = null }
        // A stolen card comes from the place it had.
        if (id == "dragon_steal") event.side?.let { from -> val h = hands[from] ?: return@let; val to = hands[from.opposite] ?: return@let
            val w = dragonSpot?.let { PointF(it.centerX(), it.centerY()) } ?: io.github.excusemi.dungeonchess.Look.toWindow(h, h.width / 2f, h.height / 2f); val p = io.github.excusemi.dungeonchess.Look.fromWindow(to, w.x, w.y); stolen[from.opposite] = p; main.postDelayed({ stolen.remove(from.opposite) }, 1200) }
        if (id == "mana_full") event.side?.let { (slots.manaRows[it] ?: slots.manaRow?.takeIf { _ -> it == slots.you })?.glow() }
        // Nothing in the hand yet: the deck is shuffled all the same, and the first card is no start hand.
        if (id == "empty_hand") { event.side?.let { opened.add(it) }; if (slots.deals() > 0 && dealing == 0L) slots.deck?.let { d -> dealing = android.os.SystemClock.uptimeMillis(); d.post { d.shuffle() }; SoundEngine.playVaried(io.github.excusemi.dungeonchess.fx.sound.Sfx.DECK_SHUFFLE, 0.8f) }; return }
        if (id == Ev.CARD_DRAW && event.data["first"] != null) event.side?.let { read(it, event.data["card"] as String, event.data["first"] == 2) }
        if (id.startsWith("lift_") || id == Ev.CARD_PLAY || id == Ev.GAME_END) settle()
        if (id == "ambush_spring") event.side?.let { slots.lying[it]?.spring() }
        event.side?.let { s -> when {
            id == "march_gem" -> works(s, io.github.excusemi.dungeonchess.CardType.MARCHING_ORDERS, 1)
            id == "payday_gem" -> works(s, io.github.excusemi.dungeonchess.CardType.PAYDAY, (event.data["gems"] as? Int) ?: 1)
            id == "chest_open" -> works(s, io.github.excusemi.dungeonchess.CardType.TREASURE_CHEST, (event.data["gems"] as? Int) ?: 1)
            id == "shield_saved" || id == Ev.BLUNDER_GUARD_FIRE && event.data["shield"] == true -> works(s, io.github.excusemi.dungeonchess.CardType.SHIELD)
        } }
        when {
            id.startsWith("attack_") -> { attacker = id.removePrefix("attack_"); return }
            id.startsWith("capture_") && id.removePrefix("capture_") in KINDS -> {
                val victim = id.removePrefix("capture_")
                // The knock of wood on wood now; what there is to say about it is up to the moment.
                SoundEngine.capture(attacker ?: "pawn", victim)
                moments.offer(event.copy(data = event.data + ("by" to attacker)))
                val capturedWhite = event.side == PieceColor.BLACK
                graves[if (capturedWhite) PieceColor.WHITE else PieceColor.BLACK]?.add(Piece.valueOf(victim.uppercase()))
                return
            }
        }
        if (id == Ev.GAME_START) graves.values.forEach { it.clear() }
        // A fight says HIT or MISS itself: only the sound of the throw, no rhyme or banner beside it.
        if (event.data["fight"] == true) { sound(id); return }
        if (id in Moments.VERDICTS && !moments.open) {
            if (moments.late(clock)) lead(event) else Log.i("DungeonFx", "moment_dropped $id")
            return
        }
        if (moments.offer(if (attacker == null) event else event.copy(data = event.data + ("by" to attacker)))) {
            if (id == Ev.TURN_CHANGE) attacker = null
            // Missions, handouts and Maia's lines wait for the moment, and give way to its line.
            if (Moments.rank(id) == 0 && !SoundEngine.held) master(event)
            return
        }
        when (id) {
            // Played by the views themselves (cards, dice) or not sounds at all.
            Ev.CARD_PLAY, Ev.DECK_SHUFFLE, Ev.DEAL, Ev.CARD_DRAW, Ev.CARD_DRAW_RARE, Ev.CARD_DRAW_EPIC, Ev.HAND_FULL, Ev.CARD_SWAP,
            Ev.BLUNDER_GUARD_IGNORED, Ev.DICE_THROW, Ev.DICE_LAND, "hint_shown", "fight", "fight_hit", "fight_miss", "fight_cancel", Ev.GAME_END, Ev.GAME_REVIEW, "shield_saved", "opening", "book" -> {}
            Ev.CHECKMATE -> {} // checkmate_win / checkmate_lose follow
            // One end stinger: a special mate has its own, a loss against Maia keeps the sad one.
            in MATES -> { ownMate = event.side != null && !slots.isBot(event.side); if (ownMate) sound(id) }
            "checkmate_win", "checkmate_lose" -> { if (!ownMate) sound(id); ownMate = false }
            else -> if (!io.github.excusemi.dungeonchess.fx.sound.TableSounds.card(if (id == Ev.BLUNDER_GUARD_FIRE && event.data["shield"] == true) "shield_warn" else id)) sound(id)
        }
        // Back in a game that was on: nothing is said or shown a second time.
        if (SoundEngine.held) return
        banner(id)
        master(event)
    }

    /** The board or the app came back: what waited is thrown away, and it stays silent until somebody does something. */
    fun comeBack() { moments.cancel(); held = null; praise = null; SoundEngine.hold() }

    /** What the Rat King says about [e] in a game against him, dry and short; null: nothing, and never with two players (owner 12-27, "no cheesy lines"). */
    private fun react(e: GameEvent): String? {
        val me = slots.you ?: return null; if (slots.dm2 != null || e.side == null) return null
        return REACT[e.id]?.let { (if (e.side == me) "you_" else "me_") + it }?.takeIf { io.github.excusemi.dungeonchess.Texts.at(context, "react.$it") != null }
    }

    private var ownMate = false

    /** The Dungeon Master speaks: card handouts, missions and short reactions to a big moment. */
    private fun master(e: GameEvent): Boolean {
        val who = e.side?.let { context.getString(if (it == PieceColor.WHITE) io.github.excusemi.dungeonchess.R.string.white else io.github.excusemi.dungeonchess.R.string.black) } ?: ""
        val card = (e.data["card"] as? String)?.let { context.getString(context.resources.getIdentifier("card_$it", "string", context.packageName)) } ?: ""
        val t = io.github.excusemi.dungeonchess.Texts
        val parent = e.side != null && e.side == slots.parentSide
        t.clear()
        val line = when (e.id) {
            Ev.CARD_EARNED_FOUND -> t.pick(context, "dm.handout_found") ?: context.getString(io.github.excusemi.dungeonchess.R.string.dm_found, who, card)
            Ev.CARD_EARNED_MISSION -> t.pick(context, "dm.handout_mission") ?: context.getString(io.github.excusemi.dungeonchess.R.string.dm_mission, who, card)
            "card_earned_favour" -> t.pick(context, "dm.handout_favour") ?: context.getString(io.github.excusemi.dungeonchess.R.string.dm_favour, who, card)
            "card_earned_crit" -> t.pick(context, "dm.handout_crit")
            Ev.MISSION_SHOWN -> if (e.side != null && slots.secretMission(e.side)) null
                else if (slots.tray != null) context.getString(io.github.excusemi.dungeonchess.R.string.dm_mission_shown, who, "${e.data["title"]}".trimEnd('.'))
                else context.getString(io.github.excusemi.dungeonchess.R.string.dm_mission_shown, who, "${e.data["title"]}: ${"${e.data["text"]}".trimEnd('.')}")
            Ev.BOT_CARD_PLAY -> context.str("dm_bot_card", card.trimEnd('!'))
            Ev.GAME_REVIEW -> {
                val w = e.data["winner"] as? PieceColor
                val people = PieceColor.entries.filter { !slots.isBot(it) }
                when {
                    w == null -> t.pick(context, "review.dm_draw")
                    people.size == 1 -> t.pick(context, if (w == people[0]) "review.dm_win" else "review.dm_lose")
                    else -> t.pick(context, "review.dm_two", "side" to if (slots.isBot(w)) io.github.excusemi.dungeonchess.Boss.fill("{Boss}", context) else context.getString(if (w == PieceColor.WHITE) io.github.excusemi.dungeonchess.R.string.white else io.github.excusemi.dungeonchess.R.string.black))
                }
            }
            else -> react(e)?.let { t.pick(context, "react.$it") }
        } ?: return false
        val from = t.from
        val face = when (e.id) {
            Ev.BLUNDER, Ev.CAPTURE_SACRIFICE -> DungeonMasterView.Face.SURPRISED
            Ev.THREAT_FOUND_SELF, Ev.BRILLIANT, Ev.MISSION_DONE, Ev.CARD_EARNED_FOUND, Ev.CARD_EARNED_MISSION -> DungeonMasterView.Face.PLEASED
            "card_earned_favour", Ev.FUMBLE, Ev.TAKEBACK -> DungeonMasterView.Face.AMUSED
            else -> DungeonMasterView.Face.SPEAKING
        }
        // About a move: only when it is final, never for one that was tried or taken back.
        if (react(e) != null && e.id !in setOf(Ev.CRIT, Ev.FUMBLE, Ev.TAKEBACK)) { aboutMistake = e.id == Ev.BLUNDER; praise = { if (moments.maySpeak()) say(e, line, face, from) }; return true }
        val handout = e.id.startsWith("card_earned")
        if (e.id in ALWAYS) { say(e, line, face, from); return true }
        if (react(e) != null) { if (!moments.maySpeak()) return false; say(e, line, face, from); return true }
        if (moments.open) { held = { say(e, line, face, from) }; return false }
        if (moments.quiet(clock) && handout) return false
        say(e, line, face, from)
        return true
    }

    private var praise: (() -> Unit)? = null; private var aboutMistake = false; private var aboutCard = false

    private fun say(e: GameEvent, line: String, face: DungeonMasterView.Face, from: Pair<String, Int>? = null) {
        io.github.excusemi.dungeonchess.Tape.on?.say(e, from?.first, from?.second)
        aboutCard = e.id == Ev.BOT_CARD_PLAY
        // Two-sided: his line in the half of the player he addresses, or in both when he talks to everyone; the orb looks there.
        val d2 = dm2
        val all = d2 == null || e.side == null || e.id in TO_ALL
        when {
            all -> { dm.say(line, face); d2?.say(line, face) }
            e.side == PieceColor.WHITE -> dm.say(line, face)
            else -> d2.say(line, face)
        }
        orb?.look(if (all) null else slots.seat(e.side!!), 2500L + line.length * 40L, face)
    }

    /** Every card comes from the deck; without one on the table from the hands of the boss. A stolen one from the place it had. */
    private val stolen = HashMap<PieceColor, PointF>()
    /** The next card of [side] comes from [x], [y] in the window: it was chosen there. */
    fun comesFrom(side: PieceColor, x: Float, y: Float) { val h = hands[side] ?: return; val p = io.github.excusemi.dungeonchess.Look.fromWindow(h, x, y); stolen[side] = p; main.postDelayed({ if (stolen[side] === p) stolen.remove(side) }, 1200) }
    private fun cardFrom(side: PieceColor): PointF? {
        val h = hands[side] ?: return null; stolen[side]?.let { return it }
        val d = slots.deck; if (d != null && d.isShown) { val w = io.github.excusemi.dungeonchess.Look.toWindow(d, d.midX, d.midY); return io.github.excusemi.dungeonchess.Look.fromWindow(h, w.x, w.y) }
        val t = table ?: return null; val at = t.at(t.boss.hands); val w = io.github.excusemi.dungeonchess.Look.toWindow(t, at.x, at.y); val u = io.github.excusemi.dungeonchess.fx.ui21.U
        return h.paw?.let { PointF(it.x - u.px(150), it.y + u.px(110)) } ?: io.github.excusemi.dungeonchess.Look.fromWindow(h, w.x, w.y)
    }
    private val opened = HashSet<PieceColor>(); private var dealing = 0L
    /** The first cards of a game: the deck is shuffled, then they are dealt one by one, you first. A game that goes on: they lie there. */
    private fun open(side: PieceColor, h: io.github.excusemi.dungeonchess.fx.hand.HandView, n: Int) {
        if (!opened.add(side)) return
        val players = slots.deals(); if (players == 0) { h.lie = true; return }
        val d = slots.deck ?: return; val first = slots.you ?: PieceColor.WHITE
        val now = android.os.SystemClock.uptimeMillis()
        if (dealing == 0L) { dealing = now; d.post { d.shuffle() }; SoundEngine.playVaried(io.github.excusemi.dungeonchess.fx.sound.Sfx.DECK_SHUFFLE, 0.8f) }
        val late = (now - dealing) / 1000f; val o = if (players < 2 || side == first) 0 else 1
        h.opening = { i -> (io.github.excusemi.dungeonchess.fx.table.Deal.start(i, o, players) - late).coerceAtLeast(0f) }
    }
    /** The first card is read before it goes into the hand: large, with what it does. A tap or a lifted piece sends it there. */
    private fun read(side: PieceColor, card: String, long: Boolean) {
        val h = hands[side] ?: return; val kind = io.github.excusemi.dungeonchess.CardType.entries.first { it.id == card }.ordinal; if (SoundEngine.held || h.paw != null) return
        settle(); val n = readings; reader = side; slots.clear(side, true); main.postDelayed({ if (n == readings) settle() }, READ_LONG + 2500)
        h.present(kind) {
            if (n != readings) return@present
            Log.i("DungeonQA", "card_read $card")
            main.post { if (n == readings) slots.words(side, h, h.cardRect(kind), io.github.excusemi.dungeonchess.CardText.face(context, io.github.excusemi.dungeonchess.CardType.entries[kind], h.version(kind))) { if (n == readings) settle() } }
            main.postDelayed({ if (n == readings) settle() }, if (long) READ_LONG else READ)
        }
    }
    private var readings = 0
    private val READ = 1900L; private val READ_LONG = 4200L
    private var reader: PieceColor? = null
    private fun settle() { readings++; val c = reader ?: return; reader = null; hands[c]?.settle(); slots.unlabel(); slots.clear(c, false) }
    /** A tap while the first cards are dealt: all there at once. */
    fun skipDeal() { settle(); deal() }
    private fun deal() { if (dealing > 0 && android.os.SystemClock.uptimeMillis() - dealing < 4000) { dealing = 1; slots.deck?.still(); hands.values.forEach { it.skipDeal() } } }

    /** Maia's ghost hand, per side, and the card it is dragging (the drop then goes to the bot, not to [showHand]'s onPlay). */
    private val ghosts = HashMap<PieceColor, BotInput>()
    private val botDrop = HashMap<PieceColor, (Boolean) -> Unit>()
    var botSpeed = 1f

    private fun ghost(side: PieceColor) = ghosts.getOrPut(side) {
        BotInput(context, slots.stage, if (side == PieceColor.WHITE) 0xFFE8E0D0.toInt() else 0xFF6E6878.toInt(), botSpeed)
    }

    override fun botPlayCard(side: PieceColor, card: CardType, done: (Boolean) -> Unit) {
        val h = hands[side]
        val at = h?.cardPoint(card.ordinal)
        if (h == null || at == null || h.width == 0) { done(true); return }
        val g = ghost(side)
        val wasPlayable = h.playable
        h.playable = true; h.byBot = true
        var finished = false
        val finish = { ok: Boolean -> if (!finished) { finished = true; botDrop.remove(side); h.playable = wasPlayable; h.byBot = false; done(ok) } }
        botDrop[side] = { ok -> finish(ok) }
        // From under the paw: no hand has to fetch it.
        if (h.paw != null) { main.postDelayed({ if (!h.playKind(card.ordinal)) finish(false) }, 300); return }
        val cardW = g.toWindow(h, at.x, at.y)
        val dropW = g.toWindow(h, h.dropPoint().x, h.dropPoint().y)
        g.dragCard(PointF(cardW.x, cardW.y - h.height * 0.6f), cardW, dropW) { main.postDelayed({ finish(false) }, 1500) }
    }

    override fun botPoint(side: PieceColor, square: String) {
        val p = slots.squarePoint?.invoke(square) ?: return
        ghost(side).point(p)
    }

    private var raisedOf: PieceColor? = null
    /** The touched card stands up; its label says what it does, or why not now, with the key to play it. */
    private fun raise(side: PieceColor, h: io.github.excusemi.dungeonchess.fx.hand.HandView, kind: Int, can: Boolean) {
        if (slots.tray?.rolling == true) { h.lower(); return }
        val card = io.github.excusemi.dungeonchess.CardType.entries[kind]; val hers = h.mini
        val key = if (hers) "bot_face_" + card.id else "card_face_" + card.id
        val said = if (hers) context.str(key) else io.github.excusemi.dungeonchess.CardText.face(context, card, h.version(kind))
        val text = if (hers && context.resources.getIdentifier(key, "string", context.packageName) == 0) slots.cardHelp(card, true, 1) else if (can && h.version(kind) == 1 && card == io.github.excusemi.dungeonchess.CardType.DOUBLE_OR_NOTHING && h.mana == 1) context.str("card_face_double_one") else if (hers || can) said else slots.whyNot(side, card).ifBlank { said }
        val lack = h.price(kind) - h.mana
        if (!hers && lack > 0) (slots.manaRows[side] ?: slots.manaRow)?.lacks(lack)
        slots.label(side, h, h.cardRect(kind), text, if (can && !hers) ({ h.lower(); h.playKind(kind); Unit }) else null) { if (raisedOf == side) { raisedOf = null; h.lower() } }
        raisedOf = side
        SoundEngine.playVaried(Sfx.CARD_HOVER)
        Log.i("DungeonQA", "raised ${card.id} can=$can")
    }

    /** v2.1: the tapped card at full size over the table, with SPEEL (v21_1b). */
    private fun zoom(side: PieceColor, h: io.github.excusemi.dungeonchess.fx.hand.HandView, kind: Int, can: Boolean) {
        if (slots.tray?.rolling == true) return
        bossView?.feel("curious", 2200)
        val half = slots.dm2 != null || wide; val card = io.github.excusemi.dungeonchess.CardType.entries[kind]
        val key = card.id
        val hers = h.mini
        val title = if (hers) context.str("maia_has_card") else ""
        var z: android.view.View? = null
        val close = { (z?.parent as? android.view.ViewGroup)?.removeView(z); Unit }
        z = io.github.excusemi.dungeonchess.fx.ui21.Zoom(context, title, h.large(kind, !half), h.mana, h.manaMax, can, context.str("zoom_play"), slots.cardHelp(card, hers, h.version(kind)), if (hers) "" else slots.cardLines(side, card), half, if (hers) null else slots.fireKey(side, card), h.price(kind),
            onPlay = if (hers) null else ({ close(); h.playKind(kind) }), onBurn = { close(); h.burnKind(kind) }, onClose = close, phone = phone)
        // Upright for who tapped it.
        z = io.github.excusemi.dungeonchess.RotateLayout(context, slots.seat(side)).apply { addView(z, FrameLayout.LayoutParams(-1, -1)) }
        // Two players: over the own half only, the other one can go on reading.
        val u = io.github.excusemi.dungeonchess.fx.ui21.U
        if (wide) io.github.excusemi.dungeonchess.fx.table.Cover.over(slots.stage, z) { close() } else slots.stage.addView(z, FrameLayout.LayoutParams(-1, if (half) u.ipx(700) else -1, if (side == PieceColor.WHITE) android.view.Gravity.BOTTOM else android.view.Gravity.TOP))
        slots.opened(z) { close() }
        SoundEngine.playVaried(Sfx.CARD_HOVER)
        Log.i("DungeonQA", "zoom $key can=$can")
    }

    /** The dragon over [victim]'s cards ([DragonView]): [at] >= 0 stops there by itself, else the player of [by] picks. */
    fun dragon(by: PieceColor, victim: PieceColor, cards: List<CardType>, at: Int, steal: Boolean, onPick: (Int) -> Unit): android.view.View? {
        val h = hands[victim] ?: return null; val two = slots.dm2 != null; val kinds = cards.map { it.ordinal }
        val u = io.github.excusemi.dungeonchess.fx.ui21.U
        // Two players: what the other holds stays secret, only backs; the burnt one is seen. Maia's lie open, large in the middle, for this moment only.
        val hidden = two && by != victim
        val art = kinds.map { if (hidden) h.cardBack(u.ipx(330)) else h.card(it, u.ipx(330)) }
        lateinit var v: android.view.View
        val u1 = io.github.excusemi.dungeonchess.fx.ui21.U.u
        val rects = if (two) emptyList() else (h.paw?.let { p -> kinds.map { android.graphics.RectF(p.x - 25 * u1, p.y - 25 * u1, p.x + 25 * u1, p.y + 50 * u1) } } ?: h.rects(kinds)).map { r -> val a = io.github.excusemi.dungeonchess.Look.toWindow(h, r.left, r.top); val b = io.github.excusemi.dungeonchess.Look.toWindow(h, r.right, r.bottom)
            val p = io.github.excusemi.dungeonchess.Look.fromWindow(slots.stage, a.x, a.y); val q = io.github.excusemi.dungeonchess.Look.fromWindow(slots.stage, b.x, b.y); android.graphics.RectF(p.x, p.y, q.x, q.y) }
        var shown: io.github.excusemi.dungeonchess.fx.table.DragonView? = null
        val d = io.github.excusemi.dungeonchess.fx.table.DragonView(context, art, rects.takeIf { it.size == cards.size } ?: emptyList(), context.str(if (steal) "msg_choose_steal" else "msg_choose_burn"), context.str(if (steal) "tap_again_steal" else "tap_again_burn"), at, h.paw?.let { h.cardBack(u.ipx(330)) }) { i ->
            h.away = false
            if (h.paw == null) onPick(i) else {
                // It burns, or flies off, from where it lies open; the others slide back under the paw.
                val r = shown!!.place(i); val a = io.github.excusemi.dungeonchess.Look.toWindow(shown!!, r.left, r.top); val b = io.github.excusemi.dungeonchess.Look.toWindow(shown!!, r.right, r.bottom)
                dragonSpot = android.graphics.RectF(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)); shown!!.leave(i); onPick(i); dragonSpot = null
                if (v.parent == null) { slots.stage.addView(v, FrameLayout.LayoutParams(-1, -1)); main.postDelayed({ (v.parent as? android.view.ViewGroup)?.removeView(v) }, 420) }
            }
        }
        shown = d
        // Nothing twice: the row itself and the score bar are away meanwhile.
        d.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: android.view.View) { slots.evalBar.alpha = 0f; if (rects.isNotEmpty() && h.paw == null) h.away = true }
            override fun onViewDetachedFromWindow(x: android.view.View) { slots.evalBar.alpha = 1f; h.away = false }
        })
        v = if (slots.seat(by) != 0) io.github.excusemi.dungeonchess.RotateLayout(context, slots.seat(by)).apply { addView(d, FrameLayout.LayoutParams(-1, -1)) } else d
        slots.stage.addView(v, FrameLayout.LayoutParams(-1, -1))
        Log.i("DungeonFx", "dragon ${victim.name.lowercase()} at=$at ${cards.joinToString(",") { it.id }}")
        main.postDelayed({ if (d.isAttachedToWindow) Log.i("DungeonQA", "dragon " + d.points().joinToString(" ") { (x, y) -> io.github.excusemi.dungeonchess.Look.toWindow(d, x, y).let { "${it.x.toInt()},${it.y.toInt()}" } }) }, 1100)
        return v
    }

    override fun dragonPick(by: PieceColor, victim: PieceColor, cards: List<CardType>, at: Int, done: () -> Unit) {
        if (at < 0) { done(); return }
        // After the words of the throw.
        fun go() {
            if (throwing != null || duel != null || slots.menuOpen()) { main.postDelayed({ go() }, 120); return }
            var v: android.view.View? = null
            v = dragon(by, victim, cards, at, false) { v?.let { x -> x.animate().alpha(0f).setStartDelay(if (hands[victim]?.paw != null) 380 else 0).setDuration(250).withEndAction { (x.parent as? android.view.ViewGroup)?.removeView(x) }.start() }; done() }
            if (v == null) done()
        }
        main.post { go() }
    }

    private val qaKeys = HashMap<PieceColor, String>()

    /** QA/demo only: the next d20 results, in order. */
    val forcedRolls = ArrayDeque<Int>()
    private var burnAt = 0L
    /** The gem of a burnt card, until the fire gives it. */
    private val burnt = HashMap<PieceColor, Runnable>()
    private val rowNow = HashMap<PieceColor, Pair<Int, Int>>()
    override fun burnCard(side: PieceColor, card: CardType) { burnAt = clock; hands[side]?.burnHere(card.ordinal, spot(side)) }
    /** Where the dragon's chosen card lies in [side]'s hand view. */
    private fun spot(side: PieceColor): android.graphics.RectF? { val h = hands[side]?.takeIf { it.paw != null } ?: return null; val r = dragonSpot ?: return null
        val a = io.github.excusemi.dungeonchess.Look.fromWindow(h, r.left, r.top); val b = io.github.excusemi.dungeonchess.Look.fromWindow(h, r.right, r.bottom); return android.graphics.RectF(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)) }
    private var dragonSpot: android.graphics.RectF? = null
    override fun nextRoll() = forcedRolls.removeFirstOrNull()

    override fun versions(side: PieceColor, of: Map<CardType, Int>) { hands[side]?.versions = of.mapKeys { it.key.ordinal } }

    override fun showHand(side: PieceColor, cards: List<CardType>, playable: Boolean, mana: Int, manaMax: Int, blocked: Set<CardType>, onPlay: (Int) -> Boolean) {
        val h = hands[side] ?: return
        // Grey is judged on her own turn and stays until the next one: it must not blink with every move.
        if (playable) h.blocked = blocked.mapTo(HashSet()) { it.ordinal }
        if (manaMax > 0) h.pouch = manaMax
        h.manaMax = manaMax; h.mana = mana
        val row = slots.manaRows[side] ?: slots.manaRow?.takeIf { side == slots.you }
        rowNow[side] = mana to manaMax
        // The gem of a burnt card leaves the fire when the card is gone.
        val hold = burnAt + 1900 - clock
        if (row != null && hold > 0 && mana > row.mana) {
            burnt[side]?.let { main.removeCallbacks(it) }
            Runnable { burnt.remove(side); slots.fires[side]?.let { f -> val w = io.github.excusemi.dungeonchess.Look.toWindow(f, f.width / 2f, f.originY); row.source = io.github.excusemi.dungeonchess.Look.fromWindow(row, w.x, w.y) }; rowNow[side]?.let { (m, x) -> row.set(m, x) } }.let { r -> burnt[side] = r; main.postDelayed(r, hold) }
        }
        else row?.set(mana, manaMax)
        h.playable = playable || botDrop.containsKey(side)
        h.canPlay = { kind ->
            val bot = botDrop[side]
            if (bot != null) { bot(true); true }
            else {
                val i = cards.indexOfFirst { it.ordinal == kind }
                i >= 0 && onPlay(i)
            }
        }
        // A grey card says why: the game knows.
        h.onRefused = { kind -> cards.indexOfFirst { it.ordinal == kind }.let { i -> if (i >= 0) onPlay(i) } }
        if (cards.isNotEmpty()) open(side, h, cards.size)
        h.sync(cards.map { it.ordinal })
        // For the QA driver: card centres in window pixels, logged when the hand changes.
        val key = "$side$cards$mana"
        if (qaKeys[side] != key) {
            qaKeys[side] = key
            fun tell(left: Int) { main.postDelayed({
                // Cards that are still on their way from the deck have no place yet.
                if (qaKeys[side] != key) return@postDelayed
                if (left > 0 && cards.any { h.cardPoint(it.ordinal) == null }) { tell(left - 1); return@postDelayed }
                android.util.Log.i("DungeonQA", "hand ${side.name.lowercase()} mana=$mana " + cards.mapNotNull { c -> h.cardPoint(c.ordinal)?.let { p -> val w = io.github.excusemi.dungeonchess.Look.toWindow(h, p.x, p.y); "${c.id}@${w.x.toInt()},${w.y.toInt()}" } }.joinToString(";"))
            }, 1500) }
            tell(4)
        }
    }

    /** The throw that is on, and whether nobody waits for it any more ([hurryDice]). */
    private var throwing: io.github.excusemi.dungeonchess.fx.dice.DiceStage? = null
    private var hurry = false
    private var t0: io.github.excusemi.dungeonchess.Throw? = null

    private var duel: io.github.excusemi.dungeonchess.fx.dice.DuelStage? = null
    override fun hurryDice() { hurry = true; throwing?.let { if (it.die.resting) it.die.autoThrow() } }

    /** Goes up when a throw is called off, so one that waits for the menu does not come any more. */
    private var called = 0
    override fun cancelDice() {
        called++
        duel?.let { if (it.open) it.leave() }
        throwing?.let { st -> if (st.die.resting) { if (!st.fights && t0?.forced == null) st.die.forceNext?.let(forcedRolls::addFirst); st.die.onResult = null; st.leave() } }
    }

    private var cardsShown = 0
    private val BIG_MS = 2800L

    override fun showCard(side: PieceColor, card: CardType, onShown: () -> Unit) = lay(side, card) { gone -> onShown(); main.postDelayed(gone, if (slots.isBot(side)) 1800 else 1400) }

    override fun cardWorks(side: PieceColor, card: CardType) {
        val tray = slots.tray ?: return; val h = hands[side] ?: return
        if (tray.rolling) return
        val n = ++cardsShown; tray.rolling = true
        val v = if (tray.small) smallCard(h, side, card.ordinal, tray) else stillCard(h, card.ordinal, tray)
        Log.i("DungeonFx", "card_works ${side.name.lowercase()} card=${card.id}")
        main.postDelayed({ (v.parent as? android.view.ViewGroup)?.removeView(v); if (n == cardsShown) tray.rolling = false }, WORKS_MS)
    }
    private val WORKS_MS = 3000L

    /** [side]'s played [card] comes down on the table and lies there until the given function is called. */
    private fun lay(side: PieceColor, card: CardType, onShown: (gone: () -> Unit) -> Unit) {
        val tray = slots.tray
        val h = hands[side]
        if (tray == null || h == null) { main.post { onShown {} }; return }
        busyDice = true; busy()
        val n = ++cardsShown
        tray.rolling = true
        var still: android.view.View? = null
        if (!tray.small) h.takeOver = { kind -> h.takeOver = null; still = stillCard(h, kind, tray); true }
        val from = android.os.SystemClock.uptimeMillis()
        fun begin() {
            if (h.showing && !tray.small && android.os.SystemClock.uptimeMillis() - from < 4000) { main.postDelayed({ begin() }, 40); return }
            h.takeOver = null
            val v = still ?: if (tray.small) smallCard(h, side, card.ordinal, tray) else stillCard(h, card.ordinal, tray)
            Log.i("DungeonFx", "card_shown ${side.name.lowercase()} card=${card.id}")
            fun go() {
                busyDice = false; busy()
                onShown {
                    (v.parent as? android.view.ViewGroup)?.removeView(v)
                    if (n == cardsShown) tray.rolling = false
                }
            }
            // Large only the first time that somebody sees it; after that it lies on the table and the boss says in one line what it does.
            if (slots.you != null && slots.isBot(side)) { if (firstSeen(card)) bigCard(h, card) { go() } else main.postDelayed({ go() }, 700) } else go()
        }
        main.post { begin() }
    }

    private fun firstSeen(card: CardType): Boolean { val p = context.getSharedPreferences("cards_seen", Context.MODE_PRIVATE); val new = !p.getBoolean(card.id, false); if (new) p.edit().putBoolean(card.id, true).apply(); return new }

    /** Maia's card, big in the middle with what it does, long enough to read; a tap goes on. */
    private fun bigCard(h: io.github.excusemi.dungeonchess.fx.hand.HandView, card: CardType, then: () -> Unit) {
        var done = false
        val b = io.github.excusemi.dungeonchess.fx.ui21.BigCard(context, h.large(card.ordinal, !io.github.excusemi.dungeonchess.Look.low(context)), slots.cardHelp(card, true, 1), !card.battle)
        // The die's dark table is a picture of the screen: the card is gone before that is taken.
        val go = { if (!done) { done = true; b.animate().alpha(0f).setDuration(160).withEndAction { (b.parent as? android.view.ViewGroup)?.removeView(b); main.post(then) }.start() } }
        b.setOnClickListener { go() }
        slots.stage.addView(b, FrameLayout.LayoutParams(-1, -1))
        Log.i("DungeonQA", "maia_card ${card.id}")
        // Not under the menu: it is there when that closes.
        fun wait(ms: Long) { main.postDelayed({ if (slots.menuOpen()) wait(600) else go() }, ms) }
        wait((BIG_MS * botSpeed.coerceAtLeast(0.8f)).toLong())
    }

    /** The card lands, then the die takes the whole screen; both go when the result has been read. */
    override fun showDice(side: PieceColor, auto: Boolean, t: io.github.excusemi.dungeonchess.Throw, onResult: (Int) -> Unit) {
        hurry = false
        if (t.card == null) throwNow(side, auto, t, onResult) {} else lay(side, t.card) { gone ->
            // Two players: the hand's own card is still in the air; the table goes dark when it has landed.
            val from = clock
            fun go() { if (hands[side]?.showing == true && clock - from < 1500) main.postDelayed({ go() }, 40) else throwNow(side, auto, t, onResult, gone) }
            go()
        }
    }

    /** Two players: the played card on the place of who played it, turned to him. */
    private fun smallCard(h: io.github.excusemi.dungeonchess.fx.hand.HandView, side: PieceColor, kind: Int, tray: io.github.excusemi.dungeonchess.fx.ui21.Tray): android.view.View {
        val u = io.github.excusemi.dungeonchess.fx.ui21.U.u
        val v = object : android.view.View(context) {
            val face = h.face(kind); val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: android.graphics.Canvas) = c.drawBitmap(face, android.graphics.Rect(33, 33, face.width - 33, face.height - 33), android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), p)
        }.apply { rotation = slots.seat(side).toFloat() }
        // On the place of the card itself, wherever that is.
        val slot = slots.places[side]; val r = slot?.card() ?: android.graphics.RectF(0f, 0f, 164 * u, 246 * u)
        val m = slot?.let { io.github.excusemi.dungeonchess.Look.toWindow(it, r.centerX(), r.centerY()) }?.let { io.github.excusemi.dungeonchess.Look.fromWindow(tray.floor, it.x, it.y) }
        tray.floor.addView(v, FrameLayout.LayoutParams(r.width().toInt(), r.height().toInt()).apply { if (m == null) gravity = android.view.Gravity.CENTER else { leftMargin = (m.x - r.width() / 2).toInt(); topMargin = (m.y - r.height() / 2).toInt() } })
        return v
    }

    /** The played card lying in the tray's slot while its die rolls, exactly where [h] put it down. */
    private fun stillCard(h: io.github.excusemi.dungeonchess.fx.hand.HandView, kind: Int, tray: io.github.excusemi.dungeonchess.fx.ui21.Tray): android.view.View {
        val u = io.github.excusemi.dungeonchess.fx.ui21.U.u
        val w = io.github.excusemi.dungeonchess.Look.toWindow(slots.cardSlot!!, 30 * u, 30 * u)
        val at = io.github.excusemi.dungeonchess.Look.fromWindow(tray.floor, w.x, w.y)
        val v = object : android.view.View(context) {
            val face = h.face(kind)
            val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: android.graphics.Canvas) =
                c.drawBitmap(face, android.graphics.Rect(33, 33, face.width - 33, face.height - 33), android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), p)
        }
        tray.floor.addView(v, FrameLayout.LayoutParams((190 * u).toInt(), (285 * u).toInt()).apply {
            leftMargin = at.x.toInt(); topMargin = at.y.toInt()
        })
        return v
    }

    override fun showDuel(d: io.github.excusemi.dungeonchess.DuelThrow, done: () -> Unit) {
        busyDice = true; busy(); val call = called
        if (slots.menuOpen()) { main.postDelayed({ if (call != called) { busyDice = false; busy() } else showDuel(d, done) }, 200); return }
        fun m(x: io.github.excusemi.dungeonchess.Msg) = io.github.excusemi.dungeonchess.MsgText.of(context, x)
        val turned = slots.seat(PieceColor.WHITE) != slots.seat(PieceColor.BLACK) && slots.you == null
        // One player at the bottom; of two, whoever reads the screen the usual way up.
        val near = d.sides.indexOf(slots.you ?: PieceColor.entries.firstOrNull { slots.seat(it) == 0 } ?: PieceColor.WHITE)
        val st = io.github.excusemi.dungeonchess.fx.dice.DuelStage(context, slots.stage.parent as android.view.ViewGroup, (context as? android.app.Activity)?.window, table?.boss.takeIf { !wide }, d, near, turned,
            { i -> m(io.github.excusemi.dungeonchess.Msg(if (d.auto[i]) "throw_bot" else "throw_your_die")) }, { i -> m(d.outcome(d.sides[i])) })
        duel = st
        st.onGone = { if (duel === st) { duel = null; busyDice = false; busy() } }
        st.onTurn = { i ->
            val die = st.dice[i]; val who = d.sides[i].name.lowercase()
            main.postDelayed({ val p = io.github.excusemi.dungeonchess.Look.toWindow(die, die.diePoint().x, die.diePoint().y); Log.i("DungeonQA", "dice $who duel @${p.x.toInt()},${p.y.toInt()}") }, 250)
            if (d.auto[i]) main.postDelayed({ if (duel === st && die.resting) die.autoThrow() }, (1100 * botSpeed).toLong())
            else if (slots.rolls(d.sides[i])) die.throwItself(if (i == 0) SELF_FIGHT_MS else SELF_NEXT_MS)
        }
        st.onOver = { busyDice = false; busy(); done() }
        slots.stage.addView(st, FrameLayout.LayoutParams(-1, -1))
        Log.i("DungeonFx", "dice_shown duel")
    }

    private fun throwNow(side: PieceColor, auto: Boolean, t: io.github.excusemi.dungeonchess.Throw, onResult: (Int) -> Unit, gone: () -> Unit) {
        busyDice = true; busy()
        val call = called
        if (slots.menuOpen()) { main.postDelayed({ if (call != called) { busyDice = false; busy(); gone() } else throwNow(side, auto, t, onResult, gone) }, 200); return }
        fun m(x: io.github.excusemi.dungeonchess.Msg) = io.github.excusemi.dungeonchess.MsgText.of(context, x)
        // One player: Maia throws from the other end, readable for the person.
        val far = auto && slots.you != null
        val root = slots.stage.parent as android.view.ViewGroup
        val st = io.github.excusemi.dungeonchess.fx.dice.DiceStage(context, root, (context as? android.app.Activity)?.window, slots.seat(side), table?.boss.takeIf { !wide }, (listOf(t.line) + t.extra).joinToString("\n") { m(it) }, far, t.fight, slots.seat(PieceColor.WHITE) != slots.seat(PieceColor.BLACK), t.odds.map { (r, x) -> r to m(x) }, t.rolls.size.coerceAtLeast(1))
        throwing = st; t0 = t
        val die = st.die
        // A fight's numbers were fixed by the game.
        if (t.fight != null) { die.forceNext = t.fight.rolls[0]; die.second?.forceNext = t.fight.rolls.getOrNull(1); die.second?.shakeTarget = st }
        else { die.forceNext = t.rolls.firstOrNull() ?: forcedRolls.removeFirstOrNull(); for ((i, d) in die.others.withIndex()) { d.forceNext = t.rolls.getOrNull(i + 1); d.shakeTarget = st } }
        die.shakeTarget = st
        st.onGone = { if (throwing === st) { throwing = null; busyDice = false; busy() }; gone() }
        slots.stage.addView(st, FrameLayout.LayoutParams(-1, -1))
        Log.i("DungeonFx", "dice_shown ${side.name.lowercase()} ${t.line.key}")
        main.postDelayed({
            val p = io.github.excusemi.dungeonchess.Look.toWindow(die, die.diePoint().x, die.diePoint().y)
            Log.i("DungeonQA", "dice ${side.name.lowercase()} ${t.line.key} @${p.x.toInt()},${p.y.toInt()}")
            if (hurry && die.resting) die.autoThrow()
        }, 250)
        var done = false
        var thrownAt = 0L
        die.onThrow = { thrownAt = clock; t.thrown() }
        die.onResult = { r ->
            if (!done) {
                done = true
                // The card works now, the words stay until about 4 seconds after the throw.
                st.land(r, m(t.outcome(r)), (3900 - (clock - thrownAt)).coerceIn(1500, 2200))
                val w = io.github.excusemi.dungeonchess.Look.toWindow(die, die.diePoint().x, die.diePoint().y)
                Log.i("DungeonQA", "die_rest $r @${w.x.toInt()},${w.y.toInt()} after ${clock - thrownAt}")
                busyDice = false; busy()
                onResult(r)
            }
        }
        // Set to roll by itself: after the line could be read; a finger may still be first.
        if (!auto && slots.rolls(side)) die.throwItself(if (t.fight != null) SELF_FIGHT_MS else SELF_MS)
        // Maia throws with its ghost hand through the same touch handling; autoThrow only if that fails.
        if (auto) main.postDelayed({
            val g = ghost(side)
            val p = g.toWindow(die, die.diePoint().x, die.diePoint().y)
            val u = if (die.width > 0) g.toWindow(die, die.diePoint().x, if (far) 0f else die.height.toFloat()) else p
            g.throwDie(u, p, die.width.toFloat(), die.width.toFloat()) {
                main.postDelayed({ if (!done && die.resting) die.autoThrow() }, 1500)
            }
        }, ((if (t.fight != null) 1900 else 700) * botSpeed).toLong())
    }

    var gaugeOnly = false
        set(v) { field = v; if (::bar.isInitialized) bar.showNumber = !v }

    override fun say(line: String, side: PieceColor?) {
        val from = io.github.excusemi.dungeonchess.Texts.from
        main.post { say(GameEvent("first_adventure_beat", side), line, DungeonMasterView.Face.SPEAKING, from) }
    }

    /** That line has been read. */
    fun unsay(line: String) { dm.unsay(line); dm2?.unsay(line) }

    /** A card on the table does something: it shakes, and its gems come from there. */
    private fun works(side: PieceColor, card: io.github.excusemi.dungeonchess.CardType, gems: Int = 0) {
        val v = slots.lying[side] ?: return; if (SoundEngine.held) return
        val row = slots.manaRows[side] ?: slots.manaRow?.takeIf { side == slots.you }
        if (gems > 0 && row != null) v.at(card)?.let { p -> val w = io.github.excusemi.dungeonchess.Look.toWindow(v, p.x, p.y); row.source = io.github.excusemi.dungeonchess.Look.fromWindow(row, w.x, w.y); row.sourceWait = io.github.excusemi.dungeonchess.fx.table.LyingRow.GEM_AT.toLong() }
        v.work(card, gems)
    }

    override fun jiggle(side: PieceColor) { main.post { hands[side]?.jiggle() } }

    override fun showEval(white: Float?) {
        for (b in listOfNotNull(bar, bar2)) { b.visibility = if (white == null) android.view.View.INVISIBLE else android.view.View.VISIBLE
            if (white != null && kotlin.math.abs(white - b.score) > 0.001f) b.setScore(white) }
    }

    override fun release() {
        ghosts.values.forEach { it.stop() }
        main.removeCallbacksAndMessages(null)
        SoundEngine.leave()
    }

    private companion object {
        /** A die that rolls by itself waits so long: for the line; for a fight, which can still be called off; for the second die of a Duel. */
        const val SELF_MS = 1300L; const val SELF_FIGHT_MS = 2000L; const val SELF_NEXT_MS = 900L
        /** The card itself within a face with its padding. */
        val FACE = io.github.excusemi.dungeonchess.fx.hand.CardFaces.let { it.BODY_W / (it.BODY_W + 2f * it.PAD) }
        val KINDS = setOf("pawn", "knight", "bishop", "rook", "queen", "king")
        /** Moments outside the budget: the start and the end of the game. */
        val MATES = setOf(Ev.SMOTHERED_MATE, Ev.MATE_WITH_PAWN, Ev.MATE_WITH_KNIGHT, Ev.BACK_RANK_MATE)
        val ALWAYS = setOf(Ev.GAME_START, "checkmate_win", "checkmate_lose", Ev.CHECKMATE, Ev.STALEMATE, Ev.DRAW_REPETITION, Ev.DRAW_50, Ev.DRAW_MATERIAL, Ev.DRAW_AGREED, Ev.GAME_REVIEW, Ev.SMOTHERED_MATE, Ev.MATE_WITH_PAWN)
        /** Lines for everybody (two-sided screen: both halves). */
        val TO_ALL = setOf(Ev.GAME_START, "checkmate_win", "checkmate_lose", Ev.STALEMATE, Ev.DRAW_REPETITION, Ev.DRAW_50, Ev.DRAW_MATERIAL, Ev.DRAW_AGREED, Ev.GAME_REVIEW, "fog_lifts")
        /** What a player or Maia really does: the sounds start again. */
        val REAL = setOf(Ev.PLACE, Ev.TURN_CHANGE, Ev.BOT_MOVE_SHOWN, Ev.BOT_MOVE_DONE, Ev.CARD_PLAY, Ev.DICE_THROW, Ev.GAME_END)
        /** What he may react to, and the lines for it in the texts ("react.you_..." and "react.me_..."). */
        val REACT = mapOf("capture_queen" to "capture_queen", "capture_rook" to "capture_rook", "capture_knight" to "capture_knight", Ev.CHECK to "check", Ev.DOUBLE_CHECK to "double_check", Ev.PROMOTION_QUEEN to "promotion_queen", Ev.EN_PASSANT to "en_passant",
            Ev.CASTLE_SHORT to "castle", Ev.CASTLE_LONG to "castle", Ev.COMEBACK to "comeback", Ev.THREAT_FOUND_SELF to "good", Ev.BRILLIANT to "good", "fox_found" to "good", Ev.BLUNDER to "blunder", Ev.CRIT to "crit", Ev.FUMBLE to "fumble", Ev.TAKEBACK to "takeback")
        /** After these no older line stays: the moment has changed. */
        val SOBER = setOf(Ev.BLUNDER_GUARD_FIRE, "ball_look", "ball_answer", Ev.QUESTION_OPEN, Ev.EVAL_BIG_DROP, Ev.EVAL_SOFT_DROP, Ev.BLUNDER, Ev.ILLEGAL_MOVE, Ev.ILLEGAL_IN_CHECK)
        @Suppress("unused") val SFX = Sfx.entries
    }
}
