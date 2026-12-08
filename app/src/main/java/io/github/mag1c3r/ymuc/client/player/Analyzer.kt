package io.github.mag1c3r.ymuc.client.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.mag1c3r.ymuc.client.App
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What the automix needs to know about a piece of a track: tempo, where the beats and bars fall, and where
 * the music is loud or silent. The ideas follow DJ automix tools (MZehren/Automix: cue points on downbeats;
 * walkywalker/automix: bars from beat tracking, drops from bass energy); the code is YaMUC's own.
 */
class Features(
    /** Beat length, ms; 0 when the tempo is not clear. */
    val beatMs: Double,
    /** Any downbeat (the «one» of a bar), ms on the track. */
    val downbeatMs: Double,
    val bpm: Double,
    val confidence: Double,
    /** The first moment with audible sound, ms. */
    val firstSoundMs: Long,
    /** Where the song's full-volume part ends (fade-out or silence after it), ms. */
    val bodyEndMs: Long,
    /** Where the first loud part begins, ms. */
    val bodyStartMs: Long,
    /** The tempo is the same over the whole piece and over its loud part: safe to beatmatch. */
    val steady: Boolean = false,
    /** How loud the piece is before [bodyStartMs], dB against its loud parts (an intro of −10 dB or less is quiet). */
    val introDb: Double = 0.0,
    /** A downbeat where an 8-bar phrase starts, ms on the track, and how clearly the music changes every 8 bars
     *  there (0…1; below ~0.15 the phrase grid is a guess and only the bars are to be trusted). */
    val phraseMs: Double = downbeatMs,
    val phraseSure: Double = 0.0,
    /** The loud parts' level, dB (for loudness when Yandex does not give it). */
    val loudDb: Double = 0.0,
    /** Onsets (kicks and hits) per hop of [hopMs] from [heardFromMs], for checking that two tracks' beats meet. */
    val onset: FloatArray = FloatArray(0),
    val hopMs: Double = 11.6,
) {
    val hasGrid get() = beatMs > 0
    private val barMs get() = beatMs * 4
    private val phraseLen get() = beatMs * 32

    /** The phrase start at or before [ms] (a few ms late counts). */
    fun phraseAtOrBefore(ms: Double): Double = if (!hasGrid) ms else phraseMs + Math.floor((ms - phraseMs + 30) / phraseLen) * phraseLen
    /** The downbeat at or before [ms]. */
    fun barAtOrBefore(ms: Double): Double = if (!hasGrid) ms else downbeatMs + Math.floor((ms - downbeatMs + 30) / barMs) * barMs
    /** [ms] falls on a phrase start (within half a beat), with the phrase grid trusted. */
    fun onPhrase(ms: Double): Boolean = hasGrid && phraseSure >= 0.15 &&
        abs(ms - (phraseMs + Math.round((ms - phraseMs) / phraseLen) * phraseLen)) < beatMs / 2
    /** The onset strength at [ms] (0 outside what was heard). */
    fun onsetAt(ms: Double): Float { val i = ((ms - heardFromMs) / hopMs).roundToInt(); return if (i in onset.indices) onset[i] else 0f }
    val heardToMs get() = heardFromMs + onset.size * hopMs

    /** From [heardFromMs] on the track: the notes, 12 a second (see [Listen.chroma]). */
    var heardFromMs = 0L
    var chroma = FloatArray(0)
    /** How sure a classifier is of a voice, one a second. */
    var voice = FloatArray(0)
    /** The voice was listened for. False: nothing is known about it (the voice rules are off), not "no voice". */
    var voiceKnown = false
    /** Where the music changes far more than usual (a new section: verse, chorus, drop), ms on the track. */
    var sections: List<Double> = emptyList()
    /** The last moment with audible sound, ms: what follows is dead air. */
    var lastSoundMs = 0L
    /** Beats in a bar: 4, or 3 when the bass clearly repeats every three beats (a waltz). And how the bass on the
     *  beats repeats every 2, 3 and 4 beats (correlations), for the log. */
    var meter = 4
    var accents = DoubleArray(3)
    /** How loud each second from [heardFromMs] is, dB against the loud parts. */
    var levels = FloatArray(0)

    /** How loud [a]…[b] ms is on average, dB against the loud parts; null outside what was heard. */
    fun level(a: Double, b: Double): Double? {
        val i = kotlin.math.floor((a - heardFromMs) / 1000).toInt().coerceAtLeast(0)
        val j = kotlin.math.ceil((b - heardFromMs) / 1000).toInt().coerceAtMost(levels.size)
        if (j <= i) return null
        var sum = 0.0; for (k in i until j) sum += levels[k]
        return sum / (j - i)
    }

    /** Where the beat comes back after the last run of skipped beats in [a]…[b] ms (a whole bar of grid beats with no
     *  hit: a break, or the tempo wandering off the grid); null when the beat holds all through. */
    fun skips(a: Double, b: Double): Double? {
        if (!hasGrid || onset.isEmpty()) return null
        val lo = maxOf(a, heardFromMs.toDouble()); val hi = minOf(b, heardToMs)
        val i0 = ((lo - heardFromMs) / hopMs).roundToInt(); val i1 = ((hi - heardFromMs) / hopMs).roundToInt()
        if (i1 - i0 <= 8) return null
        var mean = 0f; for (i in i0 until i1) mean += onset[i]; mean /= (i1 - i0)
        val w = maxOf(1, (35 / hopMs).roundToInt())
        var run = 0; var back: Double? = null; var t = beatAtOrAfter(lo)
        while (t < hi) {
            val c = ((t - heardFromMs) / hopMs).roundToInt()
            var m = 0f
            for (j in maxOf(0, c - w)..minOf(onset.size - 1, c + w)) m = maxOf(m, onset[j])
            if (m >= 1.5f * mean) run = 0 else { run++; if (run >= 4) back = t + beatMs }
            t += beatMs
        }
        return back
    }

    /** The notes of [a]…[b] ms on the track, summed; null outside what was heard. */
    fun notes(a: Double, b: Double): FloatArray? {
        val n = chroma.size / 12
        val i = kotlin.math.floor((a - heardFromMs) / 1000).toInt().coerceAtLeast(0)
        val j = kotlin.math.ceil((b - heardFromMs) / 1000).toInt().coerceAtMost(n)
        if (j - i < 2) return null
        val c = FloatArray(12)
        for (s in i until j) for (p in 0 until 12) c[p] += chroma[s * 12 + p]
        return c
    }

    /** A voice is heard at [ms] on the track (false where nothing was heard). */
    fun voiced(ms: Double): Boolean {
        val i = kotlin.math.floor((ms - heardFromMs) / 1000).toInt()
        return i in voice.indices && voice[i] >= 0.5f
    }

    /** The downbeat nearest to [ms]. */
    fun nearestBar(ms: Double): Double = if (!hasGrid) ms else downbeatMs + Math.round((ms - downbeatMs) / barMs) * barMs
    /** The first downbeat at or after [ms] (a few ms early counts). */
    fun barAtOrAfter(ms: Double): Double = if (!hasGrid) ms else downbeatMs + Math.ceil((ms - downbeatMs - 30) / barMs) * barMs
    /** The first beat at or after [ms]. */
    fun beatAtOrAfter(ms: Double): Double = if (!hasGrid) ms else downbeatMs + Math.ceil((ms - downbeatMs - 30) / beatMs) * beatMs
    /** How steadily the beat holds over [a]…[b]: the share of the grid's beats that land on a hit (an onset well above
     *  the average there, within 35 ms). Null with no grid or under 8 beats heard. A low share: beats skipped or the
     *  tempo wandering, so a long beatmatched overlap would drift. */
    fun beatFit(a: Double, b: Double): Double? {
        if (!hasGrid || onset.isEmpty()) return null
        val lo = maxOf(a, heardFromMs.toDouble()); val hi = minOf(b, heardToMs)
        val i0 = ((lo - heardFromMs) / hopMs).roundToInt(); val i1 = ((hi - heardFromMs) / hopMs).roundToInt()
        if (i1 - i0 <= 8) return null
        var mean = 0f; for (i in i0 until i1) mean += onset[i]; mean /= (i1 - i0)
        val w = maxOf(1, (35 / hopMs).roundToInt())
        var n = 0; var hits = 0; var t = beatAtOrAfter(lo)
        while (t < hi) {
            val c = ((t - heardFromMs) / hopMs).roundToInt()
            var m = 0f
            for (j in maxOf(0, c - w)..minOf(onset.size - 1, c + w)) m = maxOf(m, onset[j])
            n++; if (m >= 1.5f * mean) hits++
            t += beatMs
        }
        return if (n >= 8) hits.toDouble() / n else null
    }
    /** The open decision O1 (for the log only; [beatFit] still decides): whether the grid holds, apart from how many
     *  hits there are. Strong hits are the onset's peaks at 2× its median on [a]…[b] (and at least a tenth of its
     *  largest, so a quiet stretch gives no noise), 70 ms apart at least. align: the share of their strength within
     *  35 ms of the grid's eighths. drift: how far those on the grid move off it from the start to the end (the
     *  Theil–Sen slope of their offsets, times the length), ms. presence: the share of whole bars with a hit within
     *  35 ms of a quarter (at a quarter of the strong hits there at least); brk: the longest run of bars without. Null under 8 strong hits or 4 bars. Same as iOS. */
    class GridStats(val align: Double, val drift: Double, val presence: Double, val brk: Int, val peaks: Int) {
        /** For the log only: how the strong hits keep to the grid's quarters, eighths and sixteenths whatever its
         *  phase (the strength-weighted resultant length of their phases, 0…1; about 1/√peaks by chance), and where
         *  they sit against the quarters on average (ms, + late). */
        var r4 = 0.0; var r8 = 0.0; var r16 = 0.0; var lag = 0.0
        /** For the log only, a drift that does not lean on the ±35 ms window: the stretch in four parts, in each the
         *  strength-weighted mean phase of all strong hits against the grid's eighths, unwrapped part to part; the
         *  spread of those offsets (ms). Parts whose hits keep no eighth period (R under 0.3, or under 3 hits) are
         *  left out; null when fewer than two parts are left. */
        var drift2: Double? = null
    }
    fun gridStats(a: Double, b: Double): GridStats? {
        if (!hasGrid || onset.isEmpty()) return null
        val lo = maxOf(a, heardFromMs.toDouble()); val hi = minOf(b, heardToMs)
        val i0 = maxOf(0, ((lo - heardFromMs) / hopMs).roundToInt()); val i1 = minOf(onset.size, ((hi - heardFromMs) / hopMs).roundToInt())
        if (i1 - i0 <= 8 || hi - lo < 16 * beatMs) return null
        val sorted = onset.copyOfRange(i0, i1).sorted()
        val thr = maxOf(2 * sorted[sorted.size / 2], 0.1f * sorted.last())
        if (thr <= 0f) return null
        val g = maxOf(1, (70 / hopMs).roundToInt())
        val pt = ArrayList<Double>(); val pv = ArrayList<Double>()
        for (i in i0 until i1) {
            if (onset[i] < thr) continue
            var top = true
            for (j in maxOf(i0, i - g)..minOf(i1 - 1, i + g)) if (j != i && (onset[j] > onset[i] || (onset[j] == onset[i] && j < i))) { top = false; break }
            if (top) { pt += heardFromMs + i * hopMs; pv += onset[i].toDouble() }
        }
        if (pt.size < 8) return null
        fun off(t: Double, step: Double): Double { val k = Math.round((t - downbeatMs) / step).toDouble(); return t - (downbeatMs + k * step) }
        val on = pt.indices.filter { abs(off(pt[it], beatMs / 2)) <= 35 }
        val align = on.sumOf { pv[it] } / pv.sum()
        val slopes = ArrayList<Double>()
        for (x in on.indices) for (y in x + 1 until on.size) {
            val tx = pt[on[x]]; val ty = pt[on[y]]
            if (ty - tx > 1) slopes += (off(ty, beatMs / 2) - off(tx, beatMs / 2)) / (ty - tx)
        }
        val drift = if (slopes.isEmpty()) 0.0 else abs(slopes.sorted()[slopes.size / 2]) * (hi - lo)
        // A bar counts as played only with a hit at a quarter of the strong ones on the grid (their 90th percentile)
        // at least: a pad or a voice in a break leaves faint peaks that may land on the grid by chance.
        val strong = if (on.isEmpty()) 0.0 else on.map { pv[it] }.sorted()[on.size * 9 / 10]
        var bars = 0; var hit = 0; var run = 0; var brk = 0; var bar = barAtOrAfter(lo)
        while (bar + 4 * beatMs <= hi + 1) {
            val has = on.any { val t = pt[it]; pv[it] >= 0.25 * strong && t >= bar - 35 && t < bar + 4 * beatMs - 35 && abs(off(t, beatMs)) <= 35 }
            bars++; if (has) { hit++; run = 0 } else { run++; brk = maxOf(brk, run) }
            bar += 4 * beatMs
        }
        if (bars < 4) return null
        val stats = GridStats(align, drift, hit.toDouble() / bars, brk, pt.size)
        val total = pv.sum()
        fun phase(step: Double): Pair<Double, Double> {
            var c = 0.0; var s = 0.0
            for (k in pt.indices) { val a = 2 * PI * (pt[k] - downbeatMs) / step; c += pv[k] * kotlin.math.cos(a); s += pv[k] * kotlin.math.sin(a) }
            return Pair(kotlin.math.hypot(c, s) / total, kotlin.math.atan2(s, c) / (2 * PI) * step)
        }
        val q = phase(beatMs)
        stats.r4 = q.first; stats.lag = q.second; stats.r8 = phase(beatMs / 2).first; stats.r16 = phase(beatMs / 4).first
        val step = beatMs / 2; val part = (hi - lo) / 4
        val offs = ArrayList<Double>()
        for (k in 0 until 4) {
            val a0 = lo + k * part; val a1 = a0 + part
            var c = 0.0; var sn = 0.0; var w = 0.0; var n = 0
            for (j in pt.indices) if (pt[j] >= a0 && pt[j] < a1) {
                val a = 2 * PI * (pt[j] - downbeatMs) / step; c += pv[j] * kotlin.math.cos(a); sn += pv[j] * kotlin.math.sin(a); w += pv[j]; n++
            }
            if (n < 3 || w <= 0 || kotlin.math.hypot(c, sn) / w < 0.3) continue
            val o = kotlin.math.atan2(sn, c) / (2 * PI) * step
            if (offs.isEmpty()) offs += o else { val last = offs.last(); var d = o - last; d -= Math.round(d / step) * step; offs += last + d }
        }
        if (offs.size >= 2) stats.drift2 = offs.max() - offs.min()
        return stats
    }

    /** The first section change at least [minBars] bars after [ms], if any. */
    fun sectionAfter(ms: Double, minBars: Double): Double? = sections.firstOrNull { it >= ms + minBars * 4 * beatMs - 30 }
    /** The last section change at or before [ms], if any. */
    fun sectionAtOrBefore(ms: Double): Double? = sections.lastOrNull { it <= ms + 30 }
}

