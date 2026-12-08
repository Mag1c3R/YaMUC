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
class Deck(val player: ExoPlayer, val fx: BassFilter) {
    /** How much sound the audio output holds, ms: the filter works that far ahead of what is heard. */
    @Volatile var bufferMs = 0L
    /** The filter's last flush as last seen: its frame count and the deck's position then (for measuring the lead). */
    var flushSeen = -1; var baseFrames = 0L; var basePos = 0L
}

/**
 * Crossfade and automix. Two decks: [a] is the session's player, the one everyone sees. Before the end of a
 * track [b] gets the same queue, waits on the next track at its cue point and joins in; when the mix is
 * over, [b] becomes the session's player as it is. The music never stops or jumps at the hand-over.
 *
 * Automix works the way a DJ mixes (the same rules as the iPhone app's):
 *  - Cue points on phrases: the swap, where the basses change places, is the last 8-bar phrase start before this
 *    track's music ends; the mix starts 16 bars before it (8 when there is no room), and the next track's drop
 *    (or a phrase next to it) lands on the swap.
 *  - The tempo: the playing track rides to the next one's, at most ±8 % (or its double/half). Further apart, no
 *    blend: a DJ cut on a phrase (below). Without any beat at all: an 8-second equal-power crossfade.
 *  - The blend runs on an isolator: the next track's highs come in over the first 30 % of the overlap, the mids
 *    change over in the middle, the basses on the swap (about 85 %), with asymmetric equal-power curves; over the
 *    2 bars before the swap a high-pass filter takes this track's bass and body away, so the next one's bass lands;
 *    then what is left of this track fades. Keys that clash get the mids swapped cleanly on a beat instead.
 *  - Every way to lay it (which phrase, 16 or 8 bars, which phrase of the next track, the mids) is scored on
 *    tempo, keys, voices singing over each other, phrases and length; below 0.55 it is a DJ cut. The chosen one
 *    is checked by laying both tracks' onsets on each other: the beats must meet within 25 ms all the way; when
 *    the onsets are too faint to tell, the plan loses 0.10.
 *  - The DJ cut: a high-pass filter sweeps up over this track's last 4 bars before a phrase start, an echo of a beat
 *    takes the last bar; on the phrase start this track's sound stops and the echo rings out, while the next track
 *    comes in on a downbeat, whole (on its drop when that is near its start). Not in the middle of a sung line.
 *  - Both play equally loud: the next track's level is matched to this one's by Yandex's loudness (r128).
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
    private enum class Style(val label: String) { FADE("Кроссфейд"), BLEND("Сведение по полосам"), DJ("Фильтр и эхо") }
    /** The DJ cut's effect on the playing track's last bars: an echo, a beat repeat (a roll), a tape stop or a gate. */
    private enum class Fx(val log: String, val label: String) {
        ECHO("echo", "Фильтр и эхо"), REPEATER("repeater", "Фильтр и повтор"), TAPE_STOP("tapeStop", "Остановка ленты"), GATE("gate", "Фильтр и гейт")
    }

    /** The kind of music, from the album's genre on Yandex: how long a blend it takes and which DJ effect suits it.
     *  Dance music mixes over long phrases, rap over a few bars (or a cut), pop in between; acoustic and classical
     *  music is not beatmatched at all, rock only with pop or rock. Same as the iOS app's. */
    private enum class GenreClass(val log: String, val leads: List<Int>, val fullBars: Double) {
        // Leads in bars before the swap, longest first (with the tail after the swap, a dance blend runs 19–28 bars,
        // rap 6–10, the rest 10–19), and the overlap that scores full marks. In order: the stricter first.
        ACOUSTIC("acoustic", listOf(16, 8), 16.0), ROCK("rock", listOf(16, 8), 16.0), HIPHOP("hiphop", listOf(8, 4), 6.0),
        POP("pop", listOf(16, 8), 16.0), DANCE("dance", listOf(24, 16), 28.0);
        companion object {
            /** The kind of mix a genre gets, read off its family on `GenreTree` (the one list of genres for both rules). */
            fun of(genre: String?): GenreClass? = when (GenreTree.family(genre)) {
                null -> null
                GenreTree.Family.ACOUSTIC -> ACOUSTIC
                GenreTree.Family.ROCK -> ROCK
                GenreTree.Family.URBAN -> HIPHOP
                GenreTree.Family.ELECTRONIC -> DANCE
                GenreTree.Family.POP -> POP
            }
            /** For a pair: the stricter of the two known kinds (pop when neither is known). */
            fun pair(a: String?, b: String?): GenreClass = listOfNotNull(of(a), of(b)).minOrNull() ?: POP
        }
    }

    /** How a mix is styled for the music. A blend: dance music with the filter build before the swap, rap with a short
     *  build and an echo thrown on the swap, pop with a light echo. A crossfade: plain, or filtered (this track thins
     *  out from the bottom while the next one's bass waits for the middle). Same as iOS. */
    private enum class Flavor(val log: String) { PLAIN("plain"), FILTERED("filtered"), DANCE("dance"), HIPHOP("hiphop"), POP("pop") }

    /** How well two genres go together, 0…1, on a tree of families: the same genre 1, the same family (rap and R&B,
     *  house and techno) 0.85, neighbouring families (pop and dance, pop and rap, rap and dance) 0.6–0.65, pop and
     *  rock 0.5, the rest less; unknown 0.75. Below 0.4 two tracks are not blended, below 0.7 only the shorter blend
     *  is tried. `GenreClass` (the mix's style) is read off the same families. Same as iOS. */
    private object GenreTree {
        enum class Family { ACOUSTIC, ROCK, URBAN, ELECTRONIC, POP }
        fun family(genre: String?): Family? {
            val g = genre?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            fun has(w: List<String>) = w.any { g.contains(it) }
            return when {
                has(listOf("classical", "jazz", "folk", "bard", "blues", "country", "soundtrack", "acoustic", "ambient", "romance", "newage", "lounge")) -> Family.ACOUSTIC
                has(listOf("rock", "metal", "punk", "alternative", "grunge", "emo")) -> Family.ROCK
                has(listOf("rap", "hip", "trap", "phonk", "grime", "drill", "rnb", "soul", "funk")) -> Family.URBAN
                has(listOf("dance", "electr", "house", "techno", "trance", "dnb", "drum", "bass", "dubstep", "edm", "club", "disco", "breakbeat", "garage", "idm")) -> Family.ELECTRONIC
                else -> Family.POP
            }
        }
        fun compat(a: String?, b: String?): Double {
            val fa = family(a) ?: return 0.75; val fb = family(b) ?: return 0.75
            if (a?.lowercase() == b?.lowercase()) return 1.0
            if (fa == fb) return 0.85
            val pair = setOf(fa, fb)
            return when (pair) {
                setOf(Family.POP, Family.ELECTRONIC), setOf(Family.POP, Family.URBAN) -> 0.65
                setOf(Family.URBAN, Family.ELECTRONIC) -> 0.6
                setOf(Family.ROCK, Family.ACOUSTIC), setOf(Family.POP, Family.ROCK) -> 0.5
                setOf(Family.POP, Family.ACOUSTIC) -> 0.45
                else -> 0.3
            }
        }
    }

    private class Plan(
        val current: String, val next: String, val nextIndex: Int, val kind: Transition, val durationMs: Long,
        /** On the playing track: the mix starts, the next track takes over, the mix ends. */
        val start: Long, val swap: Long, val end: Long,
        /** Where the next track is cued, and when (on the playing track) it starts to play. */
        val nextStart: Long, val inAt: Long,
        /** How far the next track's media runs per ms of this one's: it plays at this one's tempo through the mix. */
        val rate: Float, val beatMs: Double, val aligned: Boolean, val style: Style,
        /** The mids change over between these, on the playing track (a beat apart: a clean swap, for clashing keys). */
        val midFrom: Long = 0, val midTo: Long = 0,
        /** The next track's level and this one's during the mix, dB, so that both sound as loud. */
        val trimIn: Float = 0f, val trimOut: Float = 0f,
        /** The DJ cut's effect, and how this track's level falls in a crossfade (under 1: held up, it fades on its own). */
        val fx: Fx = Fx.ECHO, val fadeShape: Float = 1f,
        /** How the mix is styled for the music (see [Flavor]), the echo's delay, and where this track's voice is turned
         *  down while both sing (its mids, −8 dB), on the playing track. */
        val flavor: Flavor = Flavor.PLAIN, val echoMs: Double = 500.0, val duckFrom: Long = 0, val duckTo: Long = 0,
        /** Beat pins: bar by bar over the mix, how far the next track's hits really are off this one's, as a shift of
         *  the next track (its ms) at a moment of this one. The tempo ratio and the one offset hold the beats together
         *  on the whole; the pins take up what is left, a tempo that wanders a little within a track. Between pins the
         *  shift changes evenly, never faster than 1 % of the speed; after the last one it holds. Same as iOS. */
        val pins: List<Pin> = emptyList(),
        /** After the hand-over the next track's tempo goes back to its own: it waits [relWaitMs], then eases back over
         *  [relLenMs] (0: the tempo was not changed). See [release]. */
        val relWaitMs: Long = 0, val relLenMs: Long = 0,
    ) {
        class Pin(val at: Double, val shift: Double)
        /** The pins' shift of the next track at [pos], ms: 0 before them, the last one's after. */
        fun pinShift(pos: Long): Double {
            if (pins.size < 2 || pos <= pins[0].at) return 0.0
            if (pos >= pins.last().at) return pins.last().shift
            var k = 0
            while (k + 2 < pins.size && pins[k + 1].at <= pos) k++
            val a = pins[k]; val b = pins[k + 1]
            return a.shift + (b.shift - a.shift) * (pos - a.at) / (b.at - a.at).coerceAtLeast(1.0)
        }
        /** What the pins add to the next track's speed at [pos] (its ms per ms of this one's): 0 outside them. */
        fun pinSlope(pos: Long): Double {
            if (pins.size < 2 || pos < pins[0].at || pos >= pins.last().at) return 0.0
            var k = 0
            while (k + 2 < pins.size && pins[k + 1].at <= pos) k++
            return (pins[k + 1].shift - pins[k].shift) / (pins[k + 1].at - pins[k].at).coerceAtLeast(1.0)
        }
        val label get() = if (style == Style.DJ) fx.label else style.label
        /** The tempo through the mix: (this track's speed, the next one's). This track keeps its own tempo all through;
         *  the next one plays at this one's (`rate`) and goes back to its own after the hand-over. Same as iOS. */
        @Suppress("UNUSED_PARAMETER")
        fun speeds(pos: Long): Pair<Float, Float> = 1f to rate
        /** This track's voice while both sing: 1, or down to 0.4 (−8 dB) with half-second ramps. */
        fun duck(pos: Long): Float {
            if (duckTo <= duckFrom) return 1f
            val x = minOf((pos - duckFrom) / 500f, (duckTo - pos) / 500f).coerceIn(0f, 1f)
            return 1f - 0.6f * x
        }
        val length get() = (end - start).coerceAtLeast(1)
        /** The next track's position when the mix ends. */
        val nextEnd get() = nextStart + ((end - inAt) * rate).toLong()
    }

    private companion object {
        /** The most a track's tempo is changed: past it the stretch is heard. */
        const val MAX_STRETCH = 0.08
        /** A blend below this score is not worth it: a DJ cut instead. */
        const val CONFIDENCE_MIN = 0.55

        /** An echo's delay for a beat of [beatMs]: the beat, halved or doubled into 250…600 ms. */
        fun echo(beatMs: Double): Double {
            if (beatMs <= 0) return 500.0
            var e = beatMs; while (e > 600) e /= 2; while (e < 250) e *= 2
            return e
        }

        /** A number in 0..<1 fixed by the pair of tracks (FNV-1a, then splitmix64): the same pair always mixes the same
         *  way (and on iOS too), different pairs differently. */
        fun seed(a: String, b: String, salt: String): Double {
            var h = 0xcbf29ce484222325uL
            for (c in "$a>$b#$salt".toByteArray(Charsets.UTF_8)) { h = h xor c.toUByte().toULong(); h *= 0x100000001b3uL }
            var z = h + 0x9e3779b97f4a7c15uL
            z = (z xor (z shr 30)) * 0xbf58476d1ce4e5b9uL
            z = (z xor (z shr 27)) * 0x94d049bb133111ebuL
            z = z xor (z shr 31)
            return (z shr 11).toDouble() / 9007199254740992.0
        }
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
    private var rampLen = 12_000L
    private var trimFrom = 0f
    private var trimAt = 0L
    private var holdUntil = 0L
    /** How far ahead of what is heard each deck's filter works in this mix, ms (the audio output's buffer, ~3 s): the
     *  effects are set for the moment their sound will be heard, not for the moment heard now. */
    private var leadOut = 0L
    private var leadIn = 0L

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
        app.transitions.seekInMix = ::seekInMix
    }

    /** A seek during a mix calls it off. Before the swap the playing track goes there (the seek itself stops the mix);
     *  after it, the next track, which is already playing, takes over at once, at its own tempo and level, and goes
     *  there. */
    private fun seekInMix(ms: Long, next: Boolean) {
        if (mixing && next) {
            Log.i("YMUC", "mix: stopped (seek in the next track to $ms)")
            handOver()
            rampAt = 0; a.player.playbackParameters = PlaybackParameters.DEFAULT
            trimAt = 0; a.fx.trimDb = 0f
            holdUntil = 0; publish(null)
        }
        a.player.seekTo(ms)
    }

    fun release() {
        app.transitions.seekInMix = null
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

    /** Notes each deck's flush (a seek), so its filter's lead can be measured from it. */
    private fun watchFlush(d: Deck) {
        if (d.fx.flushes != d.flushSeen) { d.flushSeen = d.fx.flushes; d.baseFrames = d.fx.framesDone; d.basePos = d.player.currentPosition }
    }

    /** The filter's lead measured since its last flush, ms. */
    private fun measuredLead(d: Deck): Long =
        (d.fx.framesDone - d.baseFrames) * 1000L / d.fx.sampleRate.coerceAtLeast(1) + d.basePos - d.player.currentPosition

    /** How far ahead of what is heard the deck's filter works, ms: measured, when that is believable, else the
     *  output's buffer (which the player keeps full). */
    private fun lead(d: Deck): Long {
        val m = measuredLead(d)
        return if (d.bufferMs > 0 && m in 0..(d.bufferMs + 500)) m else d.bufferMs
    }

    private fun step() {
        watchFlush(a); watchFlush(b)
        if (!mixing) guard()
        val p = a.player
        // After an automix that changed the tempo, the track eases back to its own speed.
        if (!mixing && rampAt > 0) {
            val k = ((SystemClock.elapsedRealtime() - rampAt).toFloat() / rampLen).coerceIn(0f, 1f)
            val smooth = k * k * (3 - 2 * k)
            p.playbackParameters = PlaybackParameters(rampFrom + (1f - rampFrom) * smooth)
            if (k >= 1f) rampAt = 0
        }
        // The next track's level was matched to the last one's for the mix; it eases back to its own over 20 s.
        if (!mixing && trimAt > 0) {
            val k = ((SystemClock.elapsedRealtime() - trimAt) / 20_000f).coerceIn(0f, 1f)
            a.fx.trimDb = trimFrom * (1 - k * k * (3 - 2 * k))
            if (k >= 1f) { trimAt = 0; a.fx.trimDb = 0f }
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
        // The mix starts when the filter gets to its start (the sound of that comes out a buffer later); the levels,
        // the next track's start and the tempo follow what is heard.
        if (armed && p.isPlaying && pos + lead(a) >= pl.start && b.player.playbackState == Player.STATE_READY) startMix(pl)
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
                // Dance music blends over up to 28 bars: more of both is heard.
                val long = GenreClass.pair(app.track(current)?.genre, app.track(next)?.genre) == GenreClass.DANCE
                val out = Analyzer.analyze(app, current, duration - (if (long) 130_000 else 90_000), duration, ending = true)
                val inn = Analyzer.analyze(app, next, 0, if (long) 110_000 else 75_000, ending = false)
                automix(current, next, nextIndex, duration, out, inn)
            }
            if (planningFor == key) { plan = made; planningFor = null; if (plans.size > 20) plans.clear(); plans[key] = made }
        }
    }

    private fun automix(current: String, next: String, nextIndex: Int, duration: Long, out: Features?, inn: Features?): Plan {
        val outT = app.track(current); val inT = app.track(next)
        val (trimIn, trimOut) = loudness(outT, inT, out, inn)
        val cls = GenreClass.pair(outT?.genre, inT?.genre)
        val outCls = GenreClass.of(outT?.genre) ?: GenreClass.POP
        // The DJ cut's effect follows this track's music: a roll for dance music, a tape stop for rap, an echo or a
        // gate in time (fixed by the pair) for the rest.
        val fx = when (outCls) {
            GenreClass.DANCE -> Fx.REPEATER
            GenreClass.HIPHOP -> Fx.TAPE_STOP
            else -> if (seed(current, next, "fx") < 0.5) Fx.GATE else Fx.ECHO
        }
        val genreFit = GenreTree.compat(outT?.genre, inT?.genre)
        val genreNote = "genre ${outT?.genre ?: "-"}/${inT?.genre ?: "-"} → ${cls.log}, fit ${"%.2f".format(genreFit)}"
        // Where both sing over each other (in steps of half a second, on this track): this one's voice goes down there.
        // [inTime] maps this track's time to the next one's.
        fun duckWindow(a: Double, b: Double, inTime: (Double) -> Double): Pair<Double, Double>? {
            val o = out ?: return null; val i = inn ?: return null
            if (!o.voiceKnown || !i.voiceKnown) return null
            var from: Double? = null; var to = 0.0; var p = a
            while (p < b) { if (o.voiced(p) && i.voiced(inTime(p))) { if (from == null) from = p; to = minOf(b, p + 1000) }; p += 500.0 }
            if (from == null || to - from < 1000) return null
            return maxOf(a, from - 500) to to
        }
        fun duckNote(w: Pair<Double, Double>?) = w?.let { "${it.first.toLong()}-${it.second.toLong()}" } ?: "none"
        // The tempo ratio, or of its double or half, whichever is nearest (a 70 BPM track mixes with a 140 one). The
        // playing track rides to the next one's tempo; past ±8 % that would be heard, so then no blend at all.
        val ratio0 = if (out != null && inn != null && out.bpm > 0 && inn.bpm > 0)
            listOf(1.0, 2.0, 0.5).map { out.bpm / (inn.bpm * it) }.minBy { abs(ln(it)) } else 1.0
        val stretchOk = out != null && inn != null && out.bpm > 0 && inn.bpm > 0 && abs(ln(ratio0)) <= ln(1 + MAX_STRETCH)
        // Where this track's music ends: its loud part, or where Yandex says it starts to fade.
        // Trusted only if the file is as long as Yandex says (within 3 s): else its times may not be this file's.
        val durationSure = outT == null || outT.durationMs <= 0 || abs(outT.durationMs - duration) <= 3000
        val fadeAt = if (!durationSure) null else outT?.fadeOutS?.let { (it * 1000).toLong() }?.takeIf { it > duration / 2 && it < duration }
        val outEnd = minOf(out?.bodyEndMs ?: (duration - 4000), fadeAt ?: duration, duration - 1000)
        // The last sound of the track: what follows is dead air, cut off.
        val lastSound = minOf(duration - 300, out?.let { if (it.lastSoundMs > duration / 2) it.lastSoundMs + 300 else duration } ?: duration)
        // The track ends on its own: Yandex's fade-out, or a quiet tail of 3 s or more after the loud part.
        val natural: Long? = fadeAt ?: out?.let { if (it.lastSoundMs - it.bodyEndMs >= 3000) it.bodyEndMs else null }
        val earliest = maxOf(duration / 3, 20_000L)

        // A smart crossfade, without any beat: where the track fades on its own, the next one comes in under its fade
        // (6–12 s, this one's level held up, its own fade does the rest); a track that ends loud gives 6 s under its
        // last sound. The silence at its end and at the next one's start is skipped. Tempos untouched.
        fun fade(why: String): Plan {
            var start: Long; val end: Long; var shape = 1f
            if (natural != null && lastSound - natural >= 3000) {
                end = minOf(lastSound, natural + 12_000); start = minOf(natural, end - 6000); shape = 0.5f
            } else {
                end = lastSound; start = end - 6000
            }
            start = maxOf(start, minOf(earliest, end - 4000))
            val nextStart = ((inn?.firstSoundMs ?: 0L) - 100).coerceAtLeast(0)
            // Plain for acoustic music and rock; the rest is filtered: this track thins out while the next one's bass waits.
            val flavor = if (cls <= GenreClass.ROCK) Flavor.PLAIN else Flavor.FILTERED
            val duck = duckWindow(start.toDouble(), end.toDouble()) { nextStart + (it - start) }
            Log.i("YMUC", "automix plan: $current→$next FADE $start-$end (${"%.1f".format((end - start) / 1000.0)} s, ${if (shape < 1f) "under its own fade" else "loud ending"}) " +
                "dead air cut at $lastSound of $duration next from $nextStart, trim in ${"%.1f".format(trimIn)} dB, ${flavor.log}, voice duck ${duckNote(duck)}; $genreNote — $why")
            return Plan(current, next, nextIndex, Transition.AUTOMIX, duration, start, (start + end) / 2, end, nextStart, start, 1f, out?.beatMs ?: 500.0,
                false, Style.FADE, trimIn = trimIn, fadeShape = shape, flavor = flavor,
                duckFrom = duck?.first?.toLong() ?: 0, duckTo = duck?.second?.toLong() ?: 0)
        }
        // When no blend fits: a DJ cut on a phrase. This track is thinned out by a filter over its last 4 bars and its
        // effect takes the end; on the phrase start its sound stops, while the next track comes in on a downbeat at
        // full strength. Each plays at its own tempo, so they never have to agree. Pop that ends on its own fades
        // instead; rock and acoustic music always does.
        fun fallback(why: String, best: Double? = null): Plan {
            val o = out
            if (o == null || !o.hasGrid) return fade(why)
            // Without the next track's analysis its entry (a downbeat, the drop, the silence before its first sound)
            // is not known: a cut would land on a guess. It fades.
            if (inn == null) return fade("next track not analysed; $why")
            // A cut counts bars of four beats: a waltz (on either side) fades instead.
            if (o.meter != 4 || (inn?.meter ?: 4) != 4) return fade("time signature ${o.meter}/4 and ${inn?.meter ?: 4}/4; $why")
            if (cls <= GenreClass.ROCK) return fade("${cls.log} music is not cut; $why")
            if (cls == GenreClass.POP && natural != null) return fade("it ends on its own; $why")
            val bar = 4 * o.beatMs
            val sure = o.phraseSure >= 0.15
            val unit = if (sure) 8 * bar else 4 * bar
            val x0 = if (sure) o.phraseAtOrBefore(outEnd.toDouble()) else o.barAtOrBefore(outEnd.toDouble())
            // Not in the middle of a sung line: up to two phrases earlier while a voice runs over the cut, else the
            // nearest bar before it where the voice rests. The voice not known: the last phrase start, as it is.
            var x = x0; var shift = 0
            val tries = (0..2).map { x0 - it * unit } + (1..15).map { x0 - it * bar }.filter { b -> (0..2).none { abs(b - (x0 - it * unit)) < 1 } }
            for ((k, c) in tries.withIndex()) {
                if (c - 4 * bar < earliest) continue
                if (!o.voiceKnown || (!o.voiced(c - 600) && !o.voiced(c + 300))) { x = c; shift = k; break }
            }
            if (x - 4 * bar < earliest) return fade(why)
            val end = minOf(x + 2 * bar, duration - 300.0)
            val i = inn
            // Its drop when it comes soon (dance music skips a longer intro too), else its first downbeat.
            val drop = i != null && i.hasGrid && (i.bodyStartMs - i.firstSoundMs <= 16_000 || (GenreClass.of(inT?.genre) == GenreClass.DANCE && i.bodyStartMs <= 48_000))
            val nextStart = when {
                i == null -> 0.0
                !i.hasGrid -> maxOf(0.0, i.firstSoundMs - 50.0)
                // On the beat nearest to where it gets loud (a bar would do, but a grid a beat or two off lands it early).
                drop -> maxOf(i.firstSoundMs.toDouble(), i.downbeatMs + Math.round((i.bodyStartMs - i.downbeatMs) / i.beatMs) * i.beatMs)
                else -> i.barAtOrAfter(i.firstSoundMs.toDouble())
            }
            Log.i("YMUC", "automix plan: $current→$next DJ cut ${x.toLong()} (filter from ${(x - 4 * bar).toLong()}, ${fx.log} out to ${end.toLong()}) " +
                "phrase ${o.onPhrase(x)}, try $shift, voice at cut ${if (o.voiceKnown) "${o.voiced(x - 600) || o.voiced(x + 300)}" else "unknown"}; next from ${nextStart.toLong()} " +
                "(${if (drop) "its drop" else "first downbeat"}), trim in ${"%.1f".format(trimIn)} dB; $genreNote — $why${best?.let { " (best blend ${"%.2f".format(it)})" } ?: ""}")
            // The next track is started a second before the cut, silent, so it is already sounding on the cut: started
            // on the cut, it came in a moment late, after a gap.
            val pre = minOf(1000.0, nextStart)
            return Plan(current, next, nextIndex, Transition.AUTOMIX, duration, (x - 4 * bar).toLong(), x.toLong(), end.toLong(), (nextStart - pre).toLong(),
                (x - pre).toLong(), 1f, o.beatMs, false, Style.DJ, trimIn = trimIn, fx = fx)
        }
        if (cls == GenreClass.ACOUSTIC) return fade("${cls.log} music is not beatmatched")
        if (out == null || inn == null) return fallback("not analysed")
        val o = out; val i = inn
        // Time signatures first: a waltz is not beatmatched (its bars are not this grid's), nor with a 4/4 track, nor
        // cut on bars of four beats when the tempos are apart. It fades.
        val meterNote = "meter ${o.meter}/4 (${o.accents.joinToString("/") { "%.2f".format(it) }}) and ${i.meter}/4 (${i.accents.joinToString("/") { "%.2f".format(it) }})"
        if (o.meter != 4 || i.meter != 4) return fade("time signature: $meterNote")
        if (!stretchOk) return fallback("tempo ${"%.1f".format(out.bpm)}/${"%.1f".format(inn.bpm)} is more than ±8 % apart")
        if (!out.hasGrid || !inn.hasGrid) return fallback("no beat grid")
        if (genreFit < 0.4) return fallback("genres too far apart (${"%.2f".format(genreFit)})")

        val beat = o.beatMs; val bar = 4 * beat; val phrase = 8 * bar
        val first = i.firstSoundMs.toDouble()
        // A short track is not eaten up by its transitions: an overlap takes at most a quarter of either track.
        val nextD = inT?.durationMs?.takeIf { it > 0 } ?: duration
        val maxLen = 0.25 * minOf(duration, nextD)
        val drop = maxOf(first, i.nearestBar(i.bodyStartMs.toDouble()))
        val nbar = 4 * i.beatMs
        // The swap (the basses change places) goes on the last phrase start before the end of the music.
        val swap0 = if (o.phraseSure >= 0.15) o.phraseAtOrBefore(outEnd.toDouble()) else o.barAtOrBefore(outEnd.toDouble())
        // Genres a step apart (pop and rap, rock and pop: under 0.7 on the tree) get the shorter blend only.
        val shortGenre = genreFit < 0.7
        val leads = if (shortGenre) listOf(cls.leads.last()) else cls.leads
        // Both voices listened for: else the voice rules give nothing (neither a bonus nor a penalty).
        val voiceKnown = o.voiceKnown && i.voiceKnown

        // Where the basses may swap: the last phrase start before the end of the music (or up to two phrases
        // earlier), and the last section change if it is elsewhere.
        class Swap(val at: Double, val shift: Int, val section: Boolean)
        val swaps = (0..2).map { Swap(swap0 - it * phrase, it, false) }.toMutableList()
        o.sectionAtOrBefore(outEnd.toDouble())?.let { s -> if (s > earliest && swaps.none { abs(it.at - s) < bar - 50 }) swaps += Swap(s, 0, true) }
        // Where the next track lands on the swap: its drop, a phrase either side, and its first section change past
        // its opening bars.
        class Anchor(val at: Double, val section: Boolean)
        val anchors = ArrayList<Anchor>()
        i.sectionAfter(first, 4.0)?.let { if (it < i.heardToMs - 8000) anchors += Anchor(it, true) }
        for (a in listOf(drop, drop + 8 * nbar, drop - 8 * nbar)) if (a >= first && anchors.none { abs(it.at - a) < 50 }) anchors += Anchor(a, false)

        class Cand(val shift: Int, val lead: Int, val start: Double, val swap: Double, val end: Double, var nextStart: Double, val hardMid: Boolean,
                   val midFrom: Double, val midTo: Double, var rate: Double, val score: Double, val parts: String, val where: String, val fit: String)
        val cands = ArrayList<Cand>()
        // Bars cut short: a lead over a stretch where this track's beat drops out (a break, a wandering tempo) is not
        // taken; only the shorter ones after it, if any.
        val skipped = ArrayList<String>()
        // Beats that do not hold over the mix itself (see below).
        val unsteady = ArrayList<String>()
        for (sw in swaps) for (lead in leads) {
            val swap = sw.at; val shift = sw.shift
            val start = swap - lead * bar
            if (start < maxOf(earliest.toDouble(), o.heardFromMs.toDouble())) continue
            val back = o.skips(start, swap - 2 * bar)
            if (back != null) { skipped += "$lead bars to ${swap.toLong()} (beat back at ${back.toLong()})"; continue }
            val tail = maxOf(2, Math.round(lead * 0.15 / 0.85).toInt())
            val end = minOf(swap + tail * bar, duration - 300.0)
            val len = end - start
            if (len > maxLen) continue
            for (anchor in anchors) {
                var nextStart = anchor.at - (swap - start) * ratio0
                if (nextStart < 0) nextStart += Math.ceil(-nextStart / nbar) * nbar
                val landed = nextStart + (swap - start) * ratio0
                fun inTime(p: Double) = nextStart + (p - start) * ratio0
                // How steadily the beats hold where both are heard: this track from the mix start to its end, the next
                // one over the same stretch on its own time. Unsteady (under 0.45, the beats would drift apart): not
                // taken; shaky (under 0.65): only the shortest lead. Not measurable: no limit.
                val fo = o.beatFit(start, end); val fi = i.beatFit(inTime(start), inTime(end))
                val fitText = listOf(fo, fi).joinToString("/") { f -> f?.let { "%.2f".format(it) } ?: "-" }
                val f = listOfNotNull(fo, fi).minOrNull()
                if (f != null && (f < 0.45 || (f < 0.65 && lead != cls.leads.last()))) {
                    unsteady += "$lead bars to ${swap.toLong()} ($fitText)"
                    // O1, for the log only: what the split measures say where beatFit turned the plan down.
                    if (unsteady.size <= 4) {
                        val so = o.gridStats(start, end); val si = i.gridStats(inTime(start), inTime(end))
                        Log.i("YMUC", "automix O1: $lead bars to ${swap.toLong()} turned down by beat fit $fitText (${if (f < 0.45) "reject" else "short only"}); " +
                            "O1 would: ${o1Verdict(so, si)}; out ${o1Note(so)}; in ${o1Note(si)}")
                    }
                    continue
                }
                for (hard in listOf(false, true)) {
                    val m = o.barAtOrBefore(start + len / 2 + bar / 2)
                    val midFrom = if (hard) m - beat / 2 else start + 0.35 * len
                    val midTo = if (hard) m + beat / 2 else start + 0.65 * len
                    // Tempo: how far it rides. (How steady the beats are is the beat fit's alone, above.)
                    val tq = 1 - abs(ln(ratio0)) / ln(1 + MAX_STRETCH)
                    val t = 0.5 + 0.5 * tq
                    // Keys: only where both tracks' notes are heard together. A clean mid swap keeps them apart.
                    // Keys that do not go together count for nothing where one of the two has hardly any notes
                    // (drums, a spoken part): there is no clash to hear.
                    val na = o.notes(start, swap); val nb = i.notes(inTime(start), inTime(swap))
                    val h = Listen.harmony(na, nb)
                    val flat = na != null && nb != null && (!Listen.tonal(na) || !Listen.tonal(nb))
                    val hs = if (hard) 0.75 else h?.let { ((it + 0.1) / 0.6).coerceIn(0.0, 1.0) } ?: (if (flat) 0.9 else 0.7)
                    // Voices: seconds where both sing while both mids are up; with a clean swap, a line cut off at it.
                    var v = 0.0; var p = midFrom
                    if (!hard) while (p < midTo) { if (o.voiced(p) && i.voiced(inTime(p))) v += 0.5; p += 500.0 }
                    else { p = m - 1000; while (p < m + 1000) { if (o.voiced(p)) v += 0.25; if (i.voiced(inTime(p))) v += 0.25; p += 500.0 } }
                    val vs = if (voiceKnown) 1 - minOf(1.0, v / 3) else 0.75
                    // Phrases: the swap on this track's phrase (or section) and the next one landing on its own.
                    val ph = 0.5 * (if (sw.section || o.onPhrase(swap)) 1.0 else 0.5) + 0.5 * (if (anchor.section || i.onPhrase(landed)) 1.0 else 0.5)
                    val bars = (end - start) / bar
                    val ov = if (cls == GenreClass.HIPHOP) (if (bars <= 10) 1.0 else 0.5) else ((bars - 4) / (cls.fullBars - 4)).coerceIn(0.0, 1.0)
                    val sec = (if (sw.section) 0.03 else 0.0) + (if (anchor.section) 0.03 else 0.0)
                    // Loudness trend: a mix where this track is already getting quieter (into its outro) is better than
                    // one over a part still building up: up to ±0.04 for 6 dB down or up.
                    val la = o.level(swap - 4 * bar, swap); val lb = o.level(start - 4 * bar, start)
                    val trend = if (la != null && lb != null) la - lb else 0.0
                    val tr = 0.04 * (-trend / 6).coerceIn(-1.0, 1.0)
                    // A voice leading in: the next track sings while its mids are still down (only a hiss of it is heard
                    // over this one): up to −0.08 for 4 s of it. It ends where `voices` starts counting (the mids'
                    // crossfade, or a second before a cut on a beat), so no second counts twice.
                    var lv = 0.0
                    if (voiceKnown) { var q = start; val upAt = if (hard) m - 1000 else midFrom; while (q < upAt) { if (i.voiced(inTime(q))) lv += 0.5; q += 500.0 } }
                    val leadPen = 0.08 * minOf(1.0, lv / 4)
                    // The score: the base (0.20…1.00) and then every adjustment once (−0.20…+0.10), 0.00…1.10 in all.
                    val base = 0.25 * t + 0.25 * hs + 0.25 * vs + 0.15 * ph + 0.10 * ov
                    val score = base + sec - 0.04 * shift + tr - leadPen
                    cands += Cand(shift, lead, start, swap, end, nextStart, hard, midFrom, midTo, ratio0, score,
                        "tempo ${"%.2f".format(t)} keys ${"%.2f".format(hs)}${h?.let { "(${"%.2f".format(it)})" } ?: "(-)"} voices ${"%.2f".format(vs)}(${v}s) " +
                        "phrase ${"%.2f".format(ph)} overlap ${"%.2f".format(ov)} sections ${"%.2f".format(sec)} trend ${"%+.1f".format(trend)}dB(${"%+.2f".format(tr)}) " +
                        "lead voice ${lv}s(-${"%.2f".format(leadPen)})",
                        "${if (sw.section) "section" else "phrase"} swap, next on ${if (anchor.section) "its first section" else if (abs(anchor.at - drop) < 50) "its drop" else "a phrase by its drop"}",
                        fitText)
                }
            }
        }
        val skipNote = if (skipped.isEmpty()) "" else "; skipped beats cut: " + skipped.joinToString(", ")
        val unsteadyNote = if (unsteady.isEmpty()) "" else "; unsteady beat: " + unsteady.take(4).joinToString(", ") + (if (unsteady.size > 4) " and ${unsteady.size - 4} more" else "")
        val topAll = cands.maxOfOrNull { it.score }
            ?: return fallback(if (unsteady.isEmpty()) "no room for ${leads.last()} bars$skipNote" else "unsteady beat$unsteadyNote$skipNote")
        // The threshold, once, on the final scores: 0.55 and within 0.06 of the best; the 8 best of those go on.
        val passed = cands.filter { it.score >= CONFIDENCE_MIN && it.score >= topAll - 0.06 }.sortedByDescending { it.score }.take(8)
        if (passed.isEmpty()) return fallback("low score", topAll)
        // Beats checked: the onsets of both, laid on each other. This never changes a score. Confirmed: any offset and
        // slow drift are put right, a drift over 25 ms rules the plan out. Too faint to tell (rap, vocals over little
        // drums): not checked, which says nothing against the beat; such plans only come after checked ones.
        class Ok(val c: Cand, val note: String, val sure: Boolean)
        val ok = ArrayList<Ok>()
        // O1, for the log only: the split measures over a plan's overlap, both tracks, next to its beat fit and how its
        // beats were checked.
        fun o1Log(c: Cand, what: String) {
            val so = o.gridStats(c.start, c.end); val si = i.gridStats(c.nextStart, c.nextStart + (c.end - c.start) * c.rate)
            Log.i("YMUC", "automix O1: $what ${c.lead} bars to ${c.swap.toLong()} score ${"%.2f".format(c.score)}, beat fit ${c.fit}; " +
                "O1 would: ${o1Verdict(so, si)}; out ${o1Note(so)}; in ${o1Note(si)}")
        }
        for (c in passed) {
            val s = sync(o, i, c.start, c.swap, c.nextStart, c.rate, beat)
            o1Log(c, if (!s.sure) "not checked" else if (s.drift > 25) "drift ${"%.0f".format(s.drift)} ms" else "confirmed, drift ${"%.0f".format(s.drift)} ms")
            if (!s.sure) { ok += Ok(c, "beats not checked (peak ${"%.1f".format(s.z)}σ)", false); continue }
            if (s.drift > 25) { Log.i("YMUC", "automix: candidate ${"%.2f".format(c.score)} rejected, beats drift ${"%.0f".format(s.drift)} ms"); continue }
            val r = c.rate * (1 + s.slope)
            if (abs(ln(r)) > ln(1 + MAX_STRETCH)) continue
            c.rate = r; c.nextStart += s.offset * r
            ok += Ok(c, "beats confirmed (peak ${"%.1f".format(s.z)}σ): offset ${"%.0f".format(s.offset)} ms, drift ${"%.0f".format(s.drift)} ms fixed", true)
        }
        if (ok.isEmpty()) return fallback("beats do not meet", topAll)
        // As Apple's planner: beatmatched plans first (beats confirmed), if there are any; a draw only among plans
        // scored well enough (below 0.75 the best one is taken); and the draw goes over the plans laid out by their
        // shape (longest first, then the latest swap), not by their scores, so that the two apps, whose scores differ
        // a little, still draw the same shape for the same pair (as on iOS).
        val sure = ok.any { it.sure }
        val preferred = ok.filter { it.sure == sure }
        val top = preferred.maxOf { it.c.score }
        var pool = preferred.filter { it.c.score >= top - 0.06 }
        val drawn = top >= 0.75 && pool.size > 1
        pool = if (drawn) pool.sortedWith(compareByDescending<Ok> { it.c.lead }.thenBy { it.c.shift }.thenByDescending { it.c.swap }.thenByDescending { if (it.c.hardMid) 0 else 1 })
               else pool.sortedByDescending { it.c.score }
        val weights = pool.map { kotlin.math.exp((it.c.score - top) / 0.03) }
        var u = if (drawn) seed(current, next, "pick") * weights.sum() else 0.0; var k = 0
        while (k < pool.size - 1 && u >= weights[k]) { u -= weights[k]; k++ }
        val c = pool[k].c; val best = c.score; val syncNote = pool[k].note
        o1Log(c, "chosen $current→$next (${if (sure) "confirmed" else "not checked"})")
        // Beats confirmed: each bar of the mix pinned (see [pins]). Not checked: the offset is not known well enough to
        // pin anything.
        val pinned = if (sure) pins(o, i, c.start, c.end, c.nextStart, c.rate, beat) else emptyList<Plan.Pin>() to "beat pins: none (beats not checked)"
        val rel = release(i, c.nextStart + (c.end - c.start) * c.rate, c.rate)
        Log.i("YMUC", "automix: tempo back ${rel.third}")
        // The voice duck only where both mids are up: before, the next one's voice is not heard (its mids are down);
        // after, this one's are gone. A mid swap on a beat leaves nothing to duck.
        val duck = if (c.hardMid) null else duckWindow(c.midFrom, c.midTo) { c.nextStart + (it - c.start) * c.rate }
        val flavor = when (cls) { GenreClass.DANCE -> Flavor.DANCE; GenreClass.HIPHOP -> Flavor.HIPHOP; else -> Flavor.POP }
        val overlapS = (c.end - c.start) / 1000
        Log.i("YMUC", "automix plan: $current→$next BLEND mix ${c.start.toLong()}-${c.end.toLong()} overlap ${"%.1f".format(overlapS)} s " +
            "(${"%.0f".format((c.end - c.start) / bar)} bars, lead ${c.lead}) swap ${c.swap.toLong()} (phrase ${o.onPhrase(c.swap)}, ${c.shift} earlier; ${c.where}) " +
            "mids ${if (c.hardMid) "cut on a beat" else "crossfade"} next from ${c.nextStart.toLong()} ratio ${"%.3f".format(c.rate)} " +
            "trim in ${"%.1f".format(trimIn)} out ${"%.1f".format(trimOut)} dB score ${"%.2f".format(best)} (${if (drawn) "drawn" else "best"} ${k + 1} of ${pool.size}${if (sure) "" else ", none beatmatched"}): ${c.parts}; $syncNote; ${pinned.second}; beat fit ${c.fit}; $genreNote${if (shortGenre) ", shorter blend" else ""}; " +
            "$meterNote; style ${flavor.log}, echo ${echo(beat).toLong()} ms, voice duck ${duckNote(duck)}${if (voiceKnown) "" else " (voice unknown)"}$skipNote$unsteadyNote")
        return Plan(current, next, nextIndex, Transition.AUTOMIX, duration, c.start.toLong(), c.swap.toLong(), c.end.toLong(), c.nextStart.toLong(),
            c.start.toLong(), c.rate.toFloat(), beat, true, Style.BLEND, c.midFrom.toLong(), c.midTo.toLong(), trimIn, trimOut,
            flavor = flavor, echoMs = echo(beat), duckFrom = duck?.first?.toLong() ?: 0, duckTo = duck?.second?.toLong() ?: 0, pins = pinned.first,
            relWaitMs = rel.first.toLong(), relLenMs = rel.second.toLong())
    }

    /**
     * When the next track's tempo goes back to its own after the mix: over 6.5 s, and only while its voice rests, so
     * that the voice is not heard while the tempo moves. [from]: the next track's moment at the mix end; the wait and
     * the length in this track's ms (the next one runs [rate] of its own ms per one of them).
     * - Voice not known, or the tempo not changed (within 0.2 %): at the mix end, over 6.5 s.
     * - Silent at the mix end: at once, over the voice's gap less half a second, 6.5 s at most and 2 s at least.
     * - Singing at the mix end: from the first rest of a second or more within 8 s, over that rest (2…6.5 s); no such
     *   rest: at the mix end, over 6.5 s (logged). Same as iOS.
     */
    private fun release(i: Features, from: Double, rate: Double): Triple<Double, Double, String> {
        val full = 6500.0; val least = 2000.0; val look = 8
        if (abs(rate - 1) <= 0.002) return Triple(0.0, 0.0, "not needed")
        if (!i.voiceKnown || i.heardToMs <= from + 1000) return Triple(0.0, full, "at the mix end over 6.5 s (voice unknown)")
        // The voice second by second from the mix end on (on the next track's clock): where it rests and where it sings.
        fun voiced(k: Int) = i.voiced(from + k * 1000.0)
        val span = minOf(look + 8, ((i.heardToMs - from) / 1000).toInt())
        fun gap(k0: Int): Int { var k = k0; while (k < span && !voiced(k)) k++; return k - k0 }
        if (!voiced(0)) {
            val g = gap(0) * 1000.0 / rate; val len = (g - 500).coerceIn(least, full)
            return Triple(0.0, len, "at the mix end over ${"%.1f".format(len / 1000)} s (voice rests ${if (gap(0) >= span) "on" else "%.0f s".format(g / 1000)})")
        }
        var k = 1
        while (k <= look && k < span) {
            if (!voiced(k) && gap(k) >= 1) {
                val g = gap(k) * 1000.0 / rate; val len = (g - 500).coerceIn(least, full)
                return Triple(k * 1000.0 / rate, len, "${"%.0f".format(k / rate)} s after the mix end, in the voice's rest, over ${"%.1f".format(len / 1000)} s")
            }
            k++
        }
        return Triple(0.0, full, "at the mix end over 6.5 s (the voice does not rest within $look s)")
    }

    /**
     * Beat pins over the mix ([start]…[end] on this track, both heard): in a window of two bars around each bar line,
     * the next track's onsets are laid on this one's at every lag within half a beat, in half-hop steps (the onsets read
     * between their frames). A bar counts if its best lag within ±60 ms of the plan stands 3σ or more above all those
     * lags (as the beat check over the whole lead) and is not at the edge of the ±60 ms, and if it is within 12 ms of
     * the median of it and its neighbours (a lone jump is a wrong match, not a tempo). The lags left are averaged with their neighbours, three at a time. Fewer than 3 bars: no pins. The pins
     * start at 0 at the mix start (the offset is already put right) and change by at most 1 % of the speed. Same as iOS.
     */
    private fun pins(o: Features, i: Features, start: Double, end: Double, nextStart: Double, rate: Double, beat: Double): Pair<List<Plan.Pin>, String> {
        val bar = 4 * beat; val hop = o.hopMs; val maxLag = 60.0; val step = hop / 2
        fun read(f: Features, t: Double): Double {
            val x = (t - f.heardFromMs) / f.hopMs; val k = kotlin.math.floor(x).toInt()
            if (k < 0 || k + 1 >= f.onset.size) return 0.0
            val u = x - k
            return f.onset[k] * (1 - u) + f.onset[k + 1] * u
        }
        val a = maxOf(start, o.heardFromMs.toDouble()); val b = minOf(end, o.heardToMs)
        val n = (2 * bar / hop).toInt(); val lags = (maxLag / step).toInt(); val wide = maxOf(lags + 1, (beat / 2 / step).toInt())
        val raw = mutableListOf<Pair<Double, Double>>(); var tried = 0
        var c = a + bar
        while (c + bar <= b + 1e-3) {
            tried++
            val from = c - bar
            // The next track must be heard over the whole window too.
            if (nextStart + (from - start) * rate - wide * step < i.heardFromMs || nextStart + (c + bar - start) * rate + wide * step > i.heardToMs) { c += bar; continue }
            val x = DoubleArray(n) { read(o, from + it * hop) }
            val mx = x.average()
            var best = -2.0; var bestK = 0; val all = ArrayList<Double>()
            for (k in -wide..wide) {
                val lag = k * step
                val y = DoubleArray(n) { read(i, nextStart + (from + it * hop + lag - start) * rate) }
                val my = y.average()
                var dot = 0.0; var xx = 0.0; var yy = 0.0
                for (j in 0 until n) { val u = x[j] - mx; val v = y[j] - my; dot += u * v; xx += u * u; yy += v * v }
                val r = if (xx > 0 && yy > 0) dot / sqrt(xx * yy) else 0.0
                all += r
                if (abs(k) <= lags && r > best) { best = r; bestK = k }
            }
            val mean = all.average(); val sd = sqrt(all.sumOf { (it - mean) * (it - mean) } / all.size)
            if (sd > 0 && (best - mean) / sd >= 3 && abs(bestK) < lags) raw += c to bestK * step
            c += bar
        }
        val kept = raw.filterIndexed { j, p ->
            val near = raw.subList(maxOf(0, j - 1), minOf(raw.size, j + 2)).map { it.second }.sorted()
            abs(p.second - near[near.size / 2]) <= 12.0
        }
        if (kept.size < 3) return emptyList<Plan.Pin>() to "beat pins: none (${kept.size} of $tried bars clear)"
        val smooth = kept.indices.map { j -> kept[j].first to kept.subList(maxOf(0, j - 1), minOf(kept.size, j + 2)).map { it.second }.average() }
        val pins = mutableListOf(Plan.Pin(start, 0.0))
        for ((at, lag) in smooth) {
            val last = pins.last(); if (at <= last.at) continue
            val most = 0.01 * (at - last.at)
            pins += Plan.Pin(at, last.shift + (lag * rate - last.shift).coerceIn(-most, most))
        }
        return pins to "beat pins: ${kept.size} of $tried bars, shift ${"%+.0f".format(pins.minOf { it.shift })}…${"%+.0f".format(pins.maxOf { it.shift })} ms"
    }

    /** Levels to make the next track as loud as this one: Yandex's loudness (r128), else the measured one, which only
     *  ever turns down. A quieter next track is not pushed past its peak; this one is turned down instead. */
    private fun loudness(outT: io.github.mag1c3r.ymuc.client.data.Track?, inT: io.github.mag1c3r.ymuc.client.data.Track?,
                         out: Features?, inn: Features?): Pair<Float, Float> {
        val diff = if (outT?.lufs != null && inT?.lufs != null) outT.lufs - inT.lufs
            else if (out != null && inn != null) minOf(0.0, out.loudDb - inn.loudDb) else 0.0
        val want = diff.coerceIn(-9.0, 6.0)
        val room = maxOf(0.0, -0.5 - (inT?.peakDb ?: 0.0))
        val up = if (want > 0) minOf(want, room) else want
        return up.toFloat() to (if (want > up) -(want - up) else 0.0).toFloat()
    }

    private class Sync(val offset: Double, val slope: Double, val drift: Double, val z: Double) { val sure get() = z >= 3.0 }

    /**
     * Lays the next track's onsets on this one's over the whole lead and finds how late it is (within half a beat): the
     * best lag must stand at least 3σ above the others to count. Then each half on its own, near that lag: the change
     * between them is the drift, a small tempo error.
     */
    private fun sync(o: Features, i: Features, start: Double, swap: Double, nextStart: Double, rate: Double, beat: Double): Sync {
        val hop = o.hopMs
        val a = maxOf(start, o.heardFromMs.toDouble()); val b = minOf(swap, o.heardToMs)
        val n = ((b - a) / hop).toInt()
        if (n < 200) return Sync(0.0, 0.0, 0.0, 0.0)
        val x = DoubleArray(n) { o.onsetAt(a + it * hop).toDouble() }
        fun corr(from: Int, to: Int, lag: Double): Double {
            val m = to - from
            val y = DoubleArray(m) { i.onsetAt(nextStart + (a + (from + it) * hop + lag - start) * rate).toDouble() }
            var mx = 0.0; var my = 0.0
            for (j in 0 until m) { mx += x[from + j]; my += y[j] }
            mx /= m; my /= m
            var dot = 0.0; var xx = 0.0; var yy = 0.0
            for (j in 0 until m) { val u = x[from + j] - mx; val v = y[j] - my; dot += u * v; xx += u * u; yy += v * v }
            return if (xx > 0 && yy > 0) dot / sqrt(xx * yy) else 0.0
        }
        val maxLag = (beat / 2 / hop).toInt()
        val cs = DoubleArray(2 * maxLag + 1) { corr(0, n, (it - maxLag) * hop) }
        val k = cs.indices.maxByOrNull { cs[it] } ?: return Sync(0.0, 0.0, 0.0, 0.0)
        val mean = cs.average(); val sd = sqrt(cs.sumOf { (it - mean) * (it - mean) } / cs.size)
        val z = if (sd > 0) (cs[k] - mean) / sd else 0.0
        val lag = (k - maxLag) * hop
        fun near(from: Int, to: Int) = lag + ((-6..6).maxByOrNull { corr(from, to, lag + it * hop) } ?: 0) * hop
        val l1 = near(0, n / 2); val l2 = near(n / 2, n)
        val drift = l2 - l1
        Log.i("YMUC", "automix: sync lag ${"%.0f".format(lag)} ms corr ${"%.2f".format(cs[k])} peak ${"%.1f".format(z)}σ, halves ${"%.0f".format(l1)}/${"%.0f".format(l2)} ms")
        return Sync(lag, drift / ((b - a) / 2), abs(drift), z)
    }

    /** The spare deck takes the queue and waits on the next track's cue point, silent. */
    private fun arm(pl: Plan) {
        val p = a.player; val s = b.player
        val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        s.shuffleModeEnabled = p.shuffleModeEnabled
        s.repeatMode = p.repeatMode
        s.setMediaItems(items, pl.nextIndex, pl.nextStart)
        s.volume = 0f
        b.fx.restAll()
        b.fx.trimDb = pl.trimIn
        if (pl.style == Style.BLEND) { b.fx.low = 0f; b.fx.mid = 0f; b.fx.high = 0f }
        s.playbackParameters = PlaybackParameters(pl.speeds(pl.inAt).second)
        s.playWhenReady = false
        s.prepare()
        armed = true
    }

    private fun disarm() {
        if (!armed) return
        armed = false
        b.player.stop(); b.player.clearMediaItems()
        b.fx.restAll(); b.player.volume = 1f
        b.player.playbackParameters = PlaybackParameters.DEFAULT
    }

    private fun startMix(pl: Plan) {
        mixing = true
        lockFix = 1f; lockAt = 0L; speedSets = 0
        leadOut = lead(a); leadIn = lead(b)
        Log.i("YMUC", "mix: start ${pl.kind} at ${a.player.currentPosition} (plan ${pl.start}), filters ahead $leadOut/$leadIn ms (buffers ${a.bufferMs}/${b.bufferMs})")
    }

    private fun setSpeed(p: Player, speed: Float, fine: Boolean) {
        val d = abs(p.playbackParameters.speed - speed)
        if (d >= 0.006f || (fine && d > 0.0005f)) { p.playbackParameters = PlaybackParameters(speed); speedSets++ }
    }

    /** The gate on this deck's level at [pos]: open, or cut by its depth, in eighths over the second-last bar and in
     *  sixteenths over the last, counted from two bars before the cut. */
    private fun gateLevel(pl: Plan, pos: Long): Float {
        val bar = 4 * pl.beatMs
        val g = (pos - (pl.swap - 2 * bar)) / (2 * bar)
        if (g < 0 || pos >= pl.swap) return 1f
        val step = if (g < 0.5) pl.beatMs / 2 else pl.beatMs / 4
        val ph = ((pos - (pl.swap - 2 * bar)) % step) / step
        val depth = 0.5 + 0.5 * minOf(1.0, g * 1.5)
        return if (ph < 0.5) 1f else (1 - depth).toFloat()
    }

    /** Sets the gate's level on each of its edges (the 40 ms tick is too coarse for sixteenths): from the position,
     *  so it never drifts; until the cut. */
    private val gateStep = object : Runnable {
        override fun run() {
            val pl = plan ?: return
            if (!mixing || pl.style != Style.DJ || pl.fx != Fx.GATE) return
            val pos = a.player.currentPosition
            if (pos >= pl.swap || !a.player.isPlaying) return
            a.player.volume = gateLevel(pl, pos)
            val bar = 4 * pl.beatMs
            val from = pl.swap - 2 * bar
            val wait = if (pos < from) from - pos else {
                val step = if (pos < pl.swap - bar) pl.beatMs / 2 else pl.beatMs / 4
                val half = step / 2
                half - ((pos - from) % half)
            }
            handler.postDelayed(this, wait.toLong().coerceIn(4, 500))
        }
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
        // Where each filter is: the effects are set for that moment of the track. The levels go by what is heard.
        // The next track's buffer fills up once it plays (it holds less while waiting), so its lead is taken as it is.
        if (inn.isPlaying) leadIn = lead(b)
        val po = pos + leadOut; val pi = pos + leadIn
        val ko = ((po - pl.start).toFloat() / pl.length).coerceIn(0f, 1f); val ki = ((pi - pl.start).toFloat() / pl.length).coerceIn(0f, 1f)
        when (pl.style) {
            Style.FADE -> {
                out.volume = Math.pow(cos(k * PI / 2), pl.fadeShape.toDouble()).toFloat()
                inn.volume = sin(k * PI.toFloat() / 2)
                if (pl.flavor == Flavor.FILTERED) {
                    // This track thins out from the bottom (30 → 240 Hz); the next one's bass comes in over the middle.
                    o.highPassHz = 30f * Math.pow(8.0, ko.toDouble()).toFloat()
                    i.low = up((ki - 0.35f) / 0.4f)
                }
                o.mid = pl.duck(po)
            }
            Style.BLEND -> {
                // An isolator blend over the whole overlap: the next track's highs come in first (and this one's go),
                // then the mids, and on the swap the basses change places; then what is left of this track fades.
                val len = (pl.end - pl.start).coerceAtLeast(1).toFloat()
                fun hx(p: Long) = (p - pl.start) / (0.3f * len)
                fun mx(p: Long) = (p - pl.midFrom).toFloat() / (pl.midTo - pl.midFrom).coerceAtLeast(1)
                i.high = up(hx(pi)); o.high = down(hx(po))
                i.mid = up(mx(pi)); o.mid = down(mx(po)) * pl.duck(po)
                i.low = if (pi >= pl.swap) 1f else 0f; o.low = if (po >= pl.swap) 0f else 1f
                inn.volume = if (pos >= pl.inAt) 1f else 0f
                out.volume = if (!swapped) 1f else cos(((pos - pl.swap).toFloat() / (pl.end - pl.swap).coerceAtLeast(1)).coerceIn(0f, 1f) * PI.toFloat() / 2)
                // This track is turned down over the first bars when the next one could not be turned up enough.
                o.trimDb = pl.trimOut * ((po - pl.start) / (16 * pl.beatMs).toFloat()).coerceIn(0f, 1f)
                // The build: over the 2 bars before the swap a filter takes this track's bass and body away, then thins
                // it further while it fades.
                // Rap builds over a bar only.
                val lead = if (pl.flavor == Flavor.HIPHOP) 4 * pl.beatMs else 8 * pl.beatMs
                val build = ((po - (pl.swap - lead)) / lead).toFloat()
                val after = ((po - pl.swap).toFloat() / (pl.end - pl.swap).coerceAtLeast(1)).coerceIn(0f, 1f)
                o.highPassHz = when { build <= 0f -> 0f; po < pl.swap -> 40f * Math.pow(10.0, build.toDouble()).toFloat(); else -> 400f * Math.pow(3.0, after.toDouble()).toFloat() }
                // On the swap an echo is thrown on what is left of this track (rap more, pop a little), dying with it.
                if (po >= pl.swap && (pl.flavor == Flavor.HIPHOP || pl.flavor == Flavor.POP)) {
                    o.echoMs = pl.echoMs.toFloat(); o.echoSend = (if (pl.flavor == Flavor.HIPHOP) 0.35f else 0.2f) * (1 - after)
                } else o.echoSend = 0f
            }
            Style.DJ -> {
                // This track: the filter sweeps up over its last 4 bars and its effect takes the end; on the cut its
                // sound stops (an echo rings out as it fades). The next track comes in on the cut, whole. Same as iOS.
                val f = ((po - pl.start).toFloat() / (pl.swap - pl.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                var e = pl.beatMs; while (e > 1200) e /= 2; while (e < 300) e *= 2
                o.echoMs = e.toFloat()
                val bar = 4 * pl.beatMs
                val last = ((f - 0.75f) / 0.25f).coerceIn(0f, 1f)
                o.repeatMs = 0f; o.tapeStop = 0f; o.gateMs = 0f; o.gateDepth = 0f; o.echoSend = 0f; o.dry = 1f
                if (po < pl.swap) when (pl.fx) {
                    Fx.ECHO -> { o.highPassHz = 40f * Math.pow(30.0, f.toDouble()).toFloat(); o.echoSend = 0.5f * last; o.dry = 1f - 0.2f * last }
                    Fx.REPEATER -> {
                        // A loop on the last bar only: the half bar just played (two beats) plays twice up to the cut.
                        // A half bar over 1.2 s (under 100 BPM) loops a beat instead. One slice, no speeding up. Same
                        // as iOS.
                        o.highPassHz = 40f * Math.pow(15.0, f.toDouble()).toFloat()
                        val q = Math.floor((po - (pl.swap - bar)) / pl.beatMs + 1e-6).toInt()
                        if (q >= 0) o.repeatMs = (if (2.0 * pl.beatMs <= 1200) 2.0 * pl.beatMs else pl.beatMs.toDouble()).toFloat()
                        if (q >= 3) o.echoSend = 0.35f
                    }
                    Fx.TAPE_STOP -> {
                        // The tape slows to a stop over the last two beats; the filter only thins it a little before.
                        o.highPassHz = 40f * Math.pow(4.0, f.toDouble()).toFloat()
                        o.tapeStop = ((po - (pl.swap - 2 * pl.beatMs)) / (2 * pl.beatMs)).toFloat().coerceIn(0f, 1f)
                    }
                    // Over the last two bars a gate in eighths, then sixteenths, cuts deeper and deeper: on this deck's
                    // level, timed to what is heard (the filter runs ahead of it by the audio buffer), see [gateStep].
                    Fx.GATE -> o.highPassHz = 40f * Math.pow(20.0, f.toDouble()).toFloat()
                }
                else { o.highPassHz = 1200f; o.echoSend = 0f; o.dry = 0f }
                inn.volume = if (swapped) 1f else 0f
                out.volume = if (!swapped) (if (pl.fx == Fx.GATE) gateLevel(pl, pos) else 1f)
                    else cos(((pos - pl.swap).toFloat() / (pl.end - pl.swap).coerceAtLeast(1)).coerceIn(0f, 1f) * PI.toFloat() / 2)
                if (pl.fx == Fx.GATE && !swapped && pos >= pl.swap - 2 * bar - 200) { handler.removeCallbacks(gateStep); handler.post(gateStep) }
            }
        }
        // The tempo glides to the next track's, both decks together; the next track's beats are held on this one's.
        // Speeds change in steps of ~0.6 % (a few dozen over the glide, not 25 a second), and exactly to the end value.
        val (outSpeed, inSpeed0) = pl.speeds(pos)
        // The beat pins: the next track runs the pins' slope faster or slower, and the lock holds it on the pinned place.
        val inSpeed = inSpeed0 * (1 + pl.pinSlope(pos) / pl.rate).toFloat()
        val fine = pos >= pl.swap
        setSpeed(out, outSpeed, fine)
        // The beat lock looks twice a second and leaves small errors alone: chasing the position's jitter every tick
        // kept the speed wobbling, which the ear hears as crackle.
        if (pl.aligned && pos < pl.swap - (4 * pl.beatMs).toLong() && inn.isPlaying) {
            val now = SystemClock.elapsedRealtime()
            if (now - lockAt >= 500) {
                lockAt = now
                val error = inn.currentPosition - (pl.nextStart + pl.rate * (pos - pl.inAt) + pl.pinShift(pos).toFloat())
                lockFix = if (abs(error) < 20) 1f else 1 - (error * 0.0004f).coerceIn(-0.015f, 0.015f)
            }
        } else lockFix = 1f
        setSpeed(inn, inSpeed * lockFix, fine)
        app.track(pl.next)?.let { t ->
            publish(Mix(pl.kind, t, Mix.Phase.MIXING, pl.start, pl.end, pl.nextStart, pl.nextEnd,
                k, if (pos >= pl.inAt) inn.currentPosition else pl.nextStart, inn.duration.takeIf { it != C.TIME_UNSET } ?: t.durationMs,
                swapMs = pl.swap, swapped = swapped, label = pl.label, ramping = pl.rate != 1f && pos < pl.end))
        }
        if (k >= 1f) handOver()
    }

    /** The mix is over: the spare deck, already playing the next track, becomes the session's player. */
    private fun handOver() {
        val old = a; val new = b
        handler.removeCallbacks(gateStep)
        mixing = false; armed = false
        val pl = plan
        plan = null
        if (pl != null) syncQueue(old.player, new.player, pl.nextIndex)
        new.player.volume = 1f; new.fx.rest()
        trimFrom = new.fx.trimDb; trimAt = if (trimFrom != 0f) SystemClock.elapsedRealtime() else 0L
        old.player.removeListener(listener); new.player.removeListener(spareListener)
        playerListeners.forEach { old.player.removeListener(it); new.player.addListener(it) }
        old.player.setAudioAttributes(attributes, false)
        new.player.setAudioAttributes(attributes, true)
        app.transitions.handedTo = new.player.currentMediaItem?.mediaId
        session.player = new.player
        new.player.addListener(listener); old.player.addListener(spareListener)
        old.player.stop(); old.player.clearMediaItems()
        old.player.volume = 1f; old.fx.restAll(); old.player.playbackParameters = PlaybackParameters.DEFAULT
        a = new; b = old
        // The next track's tempo back to its own: when and over how long the plan says (while its voice rests).
        rampFrom = new.player.playbackParameters.speed
        rampAt = SystemClock.elapsedRealtime() + (pl?.relWaitMs ?: 0); rampLen = pl?.relLenMs?.takeIf { it > 0 } ?: 12_000L
        // The screen keeps the finished mix for a moment, until it has caught up with the new player.
        holdUntil = SystemClock.elapsedRealtime() + 700
        Log.i("YMUC", "mix: handed over to ${new.player.currentMediaItem?.mediaId}, $speedSets speed changes")
        afterMix("handed over")
    }

    /** After every mix: the playing deck is at full volume with its controls at rest, the other one stopped.
     *  Logged twice (the state, and how loud the sound going out is), and put right if anything was left. */
    private fun afterMix(why: String) {
        for (delay in listOf(1000L, 4000L)) handler.postDelayed({
            if (mixing) return@postDelayed
            val p = a.player; val f = a.fx
            Log.i("YMUC", "mix: after ($why, +${delay / 1000}s): volume ${p.volume} speed ${"%.3f".format(p.playbackParameters.speed)} " +
                "fx ${if (f.atRest) "rest" else "bands ${f.low}/${f.mid}/${f.high} hp ${f.highPassHz} dry ${f.dry} echo ${f.echoSend}"} trim ${"%.1f".format(f.trimDb)} " +
                "sound in ${"%.3f".format(f.inLevel)} out ${"%.3f".format(f.outLevel)} heard ${SystemClock.elapsedRealtime() - f.heardAt}ms ago, " +
                "playing ${p.isPlaying} state ${p.playbackState} suppressed ${p.playbackSuppressionReason}, spare state ${b.player.playbackState} volume ${b.player.volume}")
            guard()
        }, delay)
    }

    private var silentSince = 0L
    private var lastKick = 0L

    /** Outside a mix nothing of it may stay on: the playing deck at full volume, its controls at rest. And if it plays
     *  but no sound has gone through it for a while, its audio is started again where it is. */
    private fun guard() {
        val p = a.player; val f = a.fx
        if (p.volume != 1f || !f.atRest) {
            Log.w("YMUC", "mix: left over after a mix (volume ${p.volume}, fx rest ${f.atRest}) — reset")
            p.volume = 1f; f.rest()
        }
        if (trimAt == 0L && f.trimDb != 0f) { Log.w("YMUC", "mix: level left at ${f.trimDb} dB — reset"); f.trimDb = 0f }
        if (!armed && b.player.volume != 1f && b.player.playbackState == Player.STATE_IDLE) b.player.volume = 1f
        val now = SystemClock.elapsedRealtime()
        val stuck = p.isPlaying && (now - f.heardAt > 2500 || (f.inLevel > 0.02f && f.outLevel < 0.0005f))
        if (!stuck) { silentSince = 0; return }
        if (silentSince == 0L) { silentSince = now; return }
        if (now - silentSince > 1500 && now - lastKick > 10_000) {
            lastKick = now; silentSince = 0
            Log.w("YMUC", "mix: playing without sound (heard ${now - f.heardAt}ms ago, in ${f.inLevel} out ${f.outLevel}) — restarting the audio")
            f.rest(); p.volume = 1f
            p.seekTo(p.currentPosition)
        }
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
        handler.removeCallbacks(gateStep)
        mixing = false
        a.player.playbackParameters = PlaybackParameters.DEFAULT
        a.player.volume = 1f; a.fx.restAll(); trimAt = 0
        disarm()
        plan = null
        publish(null)
        afterMix("stopped: $why")
    }

    /** Asymmetric equal-power curves: what comes in rises late, what goes stays up long. */
    private fun up(t: Float) = Math.pow(sin(t.coerceIn(0f, 1f) * PI / 2), 1.3).toFloat()
    private fun down(t: Float) = Math.pow(cos(t.coerceIn(0f, 1f) * PI / 2), 0.8).toFloat()

    private fun publish(m: Mix?) { if (SystemClock.elapsedRealtime() < holdUntil) return; if (app.transitions.mix.value != m) app.transitions.mix.value = m }
}
