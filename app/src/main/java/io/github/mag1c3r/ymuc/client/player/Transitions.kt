package io.github.mag1c3r.ymuc.client.player

import android.content.Context
import io.github.mag1c3r.ymuc.client.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** «Переход между треками». */
enum class Transition(val title: String, val subtitle: String) {
    NONE("Без перехода", "Следующий трек начинается, когда закончится этот"),
    CROSSFADE("Кроссфейд", "Конец трека плавно перетекает в начало следующего, 6 секунд"),
    AUTOMIX("Автомикс", "Как у диджея: темп плавно подходит к темпу следующего трека, биты сводятся, вступление ложится под конец, на сильную долю меняется бас"),
}

/** The chosen transition (kept in settings) and what the mixer is doing now, for the player screen. */
class Transitions(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _mode = MutableStateFlow(runCatching { Transition.valueOf(prefs.getString("transition", null) ?: "NONE") }.getOrDefault(Transition.NONE))
    val mode: StateFlow<Transition> = _mode
    fun setMode(t: Transition) { _mode.value = t; prefs.edit().putString("transition", t.name).apply() }

    /** The transition into the next track: being prepared, waiting for its moment, or playing. Null when there is none. */
    val mix = MutableStateFlow<Mix?>(null)

    /** The track the mixer handed playback to last: that change was a track finishing, not a skip. */
    @Volatile var handedTo: String? = null

    /** A seek during a mix (the mixer sets it): the mix is called off and the track shown goes to the place, ms.
     *  `next`: the screen shows the next track (after the swap). Main thread. */
    var seekInMix: ((ms: Long, next: Boolean) -> Unit)? = null
}

data class Mix(
    val kind: Transition,
    val next: Track,
    val phase: Phase,
    /** Where the mix starts and ends on the playing track, ms. */
    val startMs: Long = 0,
    val endMs: Long = 0,
    /** Where the next track starts playing and where it is when the mix ends, ms. */
    val nextStartMs: Long = 0,
    val nextEndMs: Long = 0,
    /** 0…1 while mixing. */
    val progress: Float = 0f,
    /** The next track's position while mixing, ms. */
    val nextPositionMs: Long = 0,
    val nextDurationMs: Long = 0,
    /** Where on the playing track the next one takes over (the bass swap or the drop), ms. */
    val swapMs: Long = 0,
    /** Past [swapMs]: the music is the next track's now. */
    val swapped: Boolean = false,
    /** How it is mixed, for the screen: «Бас-свап эквалайзером», «Эхо и фильтр». */
    val label: String = "",
    /** In the mix, before the swap: the tempo is gliding to the next track's. */
    val ramping: Boolean = false,
) {
    enum class Phase { PREPARING, READY, MIXING }
}
