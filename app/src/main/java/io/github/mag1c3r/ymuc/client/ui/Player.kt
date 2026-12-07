package io.github.mag1c3r.ymuc.client.ui

import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.navigation.NavController
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.DownloadState
import io.github.mag1c3r.ymuc.client.data.Track
import io.github.mag1c3r.ymuc.client.data.coverUrl
import io.github.mag1c3r.ymuc.client.data.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val Bouncy = spring<Float>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

@Composable
private fun rememberProgress(): Pair<Long, Long> {
    val app = App.instance
    val now by app.player.state.collectAsState()
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(now.track?.id, now.playing) {
        while (true) { position = app.player.position(); duration = app.player.duration(); if (!now.playing) break; delay(250) }
    }
    return position to duration
}

/** Slides the next track in from the side it came from (right for «next», left for «previous»). */
private fun AnimatedContentTransitionScope<Track>.trackSlide(): ContentTransform {
    val dir = App.instance.player.direction
    return (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { it * dir / 2 } + fadeIn(tween(220)))
        .togetherWith(slideOutHorizontally(tween(220)) { -it * dir / 2 } + fadeOut(tween(160)))
        .using(SizeTransform(clip = false))
}

/** A dark tint taken from the cover, like the background of good players. */
@Composable
private fun rememberCoverTint(uri: String?): Color {
    val context = LocalContext.current
    var color by remember { mutableStateOf(Color(0xFF242424)) }
    LaunchedEffect(uri) {
        val url = coverUrl(uri, 200) ?: return@LaunchedEffect
        val result = context.imageLoader.execute(ImageRequest.Builder(context).data(url).allowHardware(false).build())
        val bitmap = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
        val swatch = palette.darkVibrantSwatch ?: palette.vibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch
        swatch?.let { color = lerp(Color(it.rgb), Color.Black, 0.35f) }
    }
    return animateColorAsState(color, tween(700), label = "tint").value
}

/** An icon button that shrinks a little under the finger and springs back. */
@Composable
private fun PressButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = 48.dp, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.82f else 1f, Bouncy, label = "press")
    Box(
        modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.35f }
            .clip(CircleShape).clickable(interaction, ripple(bounded = false), enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun LikeButton(track: Track, iconSize: Dp = 26.dp) {
    val app = App.instance
    val account by app.auth.account.collectAsState()
    val likes by app.likes.collectAsState()
    if (account == null) return
    val liked = track.id in likes
    val pop = remember { Animatable(1f) }
    val burst = rememberBurst()
    val scope = rememberCoroutineScope()
    PressButton(modifier = Modifier.burstRing(burst, Accent), onClick = {
        app.setLiked(track, !liked)
        scope.launch { pop.snapTo(if (liked) 0.8f else 1.35f); pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f)) }
        if (!liked) scope.launch { burst.fire() }
    }) {
        AnimatedContent(liked, transitionSpec = { (scaleIn(initialScale = 0.4f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.4f) + fadeOut()) }, label = "like") { l ->
            Icon(if (l) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Мне нравится", tint = if (l) Accent else Color.White,
                modifier = Modifier.size(iconSize).graphicsLayer { scaleX = pop.value; scaleY = pop.value })
        }
    }
}

@Composable
private fun PlayPauseIcon(playing: Boolean, tint: Color, size: Dp) {
    AnimatedContent(playing, transitionSpec = {
        (scaleIn(spring(dampingRatio = 0.6f), initialScale = 0.5f) + fadeIn(tween(120))) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut(tween(90)))
    }, label = "playpause") { p ->
        Icon(if (p) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (p) "Пауза" else "Играть", tint = tint, modifier = Modifier.size(size))
    }
}

