package io.github.excusemi.dungeonchess

/** A [Msg] as a sentence. The one place where its arguments (card_x, piece_x, idea names) become words, so no key ever reaches the screen. */
object MsgText {
    /** What the hands do is said otherwise when the pieces are moved on the screen: then nothing is lifted. */
    val SCREEN = setOf("msg_now_turn", "msg_now_turn_white", "msg_now_turn_black", "msg_now_question", "msg_now_ball", "msg_q_danger", "msg_task_shield", "msg_task_shield_one", "status_shield_info")
    fun name(k: String, screen: Boolean) = if (screen && k in SCREEN) k + "_screen" else k
    fun of(context: android.content.Context, m: Msg) = text(m) { key -> val k = name(key, AidlBoard.touch(context)); if (k.startsWith("opening:")) Openings.word(context, k.drop(8)) else context.resources.getIdentifier(k, "string", context.packageName).takeIf { it != 0 }?.let { context.say(it) } }

    /** [get]: the raw string with that name, or null. */
    fun text(m: Msg, get: (String) -> String?): String {
        val s = Dots.icons(get("msg_" + m.key) ?: return "msg_" + m.key)
        if (m.args.isEmpty()) return s
        val t = String.format(java.util.Locale.getDefault(), s, *m.args.mapIndexed { i, a -> word(a, get).let { w -> if (w is String && a is String && a.startsWith("piece_the_") && Regex("[.!?] %${i + 1}\\$").containsMatchIn(s)) w.replaceFirstChar { it.uppercase() } else w } }.toTypedArray())
        // A sentence that begins with a piece begins with a capital.
        val first = Regex("^%(\\d)\\$").find(s)?.let { m.args.getOrNull(it.groupValues[1].toInt() - 1) }
        return if (first is Pieces || (first as? String)?.startsWith("piece_the_") == true) Regex("^[^\\p{L}]*\\p{L}").replace(t) { it.value.uppercase() } else t
    }

    private val SQUARES = Regex("[a-h][1-8](\\W+[a-h][1-8])*")
    private fun word(a: Any, get: (String) -> String?): Any = when {
        a is Msg -> text(a, get)
        a is Aims -> a.list.mapIndexed { i, x -> Dots.of(i) + String.format(get(if (x.squares.size == 1) "aim_one" else "aim_more") ?: "%1\$s %2\$s", get("piece_" + x.piece.lowercaseChar()) ?: "", Squares.show(x.square), x.squares.size) }.joinToString("\n")
        // Three or more with their dots: short, or it does not fit ("paard b1, loper c1, loper f1").
        a is Pieces && a.dots && a.list.size > 2 -> a.list.mapIndexed { i, (p, sq) -> Dots.of(i) + word("piece_$p", get) + "\u00a0" + Squares.show(sq) }.joinToString()
        a is Pieces && a.bare -> (a.list.map { (p, sq) -> if (a.list.size + a.more > 1) word("piece_$p", get).toString() + "\u00a0" + Squares.show(sq) else String.format(get("piece_on") ?: "%1\$s %2\$s", word("piece_$p", get), Squares.show(sq)) } + listOfNotNull(if (a.more > 0) String.format(get("word_more") ?: "+%1\$d", a.more) else null))
            .let { l -> if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " " + (get("word_and") ?: "+") + " " + l.last() }
        a is Pieces -> a.list.mapIndexed { i, (p, sq) -> (if (a.dots) Dots.of(i) else "") + String.format(get("piece_on") ?: "%1\$s %2\$s", word("piece_the_$p", get), Squares.show(sq)) }
            .let { l -> if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " " + (get("word_and") ?: "+") + " " + l.last() }
        a !is String -> a
        SQUARES.matches(a) -> Squares.show(a)
        a.startsWith("why:") -> a.split(':').let { text(Msg("why_" + it[1], it.drop(2).map { p -> "piece_the_$p" }), get) }
        a.startsWith("word_") -> Dots.icons(get(a) ?: a)
        a.startsWith("card_") -> get(a) ?: a
        a.startsWith("opening:") -> get(a) ?: a.drop(8)
        a.startsWith("bot_") -> get("bot_help_" + a.drop(4)) ?: a
        // A piece in the middle of a sentence: "paard", or "het paard" with its article.
        a.startsWith("piece_") -> (get(a) ?: a).replaceFirstChar { it.lowercase() }
        else -> get("idea_name_$a") ?: a
    }
}

