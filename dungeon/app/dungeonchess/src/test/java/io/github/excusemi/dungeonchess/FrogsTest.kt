package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.FrogsRow
import org.junit.Assert.*
import org.junit.Test

/** The frogs of Three Choices stand with their feet on the middle of their signs (owner, 0.9). */
class FrogsTest {
    /** Pictures of 350x440, 338x440 and 352x440: beside each other nothing overlaps, and nothing leaves the row; also with two players. */
    @Test fun roomForLegs() {
        val wide = listOf(350, 338, 352)
        for (row in listOf(720, 620)) { val col = row / 3f
            val sides = FrogsRow.STAND.mapIndexed { i, s -> val x = if (s.turned) 1 - s.x else s.x; wide[i] * s.size * x to wide[i] * s.size * (1 - x) }
            val spans = sides.mapIndexed { i, (l, r) -> col * (i + .5f) - l to col * (i + .5f) + r }
            assertTrue("$row $spans", spans[0].first >= 0 && spans[2].second <= row && spans[0].second < spans[1].first && spans[1].second < spans[2].first)
        }
    }
}
