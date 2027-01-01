package io.github.excusemi.dungeonchess

import android.content.Context
import org.json.JSONObject
import kotlin.random.Random

enum class Side { WHITE, BLACK, RANDOM }
/** The three games: plain chess, chess with cards that help, and the one with the die. */
/** FREESTYLE is only a kind of level (owner, 2026-12-30: one of its own, with cards or without): such a game is CLASSIC or ALLIES from another start ([GameSetup.kind]). */
enum class Mode { CLASSIC, ALLIES, BATTLE, FREESTYLE }
/** Card Chess: whether a player has cards. Until 0.8 it was LOTS, FEW or NONE. */
enum class Amount { ON, NONE;
    companion object { fun of(name: String?, d: Amount) = when (name) { "ON", "LOTS", "FEW" -> ON; "NONE" -> NONE; else -> d } }
}
/**
 * What a player gets beside the board: NONE is Classic, ALLIES is Allies ([NewGame.amount1], [NewGame.amount2]). The others are
 * the tiles from before 0.6.3: a saved game keeps playing by them, a new one never uses them ([NewGame.modern]).
 */
enum class HelpChoice { LEARNER, EQUAL, TOUGH, NONE, CUSTOM, ALLIES }

/**
 * Everything chosen in the "Nieuw spel" dialog, by player (1 = you, 2 = the other person), not by colour. Remembered as
 * chosen, "Verrassing" included; [build] makes the [GameSetup] of one game from it. The running game only knows its setup.
 */
