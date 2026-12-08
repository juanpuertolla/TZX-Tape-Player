package com.example.zxtapeplayer

import kotlin.math.*

/** Session-local PCM processor. No resampling or changes to sample count. */
internal data class DspProfile(val mode: String = "Off", val preamp: Int = 0,
                               val bands: List<Int> = List(9) { 0 }, val q: Double = sqrt(2.0),
                               val limiter: Boolean = false, val silence: Boolean = false) {
    fun create(rate: Int) = AudioDsp(rate, preamp, if (mode == "Off") List(9) { 0 } else bands, q, limiter, silence)
}
internal data class DspStats(val samples: Long = 0, val clipped: Long = 0, val peak: Double = 0.0) {
    operator fun plus(other: DspStats) = DspStats(samples + other.samples, clipped + other.clipped, max(peak, other.peak))
    val percent get() = if (samples == 0L) 0.0 else 100.0 * clipped / samples
    val dbfs get() = if (peak == 0.0) "—" else "%.1f".format(20 * log10(peak / 32767.0))
}
internal class AudioDsp(sampleRate: Int, preampDb: Int, bands: List<Int>,
                        q: Double = sqrt(2.0), private val limiter: Boolean = false,
                        private val silence: Boolean = false) {
    companion object {
        val frequencies = listOf(63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        val boost = listOf(8, 8, 8, 8, 2, 2, 2, 2, 2)
    }
    init {
        require(bands.size == frequencies.size && bands.all { it in -12..12 })
        require(sampleRate >= 8000 && preampDb in -12..12 && q in 0.5..5.0)
    }
    private val gain = 10.0.pow(preampDb / 20.0)
    private val filters = frequencies.zip(bands).filter { it.second != 0 && it.first < 0.45 * sampleRate }
        .map { (hz, db) -> Biquad(sampleRate, hz, db, q) }

    private var samples = 0L
    private var clipped = 0L
    private var peak = 0.0
    fun stats() = DspStats(samples, clipped, peak)
    fun resetFilters() = filters.forEach { it.reset() }
    private fun limit(x: Double): Double {
        val ceiling = 32767.0 * 0.944
        val knee = ceiling * 0.75
        val a = abs(x)
        if (a <= knee) return x
        val over = (a - knee) / (ceiling - knee)
        return sign(x) * (knee + (ceiling - knee) * over / (1.0 + over))
    }
    fun process(buffer: ShortArray, count: Int) {
        require(count in 0..buffer.size)
        val bypass = filters.isEmpty() && gain == 1.0 && !limiter
        samples += count
        for (i in 0 until count) {
            var x = buffer[i].toDouble()
            if (silence && x == 0.0) {
                resetFilters()
            } else {
                for (filter in filters) x = filter.process(x)
            }
            x *= gain
            peak = max(peak, abs(x))
            if (abs(x) > 32767.0) clipped++
            if (!bypass) buffer[i] = (if (limiter) limit(x) else x).coerceIn(-32767.0, 32767.0).roundToInt().toShort()
        }
    }

    // RBJ peaking EQ, approximately octave-spaced bands, Q = sqrt(2).
    private class Biquad(rate: Int, hz: Int, db: Int, q: Double) {
        private val a = 10.0.pow(db / 40.0)
        private val w = 2.0 * PI * hz / rate
        private val alpha = sin(w) / (2.0 * q)
        private val a0 = 1.0 + alpha / a
        private val b0 = (1.0 + alpha * a) / a0
        private val b1 = -2.0 * cos(w) / a0
        private val b2 = (1.0 - alpha * a) / a0
        private val a1 = b1
        private val a2 = (1.0 - alpha / a) / a0
        private var z1 = 0.0
        private var z2 = 0.0
        fun reset() { z1 = 0.0; z2 = 0.0 }
        fun process(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            // Avoid denormal arithmetic during long silences.
            if (abs(z1) < 1e-20) z1 = 0.0
            if (abs(z2) < 1e-20) z2 = 0.0
            return y
        }
    }
}
