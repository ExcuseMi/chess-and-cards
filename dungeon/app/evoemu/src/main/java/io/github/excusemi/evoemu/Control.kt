package io.github.excusemi.evoemu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File

/**
 * Automation: adb shell am broadcast -n io.github.excusemi.evoemu/.Control -a <ACTION> ...
 *  MOVE --es uci e2e4 [--es style hands|instant|slide|victim_first|attacker_first|rook_first|knock|random]
 *  SET --es fen <placement|start|empty>     LIFT --es sq e2     PLACE --es sq e4 --es piece P
 *  LEDS (logs the lit squares)              FAIL --ei n 1 (the next setLed calls throw)   CLEAR (the lights go out, nobody is told)
 *  FLICKER --ez on true                     REPLAY --es path /sdcard/Download/game.log
 */
class Control : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action?.substringAfterLast('.')?.uppercase() ?: return
        Log.i(EmuBoard.TAG, "control $action")
        when (action) {
            "MOVE" -> {
                val uci = intent.getStringExtra("uci") ?: return
                val style = runCatching { Style.valueOf((intent.getStringExtra("style") ?: "hands").uppercase()) }.getOrDefault(Style.HANDS)
                EmuBoard.play(uci, style)
            }
            "SET" -> {
                val fen = when (val f = intent.getStringExtra("fen") ?: "start") { "start" -> Placement.START; "empty" -> "8/8/8/8/8/8/8/8"; else -> f }
                Placement.expand(fen)?.let(EmuBoard::set)
            }
            "LIFT" -> intent.getStringExtra("sq")?.let { val b = EmuBoard.squares.copyOf(); b[Placement.index(it)] = ' '; EmuBoard.set(b) }
            "PLACE" -> {
                val sq = intent.getStringExtra("sq") ?: return
                val p = intent.getStringExtra("piece")?.firstOrNull() ?: return
                val b = EmuBoard.squares.copyOf(); b[Placement.index(sq)] = p; EmuBoard.set(b)
            }
            // One line with the lit squares, for the QA driver.
            "LEDS" -> Log.i(EmuBoard.TAG, "leds " + EmuBoard.leds.withIndex().filter { it.value != 0 }.joinToString(";") { "abcdefgh"[it.index % 8].toString() + (8 - it.index / 8) + "=" + "%06x".format(it.value) })
            "FAIL" -> EmuBoard.failLeds = intent.getIntExtra("n", 1)
            "CLEAR" -> EmuBoard.setLed(null, null, null, null)
            "FLICKER" -> EmuBoard.flicker = intent.getBooleanExtra("on", true)
            "REPLAY" -> intent.getStringExtra("path")?.let { EmuBoard.replay(File(it)) }
        }
    }
}