@Composable
fun MiniPlayer(onOpen: () -> Unit, modifier: Modifier = Modifier, onBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {}, onCoverBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
               compact: Boolean = false, radius: androidx.compose.ui.unit.Dp = 22.dp) {
    val app = App.instance
    val now by app.player.state.collectAsState()
    var shown by remember { mutableStateOf<Track?>(null) }
    now.track?.let { shown = it }
    AnimatedVisibility(
        visible = now.track != null,
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        val track = shown ?: return@AnimatedVisibility
        val (position, duration) = rememberProgress()
        val density = LocalDensity.current
        val threshold = with(density) { 90.dp.toPx() }
        var offset by remember { mutableFloatStateOf(0f) }
        val progress by animateFloatAsState(if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f, tween(250), label = "mini-progress")
        // Compact: between the current tab and search in the folded bar, with play only.
        Column(modifier.fillMaxWidth().onGloballyPositioned { onBounds(it.boundsInRoot()) }.clip(RoundedCornerShape(radius)).clickable(onClick = onOpen),
            verticalArrangement = Arrangement.Center) {
            if (!compact) LinearProgressIndicator(progress = { progress }, color = Accent, trackColor = Color(0xFF2A2A2A), drawStopIndicator = {}, gapSize = 0.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(2.dp))
            Row(if (compact) Modifier.padding(start = 10.dp, end = 2.dp) else Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                // Swipe the track left or right to skip, like in Yandex Music.
                Box(
                    Modifier.weight(1f).draggable(
                        orientation = Orientation.Horizontal,
                        state = rememberDraggableState { offset += it },
                        onDragStopped = { velocity ->
                            when {
                                (offset < -threshold || velocity < -1800f) && now.hasNext -> app.player.next()
                                (offset > threshold || velocity > 1800f) -> app.player.previous()
                            }
                            animate(offset, 0f, animationSpec = spring(dampingRatio = 0.7f)) { v, _ -> offset = v }
                        },
                    ).graphicsLayer { translationX = offset; alpha = 1f - (abs(offset) / (threshold * 3)).coerceIn(0f, 0.6f) },
                ) {
                    AnimatedContent(track, transitionSpec = { trackSlide() }, contentKey = { it.id }, label = "mini-track") { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Cover(t.coverUri, if (compact) 38.dp else 44.dp, radius = if (compact) 10.dp else 14.dp,
                                modifier = Modifier.onGloballyPositioned { if (t.id == track.id) onCoverBounds(it.boundsInRoot()) })
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(t.fullTitle, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, color = Color.White)
                                // Light enough to read on the glass, whatever scrolls under it.
                                Text(t.artistLine, color = Color(0xFFD0D0D0), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                            }
                        }
                    }
                }
                if (!compact) LikeButton(track, iconSize = 22.dp)
                Box(contentAlignment = Alignment.Center) {
                    if (now.buffering) CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
                    PressButton(onClick = { app.player.toggle() }) { PlayPauseIcon(now.playing, Color.White, 28.dp) }
                }
                if (!compact) PressButton(onClick = { app.player.next() }, enabled = now.hasNext) { Icon(Icons.Filled.SkipNext, "Следующий", tint = Color.White) }
            }
        }
    }
}

