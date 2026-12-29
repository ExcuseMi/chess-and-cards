// Ported from ChessnutNext (GPL-3.0), lib/services/game_notation_service.dart
// (GameNotationService.buildPgn, _moveText, _escapeHeader, _normalizeFenForHeader).
// The Chess.com compact-capture repair is not ported: our SAN comes from our own generator.
package io.github.excusemi.evo.chesscore

import java.time.LocalDate

object GameNotation {
    fun buildPgn(
        sanMoves: List<String>,
        event: String,
        site: String,
        white: String,
        black: String,
        result: String,
        timeControl: String = "-",
        startFen: String = STANDARD_START_FEN,
        extraHeaders: Map<String, String> = emptyMap(),
        date: LocalDate = LocalDate.now(),
    ): String {
        val dateText = "%04d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth)
        val headers = linkedMapOf(
            "Event" to event, "Site" to site, "Date" to dateText, "Round" to "-",
            "White" to white, "Black" to black, "Result" to result, "TimeControl" to timeControl,
        )
        if (normalizeFen(startFen) != normalizeFen(STANDARD_START_FEN)) {
            headers["SetUp"] = "1"
            headers["FEN"] = startFen
        }
        headers.putAll(extraHeaders)
        val sb = StringBuilder()
        headers.forEach { (k, v) -> sb.append("[$k \"${escapeHeader(v)}\"]\n") }
        sb.append('\n')
        sb.append(moveText(sanMoves, result, startFen))
        return sb.toString()
    }

    fun moveText(sanMoves: List<String>, result: String, startFen: String = STANDARD_START_FEN): String {
        if (sanMoves.isEmpty()) return result
        val fields = startFen.trim().split(Regex("\\s+"))
        var whiteToMove = fields.size < 2 || fields[1] != "b"
        var moveNumber = if (fields.size > 5) (fields[5].toIntOrNull() ?: 1).coerceIn(1, 999999) else 1
        val tokens = mutableListOf<String>()
        sanMoves.forEachIndexed { i, san ->
            if (whiteToMove) tokens.add("$moveNumber.") else if (i == 0) tokens.add("$moveNumber...")
            tokens.add(san)
            if (whiteToMove) whiteToMove = false else { whiteToMove = true; moveNumber++ }
        }
        tokens.add(result)
        return tokens.joinToString(" ")
    }

    private fun escapeHeader(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"")
    private fun normalizeFen(fen: String) = fen.trim().replace(Regex("\\s+"), " ")
}