/** Where a whole track's beats hit, for the screen to pulse with: 0…1 per hop, jumping on each kick and dying away. */
class Pulse(val hopMs: Double, val curve: FloatArray) {
    fun at(ms: Long): Float { val i = (ms / hopMs).toInt(); return if (i in curve.indices) curve[i] else 0f }
}

@OptIn(UnstableApi::class)
object Analyzer {
    private const val HOP_S = 0.0116

    /**
     * Decodes [fromMs]…[toMs] of a track (through the same sources as playback) and measures it. Null on failure.
     * [ending]: the piece is a track's end, so its loud part to check the tempo on is the last one, not the first.
     */
    fun analyze(app: App, id: String, fromMs: Long, toMs: Long, ending: Boolean, deadlineMs: Long = 25_000): Features? {
        val started = SystemClock.elapsedRealtime()
        val env = runCatching { decode(app, id, fromMs.coerceAtLeast(0), toMs, started + deadlineMs, keep = true) }
            .onFailure { Log.w("YMUC", "automix: decode $id failed: ${it.message}") }.getOrNull() ?: return null
        if (env.size < 200) return null
        return env.features(ending).also {
            it.heardFromMs = env.startMs
            it.chroma = Listen.chroma(env.kept, env.keptCount, env.keptRate)
            Voice.voice(app, env.kept, env.keptCount, env.keptRate)?.let { v -> it.voice = v; it.voiceKnown = true }
            Log.i("YMUC", "automix: $id voice ${if (!it.voiceKnown) "unknown" else it.voice.joinToString("") { v -> if (v >= 0.5f) "V" else if (v >= 0.2f) "v" else "." }}")
            Log.i("YMUC", "automix: $id ${fromMs / 1000}-${toMs / 1000}s bpm=${"%.1f".format(it.bpm)} conf=${"%.2f".format(it.confidence)} " +
                "steady=${it.steady} meter=${it.meter}/4 sound=${it.firstSoundMs} body=${it.bodyStartMs}-${it.bodyEndMs} intro=${"%.0f".format(it.introDb)}dB " +
                "in ${SystemClock.elapsedRealtime() - started}ms")
        }
    }

