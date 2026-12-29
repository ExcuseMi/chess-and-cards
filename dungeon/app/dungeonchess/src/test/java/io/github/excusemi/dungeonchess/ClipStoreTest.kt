package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.sound.ClipStore
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ClipStoreTest {
    private val loaded = ArrayList<String>()
    private fun store(limit: Long) = ClipStore<String, Int>(limit, { it.toLong() }, { k -> loaded += k; if (k == "bad") null else 10 }, {})
    private fun ClipStore<String, Int>.all() { while (next()) { } }

    @Test fun mostUrgentFirst() {
        val s = store(100)
        s.want("song", 4); s.want("lift", 2); s.want("card", 3); s.hurry("card", 0); s.all()
        assertEquals(listOf("card", "lift", "song"), loaded)
        assertEquals(30, s.total)
    }

    @Test fun staysUnderTheLimitAndKeepsWhatIsNeeded() {
        val s = store(50)
        for (i in 0 until 4) s.want("k$i", 1)
        for (i in 0 until 20) s.hurry("x$i", 1)
        s.all()
        assertTrue(s.total <= 50)
        for (i in 0 until 4) assertNotNull(s.get("k$i"))
        s.release("k0"); s.hurry("a", 1); s.hurry("b", 1); s.all()
        assertNull(s.get("k0")); assertNotNull(s.get("k1"))
    }

    @Test fun fullOfNeededSounds() {
        val s = store(30)
        for (i in 0 until 5) s.want("k$i", i)
        s.all()
        assertEquals(30, s.total); assertNotNull(s.get("k0")); assertNull(s.get("k4"))
    }

    @Test fun brokenFileIsTriedOnce() {
        val s = store(30)
        s.want("bad", 1); s.all(); s.hurry("bad", 0); s.all()
        assertEquals(listOf("bad"), loaded); assertTrue(s.broken("bad"))
    }

    @Test fun theBagIsKeptWhenTheAppStartsAgain() {
        val kept = HashMap<String, List<String>>(); val vs = (0 until 7).map { "v$it" }
        fun app(seed: Int) = VariantRotation(Random(seed), { kept[it] }, { e, l -> kept[e] = l })
        val heard = ArrayList<String>()
        var r = app(1)
        for (i in 0 until 70) { if (i % 3 == 0) r = app(i); assertEquals(r.peek("e", vs), r.peek("e", vs)); heard += r.pick("e", vs)!! }
        for (i in 0 until 10) assertEquals(vs.toSet(), heard.subList(i * 7, i * 7 + 7).toSet())
        assertTrue(heard.zipWithNext().none { it.first == it.second })
    }
}
