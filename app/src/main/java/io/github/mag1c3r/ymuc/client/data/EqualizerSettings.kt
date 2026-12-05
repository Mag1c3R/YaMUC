package io.github.mag1c3r.ymuc.client.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.ln

/** A preset: gains in dB at [EqualizerSettings.FREQS]. */
data class EqPreset(val id: String, val title: String, val gains: List<Float>)

data class EqState(val enabled: Boolean, val preset: String, val gains: List<Float>)

/**
 * Equalizer settings (off by default). The curve is kept at five fixed frequencies and mapped to
 * whatever bands the phone's equalizer has (PlaybackService applies it).
 */
class EqualizerSettings(context: Context) {
    private val prefs = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<EqState> = _state

    /** Set by PlaybackService: the phone has a working equalizer for the player. */
    val available = MutableStateFlow<Boolean?>(null)

    private fun load(): EqState {
        val preset = prefs.getString("preset", "flat")!!
        val gains = prefs.getString("gains", null)?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == FREQS.size }
            ?: PRESETS.first { it.id == "flat" }.gains
        return EqState(prefs.getBoolean("enabled", false), preset, gains)
    }

    private fun save(s: EqState) {
        _state.value = s
        prefs.edit().putBoolean("enabled", s.enabled).putString("preset", s.preset).putString("gains", s.gains.joinToString(",")).apply()
    }

    fun setEnabled(on: Boolean) = save(_state.value.copy(enabled = on))
    fun choose(p: EqPreset) = save(_state.value.copy(preset = p.id, gains = p.gains))
    fun setGain(band: Int, db: Float) = save(_state.value.copy(preset = "custom",
        gains = _state.value.gains.toMutableList().also { it[band] = db.coerceIn(-MAX_DB, MAX_DB) }))

    companion object {
        val FREQS = listOf(60, 230, 910, 3600, 14000)
        const val MAX_DB = 12f
        val PRESETS = listOf(
            EqPreset("flat", "Обычный", listOf(0f, 0f, 0f, 0f, 0f)),
            EqPreset("bass", "Больше баса", listOf(6f, 4f, 0f, 0f, 0f)),
            EqPreset("vocal", "Вокал", listOf(-2f, -1f, 3f, 4f, 2f)),
            EqPreset("hiphop", "Хип-хоп", listOf(5f, 4f, 0f, 1f, 3f)),
            EqPreset("rock", "Рок", listOf(5f, 3f, -1f, 3f, 5f)),
            EqPreset("pop", "Поп", listOf(-1f, 2f, 4f, 2f, -1f)),
            EqPreset("electro", "Электроника", listOf(5f, 3f, 0f, 2f, 5f)),
            EqPreset("acoustic", "Акустика", listOf(3f, 1f, 1f, 2f, 3f)),
            EqPreset("night", "Ночью", listOf(-4f, -2f, 0f, 1f, 1f)),
        )

        /** The curve's gain (dB) at [hz], interpolated on a log scale between the five points. */
        fun gainAt(gains: List<Float>, hz: Double): Float {
            val x = ln(hz)
            val xs = FREQS.map { ln(it.toDouble()) }
            if (x <= xs.first()) return gains.first()
            if (x >= xs.last()) return gains.last()
            val i = xs.indexOfLast { it <= x }
            val f = ((x - xs[i]) / (xs[i + 1] - xs[i])).toFloat()
            return gains[i] + (gains[i + 1] - gains[i]) * f
        }
    }
}
