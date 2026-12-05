package io.github.mag1c3r.ymuc.client.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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

    override fun onCreate() {
        super.onCreate()
        val app = application as App
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(TrackDataSource.Factory(app)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_music) })

        attachEqualizer(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = attachEqualizer(audioSessionId)
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED))
                    PlayerWidget.render(this@PlaybackService)
            }
        })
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
        runCatching { equalizer?.release() }; equalizer = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
