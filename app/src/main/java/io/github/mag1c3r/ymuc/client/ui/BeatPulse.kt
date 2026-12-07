package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.player.Beats
import io.github.mag1c3r.ymuc.client.player.Pulse

/**
 * 0…1: jumps on each beat of the playing track and dies away, read at the player's own position (so it stays on
 * the beat whatever the tempo). 0 while paused and until the track is measured (a few seconds after it starts).
 * Read it inside a graphicsLayer block, so only the layer redraws each frame.
 */
@Composable
fun rememberBeat(trackId: String?, playing: Boolean): State<Float> {
    val app = App.instance
    val value = remember { mutableFloatStateOf(0f) }
    var pulse by remember { mutableStateOf<Pulse?>(null) }
    LaunchedEffect(trackId) { pulse = null; if (trackId != null) pulse = Beats.of(app, trackId) }
    LaunchedEffect(pulse, playing) {
        val p = pulse
        if (p == null || !playing) { value.floatValue = 0f; return@LaunchedEffect }
        while (true) withFrameNanos { value.floatValue = p.at(app.player.position()) }
    }
    return value
}
