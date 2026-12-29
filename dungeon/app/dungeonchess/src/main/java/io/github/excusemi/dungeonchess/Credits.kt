package io.github.excusemi.dungeonchess

/** The LICENSES.md files as data: who made what (the About page) and the complete text in readable blocks (Full licences). */
object Credits {
    sealed interface Block
    data class Head(val text: String) : Block
    data class Para(val text: String) : Block
    /** One row of a table: its first cell, then "column: value" for the others. */
    data class Row(val title: String, val cells: List<Pair<String, String>>) : Block
    data class Code(val text: String) : Block

    data class Source(val name: String, val maker: String, val page: String, val licence: String, val use: String) {
        /** Without what stands between brackets. */
        val short get() = name.replace(Regex("\\s*\\([^)]*\\)"), "").trim()
    }

    enum class Group { MAIA, ENGINE, SOUNDS, FONTS }

    private fun cells(line: String) = line.trim().trim('|').split('|').map { clean(it.trim()) }
    private fun isTable(line: String) = line.trim().startsWith("|")

    /** Markdown marks out, links kept as "text (address)". */
    fun clean(s: String) = s.replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)"), "$1 ($2)").replace("`", "").replace("**", "")

    fun parse(md: String): List<Block> {
        val out = mutableListOf<Block>(); val lines = md.lines(); var i = 0
        while (i < lines.size) {
            val l = lines[i]
            when {
                l.isBlank() -> i++
                l.startsWith("#") -> { out += Head(clean(l.trimStart('#').trim())); i++ }
                l.startsWith("    ") -> { val from = i; while (i < lines.size && lines[i].startsWith("    ")) i++; out += Code(lines.subList(from, i).joinToString("\n") { it.trim() }) }
                isTable(l) -> {
                    val top = cells(l); i++
                    while (i < lines.size && isTable(lines[i])) {
                        val c = cells(lines[i]); i++
                        if (c.all { x -> x.isNotEmpty() && x.all { it in "-: " } }) continue
                        out += Row(c[0], top.zip(c).drop(1))
                    }
                }
                else -> { val from = i; while (i < lines.size && lines[i].isNotBlank() && !lines[i].startsWith("#") && !isTable(lines[i])) i++; out += Para(clean(lines.subList(from, i).joinToString(" ") { it.trim() })) }
            }
        }
        return out
    }

    /** The tables that say who made something. */
    fun sources(md: String): List<Source> = parse(md).filterIsInstance<Row>().mapNotNull { r ->
        val c = r.cells.toMap()
        Source(r.title, c["Author"] ?: return@mapNotNull null, c["Page"].orEmpty(), c["Licence"].orEmpty(), c["Used in"].orEmpty())
    }

    /** [app]: licences/LICENSES.md, [sounds]: that of the built-in sound set. */
    fun groups(app: String, sounds: String): Map<Group, List<Source>> {
        val a = sources(app); val s = sources(sounds)
        return linkedMapOf(Group.MAIA to a.filter { it.use == "maia" }, Group.ENGINE to a.filter { it.use == "engine" },
            Group.SOUNDS to s, Group.FONTS to a.filter { it.use == "fonts" })
    }

    /** A licence text with fixed line ends as paragraphs that fit any width. */
    fun reflow(text: String): String = text.replace("\r", "").split(Regex("\n\\s*\n")).map { p -> p.lines().joinToString(" ") { it.trim() }.trim() }.filter { it.isNotEmpty() && !it.all { c -> c == '-' } }.joinToString("\n\n")

    /** What a licence is called on the About page. */
    fun plain(licence: String) = when (licence) { "CC0 1.0" -> "CC0 (public domain)"; "OFL-1.1" -> "SIL Open Font License 1.1"; else -> licence }

    /** The complete texts behind "Full licences", in order: asset path and title. */
    val TEXTS = listOf("licences/gpl-3.0.txt" to "GNU General Public License 3 (GPL-3.0)", "licences/apache-2.0.txt" to "Apache License 2.0", "licences/mit-onnxruntime.txt" to "MIT License: ONNX Runtime",
        "licences/ofl-cinzel.txt" to "SIL Open Font License 1.1: Cinzel", "licences/ofl-atkinson.txt" to "SIL Open Font License 1.1: Atkinson Hyperlegible")
    val FILES = listOf("licences/LICENSES.md", "sounds/default/LICENSES.md", "sounds/table/LICENSES.md")
}
