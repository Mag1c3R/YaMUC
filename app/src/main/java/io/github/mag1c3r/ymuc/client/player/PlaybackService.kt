package io.github.mag1c3r.ymuc.client.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.MainActivity
import io.github.mag1c3r.ymuc.client.R
import io.github.mag1c3r.ymuc.client.data.EqState
import io.github.mag1c3r.ymuc.client.data.EqualizerSettings
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Plays in the background: notification, lock screen, headset buttons, audio focus. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var equalizer: Equalizer? = null
    private val scope = MainScope()
    private var mixer: Mixer? = null

    /** A player whose audio goes through its own bass knob (for the automix). */
    private fun deck(app: App, attributes: AudioAttributes, focus: Boolean): Deck {
        val bass = BassFilter()
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessorChain(DefaultAudioSink.DefaultAudioProcessorChain(bass))
                    // Tempo changes take effect at once, which the beat matching needs.
                    .setEnableAudioTrackPlaybackParams(true)
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(TrackDataSource.Factory(app)))
            .setAudioAttributes(attributes, focus)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val deck = Deck(player, bass)
        // A gap in the sound (the audio output ran dry, or its track was made again) goes to the log.
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioUnderrun(t: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                Log.w("YMUC", "audio: ran dry (buffer ${bufferSizeMs} ms, ${elapsedSinceLastFeedMs} ms since fed) at ${t.currentPlaybackPositionMs}")
            }
            override fun onAudioTrackInitialized(t: AnalyticsListener.EventTime, c: AudioSink.AudioTrackConfig) {
                val frame = androidx.media3.common.util.Util.getPcmFrameSize(c.encoding, Integer.bitCount(c.channelConfig).coerceAtLeast(1))
                deck.bufferMs = if (frame > 0 && c.sampleRate > 0) c.bufferSize * 1000L / (frame.toLong() * c.sampleRate) else 0L
                Log.i("YMUC", "audio: track made (${c.sampleRate} Hz, ${c.bufferSize} bytes = ${deck.bufferMs} ms) at ${t.currentPlaybackPositionMs}")
            }
            override fun onAudioSinkError(t: AnalyticsListener.EventTime, e: Exception) { Log.w("YMUC", "audio: sink error $e") }
        })
        return deck
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as App
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val main = deck(app, attributes, focus = true)
        val player = main.player
        // The second deck plays into the same audio session, so the equalizer covers both.
        val spare = deck(app, attributes, focus = false).also { it.player.setAudioSessionId(player.audioSessionId) }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_music) })

        attachEqualizer(player.audioSessionId)
        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = attachEqualizer(audioSessionId)
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED))
                    PlayerWidget.render(this@PlaybackService)
            }
        }
        player.addListener(listener)
        mixer = Mixer(app, session!!, main, spare, attributes, listOf(listener))
        scope.launch { app.equalizer.state.collect(::applyEqualizer) }
    }

    /** The phone's equalizer on the player's audio session; the curve comes from EqualizerSettings. */
    private fun attachEqualizer(sessionId: Int) {
        runCatching { equalizer?.release() }
        equalizer = if (sessionId == C.AUDIO_SESSION_ID_UNSET) null
            else runCatching { Equalizer(0, sessionId) }.onFailure { Log.w("YMUC", "equalizer: ${it.message}") }.getOrNull()
        (application as App).equalizer.available.value = equalizer != null
        applyEqualizer((application as App).equalizer.state.value)
    }

    private fun applyEqualizer(s: EqState) {
        val e = equalizer ?: return
        runCatching {
            if (!s.enabled) { e.enabled = false; return }
            val (lo, hi) = e.bandLevelRange.let { it[0].toInt() to it[1].toInt() }
            for (b in 0 until e.numberOfBands) {
                val hz = e.getCenterFreq(b.toShort()) / 1000.0
                val mb = (EqualizerSettings.gainAt(s.gains, hz) * 100).toInt().coerceIn(lo, hi)
                e.setBandLevel(b.toShort(), mb.toShort())
            }
            e.enabled = true
        }.onFailure { Log.w("YMUC", "equalizer apply: ${it.message}") }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        mixer?.release(); mixer = null
        runCatching { equalizer?.release() }; equalizer = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