/** How a square is written for a player: "G5". The one place; games on file, logs and the board keep "g5". */
object Squares {
    private val ONE = Regex("\\b[a-h][1-8]\\b")
    fun show(t: String) = ONE.replace(t) { it.value.uppercase() }
}

/** The dot before a piece in a sentence, in the colour of its light. In a text it is a sign of its own; on the screen a coloured circle. */
object Dots {
    private const val FIRST = '\uE001'
    private val signs = Colors.DOTS.indices.map { FIRST + it }
    fun of(n: Int) = signs[n.coerceIn(signs.indices)] + "\u00A0"
    fun plain(t: String) = round(icons(t)).replace(ICON) { "" }
    private fun round(t: String) = signs.fold(t) { s, c -> s.replace(c, '\u25CF') }

    // The small icon before a reason: "[fork] A fork" in the texts (dungeon/LEARN-WHY.md).
    private val NAMES = listOf("check", "take", "threat", "fork", "pin", "save", "place") + Meaning.WORDS.keys + "skewer"; private const val ICON_FIRST = '\uE011'
    private val ICON = Regex("[\uE011-\uE021]\u00A0?"); private val NAMED = Regex("\\[(" + NAMES.joinToString("|") + ")] ?")
    fun icons(t: String) = if ('[' !in t) t else NAMED.replace(t) { m -> (ICON_FIRST + NAMES.indexOf(m.groupValues[1])) + (if (m.value.endsWith(' ') || m.groupValues[1] !in Meaning.WORDS) "\u00A0" else "") }
    /** A square as on the board, in the colour itself instead of its name: "[blue] Put a piece here" (owner, 12-29). */
    private class Tile(val color: Int) : android.text.style.ReplacementSpan() {
        override fun getSize(p: android.graphics.Paint, t: CharSequence, a: Int, b: Int, m: android.graphics.Paint.FontMetricsInt?): Int { m?.let { p.getFontMetricsInt(it) }; return (p.textSize * 0.9f).toInt() }
        override fun draw(c: android.graphics.Canvas, t: CharSequence, a: Int, b: Int, x: Float, top: Int, y: Int, bottom: Int, p: android.graphics.Paint) {
            val s = p.textSize; val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); val l = x + s * 0.03f; val u = y - s * 0.76f; val w = s * 0.84f
            fun box(i: Float, ink: Int) { q.color = ink; c.drawRoundRect(l + i, u + i, l + w - i, u + w - i, s * 0.12f, s * 0.12f, q) }
            box(0f, 0xFF2B1D12.toInt()); box(s * 0.06f, color)
            // Darker inside its edge, as a lit square of the board.
            box(s * 0.16f, darker(color, 0.72f))
        }
        private fun darker(k: Int, f: Float) = android.graphics.Color.rgb((android.graphics.Color.red(k) * f).toInt(), (android.graphics.Color.green(k) * f).toInt(), (android.graphics.Color.blue(k) * f).toInt())
    }
    /** Drawn in the colour of the words, so it reads on parchment and on iron. */
    private class Icon(val name: String) : android.text.style.ReplacementSpan() {
        override fun getSize(p: android.graphics.Paint, t: CharSequence, a: Int, b: Int, m: android.graphics.Paint.FontMetricsInt?): Int { m?.let { p.getFontMetricsInt(it) }; return (p.textSize * 0.95f).toInt() }
        override fun draw(c: android.graphics.Canvas, t: CharSequence, a: Int, b: Int, x: Float, top: Int, y: Int, bottom: Int, p: android.graphics.Paint) {
            val s = p.textSize * 0.9f; val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = p.color; style = android.graphics.Paint.Style.STROKE; strokeWidth = s * 0.115f; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND }
            c.save(); c.translate(x, y - s * 0.84f); val w = android.graphics.Path()
            fun line(vararg v: Float) { w.moveTo(v[0] * s, v[1] * s); for (i in 2 until v.size step 2) w.lineTo(v[i] * s, v[i + 1] * s) }
            when (name) {
                // The cross and crown of a king.
                "check" -> { line(0.5f, 0.06f, 0.5f, 0.38f); line(0.36f, 0.19f, 0.64f, 0.19f); line(0.2f, 0.92f, 0.12f, 0.5f, 0.5f, 0.4f, 0.88f, 0.5f, 0.8f, 0.92f, 0.2f, 0.92f) }
                "take" -> { line(0.18f, 0.18f, 0.82f, 0.82f); line(0.82f, 0.18f, 0.18f, 0.82f) }
                "threat" -> { w.addCircle(0.5f * s, 0.5f * s, 0.28f * s, android.graphics.Path.Direction.CW); line(0.5f, 0.06f, 0.5f, 0.32f); line(0.5f, 0.68f, 0.5f, 0.94f); line(0.06f, 0.5f, 0.32f, 0.5f); line(0.68f, 0.5f, 0.94f, 0.5f) }
                // From one piece to two others.
                "fork" -> { line(0.5f, 0.94f, 0.5f, 0.6f, 0.16f, 0.14f); line(0.5f, 0.6f, 0.84f, 0.14f); line(0.14f, 0.38f, 0.16f, 0.14f, 0.38f, 0.2f); line(0.62f, 0.2f, 0.84f, 0.14f, 0.86f, 0.38f) }
                "pin" -> { line(0.3f, 0.08f, 0.7f, 0.08f); line(0.38f, 0.08f, 0.36f, 0.42f, 0.2f, 0.6f, 0.8f, 0.6f, 0.64f, 0.42f, 0.62f, 0.08f); line(0.5f, 0.6f, 0.5f, 0.96f) }
                // One line through two.
                "skewer" -> { line(0.08f, 0.92f, 0.92f, 0.08f); line(0.66f, 0.08f, 0.92f, 0.08f, 0.92f, 0.34f); w.addCircle(0.34f * s, 0.66f * s, 0.15f * s, android.graphics.Path.Direction.CW); w.addCircle(0.62f * s, 0.38f * s, 0.12f * s, android.graphics.Path.Direction.CW) }
                "save" -> line(0.5f, 0.06f, 0.86f, 0.2f, 0.82f, 0.6f, 0.5f, 0.94f, 0.18f, 0.6f, 0.14f, 0.2f, 0.5f, 0.06f)
                else -> { line(0.5f, 0.92f, 0.5f, 0.1f); line(0.2f, 0.4f, 0.5f, 0.1f, 0.8f, 0.4f) }
            }
            c.drawPath(w, q); c.restore()
        }
    }

    /** With a dark rim: yellow and light blue have to be seen on parchment too. */
    private class Dot(val color: Int) : android.text.style.ReplacementSpan() {
        override fun getSize(p: android.graphics.Paint, t: CharSequence, a: Int, b: Int, m: android.graphics.Paint.FontMetricsInt?): Int { m?.let { p.getFontMetricsInt(it) }; return (p.textSize * 0.62f).toInt() }
        override fun draw(c: android.graphics.Canvas, t: CharSequence, a: Int, b: Int, x: Float, top: Int, y: Int, bottom: Int, p: android.graphics.Paint) {
            val s = p.textSize; val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); val cx = x + s * 0.31f; val cy = y - s * 0.34f
            q.color = 0xFF2B1D12.toInt(); c.drawCircle(cx, cy, s * 0.31f, q); q.color = color; c.drawCircle(cx, cy, s * 0.24f, q)
        }
    }
    fun show(raw: String): CharSequence = show1(icons(raw))
    private fun show1(t: String): CharSequence = if (t.none { it in signs } && !ICON.containsMatchIn(t)) t else android.text.SpannableString(round(t)).apply {
        t.forEachIndexed { i, c -> if (c in ICON_FIRST..ICON_FIRST + NAMES.size - 1) setSpan(NAMES[c - ICON_FIRST].let { n -> Meaning.WORDS[n]?.let { Tile(it.screen) } ?: Icon(n) }, i, i + 1, 0) else if (c in signs) setSpan(Dot(Meaning.screen(Colors.DOTS[signs.indexOf(c)])), i, i + 1, 0) }
    }
}
