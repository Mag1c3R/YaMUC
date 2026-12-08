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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.outlined.ArrowCircleDown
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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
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
private fun rememberCoverTint(uri: String?, slow: Boolean = false): Color {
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
    return animateColorAsState(color, tween(if (slow) 1400 else 450), label = "tint").value
}

/** An icon button that shrinks a little under the finger and springs back. */
@Composable
private fun PressButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = 48.dp, strong: Boolean = false, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val view = androidx.compose.ui.platform.LocalView.current
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.82f else 1f, Bouncy, label = "press")
    Box(
        modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.35f }
            .clip(CircleShape).clickable(interaction, ripple(bounded = false), enabled = enabled) { if (strong) Haptics.play(view) else Haptics.tap(view); onClick() },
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
               compact: Boolean = false, radius: androidx.compose.ui.unit.Dp = 22.dp,
               // The full player's card shows its own copy of the row while it grows out of here and lands back.
               hideContent: Boolean = false, hideCover: Boolean = false) {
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
        Column(modifier.fillMaxWidth().onGloballyPositioned { onBounds(it.boundsInRoot()) }.clip(RoundedCornerShape(radius)).clickable(onClick = onOpen)
                .graphicsLayer { alpha = if (hideContent) 0f else 1f },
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
                                modifier = Modifier.onGloballyPositioned { if (t.id == track.id) onCoverBounds(it.boundsInRoot()) }
                                    .graphicsLayer { alpha = if (hideCover) 0f else 1f })
                            Spacer(Modifier.width(10.dp))
                            // The capsule's height is fixed: with large system fonts the two lines grow at most by a fifth and
                            // sit tight, so the artist line is not cut off at the bottom.
                            val d = androidx.compose.ui.platform.LocalDensity.current
                            androidx.compose.runtime.CompositionLocalProvider(
                                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceAtMost(1.2f))) {
                                Column {
                                    Text(t.fullTitle, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 18.sp, color = Color.White)
                                    // Light enough to read on the glass, whatever scrolls under it.
                                    Text(t.artistLine, color = Color(0xFFD0D0D0), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 16.sp)
                                }
                            }
                        }
                    }
                }
                if (!compact) LikeButton(track, iconSize = 22.dp)
                Box(contentAlignment = Alignment.Center) {
                    if (rememberSlowBuffering(now.buffering)) CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
                    PressButton(onClick = { app.player.toggle() }, strong = true) { PlayPauseIcon(now.playing, Color.White, 28.dp) }
                }
                if (!compact) PressButton(onClick = { app.player.next() }, enabled = now.hasNext) { Icon(PlayerIcons.Forward, "Следующий", tint = Color.White, modifier = Modifier.size(26.dp)) }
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
    val view = androidx.compose.ui.platform.LocalView.current
    val app = App.instance
    val now by app.player.state.collectAsState()
    val downloads by app.downloads.tracks.collectAsState()
    val playingTrack = now.track ?: run { onClose(); return }
    val (playingPosition, playingDuration) = rememberProgress()
    val anyMix by app.transitions.mix.collectAsState()
    // A crossfade is shown like any change of track: only an automix has its own picture.
    val mix = anyMix?.takeIf { it.kind == io.github.mag1c3r.ymuc.client.player.Transition.AUTOMIX }
    val mixing = mix?.phase == io.github.mag1c3r.ymuc.client.player.Mix.Phase.MIXING
    // From the swap on, the screen shows the next track: its cover, title and place in it.
    val nextShown = mix?.takeIf { mixing && it.swapped }
    val track = nextShown?.next ?: playingTrack
    val position = nextShown?.nextPositionMs ?: playingPosition
    val duration = nextShown?.nextDurationMs ?: playingDuration
    // «Далее» shows up only for an automix, 20 seconds before it starts, and goes away once the mix is over.
    val upNext = mix?.takeIf { m ->
        mixing || (m.phase == io.github.mag1c3r.ymuc.client.player.Mix.Phase.READY && m.startMs - playingPosition <= 20_000)
    }
    val tint = rememberCoverTint(track.coverUri, slow = nextShown != null)
    // The playing track's beats: the cover and the play button pulse on them together.
    val beat by rememberBeat(playingTrack.id, now.playing)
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
                // The whole screen takes the cover's colour, and goes over to the next cover's smoothly.
                .background(Brush.verticalGradient(listOf(tint, lerp(tint, Color(0xFF0E0E0E), 0.55f))))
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
                            // On pause the cover steps back the way Apple Music's does: quickly, without a bounce; on play
                            // it springs out again past its size and settles.
                            val coverOn = now.playing || now.buffering
                            val coverScale by animateFloatAsState(
                                if (coverOn) 1f else 0.76f,
                                if (coverOn) spring(dampingRatio = 0.5f, stiffness = 260f) else spring(dampingRatio = 0.92f, stiffness = 520f),
                                label = "cover-scale",
                            )
                            val coverShadow by animateDpAsState(if (coverOn) 24.dp else 12.dp, tween(300), label = "cover-shadow")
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
                                        val b = 1f + 0.01f * beat
                                        scaleX = coverScale * b; scaleY = coverScale * b
                                        translationX = coverX
                                        rotationZ = coverX / coverWidth * 6f
                                        alpha = if (hideCover) 0f else 1f
                                    }
                                    .onGloballyPositioned { c -> root[0]?.takeIf { it.isAttached }?.let { onCoverFrame(it.localBoundingBoxOf(c)) } }
                                    .shadow(coverShadow, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
                                    // The covers are added up in a layer of their own, over black: both at full strength
                                    // give the cover alone.
                                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                    .background(Color.Black),
                            ) {
                                // A new cover comes in the way Apple Music's does: it is added onto the old one, so its
                                // bright parts show first through the old one's dark ones, and only then does the old one go.
                                AnimatedContent(track, transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                                    contentKey = { it.id }, label = "cover", modifier = Modifier.fillMaxSize()) { t ->
                                    val strength by transition.animateFloat(transitionSpec = {
                                        if (targetState == EnterExitState.Visible) tween(if (mixing) 1100 else 120, easing = FastOutSlowInEasing)
                                        else tween(if (mixing) 1000 else 150, if (mixing) 700 else 50, FastOutSlowInEasing)
                                    }, label = "cover-strength") { if (it == EnterExitState.Visible) 1f else 0f }
                                    Box(Modifier.fillMaxSize().drawWithContent {
                                        drawIntoCanvas { c ->
                                            c.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size),
                                                androidx.compose.ui.graphics.Paint().apply { blendMode = BlendMode.Plus; alpha = strength })
                                            drawContent()
                                            c.restore()
                                        }
                                    }) {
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
                        if (nextShown != null) fadeIn(tween(700, 200)) togetherWith fadeOut(tween(500))
                        else (fadeIn(tween(250, 80)) + slideInVertically(tween(250, 80)) { it / 3 }) togetherWith fadeOut(tween(120))
                    }, contentKey = { it.id }, label = "title", modifier = Modifier.weight(1f)) { t ->
                        Column {
                            Text(t.fullTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2000))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (t.inBase) { UncensoredMark(); Spacer(Modifier.width(6.dp)) }
                                Text(t.artistLine, color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(enabled = t.artists.firstOrNull()?.id?.isNotEmpty() == true) {
                                        Haptics.tap(view); onClose(); nav.navigate("artist/${t.artists.first().id}")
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

                // Seek bar: a thin line without a knob that swells under the finger (see [SeekBar]).
                var seeking by remember { mutableStateOf(false) }
                var seekValue by remember { mutableFloatStateOf(0f) }
                val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                // While the tracks are being mixed the transition's name shows under the bar, between the times.
                val badge = mix?.takeIf { mixing }?.let { if (it.kind == io.github.mag1c3r.ymuc.client.player.Transition.AUTOMIX) "Автомикс" else "Кроссфейд" }
                SeekBar(
                    value = if (seeking) seekValue else fraction,
                    badge = badge,
                    elapsed = formatDuration(if (seeking) (seekValue * duration).toLong() else position).ifEmpty { "0:00" },
                    total = formatDuration(duration),
                    onChange = { seeking = true; seekValue = it },
                    // During a mix a seek calls it off: in the track the screen shows (the next one after the swap).
                    onDone = {
                        if (seeking) {
                            val ms = (seekValue * duration).toLong()
                            val inMix = app.transitions.seekInMix
                            if (mixing && inMix != null) inMix(ms, nextShown != null) else app.player.seek(ms)
                        }
                        seeking = false
                    },
                )
                Spacer(Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ModeButton(PlayerIcons.Shuffle, if (now.shuffle) "Перемешивание включено" else "Перемешать", now.shuffle) { app.player.toggleShuffle() }
                    PressButton(onClick = { app.player.previous() }, size = 60.dp) { Icon(PlayerIcons.Backward, "Предыдущий", modifier = Modifier.size(44.dp)) }
                    PlayButton(now.playing, now.buffering, beat = { beat }) { app.player.toggle() }
                    PressButton(onClick = { app.player.next() }, enabled = now.hasNext, size = 60.dp) { Icon(PlayerIcons.Forward, "Следующий", modifier = Modifier.size(44.dp)) }
                    ModeButton(
                        if (now.repeat == Player.REPEAT_MODE_ONE) PlayerIcons.RepeatOne else PlayerIcons.Repeat,
                        when (now.repeat) { Player.REPEAT_MODE_ONE -> "Повтор трека"; Player.REPEAT_MODE_ALL -> "Повтор списка"; else -> "Повтор выключен" },
                        now.repeat != Player.REPEAT_MODE_OFF,
                    ) { app.player.cycleRepeat() }
                }
                Spacer(Modifier.height(8.dp))
                // The buttons sit at the bottom; when «Далее» comes up under them it lifts them, and they drop back
                // after the mix. The space is kept for it, so nothing above moves.
                Box(Modifier.fillMaxWidth().heightIn(min = 118.dp), contentAlignment = Alignment.BottomCenter) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ActionPill(PlayerIcons.QuoteBubble, "Текст", lyricsOpen, Modifier.weight(1f)) { lyricsOpen = !lyricsOpen }
                            ActionPill(Icons.AutoMirrored.Filled.FormatListBulleted, "Очередь", false, Modifier.weight(1f)) { queueOpen = true }
                            DownloadPill(track, downloads.any { it.id == track.id }, Modifier.weight(1f))
                        }
                        AnimatedVisibility(upNext != null, enter = expandVertically(tween(450)) + fadeIn(tween(450, 150)), exit = fadeOut(tween(250)) + shrinkVertically(tween(450, 150))) {
                            var last by remember { mutableStateOf(upNext) }
                            if (upNext != null) last = upNext
                            last?.let { UpNextCard(it, playingPosition) { queueOpen = true } }
                        }
                    }
                }
            }
        }
    }
    if (queueOpen) QueueSheet { queueOpen = false }
}

