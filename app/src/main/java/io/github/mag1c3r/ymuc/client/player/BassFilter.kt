package io.github.mag1c3r.ymuc.client.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A deck's DJ controls, on the player's own audio:
 *  - [low], [mid], [high]: the three bands of an isolator (Linkwitz–Riley crossovers at 200 Hz and 2.5 kHz), each
 *    0…1 (1 = untouched, 0 = gone);
 *  - [trimDb]: the level, to match the next track's loudness to this one's;
 *  - [highPassHz]: the filter knob, a high-pass that sweeps up to thin the track out (0 = off);
 *  - [dry]: the track itself (1) or nothing of it (0), while its echo rings on;
 *  - [echoSend]: how much goes into the echo, a delay of [echoMs] that repeats and fades;
 *  - the DJ effects: a beat repeat ([repeatMs], the slice's length; 0 off), a tape stop ([tapeStop], 0…1: how far the
 *    tape has slowed; 0 off) and a gate in time ([gateMs], its step, 0 off; [gateDepth], how deep it cuts, 0…1).
 * Every control moves smoothly (tens of ms), so nothing clicks. All at rest, the sound passes untouched.
 */
@OptIn(UnstableApi::class)
class BassFilter : BaseAudioProcessor() {
    @Volatile var low = 1f
    @Volatile var mid = 1f
    @Volatile var high = 1f
    @Volatile var trimDb = 0f
    @Volatile var highPassHz = 0f
    @Volatile var dry = 1f
    @Volatile var echoSend = 0f
    @Volatile var echoMs = 500f
    @Volatile var repeatMs = 0f
    @Volatile var tapeStop = 0f
    @Volatile var gateMs = 0f
    @Volatile var gateDepth = 0f

    /** Back to rest (the level stays: it eases back on its own after a mix). */
    fun rest() { low = 1f; mid = 1f; high = 1f; highPassHz = 0f; dry = 1f; echoSend = 0f; repeatMs = 0f; tapeStop = 0f; gateMs = 0f; gateDepth = 0f }
    fun restAll() { rest(); trimDb = 0f }
    val atRest get() = low == 1f && mid == 1f && high == 1f && highPassHz == 0f && dry == 1f && echoSend == 0f &&
        repeatMs == 0f && tapeStop == 0f && gateMs == 0f

    /** How loud the sound is coming in and going out (peaks, slowly falling), for the check after a mix. */
    @Volatile var inLevel = 0f; private set
    @Volatile var outLevel = 0f; private set
    /** When sound last went through, ms of [android.os.SystemClock.elapsedRealtime]. */
    @Volatile var heardAt = 0L; private set
    /** Frames that have gone through (the filter works ahead of what is heard, by the audio output's buffer), how many
     *  times it was flushed (a seek), and its sample rate. */
    @Volatile var framesDone = 0L; private set
    @Volatile var flushes = 0; private set
    @Volatile var sampleRate = 44100; private set

