package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.Lyrics
import io.github.mag1c3r.ymuc.client.data.Track
import kotlinx.coroutines.delay

/** Lyrics in the player: the sung line is bright and large, the list follows it; tap a line to jump there. */
@Composable
fun LyricsView(track: Track, modifier: Modifier = Modifier) {
    val app = App.instance
    val (load, retry) = rememberLoad(track.id, track.inBase) { app.lyrics.get(track) }
    Box(modifier) {
        when (val l = load) {
            Load.Loading -> {
                val brush = shimmerBrush()
                Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                    listOf(0.8f, 0.6f, 0.9f, 0.5f, 0.75f, 0.65f).forEach { w ->
                        Box(Modifier.fillMaxWidth(w).height(22.dp).clip(CircleShape).background(brush)); Spacer(Modifier.height(16.dp))
                    }
                }
            }
            is Load.Failed -> Message(Icons.Filled.Lyrics, "Не удалось загрузить текст", "Повторить", retry)
            is Load.Ready -> {
                val lyrics = l.value
                if (lyrics == null || lyrics.lines.isEmpty()) Message(Icons.Filled.Lyrics, "У этого трека нет текста")
                else if (lyrics.synced) SyncedLyrics(lyrics) else PlainLyrics(lyrics)
            }
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics) {
    val app = App.instance
    val list = rememberLazyListState()
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(lyrics) { while (true) { position = app.player.position(); delay(120) } }
    // A line lights up a moment early, like karaoke, so the eye is there in time.
    val current = lyrics.lines.indexOfLast { it.timeMs <= position + 250 }.coerceAtLeast(-1)
    // Only the user's own finger pauses the follow-along; our scrolling must not count.
    var userScrolledAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction) userScrolledAt = System.currentTimeMillis() }
    }
    LaunchedEffect(current) {
        if (current < 0 || System.currentTimeMillis() - userScrolledAt < 3000) return@LaunchedEffect
        // Glide the current line to the middle of the visible lyrics. Item offsets count from the
        // content start, which sits contentPadding below the viewport top (viewportStartOffset < 0).
        fun item() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == current }
        if (item() == null) list.scrollToItem(current)
        val it = item() ?: return@LaunchedEffect
        val info = list.layoutInfo
        val onScreen = it.offset - info.viewportStartOffset
        val target = info.viewportSize.height / 2 - it.size / 2
        list.animateScrollBy((onScreen - target).toFloat(), androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 120f))
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth().fadingEdges(0.1f, 0.18f), contentPadding = PaddingValues(vertical = 120.dp)) {
            itemsIndexed(lyrics.lines) { i, line ->
                val state = when { i == current -> 0; i < current -> -1; else -> 1 }
                val color by animateColorAsState(if (state == 0) Color.White else Color.White.copy(alpha = if (state < 0) 0.42f else 0.3f), tween(320), label = "lyric-color")
                val scale by animateFloatAsState(if (state == 0) 1f else 0.9f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow), label = "lyric-scale")
                val interaction = remember { MutableInteractionSource() }
                val view = androidx.compose.ui.platform.LocalView.current
                Text(line.text.ifEmpty { "♪" }, color = color, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth()
                        .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) }
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        .clickable(interaction, null) { Haptics.tap(view); app.player.seek(line.timeMs) }
                        .padding(vertical = 8.dp))
            }
        }
        Source(lyrics)
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().fadingEdges(0.04f, 0.12f), contentPadding = PaddingValues(vertical = 16.dp)) {
            itemsIndexed(lyrics.lines) { i, line ->
                Text(line.text, color = Color.White.copy(alpha = 0.9f), fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.appear(i).padding(vertical = 2.dp))
            }
        }
        Source(lyrics)
    }
}

@Composable
private fun Source(lyrics: Lyrics) {
    // Where the text came from is of no use to the listener; only the «без цензуры» mark stays.
    if (!lyrics.uncensored) return
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lyrics.uncensored) {
            Text("без цензуры", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(Accent).padding(horizontal = 8.dp, vertical = 2.dp))
            Spacer(Modifier.size(8.dp))
        }
    }
}
