package io.github.mag1c3r.ymuc.client.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import io.github.mag1c3r.ymuc.client.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** A player with its own DJ controls (bass, filter, echo). */
@OptIn(UnstableApi::class)
class Deck(val player: ExoPlayer, val fx: BassFilter)

/**
 * Crossfade and automix. Two decks: [a] is the session's player, the one everyone sees. Before the end of a
 * track [b] gets the same queue, waits on the next track at its cue point and joins in; when the mix is
 * over, [b] becomes the session's player as it is. The music never stops or jumps at the hand-over.
 *
 * Automix works the way a DJ mixes. The moment that matters is the swap: the downbeat where the playing
 * track's loud part ends, and where the next track's loud part (its drop) comes in.
 *  - Blend, when both tempos are steady and within 8 % (or double/half): the next track is sped to this
 *    one's tempo and its beats are held on this one's. Its intro plays under the last 4–8 bars with its bass
 *    cut; on the swap the basses change places; then the old track is filtered out over 4 bars.
 *  - Echo out, when the beats would clash: a quiet intro may still lie under the end, but the old track
 *    leaves within a bar: its filter sweeps up, its last beat goes into an echo, and on the swap the next
 *    track's drop comes in while the echo dies away.
 * Tempo: the two tracks meet halfway. Over the 8 bars before the mix the playing track eases to the
 * tempo between its own and the next one's (or its double/half); the next track plays at that tempo through
 * the mix and eases back to its own after it. Each moves at most ~20 %, its pitch kept.
 * Crossfade is a plain 6-second equal-power fade.
 */
