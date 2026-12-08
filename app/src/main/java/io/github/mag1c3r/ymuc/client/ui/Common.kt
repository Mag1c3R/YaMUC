package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.DownloadState
import io.github.mag1c3r.ymuc.client.data.Track
import io.github.mag1c3r.ymuc.client.data.coverUrl
import io.github.mag1c3r.ymuc.client.data.formatDuration

val Accent = Color(0xFFFFD60A)
val Muted = Color(0xFF9A9A9A)

val AppColors = darkColorScheme(
    primary = Accent, onPrimary = Color.Black,
    secondary = Accent, onSecondary = Color.Black,
    background = Color(0xFF0E0E0E), onBackground = Color.White,
    surface = Color(0xFF0E0E0E), onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1C), onSurfaceVariant = Muted,
    surfaceContainer = Color(0xFF161616), surfaceContainerHigh = Color(0xFF1F1F1F), surfaceContainerHighest = Color(0xFF262626),
    outline = Color(0xFF3A3A3A), error = Color(0xFFFF6B6B),
)

/** Loading state of a screen. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val message: String) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

/** What screens loaded, by [rememberLoad]'s cache name and keys, for this run of the app. */
private val loadCache = java.util.concurrent.ConcurrentHashMap<String, Any>()

/**
 * Runs [block] for the given keys; the returned function loads again (after an error). With [cache], what was
 * loaded before shows at once (no spinner when coming back to a tab) and is refreshed quietly behind it.
 */
/**
 * A short buzz under a finger, the same three as on iOS: a light one for the player's buttons, a firmer one for play
 * and pause, a tick when a choice is made. It follows the phone's own touch-vibration setting.
 */
object Haptics {
    fun tap(v: android.view.View) { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
    fun play(v: android.view.View) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) }
    fun select(v: android.view.View) { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
}

@Composable
fun <T> rememberLoad(vararg keys: Any?, cache: String? = null, block: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember { mutableIntStateOf(0) }
    val cacheKey = cache?.let { c -> keys.joinToString("|", prefix = "$c|") }
    @Suppress("UNCHECKED_CAST")
    var state by remember(*keys) { mutableStateOf<Load<T>>(cacheKey?.let { loadCache[it] }?.let { Load.Ready(it as T) } ?: Load.Loading) }
    LaunchedEffect(*keys, attempt) {
        val shown = state as? Load.Ready
        if (shown == null) state = Load.Loading
        state = try {
            val value = block()
            if (cacheKey != null && value != null) loadCache[cacheKey] = value
            Load.Ready(value)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            shown ?: Load.Failed(e.message ?: "Не удалось загрузить")
        }
    }
    return state to { attempt++ }
}

/** Shimmering placeholders while loading; the loaded list fades in and its rows rise one after another. */
@Composable
fun <T> LoadBox(load: Load<T>, retry: () -> Unit, content: @Composable (T) -> Unit) {
    androidx.compose.animation.AnimatedContent(load, contentKey = { it::class }, label = "load",
        transitionSpec = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)) },
    ) { l ->
        when (l) {
            is Load.Loading -> SkeletonList()
            is Load.Failed -> Message(Icons.Filled.ErrorOutline, l.message, "Повторить", retry)
            is Load.Ready -> {
                val start = remember { android.os.SystemClock.uptimeMillis() }
                androidx.compose.runtime.CompositionLocalProvider(LocalAppearStart provides start) { content(l.value) }
            }
        }
    }
}

@Composable
fun Message(icon: ImageVector, text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Muted, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, color = Muted, style = MaterialTheme.typography.bodyLarge)
        if (action != null) TextButton(onClick = onAction) { Text(action, color = Accent) }
    }
}

@Composable
fun Cover(uri: String?, size: Dp, radius: Dp = 8.dp, round: Boolean = false, modifier: Modifier = Modifier, fallback: ImageVector = Icons.Filled.MusicNote) {
    val shape = if (round) CircleShape else RoundedCornerShape(radius)
    Box(modifier.size(size).clip(shape).background(Color(0xFF242424)), contentAlignment = Alignment.Center) {
        Icon(fallback, null, tint = Color(0xFF555555), modifier = Modifier.size(size / 2.4f))
        val url = coverUrl(uri, if (size > 120.dp) 600 else 200)
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun ScreenHeader(title: String, nav: NavController?, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (nav != null) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action, color = Accent) }
    }
}