data class NewGame(
    val two: Boolean = false,
    val name1: String = "",
    val name2: String = "",
    /** The side of player 1. */
    val side: Side = Side.WHITE,
    val battle: Boolean = false,
    val level: Int = GameSetup.ELO_MIN,
    val help: HelpChoice = HelpChoice.LEARNER,
    /** Two players, Leerling or Pittig: who gets the help. */
    val helpTo: Int = 1,
    /** Battle: the player with +2 attack, 0 = nobody. */
    val bonusTo: Int = 0,
    val custom1: Help = NONE,
    val custom2: Help = NONE,
    val clock: Boolean = false,
    val clockMinutes: Int = 15,
    val blackSeat: Int = 180,
    val board: String = "off",
    val botSpeed: String = "normal",
    /** The bar that shows who is better: one for the table, whatever the help. */
    val bar: EvalMode = EvalMode.ALWAYS,
    /** Against Maia: when you play with cards she has them too, by the same rules. */
    val maiaCards: Boolean = true,
    /** Battle: both sides play with its cards. */
    val battleCards: Boolean = true,
    /** Battle: every capture is a throw. */
    val dice: Boolean = false,
    /** Card Chess with two players: the cards of each. Against the computer you always have them, and it never has. */
    val amount1: Amount = Amount.ON,
    val amount2: Amount = Amount.ON,
    /** Who players 1 and 2 are ([Person.id]); empty: a guest. The names follow from it. */
    val who1: String = "",
    val who2: String = "",
    /** Freestyle chess: the pieces of the back row in another order every game. Not in Battle. */
    val freestyle: Boolean = false,
    /** The cards player 1 chose to begin stronger against a much stronger opponent, the last time ([Rules.startUpgrades]). */
    val ups: List<CardType> = emptyList(),
    /** The minutes of player 2 (0: the same), only with two people; and the seconds back after every move. */
    val clockOther: Int = 0,
    val clockBonus: Int = 0,
) {
    val time get() = ClockTime(clockMinutes, clockBonus, if (two && clockOther > 0) clockOther else 0)
    /** As in the game itself ([GameSetup.hourglass]). */
    val hourglass get() = clock && minOf(clockMinutes, if (two && clockOther > 0) clockOther else clockMinutes) >= ClockTime.HOURGLASS
    /** What belongs to player 1 himself and comes back with him: opponent, side and help. */
    fun own(): JSONObject = JSONObject().put("level", level).put("side", side.name).put("mode", mode.name).put("amount", amount1.name).put("bar", bar.name).put("freestyle", freestyle).put("ups", ups.joinToString(",") { it.id })
    fun own(o: JSONObject?): NewGame = (o ?: FIRST.own()).let { x -> with(enumOr(x.optString("mode"), Mode.ALLIES)).copy(level = x.optInt("level", level).coerceIn(GameSetup.ELO_MIN, GameSetup.ELO_MAX), side = enumOr(x.optString("side"), side),
        amount1 = Amount.of(x.optString("amount"), amount1), bar = enumOr(x.optString("bar"), bar), freestyle = x.optBoolean("freestyle"), ups = cards(x.optString("ups"))) }

    val mode get() = if (battle) Mode.BATTLE else if (help == HelpChoice.NONE) Mode.CLASSIC else Mode.ALLIES
    /** Which of the player's levels it is about. */
    val kind get() = if (freestyle && !battle) Mode.FREESTYLE else mode
    fun with(m: Mode) = copy(battle = m == Mode.BATTLE, battleCards = true, help = when (m) { Mode.CLASSIC, Mode.FREESTYLE -> HelpChoice.NONE; Mode.ALLIES -> HelpChoice.ALLIES; Mode.BATTLE -> help })
    /** What can be chosen now: with Battle hidden it is Allies, with the same boss, names and side. */
    fun offered(rules: Rules) = if (battle && !rules.battleShown) with(Mode.ALLIES) else this
    fun amount(n: Int) = if (!two) (if (n == 1) Amount.ON else Amount.NONE) else if (n == 1) amount1 else amount2
    /** Somebody has cards: without the last one's cards the other one gets them. */
    fun with(n: Int, a: Amount) = if (n == 1) copy(amount1 = a, amount2 = if (a == Amount.NONE && amount2 == Amount.NONE) Amount.ON else amount2)
        else copy(amount2 = a, amount1 = if (a == Amount.NONE && amount1 == Amount.NONE) Amount.ON else amount1)

    /** The choices of an older version as one of the three games: who had cards has them. */
    fun modern(): NewGame {
        fun of(n: Int) = when (help) {
            HelpChoice.LEARNER -> if (!two || helpTo == n) Amount.ON else Amount.NONE
            HelpChoice.TOUGH -> if (!two || helpTo == n) Amount.ON else Amount.NONE
            HelpChoice.CUSTOM -> if ((if (n == 1) custom1 else custom2).cards) Amount.ON else Amount.NONE
            HelpChoice.EQUAL -> Amount.ON
            else -> if (n == 1) amount1 else amount2
        }
        val a = of(1); val b = if (two) of(2) else amount2
        val h = if (help == HelpChoice.NONE || help == HelpChoice.ALLIES) help else if (a == Amount.NONE && (!two || b == Amount.NONE)) HelpChoice.NONE else HelpChoice.ALLIES
        val none = a == Amount.NONE && (!two || b == Amount.NONE)
        return copy(help = h, amount1 = if (none) Amount.ON else a, amount2 = b, battleCards = true, custom1 = NONE, custom2 = NONE, helpTo = 1)
    }

    /** The help of players 1 and 2 that these choices mean. */
    fun helps(rules: Rules): Pair<Help, Help> = if (battle) (if (!battleCards) NONE to NONE else rules.battleHelp to (if (!two && level <= rules.battleBotLowElo) rules.battleBotHelp else rules.battleHelp)) else help0(rules).let { (a, b) -> (if (two) Help.CAP_TWO else Help.CAP).let { a.capped(it) to b.capped(it) } }.let { (a, b) -> a.copy(eval = bar) to (if (two) b else maia(a, b, rules)).copy(eval = bar) }
    private fun maia(you: Help, her: Help, r: Rules) = if (!you.cards || !maiaCards || help == HelpChoice.ALLIES) her.copy(cards = false) else her.withCardsOf(you).let {
        if (help != HelpChoice.LEARNER) it else it.copy(startCards = minOf(it.startCards, r.learnerBotStart), drawEvery = maxOf(it.drawEvery, r.learnerBotDraw), earning = it.earning && r.learnerBotEarns)
    }
    private fun help0(rules: Rules): Pair<Help, Help> = when {
        help == HelpChoice.NONE -> NONE to NONE
        help == HelpChoice.ALLIES -> rules.allies(amount(1)) to rules.allies(amount(2))
        help == HelpChoice.CUSTOM -> custom1 to custom2
        else -> rules.presets.getValue(Preset.valueOf(help.name)).let { (h, o) -> if (two && helpTo == 2) o to h else h to o }
    }

    fun build(rules: Rules, rnd: Random = Random.Default): GameSetup {
        val (h1, h2) = helps(rules)
        fun player(n: Int, h: Help) = PlayerSetup(if (n == 2 && !two) PlayerKind.MAIA else PlayerKind.HUMAN, if (n == 2 && !two) level else HUMAN_ELO,
            h, if (n == 1) name1 else if (two) name2 else "", n, if (battle && dice && bonusTo == n) 2 else 0, if (n == 1) who1 else if (two) who2 else "")
        val p1 = player(1, h1); val p2 = player(2, h2)
        val other = if (two && clockOther > 0) clockOther else clockMinutes
        val white = when (side) { Side.WHITE -> true; Side.BLACK -> false; Side.RANDOM -> rnd.nextBoolean() }
        return GameSetup(if (white) p1 else p2, if (white) p2 else p1,
            if (battle) null else runCatching { Preset.valueOf(help.name) }.getOrNull(),
            clock, if (white) clockMinutes else other, 0, blackSeat, board, botSpeed, battle, battle && dice, side == Side.RANDOM, row = if (freestyle && !battle) 0 else -1, clockBlack = if (other == clockMinutes) 0 else if (white) other else clockMinutes, clockBonus = clockBonus).capped().drawn(rnd)
    }

    /** Changes a value of player [n]'s help: from then on it is "Zelf kiezen", starting from what the tile gave. */
    fun custom(rules: Rules, n: Int, change: (Help) -> Help): NewGame {
        val (a, b) = helps(rules)
        return copy(help = HelpChoice.CUSTOM, custom1 = if (n == 1) change(a) else a, custom2 = if (n == 2) change(b) else b)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("ups", ups.joinToString(",") { it.id }); put("freestyle", freestyle); put("two", two); put("name1", name1); put("name2", name2); put("side", side.name); put("battle", battle); put("level", level); put("help", help.name)
        put("helpTo", helpTo); put("bonusTo", bonusTo)
        put("custom1", GameSetup.player(PlayerSetup(help = custom1))); put("custom2", GameSetup.player(PlayerSetup(help = custom2)))
        put("clock", clock); put("clockMinutes", clockMinutes); put("clockOther", clockOther); put("clockBonus", clockBonus); put("blackSeat", blackSeat); put("board", board); put("botSpeed", botSpeed); put("bar", bar.name); put("maiaCards", maiaCards); put("battleCards", battleCards); put("battleDice", dice); put("amount1", amount1.name); put("amount2", amount2.name); put("who1", who1); put("who2", who2)
    }

    companion object {
        private fun cards(s: String) = s.split(',').mapNotNull { id -> CardType.entries.firstOrNull { it.id == id } }
        const val HUMAN_ELO = 800
        /** Battle (Gevecht) can be chosen. */
        const val BATTLE_READY = true
        /** Plain chess. */
        val NONE = Help(ThreatHelp.OFF, cards = false, startCards = 0, earning = false, eval = EvalMode.OFF, guardMax = 0, favour = false)
        /** The very first game (after NONE: it is made from it). */
        val FIRST = NewGame(help = HelpChoice.ALLIES)

        fun parse(text: String?): NewGame? {
            val o = runCatching { JSONObject(text ?: return null) }.getOrNull() ?: return null
            val d = NewGame()
            fun h(k: String) = GameSetup.player(o.optJSONObject(k), PlayerSetup(help = NONE)).help
            return NewGame(o.optBoolean("two"), o.optString("name1"), o.optString("name2"), enumOr(o.optString("side"), d.side), o.optBoolean("battle"),
                o.optInt("level", d.level).coerceIn(GameSetup.ELO_MIN, GameSetup.ELO_MAX), enumOr(o.optString("help"), d.help), o.optInt("helpTo", 1).coerceIn(1, 2), o.optInt("bonusTo", 0).coerceIn(0, 2),
                h("custom1"), h("custom2"), o.optBoolean("clock"), o.optInt("clockMinutes", d.clockMinutes).coerceIn(1, 90),
                o.optInt("blackSeat", d.blackSeat), o.optString("board", d.board), o.optString("botSpeed", d.botSpeed),
                // Before 0.5.1 the bar was part of the help: only one chosen by hand is kept.
                if (o.has("bar")) enumOr(o.optString("bar"), d.bar) else if (enumOr(o.optString("help"), d.help) == HelpChoice.CUSTOM) h("custom1").eval else d.bar,
                o.optBoolean("maiaCards", d.maiaCards), o.optBoolean("battleCards", d.battleCards), o.optBoolean("battleDice"), Amount.of(o.optString("amount1"), d.amount1), Amount.of(o.optString("amount2"), d.amount2), o.optString("who1"), o.optString("who2"), o.optBoolean("freestyle"), cards(o.optString("ups")), o.optInt("clockOther").coerceIn(0, ClockTime.MOST), o.optInt("clockBonus").coerceIn(0, ClockTime.BONUS))
        }

        /** The choices behind a game's setup (also one saved by an older version); what a setup cannot tell comes from [keep]. */
        fun from(s: GameSetup, keep: NewGame = NewGame()): NewGame {
            val two = s.twoHumans
            // Player 1: against Maia the human, else the one with number 1.
            val oneWhite = if (two) s.white.slot == 1 || s.black.slot != 1 else s.white.kind == PlayerKind.HUMAN
            val p1 = s[oneWhite]; val p2 = s[!oneWhite]
            // The bar is not part of a player's help any more ([bar]).
            val none = listOf(p1, p2).all { !it.help.cards && it.help.threats == ThreatHelp.OFF }
            val help = when {
                s.battle -> keep.help
                s.preset != null -> HelpChoice.valueOf(s.preset.name)
                none -> HelpChoice.NONE
                s.allies -> HelpChoice.ALLIES
                else -> HelpChoice.CUSTOM
            }
            val custom = help == HelpChoice.CUSTOM && !s.battle
            return keep.copy(freestyle = if (s.battle) keep.freestyle else s.freestyle, two = two, name1 = p1.name, name2 = if (two) p2.name else keep.name2, who1 = p1.who, who2 = if (two) p2.who else keep.who2,
                side = if (s.random) Side.RANDOM else if (oneWhite) Side.WHITE else Side.BLACK, battle = s.battle, level = if (two) keep.level else p2.elo, help = help,
                helpTo = if (two && (help == HelpChoice.LEARNER || help == HelpChoice.TOUGH) && !s.battle) (if (p2.help.cards && !p1.help.cards) 2 else 1) else keep.helpTo,
                bonusTo = if (!s.battle || !s.dice) keep.bonusTo else if (p1.attack > 0) 1 else if (p2.attack > 0) 2 else 0,
                custom1 = if (custom) p1.help.copy(eval = keep.custom1.eval) else keep.custom1, custom2 = if (custom && two) p2.help.copy(eval = keep.custom2.eval) else keep.custom2,
                clock = s.clock, clockMinutes = s.minutes(oneWhite), clockOther = if (!two) keep.clockOther else if (s.clockBlack == 0) 0 else s.minutes(!oneWhite), clockBonus = s.clockBonus, blackSeat = s.blackSeat, board = s.board, botSpeed = s.botSpeed, bar = if (custom) p1.help.eval else keep.bar, maiaCards = keep.maiaCards || !two && !s.battle && p2.help.cards, battleCards = if (s.battle) p1.help.cards else keep.battleCards, dice = if (s.battle) s.dice else keep.dice,
                amount1 = if (help == HelpChoice.ALLIES && !s.battle) p1.help.amount else keep.amount1, amount2 = if (help == HelpChoice.ALLIES && !s.battle && two) p2.help.amount else keep.amount2)
        }

        /** The last choices; the first time those of an older version ("setup" and the names beside it). */
        fun load(c: Context): NewGame = stored(c).let { if (it.battle) it.offered(c.rules()) else it }.let { Players.load(c).resolve(it) }
        /** The names an older version kept, for [Players.from]. */
        fun names(c: Context): List<String> = c.prefs().let { sp -> parse(sp.getString("newgame", null))?.let { listOf(it.name1, it.name2) } ?: listOf("name_white", "name_black").map { sp.getString(it, null) ?: "" } }.filter { it.isNotBlank() }
        private fun stored(c: Context): NewGame {
            val sp = c.prefs()
            parse(sp.getString("newgame", null))?.let { n -> return n.modern() }
            val old = sp.getString("setup", null) ?: return FIRST
            val w = sp.getString("name_white", null) ?: ""; val b = sp.getString("name_black", null) ?: ""
            val n = from(GameSetup.parse(old).let { s -> s.copy(white = s.white.copy(name = w), black = s.black.copy(name = b)) }, NewGame(level = sp.getInt("maia_elo", GameSetup.ELO_MIN))).modern()
            save(c, n)
            return n
        }

        fun save(c: Context, n: NewGame) {
            c.prefs().edit().putString("newgame", n.toJson().toString()).apply()
            if (n.who1.isEmpty()) return
            val p = Players.load(c); val me = p.of(n.who1) ?: return; val own = n.own()
            if (own.toString() != me.choices?.toString()) { p.put(me.copy(choices = own)); Players.save(c, p) }
        }
    }
}

