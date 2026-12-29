package io.github.excusemi.dungeonchess.fx.sound

/** A sound as the mixer reads it: made (float) or decoded (16 bit). [used] is called once it is really heard. */
class Pcm private constructor(private val f: FloatArray?, private val s: ShortArray, val used: () -> Unit) {
    constructor(f: FloatArray) : this(f, ShortArray(0), {})
    constructor(s: ShortArray, used: () -> Unit) : this(null, s, used)

    /** Made here, not read from a file. */
    val made get() = f != null
    val size get() = f?.size ?: s.size
    operator fun get(i: Int): Float = if (f != null) f[i] else s[i] / 32768f
    val ms get() = size * 1000L / Synth.RATE
}

/**
 * Decoded sounds, at most [limit] bytes. What will be needed next is asked for with [want] and stays until [release];
 * the rest leaves when room is needed, longest unused first. [work] runs [next] on one thread, most urgent first.
 */
class ClipStore<K : Any, V : Any>(private val limit: Long, private val bytes: (V) -> Long, private val load: (K) -> V?, private val work: () -> Unit) {
    private val ready = LinkedHashMap<K, V>(64, 0.75f, true)
    private val held = HashMap<K, Int>()
    private val queue = LinkedHashMap<K, Int>()
    private val failed = HashSet<K>()
    var total = 0L; private set

    @Synchronized fun get(k: K): V? = ready[k]
    /** It cannot be decoded. */
    @Synchronized fun broken(k: K) = k in failed

    /** Keeps [k] at hand from now on; a lower [rank] is decoded first. */
    fun want(k: K, rank: Int) { synchronized(this) { held[k] = (held[k] ?: 0) + 1 }; hurry(k, rank) }

    /** Decodes [k] if it is not there. */
    fun hurry(k: K, rank: Int) {
        synchronized(this) { if (k in ready || k in failed) return; queue[k] = minOf(rank, queue[k] ?: rank) }
        work()
    }

    @Synchronized fun release(k: K) { val n = (held[k] ?: return) - 1; if (n > 0) held[k] = n else held.remove(k) }

    /** Decodes the most urgent sound; false when there is nothing to do. */
    fun next(): Boolean {
        val k = synchronized(this) { queue.minByOrNull { it.value }?.key?.also { queue.remove(it) } } ?: return false
        val v = load(k)
        synchronized(this) {
            if (v == null) { failed += k; return true }
            if (k in ready) return true
            ready[k] = v; total += bytes(v)
            val it = ready.entries.iterator()
            while (total > limit && it.hasNext()) { val e = it.next(); if (e.key != k && e.key !in held) { total -= bytes(e.value); it.remove() } }
            // Full of sounds that are needed sooner or as soon.
            if (total > limit) { ready.remove(k); total -= bytes(v) }
        }
        return true
    }
}
