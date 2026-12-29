package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.ui21.Pages
import org.junit.Assert.assertEquals
import org.junit.Test

/** The boss's parchment shows the whole text at once. */
class BossTextTest {
    @Test fun versesRunOn() {
        assertEquals("Kom binnen, kom binnen. Ik laat je mijn kerker zien.", Pages.whole("Kom binnen, kom binnen. \nIk laat je mijn kerker zien."))
        assertEquals("Een korte pauze.", Pages.whole("Een korte pauze."))
    }
}
