// Same class name as the Evo launcher's board service, so apps bind it with the same component class.
package com.chessnutech.chessnutevo.chessnutservice

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.chessnutech.chessnutevo.ChessnutServiceChessBoardCallback
import com.chessnutech.chessnutevo.ChessnutServiceChessnutVisionCallback
import com.chessnutech.chessnutevo.ChessnutServiceInterface
import io.github.excusemi.evoemu.EmuBoard
import java.util.concurrent.CountDownLatch

class ChessnutService : Service() {
    private val main = Handler(Looper.getMainLooper())

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var out: T? = null
        val done = CountDownLatch(1)
        main.post { out = block(); done.countDown() }
        done.await()
        @Suppress("UNCHECKED_CAST") return out as T
    }

    private val binder = object : ChessnutServiceInterface.Stub() {
        override fun getFen(): String = onMain { EmuBoard.placement }
        override fun setLed(ledSwitches: BooleanArray?, r: ByteArray?, g: ByteArray?, b: ByteArray?) {
            if (EmuBoard.failLeds > 0) { EmuBoard.failLeds--; throw IllegalStateException("test: setLed fails") }
            main.post { EmuBoard.setLed(ledSwitches, r, g, b) }
        }
        override fun chessDetect(imageBitmap: Bitmap?, UUID: String?) {}
        override fun registerChessnutVisionCallback(callback: ChessnutServiceChessnutVisionCallback?): String = ""
        override fun unregisterChessnutVisionCallback(callback: ChessnutServiceChessnutVisionCallback?) {}
        override fun registerChessBoardCallback(callback: ChessnutServiceChessBoardCallback?) { callback?.let { EmuBoard.callbacks.register(it) } }
        override fun unregisterChessBoardCallback(callback: ChessnutServiceChessBoardCallback?) { callback?.let { EmuBoard.callbacks.unregister(it) } }
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