    private var rate = 44100
    private var channels = 2
    private var float = false
    private var curBands = floatArrayOf(1f, 1f, 1f)
    private var curTrim = 1f
    private var curHp = 0f
    private var curDry = 1f
    private var curSend = 0f
    private val lp1 = Biquad(); private val lp2 = Biquad(); private val hp1 = Biquad(); private val hp2 = Biquad()
    private val hp = Biquad()
    private var echo = FloatArray(0)
    private var echoAt = 0
    private var echoEnergy = 0f
    /** The DJ effects' memory: the last 4 seconds of the track as it leaves the filter (frames × channels), the slice a
     *  beat repeat loops (where it starts, its length, how far it has played), where a tape stop reads (it falls behind
     *  as the tape slows) and how far the gate has walked and how open it is, per channel. Same as the iOS app's. */
    private var cap = FloatArray(0)
    private var capAt = 0
    private var repFrom = 0; private var repLen = 0; private var repPhase = 0; private var repMix = 0f
    private var tapePos = 0.0; private var tapeOn = false; private var curTape = 0f
    private var gateLen = 0; private var gateN = 0; private var curGateDepth = 0f
    private val gateGain = FloatArray(8) { 1f }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        rate = inputAudioFormat.sampleRate; sampleRate = rate; channels = inputAudioFormat.channelCount.coerceIn(1, 8)
        float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        lp1.lowPass(200f, rate); lp2.lowPass(200f, rate); hp1.highPass(2500f, rate); hp2.highPass(2500f, rate)
        hp.highPass(curHp, rate)
        echo = FloatArray((rate * 1.6).toInt() * channels); echoAt = 0
        cap = FloatArray(rate * 4 * channels); capAt = 0; repLen = 0; repMix = 0f; tapeOn = false; gateLen = 0; gateGain.fill(1f)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val bytes = if (float) 4 else 2
        val frames = size / (bytes * channels)
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val delay = ((echoMs / 1000f * rate).toInt().coerceIn(1, echo.size / channels - 1)) * channels
        var done = 0
        while (done < frames) {
            val block = minOf(128, frames - done)
            val blockS = block.toFloat() / rate
            // Bands: all the way in 60 ms at most (a bass swap is quick but never a click). Filter: glides in octaves.
            val b0 = curBands.copyOf()
            val targets = floatArrayOf(low, mid, high)
            for (k in 0..2) curBands[k] = b0[k] + (targets[k] - b0[k]).coerceIn(-blockS / 0.06f, blockS / 0.06f)
            val t0 = curTrim; val tT = 10f.pow(trimDb.coerceIn(-24f, 12f) / 20f)
            curTrim = t0 + (tT - t0).coerceIn(-blockS / 0.2f, blockS / 0.2f)
            val split = b0.any { it != 1f } || curBands.any { it != 1f }
            val hpT = highPassHz
            if (curHp != hpT) {
                curHp = when {
                    hpT <= 0f && curHp < 25f -> 0f
                    hpT <= 0f -> curHp * exp(-blockS / 0.05f).toFloat()
                    curHp <= 0f -> 20f
                    else -> {
                        val k = exp(ln(hpT / curHp) * minOf(1f, blockS / 0.04f))
                        if (abs(hpT - curHp * k) < 1f) hpT else curHp * k
                    }
                }
                hp.highPass(curHp, rate)
            }
            val dryT = dry; val sendT = echoSend
            val d0 = curDry; val s0 = curSend
            val dStep = (dryT - d0).coerceIn(-blockS / 0.03f, blockS / 0.03f)
            val sStep = (sendT - s0).coerceIn(-blockS / 0.03f, blockS / 0.03f)
            curDry = d0 + dStep; curSend = s0 + sStep
            val echoOn = s0 > 0f || curSend > 0f || echoEnergy > 1e-7f
            // The effects. A beat repeat loops the slice that has just played (the mix switches it on a beat, so the
            // slice is the last beat, half beat…); a new length takes a new slice. A tape stop reads the memory slower
            // and slower, so the pitch falls with it. A gate cuts in steps counted from the moment it starts.
            val capFrames = cap.size / channels
            val wantRep = if (repeatMs > 0f && capFrames > 0) (repeatMs / 1000f * rate).toInt().coerceIn(64, capFrames / 2) else 0
            if (wantRep > 0 && wantRep != repLen) { repFrom = (capAt - wantRep + capFrames) % capFrames; repLen = wantRep; repPhase = 0 }
            val rm0 = repMix
            repMix = rm0 + ((if (wantRep > 0) 1f else 0f) - rm0).coerceIn(-blockS / 0.005f, blockS / 0.005f)
            val rm1 = repMix
            if (rm1 == 0f && wantRep == 0) repLen = 0
            val repOn = repLen > 0 && (rm0 > 0f || rm1 > 0f)
            val ts0 = curTape; val ts1 = tapeStop
            curTape = ts1
            if (ts1 > 0f && !tapeOn && capFrames > 0) { tapeOn = true; tapePos = capAt.toDouble() }
            if (ts1 <= 0f && ts0 <= 0f) tapeOn = false
            val tapeRun = tapeOn
            val wantGate = if (gateMs > 0f) maxOf(32, (gateMs / 1000f * rate).toInt()) else 0
            if (wantGate != gateLen) { gateLen = wantGate; gateN = 0 }
            val gd0 = curGateDepth
            curGateDepth = gd0 + ((if (gateLen > 0) gateDepth else 0f) - gd0).coerceIn(-blockS / 0.05f, blockS / 0.05f)
            val gd1 = curGateDepth
            val gateOn = gateLen > 0 || gd0 > 0f || gd1 > 0f
            val gateK = (1 - exp(-1.0 / (0.002 * rate))).toFloat()
            var energy = 0f
            var pin = 0.0; var pout = 0.0
            for (f in 0 until block) {
                val g = (f + 1f) / block
                val gd = (d0 + dStep * g) * (t0 + (curTrim - t0) * g); val gs = s0 + sStep * g
                val gl = b0[0] + (curBands[0] - b0[0]) * g; val gm = b0[1] + (curBands[1] - b0[1]) * g; val gh = b0[2] + (curBands[2] - b0[2]) * g
                val tk = ts0 + (ts1 - ts0) * g
                val tapeGain = sqrt(maxOf(0f, 1 - tk).toDouble())
                val rm = rm0 + (rm1 - rm0) * g
                val depth = gd0 + (gd1 - gd0) * g
                val open = if (gateLen > 0) (if ((gateN + f) % gateLen < gateLen / 2) 1f else 0f) else 1f
                for (c in 0 until channels) {
                    val x = if (float) input.float.toDouble() else input.short / 32768.0
                    if (abs(x) > pin) pin = abs(x)
                    // Low and high from the crossovers (always run, so they are settled when a band moves), the mid is
                    // what is left: all at 1 is the sound itself.
                    val lo = lp2.run(lp1.run(x, c), c); val hi = hp2.run(hp1.run(x, c), c)
                    var y = if (split) gl * lo + gm * (x - lo - hi) + gh * hi else x
                    if (curHp > 0f) y = hp.run(y, c)
                    if (capFrames > 0) {
                        // The memory keeps what the track plays; while a slice loops it holds still, so the slice stays.
                        if (!repOn) cap[capAt * channels + c] = y.toFloat()
                        if (tapeRun) {
                            val p = tapePos % capFrames; val i0 = p.toInt(); val fr = (p - i0).toFloat()
                            val a = cap[i0 * channels + c]; val b = cap[((i0 + 1) % capFrames) * channels + c]
                            y = (a + (b - a) * fr) * tapeGain
                        }
                        if (repOn) {
                            val j = (repPhase + f) % repLen
                            // A few milliseconds at each end of the slice are faded, so the loop does not click.
                            val edge = minOf(1f, minOf(j, repLen - 1 - j) / 96f)
                            val r = cap[((repFrom + j) % capFrames) * channels + c] * edge
                            y = y * (1 - rm) + r * rm
                        }
                    }
                    if (gateOn) {
                        gateGain[c] += ((1 - depth * (1 - open)) - gateGain[c]) * gateK
                        y *= gateGain[c]
                    }
                    var o = y * gd
                    if (echoOn) {
                        val read = echoAt - delay + c
                        val e = echo[if (read < 0) read + echo.size else read]
                        val w = (y * gs + e * 0.5).toFloat()
                        echo[echoAt + c] = w
                        energy += e * e
                        o += e * 0.8
                    }
                    if (abs(o) > pout) pout = abs(o)
                    if (float) out.putFloat(o.toFloat()) else out.putShort((o * 32768.0).coerceIn(-32768.0, 32767.0).toInt().toShort())
                }
                if (echoOn) { echoAt += channels; if (echoAt >= echo.size) echoAt = 0 }
                // The tape slows the way a deck's platter does: slow at first, then quickly to a stop.
                if (tapeRun) tapePos += maxOf(0f, 1 - tk * tk)
                if (!repOn && capFrames > 0) { capAt++; if (capAt >= capFrames) capAt = 0 }
            }
            if (repLen > 0) repPhase = (repPhase + block) % repLen
            if (gateLen > 0) gateN = (gateN + block) % gateLen
            if (echoOn) echoEnergy = energy / (block * channels)
            inLevel = maxOf(pin.toFloat(), inLevel * 0.995f); outLevel = maxOf(pout.toFloat(), outLevel * 0.995f)
            done += block
        }
        heardAt = android.os.SystemClock.elapsedRealtime()
        framesDone += frames
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() {
        flushes++
        lp1.clear(); lp2.clear(); hp1.clear(); hp2.clear(); hp.clear(); echo.fill(0f); echoEnergy = 0f
        cap.fill(0f); repLen = 0; repMix = 0f; tapeOn = false; gateGain.fill(1f)
    }
    override fun onReset() { onFlush(); curBands = floatArrayOf(low, mid, high); curHp = 0f; curDry = 1f; curSend = 0f }

