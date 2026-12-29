package io.github.excusemi.dungeonchess.fx.sound

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Offline synthesis of every effect sound into float samples (mono, [RATE] Hz). No files. */
object Synth {
    const val RATE = 44100
    private const val TAU = 2 * PI

    private fun buf(seconds: Double) = FloatArray((seconds * RATE).toInt())

    /** Attack/decay envelope: linear rise over [a] seconds, then exponential fall with time constant [d]. */
    private fun env(t: Double, a: Double, d: Double) = if (t < a) t / a else exp(-(t - a) / d)

    private fun noise(r: Random) = r.nextDouble(-1.0, 1.0)

    /** Sine with a frequency that glides exponentially from [f0] to [f1] over [glide] seconds. */
    private class Osc { var phase = 0.0; fun next(f: Double): Double { phase += TAU * f / RATE; return sin(phase) } }

    private fun glide(t: Double, f0: Double, f1: Double, glide: Double) = f0 * (f1 / f0).pow((t / glide).coerceAtMost(1.0))

    /** Two-pole resonant band-pass (state variable filter). */
    private class Svf(var f: Double, val q: Double) {
        var low = 0.0; var band = 0.0
        fun next(x: Double): Double {
            val k = 2 * sin(PI * f / RATE)
            low += k * band
            val high = x - low - band / q
            band += k * high
            return band
        }
    }

    private fun normalize(a: FloatArray, peak: Double = 0.9): FloatArray {
        var m = 1e-9
        for (v in a) m = maxOf(m, kotlin.math.abs(v.toDouble()))
        val g = (peak / m).toFloat()
        for (i in a.indices) a[i] *= g
        // Short fade-out against clicks.
        val fade = minOf(a.size, RATE / 200)
        for (i in 0 until fade) a[a.size - 1 - i] *= i / fade.toFloat()
        return a
    }

    private fun addClick(out: FloatArray, at: Int, r: Random, freq: Double, len: Double, amp: Double) {
        val f = Svf(freq, 6.0); val o = Osc()
        val n = (len * RATE).toInt()
        for (i in 0 until n) {
            val j = at + i; if (j >= out.size) break
            val t = i / RATE.toDouble()
            val e = exp(-t / (len / 5))
            out[j] += (amp * e * (f.next(noise(r)) * 2.5 + 0.35 * o.next(freq * 0.5))).toFloat()
        }
    }

    /** Dice rattling over the table: a handful of small woody clicks. */
    fun rattle(seed: Int): FloatArray {
        val r = Random(seed); val out = buf(0.22)
        var t = 0.0
        repeat(3 + r.nextInt(4)) {
            addClick(out, (t * RATE).toInt(), r, r.nextDouble(1800.0, 4200.0), 0.03, r.nextDouble(0.4, 1.0))
            t += r.nextDouble(0.012, 0.045)
        }
        return normalize(out)
    }