/** The next game after this one: after a hidden Battle it is Allies, everybody on the same side; after the cards of an older version ("a few" until 0.8, three at the start until 0.11) those of now. */
fun GameSetup.offered(rules: Rules, keep: NewGame = NewGame()): GameSetup =
    if ((!battle || rules.battleShown) && !(allies && listOf(white, black).any { it.help.cards && (it.help.few || it.help.startCards != rules.alliesLots.startCards || it.help.earlyUntil != rules.alliesLots.earlyUntil) })) this else NewGame.from(copy(random = false), keep).offered(rules).build(rules).copy(random = random, first = first, foe = foe)

/**
 * This running game after the settings went from [was] to [now]: what was changed there and can change during a game does so
 * at once (names, Maia's level and pace, the bar, warnings and guard); all the rest is for the next game.
 */
fun GameSetup.live(was: NewGame, now: NewGame, rules: Rules): GameSetup {
    if (was == now) return this
    val a = was.build(rules, kotlin.random.Random(1)); val b = now.build(rules, kotlin.random.Random(1))
    fun slot(s: GameSetup, n: Int) = if (s.white.slot == n) s.white else s.black
    fun one(p: PlayerSetup): PlayerSetup {
        val q = if (was.bar != now.bar && !battle) p.copy(help = p.help.copy(eval = now.bar)) else p
        if (was.two != twoHumans || now.two != twoHumans) return q
        val x = slot(a, p.slot); val y = slot(b, p.slot); val help = now.help == HelpChoice.CUSTOM && !battle && was.battle == now.battle
        return q.copy(name = if (x.name != y.name) y.name else p.name, elo = if (x.elo != y.elo) y.elo else p.elo,
            help = q.help.copy(threats = if (help && x.help.threats != y.help.threats) y.help.threats else p.help.threats, guardMax = if (help && x.help.guardMax != y.help.guardMax) y.help.guardMax else p.help.guardMax))
    }
    // Another opponent: only then the two brothers come to the table, or leave it.
    return copy(white = one(white), black = one(black), botSpeed = if (was.botSpeed != now.botSpeed) now.botSpeed else botSpeed)
        .let { s -> if (Boss.of(s[s.white.kind == PlayerKind.MAIA].elo) == Boss.of(this[this.white.kind == PlayerKind.MAIA].elo)) s else s.drawn(Random.Default) }
}