    /** Decodes a whole track and finds its beats (a few seconds of work). Null on failure. */
    fun pulse(app: App, id: String, deadlineMs: Long = 45_000): Pulse? {
        val started = SystemClock.elapsedRealtime()
        val env = runCatching { decode(app, id, 0, 24L * 3600_000, started + deadlineMs) }
            .onFailure { Log.w("YMUC", "beats: decode $id failed: ${it.message}") }.getOrNull() ?: return null
        if (env.size < 200) return null
        return Pulse(env.hopMs, env.pulse()).also { Log.i("YMUC", "beats: $id ${env.size} hops in ${SystemClock.elapsedRealtime() - started}ms") }
    }

    private fun decode(app: App, id: String, fromMs: Long, toMs: Long, deadline: Long, keep: Boolean = false): Envelope? {
        val source = Media3Source(TrackDataSource(app), Uri.parse("ymuc://track/$id"))
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(source)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0); c.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var env: Envelope? = null
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (SystemClock.elapsedRealtime() < deadline) {
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0 || ex.sampleTime > toMs * 1000) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val buf = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    val ptsMs = info.presentationTimeUs / 1000
                    if (info.size > 0 && ptsMs >= fromMs - 50 && ptsMs <= toMs) {
                        val e = env ?: Envelope(rate, ptsMs, keep).also { env = it }
                        if (float) { val fb = buf.asFloatBuffer(); val n = fb.remaining() / channels
                            for (k in 0 until n) { var s = 0f; for (ch in 0 until channels) s += fb.get(); e.add(s / channels) } }
                        else { val sb = buf.asShortBuffer(); val n = sb.remaining() / channels
                            for (k in 0 until n) { var s = 0f; for (ch in 0 until channels) s += sb.get() / 32768f; e.add(s / channels) } }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || ptsMs > toMs) break
                }
            }
            return env
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            runCatching { ex.release() }; runCatching { source.close() }
        }
    }

    /** Per-hop loudness of the whole sound and of the bass (below ~150 Hz). */
    private class Envelope(val rate: Int, val startMs: Long, keep: Boolean = false) {
        /** With [keep]: the sound itself, at half the rate above 32 kHz (for the notes; 11 kHz of it is plenty). */
        private val half = rate >= 32_000
        val keptRate = if (half) rate / 2 else rate
        var kept = FloatArray(if (keep) keptRate * 64 else 0); private set
        var keptCount = 0; private set
        private val keeping = keep
        private var odd = false; private var prev = 0f
        val hop = max(64, (rate * HOP_S).roundToInt())
        val hopMs = hop * 1000.0 / rate
        private val a = 1 - exp(-2 * PI * 150 / rate).toFloat()
        private var low = 0f
        private var sumAll = 0.0; private var sumLow = 0.0; private var n = 0
        val all = ArrayList<Float>(4096); val bass = ArrayList<Float>(4096)
        val size get() = all.size

        fun add(x: Float) {
            if (keeping) {
                if (!half || odd) {
                    if (keptCount == kept.size) kept = kept.copyOf(kept.size * 2)
                    kept[keptCount++] = if (half) (prev + x) / 2 else x
                }
                prev = x; odd = !odd
            }
            low += a * (x - low)
            sumAll += x * x; sumLow += low * low
            if (++n == hop) { all += (sumAll / n).toFloat(); bass += (sumLow / n).toFloat(); sumAll = 0.0; sumLow = 0.0; n = 0 }
        }

        /**
         * The beats as a pulse, like the big players do: a jump on every beat of the track's tempo, as big as the
         * hit on that beat (a kick more, a quiet beat less, quiet parts least), dying away before the next one.
         * The beats are the best chain of onsets about a beat apart (dynamic programming, after D. Ellis's beat
         * tracker), so they stay on the beat through breaks and fills.
         */
        fun pulse(): FloatArray {
            val n = all.size; val hopS = hopMs / 1000; val fps = 1 / hopS
            val curve = FloatArray(n)
            if (n < 64) return curve
            val fl = ((all.maxOrNull() ?: 0f).coerceAtLeast(1e-9f) * 1e-5f).toDouble()
            val o = DoubleArray(n)
            for (i in 2 until n) {
                val db = ln(bass[i] + fl) - ln(bass[i - 2] + fl); val da = ln(all[i] + fl) - ln(all[i - 2] + fl)
                o[i] = 0.7 * max(0.0, db) + 0.3 * max(0.0, da)
            }
            val period = tempo(o, 0, n, fps).first
            if (period <= 4) return curve
            // Loudness over the second around each moment, against the loud parts.
            val w = (0.5 / hopS).roundToInt()
            val ca = DoubleArray(n + 1)
            for (i in 0 until n) ca[i + 1] = ca[i] + all[i]
            val loud = DoubleArray(n) { i -> val lo = max(0, i - w); val hi = min(n, i + w + 1); 10 * log10((ca[hi] - ca[lo]) / (hi - lo) + 1e-12) }
            val ref = loud.sorted()[(n * 0.9).toInt().coerceAtMost(n - 1)]
            // The beat chain.
            val mean = o.average()
            val sd = sqrt(o.sumOf { (it - mean) * (it - mean) } / n) + 1e-9
            val score = DoubleArray(n) { o[it] / sd }
            val back = IntArray(n) { -1 }
            val near = (period / 2).roundToInt().coerceAtLeast(1); val far = (period * 2).roundToInt()
            val penalty = DoubleArray(far + 1) { g -> if (g < near) 0.0 else ln(g / period).let { 100 * it * it } }
            for (t in near until n) {
                var best = Double.NEGATIVE_INFINITY; var arg = -1
                for (tau in max(0, t - far)..t - near) {
                    val sc = score[tau] - penalty[t - tau]
                    if (sc > best) { best = sc; arg = tau }
                }
                score[t] += best; back[t] = arg
            }
            var t = (n - period.roundToInt()).coerceAtLeast(0)
            for (i in t until n) if (score[i] > score[t]) t = i
            val beats = ArrayList<Int>()
            while (t >= 0) { beats += t; t = back[t] }
            beats.reverse()
            // How hard each beat hits.
            val hits = DoubleArray(beats.size) { k -> val b = beats[k]; var m = 0.0; for (j in max(0, b - 2)..min(n - 1, b + 2)) m = max(m, o[j]); m }
            val r = hits.sorted()[(hits.size * 0.9).toInt().coerceAtMost(hits.size - 1)].coerceAtLeast(1e-9)
            val decay = exp(-hopS / 0.12).toFloat()
            var k = 0; var v = 0f
            for (i in 0 until n) {
                v *= decay
                if (k < beats.size && beats[k] == i) {
                    val gate = ((loud[i] - (ref - 18)) / 12).coerceIn(0.0, 1.0)
                    v = max(v, ((0.25 + 0.75 * min(1.0, hits[k] / r)) * gate).toFloat()); k++
                }
                curve[i] = v
            }
            return curve
        }

        /** The tempo over hops [from]…[to]: the beat in hops (0 if none) and how sure it is. */
        private fun tempo(o: DoubleArray, from: Int, to: Int, fps: Double): Pair<Double, Double> {
            val count = to - from
            val minLag = (fps * 60 / 180).toInt(); val maxLag = (fps * 60 / 70).toInt().coerceAtMost(count / 3)
            if (maxLag <= minLag + 2) return 0.0 to 0.0
            var mean = 0.0; for (i in from until to) mean += o[i]; mean /= count
            var zero = 0.0; for (i in from until to) zero += (o[i] - mean) * (o[i] - mean)
            val ac = DoubleArray(maxLag + 2)
            for (lag in (minLag - 1).coerceAtLeast(1)..maxLag + 1) {
                var s = 0.0; for (i in from until to - lag) s += (o[i] - mean) * (o[i + lag] - mean)
                ac[lag] = s
            }
            // The autocorrelation peak between 70 and 180 BPM, gently preferring ~120.
            var bestLag = -1; var bestScore = 0.0
            for (lag in minLag..maxLag) {
                val bpm = 60 * fps / lag
                val score = ac[lag] * exp(-0.5 * (log2(bpm / 120) / 0.7).let { it * it })
                if (score > bestScore) { bestScore = score; bestLag = lag }
            }
            if (bestLag <= 0 || zero <= 0) return 0.0 to 0.0
            val y0 = ac[bestLag - 1]; val y1 = ac[bestLag]; val y2 = ac[bestLag + 1]
            val d = (y0 - 2 * y1 + y2).let { if (it != 0.0) 0.5 * (y0 - y2) / it else 0.0 }.coerceIn(-0.5, 0.5)
            return (bestLag + d) to y1 / zero
        }

        /** A time on the track, ms, as hops from the piece's start. */
        private fun hopAt(ms: Double) = (ms - startMs) / hopMs

        fun features(ending: Boolean): Features {
            val count = all.size
            val fps = 1000.0 / hopMs
            val peak = (all.maxOrNull() ?: 0f).coerceAtLeast(1e-9f)
            val floor = peak * 1e-5f
            // Onsets: rises of the bass (kicks) and of the whole sound, on a log scale.
            val onset = DoubleArray(count)
            for (i in 1 until count) {
                val dl = ln((bass[i] + floor).toDouble()) - ln((bass[i - 1] + floor).toDouble())
                val da = ln((all[i] + floor).toDouble()) - ln((all[i - 1] + floor).toDouble())
                onset[i] = 0.6 * max(0.0, dl) + 0.4 * max(0.0, da)
            }

            // Loudness, smoothed over ~1 s, against the loud parts of this piece.
            val win = fps.roundToInt().coerceAtLeast(1)
            val db = DoubleArray(count)
            var acc = 0.0
            for (i in 0 until count) {
                acc += all[i]; if (i >= win) acc -= all[i - win]
                db[i] = 10 * log10(acc / minOf(i + 1, win) + 1e-12)
            }
            val ref = db.sorted()[(count * 0.9).toInt().coerceAtMost(count - 1)]
            val instant = DoubleArray(count) { 10 * log10(all[it] + 1e-12) }
            val first = instant.indexOfFirst { it > ref - 30 }.coerceAtLeast(0)
            val bodyStart = db.indexOfFirst { it > ref - 6 }.let { if (it < 0) first else (it - win / 2).coerceAtLeast(first) }
            val bodyEnd = db.indexOfLast { it > ref - 8 }.let { if (it < 0) count - 1 else it }
            val introDb = if (bodyStart - first < win) 0.0 else db.copyOfRange(first, bodyStart).sorted()[(bodyStart - first) / 2] - ref

            // Tempo over the whole piece and over its loud part (the 30 s before its end, or after its start).
            // Rap and trap easily read as 2:3 of themselves; a beat that holds in both is one to mix on.
            val span = (30 * fps).toInt()
            val (lo, hi) = if (ending) (bodyEnd - span).coerceAtLeast(0) to bodyEnd else bodyStart to (bodyStart + span).coerceAtMost(count)
            val (pAll, cAll) = tempo(onset, 0, count, fps)
            val (pBody, cBody) = if (hi - lo >= 12 * fps) tempo(onset, lo, hi, fps) else 0.0 to 0.0
            val steady = pAll > 0 && pBody > 0 && kotlin.math.abs(pAll / pBody - 1) < 0.02 && cAll >= 0.06 && cBody >= 0.05
            val (period, conf) = if (steady || pBody <= 0) pAll to cAll else pBody to cBody

            var beatMs = 0.0; var bpm = 0.0; var downMs = 0.0
            var meter = 4; var accents = DoubleArray(3)
            if (period > 0) {
                // Beat phase: the comb along the onsets that collects the most.
                var bestPhase = 0; var phaseScore = Double.NEGATIVE_INFINITY
                for (p in 0 until period.toInt().coerceAtLeast(1)) {
                    var s = 0.0; var t = p.toDouble()
                    while (t < count) { val i = t.roundToInt().coerceAtMost(count - 1); s += onset[i] + 0.5 * (onset.getOrElse(i - 1) { 0.0 } + onset.getOrElse(i + 1) { 0.0 }); t += period }
                    if (s > phaseScore) { phaseScore = s; bestPhase = p }
                }
                // The bar's «one»: of the four beat positions, the one with the most bass.
                var bestBar = 0; var barScore = -1.0
                for (j in 0 until 4) {
                    var s = 0.0; var t = bestPhase + j * period
                    while (t < count) { s += bass[t.roundToInt().coerceAtMost(count - 1)]; t += 4 * period }
                    if (s > barScore) { barScore = s; bestBar = j }
                }
                beatMs = period * hopMs; bpm = 60_000 / beatMs
                downMs = startMs + (bestPhase + bestBar * period) * hopMs
                if (conf < 0.06) beatMs = 0.0
                // Time signature: the bass on every beat, and how it repeats every 2, 3 and 4 beats. In 4/4 the kick
                // comes back every 2 or 4 beats; a waltz's bass every 3, and much more than every 2 or 4. Same as iOS.
                val acc = ArrayList<Double>()
                var bt = bestPhase.toDouble()
                while (bt < count) {
                    val c = bt.roundToInt(); var m = 0f
                    for (j in max(0, c - 2)..min(count - 1, c + 2)) m = max(m, bass[j])
                    acc += ln((m + floor).toDouble()); bt += period
                }
                if (acc.size >= 32) {
                    // Against the 12 beats around each (a loud chorus or a quiet verse is not an accent).
                    val a = acc.indices.map { k -> var sum = 0.0; val lo = max(0, k - 6); val hi = min(acc.size - 1, k + 6); for (j in lo..hi) sum += acc[j]; acc[k] - sum / (hi - lo + 1) }
                    val zero = a.sumOf { it * it }
                    fun r(l: Int): Double { if (zero <= 0) return 0.0; var x = 0.0; for (k in 0 until a.size - l) x += a[k] * a[k + l]; return x / zero }
                    accents = doubleArrayOf(r(2), r(3), r(4))
                    if (accents[1] > 0.4 && accents[1] > accents[0] + 0.2 && accents[1] > accents[2] + 0.2) meter = 3
                }
            }
            // Phrases: music changes every 8 bars (a new verse, the drop, the outro). Of the 8 ways to lay an 8-bar grid
            // on the bars, the one whose lines fall where the loudness and the bass change most.
            var phraseMs = downMs; var phraseSure = 0.0
            val sections = ArrayList<Double>()
            if (beatMs > 0) {
                val barH = 4 * period
                val d0 = hopAt(downMs).let { it - Math.floor(it / barH) * barH }
                val nb = ((count - d0) / barH).toInt()
                if (nb >= 12) {
                    val e = DoubleArray(nb); val l = DoubleArray(nb)
                    for (b in 0 until nb) {
                        val a = (d0 + b * barH).roundToInt(); val z = min(count, (d0 + (b + 1) * barH).roundToInt())
                        var sa = 0.0; var sl = 0.0; for (i in a until z) { sa += all[i]; sl += bass[i] }
                        e[b] = 10 * log10(sa / max(1, z - a) + 1e-12); l[b] = 10 * log10(sl / max(1, z - a) + 1e-12)
                    }
                    val nov = DoubleArray(nb)
                    for (b in 2 until nb - 1) nov[b] = abs((e[b] + e[b + 1]) - (e[b - 1] + e[b - 2])) / 2 + 0.5 * abs((l[b] + l[b + 1]) - (l[b - 1] + l[b - 2])) / 2
                    val sums = DoubleArray(8); val ns = IntArray(8)
                    for (b in 2 until nb - 1) { sums[b % 8] += nov[b]; ns[b % 8]++ }
                    // Sections: bars where the music changes far more than usual (a local peak, 1σ above the mean).
                    val nm = nov.sum() / maxOf(1, nb - 3)
                    var vs = 0.0; for (b in 2 until nb - 1) vs += (nov[b] - nm) * (nov[b] - nm)
                    val nsd = kotlin.math.sqrt(vs / maxOf(1, nb - 3))
                    for (b in 2 until nb - 1) if (nov[b] > nm + nsd && nov[b] >= nov[b - 1] && nov[b] >= (if (b + 1 < nb) nov[b + 1] else 0.0))
                        sections += startMs + (d0 + b * barH) * hopMs
                    val avg = DoubleArray(8) { if (ns[it] > 0) sums[it] / ns[it] else 0.0 }
                    val k = avg.indices.maxBy { avg[it] }
                    val mean = avg.average()
                    phraseSure = ((avg[k] - mean) / (mean + 1e-9)).coerceIn(0.0, 1.0)
                    phraseMs = startMs + (d0 + k * barH) * hopMs
                }
            }
            fun ms(i: Int) = startMs + (i * hopMs).toLong()
            val last = instant.indexOfLast { it > ref - 30 }.let { if (it < 0) count - 1 else it }
            return Features(beatMs, downMs, bpm, conf, ms(first), ms(bodyEnd), ms(bodyStart), steady && beatMs > 0, introDb,
                phraseMs, phraseSure, ref, FloatArray(count) { onset[it].toFloat() }, hopMs).also {
                it.sections = sections; it.lastSoundMs = ms(last)
                it.meter = if (beatMs > 0) meter else 4; it.accents = accents
                // A second's level, every second (the smoothing runs over the second before each point).
                it.levels = FloatArray((count * hopMs / 1000).toInt()) { s -> (db[(((s + 1) * 1000.0 / hopMs).roundToInt() - 1).coerceIn(0, count - 1)] - ref).toFloat() }
            }
        }
    }
}