/** One track: tap plays the list from it, ⋮ opens download / like / album / artist. */
@Composable
fun TrackRow(track: Track, nav: NavController, number: Int? = null, showCover: Boolean = true, index: Int = (number ?: 1) - 1,
             onRemove: (() -> Unit)? = null, onPlay: () -> Unit) {
    val app = App.instance
    val now by app.player.state.collectAsState()
    val downloads by app.downloads.tracks.collectAsState()
    val states by app.downloads.state.collectAsState()
    val current = now.track?.id == track.id
    val downloaded = downloads.any { it.id == track.id }
    val dl = states[track.id]
    val alpha = if (track.playable) 1f else 0.4f
    val interaction = remember { MutableInteractionSource() }
    val highlight by androidx.compose.animation.animateColorAsState(if (current) Accent.copy(alpha = 0.07f) else Color.Transparent, label = "row-bg")
    Row(
        Modifier.fillMaxWidth().appear(index).pressScale(interaction, 0.98f).background(highlight)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = track.playable, onClick = onPlay).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) Box(Modifier.width(28.dp)) {
            if (current && !showCover) EqualizerBars(now.playing, Modifier.size(14.dp))
            else Text(number.toString(), color = if (current) Accent else Muted, fontSize = 14.sp)
        }
        if (showCover) {
            Box(contentAlignment = Alignment.Center) {
                Cover(track.coverUri, 48.dp, radius = 6.dp)
                androidx.compose.animation.AnimatedVisibility(current, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.6f),
                    exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.6f)) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                        EqualizerBars(now.playing, Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            val titleColor by androidx.compose.animation.animateColorAsState((if (current) Accent else Color.White).copy(alpha = alpha), label = "row-title")
            Text(track.fullTitle, color = titleColor, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.explicit) {
                    Text("E", fontSize = 9.sp, color = Color.Black, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(2.dp)).background(Muted.copy(alpha = alpha)).padding(horizontal = 3.dp))
                    Spacer(Modifier.width(5.dp))
                }
                if (downloaded) { Icon(Icons.Filled.DownloadDone, "Скачан", tint = Accent, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                if (track.inBase) { UncensoredMark(); Spacer(Modifier.width(5.dp)) }
                Text(track.artistLine, color = Muted.copy(alpha = alpha), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        when (dl) {
            is DownloadState.Running -> CircularProgressIndicator(progress = { dl.progress }, color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            is DownloadState.Failed -> Icon(Icons.Filled.ErrorOutline, dl.message, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp).clickable { app.downloads.clearFailed(track.id); app.downloads.download(track) })
            null -> Text(formatDuration(track.durationMs), color = Muted, fontSize = 13.sp)
        }
        TrackMenu(track, nav, onRemove)
    }
}

@Composable
fun TrackMenu(track: Track, nav: NavController, onRemove: (() -> Unit)? = null) {
    val app = App.instance
    var open by rememberSaveable { mutableStateOf(false) }
    val likes by app.likes.collectAsState()
    val account by app.auth.account.collectAsState()
    val downloads by app.downloads.tracks.collectAsState()
    val downloaded = downloads.any { it.id == track.id }
    val context = androidx.compose.ui.platform.LocalContext.current
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Ещё", tint = Muted) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onRemove != null) DropdownMenuItem(text = { Text("Убрать из истории") }, leadingIcon = { Icon(Icons.Filled.Close, null) },
                onClick = { open = false; onRemove() })
            if (track.playable) {
                DropdownMenuItem(text = { Text("Играть следующим") }, leadingIcon = { Icon(Icons.Filled.QueueMusic, null) },
                    onClick = { open = false; app.player.playNext(track) })
                DropdownMenuItem(text = { Text("Добавить в очередь") }, leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) },
                    onClick = { open = false; app.player.addToQueue(track) })
                if (downloaded) DropdownMenuItem(text = { Text("Удалить из скачанных") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { open = false; app.downloads.remove(track.id) })
                else DropdownMenuItem(text = { Text("Скачать") }, leadingIcon = { Icon(Icons.Filled.Download, null) },
                    onClick = { open = false; app.downloads.download(track) })
            }
            if (account != null) {
                val liked = track.id in likes
                DropdownMenuItem(text = { Text(if (liked) "Убрать из «Мне нравится»" else "Мне нравится") },
                    leadingIcon = { Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null) },
                    onClick = { open = false; app.setLiked(track, !liked) })
            }
            DropdownMenuItem(text = { Text("Поделиться") }, leadingIcon = { Icon(Icons.Filled.Share, null) },
                onClick = { open = false; shareTrack(context, track) })
            track.albumId?.let { id ->
                DropdownMenuItem(text = { Text("Перейти к альбому") }, leadingIcon = { Icon(Icons.Filled.Album, null) },
                    onClick = { open = false; nav.navigate("album/$id") })
            }
            track.artists.filter { it.id.isNotEmpty() }.take(3).forEach { a ->
                DropdownMenuItem(text = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(Icons.Filled.Person, null) },
                    onClick = { open = false; nav.navigate("artist/${a.id}") })
            }
        }
    }
}

