package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The first minutes of somebody new, with a board and without one (review of 0.15.20). */
class FirstUseTest {
    /** No guided game: nobody gets one, and no key asks for it (owner, 2027-01-02). */
    @Test fun everybodyPlaysTheSameGame() {
        for (f in listOf("GameActivity", "SetupActivity", "Players")) { val src = File("src/main/java/io/github/excusemi/dungeonchess/$f.kt").readText(); for (x in listOf("FirstRun(", "first_adventure", "startHandFixed =", "menu_first_again")) assertFalse("$f $x", x in src) }
    }

    /** Android's own question only behind "Chessnut board", where the plate says what it is for. */
    @Test fun nobodyIsAskedForBluetoothUnasked() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/SetupActivity.kt").readText()
        assertFalse("requestPermissions(" in src); assertTrue("if (AidlBoard.air(this)) First.waits(this, true)" in src)
    }
}
