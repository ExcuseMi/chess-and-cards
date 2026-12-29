package io.github.excusemi.dungeonchess.fx.table

import io.github.excusemi.dungeonchess.Ev
import io.github.excusemi.dungeonchess.GameEvent

/**
 * What the boss feels about what has just happened (EMOTIONS.md): never about what could happen, that would give a chance or
 * a danger away. A strong one at most once per three moves; [mood] is the picture after `boss_<id>_`, "" is calm.
 */
class Feelings(private val isBot: (io.github.excusemi.evo.chesscore.PieceColor?) -> Boolean) {
    /** [ms] 0: until something else comes. */
    class Mood(val mood: String, val ms: Long, val strong: Boolean = false)
    private var turns = 0; private var lastStrong = -9; private var lostInARow = 0

    fun of(e: GameEvent): Mood? {
        val hers = isBot(e.side); val roll = e.data["roll"] as? Int
        val m = when (e.id) {
            Ev.GAME_START -> { turns = 0; lastStrong = -9; lostInARow = 0; Mood("", 0) }
            Ev.TURN_CHANGE -> { turns++; null }
            Ev.BOT_THINKING -> Mood("think", 0)
            Ev.BOT_MOVE_SHOWN -> Mood("", 0)
            Ev.CARD_PLAY -> if (hers) Mood("sly", 2600) else Mood("curious", 2200)
            "dragon_steal", "ambush_spring" -> if (hers) Mood("sly", 2600) else Mood("shock", 2400, true)
            Ev.DICE_LAND -> when { roll == 1 -> Mood("laugh", 2600, true); hers && (roll ?: 0) >= 16 -> Mood("happy", 2400, true); !hers && roll == 20 -> Mood("shock", 2600, true); else -> null }
            Ev.CHECK, Ev.DOUBLE_CHECK -> if (hers) null else Mood("shock", 2200, true)
            "capture_queen" -> if (hers) Mood("happy", 2800, true) else Mood("angry", 2800, true)
            "capture_rook", "capture_bishop", "capture_knight" -> if (hers) { lostInARow = 0; Mood("happy", 2400, true) } else if (++lostInARow >= 2) { lostInARow = 0; Mood("angry", 2600, true) } else Mood("worried", 2400)
            Ev.GOOD_MOVE, Ev.BRILLIANT -> if (hers) null else Mood("respect", 2600)
            Ev.STALEMATE -> Mood("laugh", 3000)
            Ev.GAME_END -> if (e.side == null) Mood("curious", 0) else if (hers) Mood("curious", 0) else Mood("sad", 3000)
            else -> null
        } ?: return null
        if (m.strong) { if (turns - lastStrong < 6) return null; lastStrong = turns }
        return m
    }
}
