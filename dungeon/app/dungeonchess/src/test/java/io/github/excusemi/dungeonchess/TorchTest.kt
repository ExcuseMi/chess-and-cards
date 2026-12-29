package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.fire.Flames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fire comes out of the cup, in every place, for every frame (what holds for a frame is measured by dungeon/art/src/fire_torch.py). */
class TorchTest {
    @Test fun everyFlameBeginsInsideItsCup() {
        assertEquals(17, Flames.PLACES.size); var n = 0
        for ((name, p) in Flames.PLACES) for (t in p.torches.filter { it.wick == 0f }) { n++
            val who = "$name ${t.x}"
            // Both layers, mirrored or not, stand on the same foot; it is below the lowest point of the rim it is cut off at.
            assertTrue("$who begins above its rim", t.foot > t.y + t.drop + 0.3f)
            // At the rim no wider than the opening, both ways.
            assertTrue("$who is ${Flames.FOOT * t.w * Flames.WIDE} wide in an opening of ${t.half}", Flames.FOOT * t.w * Flames.WIDE <= t.half)
            // Above it the fire is wider than the cup's middle and higher than wide.
            assertTrue(who, t.h > t.w && t.drop >= 0)
        }
        assertEquals(39, n)
    }

    @Test fun theCandlesBurnOnTheirWicks() {
        val (a, b) = Flames.PLACES.getValue("table_two").torches
        for (t in listOf(a, b)) assertTrue(t.wick > 0 && t.foot in t.y - t.wick..t.y)
        assertTrue(!a.turned && b.turned)
    }
}