@OptIn(UnstableApi::class)
class Mixer(
    private val app: App,
    private val session: MediaSession,
    private var a: Deck,
    private var b: Deck,
    private val attributes: AudioAttributes,
    /** Listeners that belong to the session's player; they move to the other deck at the hand-over. */
    private val playerListeners: List<Player.Listener>,
) {
    private enum class Style(val label: String) { FADE("Кроссфейд"), BLEND("Бас-свап эквалайзером"), ECHO("Эхо и фильтр") }

    private class Plan(
        val current: String, val next: String, val nextIndex: Int, val kind: Transition, val durationMs: Long,
        /** On the playing track: the mix starts, the next track takes over, the mix ends. */
        val start: Long, val swap: Long, val end: Long,
        /** Where the next track is cued, and when (on the playing track) it starts to play. */
        val nextStart: Long, val inAt: Long,
        /** How far the next track's media runs per ms of this one's (for positions), and the players' speeds. */
        val rate: Float, val beatMs: Double, val aligned: Boolean, val style: Style,
        /** This track's speed once it has reached the next one's tempo. */
        val outSpeed: Float = 1f,
    ) {
        /** The tempo glides from this track's to the next one's between the mix start and the swap, both decks
         *  locked together: (this track's speed, the next one's) at [pos]. Before and after, nothing changes. */
        fun speeds(pos: Long): Pair<Float, Float> {
            val t = ((pos - start).toFloat() / (swap - start).coerceAtLeast(1)).coerceIn(0f, 1f)
            val o = 1f + (outSpeed - 1f) * t * t * (3 - 2 * t)
            return o to o * rate
        }
        val length get() = (end - start).coerceAtLeast(1)
        /** The next track's position when the mix ends. */
        val nextEnd get() = nextStart + ((end - inAt) * rate).toLong()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var plan: Plan? = null
    private var planning: Job? = null
    private var planningFor: String? = null
    /** Plans already worked out (an automix analysis takes a few seconds of decoding). */
    private val plans = HashMap<String, Plan>()
    private var armed = false
    private var mixing = false
    /** A track whose mix failed: it ends the plain way. */
    private var skip: String? = null
    private var rampFrom = 1f
    /** The beat lock's nudge on the next track's speed, and when it was last worked out. */
    private var lockFix = 1f
    private var lockAt = 0L
    /** How many times the mix changed a deck's speed (each change is a tiny seam in the sound). */
    private var speedSets = 0
    private var rampAt = 0L
    private var holdUntil = 0L

    private val listener = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) { if (mixing) abort("seek") else disarm() }
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mixing && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) { handOver(); return }
            if (mixing) abort("track changed") else disarm()
            plan = null
        }
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            // The queue changed: the next track may be another one now.
            val p = plan ?: return
            if (!mixing && nextOf(a.player)?.second != p.next) { disarm(); plan = null }
        }
    }
    private val spareListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            Log.w("YMUC", "mix: next track failed: ${error.message}")
            skip = a.player.currentMediaItem?.mediaId
            if (mixing) abort("next failed") else disarm()
        }
    }

    private val tick = object : Runnable {
        override fun run() { runCatching { step() }.onFailure { Log.w("YMUC", "mix: ${it.message}") }; handler.postDelayed(this, 40) }
    }

    init {
        a.player.addListener(listener)
        b.player.addListener(spareListener)
        handler.post(tick)
    }

    fun release() {
        handler.removeCallbacks(tick)
        scope.cancel()
        app.transitions.mix.value = null
        b.player.release()
    }

    private fun nextOf(p: Player): Pair<Int, String>? {
        if (p.repeatMode == Player.REPEAT_MODE_ONE || !p.hasNextMediaItem()) return null
        val i = p.nextMediaItemIndex
        return i to p.getMediaItemAt(i).mediaId
    }

    private fun step() {
        val p = a.player
        // After an automix that changed the tempo, the track eases back to its own speed.
        if (!mixing && rampAt > 0) {
            val k = ((SystemClock.elapsedRealtime() - rampAt) / 12_000f).coerceIn(0f, 1f)
            val smooth = k * k * (3 - 2 * k)
            p.playbackParameters = PlaybackParameters(rampFrom + (1f - rampFrom) * smooth)
            if (k >= 1f) rampAt = 0
        }
        if (mixing) { mixStep(); return }
        val mode = app.transitions.mode.value
        val current = p.currentMediaItem?.mediaId
        val next = nextOf(p)
        val nextTrack = next?.let { app.track(it.second) }
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        if (mode == Transition.NONE || current == null || next == null || nextTrack == null || current == skip || duration in 1 until 45_000) {
            if (armed) disarm()
            ownTempo(); publish(null); return
        }
        val pl = plan
        if (pl == null || pl.current != current || pl.next != next.second || pl.kind != mode || (duration > 0 && abs(pl.durationMs - duration) > 1500)) {
            if (armed) disarm()
            ownTempo()
            plan = null
            if (duration > 0) startPlanning(current, next.first, next.second, mode, duration)
            publish(Mix(mode, nextTrack, Mix.Phase.PREPARING)); return
        }
        val pos = p.currentPosition
        if (pos > pl.start + 1500) { if (armed) disarm(); ownTempo(); publish(null); return }
        if (!armed && pos >= pl.start - 20_000) arm(pl)
        ownTempo()
        publish(Mix(mode, nextTrack, Mix.Phase.READY, pl.start, pl.end, pl.nextStart, pl.nextEnd, swapMs = pl.swap, label = pl.style.label))
        if (armed && p.isPlaying && pos >= pl.start && b.player.playbackState == Player.STATE_READY) startMix(pl)
    }

    /** This track back at its own tempo (a mix that was getting ready was called off). */
    private fun ownTempo() {
        if (rampAt == 0L && !mixing && a.player.playbackParameters.speed != 1f) a.player.playbackParameters = PlaybackParameters.DEFAULT
    }

    private fun startPlanning(current: String, nextIndex: Int, next: String, kind: Transition, duration: Long) {
        val key = "$current>$next:$kind:${duration / 2000}"
        if (planningFor == key) return
        plans[key]?.let { plan = it; return }
        planning?.cancel()
        planningFor = key
        planning = scope.launch {
            val made = if (kind == Transition.CROSSFADE) {
                val end = duration - 250
                Plan(current, next, nextIndex, kind, duration, end - 6000, end - 3000, end, 0, end - 6000, 1f, 0.0, false, Style.FADE)
            } else withContext(Dispatchers.IO) {
                val out = Analyzer.analyze(app, current, duration - 60_000, duration, ending = true)
                val inn = Analyzer.analyze(app, next, 0, 60_000, ending = false)
                automix(current, next, nextIndex, duration, out, inn)
            }
            if (planningFor == key) { plan = made; planningFor = null; if (plans.size > 20) plans.clear(); plans[key] = made }
        }
    }

    private fun automix(current: String, next: String, nextIndex: Int, duration: Long, out: Features?, inn: Features?): Plan {
        // The tempo ratio, or of its double or half, whichever is nearest (a 70 BPM track mixes with a 140 one).
        // Like a DJ riding the pitch: this track speeds up or slows down all the way to the next one's tempo
        // (up to ×1.5), and the next one comes in at its own; then the beats are laid on each other.
        var rate = 1f; var outSpeed = 1f
        val ratio = if (out != null && inn != null && out.bpm > 0 && inn.bpm > 0)
            listOf(1.0, 2.0, 0.5).map { out.bpm / (inn.bpm * it) }.minBy { abs(ln(it)) } else 1.0
        val matched = out != null && inn != null && abs(ln(ratio)) <= ln(1.5)
        if (matched) { rate = ratio.toFloat(); outSpeed = (1 / ratio).toFloat() }
        val aligned = matched && out?.hasGrid == true && inn?.hasGrid == true
        val beat = out?.beatMs?.takeIf { it > 0 } ?: 500.0
        val bar = (4 * beat).toLong()
        val earliest = maxOf(duration / 3, 20_000L)
        // The swap: the downbeat where this track's loud part ends.
        var swap = out?.let { if (it.hasGrid) it.nearestBar(it.bodyEndMs.toDouble()).toLong() else it.bodyEndMs } ?: (duration - 4000)
        swap = swap.coerceIn(earliest + bar, duration - 1000)
        // The next track's drop, on its own downbeat, and the intro before it.
        val first = inn?.firstSoundMs ?: 0L
        var drop = inn?.let { if (it.hasGrid) it.nearestBar(it.bodyStartMs.toDouble()).toLong() else it.bodyStartMs } ?: first
        drop = drop.coerceAtLeast(first)
        val intro = drop - first
        val quietIntro = intro > 2000 && (inn?.introDb ?: 0.0) <= -9.0
        // A layout: where the mix starts, where the next track comes in, where it ends, and where it is cued.
        data class Layout(val style: Style, val start: Long, val inAt: Long, val end: Long, val nextStart: Long)
        fun layout(style: Style, lead: Double, tail: Double, under: Boolean): Layout {
            val start: Long; val inAt: Long; val end: Long
            if (style == Style.BLEND) {
                start = (swap - (lead * bar).toLong()).coerceAtLeast(earliest); inAt = start
                end = minOf(swap + (tail * bar).toLong(), duration - 300)
            } else {
                // With the tempo to ride, the mix takes at least 4 bars (8 without an intro), for the glide.
                start = when {
                    under -> (swap - (intro / bar).coerceIn(if (matched) 4 else 1, 8) * bar).coerceAtLeast(earliest)
                    matched -> (swap - 8 * bar).coerceAtLeast(earliest)
                    else -> swap - bar
                }
                // Without an intro under it the next track starts right on the swap (a moment early, silent, to be running).
                inAt = if (under) start else swap - 300
                end = minOf(swap + 2500, duration - 300)
            }
            // Cue the next track so that its drop lands on the swap; with no room before it, whole bars later.
            var nextStart = drop - ((swap - inAt) * rate).toLong()
            if (nextStart < 0) {
                val nbar = inn?.beatMs?.takeIf { it > 0 }?.let { (it * 4).toLong() } ?: (bar * rate).toLong()
                nextStart = if (aligned) nextStart + ((-nextStart + nbar - 1) / nbar) * nbar else 0
            }
            return Layout(style, start, inAt, end, nextStart)
        }
        // Where the next track is when this one is at [p] (its drop is on the swap).
        fun inTime(l: Layout, p: Long): Double = if (p < swap) l.nextStart + (p - l.inAt) * rate.toDouble() else (drop + (p - swap)).toDouble()
        // How long both voices sound together before and after the swap, ms. After an echo's swap only its echo is left.
        fun voices(l: Layout): Pair<Long, Long> {
            if (out == null || inn == null || out.voice.isEmpty() || inn.voice.isEmpty()) return 0L to 0L
            var before = 0L; var after = 0L
            var p = maxOf(l.inAt, l.start)
            val until = if (l.style == Style.ECHO) swap else l.end
            while (p < until) {
                if (out.voiced(p.toDouble()) && inn.voiced(inTime(l, p))) { if (p < swap) before += 500 else after += 500 }
                p += 500
            }
            return before to after
        }
        // How well the notes of what plays together go together (null: one of them is drums or noise, or unheard).
        fun harmony(l: Layout): Double? {
            val from = maxOf(l.inAt, l.start); val to = if (l.style == Style.ECHO) swap else minOf(l.end, swap + 2 * bar)
            if (to - from < 2000) return null
            return Listen.harmony(out?.notes(from.toDouble(), to.toDouble()), inn?.notes(inTime(l, from), inTime(l, to)))
        }
        // A DJ keeps a long blend for tracks whose keys go together and whose voices don't overlap: clashing notes
        // get the short way (the echo, the next track on the swap); a voice over a voice gets a shorter lead and
        // tail, the echo if even 2 bars clash.
        var why = ""
        var l: Layout
        if (aligned) {
            val leadBars = (intro / (bar * rate)).toInt().coerceIn(4, 8).toDouble()
            l = layout(Style.BLEND, leadBars, 4.0, true)
            val h0 = harmony(l)
            if (h0 != null && h0 < 0.15) {
                why = "keys clash (${"%.2f".format(h0)})"
                l = layout(Style.ECHO, 0.0, 0.0, false)
            } else {
                if (h0 != null && h0 < 0.3) { l = layout(Style.BLEND, minOf(leadBars, 4.0), 2.0, true); why = "keys apart (${"%.2f".format(h0)})" }
                var v = voices(l)
                val alone = v
                for (lead in listOf(4.0, 2.0)) if (v.first > 1000 && l.inAt < swap - (lead * bar).toLong() - 10) {
                    l = layout(Style.BLEND, lead, (l.end - swap).toDouble() / bar, true); v = voices(l)
                }
                if (v.second > 1000) { l = layout(Style.BLEND, (swap - l.start).toDouble() / bar, 1.0, true); v = voices(l) }
                if (v.first > 1000) { why = "voices"; l = layout(Style.ECHO, 0.0, 0.0, false) }
                else if (v != alone) why += if (why.isEmpty()) "voices" else ", voices"
            }
        } else {
            l = layout(Style.ECHO, 0.0, 0.0, quietIntro)
            if (quietIntro) {
                val h = harmony(l)
                if (h != null && h < 0.15) { why = "keys clash (${"%.2f".format(h)})"; l = layout(Style.ECHO, 0.0, 0.0, false) }
                else if (voices(l).first > 1000) { why = "voices"; l = layout(Style.ECHO, 0.0, 0.0, false) }
            }
        }
        val style = l.style; val start = l.start; val inAt = l.inAt; val end = l.end; val nextStart = l.nextStart
        val v = voices(l)
        fun share(f: Features?) = if (f == null || f.voice.isEmpty()) "-" else "${f.voice.count { it >= 0.5f } * 100 / f.voice.size}%"
        Log.i("YMUC", "automix listen: keys ${Listen.key(out?.notes(swap - 30_000.0, swap.toDouble()))}→" +
            "${Listen.key(inn?.notes(drop.toDouble(), drop + 30_000.0))} harmony ${harmony(l)?.let { "%.2f".format(it) } ?: "-"} " +
            "voice ${share(out)}/${share(inn)} together ${v.first}+${v.second} ms${if (why.isEmpty()) "" else " — $why"}")
                Log.i("YMUC", "automix plan: $current→$next ${style.name} mix $start-$end swap $swap (bar ${bar}ms) " +
            "next from $nextStart, plays at $inAt, drop $drop, ratio ${"%.3f".format(ratio)} speeds out ${"%.3f".format(outSpeed)} " +
            "in ${"%.3f".format(rate)}→1, aligned $aligned")
        return Plan(current, next, nextIndex, Transition.AUTOMIX, duration, start, swap, end, nextStart, inAt, rate, beat, aligned, style,
            outSpeed)
    }

    /** The spare deck takes the queue and waits on the next track's cue point, silent. */
    private fun arm(pl: Plan) {
        val p = a.player; val s = b.player
        val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        s.shuffleModeEnabled = p.shuffleModeEnabled
        s.repeatMode = p.repeatMode
        s.setMediaItems(items, pl.nextIndex, pl.nextStart)
        s.volume = 0f
        b.fx.rest()
        if (pl.kind == Transition.AUTOMIX) b.fx.lowDb = -26f
        s.playbackParameters = PlaybackParameters(pl.speeds(pl.inAt).second)
        s.playWhenReady = false
        s.prepare()
        armed = true
    }

    private fun disarm() {
        if (!armed) return
        armed = false
        b.player.stop(); b.player.clearMediaItems()
        b.fx.rest(); b.player.volume = 1f
        b.player.playbackParameters = PlaybackParameters.DEFAULT
    }

    private fun startMix(pl: Plan) {
        mixing = true
        lockFix = 1f; lockAt = 0L; speedSets = 0
        Log.i("YMUC", "mix: start ${pl.kind} at ${a.player.currentPosition}")
    }

    private fun setSpeed(p: Player, speed: Float, fine: Boolean) {
        val d = abs(p.playbackParameters.speed - speed)
        if (d >= 0.006f || (fine && d > 0.0005f)) { p.playbackParameters = PlaybackParameters(speed); speedSets++ }
    }

    private fun mixStep() {
        val pl = plan ?: return abort("no plan")
        val out = a.player; val inn = b.player
        val pos = out.currentPosition
        // The next track plays from its moment on; pausing pauses both, and they carry on together.
        val wantIn = out.playWhenReady && pos >= pl.inAt
        if (inn.playWhenReady != wantIn) inn.playWhenReady = wantIn
        if (!out.playWhenReady) return
        val k = ((pos - pl.start).toFloat() / pl.length).coerceIn(0f, 1f)
        val swapped = pos >= pl.swap
        val o = a.fx; val i = b.fx
        when (pl.style) {
            Style.FADE -> {
                out.volume = cos(k * PI.toFloat() / 2)
                inn.volume = sin(k * PI.toFloat() / 2)
            }
            Style.BLEND -> if (!swapped) {
                // The intro comes up fast under the playing track, without its bass.
                val lead = ((pos - pl.start).toFloat() / (pl.swap - pl.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                inn.volume = 0.9f * kotlin.math.sqrt((lead / 0.25f).coerceAtMost(1f))
                i.lowDb = -26f
            } else {
                // The basses change places on the downbeat; the old track is filtered out and fades.
                val t = ((pos - pl.swap).toFloat() / (pl.end - pl.swap).coerceAtLeast(1)).coerceIn(0f, 1f)
                i.lowDb = 0f; inn.volume = 1f
                o.lowDb = -26f
                o.highPassHz = 40f * Math.pow(1500.0 / 40.0, t.toDouble()).toFloat()
                out.volume = cos(t * PI.toFloat() / 2)
            }
            Style.ECHO -> {
                val lastBar = pl.swap - (4 * pl.beatMs).toLong()
                if (!swapped) {
                    if (pl.inAt < lastBar) {
                        val lead = ((pos - pl.start).toFloat() / (pl.swap - pl.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                        inn.volume = 0.85f * kotlin.math.sqrt((lead / 0.25f).coerceAtMost(1f))
                        i.lowDb = -26f
                    } else inn.volume = 0f
                    if (pos >= lastBar) {
                        // The last bar: the filter sweeps up; the last beat goes into the echo.
                        val t = ((pos - lastBar).toFloat() / (pl.swap - lastBar).coerceAtLeast(1)).coerceIn(0f, 1f)
                        o.highPassHz = 30f * Math.pow(800.0 / 30.0, t.toDouble()).toFloat()
                        o.echoMs = pl.beatMs.toFloat().coerceIn(150f, 1200f)
                        o.echoSend = if (t >= 0.75f) 1f else 0f
                    }
                } else {
                    // The drop: the next track in full; of the old one only its echo, without bass, dies away.
                    i.lowDb = 0f; inn.volume = 1f
                    o.dry = 0f; o.echoSend = 0f; o.lowDb = -26f
                }
            }
        }
        // The tempo glides to the next track's, both decks together; the next track's beats are held on this one's.
        // Speeds change in steps of ~0.6 % (a few dozen over the glide, not 25 a second), and exactly to the end value.
        val (outSpeed, inSpeed) = pl.speeds(pos)
        val fine = pos >= pl.swap
        setSpeed(out, outSpeed, fine)
        // The beat lock looks twice a second and leaves small errors alone: chasing the position's jitter every tick
        // kept the speed wobbling, which the ear hears as crackle.
        if (pl.aligned && pos < pl.swap - (4 * pl.beatMs).toLong() && inn.isPlaying) {
            val now = SystemClock.elapsedRealtime()
            if (now - lockAt >= 500) {
                lockAt = now
                val error = inn.currentPosition - (pl.nextStart + pl.rate * (pos - pl.inAt))
                lockFix = if (abs(error) < 20) 1f else 1 - (error * 0.0004f).coerceIn(-0.015f, 0.015f)
            }
        } else lockFix = 1f
        setSpeed(inn, inSpeed * lockFix, fine)
        app.track(pl.next)?.let { t ->
            publish(Mix(pl.kind, t, Mix.Phase.MIXING, pl.start, pl.end, pl.nextStart, pl.nextEnd,
                k, if (pos >= pl.inAt) inn.currentPosition else pl.nextStart, inn.duration.takeIf { it != C.TIME_UNSET } ?: t.durationMs,
                swapMs = pl.swap, swapped = swapped, label = pl.style.label, ramping = pl.outSpeed != 1f && !swapped))
        }
        if (k >= 1f) handOver()
    }

    /** The mix is over: the spare deck, already playing the next track, becomes the session's player. */
    private fun handOver() {
        val old = a; val new = b
        mixing = false; armed = false
        val pl = plan
        plan = null
        if (pl != null) syncQueue(old.player, new.player, pl.nextIndex)
        new.player.volume = 1f; new.fx.rest()
        old.player.removeListener(listener); new.player.removeListener(spareListener)
        playerListeners.forEach { old.player.removeListener(it); new.player.addListener(it) }
        old.player.setAudioAttributes(attributes, false)
        new.player.setAudioAttributes(attributes, true)
        app.transitions.handedTo = new.player.currentMediaItem?.mediaId
        session.player = new.player
        new.player.addListener(listener); old.player.addListener(spareListener)
        old.player.stop(); old.player.clearMediaItems()
        old.player.volume = 1f; old.fx.rest(); old.player.playbackParameters = PlaybackParameters.DEFAULT
        a = new; b = old
        rampFrom = new.player.playbackParameters.speed; rampAt = SystemClock.elapsedRealtime()
        // The screen keeps the finished mix for a moment, until it has caught up with the new player.
        holdUntil = SystemClock.elapsedRealtime() + 700
        Log.i("YMUC", "mix: handed over to ${new.player.currentMediaItem?.mediaId}, $speedSets speed changes")
    }

    /** Things added to the queue during the mix are on the new deck too. */
    private fun syncQueue(from: Player, to: Player, nextIndex: Int) {
        val ids = (0 until from.mediaItemCount).map { from.getMediaItemAt(it).mediaId }
        val have = (0 until to.mediaItemCount).map { to.getMediaItemAt(it).mediaId }
        if (ids == have) return
        val at = to.currentMediaItemIndex
        if (at + 1 < to.mediaItemCount) to.removeMediaItems(at + 1, to.mediaItemCount)
        if (nextIndex + 1 < from.mediaItemCount) to.addMediaItems((nextIndex + 1 until from.mediaItemCount).map { from.getMediaItemAt(it) })
        if (at > 0) to.removeMediaItems(0, at)
        if (nextIndex > 0) to.addMediaItems(0, (0 until nextIndex).map { from.getMediaItemAt(it) })
    }

    private fun abort(why: String) {
        Log.i("YMUC", "mix: stopped ($why)")
        mixing = false
        a.player.playbackParameters = PlaybackParameters.DEFAULT
        a.player.volume = 1f; a.fx.rest()
        disarm()
        plan = null
        publish(null)
    }

    private fun publish(m: Mix?) { if (SystemClock.elapsedRealtime() < holdUntil) return; if (app.transitions.mix.value != m) app.transitions.mix.value = m }
}