/**
 * The player's seek bar, the way Apple Music's goes (and the iOS app's): a thin line without a knob; under the
 * finger it swells (taller, out to the edges), and its times brighten and step down with it.
 */
@Composable
private fun SeekBar(
    value: Float, badge: String? = null, elapsed: String, total: String,
    onChange: (Float) -> Unit, onDone: () -> Unit,
) {
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    var touching by remember { mutableStateOf(false) }
    val springy = spring<Dp>(dampingRatio = 0.72f, stiffness = 380f)
    // The spring overshoots its target: the sizes are kept from going below zero (a negative padding crashes).
    val lineA by animateDpAsState(if (touching) 16.dp else 7.dp, springy, label = "seek-line")
    val padA by animateDpAsState(if (touching) 0.dp else 9.dp, springy, label = "seek-pad")
    val dropA by animateDpAsState(if (touching) 3.dp else 0.dp, springy, label = "seek-drop")
    val line = lineA.coerceAtLeast(1.dp); val pad = padA.coerceAtLeast(0.dp); val drop = dropA.coerceAtLeast(0.dp)
    val current by androidx.compose.runtime.rememberUpdatedState(value)
    val rest by animateColorAsState(if (touching) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.16f), tween(250), label = "seek-rest")
    val played by animateColorAsState(if (touching) Accent else Accent.copy(alpha = 0.88f), tween(250), label = "seek-played")
    val times by animateColorAsState(if (touching) Color.White else Color.White.copy(alpha = 0.6f), tween(250), label = "seek-times")
    // While tracks are being mixed the line glows, breathing.
    val glowOn by animateFloatAsState(if (badge != null) 1f else 0f, tween(500), label = "seek-glow")
    val breath by rememberInfiniteTransition(label = "seek-breath").animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "seek-breath-a")
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(22.dp)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                    setProgress { change(it.coerceIn(0f, 1f)); done(); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        // The bar is dragged, not pointed at: it moves from where it was by as much as the finger
                        // moves (the whole width is the whole track); a touch alone seeks nowhere.
                        val down = awaitFirstDown()
                        val from = current; val x0 = down.position.x
                        touching = true
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        down.consume()
                        var moved = false
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            c.consume()
                            val dx = c.position.x - x0
                            if (!moved && kotlin.math.abs(dx) < viewConfiguration.touchSlop / 2) continue
                            moved = true
                            change((from + dx / size.width).coerceIn(0f, 1f))
                        }
                        touching = false
                        done()
                    }
                }
                .drawBehind {
                    val p = pad.toPx(); val w = size.width - 2 * p; val th = line.toPx(); val top = size.height / 2 - th / 2
                    val x = p + w * value
                    if (glowOn > 0f) drawIntoCanvas { c ->
                        val paint = android.graphics.Paint().apply {
                            isAntiAlias = true
                            color = Accent.copy(alpha = glowOn * breath).toArgb()
                            maskFilter = android.graphics.BlurMaskFilter(7.dp.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        c.nativeCanvas.drawRoundRect(p, top, maxOf(x, p + th), top + th, th / 2, th / 2, paint)
                    }
                    // The played part ends square; the line's own ends are round.
                    val shape = androidx.compose.ui.graphics.Path().apply {
                        addRoundRect(androidx.compose.ui.geometry.RoundRect(p, top, p + w, top + th, androidx.compose.ui.geometry.CornerRadius(th / 2)))
                    }
                    clipPath(shape) {
                        drawRect(rest, Offset(p, top), androidx.compose.ui.geometry.Size(w, th))
                        drawRect(played, Offset(p, top), androidx.compose.ui.geometry.Size(x - p, th))
                    }
                },
        )
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = pad).offset(y = drop)) {
            val weight = if (touching) FontWeight.SemiBold else FontWeight.Normal
            Text(elapsed, color = times, fontSize = 12.sp, fontWeight = weight, modifier = Modifier.align(Alignment.CenterStart))
            Text(total, color = times, fontSize = 12.sp, fontWeight = weight, modifier = Modifier.align(Alignment.CenterEnd))
            // While tracks are being mixed: the transition's name, in the middle.
            var lastBadge by remember { mutableStateOf(badge) }
            if (badge != null) lastBadge = badge
            androidx.compose.animation.AnimatedVisibility(badge != null, Modifier.align(Alignment.Center),
                enter = fadeIn(tween(500)) + scaleIn(tween(500), initialScale = 0.85f), exit = fadeOut(tween(500)) + scaleOut(tween(500), targetScale = 0.85f)) {
                ShimmerText(lastBadge ?: "")
            }
        }
    }
}

