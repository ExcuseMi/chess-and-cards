package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.excusemi.dungeonchess.fx.ui21.Enamel
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** A player's [Course]: the level as a line, under it what was won (up), lost (down) and drawn (on the middle line). Swiping goes back in time, a tap picks a column. */
@SuppressLint("ViewConstructor")
class CourseView(context: Context, private val course: Course, private val picked: (Course.Column?) -> Unit) : View(context) {
    private var back = 0; private var chosen: Int? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textSize = U.px(24); color = U.DIM }
    private val all = course.columns
    init { background = PanelDrawable(Painted.Face.SOFT); contentDescription = "course"; isClickable = true }
    val first get() = course.first(back)
    /** Few columns stay at the left and keep a normal width. */
    private val slots = all.size.coerceIn(6, course.zoom.wide)
    val shown get() = all.subList(first, minOf(all.size, first + course.zoom.wide))
    private val lined = all.any { it.level != null }
    private val left get() = U.px(if (lined) 96 else 40); private val right get() = width - U.px(36)
    private val step get() = (right - left) / slots
    private fun x(i: Int) = left + step * (i + 0.5f)

    override fun onDraw(c: Canvas) {
        val l = shown; val top = U.px(40); val axis = height - U.px(64); val barsTop = if (lined) axis - U.px(150) else top; val mid = (barsTop + axis) / 2
        // The picked column, behind everything.
        chosen?.let { val i = it - first; if (i in l.indices) Enamel.light(c, x(i), step.coerceIn(U.px(36), U.px(64)), top - U.px(20), height - U.px(18)) }
        if (lined) line(c, l, top, barsTop - U.px(34))
        val most = all.maxOf { maxOf(it.won + it.drawn / 2f, it.lost + it.drawn / 2f) }.coerceAtLeast(1f); val unit = (axis - barsTop) / 2 / most; val w = (step * 0.62f).coerceAtMost(U.px(34)) / 2
        p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0x8C000000.toInt(); c.drawLine(left, mid, right, mid, p); p.style = Paint.Style.FILL
        for ((i, k) in l.withIndex()) {
            val d = unit * k.drawn / 2f; val gap = U.px(1.5f)
            fun bar(a: Float, b: Float, m: Meaning) = Enamel.bar(c, x(i) - w, a, x(i) + w, b, m.calm)
            if (k.drawn > 0) minOf(d, U.px(9)).let { if (course.zoom == Course.Zoom.GAMES) bar(mid - it, mid + it, Meaning.YOURS) else bar(mid - d, mid + d, Meaning.YOURS) }
            if (k.won > 0) bar(mid - d - unit * k.won, mid - d - gap, Meaning.GOOD)
            if (k.lost > 0) bar(mid + d + gap, mid + d + unit * k.lost, Meaning.DANGER)
        }
        // When: never closer than the words are wide.
        t.textAlign = Paint.Align.CENTER; var free = U.px(20); val words = l.map { word(it) }
        val every = ceil((words.maxOfOrNull { t.measureText(it) } ?: 0f).plus(U.px(18)) / step).toInt().coerceAtLeast(1)
        // The chosen one always has its name, lit; a neighbour makes room.
        fun at(i: Int, h: Float) = x(i).coerceIn(U.px(20) + h, width - U.px(24) - h)
        val lit = chosen?.let { it - first }?.takeIf { it in l.indices }; val mine = lit?.let { val h = t.measureText(words[it]) / 2; at(it, h).let { m -> m - h - U.px(14)..m + h + U.px(14) } }
        lit?.let { t.color = 0xFFFFE9BF.toInt(); c.drawText(words[it], at(it, t.measureText(words[it]) / 2), axis + U.px(36), t) }
        t.color = if (lit == null) U.DIM else 0xFFA89B80.toInt()
        for (i in l.indices) if (i != lit && i % every == 0 && (i == 0 || words[i] != words[i - every])) { val h = t.measureText(words[i]) / 2; val at = at(i, h); if (at - h >= free && (mine == null || at + h < mine.start || at - h > mine.endInclusive)) { c.drawText(words[i], at, axis + U.px(36), t); free = at + h + U.px(14) } }
        // More to the left or the right.
        if (first > 0) arrow(c, U.px(18), mid, -1); if (back > 0) arrow(c, width - U.px(16), mid, 1)
    }

    private fun line(c: Canvas, l: List<Course.Column>, top: Float, bottom: Float) {
        val before = if (first > 0) all[first - 1].level else course.began.takeIf { l.firstOrNull()?.fresh == true }
        val seen = l.mapNotNull { it.level } + listOfNotNull(before); if (seen.isEmpty()) return
        // Whole fifties, also in the middle, at least a hundred high: a few points up and down are not a mountain.
        var low = floor(seen.min() / 50f) * 50; var high = ceil(seen.max() / 50f) * 50; while (high - low < 100) { high += 50; if (high - low < 100 && low >= 50) low -= 50 }
        if ((high - low) % 100 != 0f) { if (low >= 50) low -= 50 else high += 50 }
        fun y(v: Int) = bottom - (bottom - top) * (v - low) / (high - low)
        t.textAlign = Paint.Align.RIGHT; t.color = U.DIM
        for (v in listOf(low, (low + high) / 2, high)) { val h = y(v.roundToInt()); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(1.5f); p.color = 0x1AFFFFFF; c.drawLine(left, h, right, h, p); c.drawText("${v.roundToInt()}", left - U.px(12), h + t.textSize * 0.36f, t) }
        path.rewind(); var on = false
        before?.let { path.moveTo(left, y(it)); on = true }
        for ((i, k) in l.withIndex()) k.level?.let { if (on) path.lineTo(x(i), y(it)) else { path.moveTo(x(i), y(it)); on = true } }
        Enamel.line(c, path)
        for ((i, k) in l.withIndex()) if (k.fresh) Enamel.point(c, x(i), y(k.level!!), lit = chosen == first + i)
    }
    private fun arrow(c: Canvas, x: Float, y: Float, way: Int) { val s = U.px(12); path.rewind(); path.moveTo(x - way * s / 2, y - s); path.lineTo(x + way * s / 2, y); path.lineTo(x - way * s / 2, y + s); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(5); p.color = U.BONE; c.drawPath(path, p) }
    private fun word(k: Course.Column) = day(if (course.zoom == Course.Zoom.MONTHS) "MMM" else "d MMM", k.start).trimEnd('.')
    private fun day(form: String, at: Long) = DateFormat.format(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], form), at).toString()

    /** "March: 12 won, 9 lost, level 740"; without a choice what the page shows now. */
    fun said(): String {
        val k = chosen?.let { all[it] }; val l = if (k != null) listOf(k) else shown
        val won = l.sumOf { it.won }; val lost = l.sumOf { it.lost }; val drawn = l.sumOf { it.drawn }
        val value = (k ?: l.lastOrNull())?.level?.let { context.getString(R.string.rating_seat, it).replaceFirstChar(Char::lowercase) }
        if (k != null && course.zoom == Course.Zoom.GAMES) return day("d MMM", k.start) + ": " + listOfNotNull(context.getString(if (k.won > 0) R.string.game_won else if (k.lost > 0) R.string.game_lost else R.string.game_draw).lowercase(),
            value?.takeIf { k.fresh }?.let { it + (k.games.single().by?.let { b -> if (b < 0) " (\u2212${-b})" else " (+$b)" } ?: "") }).joinToString(", ")
        val sum = listOfNotNull(context.getString(R.string.course_won, won), context.getString(R.string.course_lost, lost), context.resources.getQuantityString(R.plurals.course_drawn, drawn, drawn).takeIf { drawn > 0 })
        if (k == null) return sum.joinToString(", ")
        val year = Calendar.getInstance().let { n -> val now = n.get(Calendar.YEAR); n.timeInMillis = k.start; n.get(Calendar.YEAR) != now }
        val name = if (course.zoom == Course.Zoom.MONTHS) day(if (year) "LLLL y" else "LLLL", k.start) else context.getString(R.string.course_week, day("d MMM", k.start))
        return name.replaceFirstChar(Char::uppercase) + ": " + if (k.games.isEmpty()) context.getString(R.string.course_none) else (sum + listOfNotNull(value)).joinToString(", ")
    }

    private var down = 0f; private var was = 0; private var swiping = false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = e.x; was = back; swiping = false }
            MotionEvent.ACTION_MOVE -> {
                if (!swiping && abs(e.x - down) > ViewConfiguration.get(context).scaledTouchSlop) { swiping = true; parent.requestDisallowInterceptTouchEvent(true) }
                if (swiping) { val n = (was + ((e.x - down) / step).roundToInt()).coerceIn(0, course.far); if (n != back) { back = n; invalidate(); if (chosen == null) picked(null) } }
            }
            MotionEvent.ACTION_UP -> if (!swiping) { val i = ((e.x - left) / step).let { floor(it).toInt() }; val n = (first + i).takeIf { i in shown.indices }; chosen = if (n == chosen) null else n; invalidate(); picked(chosen?.let { all[it] }); performClick() }
        }
        return true
    }
    override fun performClick(): Boolean = super.performClick()
}