    /** The die landing for good. */
    fun thud(): FloatArray {
        val r = Random(2); val out = buf(0.25); val o = Osc(); val lp = Svf(400.0, 0.7)
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            out[i] = (env(t, 0.002, 0.05) * o.next(glide(t, 160.0, 70.0, 0.08)) + 0.5 * env(t, 0.001, 0.015) * lp.next(noise(r))).toFloat()
        }
        return normalize(out, 0.8)
    }

    /** One tick of a counter; [step] raises the pitch a semitone per step. */
    fun tick(step: Int): FloatArray {
        val out = buf(0.07); val o = Osc(); val f = 700.0 * 2.0.pow(step / 12.0)
        for (i in out.indices) { val t = i / RATE.toDouble(); out[i] = (env(t, 0.001, 0.012) * (o.next(f) + 0.3 * sin(TAU * 2 * f * t))).toFloat() }
        return normalize(out, 0.5)
    }

    fun ding(): FloatArray {
        val out = buf(1.2)
        val parts = listOf(1320.0 to 1.0, 2640.0 to 0.35, 3960.0 to 0.12, 1324.0 to 0.5)
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            out[i] = parts.sumOf { (f, a) -> a * sin(TAU * f * t) * env(t, 0.002, 0.35 / (f / 1320.0)) }.toFloat()
        }
        return normalize(out, 0.6)
    }

    /** Bright major chord with a shimmer on top, for a natural 20. */
    fun chord(): FloatArray {
        val out = buf(2.2)
        val notes = listOf(261.63, 329.63, 392.0, 523.25, 659.25)
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            var s = 0.0
            notes.forEachIndexed { k, f ->
                val start = k * 0.045
                if (t > start) {
                    val tt = t - start
                    val vib = 1 + 0.003 * sin(TAU * 5.0 * tt)
                    s += env(tt, 0.02, 0.9) * (sin(TAU * f * vib * tt) + 0.3 * sin(TAU * 2 * f * tt) + 0.12 * sin(TAU * 3 * f * tt))
                }
            }
            s += 0.15 * env(t, 0.3, 0.6) * sin(TAU * 2093.0 * t) * sin(TAU * 7.0 * t)
            out[i] = s.toFloat()
        }
        return normalize(out, 0.7)
    }

    /** Dull, sad bonk for a natural 1. */
    fun bonk(): FloatArray {
        val out = buf(0.45); val o = Osc(); val o2 = Osc()
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            val f = glide(t, 190.0, 80.0, 0.25)
            out[i] = (env(t, 0.003, 0.11) * (o.next(f) + 0.25 * o2.next(f * 1.5))).toFloat()
        }
        return normalize(out, 0.85)
    }

    /** Stone cracking: sharp noise burst and a few crackles. */
    fun crack(): FloatArray {
        val r = Random(9); val out = buf(0.4)
        val hp = Svf(3000.0, 1.2)
        for (i in out.indices) { val t = i / RATE.toDouble(); out[i] = (env(t, 0.0005, 0.02) * hp.next(noise(r)) * 3).toFloat() }
        var t = 0.03
        repeat(7) { addClick(out, (t * RATE).toInt(), r, r.nextDouble(2500.0, 6000.0), 0.015, 0.5); t += r.nextDouble(0.015, 0.05) }
        return normalize(out, 0.7)
    }

    /** Metallic sword clang: inharmonic partials over a noisy strike. */
    fun clang(): FloatArray {
        val r = Random(4); val out = buf(1.1)
        val parts = listOf(523.0 to 1.0, 1247.0 to 0.7, 1873.0 to 0.5, 2651.0 to 0.35, 3389.0 to 0.25, 4410.0 to 0.15)
        val bp = Svf(5000.0, 1.5)
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            var s = parts.sumOf { (f, a) -> a * sin(TAU * f * t + a) * env(t, 0.0008, 0.5 * 523.0 / f + 0.05) }
            s += 1.2 * env(t, 0.0005, 0.012) * bp.next(noise(r))
            out[i] = s.toFloat()
        }
        return normalize(out, 0.75)
    }

    /** Pieces breaking into shards: glassy tinkles. */
    fun shatter(seed: Int, size: Int): FloatArray {
        val r = Random(seed); val out = buf(0.6 + 0.08 * size)
        val hp = Svf(4000.0, 0.9)
        for (i in 0 until (0.12 * RATE).toInt()) { val t = i / RATE.toDouble(); out[i] += (env(t, 0.001, 0.03) * hp.next(noise(r)) * 2).toFloat() }
        repeat(6 + size * 3) {
            val at = (r.nextDouble(0.0, 0.35 + 0.05 * size) * RATE).toInt()
            val f = r.nextDouble(2500.0, 7500.0); val len = r.nextDouble(0.04, 0.12)
            for (i in 0 until (len * RATE).toInt()) {
                val j = at + i; if (j >= out.size) break
                val t = i / RATE.toDouble()
                out[j] += (0.3 * sin(TAU * f * t) * exp(-t / (len / 4))).toFloat()
            }
        }
        return normalize(out, 0.6)
    }

    /** Soft swoosh of air, for a card flying or a sword swing. */
    fun whoosh(len: Double = 0.35, f0: Double = 600.0, f1: Double = 2400.0): FloatArray {
        val r = Random(3); val out = buf(len); val bp = Svf(f0, 1.2)
        for (i in out.indices) {
            val t = i / RATE.toDouble(); val p = t / len
            bp.f = f0 + (f1 - f0) * p
            out[i] = (sin(PI * p).pow(1.5) * bp.next(noise(r))).toFloat()
        }
        return normalize(out, 0.5)
    }

    /** Sparkly high tinkles for golden sparks. */
    fun sparkle(): FloatArray {
        val r = Random(6); val out = buf(1.2)
        repeat(22) {
            val at = (r.nextDouble(0.0, 0.9) * RATE).toInt()
            val f = listOf(2093.0, 2637.0, 3136.0, 4186.0)[r.nextInt(4)]
            for (i in 0 until (0.25 * RATE).toInt()) {
                val j = at + i; if (j >= out.size) break
                val t = i / RATE.toDouble()
                out[j] += (0.25 * sin(TAU * f * t) * exp(-t / 0.06)).toFloat()
            }
        }
        return normalize(out, 0.45)
    }

    /** Low drum hit with a pitch drop. */
    fun drum(f0: Double, f1: Double, decay: Double): FloatArray {
        val r = Random(f0.toInt()); val out = buf(decay * 6); val o = Osc()
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            out[i] = (env(t, 0.001, decay) * (o.next(glide(t, f0, f1, decay * 2)) + 0.15 * env(t, 0.0005, 0.006) * noise(r))).toFloat()
        }
        return normalize(out, 0.9)
    }

    fun shaker(): FloatArray {
        val r = Random(8); val out = buf(0.08); val hp = Svf(7000.0, 0.8)
        for (i in out.indices) { val t = i / RATE.toDouble(); out[i] = (env(t, 0.008, 0.02) * hp.next(noise(r))).toFloat() }
        return normalize(out, 0.5)
    }

    /** A sawtooth voice through two formant filters: the base of the silly voices. */
    private fun voice(out: FloatArray, from: Int, len: Double, pitch: (Double) -> Double, f1: Double, f2: Double, amp: Double) {
        val a = Svf(f1, 5.0); val b = Svf(f2, 6.0)
        var ph = 0.0
        for (i in 0 until (len * RATE).toInt()) {
            val j = from + i; if (j >= out.size) break
            val t = i / RATE.toDouble()
            ph += pitch(t) / RATE; ph -= kotlin.math.floor(ph)
            val saw = 2 * ph - 1
            val e = (t / 0.015).coerceAtMost(1.0) * (((len - t) / 0.04).coerceIn(0.0, 1.0))
            out[j] += (amp * e * (a.next(saw) + 0.6 * b.next(saw))).toFloat()
        }
    }

    /** Pawn: a short, brave "hup!". */
    fun hup(): FloatArray {
        val out = buf(0.2)
        voice(out, 0, 0.16, { t -> 240 + 900 * t }, 650.0, 1100.0, 1.0)
        return normalize(out, 0.7)
    }

    /** Knight: clip-clop of hooves. */
    fun clipClop(): FloatArray {
        val r = Random(12); val out = buf(0.55)
        listOf(0.0 to 1800.0, 0.11 to 1300.0, 0.27 to 1800.0, 0.38 to 1300.0).forEach { (t, f) ->
            addClick(out, (t * RATE).toInt(), r, f, 0.05, 1.0)
            val o = Osc()
            for (i in 0 until (0.04 * RATE).toInt()) {
                val j = (t * RATE).toInt() + i; if (j >= out.size) break
                out[j] += (0.6 * o.next(f * 0.45) * exp(-i / (0.008 * RATE))).toFloat()
            }
        }
        return normalize(out, 0.7)
    }

    /** Bishop: a small church bell. */
    fun bell(): FloatArray {
        val out = buf(1.6); val f = 880.0
        val parts = listOf(0.5 to 0.5, 1.0 to 1.0, 1.183 to 0.45, 1.506 to 0.35, 2.0 to 0.3, 2.514 to 0.2, 3.011 to 0.12)
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            out[i] = parts.sumOf { (m, a) -> a * sin(TAU * f * m * t) * env(t, 0.001, 0.6 / m) }.toFloat()
        }
        return normalize(out, 0.55)
    }

    /** Rook: a creaking old gate (slow, irregular pulse train through a wobbling resonance). */
    fun creak(): FloatArray {
        val r = Random(21); val out = buf(0.8); val res = Svf(900.0, 9.0); val res2 = Svf(1700.0, 7.0)
        var next = 0.0
        for (i in out.indices) {
            val t = i / RATE.toDouble()
            var x = 0.0
            if (t >= next) { x = 1.0; next = t + 1.0 / (45 + 35 * sin(TAU * 1.3 * t) + r.nextDouble(-8.0, 8.0)) }
            res.f = 800 + 300 * sin(TAU * 0.9 * t)
            val e = sin(PI * t / 0.8)
            out[i] = (e * (res.next(x) + 0.5 * res2.next(x))).toFloat()
        }
        return normalize(out, 0.6)
    }

    /** Queen: a sparkling rising chime. */
    fun chime(): FloatArray {
        val out = buf(1.4)
        val notes = listOf(1046.5, 1318.5, 1568.0, 2093.0)
        for (i in out.indices) {
            val t = i / RATE.toDouble(); var s = 0.0
            notes.forEachIndexed { k, f ->
                val tt = t - k * 0.08
                if (tt > 0) s += env(tt, 0.002, 0.4) * (sin(TAU * f * tt) + 0.2 * sin(TAU * 3 * f * tt))
            }
            out[i] = s.toFloat()
        }
        return normalize(out, 0.55)
    }

    /** King: a tiny brass fanfare (ta-ta-ta-taaa). */
    fun fanfare(): FloatArray {
        val out = buf(1.1)
        val notes = listOf(Triple(0.0, 392.0, 0.11), Triple(0.13, 392.0, 0.11), Triple(0.26, 392.0, 0.11), Triple(0.39, 523.25, 0.6))
        for ((start, f, len) in notes) {
            voice(out, (start * RATE).toInt(), len, { t -> f * (1 + 0.006 * sin(TAU * 6 * t)) }, 1100.0, 2400.0, 1.0)
        }
        return normalize(out, 0.6)
    }

    /** A piece being put down: plop. */
    fun plop(): FloatArray {
        val out = buf(0.12); val o = Osc()
        for (i in out.indices) { val t = i / RATE.toDouble(); out[i] = (env(t, 0.001, 0.03) * o.next(glide(t, 250.0, 900.0, 0.05))).toFloat() }
        return normalize(out, 0.7)
    }

    /** Illegal move: a falling "uh-oh". */
    fun uhOh(): FloatArray {
        val out = buf(0.6)
        voice(out, 0, 0.17, { t -> 330 + 40 * t }, 700.0, 1200.0, 1.0)
        voice(out, (0.24 * RATE).toInt(), 0.3, { t -> 262 - 60 * t }, 500.0, 850.0, 1.0)
        return normalize(out, 0.7)
    }

    /** Bubbles, for a piece sinking into the swamp. */
    fun bubbles(): FloatArray {
        val r = Random(13); val out = buf(0.9)
        repeat(9) {
            val at = (r.nextDouble(0.0, 0.7) * RATE).toInt(); val o = Osc(); val f0 = r.nextDouble(300.0, 700.0)
            for (i in 0 until (0.06 * RATE).toInt()) {
                val j = at + i; if (j >= out.size) break
                val t = i / RATE.toDouble()
                out[j] += (0.4 * env(t, 0.002, 0.015) * o.next(glide(t, f0, f0 * 2.5, 0.05))).toFloat()
            }
        }
        return normalize(out, 0.6)
    }

    // ---- Cards: layered paper flick + low thump + pitched pluck/chime. ----

    /** Crisp paper flick: band-passed noise sweeping 2-6 kHz, very fast decay. Mixed into [out] at [at]. */
    private fun flick(out: FloatArray, at: Int, r: Random, amp: Double, len: Double = 0.028) {
        val bp = Svf(4000.0, 1.4); val bp2 = Svf(2400.0, 2.0)
        for (i in 0 until (len * RATE).toInt()) {
            val j = at + i; if (j !in out.indices) break
            val t = i / RATE.toDouble()
            bp.f = 6000.0 - 3500.0 * (t / len); bp2.f = 2400.0 + 600 * (t / len)
            val n = noise(r)
            out[j] += (amp * env(t, 0.0008, len / 4.5) * (bp.next(n) * 1.6 + 0.8 * bp2.next(n))).toFloat()
        }
    }

    /** Soft low contact thump, sine 140 down to 90 Hz, about 40 ms. */
    private fun thump(out: FloatArray, at: Int, amp: Double) {
        val o = Osc()
        for (i in 0 until (0.06 * RATE).toInt()) {
            val j = at + i; if (j !in out.indices) break
            val t = i / RATE.toDouble()
            out[j] += (amp * env(t, 0.002, 0.014) * o.next(glide(t, 140.0, 90.0, 0.04))).toFloat()
        }
    }

    /** Pitched pluck (Karplus-Strong string), warm and short. */
    private fun pluck(out: FloatArray, at: Int, f: Double, amp: Double, len: Double = 0.35) {
        val r = Random(f.toInt())
        val period = (RATE / f).toInt().coerceAtLeast(2)
        val ring = DoubleArray(period) { noise(r) }
        var idx = 0
        for (i in 0 until (len * RATE).toInt()) {
            val j = at + i; if (j !in out.indices) break
            val nxt = (idx + 1) % period
            val v = ring[idx]
            ring[idx] = 0.497 * (ring[idx] + ring[nxt])
            idx = nxt
            out[j] += (amp * v * (1 - i / (len * RATE))).toFloat()
        }
    }

    /** Bell-like chime note with a soft octave partial. */
    private fun chimeNote(out: FloatArray, at: Int, f: Double, amp: Double, len: Double = 0.6) {
        for (i in 0 until (len * RATE).toInt()) {
            val j = at + i; if (j !in out.indices) break
            val t = i / RATE.toDouble()
            out[j] += (amp * env(t, 0.002, len / 3.5) * (sin(TAU * f * t) + 0.35 * sin(TAU * 2.01 * f * t) + 0.12 * sin(TAU * 3.98 * f * t))).toFloat()
        }
    }

    private fun ms(m: Double) = (m * RATE / 1000).toInt()

    /** Hover or lift a card: a light flick and a tiny tick. */
    fun cardLift(): FloatArray {
        val out = buf(0.08); val r = Random(31)
        flick(out, 0, r, 0.5, 0.02)
        chimeNote(out, 0, 2400.0, 0.12, 0.05)
        return normalize(out, 0.45)
    }

    /** Shuffling the deck: a rapid run of 10 flicks with a soft riffle bed. */
    fun cardShuffle(): FloatArray {
        val out = buf(0.5); val r = Random(32)
        var t = 0.0
        repeat(10) { flick(out, ms(t), r, r.nextDouble(0.5, 1.0), r.nextDouble(0.018, 0.03)); t += r.nextDouble(22.0, 40.0) }
        thump(out, ms(t), 0.6)
        return normalize(out, 0.7)
    }

    /** Dealing or drawing: a whoosh into a slap (flick + thump) with a pluck on top. */
    fun cardDraw(): FloatArray {
        val out = buf(0.6); val r = Random(33)
        val w = whoosh(0.16, 900.0, 3500.0)
        for (i in w.indices) out[i] += w[i] * 0.45f
        flick(out, ms(150.0), r, 1.0); thump(out, ms(150.0), 0.8)
        pluck(out, ms(160.0), 523.25, 0.45)
        return normalize(out, 0.75)
    }

    /** Flip: two flicks close together. */
    fun cardFlip(): FloatArray {
        val out = buf(0.1); val r = Random(34)
        flick(out, 0, r, 0.8, 0.022); flick(out, ms(38.0), r, 1.0, 0.026)
        return normalize(out, 0.6)
    }

    /** Playing a card: a firm slap and a rising three-note chime. */
    fun cardPlay(): FloatArray {
        val out = buf(0.9); val r = Random(35)
        flick(out, 0, r, 1.0, 0.035); thump(out, 0, 1.0)
        listOf(659.25, 830.61, 987.77).forEachIndexed { i, f -> chimeNote(out, ms(60.0 + i * 70.0), f, 0.35, 0.5) }
        return normalize(out, 0.75)
    }

    /** Rare reveal: two-note chime. */
    fun revealRare(): FloatArray {
        val out = buf(1.1)
        chimeNote(out, 0, 783.99, 0.5, 0.8); chimeNote(out, ms(120.0), 1174.66, 0.55, 0.9)
        pluck(out, 0, 392.0, 0.25, 0.4)
        return normalize(out, 0.7)
    }

    /** Epic reveal: three-note arpeggio with a shimmer on top. */
    fun revealEpic(): FloatArray {
        val out = buf(1.8); val r = Random(36)
        listOf(523.25, 659.25, 783.99, 1046.5).forEachIndexed { i, f -> chimeNote(out, ms(i * 95.0), f, 0.45, if (i == 3) 1.3 else 0.7) }
        thump(out, 0, 0.7)
        repeat(26) {
            val at = ms(250.0 + r.nextDouble(0.0, 1000.0))
            chimeNote(out, at, listOf(2093.0, 2637.0, 3136.0, 3951.0)[r.nextInt(4)], 0.07, 0.25)
        }
        return normalize(out, 0.75)
    }

    /** Mixes samples at offsets in milliseconds, with optional [gains]. */
    fun mix(vararg parts: Pair<FloatArray, Int>, gains: FloatArray? = null): FloatArray {
        val len = parts.maxOf { it.first.size + ms(it.second.toDouble()) }
        val out = FloatArray(len)
        parts.forEachIndexed { k, (d, at) ->
            val g = gains?.getOrNull(k) ?: 1f
            val o = ms(at.toDouble())
            for (i in d.indices) out[o + i] += d[i] * g
        }
        return normalize(out, 0.8)
    }

    /** Check: two sharp warning bell strikes. */
    fun check(): FloatArray {
        val out = buf(0.9)
        chimeNote(out, 0, 1318.5, 0.6, 0.5); chimeNote(out, 0, 932.3, 0.4, 0.5)
        chimeNote(out, ms(220.0), 1318.5, 0.6, 0.6); chimeNote(out, ms(220.0), 932.3, 0.4, 0.6)
        return normalize(out, 0.7)
    }

    /** Stalemate: a comic falling "wah wah". */
    fun wahWah(): FloatArray {
        val out = buf(1.3)
        voice(out, 0, 0.35, { t -> 311.0 - 20 * t }, 600.0, 1000.0, 1.0)
        voice(out, ms(420.0), 0.7, { t -> 293.7 - 60 * t + 6 * sin(TAU * 6 * t) }, 500.0, 850.0, 1.0)
        return normalize(out, 0.7)
    }

    /** Announcer sting: a brassy rising stab, [level] semitones-steps higher and longer for bigger streaks. */
    fun sting(level: Int): FloatArray {
        val out = buf(1.2)
        val root = 196.0 * 2.0.pow(level * 2 / 12.0)
        val notes = listOf(1.0, 1.26, 1.5, 2.0).take(2 + minOf(level, 2))
        notes.forEachIndexed { i, m ->
            voice(out, ms(i * 90.0), if (i == notes.size - 1) 0.55 else 0.12, { t -> root * m * (1 + 0.005 * sin(TAU * 6 * t)) }, 1100.0, 2600.0, 1.0)
        }
        return normalize(out, 0.75)
    }

    /** A card evaporating: a rising airy sweep with crackles and a shimmer of high tinkles. */
    fun shimmer(): FloatArray {
        val out = buf(1.4); val r = Random(41)
        val bp = Svf(800.0, 2.5)
        for (i in out.indices) {
            val t = i / RATE.toDouble(); val p = t / 1.4
            bp.f = 800 + 5200 * p
            out[i] += (0.5 * sin(PI * p).pow(0.7) * bp.next(noise(r))).toFloat()
        }
        repeat(14) { addClick(out, ms(r.nextDouble(50.0, 1000.0)), r, r.nextDouble(2500.0, 6000.0), 0.012, 0.35) }
        repeat(18) {
            chimeNote(out, ms(200.0 + r.nextDouble(0.0, 1000.0)), listOf(2637.0, 3136.0, 3520.0, 4186.0, 5274.0)[r.nextInt(5)], 0.06, 0.3)
        }
        return normalize(out, 0.6)
    }

    fun scale(a: FloatArray, g: Float): FloatArray = FloatArray(a.size) { a[it] * g }

    fun reverse(a: FloatArray): FloatArray = a.reversedArray().also { normalize(it, 0.7) }

    /** A single soft chime note. */
    fun note(f: Double, len: Double): FloatArray { val out = buf(len); chimeNote(out, 0, f, 0.6, len); return normalize(out, 0.6) }

    /** Tactic idea sting [kind] 0..5: two notes with a different interval each. */
    fun idea(kind: Int): FloatArray {
        val out = buf(0.9)
        val iv = listOf(1.5, 1.335, 1.26, 1.414, 1.189, 1.122)[kind % 6]
        pluck(out, 0, 392.0, 0.4, 0.4)
        chimeNote(out, ms(60.0), 659.25, 0.5, 0.5); chimeNote(out, ms(190.0), 659.25 * iv, 0.55, 0.6)
        return normalize(out, 0.65)
    }
}
