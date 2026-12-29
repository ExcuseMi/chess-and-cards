package io.github.excusemi.dungeonchess

import org.json.JSONObject

/** The version.json of the download server. [url] is relative to it. */
data class UpdateInfo(val versionCode: Int, val versionName: String, val url: String, val notes: Map<String, String>, /** Of the APK; only GitHub's has it. */ val sha256: String? = null) {
    fun newerThan(installed: Long) = versionCode > installed

    /** The note in [language], else English. */
    fun note(language: String) = notes[language] ?: notes["en"] ?: ""

    companion object {
        /** null when [text] is not a usable version.json. */
        fun parse(text: String): UpdateInfo? = runCatching {
            val json = JSONObject(text)
            val notes = json.optJSONObject("notes")
            UpdateInfo(
                json.getInt("versionCode"),
                json.getString("versionName"),
                json.getString("url"),
                notes?.keys()?.asSequence()?.associateWith { notes.getString(it) } ?: emptyMap(),
                json.optString("sha256").ifEmpty { null },
            )
        }.getOrNull()
    }
}
