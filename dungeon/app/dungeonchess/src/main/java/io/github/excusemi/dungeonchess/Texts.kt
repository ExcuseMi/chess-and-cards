package io.github.excusemi.dungeonchess

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** Game texts from dungeon/texts/<lang>.json (assets/texts), by the app's language, English as fallback. */
object Texts {
    private var cache: Pair<String, JSONObject?>? = null
    private val last = HashMap<String, Int>()
    private val rnd = Random(System.nanoTime())
    /** Where the last line that was picked stands: its list and its place in it. */
    var from: Pair<String, Int>? = null; private set

    fun get(context: Context): JSONObject? {
        val lang = context.resources.configuration.locales[0].language
        cache?.let { (l, j) -> if (l == lang) return j }
        val j = listOf(lang, "en").firstNotNullOfOrNull { l ->
            runCatching { JSONObject(context.assets.open("texts/$l.json").use { it.readBytes().decodeToString() }) }.getOrNull()
        }
        cache = lang to j
        return j
    }

    fun clear() { from = null }

    /** The value at a dotted [path] ("dm.praise", "cards.seer.name"). */
    fun at(context: Context, path: String): Any? {
        var o: Any? = get(context)
        for (k in path.split('.')) o = (o as? JSONObject)?.opt(k) ?: return null
        return o
    }

    /** A random entry of the list at [path], never the same twice in a row; couplets are joined by a line break. */
    fun pick(context: Context, path: String, vararg args: Pair<String, String>): String? {
        val v = at(context, path); from = if (v is String) path to 0 else null
        val s = if (v is JSONArray) {
            if (v.length() == 0) return null
            var i = rnd.nextInt(v.length())
            if (v.length() > 1 && i == last[path]) i = (i + 1) % v.length()
            last[path] = i; from = path to i
            when (val e = v.get(i)) { is JSONArray -> (0 until e.length()).joinToString("\n") { e.getString(it) }; else -> e.toString() }
        } else v as? String ?: return null
        return args.fold(Boss.fill(s, context)) { acc, (k, x) -> acc.replace("{$k}", x) }
    }
}
