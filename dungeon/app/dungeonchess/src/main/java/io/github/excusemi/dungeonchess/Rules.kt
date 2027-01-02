package io.github.excusemi.dungeonchess

import org.json.JSONObject

enum class PlayerKind { HUMAN, MAIA }
/** Threat help. SENSE: told a danger exists, must find it. ALWAYS: shown outright. GUARD: Sense plus the blunder guard. */
enum class ThreatHelp { OFF, SENSE, ALWAYS, GUARD }
enum class EvalMode { ALWAYS, AFTER_MOVE, OFF }
enum class Preset { LEARNER, EQUAL, TOUGH }

data class Help(
    val threats: ThreatHelp = ThreatHelp.SENSE,
    val cards: Boolean = true,
    val startCards: Int = 3,
    /** The most cards in a hand: never more than [CAP] ([GameSetup.capped]). */
    val cap: Int = CAP,
    /** Gems ("mana" in the code): at the start and at most; always one more after every own move. */
    val manaStart: Int = 1,
    val manaMax: Int = 5,
    val earning: Boolean = true,
    val eval: EvalMode = EvalMode.AFTER_MOVE,
    /** Blunder guards per game (BUILD-SPEC + balance sim: Learner 6, Equal 5, Tough 0). */
    val guardMax: Int = 6,
    /** "Kort avontuur": 25 moves each or 30 minutes, then the eval names the winner. */
    /** The DM's favour can reach this side (sim: on in Learner and Equal). */
    val favour: Boolean = true,
    /** A new card at the start of every n-th own turn (0.4), 0 = never. */
    val drawEvery: Int = 3,
    /** The start: up to this own move a card comes every [earlyEvery] moves, from there every [drawEvery]; 0 = no such start. */
    val earlyUntil: Int = 0,
    val earlyEvery: Int = 2,
    /** The gems of the first own turns; after these one a turn. */
    val turnGems: List<Int> = emptyList(),
) {
    companion object {
        /** Four cards can all be read at once on the screen of the Evo; with two players, in half the room, three. */
        const val CAP = 4; const val CAP_TWO = 3
    }
    val amount get() = if (cards) Amount.ON else Amount.NONE
    /** A game begun until 0.8 with "a few" cards: it goes on with those. */
    val few get() = cards && drawEvery > 3
    /** Is a card due after this many own moves? */
    fun due(moves: Int) = if (moves <= earlyUntil) earlyEvery > 0 && moves % earlyEvery == 0 else drawEvery > 0 && (moves - earlyUntil) % drawEvery == 0
    /** Cards by the rules of [o]: start hand, gems, pace, the most in a hand. */
    /** Old settings and saves allowed five (before 0.6.1). */
    fun capped(max: Int) = minOf(cap, max).let { c -> if (c == cap && startCards <= c) this else copy(cap = c, startCards = minOf(startCards, c)) }
    fun withCardsOf(o: Help) = copy(cards = o.cards, startCards = o.startCards, cap = o.cap, manaStart = o.manaStart, manaMax = o.manaMax, earning = o.earning, drawEvery = o.drawEvery, earlyUntil = o.earlyUntil, earlyEvery = o.earlyEvery, turnGems = o.turnGems)
}

/** The opponents' levels to choose from, a hundred apart; each [Boss] has a few of them. The number is a setting of the network, not an official rating. */
object MaiaLevel {
    val STEPS = (GameSetup.ELO_MIN..GameSetup.ELO_MAX step 100).toList()
    /** The next level up ([by] 1) or down (-1), or null past either end. */
    fun step(elo: Int, by: Int): Int? = if (by > 0) STEPS.firstOrNull { it > elo } else STEPS.lastOrNull { it < elo }
    /** The levels [b] plays at. */
    fun of(b: Boss) = STEPS.filter { Boss.of(it) == b }
    /** From which level each word maia_lvl_<n> holds; it goes with the level, whoever sits there. */
    private val WORDS = listOf(600, 800, 1000, 1200, 1400, 1600, 1800, 2000, 2200)
    fun word(elo: Int) = "maia_lvl_" + WORDS.indexOfLast { elo >= it }.coerceAtLeast(0)
    /** "Beginner · 600" */
    fun label(c: android.content.Context, elo: Int) = c.str(word(elo)) + " \u00B7 " + elo
    /** "Beginner · 600-700" */
    fun range(c: android.content.Context, b: Boss) = of(b).let { c.str(word(it.first())) + " \u00B7 " + it.first() + (if (it.size > 1) "-" + it.last() else "") }
}

data class PlayerSetup(val kind: PlayerKind = PlayerKind.HUMAN, val elo: Int = 1100, val help: Help = Help(),
    /** The chosen name (empty: "Jij" or "Speler [slot]"); [slot] is the player's number in the dialog, whatever the colour. */
    val name: String = "", val slot: Int = 1,
    /** Battle: extra attack on every capture roll. */
    val attack: Int = 0,
    /** Which player of this device ([Person.id]); empty: a guest, or an opponent. */
    val who: String = "",
    /** The cards that begin stronger in this game, as [Hand.save] writes them; empty: none. */
    val versions: String = "")