/** This new game, or the next one of the same players, with the help that the slider says ([Helping]): chosen, or what their levels ask for. Everybody sits at his own level. */
fun GameSetup.stronger(c: Context, ng: NewGame = NewGame.load(c)): GameSetup = stronger(c.rules(), Known.load(c), Pairs.load(c), ng)
fun GameSetup.stronger(rules: Rules, known: Known, pairs: Pairs, ng: NewGame): GameSetup {
    // The help of a game that was made even on the way was for that game.
    if (joined >= 0) return plain().stronger(rules, known, pairs, ng)
    val s = leveled { if (twoHumans) known.chess(it, kind) else known.bare(it, kind, rules) }
    fun who(n: Int) = listOf(white, black).firstOrNull { it.slot == n && it.kind == PlayerKind.HUMAN }?.who
    // A rematch can be of another kind than what was chosen for the next game.
    val foe = listOf(white, black).firstOrNull { it.kind == PlayerKind.MAIA }; val g = if (foe == null) ng else ng.copy(level = foe.elo, two = false)
    if (battle || practice || !g.helping || g.two != twoHumans || who(1) != g.who1 || g.two && who(2) != g.who2 || aid == null && mode != g.mode) return if (practice || aid != null) s else s.copy(white = s.white.copy(versions = ""), black = s.black.copy(versions = ""))
    return s.helped(rules, g, g.edge(known, pairs, rules), g.advice(known, rules), pairs.cards(g))
}