/**
 * The transition's name under the bar: dim, with a brightness running through it letter by letter, left to right,
 * again and again (like Apple Music's «Микширование»; the iOS app's is the same).
 */
@Composable
private fun ShimmerText(text: String) {
    val phase by rememberInfiniteTransition(label = "shimmer").animateFloat(
        -0.5f, 1.5f, infiniteRepeatable(tween(2200, easing = androidx.compose.animation.core.LinearEasing)), label = "shimmer-phase",
    )
    var width by remember { mutableFloatStateOf(1f) }
    val dim = Accent.copy(alpha = 0.35f)
    val brush = Brush.horizontalGradient(listOf(dim, Accent, Accent, dim), (phase - 0.55f) * width, (phase + 0.55f) * width)
    Text(
        text,
        style = androidx.compose.ui.text.TextStyle(brush = brush, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        modifier = Modifier.onSizeChanged { width = it.width.toFloat() },
    )
}

/** A big labelled button under the player controls (icon over label); lights up yellow while its mode is on. */
@Composable
private fun ActionPill(icon: ImageVector, label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    PillBox(label, active, modifier, onClick) { fg -> Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun PillBox(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    // Just the icon, as asked: no caption, no plate. Turned on, it is yellow.
    val fg by animateColorAsState(if (active) Accent else Color.White, tween(220), label = "pill-fg")
    val interaction = remember { MutableInteractionSource() }
    val view = androidx.compose.ui.platform.LocalView.current
    Box(
        modifier.height(44.dp).pressScale(interaction, 0.88f)
            .clickable(interaction, ripple(bounded = false, radius = 24.dp)) { Haptics.tap(view); onClick() }
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { icon(fg) } }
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
            Icon(if (downloaded) Icons.Filled.CheckCircle else Icons.Outlined.ArrowCircleDown, null, tint = fg, modifier = Modifier.size(26.dp))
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

/**
 * True only once the player has been loading for a while without a break. A seek inside what is already loaded
 * buffers for a few milliseconds, and the spinner flashed round the button on every one; a real wait still shows it.
 */
@Composable
private fun rememberSlowBuffering(buffering: Boolean): Boolean {
    var slow by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(buffering) {
        slow = false
        if (buffering) { kotlinx.coroutines.delay(650); slow = true }
    }
    return slow && buffering
}

@Composable
private fun PlayButton(playing: Boolean, buffering: Boolean, beat: () -> Float = { 0f }, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, Bouncy, label = "play-press")
    val view = androidx.compose.ui.platform.LocalView.current
    // A fixed size: the spinner appears around the button without moving anything.
    Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
        if (rememberSlowBuffering(buffering)) CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(84.dp))
        Box(
            // It pulses a little on each beat, together with the cover.
            Modifier.size(72.dp).graphicsLayer { val b = 1f + 0.03f * beat(); scaleX = scale * b; scaleY = scale * b }
                .clip(CircleShape).background(Accent).clickable(interaction, ripple(color = Color.Black)) { Haptics.play(view); onClick() },
            contentAlignment = Alignment.Center,
        ) { PlayPauseIcon(playing, Color.Black, 40.dp) }
    }
}

/** The deeper yellow the mix line starts from, toward the app's own. */
private val MixGold = Color(0xFFFF9F0A)

/** «Далее»: what plays next and how the transition into it is going. */
@Composable
private fun UpNextCard(mix: io.github.mag1c3r.ymuc.client.player.Mix, position: Long, onClick: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    val status = when (mix.phase) {
        io.github.mag1c3r.ymuc.client.player.Mix.Phase.PREPARING -> "Далее · YaMUC готовит переход"
        io.github.mag1c3r.ymuc.client.player.Mix.Phase.READY -> {
            val left = ((mix.startMs - position).coerceAtLeast(0) + 999) / 1000
            "Далее · переход через ${left / 60}:${(left % 60).toString().padStart(2, '0')}"
        }
        io.github.mag1c3r.ymuc.client.player.Mix.Phase.MIXING ->
            (if (mix.ramping) "Сводим темп · " else "Смешиваем · ") + mix.label.ifEmpty { "Бас-свап эквалайзером" }
    }
    val progress by animateFloatAsState(if (mix.phase == io.github.mag1c3r.ymuc.client.player.Mix.Phase.MIXING) mix.progress else 0f, tween(120), label = "mix-line")
    Box(
        Modifier.padding(top = 4.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.08f)).clickable { Haptics.tap(view); onClick() }
            .drawBehind {
                if (progress > 0f) {
                    val h = 2.dp.toPx()
                    drawRect(Brush.horizontalGradient(listOf(MixGold, Accent), 0f, size.width), Offset(0f, size.height - h),
                        androidx.compose.ui.geometry.Size(size.width * progress, h))
                }
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(mix.next.coverUri, 40.dp, radius = 8.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                AnimatedContent(status.substringBefore(" через"), transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "mix-status") { _ ->
                    Text(status, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(mix.next.fullTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.GraphicEq, null, tint = if (mix.phase == io.github.mag1c3r.ymuc.client.player.Mix.Phase.MIXING) Accent else Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp))
        }
    }
}
