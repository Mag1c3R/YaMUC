package io.github.mag1c3r.ymuc.client.player

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the automix listens for besides the beat: which notes sound, so that clashing keys don't play over each
 * other for long. Same as the iOS app's `Listen`.
 */
object Listen {
    private const val LOG2N = 13
    private const val N = 1 shl LOG2N
    private const val HOP = 2048

    /**
     * The notes heard each second: 12 values a second, the loudness of each pitch class (C first), from the
     * spectrum between 80 Hz and 2 kHz, on the piece's own tuning (it may be off A = 440 Hz by some cents).
     */
    fun chroma(x: FloatArray, count: Int, rate: Int): FloatArray {
        if (count <= N) return FloatArray(0)
        val binHz = rate.toDouble() / N
        val lo = kotlin.math.ceil(80 / binHz).toInt(); val hi = (2000 / binHz).toInt()
        val bins = hi - lo + 1
        val semis = DoubleArray(bins) { 12 * log2((lo + it) * binHz / 440) }
        val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
        val frames = (count - N) / HOP + 1
        val mags = FloatArray(frames * bins)
        val re = FloatArray(N); val im = FloatArray(N)
        for (f in 0 until frames) {
            val o = f * HOP
            for (i in 0 until N) { re[i] = x[o + i] * window[i]; im[i] = 0f }
            fft(re, im)
            for (b in 0 until bins) { val k = lo + b; mags[f * bins + b] = sqrt(re[k] * re[k] + im[k] * im[k]) }
        }
        // The tuning: where the spectrum's peaks sit against the equal-tempered grid, weighted by their loudness.
        val total = FloatArray(bins)
        for (f in 0 until frames) for (b in 0 until bins) total[b] += mags[f * bins + b]
        var c = 0.0; var s = 0.0
        for (b in 1 until bins - 1) if (total[b] > total[b - 1] && total[b] > total[b + 1]) {
            val d = semis[b] - Math.round(semis[b])
            c += total[b] * cos(2 * PI * d); s += total[b] * sin(2 * PI * d)
        }
        val shift = atan2(s, c) / (2 * PI)
        val pc = IntArray(bins) { ((semis[it] - shift).roundToInt() + 9 + 1200) % 12 }
        val seconds = count / rate
        val out = FloatArray(seconds * 12)
        for (f in 0 until frames) {
            val sec = ((f * HOP + N / 2) / rate)
            if (sec >= seconds) break
            for (b in 0 until bins) out[sec * 12 + pc[b]] += mags[f * bins + b]
        }
        return out
    }

    /** In-place radix-2 FFT. */
    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci; val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t
                }
                i += len
            }
            len = len shl 1
        }
    }

    /**
     * How alike two stretches' notes are: the correlation of their pitch-class profiles, −1…1. Null when either is
     * mostly noise or drums (its profile flat), which clashes with nothing.
     */
    fun harmony(a: FloatArray?, b: FloatArray?): Double? {
        if (a == null || b == null || a.size != 12 || b.size != 12 || !clear(a) || !clear(b)) return null
        return correlation(DoubleArray(12) { a[it].toDouble() }, DoubleArray(12) { b[it].toDouble() })
    }

    /** Notes clear enough to judge a key by: a strong spread, and a profile that looks like a key (rap over a
     *  drum loop, or noise, has a weak, shapeless profile and is not judged). */
    fun clear(c: FloatArray): Boolean {
        val m = c.sum() / 12
        if (m <= 0) return false
        val sd = sqrt(c.fold(0f) { acc, v -> acc + (v - m) * (v - m) } / 12)
        if (sd / m < 0.3f) return false
        val x = DoubleArray(12) { c[it].toDouble() }
        var best = -2.0
        for (t in 0 until 12) for (prof in listOf(MAJOR, MINOR)) best = maxOf(best, correlation(x, DoubleArray(12) { prof[(it - t + 12) % 12] }))
        return best >= 0.6
    }

    /** The profile has notes in it: its spread is a fifth of its mean or more. */
    fun tonal(c: FloatArray): Boolean {
        val m = c.sum() / 12
        if (m <= 0) return false
        val sd = sqrt(c.fold(0f) { acc, v -> acc + (v - m) * (v - m) } / 12)
        return sd / m >= 0.2f
    }

    private fun correlation(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average()
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return if (aa > 0 && bb > 0) ab / sqrt(aa * bb) else 0.0
    }

    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val CAM_MAJOR = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
    private val CAM_MINOR = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)

    /** The key the notes suggest (Krumhansl–Kessler profiles), with its Camelot code, as «Am 8A»; for the log. */
    fun key(c: FloatArray?): String {
        if (c == null || c.size != 12 || !tonal(c)) return "?"
        val x = DoubleArray(12) { c[it].toDouble() }
        var best = -2.0; var tonic = 0; var minor = false
        for ((isMinor, profile) in listOf(false to MAJOR, true to MINOR)) for (k in 0 until 12) {
            val r = correlation(x, DoubleArray(12) { profile[(it - k + 12) % 12] })
            if (r > best) { best = r; tonic = k; minor = isMinor }
        }
        return if (minor) "${NAMES[tonic]}m ${CAM_MINOR[tonic]}A" else "${NAMES[tonic]} ${CAM_MAJOR[tonic]}B"
    }
}