@Composable
private fun ModeButton(icon: ImageVector, description: String, active: Boolean, onClick: () -> Unit) {
    val tint by animateColorAsState(if (active) Accent else Muted, tween(200), label = "mode-tint")
    val dot by animateFloatAsState(if (active) 1f else 0f, Bouncy, label = "mode-dot")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PressButton(onClick = onClick) {
            AnimatedContent(icon, transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) }, label = "mode-icon") { i ->
                Icon(i, description, tint = tint)
            }
        }
        Box(Modifier.size(4.dp).graphicsLayer { scaleX = dot; scaleY = dot; alpha = dot }.clip(CircleShape).background(Accent))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FullPlayer(
    nav: NavController,
    onClose: () -> Unit,
    /** The vertical pull on the player; the layer around it moves the card. */
    onDrag: (Float) -> Unit = {},
    onDragStop: (Float) -> Unit = {},
    /** While the cover flies between the mini player and here, this one hides. */
    hideCover: Boolean = false,
    /** Where the big cover is, in the player's own coordinates (null while the lyrics stand in for it). */
    onCoverFrame: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
) {
    val app = App.instance
    val now by app.player.state.collectAsState()
    val downloads by app.downloads.tracks.collectAsState()
    val track = now.track ?: run { onClose(); return }
    val (position, duration) = rememberProgress()
    val tint = rememberCoverTint(track.coverUri)
    val density = LocalDensity.current
    val root = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    val wave by app.player.wave.active.collectAsState()
    BackHandler(onBack = { if (lyricsOpen) lyricsOpen = false else onClose() })
    LaunchedEffect(lyricsOpen) { if (lyricsOpen) onCoverFrame(null) }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .onGloballyPositioned { root[0] = it }
                .background(Brush.verticalGradient(listOf(tint, Color(0xFF0E0E0E)), endY = with(density) { 700.dp.toPx() }))
                .draggable(
                    orientation = Orientation.Vertical,
                    // Pull the player down to close it: the card follows the finger.
                    state = rememberDraggableState { onDrag(it) },
                    onDragStopped = { velocity -> onDragStop(velocity) },
                )
                .clickable(enabled = false) {},
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PressButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Свернуть", modifier = Modifier.size(32.dp)) }
                    Spacer(Modifier.weight(1f))
                    AnimatedContent(wave, transitionSpec = { (fadeIn(tween(250)) + scaleIn(initialScale = 0.8f)) togetherWith fadeOut(tween(150)) }, label = "player-top") { w ->
                        if (w) Row(verticalAlignment = Alignment.CenterVertically) {
                            EqualizerBars(now.playing, Modifier.size(14.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Моя волна", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        } else Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
                    }
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.size(48.dp))
                }

                // The middle: the cover (shrinks when paused, swipes to change track) or the lyrics.
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    AnimatedContent(lyricsOpen, transitionSpec = {
                        (fadeIn(tween(320, 100)) + scaleIn(tween(320, 100), initialScale = 0.9f)) togetherWith (fadeOut(tween(160)) + scaleOut(tween(220), targetScale = 0.9f))
                    }, label = "middle", modifier = Modifier.fillMaxSize()) { lyr ->
                        if (lyr) LyricsView(track, Modifier.fillMaxSize().padding(top = 4.dp))
                        else BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val side = if (maxWidth < maxHeight) maxWidth else maxHeight
                            val coverWidth = with(density) { side.toPx() }
                            val coverScale by animateFloatAsState(if (now.playing || now.buffering) 1f else 0.86f, Bouncy, label = "cover-scale")
                            // A soft glow of the cover's colour breathes behind it while music plays.
                            val breath by rememberInfiniteTransition(label = "glow").animateFloat(0.92f, 1.06f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "breath")
                            val glow by animateFloatAsState(if (now.playing) 1f else 0f, tween(600), label = "glow-on")
                            Box(Modifier.size(side).graphicsLayer { scaleX = breath; scaleY = breath; alpha = glow }
                                .background(Brush.radialGradient(listOf(lerp(tint, Accent, 0.25f).copy(alpha = 0.55f), Color.Transparent))))
                            var coverX by remember { mutableFloatStateOf(0f) }
                            Box(
                                Modifier.size(side)
                                    .draggable(
                                        orientation = Orientation.Horizontal,
                                        state = rememberDraggableState { coverX += it },
                                        onDragStopped = { velocity ->
                                            val t = coverWidth / 4
                                            when {
                                                (coverX < -t || velocity < -1800f) && now.hasNext -> app.player.next()
                                                coverX > t || velocity > 1800f -> app.player.previous()
                                            }
                                            animate(coverX, 0f, animationSpec = spring(dampingRatio = 0.8f)) { v, _ -> coverX = v }
                                        },
                                    )
                                    .graphicsLayer {
                                        scaleX = coverScale; scaleY = coverScale
                                        translationX = coverX
                                        rotationZ = coverX / coverWidth * 6f
                                        alpha = if (hideCover) 0f else 1f
                                    }
                                    .onGloballyPositioned { c -> root[0]?.takeIf { it.isAttached }?.let { onCoverFrame(it.localBoundingBoxOf(c)) } },
                            ) {
                                AnimatedContent(track, transitionSpec = { trackSlide() }, contentKey = { it.id }, label = "cover", modifier = Modifier.fillMaxSize()) { t ->
                                    Box(Modifier.fillMaxSize().shadow(24.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)) {
                                        Cover(t.coverUri, 600.dp, radius = 16.dp, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(lyricsOpen, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                        Row { Cover(track.coverUri, 52.dp, radius = 8.dp); Spacer(Modifier.width(12.dp)) }
                    }
                    AnimatedContent(track, transitionSpec = {
                        (fadeIn(tween(250, 80)) + slideInVertically(tween(250, 80)) { it / 3 }) togetherWith fadeOut(tween(120))
                    }, contentKey = { it.id }, label = "title", modifier = Modifier.weight(1f)) { t ->
                        Column {
                            Text(t.fullTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2000))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (t.inBase) { UncensoredMark(); Spacer(Modifier.width(6.dp)) }
                                Text(t.artistLine, color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(enabled = t.artists.firstOrNull()?.id?.isNotEmpty() == true) {
                                        onClose(); nav.navigate("artist/${t.artists.first().id}")
                                    })
                            }
                        }
                    }
                    AnimatedVisibility(wave, enter = fadeIn() + scaleIn(initialScale = 0.5f), exit = fadeOut() + scaleOut(targetScale = 0.5f)) {
                        PressButton(onClick = { app.player.dislike(track) }) { Icon(Icons.Filled.ThumbDown, "Не нравится", modifier = Modifier.size(22.dp)) }
                    }
                    LikeButton(track)
                }
                Spacer(Modifier.height(12.dp))

                // Seek bar: thin, grows under the finger; the thumb sits exactly on the end of the yellow part.
                var seeking by remember { mutableStateOf(false) }
                var seekValue by remember { mutableFloatStateOf(0f) }
                val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                SeekBar(
                    value = if (seeking) seekValue else fraction,
                    onChange = { seeking = true; seekValue = it },
                    onDone = { app.player.seek((seekValue * duration).toLong()); seeking = false },
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(formatDuration(if (seeking) (seekValue * duration).toLong() else position).ifEmpty { "0:00" }, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    Text(formatDuration(duration), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ModeButton(Icons.Filled.Shuffle, if (now.shuffle) "Перемешивание включено" else "Перемешать", now.shuffle) { app.player.toggleShuffle() }
                    PressButton(onClick = { app.player.previous() }, size = 60.dp) { Icon(Icons.Filled.SkipPrevious, "Предыдущий", modifier = Modifier.size(38.dp)) }
                    PlayButton(now.playing, now.buffering) { app.player.toggle() }
                    PressButton(onClick = { app.player.next() }, enabled = now.hasNext, size = 60.dp) { Icon(Icons.Filled.SkipNext, "Следующий", modifier = Modifier.size(38.dp)) }
                    ModeButton(
                        if (now.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        when (now.repeat) { Player.REPEAT_MODE_ONE -> "Повтор трека"; Player.REPEAT_MODE_ALL -> "Повтор списка"; else -> "Повтор выключен" },
                        now.repeat != Player.REPEAT_MODE_OFF,
                    ) { app.player.cycleRepeat() }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionPill(Icons.Filled.Lyrics, "Текст", lyricsOpen, Modifier.weight(1f)) { lyricsOpen = !lyricsOpen }
                    ActionPill(Icons.Filled.QueueMusic, "Очередь", false, Modifier.weight(1f)) { queueOpen = true }
                    DownloadPill(track, downloads.any { it.id == track.id }, Modifier.weight(1f))
                }
            }
        }
    }
    if (queueOpen) QueueSheet { queueOpen = false }
}

/** The player's seek bar, drawn by hand so the thumb is centred on the end of the filled part. */
@Composable
private fun SeekBar(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    var touching by remember { mutableStateOf(false) }
    val thumb by animateDpAsState(if (touching) 18.dp else 12.dp, label = "thumb")
    val line by animateDpAsState(if (touching) 8.dp else 4.dp, label = "track")
    Box(
        Modifier.fillMaxWidth().height(32.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { change(it.coerceIn(0f, 1f)); done(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val pad = 9.dp.toPx()
                    fun at(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
                    val down = awaitFirstDown()
                    touching = true
                    down.consume(); change(at(down.position.x))
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume(); change(at(c.position.x))
                    }
                    touching = false
                    done()
                }
            }
            .drawBehind {
                val pad = 9.dp.toPx(); val w = size.width - 2 * pad; val cy = size.height / 2
                val x = pad + w * value; val th = line.toPx(); val r = thumb.toPx() / 2
                drawLine(Color.White.copy(alpha = 0.18f), Offset(pad, cy), Offset(pad + w, cy), th, StrokeCap.Round)
                drawLine(Accent, Offset(pad, cy), Offset(x, cy), th, StrokeCap.Round)
                drawCircle(Color.Black.copy(alpha = 0.3f), r + 1.dp.toPx(), Offset(x, cy + 1.dp.toPx()))
                drawCircle(Color.White, r, Offset(x, cy))
            },
    )
}

/** A big labelled button under the player controls (icon over label); lights up yellow while its mode is on. */
@Composable
private fun ActionPill(icon: ImageVector, label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    PillBox(label, active, modifier, onClick) { fg -> Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun PillBox(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    val bg by animateColorAsState(if (active) Accent else Color.White.copy(alpha = 0.08f), tween(220), label = "pill-bg")
    val fg by animateColorAsState(if (active) Color.Black else Color.White, tween(220), label = "pill-fg")
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.pressScale(interaction, 0.94f).clip(RoundedCornerShape(18.dp)).background(bg).clickable(interaction, ripple(), onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { icon(fg) }
        Spacer(Modifier.height(4.dp))
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** «Скачать»: shows the download's progress, «Скачано» once it is kept; a tap on that offers to remove it. */
@Composable
private fun DownloadPill(track: Track, downloaded: Boolean, modifier: Modifier = Modifier) {
    val app = App.instance
    val state by app.downloads.state.collectAsState()
    val s = state[track.id]
    var confirm by remember { mutableStateOf(false) }
    val label = when {
        downloaded -> "Скачано"
        s is DownloadState.Running -> "${(s.progress * 100).toInt()}%"
        s is DownloadState.Failed -> "Повторить"
        else -> "Скачать"
    }
    PillBox(label, downloaded, modifier, onClick = {
        when {
            downloaded -> confirm = true
            s is DownloadState.Running -> Unit
            else -> app.downloads.download(track)
        }
    }) { fg ->
        if (s is DownloadState.Running && !downloaded) {
            val p by animateFloatAsState(s.progress, tween(200), label = "dl-progress")
            CircularProgressIndicator(progress = { p }, color = fg, trackColor = fg.copy(alpha = 0.2f), strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
        } else {
            Icon(if (downloaded) Icons.Filled.DownloadDone else Icons.Filled.Download, null, tint = fg, modifier = Modifier.size(24.dp))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Удалить из скачанных?") },
        text = { Text("Трек «${track.title}» перестанет играть без интернета.") },
        confirmButton = { TextButton(onClick = { confirm = false; app.downloads.remove(track.id) }) { Text("Удалить", color = Accent) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена", color = Color.White) } },
        containerColor = Color(0xFF1E1E1E), titleContentColor = Color.White, textContentColor = Color.White.copy(alpha = 0.7f),
    )
}

@Composable
private fun PlayButton(playing: Boolean, buffering: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, Bouncy, label = "play-press")
    Box(contentAlignment = Alignment.Center) {
        if (buffering) CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(84.dp))
        Box(
            Modifier.size(72.dp).graphicsLayer { scaleX = scale; scaleY = scale }.shadow(10.dp, CircleShape, spotColor = Accent)
                .clip(CircleShape).background(Accent).clickable(interaction, ripple(color = Color.Black), onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { PlayPauseIcon(playing, Color.Black, 40.dp) }
    }
}