    /** One RBJ biquad per channel. Identity until it is told otherwise. */
    private class Biquad {
        private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
        private val x1 = DoubleArray(8); private val x2 = DoubleArray(8); private val y1 = DoubleArray(8); private val y2 = DoubleArray(8)

        fun run(x: Double, c: Int): Double {
            val y = b0 * x + b1 * x1[c] + b2 * x2[c] - a1 * y1[c] - a2 * y2[c]
            x2[c] = x1[c]; x1[c] = x; y2[c] = y1[c]; y1[c] = y
            return y
        }
        fun clear() { x1.fill(0.0); x2.fill(0.0); y1.fill(0.0); y2.fill(0.0) }

        fun lowPass(hz: Float, rate: Int) {
            val w = 2 * Math.PI * hz.coerceAtMost(rate * 0.45f) / rate
            val cw = cos(w); val alpha = sin(w) / (2 * 0.70710678)
            val a0 = 1 + alpha
            b0 = (1 - cw) / 2 / a0; b1 = (1 - cw) / a0; b2 = (1 - cw) / 2 / a0
            a1 = -2 * cw / a0; a2 = (1 - alpha) / a0
        }

        fun highPass(hz: Float, rate: Int) {
            if (hz <= 0f) { b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0; return }
            val w = 2 * Math.PI * hz.coerceAtMost(rate * 0.45f) / rate
            val cw = cos(w); val alpha = sin(w) / (2 * 0.707)
            val a0 = 1 + alpha
            b0 = (1 + cw) / 2 / a0; b1 = -(1 + cw) / a0; b2 = (1 + cw) / 2 / a0
            a1 = -2 * cw / a0; a2 = (1 - alpha) / a0
        }
    }
}
