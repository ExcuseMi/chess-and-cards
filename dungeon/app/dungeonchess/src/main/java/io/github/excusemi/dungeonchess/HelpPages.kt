package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.fx.hand.CardFaces
import io.github.excusemi.dungeonchess.fx.ui21.Key
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** The rows of the "?" page in the game and of Uitleg on the home screen: short questions with short answers, every light, every card. */
class HelpPages(private val c: Context, private val into: LinearLayout) {
    private fun s(id: String) = c.str(id)
    private fun put(v: View, h: Int = LinearLayout.LayoutParams.WRAP_CONTENT) = into.addView(v, LinearLayout.LayoutParams(U.ipx(680), if (h > 0) U.ipx(h) else h).apply { leftMargin = U.ipx(20); topMargin = U.ipx(14) })
    private fun panel() = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; background = PanelDrawable(); setPadding(U.ipx(24), U.ipx(16), U.ipx(24), U.ipx(22)) }
    private fun words(title: String, text: String) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        addView(kitText(c, U.px(34), U.LIT, true).apply { this.text = title })
        addView(kitText(c, U.px(32), U.BONE).apply { this.text = Dots.show(text); setPadding(0, U.ipx(4), 0, 0) })
    }

    fun answer(title: String, text: String, desc: String) = put(panel().apply { contentDescription = desc; addView(words(title, text), LinearLayout.LayoutParams(0, -2, 1f)) })
    fun head(text: String) = put(kitText(c, U.px(32), U.LIT, true).apply { this.text = text; setPadding(U.ipx(8), U.ipx(10), 0, 0) })
    fun link(label: String, icon: String, desc: String, go: () -> Unit) = put(Key(c, Key.Kind.SLATE, label, icon, labelSize = 34f, iconSize = 52f).apply {
        leftAligned = true; plain = true; rightIcon = "next"; contentDescription = desc; setOnClickListener { go() }
    }, 108)

    /** How gems and cards come and what a player does with them. [every]: own moves per new card. */
    fun gemsAndCards(r: Rules, h: Help) {
        answer(s("help_gems"), c.getString(R.string.help_gems_text, h.manaMax) + if (h.turnGems.firstOrNull() == 0) " " + c.getString(R.string.help_gems_start, h.turnGems.getOrElse(1) { 1 }) else "", "help_gems")
        val every = if (h.earlyUntil > 0) c.getString(R.string.help_cards_start, (h.earlyEvery..h.earlyUntil step h.earlyEvery).map { it + 1 }.let { it.dropLast(1).joinToString(", ") + " " + s("word_and") + " " + it.last() }, h.drawEvery) + " " else if (h.drawEvery > 0) c.getString(R.string.help_cards_every, h.drawEvery) + " " else ""
        answer(s("help_cards"), every + s("help_cards_text") + if (r.emptyDrawAfter > 0 && h.drawEvery in 1..3) " " + s("help_cards_empty") else "", "help_cards")
        answer(s("help_play"), s("help_play_text"), "help_play")
        answer(s("help_fire"), s("help_fire_text"), "help_fire")
    }

    /** One light: the ring in its colour, its name and what to do. */
    fun light(st: Status) = put(panel().apply {
        addView(object : View(c) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = U.px(10); color = Meaning.screen(st.color) }
            override fun onDraw(cv: Canvas) { cv.drawCircle(width / 2f, height / 2f, width / 2f - U.px(8), p) }
        }, LinearLayout.LayoutParams(U.ipx(64), U.ipx(64)))
        addView(words(s("status_" + st.id), s("status_" + st.id + "_info")), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = U.ipx(20) })
    })

    /** [dice]: every capture is a throw. */
    fun battle(dice: Boolean) {
        if (!dice) { answer(s("help_when_throw"), s("help_when_throw_text"), "help_when_throw"); return }
        answer(s("help_fight"), s("help_fight_text"), "help_fight")
        answer(s("help_fight_odds"), s("help_fight_odds_text"), "help_fight_odds")
        answer(s("help_fight_check"), s("help_fight_check_text"), "help_fight_check")
    }
    fun battleCards() {
        answer(s("help_battle_cards"), s("help_battle_cards_text"), "help_battle_cards")
    }
    fun battleLights(cards: Boolean = true) = Status.entries.filter { it.battle && it.same == it && (cards || it !in setOf(Status.FIGHT_POOR, Status.ARMOUR, Status.RAISE, Status.NINE_LIVES, Status.PORCUPINE, Status.FREEZE)) }.forEach { light(it) }

    fun lights(first: List<Status> = emptyList(), battle: Boolean = false, cards: Boolean = true) {
        answer(s("help_blink"), s("help_blink_text"), "help_blink")
        if (first.isNotEmpty()) { head(s("active")); first.forEach { light(it) }; head(s("help_all_lights")) }
        if (battle) battleLights(cards)
        Status.entries.filter { it.onLeds && it.same == it && it != Status.SLEEPER && it !in first && !it.battle && !(battle && it.help) }.forEach { light(it) }
    }

    fun card(r: Rules, k: CardType) = put(panel().apply {
        val cost = r.cost(k)
        addView(Face(c, k.ordinal), LinearLayout.LayoutParams(U.ipx(130), U.ipx(195)))
        addView(LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(kitText(c, U.px(34), U.LIT, true).apply { text = s("card_" + k.id) })
            addView(CardSteps.view(c, CardSteps.full(s("card_help_" + k.id), k, c::getString), 480, 0, 28, "help_card"), LinearLayout.LayoutParams(-1, -2).apply { topMargin = U.ipx(8) })
            addView(kitText(c, U.px(28), U.LIT).apply { text = (if (k == CardType.BIGGER_POUCH) s("card_cost_pouch") else if (cost == 1) s("msg_card_cost_one") else c.getString(R.string.msg_card_cost, cost)) + (if (k.botOnly) " " + s("card_bot_only") + "." else ""); setPadding(0, U.ipx(8), 0, 0) }) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = U.ipx(20) })
    })

    fun cards(r: Rules, clock: Boolean, battle: Boolean = false) = r.deck(battle, clock).forEach { card(r, it) }

    /** A small card; painted on its own thread, it takes a moment. */
    private class Face(c: Context, private val kind: Int) : View(c) {
        private var b: Bitmap? = null
        private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (b == null) painter.execute { val f = runCatching { faces(context).front(kind) }.getOrNull() ?: return@execute
                val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(f, 33, 33, f.width - 66, f.height - 66), 260, 390, true); post { b = small; invalidate() } }
        }
        override fun onDraw(cv: Canvas) { b?.let { cv.drawBitmap(it, Rect(0, 0, it.width, it.height), RectF(0f, 0f, width.toFloat(), height.toFloat()), p) } }
    }

    private companion object {
        val painter: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()
        private var cache: Pair<String, CardFaces>? = null
        /** The words on the cards follow the language. */
        @Synchronized fun faces(c: Context): CardFaces { val l = c.resources.configuration.locales[0].language; return cache?.takeIf { it.first == l }?.second ?: CardFaces(c.applicationContext.createConfigurationContext(c.resources.configuration)).also { cache = l to it } }
    }
}
