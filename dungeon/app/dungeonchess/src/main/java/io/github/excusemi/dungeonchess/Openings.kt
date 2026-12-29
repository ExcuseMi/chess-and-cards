package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor

/** One name of the list. "Italian Game: Evans Gambit, Pierce Defence": the opening, then which of its kinds. */
data class Opening(val eco: String, val name: String) {
    /** The opening by itself: "Italian Game". */
    val family get() = if ("London System" in name) "London System" else name.substringBefore(':').substringBefore(',').trim()
    /** Not worth a word during a game: every game begins like that. */
    val plain get() = family in PLAIN
    private companion object { val PLAIN = setOf("King's Pawn Game", "Queen's Pawn Game", "King's Pawn Opening", "King's Knight Opening", "Queen's Pawn", "Formation", "Pseudo Queen's Indian Defence") }
}

/** Which opening is on the board, from the position alone, so another order of the moves counts too. The list of lichess (CC0), made by dungeon/tools/openings.py. */
class Openings private constructor(private val at: Map<String, Opening>, /** Every name once, with the shortest way to it. */ val lines: List<Line>) {
    data class Line(val eco: String, val name: String, val moves: List<String>)
    val size get() = at.size
    fun of(p: ChessPosition): Opening? = at[p.placement + if (p.sideToMove == PieceColor.WHITE) " w" else " b"]

    companion object {
        const val FILE = "openings.txt"
        /** Read once, away from the screen's thread; until then no name is known. */
        @Volatile var book: Openings? = null
        fun parse(text: String): Openings {
            val names = ArrayList<Opening>(); val lines = LinkedHashMap<String, Line>(); val at = HashMap<String, Opening>(8192); var second = false
            for (l in text.lineSequence()) { val i = l.indexOf('\t')
                if (i < 0) { if (names.isNotEmpty()) second = true; continue }
                if (!second) l.split('\t').let { x -> names += Opening(x[0], x[1]); val m = x.getOrElse(2) { "" }.split(' ').filter { it.isNotEmpty() }; if ((lines[x[1]]?.moves?.size ?: 99) > m.size) lines[x[1]] = Line(x[0], x[1], m) } else at[l.substring(0, i)] = names[l.substring(i + 1).toInt()] }
            return Openings(at, lines.values.toList())
        }
        fun load(c: android.content.Context) { if (book == null) runCatching { c.assets.open(FILE).use { it.readBytes().decodeToString() } }.onSuccess { book = parse(it) } }
        /** In the language of the app where it has a name of its own there; else as in the list. */
        fun word(c: android.content.Context, family: String): String = (Texts.at(c, "openings") as? org.json.JSONObject)?.optString(family)?.takeIf { it.isNotEmpty() } ?: family
    }
}

/**
 * Where the openings of the list go on from a position, move by move, the most played first: made by dungeon/tools/openings_next.py.
 * How often is what a network that learned from games of people expects of them, not a count.
 */
class OpeningsNext private constructor(private val names: List<String>, private val at: Map<String, String>) {
    /** [name]: what the opening is called after the move, null: as before; with a ":" before it one of the kinds of the opening it already is. [then]: the best known ones it can still become, two at most. */
    data class Step(val uci: String, val name: String?, val then: List<String>)
    fun of(p: ChessPosition): List<Step> = at[p.placement + if (p.sideToMove == PieceColor.WHITE) " w" else " b"]?.split(' ').orEmpty().map { x ->
        x.split('=').let { (u, _, own, then) -> Step(u, own.toIntOrNull()?.let(names::get), then.split(',').mapNotNull { it.toIntOrNull()?.let(names::get) }) } }

    companion object {
        const val FILE = "openings_next.txt"
        @Volatile var book: OpeningsNext? = null
        fun parse(text: String): OpeningsNext {
            val names = ArrayList<String>(); val at = HashMap<String, String>(16384); var second = false
            for (l in text.lineSequence()) if (l.isEmpty()) second = true else if (!second) names += l else l.indexOf('\t').let { at[l.substring(0, it)] = l.substring(it + 1) }
            return OpeningsNext(names, at)
        }
        fun load(c: android.content.Context) { if (book == null) runCatching { c.assets.open(FILE).use { it.readBytes().decodeToString() } }.onSuccess { book = parse(it) } }
    }
}