data class GameSetup(
    val white: PlayerSetup = PlayerSetup(),
    val black: PlayerSetup = PlayerSetup(PlayerKind.MAIA, 1100, Help(ThreatHelp.OFF, cards = false, eval = EvalMode.OFF), slot = 2),
    val preset: Preset? = Preset.LEARNER,
    val clock: Boolean = false,
    /** The minutes of White, and of Black when they are not the same ([clockBlack] 0: the same). */
    val clockMinutes: Int = 15,
    /** Two-sided screen: how far each player's half is turned (0/90/180/270), only with two humans. */
    val whiteSeat: Int = 0,
    val blackSeat: Int = 180,
    /** Screen board on the Evo's tall screen: "off" (the real board is beside it) or "mini" (a small map). */
    val board: String = "off",
    /** Maia's ghost hand: "normal" (human-like) or "fast". */
    val botSpeed: String = "normal",
    /** Battle: chess with the cards of BUILD-14. */
    val battle: Boolean = false,
    /** Battle: every capture is a throw of the die, not only those a card asks for (the Battle before 0.7). */
    val dice: Boolean = false,
    /** The sides were drawn ("Verrassing"): a rematch draws again. */
    val random: Boolean = false,
    /** Who of the two brothers begins ([Boss.both]), drawn for every game; -1: not drawn, a game from before they came, then 1600 and 1700 are still the Bull. */
    val first: Int = -1,
    /** Who the opponent is ([Boss.id]), set for every new game; empty: a game from before 0.14, then [Boss.old] tells. */
    val foe: String = "",
    /** Played on from a moment of another game ([PlayOn]): it counts for nothing. */
    val practice: Boolean = false,
    /** Freestyle chess (owner, 2026-12-30): which of the 960 starts, drawn for every game; -1: the normal one. */
    val row: Int = -1,
    /** One of the players gets help from the slider ([Helping]); null: nobody, or no more than Card Chess always gives against the computer. */
    val aid: Aid? = null,
    /** The help came after so many half moves of a plain game ("Make it even"): from then on it counts for nothing; -1: it was there from the start. */
    val joined: Int = -1,
    val clockBlack: Int = 0,
    /** Seconds a player gets back after each own move. */
    val clockBonus: Int = 0,
) {
    val freestyle get() = row >= 0
    fun minutes(white: Boolean) = if (white || clockBlack == 0) clockMinutes else clockBlack
    val time get() = ClockTime(clockMinutes, clockBonus, clockBlack)
    /** Time enough for the Hourglass; in a quicker game its minutes would be the whole game. */
    val hourglass get() = clock && minOf(minutes(true), minutes(false)) >= ClockTime.HOURGLASS
    /** Who sits on this side; null for a person. */
    fun boss(white: Boolean): Boss? = this[white].let { if (it.kind != PlayerKind.MAIA) null else Boss.byId(foe)?.takeIf { b -> !b.pair || first >= 0 } ?: Boss.old(it.elo, first >= 0) }
    val boss get() = boss(true) ?: boss(false)
    /** Which of the two plays after [plies] half moves ([Turns]); null when no pair sits there. */
    fun turn(plies: Int): Int? = boss?.takeIf { it.pair }?.let { Turns.at(first, plies, white.kind == PlayerKind.MAIA) }
    /** A new game: the opponent of today for this level, and of two who begins. */
    fun drawn(rnd: kotlin.random.Random) = listOf(white, black).firstOrNull { it.kind == PlayerKind.MAIA }?.let { Boss.of(it.elo) }.let { b -> copy(first = if (b?.pair == true) rnd.nextInt(2) else -1, foe = b?.id.orEmpty(), row = if (freestyle) io.github.excusemi.evo.chesscore.Freestyle.draw(rnd) else -1) }
    fun withBar(m: EvalMode) = copy(white = white.copy(help = white.help.copy(eval = m)), black = black.copy(help = black.help.copy(eval = m)))
    /** The human plays Black against Maia and sits at Black's end: the whole screen turns to that side. */
    val flipScreen get() = white.kind == PlayerKind.MAIA && black.kind == PlayerKind.HUMAN && blackSeat == 180
    /** Both hands within what the screen can show. */
    fun capped() = (if (twoHumans) Help.CAP_TWO else Help.CAP).let { n -> copy(white = white.copy(help = white.help.capped(n)), black = black.copy(help = black.help.capped(n))) }
    fun swapped() = turned().copy(random = false)
    /** The players change sides, each with his own time. */
    private fun turned() = copy(white = black, black = white, clockMinutes = minutes(false), clockBlack = if (clockBlack == 0) 0 else clockMinutes)
    /** The same choices again. */
    fun rematch(rnd: kotlin.random.Random) = if (random && rnd.nextBoolean()) turned() else this
    val mode get() = if (battle) Mode.BATTLE else if (!white.help.cards && !black.help.cards) Mode.CLASSIC else Mode.ALLIES
    /** Which of the player's levels it counts for. */
    val kind get() = if (freestyle) Mode.FREESTYLE else mode
    /** Allies as it is since 0.6.3: cards, and no warning or guard beside them. */
    val allies get() = mode == Mode.ALLIES && preset == null && listOf(white, black).all { it.help.threats == ThreatHelp.OFF && it.help.guardMax == 0 }
    /** One of the two plays with cards and the other without. */
    val tutored get() = preset == Preset.LEARNER || allies && white.help.cards != black.help.cards
    val twoHumans get() = white.kind == PlayerKind.HUMAN && black.kind == PlayerKind.HUMAN
    fun seat(white: Boolean) = if (white) whiteSeat else blackSeat
    operator fun get(white: Boolean) = if (white) this.white else black

    fun toJson(): JSONObject = JSONObject().apply {
        put("white", player(white)); put("black", player(black))
        put("preset", preset?.name ?: ""); put("clock", clock); put("clockMinutes", clockMinutes); if (clockBlack > 0) put("clockBlack", clockBlack); if (clockBonus > 0) put("clockBonus", clockBonus)
        put("whiteSeat", whiteSeat); put("blackSeat", blackSeat); put("board", board); put("botSpeed", botSpeed); put("battle", battle); put("battleDice", dice); put("random", random); if (first >= 0) put("first", first); if (foe.isNotEmpty()) put("foe", foe); if (practice) put("practice", true); if (freestyle) put("row", row); aid?.let { put("aid", it.json()) }; if (joined >= 0) put("joined", joined)
    }

    companion object {
        internal fun gems(a: org.json.JSONArray?) = a?.let { (0 until it.length()).map(it::optInt) } ?: emptyList()
        const val ELO_MIN = 600
        /** Measured (1000 games a step): above this the network plays no stronger. */
        const val ELO_MAX = 2200

        internal fun player(p: PlayerSetup) = JSONObject().apply {
            put("kind", p.kind.name); put("elo", p.elo); put("name", p.name); put("who", p.who); put("slot", p.slot); put("attack", p.attack); if (p.versions.isNotEmpty()) put("versions", p.versions)
            val h = p.help
            put("threats", h.threats.name); put("cards", h.cards); put("startCards", h.startCards); put("cap", h.cap)
            put("manaStart", h.manaStart); put("manaMax", h.manaMax); put("earning", h.earning); put("eval", h.eval.name)
            put("guardMax", h.guardMax); put("favour", h.favour); put("drawEvery", h.drawEvery)
            put("earlyUntil", h.earlyUntil); put("earlyEvery", h.earlyEvery); put("turnGems", org.json.JSONArray(h.turnGems))
        }

        internal fun player(o: JSONObject?, d: PlayerSetup): PlayerSetup {
            if (o == null) return d
            val h = d.help
            return PlayerSetup(
                enumOr(o.optString("kind"), d.kind), o.optInt("elo", d.elo).coerceIn(ELO_MIN, ELO_MAX),
                Help(
                    enumOr(o.optString("threats"), h.threats), o.optBoolean("cards", h.cards), o.optInt("startCards", h.startCards),
                    o.optInt("cap", h.cap), o.optInt("manaStart", h.manaStart), o.optInt("manaMax", h.manaMax), o.optBoolean("earning", h.earning), enumOr(o.optString("eval"), h.eval),
                    o.optInt("guardMax", h.guardMax), o.optBoolean("favour", h.favour), o.optInt("drawEvery", h.drawEvery),
                    // Not in a game from before 0.12: that one goes on at the normal pace.
                    o.optInt("earlyUntil", 0), o.optInt("earlyEvery", 2), gems(o.optJSONArray("turnGems")),
                ),
                o.optString("name"), o.optInt("slot", d.slot), o.optInt("attack", 0), o.optString("who"), o.optString("versions"),
            )
        }

        fun parse(text: String?): GameSetup {
            val d = GameSetup()
            val o = runCatching { JSONObject(text ?: return d) }.getOrNull() ?: return d
            return GameSetup(
                player(o.optJSONObject("white"), d.white), player(o.optJSONObject("black"), d.black),
                o.optString("preset").takeIf { it.isNotEmpty() }?.let { runCatching { Preset.valueOf(it) }.getOrNull() },
                o.optBoolean("clock", d.clock), o.optInt("clockMinutes", d.clockMinutes).coerceIn(1, 90),
                o.optInt("whiteSeat", d.whiteSeat).let { (it / 90 % 4) * 90 }, o.optInt("blackSeat", d.blackSeat).let { (it / 90 % 4) * 90 }, o.optString("board", d.board), o.optString("botSpeed", d.botSpeed), o.optBoolean("battle"), o.optBoolean("battleDice"), o.optBoolean("random"), o.optInt("first", -1).coerceIn(-1, 1), o.optString("foe"), o.optBoolean("practice"), row = o.optInt("row", -1).coerceIn(-1, io.github.excusemi.evo.chesscore.Freestyle.COUNT - 1), aid = Aid.of(o.optJSONObject("aid")), joined = o.optInt("joined", -1),
                clockBlack = o.optInt("clockBlack").coerceIn(0, ClockTime.MOST), clockBonus = o.optInt("clockBonus").coerceIn(0, ClockTime.BONUS)
            ).capped()
        }
    }
}

inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E = runCatching { enumValueOf<E>(name!!) }.getOrDefault(default)

/** Every help number in one place (assets/rules.json can override any of them; defaults are BUILD-SPEC.md's with the balance sim's deviations). */
data class Rules(
    /** Gems per card: cheap ones often, the strong ones after some saving. */
    val cardCosts: Map<CardType, Int> = mapOf(CardType.SEER to 2, CardType.DANGER_SENSE to 1, CardType.HOURGLASS to 2,
        CardType.ADVISOR to 4, CardType.SHIELD to 2, CardType.TIME_TRAVELLER to 5,
        CardType.AMBUSH to 3, CardType.SPY to 2, CardType.THREE_DOORS to 2, CardType.MARCHING_ORDERS to 1, CardType.CRYSTAL_BALL to 2, CardType.FIRE_DRAGON to 1, CardType.DOUBLE_OR_NOTHING to 0, CardType.TRACKER to 1, CardType.SECOND_OPINION to 2, CardType.PAYDAY to 1,
        CardType.LOOSE_PIECES to 1, CardType.PICK_A_CARD to 1, /** In a hand: a full pouch ([Hand.price]). */ CardType.BIGGER_POUCH to 5, CardType.TRUE_COLORS to 3, CardType.UPGRADE to 3,
        CardType.FREE_LUNCH to 2, CardType.STABLE_BOY to 1, CardType.PITCHFORK to 3, CardType.MOAT to 2,
        CardType.ARMOUR to 2, CardType.HASTE to 2, /** At least: a pawn. [raisePrice] */ CardType.RESURRECT to 1,
        CardType.DUEL to 2, CardType.WOLVERINE to 4, CardType.RAM to 2, CardType.HAWK to 3, CardType.TELEPORT to 3, CardType.BUNNY_HOP to 2, CardType.FREEZE to 3, CardType.SPEAR to 1, CardType.BODYGUARD to 4,
        CardType.RESCUE to 2, CardType.PEGASUS to 2, CardType.NINE_LIVES to 3, CardType.PORCUPINE to 2,
        CardType.LUCKY_THROW to 1, CardType.SECOND_CHANCE to 2, CardType.TREASURE_CHEST to 1),
    /** The guard fires only if a move exists that loses less than [guardLossPawns] (sim). */
    val guardNeedsSafeMove: Boolean = true,
    /** Fade clamps (sim): guard max 1..6, start cards 1..3. */
    val guardFloor: Int = 1,
    val guardCeil: Int = 6,
    val startCardsMin: Int = 1,
    val startCardsMax: Int = 3,
    /** At most this many 14+ reveals per game; after that the ladder stops at the idea tier. */
    val revealsMax: Int = 3,
    /** Hints: Maia's top move at max(player + [hintEloBonus], [hintEloMin]), never losing more than [hintMaxLossPawns]. */
    val hintEloMin: Int = 1500,
    /** The cards Maia plays herself look this much above her own level, without that floor; in Learner by its own number. */
    val botHintBonus: Int = 350, val botHintBonusLearner: Int = 350,
    /** In Learner Maia starts with fewer cards than her pupil and gets a new one less often (own moves); this is said beside her cards. */
    val learnerBotStart: Int = 2, val learnerBotDraw: Int = 8, val learnerBotEarns: Boolean = false,
    /** Cards that can do nothing for Maia are not in her deck: taking a move back would only undo the player's own. */
    val botNever: List<CardType> = listOf(CardType.TIME_TRAVELLER, CardType.SPY, CardType.CRYSTAL_BALL, CardType.TRACKER, CardType.SECOND_OPINION, CardType.LOOSE_PIECES, CardType.PICK_A_CARD, CardType.BIGGER_POUCH, CardType.TRUE_COLORS, CardType.UPGRADE),
    /** No pouch gets bigger than this. */
    val gemsMost: Int = 10,
    /** So many draws the two cards that were not chosen stay away ([CardType.PICK_A_CARD]). */
    val pickRest: Int = 2,
    val hintMaxLossPawns: Double = 1.0,
    /** Only the helped side gets the DM's favour. */
    val favourHelpedOnly: Boolean = true,
    /** Battle can be chosen and is explained. False: hidden until its new version is good; a game in progress still goes on. */
    val battleShown: Boolean = false,
    /** The Rat King reacts with a line at most once per this many moves. */
    val rhymeEveryMoves: Int = 5,
    /** The playable jiggle only when a card is useful, or after this many idle seconds. */
    val jiggleIdleSeconds: Int = 45,
    val wrongAnswersMax: Int = 2,
    /** The helped side's fixed start hand in her first [startHandFixedGames] games. */
    val startHand: List<CardType> = listOf(CardType.AMBUSH, CardType.ADVISOR, CardType.MARCHING_ORDERS),
    val startHandFixedGames: Int = 2,
    /** With such a start ([Help.earlyUntil]): the cards that come first, the start hand too, in this order; and in the first [startHandFixedGames] games. */
    val firstCards: List<CardType> = emptyList(),
    val firstGames: List<CardType> = emptyList(),
    /** First adventure only: the first throw is at least this. */
    val firstThrowMin: Int = 10,
    /** Mission pools per side in Learner (ids from texts missions). */
    val missionPools: Map<String, List<String>> = mapOf(
        "learnerHelped" to listOf("castle_early", "knights_out", "everybody_out", "centre_pawn", "patient_queen", "free_piece", "sharp_eyes", "make_fork"),
        "learnerOther" to listOf("pawn_parade", "pawn_shepherd", "silent_hunter", "queens_off", "royal_stroll", "castle_long")),
    /** Learner, the stronger side's parent mission (sim): win by this move, else the helped side gets [parentFailCards]. */
    val parentWinByMove: Int = 30,
    val parentFailCards: Int = 1,
    val cardWeights: Map<CardType, Int> = mapOf(
        CardType.ADVISOR to 20, CardType.SHIELD to 16, CardType.HOURGLASS to 8, CardType.TREASURE_CHEST to 12,
        CardType.AMBUSH to 22, CardType.SPY to 18, CardType.THREE_DOORS to 18, CardType.MARCHING_ORDERS to 14, CardType.CRYSTAL_BALL to 12, CardType.FIRE_DRAGON to 12, CardType.DOUBLE_OR_NOTHING to 10,
        CardType.SECOND_OPINION to 14, CardType.PAYDAY to 14,
        CardType.LOOSE_PIECES to 14, CardType.PICK_A_CARD to 14, CardType.BIGGER_POUCH to 14, CardType.TRUE_COLORS to 12, CardType.UPGRADE to 10,
        // Measured, and left out (LEARN-WHY).
        CardType.TRACKER to 0,
        // The seven they replaced (0.6.2) come in no deck any more.
        CardType.SEER to 0, CardType.DANGER_SENSE to 0, CardType.TIME_TRAVELLER to 0, CardType.FREE_LUNCH to 0, CardType.STABLE_BOY to 0, CardType.PITCHFORK to 0, CardType.MOAT to 0,
        // Battle, a deck of its own.
        CardType.ARMOUR to 20, CardType.HASTE to 20, CardType.RESURRECT to 10, CardType.LUCKY_THROW to 0, CardType.SECOND_CHANCE to 20,
        // 0.7: all seen on the emulator, played by you and by Maia.
        CardType.DUEL to 20, CardType.WOLVERINE to 20, CardType.RAM to 20, CardType.HAWK to 20, CardType.TELEPORT to 20, CardType.BUNNY_HOP to 20, CardType.FREEZE to 20, CardType.SPEAR to 20, CardType.BODYGUARD to 20,
        CardType.RESCUE to 20, CardType.PEGASUS to 20, CardType.NINE_LIVES to 20, CardType.PORCUPINE to 20,
    ),
    /** Battle with cards: every player's hand and gems; Maia up to level [battleBotLowElo] gets the second one. */
    val battleHelp: Help = NewGame.NONE.copy(cards = true, startCards = 2, cap = 3, manaStart = 2, manaMax = 5, drawEvery = 2),
    val battleBotHelp: Help = NewGame.NONE.copy(cards = true, startCards = 1, cap = 3, manaStart = 1, manaMax = 5, drawEvery = 4),
    val battleBotLowElo: Int = 800,
    /** Allies: the cards are all the help there is. */
    val alliesLots: Help = NewGame.NONE.copy(cards = true, startCards = 3, cap = 4, manaStart = 2, manaMax = 5, earning = true, favour = true, drawEvery = 3),
    /** Armour: who takes that piece must throw this, until the start of the owner's turn this many turns on. */
    val armourNeed: Int = 15, val armourTurns: Int = 3,
    /** Hawk and the second bite of Wolverine: so much more than the table; Duel: added to your own throw; Second Chance: the throw. */
    val cardPlus: Int = 2, val duelPlus: Int = 2, val duelArmour: Int = 3, val secondNeed: Int = 9,
    val effectsMax: Int = 4,
    /** Treasure Chest: so many gems at the start of the next own turn. */
    val chestGems: Int = 2,
    /** Upgraded cards (dungeon/UPGRADES.md), what versions 2 and 3 have instead of the plain one's: moves of the Spy, tries of the Crystal Ball and the Second Opinion, turns, gems, places, cards to choose, frogs that hop away ([power]). Cards with a die: from which number on it is good ([luckUp]; the Shield: 5 turns or more, [shieldDieUp]). */
    val upgrades: Map<CardType, List<Int>> = mapOf(
        CardType.SPY to listOf(2, 3), CardType.CRYSTAL_BALL to listOf(3, 5), CardType.LOOSE_PIECES to listOf(3, 6), CardType.TRUE_COLORS to listOf(2, 3),
        CardType.ADVISOR to listOf(5, 2), CardType.SHIELD to listOf(11, 7), CardType.DOUBLE_OR_NOTHING to listOf(5, 2), CardType.HOURGLASS to listOf(5, 2),
        CardType.THREE_DOORS to listOf(1, 1), CardType.SECOND_OPINION to listOf(2, 3), CardType.AMBUSH to listOf(1, 1), CardType.MARCHING_ORDERS to listOf(5, 8), CardType.PAYDAY to listOf(5, 8),
        CardType.TREASURE_CHEST to listOf(3, 4), CardType.BIGGER_POUCH to listOf(2, 3), CardType.PICK_A_CARD to listOf(2, 3)),
    /** What versions 2 and 3 cost, where that is not the price of the plain one. */
    val upgradeCosts: Map<CardType, List<Int>> = mapOf(CardType.AMBUSH to listOf(2, 1), CardType.THREE_DOORS to listOf(2, 1)),
    /** So many points the opponent is stronger, so many cards begin upgraded. */
    val upgradeGap: List<Pair<Int, Int>> = listOf(200 to 3, 400 to 6, 600 to 10, 800 to 99),
    /** By level of the one who is helped: what each of the seven steps of the slider "Help" is worth in points, as measured; empty: not measured yet, and then nothing is told. */
    val helpWorth: Map<Int, List<Int>> = mapOf(800 to listOf(0, 290, 370, 390, 440, 470, 570), 1200 to listOf(0, 160, 200, 260, 290, 320, 430)),
    /** Resurrect: only this far behind in material. */
    val raiseBehind: Int = 3,
    /** Cards for finding a threat yourself, per game. */
    val foundCardsMax: Int = 2,
    /** So many cards that wait for a position ([CardType.position]) are dealt into one hand, while there is another type; Battle has a small deck. */
    val positionMax: Int = 1,
    val positionMaxBattle: Int = 2,
    /** An empty hand gets its next card this many own moves after the last one, if that is sooner; 0 = no. */
    val emptyDrawAfter: Int = 2,
    /** With nothing payable in the hand the next card is one she can pay, if a useful one is. */
    val drawPayable: Boolean = true,
    val missionCards: Int = 1,
    /** Assignments; off since 0.6.2. */
    val missions: Boolean = false,
    val missionMoves: Int = 10,
    val guardMaxPerGame: Int = 6,
    /** Blunder guard fires on losing this much material (pawns) within 2 moves, or allowing mate in 1. */
    val guardLossPawns: Int = 3,
    /** Own turns the Shield and the Marching Orders lie on the table. */
    /** The fox waits as many own turns as the die says, at least this many; at 20 the whole game. */
    val foxTurnsMin: Int = 5,
    val shieldTurns: Int = 3, val marchTurns: Int = 3, val payTurns: Int = 3,
    /** A player's Shield rolls for its turns: up to this number on the die, so many turns. Empty: always [shieldTurns], as the computer's. */
    val shieldDie: List<Pair<Int, Int>> = emptyList(),
    /** With the Shield every move that loses this much gets a warning (without: [guardLossPawns]). */
    val shieldLossPawns: Int = 1,
    /** From this much of the chance to win on: a small mistake (the Shield is silent), a mistake (about a pawn in an even game), a big one; after Stockfish looked at so many positions. */
    val shieldGrades: List<Float> = listOf(0.05f, 0.10f, 0.15f), val shieldNodes: Int = 400_000,
    /** Fire Dragon: up to these numbers 1 = own card, nothing, a random one of the other, one you choose; above it you take it. */
    val dragonRoll: List<Int> = listOf(1, 7, 15, 19),
    /** Who lost a card to the dragon is safe for this many own moves. */
    val dragonRest: Int = 2,
    /** Fire Dragon: so many cards burn at most. */
    val dragonCards: Int = 1,
    /** In Learner Maia plays Fire Dragon and Double or Nothing in one of so many turns in which she could. */
    val seldom: Int = 4,
    /** Without a touch, a piece or a button for so long the app lets the screen go out; the last [drowseSeconds] it gets darker. */
    val sleepSeconds: Int = 600,
    val drowseSeconds: Int = 60,
    /** After a game, and while looking back at one: longer, and no darker than [readDim], or nobody can read the lesson. */
    val readSeconds: Int = 1200,
    val readDim: Double = 0.4,
    /** Seconds on the clock per step (1-9, 10-19, 20). */
    val hourglassRoll: List<Int> = listOf(60, 180, 300),
    /** A crystal for a good capture (won at least [lootGainPawns]), per side and game. */
    val lootMax: Int = 3,
    val lootGainPawns: Int = 3,
    /** d20: up to here is low, above is high, 20 is the top. */
    val d20LowMax: Int = 9,
    /** One die in every version (owner, 2027-01-01), with better odds for + and ++: up to here low, up to here high, above it the top. */
    val luckUp: List<Pair<Int, Int>> = listOf(4 to 17, 1 to 16),
    /** The same for the Shield: up to these numbers the turns of [shieldDie]. */
    val shieldDieUp: List<List<Int>> = listOf(listOf(4, 10, 17, 20), listOf(1, 6, 16, 20)),
    val hintEloBonus: Int = 350,
    /** The same for the cards + and ++ (measured 12-31: clearly better at 1200 and 1600), never above [hintEloMost] unless the first version already is. */
    val hintEloBonusUp: List<Int> = listOf(600, 900), val hintEloMost: Int = 2600,
    val evalElo: Int = 1900,
    /**
     * "Emotional damage" (0.4): the eval drops this much, the move really loses [guardLossPawns] or allows mate, a better
     * move existed and the side was not lost already ([evalAliveMin]). At most [evalBannerMax] per game, [evalBannerGap]
     * plies apart; it must come within [evalFreshMs] of the move, before anything else happens, or not at all.
     */
    val evalDropPawns: Double = 2.5,
    val evalAliveMin: Double = 0.25,
    val evalBannerMax: Int = 2,
    val evalBannerGap: Int = 8,
    val evalFreshMs: Int = 2500,
    val evalRisePawns: Double = 2.0,
    /** A move that gives material but keeps the expected score within this is a sacrifice: no warning. */
    val sacrificeSlack: Double = 0.03,
    /** "Goede ruil!" and "Slim offer!" at most once per this many plies. */
    val praiseGap: Int = 8,
    /** DM's favour: every [favourEveryMoves] moves a bonus card for the side behind by [favourPawns]+ on Maia's eval, at most [favourMax] per side. Off in Tough. */
    val favourEveryMoves: Int = 8,
    val favourPawns: Double = 2.0,
    val favourMax: Int = 2,
    val presets: Map<Preset, Pair<Help, Help>> = mapOf(
        // (helped side, other side)
        // BUILD-SPEC 5 with the balance sim's guards (Learner 6, Equal 5, Tough 0); a gem per own move, a card every 3 (tough 6).
        Preset.LEARNER to (Help(ThreatHelp.GUARD, true, 3, 4, 2, 5, true, EvalMode.AFTER_MOVE, guardMax = 6) to
            NO_HELP.copy(eval = EvalMode.AFTER_MOVE, favour = false)),
        Preset.EQUAL to (Help(ThreatHelp.GUARD, true, 3, 4, 1, 5, true, EvalMode.ALWAYS, guardMax = 5).let { it to it }),
        Preset.TOUGH to (Help(ThreatHelp.SENSE, true, 1, 3, 1, 5, true, EvalMode.OFF, guardMax = 0, favour = false, drawEvery = 6) to NO_HELP.copy(favour = false)),
    ),
) {
    companion object {
        /** For whom nothing is known: between the two that were measured. */
        const val HELP_LEVEL = 1000
        val NO_HELP = Help(ThreatHelp.OFF, cards = false, eval = EvalMode.OFF, guardMax = 0)

        private fun help(o: JSONObject?, d: Help): Help = if (o == null) d else Help(
            enumOr(o.optString("threats").uppercase(), d.threats), o.optBoolean("cards", d.cards), o.optInt("startCards", d.startCards),
            o.optInt("cap", d.cap), o.optInt("manaStart", d.manaStart), o.optInt("manaMax", d.manaMax), o.optBoolean("earning", d.earning), enumOr(o.optString("eval").uppercase(), d.eval),
            o.optInt("guardMax", d.guardMax), o.optBoolean("favour", d.favour), o.optInt("drawEvery", d.drawEvery),
            o.optInt("earlyUntil", d.earlyUntil), o.optInt("earlyEvery", d.earlyEvery), if (o.has("turnGems")) GameSetup.gems(o.optJSONArray("turnGems")) else d.turnGems,
        )

        private fun cards(a: org.json.JSONArray?, d: List<CardType>) = a?.let { (0 until it.length()).mapNotNull { i -> CardType.entries.firstOrNull { c -> c.id == it.optString(i) } } } ?: d

        /** Versions 2 and 3 per card. */
        private fun steps(o: JSONObject?, d: Map<CardType, List<Int>>) = if (o == null) d else CardType.entries.mapNotNull { c -> (if (o.has(c.id)) ints(o.optJSONArray(c.id), listOf(0, 0)) else d[c])?.let { c to it } }.toMap()
        private fun ints(a: org.json.JSONArray?, d: List<Int>) = a?.let { (0 until it.length()).map { i -> it.optInt(i) } }?.takeIf { it.size == d.size } ?: d

        fun parse(text: String?): Rules {
            val d = Rules()
            val o = runCatching { JSONObject(text ?: return d) }.getOrNull() ?: return d
            val w = o.optJSONObject("cardWeights")
            val cc = o.optJSONObject("cardCosts")
            val mp = o.optJSONObject("missionPools")
            val p = o.optJSONObject("presets")
            val bt = o.optJSONObject("battle"); val al = o.optJSONObject("allies")
            return Rules(
                cardWeights = CardType.entries.associateWith { w?.optInt(it.id, d.cardWeights[it] ?: 0) ?: d.cardWeights[it] ?: 0 },
                cardCosts = CardType.entries.associateWith { cc?.optInt(it.id, d.cardCosts.getValue(it)) ?: d.cardCosts.getValue(it) },
                alliesLots = help(al?.optJSONObject("lots"), d.alliesLots),
                battleHelp = help(bt?.optJSONObject("help"), d.battleHelp), battleBotHelp = help(bt?.optJSONObject("maiaLow"), d.battleBotHelp), battleBotLowElo = bt?.optInt("maiaLowElo", d.battleBotLowElo) ?: d.battleBotLowElo,
                armourNeed = bt?.optInt("armourNeed", d.armourNeed) ?: d.armourNeed, armourTurns = bt?.optInt("armourTurns", d.armourTurns) ?: d.armourTurns,
                upgrades = steps(o.optJSONObject("upgrades"), d.upgrades), upgradeCosts = steps(o.optJSONObject("upgradeCosts"), d.upgradeCosts),
                helpWorth = o.optJSONObject("helpWorth")?.let { h -> h.keys().asSequence().associate { k -> k.toInt() to h.getJSONArray(k).let { a -> (0 until a.length()).map(a::getInt) } }.filterValues { it.size == Helping.MOST + 1 } } ?: d.helpWorth,
                upgradeGap = o.optJSONArray("upgradeGap")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { it.optInt(0) to it.optInt(1) } }.sortedBy { it.first } } ?: d.upgradeGap,
                chestGems = o.optInt("chestGems", d.chestGems), effectsMax = bt?.optInt("effectsMax", d.effectsMax) ?: d.effectsMax, raiseBehind = bt?.optInt("raiseBehind", d.raiseBehind) ?: d.raiseBehind,
                guardNeedsSafeMove = o.optBoolean("guardNeedsSafeMove", d.guardNeedsSafeMove),
                guardFloor = o.optInt("guardFloor", d.guardFloor), guardCeil = o.optInt("guardCeil", d.guardCeil),
                startCardsMin = o.optInt("startCardsMin", d.startCardsMin), startCardsMax = o.optInt("startCardsMax", d.startCardsMax),
                revealsMax = o.optInt("revealsMax", d.revealsMax),
                hintEloMin = o.optInt("hintEloMin", d.hintEloMin), botHintBonus = o.optInt("botHintBonus", d.botHintBonus), botHintBonusLearner = o.optInt("botHintBonusLearner", d.botHintBonusLearner),
                learnerBotStart = o.optInt("learnerBotStart", d.learnerBotStart), learnerBotDraw = o.optInt("learnerBotDraw", d.learnerBotDraw), learnerBotEarns = o.optBoolean("learnerBotEarns", d.learnerBotEarns), hintMaxLossPawns = o.optDouble("hintMaxLossPawns", d.hintMaxLossPawns),
                favourHelpedOnly = o.optBoolean("favourHelpedOnly", d.favourHelpedOnly),
                battleShown = o.optBoolean("battleShown", d.battleShown),
                rhymeEveryMoves = o.optInt("rhymeEveryMoves", d.rhymeEveryMoves), jiggleIdleSeconds = o.optInt("jiggleIdleSeconds", d.jiggleIdleSeconds),
                wrongAnswersMax = o.optInt("wrongAnswersMax", d.wrongAnswersMax),
                startHand = cards(o.optJSONArray("startHand"), d.startHand), startHandFixedGames = o.optInt("startHandFixedGames", d.startHandFixedGames),
                firstCards = cards(al?.optJSONArray("firstCards"), d.firstCards), firstGames = cards(al?.optJSONArray("firstGames"), d.firstGames),
                firstThrowMin = o.optInt("firstThrowMin", d.firstThrowMin),
                missionPools = mp?.let { m -> m.keys().asSequence().associateWith { k -> m.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList() } } ?: d.missionPools,
                parentWinByMove = o.optInt("parentWinByMove", d.parentWinByMove), parentFailCards = o.optInt("parentFailCards", d.parentFailCards),
                positionMax = o.optInt("positionMax", d.positionMax), positionMaxBattle = o.optInt("positionMaxBattle", d.positionMaxBattle), emptyDrawAfter = o.optInt("emptyDrawAfter", d.emptyDrawAfter), drawPayable = o.optBoolean("drawPayable", d.drawPayable),
                foundCardsMax = o.optInt("foundCardsMax", d.foundCardsMax),
                missionCards = o.optInt("missionCards", d.missionCards), missions = o.optBoolean("missions", d.missions),
                missionMoves = o.optInt("missionMoves", d.missionMoves),
                guardMaxPerGame = o.optInt("guardMaxPerGame", d.guardMaxPerGame),
                guardLossPawns = o.optInt("guardLossPawns", d.guardLossPawns),
                foxTurnsMin = o.optInt("foxTurnsMin", d.foxTurnsMin), shieldTurns = o.optInt("shieldTurns", d.shieldTurns), shieldGrades = o.optJSONArray("shieldGrades")?.let { a -> (0 until a.length()).map { i -> a.getDouble(i).toFloat() } } ?: d.shieldGrades, shieldNodes = o.optInt("shieldNodes", d.shieldNodes), shieldDie = o.optJSONArray("shieldDie")?.let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { it.getInt(0) to it.getInt(1) } } } ?: d.shieldDie, marchTurns = o.optInt("marchTurns", d.marchTurns), payTurns = o.optInt("payTurns", d.payTurns), shieldLossPawns = o.optInt("shieldLossPawns", d.shieldLossPawns),
                dragonRoll = ints(o.optJSONArray("dragonRoll"), d.dragonRoll), dragonRest = o.optInt("dragonRest", d.dragonRest), seldom = o.optInt("seldom", d.seldom), sleepSeconds = o.optInt("sleepSeconds", d.sleepSeconds), drowseSeconds = o.optInt("drowseSeconds", d.drowseSeconds), readSeconds = o.optInt("readSeconds", d.readSeconds), readDim = o.optDouble("readDim", d.readDim), hourglassRoll = ints(o.optJSONArray("hourglassRoll"), d.hourglassRoll),
                lootMax = o.optInt("lootMax", d.lootMax), lootGainPawns = o.optInt("lootGainPawns", d.lootGainPawns),
                evalAliveMin = o.optDouble("evalAliveMin", d.evalAliveMin), evalBannerMax = o.optInt("evalBannerMax", d.evalBannerMax),
                evalBannerGap = o.optInt("evalBannerGap", d.evalBannerGap), evalFreshMs = o.optInt("evalFreshMs", d.evalFreshMs),
                d20LowMax = o.optInt("d20LowMax", d.d20LowMax),
                luckUp = o.optJSONArray("luckUp")?.let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { it.getInt(0) to it.getInt(1) } } } ?: d.luckUp,
                shieldDieUp = o.optJSONArray("shieldDieUp")?.let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { x -> (0 until x.length()).map(x::getInt) } } } ?: d.shieldDieUp,
                hintEloBonus = o.optInt("hintEloBonus", d.hintEloBonus), hintEloMost = o.optInt("hintEloMost", d.hintEloMost),
                hintEloBonusUp = o.optJSONArray("hintEloBonusUp")?.let { a -> (0 until a.length()).map(a::optInt) } ?: d.hintEloBonusUp,
                evalElo = o.optInt("evalElo", d.evalElo),
                evalDropPawns = o.optDouble("evalDropPawns", d.evalDropPawns),
                evalRisePawns = o.optDouble("evalRisePawns", d.evalRisePawns),
                sacrificeSlack = o.optDouble("sacrificeSlack", d.sacrificeSlack), praiseGap = o.optInt("praiseGap", d.praiseGap),
                favourEveryMoves = o.optInt("favourEveryMoves", d.favourEveryMoves),
                favourPawns = o.optDouble("favourPawns", d.favourPawns),
                favourMax = o.optInt("favourMax", d.favourMax),
                presets = Preset.entries.associateWith { pr ->
                    val (dh, dn) = d.presets.getValue(pr)
                    val po = p?.optJSONObject(pr.name.lowercase())
                    val h = help(po?.optJSONObject("helped"), dh)
                    h to (po?.optJSONObject("other")?.let { help(it, dn) } ?: if (pr == Preset.EQUAL) h else dn)
                },
            )
        }
    }

    /**
     * Applies [preset]: Learner helps one side (the human against Maia, else the lower Elo, else White);
     * Equal gives both the same help; Tough helps one side a little (sense, one card, no guard). Players' kind and Elo stay.
     */
    fun apply(preset: Preset, setup: GameSetup): GameSetup {
        val (helped, other) = presets.getValue(preset)
        val w = setup.white; val b = setup.black
        val whiteHelped = when (preset) {
            Preset.EQUAL -> true
            // Learner and Tough (Pittig: sense and one card) help the human against Maia, else the lower Elo.
            Preset.TOUGH, Preset.LEARNER -> when {
                w.kind == PlayerKind.HUMAN && b.kind == PlayerKind.MAIA -> true
                b.kind == PlayerKind.HUMAN && w.kind == PlayerKind.MAIA -> false
                else -> w.elo <= b.elo
            }
        }
        val blackHelped = if (preset == Preset.EQUAL) true else !whiteHelped
        return setup.copy(
            white = w.copy(help = if (whiteHelped) helped else other),
            black = b.copy(help = if (blackHelped) helped else other),
            preset = preset,
        )
    }

    /** Learner: the unhelped side's mission, failing it gives the helped side a card. */
    /** The cards that can come in this kind of game. */
    /** Payday: gems for a taken piece, as what it is when it is taken. */
    fun payFor(piece: Char) = when (piece.lowercaseChar()) { 'p' -> 1; 'n', 'b' -> 2; else -> 3 }
    /** How strong the hints of a card are for a player of [elo]; [version] 1 to 3. */
    fun hintElo(elo: Int, version: Int): Int = maxOf(elo + hintEloBonus, hintEloMin).let { base -> maxOf(base, hintEloBonusUp.getOrNull(version - 2)?.let { minOf(elo + it, hintEloMost) } ?: base) }
    fun deck(battle: Boolean, clock: Boolean, /** Two people: no card that has to know the next move. */ people: Boolean = false) = CardType.entries.filter { (if (it == CardType.FIRE_DRAGON) battle else it.battle == battle) && !(people && it.botOnly) && (clock || !it.clockOnly) && (cardWeights[it] ?: 0) > 0 }
    /** The kinds of game a player can choose, in the order of the screen. */
    val modes get() = listOf(Mode.ALLIES, Mode.CLASSIC) + if (battleShown) listOf(Mode.BATTLE) else emptyList()

    /** Tests and the QA driver: {"mode": "ALLIES", "amounts": ["ON", "NONE"]} (White, Black) instead of every value. */
    fun quick(text: String, s: GameSetup): GameSetup {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return s; val m = runCatching { Mode.valueOf(o.optString("mode")) }.getOrNull() ?: return s; val a = o.optJSONArray("amounts")
        fun one(p: PlayerSetup, i: Int) = p.copy(help = when (m) { Mode.CLASSIC, Mode.FREESTYLE -> NewGame.NONE
            Mode.ALLIES -> if (p.kind == PlayerKind.MAIA) NewGame.NONE else allies(Amount.of(a?.optString(i), Amount.ON))
            Mode.BATTLE -> if (p.kind == PlayerKind.MAIA && p.elo <= battleBotLowElo) battleBotHelp else battleHelp }.copy(eval = p.help.eval))
        return s.copy(white = one(s.white, 0), black = one(s.black, 1), battle = m == Mode.BATTLE, preset = null).capped()
    }
    /** Resurrect: what a piece costs. */
    fun raisePrice(p: Char) = "pnbrq".indexOf(p.lowercaseChar()) + 1
    fun allies(a: Amount) = if (a == Amount.ON) alliesLots else NewGame.NONE
    fun cost(card: CardType) = cardCosts[card] ?: card.rarity.cost
    fun cost(card: CardType, version: Int) = if (version < 2) cost(card) else upgradeCosts[card]?.getOrNull(version - 2) ?: cost(card)
    /** There are stronger versions of [card]. */
    fun upgrades(card: CardType) = card in upgrades
    /** Every card of Card Chess that has stronger versions. */
    fun upgradable(clock: Boolean) = deck(false, clock).filter(::upgrades)
    /** How many cards begin upgraded against somebody [gap] points stronger. */
    fun gapCards(gap: Int, clock: Boolean) = (upgradeGap.lastOrNull { gap >= it.first }?.second ?: 0).coerceAtMost(upgradable(clock).size)
    /** Which: those of [chosen] first, and when that is not enough the ones that come most often. */
    private fun upgradesOf(n: Int, chosen: List<CardType>, clock: Boolean) = upgradable(clock).let { all -> (chosen.filter { it in all } + all.sortedByDescending { cardWeights[it] ?: 0 }).distinct().take(n) }
    /** The same cards in the order of this draw: which ones begin upgraded is chance, new for every game (owner 2027-01-02). */
    fun draw(clock: Boolean, rnd: kotlin.random.Random) = upgradable(clock).shuffled(rnd)
    /** How many cards step [step] of the slider "Help" upgrades. */
    fun helpCount(step: Int, clock: Boolean): Int = upgradable(clock).size.let { all -> if (step < Helping.SOME) 0 else if (step >= Helping.ALL) all else (upgradeGap.getOrNull(step - Helping.SOME)?.second ?: all).coerceAtMost(all) }
    /** The cards of that step with their versions, as [Hand.save] writes them. */
    fun helpCards(step: Int, clock: Boolean, chosen: List<CardType>): String = Hand.save(upgradesOf(helpCount(step, clock), chosen, clock).associateWith { if (step == Helping.MOST) 3 else 2 })
    /** What a step is worth in points to somebody of [level]: measured ([helpWorth], between two levels in proportion), until then the difference it is meant for. */
    fun helpWorth(step: Int, level: Int = HELP_LEVEL): Int { val m = helpWorth.toSortedMap()
        if (m.isNotEmpty()) { val lo = m.keys.lastOrNull { it <= level } ?: m.firstKey(); val hi = m.keys.firstOrNull { it >= level } ?: m.lastKey(); val a = m.getValue(lo)[step]; val b = m.getValue(hi)[step]
            return if (lo == hi) a else a + (b - a) * (level - lo) / (hi - lo) }
        return if (step < Helping.SOME) 0 else upgradeGap.map { it.first }.let { g -> if (step <= Helping.ALL) g.getOrNull(step - Helping.SOME) ?: g.lastOrNull() ?: 0 else (g.lastOrNull() ?: 0) + (if (g.size > 1) g.last() - g[g.size - 2] else 0) } }
    /** What the numbers of a kind of game say for somebody of [level]: in Card Chess against the computer his cards are in them. */
    fun withCards(level: Int, kind: Mode) = if (kind == Mode.ALLIES) level + helpWorth(Helping.CARDS, level) else level
    /** The level that makes [number] together with plain cards: a number from Card Chess against the computer has them in it. */
    fun withoutCards(number: Int): Int { var l = number; repeat(12) { l = number - helpWorth(Helping.CARDS, l) }; return l }
    /** The step that comes closest to making a difference of [gap] points even for somebody of [level]. */
    fun advised(gap: Int, clock: Boolean, level: Int = HELP_LEVEL): Int = if (helpWorth.isNotEmpty()) (Helping.NONE..Helping.MOST).minByOrNull { kotlin.math.abs(helpWorth(it, level) - gap) }!!
        else if (gapCards(gap, clock) == 0) Helping.NONE else (upgradeGap.indexOfLast { gap >= it.first } + Helping.SOME).coerceAtMost(Helping.ALL)
    /** No help closes this difference: more than 100 points stay. Known only once it was measured. */
    fun tooFar(gap: Int, level: Int): Boolean = helpWorth.isNotEmpty() && gap - helpWorth(Helping.MOST, level) > 100
    /** The number that grows with the [version] of [card] ([upgrades]). */
    fun power(card: CardType, version: Int): Int = if (version >= 2) upgrades[card]?.getOrNull(version - 2) ?: power(card, 1) else when (card) {
        CardType.MARCHING_ORDERS -> marchTurns; CardType.PAYDAY -> payTurns; CardType.TREASURE_CHEST -> chestGems; CardType.THREE_DOORS -> 0; else -> 1 }
    /** The highest numbers that are low and high on the die of [version]; what is above is the top. */
    fun luck(version: Int): Pair<Int, Int> = if (version < 2) d20LowMax to 19 else luckUp[version - 2]
    /** How long the Shield of [version] lasts: up to this number, so many turns. */
    fun shieldDie(version: Int): List<Pair<Int, Int>> = if (version < 2 || shieldDie.isEmpty()) shieldDie else shieldDieUp[version - 2].zip(shieldDie.map { it.second })

    fun learnerStrongSide(setup: GameSetup): Boolean? =
        if (!setup.tutored) null
        // Against Maia: she is the strong side, with cards or without.
        else if (setup.white.kind != setup.black.kind) setup.white.kind == PlayerKind.MAIA
        else if (setup.white.help.cards && !setup.black.help.cards) false
        else if (setup.black.help.cards && !setup.white.help.cards) true else null
}
