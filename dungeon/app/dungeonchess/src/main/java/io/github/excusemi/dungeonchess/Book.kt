package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor

/**
 * The small opening book (dungeon/OPENINGS.md): for each opening the positions people of these levels really reach, with one good move.
 * Made and measured by dungeon/tools/measure/openings.py: no move costs more than half a pawn, and it is silent as soon as the player is ahead.
 */
class Book private constructor(private val at: Map<String, Map<String, String>>, private val forks: Map<String, List<Answer>>) {
    /** One answer to a question: the move, its text ("book_name_x", "book_why_x") and the openings it leads to. [text] null: the only way on, no question. */
    data class Answer(val uci: String, val text: String?, val ids: Set<String>)
    val ids get() = at.keys
    /** Whose opening [id] is. */
    fun side(id: String) = if (at[id]?.keys?.firstOrNull()?.endsWith(" w") == true) PieceColor.WHITE else PieceColor.BLACK
    val positions get() = at.flatMap { it.value.entries }.map { it.key to it.value } + forks.flatMap { (k, l) -> l.map { k to it.uci } }

    /** What the book says here to who follows [ids]: up to three answers, or the one next move. */
    fun at(p: ChessPosition, ids: Set<String>): List<Answer> {
        val k = key(p)
        forks[k]?.mapNotNull { a -> a.ids.intersect(ids).takeIf { it.isNotEmpty() }?.let { a.copy(ids = it) } }?.takeIf { it.size > 1 }?.let { return it }
        // Different openings with the same move stay together; with another move the first one is shown, and the other is still in the book.
        return ids.sortedBy { at.keys.indexOf(it) }.mapNotNull { id -> at[id]?.get(k)?.let { it to id } }.groupBy({ it.first }, { it.second }).map { (m, l) -> Answer(m, null, l.toSet()) }
    }
    /** Where somebody stands in the book. [kept]: how many own moves came from it. */
    data class Place(val ids: Set<String>, val kept: Int = 0, val left: Boolean = false) {
        fun save(): org.json.JSONObject = org.json.JSONObject().put("ids", ids.joinToString(",")).put("kept", kept).put("left", left)
        companion object { fun of(o: org.json.JSONObject) = Place(o.optString("ids").split(',').filter { it.isNotEmpty() }.toSet(), o.optInt("kept"), o.optBoolean("left")) }
    }
    /** [want]: the opening somebody chose before the game. */
    fun start(want: String? = null) = Place(if (want in at) setOf(want!!) else at.keys)
    /** As [at]; when the chosen opening does not fit what the other side began with, the whole book is open again. */
    fun at(p: ChessPosition, place: Place): List<Answer> = at(p, place.ids).ifEmpty { if (place.kept == 0 && place.ids.size < at.size) at(p, at.keys) else emptyList() }
    /** After the own move [uci] in [p]. Out of the book is out of it for this game. */
    fun after(was: Place, p: ChessPosition, uci: String): Place {
        if (was.left) return was
        val a = at(p, was).firstOrNull { it.uci == uci } ?: return was.copy(left = true)
        return Place(a.ids, was.kept + 1)
    }

    companion object {
        /** The openings are shown or not, each kind of game for itself: in Classic only when asked for (owner, 12-30). */
        fun key(m: Mode) = if (m == Mode.CLASSIC) "book_classic" else "book"
        fun shown(p: android.content.SharedPreferences, m: Mode) = p.getBoolean(key(m), m != Mode.CLASSIC)
        /** With two players each side for itself (owner, 12-30): nobody, White, Black, both. Until it is chosen: both or nobody, as in a game alone. */
        val SIDES = listOf(emptySet(), setOf(PieceColor.WHITE), setOf(PieceColor.BLACK), PieceColor.entries.toSet())
        private fun keyTwo(m: Mode) = key(m) + "_two"
        fun sides(p: android.content.SharedPreferences, m: Mode) = SIDES[p.getInt(keyTwo(m), if (shown(p, m)) 3 else 0).coerceIn(0, 3)]
        /** Somebody said yes or no already: the first game does not ask again. */
        fun chosen(p: android.content.SharedPreferences, m: Mode, two: Boolean) = p.contains(key(m)) || two && p.contains(keyTwo(m))
        fun choose(p: android.content.SharedPreferences, m: Mode, two: Boolean, i: Int) = p.edit().apply { if (two) putInt(keyTwo(m), i) else putBoolean(key(m), i > 0) }.putInt("book_own", 0).apply()
        const val FILE = "book.txt"
        /** Openings of Black that are his own choice, as the list of names calls them. */
        val OWN = mapOf("caro" to "Caro-Kann Defence", "scandinavian" to "Scandinavian Defence", "kings_indian" to "King's Indian Defence")
        /** Read once, away from the screen's thread. */
        @Volatile var book: Book? = null
        private fun key(p: ChessPosition) = p.placement + if (p.sideToMove == PieceColor.WHITE) " w" else " b"
        fun parse(text: String): Book {
            val at = LinkedHashMap<String, HashMap<String, String>>(); val forks = HashMap<String, List<Answer>>(); var now = HashMap<String, String>()
            for (l in text.lineSequence()) when {
                l.isBlank() -> {}
                l[0] == '?' -> forks[l.substring(1).substringBefore('\t')] = l.substringAfter('\t').split(' ').map { x -> x.split('=').let { Answer(it[0], it[1], it[2].split(',').toSet()) } }
                l[0] == '@' -> now = at.getOrPut(l.drop(1)) { HashMap() }
                else -> now[l.substringBefore('\t')] = l.substringAfter('\t')
            }
            return Book(at, forks)
        }
        fun load(c: android.content.Context) { if (book == null) runCatching { c.assets.open(FILE).use { it.readBytes().decodeToString() } }.onSuccess { book = parse(it) } }
    }
}
