package io.github.mag1c3r.ymuc.client.player

import android.content.Context
import android.util.Log
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Track
import io.github.mag1c3r.ymuc.client.data.WaveSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * «Моя волна»: Yandex's endless stream for this account (rotor station user:onyourwave).
 * The listener's actions go back to Yandex as feedback, so the wave learns like in its own app.
 * With [mixBase] on, every few tracks a restored one joins the stream: by an artist the wave is
 * playing when the base has one, otherwise any track Yandex blocked.
 */
class Wave(private val app: App) {
    val station = "user:onyourwave"
    private val prefs = app.getSharedPreferences("wave", Context.MODE_PRIVATE)

    private val _active = MutableStateFlow(false)
    /** The player is playing the wave now. */
    val active: StateFlow<Boolean> = _active

    private val _settings = MutableStateFlow(WaveSettings(
        prefs.getString("mood", "all")!!, prefs.getString("diversity", "default")!!, prefs.getString("language", "any")!!))
    val settings: StateFlow<WaveSettings> = _settings

    private val _mixBase = MutableStateFlow(prefs.getBoolean("mixBase", true))
    val mixBase: StateFlow<Boolean> = _mixBase

    private var batchId: String? = null
    private val seen = LinkedHashSet<String>()
    private var sinceBase = 0
    @Volatile var loading = false; private set

    /** Starts a fresh wave: the first tracks, already mixed. */
    suspend fun start(): List<Track> {
        seen.clear(); sinceBase = 1
        val tracks = next(null)
        if (tracks.isEmpty()) throw IllegalStateException("Яндекс не прислал треки волны")
        _active.value = true
        feedback("radioStarted")
        return tracks
    }

    fun stop() { _active.value = false }

    /** More tracks after [currentId]. */
    suspend fun next(currentId: String?): List<Track> {
        loading = true
        try {
            val batch = app.api.waveTracks(station, currentId)
            batchId = batch.batchId ?: batchId
            val fresh = app.restore.fixAll(batch.tracks).filter { it.playable && seen.add(it.id) }
            return mix(fresh)
        } finally { loading = false }
    }

    private suspend fun mix(tracks: List<Track>): List<Track> {
        if (!_mixBase.value || !app.restore.enabled) return tracks
        val out = ArrayList<Track>()
        for (t in tracks) {
            out += t
            if (++sinceBase >= 4) pickBase(t)?.let { out += it; sinceBase = 0 }
        }
        return out
    }

    private suspend fun pickBase(near: Track): Track? = runCatching {
        // An artist the wave is playing right now, when the base has something of theirs.
        for (a in near.artists.take(2)) {
            val hits = app.restore.search(a.name).filter { h ->
                !h.synthetic && app.restore.inBase(h.id) && h.id !in seen && h.artists.contains(a.name, ignoreCase = true)
            }
            for (h in hits.shuffled().take(3)) fetch(h.id)?.let { return@runCatching it }
        }
        for (id in app.restore.randomBaseIds(6, seen)) fetch(id)?.let { return@runCatching it }
        null
    }.onFailure { Log.w("YMUC", "wave: base pick failed", it) }.getOrNull()

    /** One base track as Yandex knows it, or null when Yandex rejects or lacks it. */
    private suspend fun fetch(id: String): Track? =
        runCatching { app.api.tracks(listOf(id)) }.onFailure { Log.i("YMUC", "wave: base track $id: ${it.message}") }.getOrNull()
            ?.map(app.restore::fix)?.firstOrNull { it.playable && it.inBase }?.also { seen += it.id }

    fun feedback(type: String, trackId: String? = null, playedSeconds: Double? = null) {
        if (!_active.value && type != "radioStarted") return
        val b = batchId
        app.scope.launch { runCatching { app.api.waveFeedback(station, type, b, trackId, playedSeconds) }.onFailure { Log.w("YMUC", "wave feedback $type: ${it.message}") } }
    }

    suspend fun loadSettings() {
        runCatching { app.api.waveSettings(station) }.onSuccess { s -> _settings.value = s; save(s) }
    }

    suspend fun updateSettings(s: WaveSettings) {
        _settings.value = s; save(s)
        app.api.setWaveSettings(station, s)
    }

    fun setMixBase(on: Boolean) { _mixBase.value = on; prefs.edit().putBoolean("mixBase", on).apply() }

    private fun save(s: WaveSettings) { prefs.edit().putString("mood", s.mood).putString("diversity", s.diversity).putString("language", s.language).apply() }
}
