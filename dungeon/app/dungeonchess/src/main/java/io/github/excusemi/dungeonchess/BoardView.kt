package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.evo.chesscore.BoardFen
import kotlin.math.atan2
import kotlin.math.min

/** The board picture: pieces, arrows and glows, and the LEDs as small lights in each square's corner. With [edge] it is the small board next to a text about a position. */
class BoardView(context: Context) : View(context) {
    var placement: CharArray = CharArray(64) { ' ' }
    var marks: List<Mark> = emptyList()
    var leds: IntArray = IntArray(64)
    var check: String? = null
    var lastMove: Pair<String, String>? = null
    var onTap: ((String) -> Unit)? = null
    /** Somebody moves the pieces on this board ([TouchHand]). */
    interface Fingers { fun down(sq: String): Boolean; fun up(sq: String?, dragged: Boolean); /** Square and piece in the hand. */ val held: Pair<Int, Char>? }
    var fingers: Fingers? = null
    private var finger: android.graphics.PointF? = null; private var downAt = android.graphics.PointF(); private var dragged = false; private var holds = false
    private var slides: List<Pair<String, String>> = emptyList(); private var slideAt = 0L
    /** The pieces that stand on their new squares now came from the old ones. */
    fun slide(ways: List<Pair<String, String>>) { slides = ways; slideAt = android.os.SystemClock.uptimeMillis(); invalidate() }
    /** Squares highlighted from the Active panel until [flashUntil] (uptime ms). */
    var flash: List<String> = emptyList()
    var flashUntil = 0L
    /**
     * Two-sided screen: the board turns with White's half ([turn], degrees clockwise; rank 1 toward White) and each
     * piece turns to face its owner ([seat] per colour), so nothing is upside down for either player.
     */
    var turn = 0
    var seat: (Boolean) -> Int = { if (it) 0 else 0 }