/** The system share sheet with the track's Yandex Music link. */
fun shareTrack(context: android.content.Context, track: Track) {
    val url = track.albumId?.let { "https://music.yandex.ru/album/$it/track/${track.id}" } ?: "https://music.yandex.ru/track/${track.id}"
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_SUBJECT, "${track.artistLine} — ${track.fullTitle}")
        .putExtra(android.content.Intent.EXTRA_TEXT, "${track.artistLine} — ${track.fullTitle}\n$url")
    context.startActivity(android.content.Intent.createChooser(send, "Поделиться").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun Tile(title: String, subtitle: String?, cover: String?, size: Dp = 140.dp, round: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(size).pressScale(interaction, 0.94f).clickable(interaction, null, onClick = onClick).padding(bottom = 4.dp)) {
        Cover(cover, size, radius = 10.dp, round = round, fallback = if (round) Icons.Filled.Person else Icons.Filled.Album)
        Spacer(Modifier.height(6.dp))
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (!subtitle.isNullOrBlank()) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Muted)
    }
}

/** Lists end above the floating glass mini player and tabs, and scroll on under them. */
val ListPadding: PaddingValues @androidx.compose.runtime.Composable get() = PaddingValues(bottom = 24.dp + LocalBarInset.current)

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f ГБ".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f МБ".format(bytes / (1L shl 20).toDouble())
    bytes > 0 -> "%.0f КБ".format(bytes / 1024.0)
    else -> "0 МБ"
}

/** "1 трек", "3 трека", "5 треков". */
fun tracksWord(n: Int): String {
    val m10 = n % 10; val m100 = n % 100
    val w = if (m10 == 1 && m100 != 11) "трек" else if (m10 in 2..4 && m100 !in 12..14) "трека" else "треков"
    return "$n $w"
}


/** Three bouncing bars on the track that is playing; they settle when paused. */
@Composable
fun EqualizerBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = Accent) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
    val bars = listOf(520, 380, 450).mapIndexed { i, ms ->
        transition.animateFloat(
            initialValue = 0.25f, targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(ms, delayMillis = i * 90, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                androidx.compose.animation.core.RepeatMode.Reverse,
            ), label = "bar$i",
        )
    }
    val calm by androidx.compose.animation.core.animateFloatAsState(if (playing) 1f else 0f, label = "eq-calm")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEachIndexed { i, h ->
            val rest = listOf(0.45f, 0.75f, 0.55f)[i]
            Box(Modifier.weight(1f).fillMaxHeight(rest + (h.value - rest) * calm).clip(RoundedCornerShape(1.dp)).background(color))
        }
    }
}


/** A small «без цензуры» mark on tracks the mod plays from its base. */
@Composable
fun UncensoredMark() {
    Text("UNC", fontSize = 8.sp, color = Color.Black, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
        modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(Accent).padding(horizontal = 3.dp, vertical = 0.dp))
}