/** Every player at his own level ([level] by his id), so that the cards look above him; who has none yet, or is a guest, counts as [NewGame.HUMAN_ELO]. */
fun GameSetup.leveled(level: (String) -> Int?): GameSetup { fun one(p: PlayerSetup) = if (p.kind == PlayerKind.HUMAN) p.copy(elo = p.who.takeIf { it.isNotEmpty() }?.let(level) ?: NewGame.HUMAN_ELO) else p
    return copy(white = one(white), black = one(black)) }

/** "Jij" or the chosen name, "Speler 2", "de Leeuw"; [start]: "De Leeuw", where a sentence begins. */
fun GameSetup.nameOf(c: Context, white: Boolean, start: Boolean = false): String = nameOf(white, start) { c.str(it) }
fun GameSetup.nameOf(white: Boolean, start: Boolean = false, get: (String) -> String): String = this[white].let { p ->
    if (p.kind == PlayerKind.MAIA) get(boss(white)!!.key).let { if (start) it.start() else it } else p.name.ifEmpty { if (twoHumans) String.format(get("player_n"), p.slot) else get("you") }
}

/** "You win", "Emma wins", "Player 2 wins", "The Lion wins": the player without a name is spoken to, so the verb differs. */
fun GameSetup.winsLine(white: Boolean, get: (String) -> String): String =
    if (this[white].let { it.kind == PlayerKind.HUMAN && it.name.isEmpty() } && !twoHumans) get("end_you_win") else String.format(get(if (boss(white)?.pair == true) "end_wins_two" else "end_wins"), nameOf(white, true, get))

/** The setup of this game in one line, for the menu: who against whom, the kind of game and the help. */
fun GameSetup.line(c: Context): String {
    val parts = mutableListOf<String>()
    for (w in listOf(true, false)) parts += nameOf(c, w, start = w) + " (" + c.getString(if (w) R.string.white else R.string.black).lowercase() + ")" +
        (if (this[w].kind == PlayerKind.MAIA) " " + MaiaLevel.label(c, this[w].elo) else "")
    val kind = c.str("mode_" + mode.name.lowercase())
    val rest = listOfNotNull(kind,
        if (clock) c.getString(R.string.line_clock, time.toString()) else null)
    return c.getString(R.string.vs, parts[0], parts[1]) + "\n" + rest.joinToString(", ")
}
