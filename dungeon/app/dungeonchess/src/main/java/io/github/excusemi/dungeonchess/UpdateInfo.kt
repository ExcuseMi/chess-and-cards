package io.github.excusemi.dungeonchess

import org.json.JSONObject

/** The update.json of the download server. [url] is relative to it. */
data class UpdateInfo(val versionCode: Int, val versionName: String, val url: String, val notes: Map<String, String>, /** Of the APK; only GitHub's has it. */ val sha256: String? = null, /** Number of a version to try; 0: a real one. */ val trial: Int = 0) {
    /** [mine]: the number of the version to try that runs now, 0 for a real one: that never goes to one to try. */
    fun newerThan(installed: Long, mine: Int = 0) = versionCode > installed && (trial == 0 || mine > 0) || mine > 0 && versionCode.toLong() == installed && trial > mine

    /** The note in [language], else English. */
    fun note(language: String) = notes[language] ?: notes["en"] ?: ""

    companion object {
        /** "0.15.21-test8": 8; a real version: 0. */
        fun trialOf(name: String) = Regex("-test(\\d+)$").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        /** What to offer: the first that is newer, in the order of the addresses; else the first answer. */
        fun best(found: List<Pair<String, UpdateInfo>>, installed: Long, mine: Int) = found.firstOrNull { it.second.newerThan(installed, mine) } ?: found.firstOrNull()
        /** null when [text] is not a usable update.json. */
        fun parse(text: String): UpdateInfo? = runCatching {
            val json = JSONObject(text)
            val notes = json.optJSONObject("notes")
            UpdateInfo(
                json.getInt("versionCode"),
                json.getString("versionName"),
                json.getString("url"),
                notes?.keys()?.asSequence()?.associateWith { notes.getString(it) } ?: emptyMap(),
                json.optString("sha256").ifEmpty { null },
                json.optInt("trial"),
            )
        }.getOrNull()
    }
}
