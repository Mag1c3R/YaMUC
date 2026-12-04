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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class NowPlaying(
    val track: Track? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
)

/** The UI's handle on PlaybackService. */
class PlayerController(private val context: Context, private val app: App) {
    private var controller: MediaController? = null
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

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
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) direction = 1
                }
                override fun onPlayerError(error: PlaybackException) {
                    _error.value = error.cause?.message ?: error.message ?: "Не удалось воспроизвести"
                    // Skip a track that cannot play instead of stopping the whole queue.
                    if (c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.prepare(); c.play() }
                }
            })
            update()
            waiting.toList().also { waiting.clear() }.forEach { it(c) }
        }, ContextCompat.getMainExecutor(context))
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
    }

    fun clearError() { _error.value = null }

    fun play(list: List<Track>, index: Int) {
        val target = list.getOrNull(index) ?: return
        // Tapping the track that is already playing pauses or resumes it, like in Yandex Music.
        if (controller?.currentMediaItem?.mediaId == target.id) { toggle(); return }
        direction = 1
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
