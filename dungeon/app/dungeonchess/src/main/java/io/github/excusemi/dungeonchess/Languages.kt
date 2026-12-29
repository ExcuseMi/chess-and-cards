package io.github.excusemi.dungeonchess

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.xmlpull.v1.XmlPullParser
import java.text.Collator
import java.util.Locale

/** The languages of the app: the lines of res/xml/locales_config.xml, which Android reads too. A new one is its values- folder, its file in texts/ and a line there. */
object Languages {
    class Language(val tag: String) {
        /** By its own name: "Nederlands". */
        val name: String = Locale.forLanguageTag(tag).let { l -> l.getDisplayName(l).replaceFirstChar { it.titlecase(l) } }
    }
    fun all(c: Context): List<Language> {
        val tags = ArrayList<String>(); val x = c.resources.getXml(R.xml.locales_config)
        while (x.next() != XmlPullParser.END_DOCUMENT) if (x.eventType == XmlPullParser.START_TAG && x.name == "locale") x.getAttributeValue("http://schemas.android.com/apk/res/android", "name")?.let { tags += it }
        x.close(); return sorted(tags)
    }
    fun sorted(tags: List<String>) = Collator.getInstance(Locale.ROOT).let { by -> tags.map(::Language).sortedWith { a, b -> by.compare(a.name, b.name) } }
    /** The one of [all] that [tag] means: "nl-BE" is Nederlands. */
    fun find(all: List<Language>, tag: String) = all.firstOrNull { it.tag.equals(tag, true) } ?: Locale.forLanguageTag(tag).language.let { l -> all.firstOrNull { l.isNotEmpty() && Locale.forLanguageTag(it.tag).language == l } }
    /** The chosen one; null: as the device has it. */
    fun chosen(all: List<Language>) = AppCompatDelegate.getApplicationLocales().let { if (it.isEmpty) null else find(all, it[0]!!.toLanguageTag()) }
    /** What the app speaks when nothing is chosen: the first language of the device that we have, else English. */
    fun ofDevice(all: List<Language>, device: List<String>) = device.firstNotNullOfOrNull { find(all, it) } ?: all.first { it.tag == "en" }
    fun device(c: Context): List<String> {
        val l = if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).systemLocales else Resources.getSystem().configuration.locales
        return (0 until l.size()).map { l[it].toLanguageTag() }
    }
    fun choose(tag: String?) = AppCompatDelegate.setApplicationLocales(if (tag == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
}
