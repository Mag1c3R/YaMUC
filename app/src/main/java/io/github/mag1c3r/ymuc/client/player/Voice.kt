package io.github.mag1c3r.ymuc.client.player

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Where a voice sings, raps or speaks, for the automix (so two voices don't play over each other for long): Google's
 * YAMNet sound classifier (Apache License 2.0, assets/yamnet.tflite), on LiteRT. The iOS app asks the system's
 * classifier the same.
 */
object Voice {
    private const val RATE = 16_000
    private val VOICE = intArrayOf(0, 24, 31) // Speech, Singing, Rapping
    private const val VOICED = 0.006f
    private var interpreter: Interpreter? = null
    private var failed = false

    private fun interpreter(context: Context): Interpreter? {
        if (interpreter == null && !failed) runCatching {
            // The APK stores the model unpacked: it is mapped, not read.
            val model = context.assets.openFd("yamnet.tflite").use { fd ->
                java.io.FileInputStream(fd.fileDescriptor).channel.use { it.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
            }
            interpreter = Interpreter(model, Interpreter.Options().setNumThreads(2))
        }.onFailure { failed = true; Log.w("YMUC", "voice: no classifier: $it") }
        return interpreter
    }

    /** How sure the classifier is, each second, that a voice is heard (0…1). Null when it can't run (too short, no
     *  model, an error): then nothing is known about the voice, which is not the same as no voice. */
    @Synchronized
    fun voice(context: Context, x: FloatArray, count: Int, rate: Int): FloatArray? {
        val seconds = count / rate
        if (seconds < 2) return null
        val net = interpreter(context) ?: return null
        return runCatching {
            val y = resample(x, count, rate)
            val win = net.getInputTensor(0).shape().last()
            val outShape = net.getOutputTensor(0).shape()
            val input = ByteBuffer.allocateDirect(win * 4).order(ByteOrder.nativeOrder())
            val output = Array(1) { FloatArray(outShape.last()) }
            // One window around the middle of each second.
            val raw = FloatArray(seconds) { s ->
                val from = ((s + 0.5) * RATE).toInt() - win / 2
                input.rewind()
                for (i in 0 until win) { val k = from + i; input.putFloat(if (k in y.indices) y[k] else 0f) }
                input.rewind()
                if (outShape.size == 1) { val o = FloatArray(outShape.last()); net.run(input, o); VOICE.maxOf { o[it] } }
                else { net.run(input, output); VOICE.maxOf { output[0][it] } }
            }
            // Each second gets the mean of its own window and its neighbours' (iOS listens 3 s at a time). In a mix
            // YAMNet gives a voice small scores (music takes the rest): 0.6 % already means one, against the iOS
            // classifier on the same tracks (90 % of seconds alike), so that is scaled to the iOS app's 0.5.
            FloatArray(seconds) { s ->
                var sum = 0f; var n = 0
                for (k in max(0, s - 1)..min(seconds - 1, s + 1)) { sum += raw[k]; n++ }
                min(1f, sum / n / (2 * VOICED))
            }
        }.onFailure { Log.w("YMUC", "voice: $it") }.getOrNull()
    }

    /** To 16 kHz: a windowed-sinc low-pass below the new Nyquist, then linear steps. */
    private fun resample(x: FloatArray, count: Int, rate: Int): FloatArray {
        val taps = 31; val half = taps / 2
        val fc = 7_600.0 / rate
        val h = FloatArray(taps) { i ->
            val n = i - half
            val sinc = if (n == 0) 2 * fc else sin(2 * PI * fc * n) / (PI * n)
            (sinc * (0.54 - 0.46 * cos(2 * PI * i / (taps - 1)))).toFloat()
        }
        val sum = h.sum(); for (i in h.indices) h[i] /= sum
        val f = FloatArray(count)
        for (i in 0 until count) {
            var acc = 0f
            for (t in 0 until taps) { val k = i + t - half; if (k in 0 until count) acc += h[t] * x[k] }
            f[i] = acc
        }
        val n = (count.toLong() * RATE / rate).toInt()
        return FloatArray(n) { j ->
            val pos = j.toDouble() * rate / RATE
            val i = pos.toInt(); val fr = (pos - i).toFloat()
            if (i + 1 < count) f[i] * (1 - fr) + f[i + 1] * fr else f[min(i, count - 1)]
        }
    }
}
