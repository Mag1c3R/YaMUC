package io.github.mag1c3r.ymuc.client.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Track
import io.github.mag1c3r.ymuc.client.data.coverUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class NowPlaying(
    val track: Track? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
)

/** One queue entry: [index] is its place in the player's list. */
data class QueueEntry(val index: Int, val track: Track)

/** What plays now and what comes next, in the order it will play (shuffle included). */
data class QueueState(val current: QueueEntry? = null, val upNext: List<QueueEntry> = emptyList(), val shuffled: Boolean = false)

/** The UI's handle on PlaybackService. */
class PlayerController(private val context: Context, private val app: App) {
    private var controller: MediaController? = null
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _queue = MutableStateFlow(QueueState())
    val queue: StateFlow<QueueState> = _queue

    val wave = Wave(app)
    private val _waveStarting = MutableStateFlow(false)
    /** «Моя волна» is loading its first tracks. */
    val waveStarting: StateFlow<Boolean> = _waveStarting

    // The last sampled position of the playing item: how long a track played before a skip.
    private var sampledId: String? = null
    private var sampledMs = 0L

    /** +1 when the last change went forward, -1 when it went back; drives the slide direction. */
    var direction = 1
        private set

    fun connect() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = update()
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    // A crossfade or automix hands playback to the other deck: that is a track finishing, too.
                    val mixed = mediaItem?.mediaId != null && app.transitions.handedTo == mediaItem.mediaId
                    if (mixed) app.transitions.handedTo = null
                    val why = if (mixed) Player.MEDIA_ITEM_TRANSITION_REASON_AUTO else reason
                    if (why == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) direction = 1
                    waveTransition(mediaItem?.mediaId, why)
                }
                override fun onPlayerError(error: PlaybackException) {
                    _error.value = error.cause?.message ?: error.message ?: "Не удалось воспроизвести"
                    // Skip a track that cannot play instead of stopping the whole queue.
                    if (c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.prepare(); c.play() }
                }
            })
            update()
            waiting.toList().also { waiting.clear() }.forEach { it(c) }
            app.scope.launch {
                while (true) {
                    if (c.isPlaying) { sampledId = c.currentMediaItem?.mediaId; sampledMs = c.currentPosition }
                    delay(1000)
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Tells Yandex how the last wave track went and keeps the wave from running out. */
    private fun waveTransition(newId: String?, reason: Int) {
        if (!wave.active.value) return
        val prev = sampledId
        if (prev != null && prev != newId && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
            val duration = (app.track(prev)?.durationMs ?: 0) / 1000.0
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) wave.feedback("trackFinished", prev, duration)
            else wave.feedback("skip", prev, sampledMs / 1000.0)
        }
        if (newId != null) { wave.feedback("trackStarted", newId); sampledId = newId; sampledMs = 0 }
        val c = controller ?: return
        if (c.mediaItemCount - 1 - c.currentMediaItemIndex <= 2 && !wave.loading) {
            app.scope.launch {
                val more = runCatching { wave.next(newId) }.getOrDefault(emptyList())
                more.forEach(app::remember)
                if (wave.active.value && more.isNotEmpty()) withController { it.addMediaItems(more.map(::item)) }
            }
        }
    }

    /** Starts «Моя волна»: Yandex picks the tracks, the mod mixes in restored ones. */
    fun playWave() {
        if (_waveStarting.value) return
        _waveStarting.value = true
        direction = 1
        app.scope.launch {
            try {
                if (app.auth.token == null) throw IllegalStateException("Войдите через Яндекс ID, чтобы слушать «Мою волну»")
                val tracks = wave.start()
                tracks.forEach(app::remember)
                sampledId = null
                withController { c ->
                    c.shuffleModeEnabled = false
                    c.repeatMode = Player.REPEAT_MODE_OFF
                    c.setMediaItems(tracks.map(::item), 0, 0)
                    c.prepare(); c.play()
                    wave.feedback("trackStarted", tracks.first().id)
                    sampledId = tracks.first().id
                }
            } catch (e: Exception) {
                wave.stop()
                _error.value = e.message ?: "Не удалось включить «Мою волну»"
            } finally { _waveStarting.value = false }
        }
    }

    /** «Не нравится»: Yandex stops suggesting it, and the wave moves on. */
    fun dislike(track: Track) {
        val uid = app.auth.account.value?.uid ?: return
        app.scope.launch { runCatching { app.api.setDisliked(uid, track.id, true) }.onFailure { _error.value = "Не удалось отметить: ${it.message}" } }
        if (app.likes.value.contains(track.id)) app.setLiked(track, false)
        if (controller?.currentMediaItem?.mediaId == track.id) next()
    }

    private fun withController(action: (MediaController) -> Unit) {
        controller?.let(action) ?: run { waiting += action; connect() }
    }

    private var prefetched: String? = null

    private fun update() {
        val c = controller ?: return
        // Get the next base track's original ready while this one plays (the network may be cut in the background).
        if (c.hasNextMediaItem()) c.getMediaItemAt(c.nextMediaItemIndex).mediaId.takeIf { it != prefetched }?.let { prefetched = it; app.restore.prefetch(it) }
        val id = c.currentMediaItem?.mediaId
        _state.value = NowPlaying(
            track = id?.let { app.track(it) },
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            hasNext = c.hasNextMediaItem(),
            hasPrevious = c.hasPreviousMediaItem() || c.currentPosition > 3000,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
        )
        _queue.value = buildQueue(c)
    }

    private fun entry(c: MediaController, i: Int): QueueEntry? {
        val id = c.getMediaItemAt(i).mediaId
        return app.track(id)?.let { QueueEntry(i, it) }
    }

    private fun buildQueue(c: MediaController): QueueState {
        val timeline = c.currentTimeline
        if (timeline.isEmpty || c.currentMediaItemIndex !in 0 until c.mediaItemCount) return QueueState()
        val next = ArrayList<QueueEntry>()
        var i = c.currentMediaItemIndex
        while (next.size < 300) {
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (i == androidx.media3.common.C.INDEX_UNSET) break
            entry(c, i)?.let(next::add)
        }
        return QueueState(entry(c, c.currentMediaItemIndex), next, c.shuffleModeEnabled)
    }

    fun clearError() { _error.value = null }

    fun play(list: List<Track>, index: Int) {
        val target = list.getOrNull(index) ?: return
        // Tapping the track that is already playing pauses or resumes it, like in Yandex Music.
        if (controller?.currentMediaItem?.mediaId == target.id) { toggle(); return }
        direction = 1
        wave.stop()
        val playable = list.filter { it.playable }
        playable.forEach(app::remember)
        val start = playable.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
        val items = playable.map(::item)
        withController { c ->
            c.setMediaItems(items, start, 0)
            c.prepare(); c.play()
        }
    }

    fun playNext(track: Track) {
        app.remember(track)
        withController { c ->
            if (c.mediaItemCount == 0) { c.setMediaItem(item(track)); c.prepare(); c.play() }
            else c.addMediaItem(c.currentMediaItemIndex + 1, item(track))
        }
    }

    fun addToQueue(track: Track) {
        app.remember(track)
        withController { c ->
            if (c.mediaItemCount == 0) { c.setMediaItem(item(track)); c.prepare(); c.play() } else c.addMediaItem(item(track))
        }
    }

    /** Moves a queue entry from player index [from] to [to]. */
    fun move(from: Int, to: Int) = withController { if (from != to && from in 0 until it.mediaItemCount && to in 0 until it.mediaItemCount) it.moveMediaItem(from, to) }
    fun remove(index: Int) = withController { if (index in 0 until it.mediaItemCount && index != it.currentMediaItemIndex) it.removeMediaItem(index) }
    fun playAt(index: Int) = withController { if (index in 0 until it.mediaItemCount) { direction = 1; it.seekTo(index, 0); it.prepare(); it.play() } }

    fun toggle() = withController { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
    fun next() = withController { direction = 1; it.seekToNext() }
    fun previous() = withController { direction = -1; it.seekToPrevious() }
    fun seek(ms: Long) = withController { it.seekTo(ms) }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
    }

    fun position(): Long = controller?.currentPosition ?: 0
    fun duration(): Long = controller?.duration?.takeIf { it > 0 } ?: (_state.value.track?.durationMs ?: 0)

    private fun item(t: Track): MediaItem = MediaItem.Builder()
        .setMediaId(t.id)
        .setUri("ymuc://track/${t.id}")
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(t.fullTitle)
                .setArtist(t.artistLine)
                .setArtworkUri(coverUrl(t.coverUri, 600)?.let(Uri::parse))
                .build()
        )
        .build()
}