    /** The small board: letters and numbers along the edge, in a frame; the squares are [cell] wide then. */
    var edge = false
    /** Seen from Black's side. */
    var black = false
    /** From, to and colour; the last one lies on top. */
    var arrows: List<Triple<String, String, Int>> = emptyList()
    /** The position of [fen], as [black] sees it, with [arrows] and [lit] squares. */
    fun show(fen: String, black: Boolean, arrows: List<Triple<String, String, Int>> = emptyList(), lit: List<Mark> = emptyList()) {
        placement = BoardFen.expand(BoardFen.boardOnly(fen)) ?: placement; this.black = black; this.arrows = arrows
        marks = arrows.flatMap { (a, b, c) -> listOf(Mark(null, a, c), Mark(null, b, c)) } + lit; edge = true; invalidate()
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun art(name: String) = context.resources.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 }?.let { androidx.core.content.ContextCompat.getDrawable(context, it) }
    // The screen board mirrors the real Evo next to it (dungeon/media/evo-reference.jpg): Staunton pieces.
    private val label = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) {
        val ws = MeasureSpec.getSize(w); val hs = MeasureSpec.getSize(h)
        val s = when {
            MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED -> ws
            MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED -> hs
            else -> min(ws, hs)
        }
        setMeasuredDimension(s, s)
    }

    /** The strip with the letters and numbers, and the frame. */
    private val strip get() = if (edge) width * 0.052f else 0f
    private val frame get() = if (edge) width * 0.012f else 0f
    private fun cell() = (width - strip - 2 * frame) / 8f
    private fun col(i: Int) = if (black) 7 - i % 8 else i % 8
    private fun row(i: Int) = if (black) 7 - i / 8 else i / 8
    /** Window point of a square's centre (for Maia's ghost hand). */
    fun squarePoint(sq: String): android.graphics.PointF? = if (!isShown || width == 0) null else center(sq).let { (x, y) -> Look.toWindow(this, x, y) }

    private fun center(sq: String): Pair<Float, Float> {
        val i = BoardFen.index(sq); val c = cell()
        return (col(i) + 0.5f) * c to (row(i) + 0.5f) * c
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.rotate(turn.toFloat(), width / 2f, height / 2f)
        if (edge) rim(canvas)
        canvas.translate(strip + frame, frame)
        drawBoard(canvas)
        canvas.restore()
    }

    /** The frame, and A to H and 1 to 8 as they stand on the board, from this side. */
    private fun rim(canvas: Canvas) {
        val c = cell(); val side = 8 * c + 2 * frame
        paint.style = Paint.Style.FILL; paint.color = 0xFF0C0A0A.toInt(); canvas.drawRect(strip, 0f, strip + side, side, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = frame * 0.4f; paint.color = 0xFF9A7238.toInt(); canvas.drawRect(strip + paint.strokeWidth / 2, paint.strokeWidth / 2, strip + side - paint.strokeWidth / 2, side - paint.strokeWidth / 2, paint); paint.style = Paint.Style.FILL
        val h = strip * 0.74f; rimText.textSize = h
        for (n in 0..7) {
            canvas.drawText("${if (black) n + 1 else 8 - n}", strip * 0.42f, frame + (n + 0.5f) * c + h * 0.36f, rimText)
            canvas.drawText("${if (black) 'H' - n else 'A' + n}", strip + frame + (n + 0.5f) * c, side + strip * 0.80f, rimText)
        }
    }
    private val rimText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFFD9CDB4.toInt(); isFakeBoldText = true }

    private fun drawBoard(canvas: Canvas) {
        val c = cell()
        canvas.save(); if (black) canvas.rotate(180f, 4 * c, 4 * c); PieceArt.board(canvas, context, 8 * c); canvas.restore()
        // Thin ink frame.
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = Look.INK
        if (!edge) canvas.drawRect(1f, 1f, width - 1f, height - 1f, paint); paint.style = Paint.Style.FILL
        // Everything that is marked lies under the pieces: squares first, arrows over them.
        lastMove?.let { (_, to) -> mark(canvas, to, Status.LAST_MOVE.color, 0.7f) }
        for (m in marks) { mark(canvas, m.to, m.color, if (Status.of(m.color)?.soft == true) 0.5f else 1f); m.from?.let { mark(canvas, it, m.color, 0.55f) } }
        val now = android.os.SystemClock.uptimeMillis()
        check?.let { mark(canvas, it, Status.CHECK.color) }
        if (now < flashUntil) { for (sq in flash) mark(canvas, sq, Meaning.YOURS.led); postInvalidateDelayed(100) }
        // What the Evo shows, where no screen mark already is.
        val marked = marks.flatMap { listOfNotNull(it.from, it.to) }.toSet()
        for (i in 0 until 64) if (leds[i] and 0xFFFFFF != 0 && BoardFen.square(i) !in marked) mark(canvas, BoardFen.square(i), leds[i])
        for ((a, b, color) in arrows) arrow(canvas, a, b, color, c)
        label.textSize = c * 0.16f; val evo = PieceArt.look == PieceArt.Look.EVO; val onLight = if (evo) 0xFF3A3D44.toInt() else Look.SQUARE_DARK; val onDark = if (evo) onLight else Look.SQUARE_LIGHT
        // What moves lies over what stands.
        val k = ((now - slideAt) / SLIDE_MS).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; val late = ArrayList<Triple<Char, Pair<Float, Float>, Float>>()
        for (i in 0 until 64) {
            val f = col(i); val r = row(i)
            if (!edge && f == 0) { label.color = if (r % 2 == 0) onLight else onDark; canvas.drawText("${8 - r}", c * 0.04f, r * c + c * 0.2f, label) }
            if (!edge && r == 7) { label.color = if (f % 2 == 1) onLight else onDark; canvas.drawText("${'A' + f}", f * c + c * 0.82f, 8 * c - c * 0.05f, label) }
            // Two-sided: the files once more on Black's edge, facing Black.
            if (turn != 0 && r == 0) {
                label.color = if (f % 2 == 0) onLight else onDark
                canvas.save(); canvas.rotate(180f, f * c + c * 0.5f, c * 0.5f)
                canvas.drawText("${'A' + f}", f * c + c * 0.82f, c - c * 0.05f, label); canvas.restore()
            }
            val p = placement[i]
            if (p != ' ') {
                val extra = (seat(p.isUpperCase()) - turn).toFloat()
                if (extra != 0f) { canvas.save(); canvas.rotate(extra, (f + 0.5f) * c, (r + 0.5f) * c) }
                val way = if (k < 1f) slides.firstOrNull { BoardFen.index(it.second) == i } else null
                if (way != null) { late += Triple(p, center(way.first).let { (x, y) -> x + ((f + 0.5f) * c - x) * k to y + ((r + 0.5f) * c - y) * k }, c); if (extra != 0f) canvas.restore(); continue }
                piece(canvas, p, (f + 0.5f) * c, (r + 0.5f) * c, c)
                if (extra != 0f) canvas.restore()
            }
        }
        for ((p, at, s) in late) facing(canvas, p, at.first, at.second, s)
        if (k < 1f && slides.isNotEmpty()) postInvalidateOnAnimation()
        // In the hand: larger, above the finger, or lifted from its square.
        fingers?.held?.let { (i, p) -> val at = finger
            // Away from who holds it: up for him.
            val up = if ((seat(p.isUpperCase()) - turn + 360) % 360 == 180) -1 else 1
            if (at != null && dragged) facing(canvas, p, at.x - strip - frame, at.y - frame - up * c * 0.7f, c * 1.5f)
            else center(BoardFen.square(i)).let { (x, y) -> facing(canvas, p, x, y - up * c * 0.12f, c * 1.15f) } }
    }
    /** Turned to its own player. */
    private fun facing(canvas: Canvas, p: Char, x: Float, y: Float, s: Float) { val a = (seat(p.isUpperCase()) - turn).toFloat(); if (a == 0f) { piece(canvas, p, x, y, s); return }; canvas.save(); canvas.rotate(a, x, y); piece(canvas, p, x, y, s); canvas.restore() }

    /** A marked square: a frame with a light fill, under the piece ([PieceArt.place] keeps the piece inside it). [rgb] is a light: the screen has its own colour for it ([Meaning]). */
    private fun mark(canvas: Canvas, sq: String, rgb: Int, level: Float = 1f) {
        val c = cell(); val (x, y) = center(sq); val col = PieceArt.ink(Meaning.screen(rgb)); val rim = PieceArt.rim(col)
        val d = c * (0.5f - PieceArt.FRAME_IN - PieceArt.FRAME / 2); val q = c * PieceArt.ROUND; val r = RectF(x - d, y - d, x + d, y + d)
        paint.style = Paint.Style.FILL; paint.color = col; paint.alpha = if (rim != 0) 190 else (PieceArt.fill * level).toInt(); canvas.drawRoundRect(r, q, q, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = c * PieceArt.FRAME; if (rim != 0) paint.color = rim; paint.alpha = (255 * if (rim != 0) maxOf(level, 0.75f) else level).toInt(); canvas.drawRoundRect(r, q, q, paint)
        paint.style = Paint.Style.FILL; paint.alpha = 255
    }

    private fun piece(canvas: Canvas, p: Char, x: Float, y: Float, c: Float) {
        PieceArt.onSquare(canvas, context, p, x, y, c)
    }

    private val arrowPath = Path()
    /**
     * Beside the piece, never on it (owner, 2027-01-01): it starts outside the square of the piece that moves, points at the middle of an empty square or stops
     * before the piece that stands there, and leaves a gap around every piece it passes.
     */
    private fun arrow(canvas: Canvas, from: String, to: String, color: Int, c: Float) {
        val (x1, y1) = center(from); val (x2, y2) = center(to); val all = kotlin.math.hypot(x2 - x1, y2 - y1); if (all == 0f) return
        val dx = (x2 - x1) / all; val dy = (y2 - y1) / all
        // The piece turned to its player: then the direction turns with it.
        fun reach(sq: String, way: Int): Float? { val p = placement[BoardFen.index(sq)]; if (p == ' ') return null
            val a = Math.toRadians(-(seat(p.isUpperCase()) - turn).toDouble()); val s = kotlin.math.sin(a).toFloat(); val k = kotlin.math.cos(a).toFloat()
            return PieceArt.reach(context, p, way * (dx * k - dy * s), way * (dx * s + dy * k), if (way > 0) 0.1f else 0.2f) }
        val ends = setOf(BoardFen.index(from), BoardFen.index(to))
        // Whether a point of its line, [half] to both sides, is clear of the pieces [who].
        fun free(x: Float, y: Float, nx: Float, ny: Float, half: Float, gap: Float, who: (Int) -> Boolean): Boolean = (0 until 64).none { i -> val p = placement[i]; val px = (x - (col(i) + 0.5f) * c) / c; val py = (y - (row(i) + 0.5f) * c) / c
            if (p == ' ' || !who(i) || px * px + py * py > 0.5f) false else { val a = Math.toRadians(-(seat(p.isUpperCase()) - turn).toDouble()); val s = kotlin.math.sin(a).toFloat(); val k = kotlin.math.cos(a).toFloat()
                (-1..1).any { n -> val qx = px + n * half * nx; val qy = py + n * half * ny; PieceArt.covers(context, p, qx * k - qy * s, qx * s + qy * k, gap) } } }
        // Its line in small steps. A knight's runs between the squares, where no piece stands, and then bends to its square; every other one is straight.
        val ax = kotlin.math.abs(x2 - x1) / c; val ay = kotlin.math.abs(y2 - y1) / c; val jump = Math.round(ax) * Math.round(ay) == 2
        var line: List<FloatArray>
        if (jump) { val sx = if (x2 > x1) c else -c; val sy = if (y2 > y1) c else -c; val flat = ax > ay
            line = (0..STEPS).map { n -> val t = n / STEPS.toFloat(); val r = 1 - t
                val u = r * r * r * 0.5f + 3 * r * r * t * 0.95f + 3 * r * t * t * 1.35f + t * t * t * 2f; val v = r * r * r * 0.48f + 3 * r * r * t * 0.5f + 3 * r * t * t * 0.5f + t * t * t
                if (flat) floatArrayOf(x1 + u * sx, y1 + v * sy) else floatArrayOf(x1 + v * sx, y1 + u * sy) }
            val t = BoardFen.index(to); var n = line.size; while (n > 2 && !free(line[n - 1][0], line[n - 1][1], 0f, 0f, 0f, 0.09f) { it == t }) n--; line = line.take(n)
        } else { val (a, b) = ArrowSpan.of(all / c, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)), reach(from, 1), reach(to, -1)); line = (0..STEPS).map { n -> (a + (b - a) * n / STEPS) * c }.map { floatArrayOf(x1 + it * dx, y1 + it * dy) } }
        fun far(a: FloatArray, b: FloatArray) = kotlin.math.hypot(b[0] - a[0], b[1] - a[1])
        fun long(l: List<FloatArray>) = l.zipWithNext(::far).sum()
        // One whole arrow: behind a piece that stands in its way, not in two parts. No room left for one (the king that castled beside his rook): the two marked squares say it.
        val stop = (line.size - 2 downTo 1).firstOrNull { n -> val a = line[n - 1]; val b = line[n + 1]; val d = far(a, b).coerceAtLeast(0.001f); !free(line[n][0], line[n][1], -(b[1] - a[1]) / d, (b[0] - a[0]) / d, 0.05f, 0.045f) { it !in ends } }
        if (stop != null) { line = line.drop(stop + 2); if (line.size < 2 || long(line) < c * 0.32f) return }
        val whole = long(line); val head = minOf(c * 0.36f, whole); val wide = head * 0.60f; val w = c * 0.075f; val tip = line.last()
        // Where the head begins, and its direction from there to the point.
        var n = line.size - 1; var left = head * 0.86f; while (n > 0 && left > 0f) { left -= far(line[n - 1], line[n]); n-- }
        val base = line[n]; val d = far(base, tip).coerceAtLeast(0.001f); val hx = (tip[0] - base[0]) / d; val hy = (tip[1] - base[1]) / d
        fun on(x: Float, y: Float, side: Float, hx: Float, hy: Float) = floatArrayOf(x - hy * side, y + hx * side)
        val shaft = if (whole > head * 1.15f) line.take(n + 1) else emptyList()
        fun edge(side: Int) = shaft.mapIndexed { k, p -> val a = shaft[maxOf(0, k - 1)]; val b = if (k + 1 < shaft.size) shaft[k + 1] else tip; val e = far(a, b).coerceAtLeast(0.001f); on(p[0], p[1], side * w * (0.62f + 0.38f * k / maxOf(1, shaft.size - 1)), (b[0] - a[0]) / e, (b[1] - a[1]) / e) }
        val bx = tip[0] - hx * head; val by = tip[1] - hy * head
        val round = edge(-1) + listOf(on(bx, by, -wide, hx, hy), tip, on(bx, by, wide, hx, hy)) + (if (shaft.isEmpty()) listOf(base) else edge(1).reversed())
        arrowPath.rewind(); round.forEachIndexed { k, p -> if (k == 0) arrowPath.moveTo(p[0], p[1]) else arrowPath.lineTo(p[0], p[1]) }; arrowPath.close()
        canvas.saveLayer(0f, 0f, 8 * c, 8 * c, null)
        val col = PieceArt.ink(Meaning.screen(color)); paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.FILL_AND_STROKE; paint.strokeWidth = c * 0.085f; paint.color = ARROW_EDGE; canvas.drawPath(arrowPath, paint)
        paint.strokeWidth = c * 0.02f; paint.color = col; val tail = line.first()
        paint.shader = android.graphics.LinearGradient(tail[0], tail[1], tip[0], tip[1], androidx.core.graphics.ColorUtils.blendARGB(col, ARROW_EDGE, 0.22f), col, android.graphics.Shader.TileMode.CLAMP); canvas.drawPath(arrowPath, paint)
        paint.shader = null; paint.style = Paint.Style.FILL
        for (i in 0 until 64) { val p = placement[i]; if (p == ' ') continue; val x = (col(i) + 0.5f) * c; val y = (row(i) + 0.5f) * c
            if (line.none { kotlin.math.hypot(it[0] - x, it[1] - y) < c }) continue
            canvas.save(); canvas.rotate((seat(p.isUpperCase()) - turn).toFloat(), x, y); PieceArt.cut(canvas, context, p, x, y, c, c * 0.045f); canvas.restore() }
        canvas.restore()
    }

    /** The square under a finger of the board with an edge. */
    private fun under(x: Float, y: Float): String? { val c = cell(); val f = Math.floor(((x - strip - frame) / c).toDouble()).toInt(); val r = Math.floor(((y - frame) / c).toDouble()).toInt()
        return if (f !in 0..7 || r !in 0..7) null else BoardFen.square((if (black) 7 - r else r) * 8 + (if (black) 7 - f else f)) }
    private fun fingers(h: Fingers, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); downAt.set(e.x, e.y); finger = android.graphics.PointF(e.x, e.y); dragged = false; holds = under(e.x, e.y)?.let(h::down) == true }
            MotionEvent.ACTION_MOVE -> { finger?.set(e.x, e.y); if (holds && kotlin.math.hypot(e.x - downAt.x, e.y - downAt.y) > cell() * 0.3f) dragged = true }
            // The piece is seen above the finger, but the square is the one that is pointed at.
            MotionEvent.ACTION_UP -> { if (holds) h.up(under(e.x, e.y), dragged); finger = null; dragged = false; holds = false; performClick() }
            MotionEvent.ACTION_CANCEL -> { if (holds) h.up(null, true); finger = null; dragged = false; holds = false }
        }
        invalidate(); return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (BuildConfig.DEBUG && e.actionMasked != MotionEvent.ACTION_MOVE) android.util.Log.d("DungeonQA", "touch ${e.actionMasked} ${under(e.x, e.y)} ${fingers != null}")
        fingers?.let { return fingers(it, e) }
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val c = cell()
            val pt = floatArrayOf(e.x, e.y)
            android.graphics.Matrix().apply { setRotate(-turn.toFloat(), width / 2f, height / 2f) }.mapPoints(pt)
            val f = (pt[0] / c).toInt(); val r = (pt[1] / c).toInt()
            if (f in 0..7 && r in 0..7) { performClick(); onTap?.invoke(BoardFen.square(r * 8 + f)) }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
    private companion object { private const val STEPS = 40; const val ARROW_EDGE = 0xFF26282E.toInt(); private const val SLIDE_MS = 260f }
}

/** Where an arrow begins and ends on its line, in squares from the middle of the first one. */
internal object ArrowSpan {
    private const val GAP = 0.09f; private const val SHORT = 0.62f
    /** [all]: from middle to middle; [lean]: the larger part of its direction (1 straight, 0.71 slanting); how far the pieces on both squares reach toward each other, null: nobody there. */
    fun of(all: Float, lean: Float, from: Float?, to: Float?): Pair<Float, Float> {
        val end = all - (to?.plus(GAP) ?: 0f); val off = from?.plus(GAP) ?: 0f; val edge = 0.5f / lean
        // Outside the square when there is room for it, else as near as the piece lets it.
        val begin = if (end - maxOf(edge, off) >= SHORT) maxOf(edge, off) else maxOf(off, end - SHORT)
        // Two pieces against each other: a small point between them.
        return if (end - begin >= 0.14f) begin to end else ((begin + end) / 2).let { it - 0.07f to it + 0.07f }
    }
}