/** Lets MediaExtractor read a track through a Media3 DataSource, reopening it where it jumps. */
@OptIn(UnstableApi::class)
private class Media3Source(private val source: DataSource, private val uri: Uri) : MediaDataSource() {
    private var open = false
    private var at = 0L
    private var length = -2L
    private val skip = ByteArray(16 * 1024)

    private fun openAt(position: Long) {
        if (open) runCatching { source.close() }
        val n = source.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
        if (length == -2L) length = if (n == C.LENGTH_UNSET.toLong()) -1 else position + n
        open = true; at = position
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (length >= 0 && position >= length) return -1
        if (!open || position < at || position - at > 512 * 1024) openAt(position)
        while (at < position) {
            val r = source.read(skip, 0, minOf(skip.size.toLong(), position - at).toInt())
            if (r == C.RESULT_END_OF_INPUT) return -1
            at += r
        }
        val r = source.read(buffer, offset, size)
        if (r == C.RESULT_END_OF_INPUT) return -1
        at += r
        return r
    }

    override fun getSize(): Long { if (length == -2L) openAt(0); return length }
    override fun close() { if (open) runCatching { source.close() }; open = false }
}

/** What O1 would decide for a mix from two tracks' stats (the worse of them): "reject", "short", "any", or "unknown"
 *  when neither was measured (one side unmeasured counts as at most "short"). For the log only. Same as iOS. */
fun o1Verdict(a: Features.GridStats?, b: Features.GridStats?): String {
    fun one(s: Features.GridStats) = if (s.align < 0.6 || s.drift > 25 || s.brk >= 2) 0 else if (s.align < 0.8 || s.presence < 0.5) 1 else 2
    val known = listOfNotNull(a, b)
    if (known.isEmpty()) return "unknown"
    val v = minOf(known.minOf { one(it) }, if (known.size < 2) 1 else 2)
    return listOf("reject", "short", "any")[v]
}
fun o1Note(s: Features.GridStats?): String =
    s?.let { "align ${"%.2f".format(it.align)} drift ${"%.0f".format(it.drift)} ms presence ${"%.2f".format(it.presence)} brk ${it.brk} peaks ${it.peaks} " +
        "[R 4/8/16 ${"%.2f/%.2f/%.2f".format(it.r4, it.r8, it.r16)} lag ${"%+.0f".format(it.lag)} ms drift2 ${it.drift2?.let { d -> "%.0f ms".format(d) } ?: "-"}]" } ?: "not measured"
