package io.github.excusemi.dungeonchess

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import io.github.excusemi.evo.chesscore.GameNotation
import io.github.excusemi.evo.chesscore.PieceColor

/** One game as PGN, for Lichess and every other chess program (owner, 2026-12-30). Only when somebody taps. With the names of the players (owner). */
object GameShare {
    /** Battle has captures that miss: no other program can read those. */
    fun can(r: Replay) = !r.setup.battle && r.moves.isNotEmpty()

    fun pgn(r: Replay, name: (PieceColor) -> String): String {
        val san = r.info.optJSONArray("san")?.let { a -> (0 until a.length()).map(a::optString) }.orEmpty()
        val at = java.time.Instant.ofEpochMilli(r.info.optLong("started")).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return GameNotation.buildPgn(sanMoves = r.moves.mapIndexed { i, m -> san.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: m.uci }, event = "Chess & Cards", site = "Home", white = name(PieceColor.WHITE), black = name(PieceColor.BLACK),
            result = r.result?.takeIf { it in setOf("1-0", "0-1", "1/2-1/2") } ?: "*", timeControl = "-", date = at,
            // Written the way every program reads it: in a start of Freestyle the rooks are the only ones there are.
            startFen = r.positions[0].let { p -> if (p.freestyle) p.fen.replaceFirst(" ${p.castling} ", " " + p.castling.map { c -> val k = p.kingSquare(io.github.excusemi.evo.chesscore.pieceColor(c))!![0]; (if (c.lowercaseChar() > k) 'k' else 'q').let { if (c.isUpperCase()) it.uppercaseChar() else it } }.joinToString("") + " ") else p.fen },
            extraHeaders = if (r.setup.freestyle) mapOf("Variant" to "Chess960") else emptyMap())
    }
    /** "The Goat (Level 1000)", a player's own name, or player 1 and 2 without one. */
    fun name(c: Context, r: Replay, side: PieceColor): String = (side == PieceColor.WHITE).let { w -> val p = r.setup[w]
        if (p.kind == PlayerKind.MAIA) r.setup.nameOf(c, w, true) + " (" + c.getString(R.string.rating_seat, p.elo) + ")" else p.name.ifBlank { c.getString(R.string.share_player, if (r.setup.twoHumans) p.slot else 1) } }

    fun copy(c: Context, text: String) = runCatching { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Chess & Cards", text)) }.isSuccess
    fun share(c: Context, text: String) = runCatching { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }.isSuccess
}
