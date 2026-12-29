package io.github.excusemi.evoemu

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

class EmuActivity : Activity() {
    private lateinit var board: BoardView
    private lateinit var info: TextView
    private val refresh = { board.invalidate(); info.text = "LED frames: ${EmuBoard.ledCommands}   ${EmuBoard.placement}" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF15131A.toInt()); setPadding(24, 48, 24, 24) }
        root.addView(TextView(this).apply { text = getString(R.string.app_name); setTextColor(Color.WHITE); textSize = 20f })
        info = TextView(this).apply { setTextColor(0xFFB0A8C0.toInt()); textSize = 12f }
        root.addView(info)
        board = BoardView(this)
        root.addView(board, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun button(label: String, click: (Button) -> Unit) = row.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { click(this) } })
        button("Start") { EmuBoard.set(Placement.expand(Placement.START)!!) }
        button("Empty") { EmuBoard.set(CharArray(64) { ' ' }) }
        button("Flicker off") { EmuBoard.flicker = !EmuBoard.flicker; it.text = if (EmuBoard.flicker) "Flicker on" else "Flicker off" }
        root.addView(row)
        setContentView(root)
    }

    override fun onStart() { super.onStart(); EmuBoard.listen(refresh); refresh() }
    override fun onStop() { EmuBoard.unlisten(refresh); super.onStop() }
}

/** The 8x8 board with the LED colours; drag a piece to move it, drag it off the board to take it away. */
class BoardView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var dragFrom = -1
    private var dragX = 0f
    private var dragY = 0f

    private fun cell() = min(width, height) / 8f
    private fun left() = (width - cell() * 8) / 2
    private fun top() = (height - cell() * 8) / 2
    private fun squareAt(x: Float, y: Float): Int {
        val c = cell()
        val f = ((x - left()) / c).toInt(); val r = ((y - top()) / c).toInt()
        return if (x < left() || y < top() || f !in 0..7 || r !in 0..7) -1 else r * 8 + f
    }

    override fun onDraw(canvas: Canvas) {
        val c = cell(); val l = left(); val t = top()
        val sq = EmuBoard.squares
        for (i in 0 until 64) {
            val f = i % 8; val r = i / 8
            val rect = RectF(l + f * c, t + r * c, l + (f + 1) * c, t + (r + 1) * c)
            paint.style = Paint.Style.FILL
            paint.color = if ((f + r) % 2 == 0) 0xFFD8C8A8.toInt() else 0xFF8A6A4A.toInt()
            canvas.drawRect(rect, paint)
            val led = EmuBoard.leds[i]
            if (led != 0) LedRing.draw(canvas, rect.centerX(), rect.centerY(), c, led)
            if (sq[i] != ' ') piece(canvas, sq[i], rect.centerX(), rect.centerY(), c)
        }
        text.textSize = c * 0.22f; text.color = 0xFF000000.toInt()
        if (dragFrom >= 0) piece(canvas, liftedPiece, dragX, dragY, c * 1.2f)
    }

    private fun piece(canvas: Canvas, p: Char, x: Float, y: Float, c: Float) {
        val glyph = "kqrbnp".indexOf(p.lowercaseChar()).let { "♚♛♜♝♞♟"[it].toString() }
        text.textSize = c * 0.8f
        val base = y + c * 0.28f
        text.style = Paint.Style.STROKE; text.strokeWidth = c * 0.05f
        text.color = if (p.isUpperCase()) Color.BLACK else Color.WHITE
        canvas.drawText(glyph, x, base, text)
        text.style = Paint.Style.FILL
        text.color = if (p.isUpperCase()) Color.WHITE else Color.BLACK
        canvas.drawText(glyph, x, base, text)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val s = squareAt(e.x, e.y)
                if (s < 0 || EmuBoard.squares[s] == ' ') return false
                dragFrom = s
                // Lifting takes the piece off the board, as a hand does.
                liftedPiece = EmuBoard.squares[s]
                val b = EmuBoard.squares.copyOf(); b[s] = ' '; EmuBoard.set(b)
            }
            MotionEvent.ACTION_MOVE -> {}
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragFrom >= 0) {
                    val to = squareAt(e.x, e.y)
                    val b = EmuBoard.squares.copyOf()
                    if (to >= 0) b[to] = liftedPiece
                    dragFrom = -1
                    EmuBoard.set(b)
                }
            }
        }
        dragX = e.x; dragY = e.y
        invalidate()
        return true
    }
    private var liftedPiece = ' '
}
