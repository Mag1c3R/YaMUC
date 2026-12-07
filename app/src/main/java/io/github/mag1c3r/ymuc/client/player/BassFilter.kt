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
 *  - [lowDb]: the bass knob, a low shelf at 180 Hz (0 = untouched, −26 = bass gone);
 *  - [highPassHz]: the filter knob, a high-pass that sweeps up to thin the track out (0 = off);
 *  - [dry]: the track itself (1) or nothing of it (0), while its echo rings on;
 *  - [echoSend]: how much goes into the echo, a delay of [echoMs] that repeats and fades.
 * Every control moves smoothly (tens of ms), so nothing clicks. All at rest, the sound passes untouched.
 */
@OptIn(UnstableApi::class)
class BassFilter : BaseAudioProcessor() {
    @Volatile var lowDb = 0f
    @Volatile var highPassHz = 0f
    @Volatile var dry = 1f
    @Volatile var echoSend = 0f
    @Volatile var echoMs = 500f

    /** Back to rest. */
    fun rest() { lowDb = 0f; highPassHz = 0f; dry = 1f; echoSend = 0f }

    private var rate = 44100
    private var channels = 2
    private var float = false
    private var curLow = 0f
    private var curHp = 0f
    private var curDry = 1f
    private var curSend = 0f
    private val shelf = Biquad()
    private val hp = Biquad()
    private var echo = FloatArray(0)
    private var echoAt = 0
    private var echoEnergy = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        rate = inputAudioFormat.sampleRate; channels = inputAudioFormat.channelCount.coerceIn(1, 8)
        float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        shelf.lowShelf(curLow, rate); hp.highPass(curHp, rate)
        echo = FloatArray((rate * 1.6).toInt() * channels); echoAt = 0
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
            // Bass: 26 dB in 60 ms (the swap is quick but never a click). Filter: glides in octaves.
            val lowT = lowDb
            if (curLow != lowT) {
                val step = 26f * blockS / 0.06f
                curLow = if (abs(lowT - curLow) <= step) lowT else curLow + step * Math.signum(lowT - curLow)
                shelf.lowShelf(curLow, rate)
            }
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
            var energy = 0f
            for (f in 0 until block) {
                val g = (f + 1f) / block
                val gd = d0 + dStep * g; val gs = s0 + sStep * g
                for (c in 0 until channels) {
                    val x = if (float) input.float.toDouble() else input.short / 32768.0
                    var y = shelf.run(x, c)
                    if (curHp > 0f) y = hp.run(y, c)
                    var o = y * gd
                    if (echoOn) {
                        val read = echoAt - delay + c
                        val e = echo[if (read < 0) read + echo.size else read]
                        val w = (y * gs + e * 0.5).toFloat()
                        echo[echoAt + c] = w
                        energy += e * e
                        o += e * 0.8
                    }
                    if (float) out.putFloat(o.toFloat()) else out.putShort((o * 32768.0).coerceIn(-32768.0, 32767.0).toInt().toShort())
                }
                if (echoOn) { echoAt += channels; if (echoAt >= echo.size) echoAt = 0 }
            }
            if (echoOn) echoEnergy = energy / (block * channels)
            done += block
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() { shelf.clear(); hp.clear(); echo.fill(0f); echoEnergy = 0f }
    override fun onReset() { onFlush(); rest(); curLow = 0f; curHp = 0f; curDry = 1f; curSend = 0f }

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

        fun lowShelf(db: Float, rate: Int) {
            if (db == 0f) { b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0; return }
            val a = 10.0.pow(db / 40.0)
            val w = 2 * Math.PI * 180.0 / rate
            val cw = cos(w); val alpha = sin(w) / 2 * sqrt(2.0)
            val s = 2 * sqrt(a) * alpha
            val a0 = (a + 1) + (a - 1) * cw + s
            b0 = a * ((a + 1) - (a - 1) * cw + s) / a0
            b1 = 2 * a * ((a - 1) - (a + 1) * cw) / a0
            b2 = a * ((a + 1) - (a - 1) * cw - s) / a0
            a1 = -2 * ((a - 1) + (a + 1) * cw) / a0
            a2 = ((a + 1) + (a - 1) * cw - s) / a0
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
