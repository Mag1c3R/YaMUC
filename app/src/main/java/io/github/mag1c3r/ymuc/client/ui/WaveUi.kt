package io.github.mag1c3r.ymuc.client.ui

import kotlinx.coroutines.flow.drop
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.composed
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.WaveSettings
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import kotlin.math.cos
import kotlin.math.sin

/** Living colour blobs; they drift faster while the wave plays. */
@Composable
private fun WaveBlobs(playing: Boolean, modifier: Modifier) {
    var phase by remember { mutableFloatStateOf(0f) }
    val speed by animateFloatAsState(if (playing) 1f else 0.22f, tween(900), label = "blob-speed")
    val pulse by animateFloatAsState(if (playing) 1f else 0f, tween(700), label = "blob-pulse")
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { n -> if (last != 0L) phase += (n - last) / 1e9f * speed; last = n }
    }
    Canvas(modifier) {
        val w = size.width; val h = size.height
        fun blob(color: Color, cx: Float, cy: Float, r: Float) =
            drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset(cx, cy), radius = r), radius = r, center = Offset(cx, cy))
        val beat = 1f + pulse * 0.08f * sin(phase * 7f)
        blob(Color(0xFFFFD60A), w * (0.25f + 0.18f * sin(phase * 0.9f)), h * (0.45f + 0.25f * cos(phase * 1.3f)), h * 0.95f * beat)
        blob(Color(0xFFFF6A00).copy(alpha = 0.85f), w * (0.7f + 0.2f * cos(phase * 0.7f)), h * (0.35f + 0.3f * sin(phase * 1.1f)), h * 0.8f)
        blob(Color(0xFFB4207A).copy(alpha = 0.75f), w * (0.55f + 0.25f * sin(phase * 0.5f + 1f)), h * (0.9f + 0.2f * cos(phase * 0.8f)), h * 0.9f * (2f - beat))
    }
}

private fun label(s: WaveSettings): String = listOfNotNull(
    DIVERSITY.firstOrNull { it.first == s.diversity && it.first != "default" }?.second,
    MOOD.firstOrNull { it.first == s.mood && it.first != "all" }?.second,
    LANGUAGE.firstOrNull { it.first == s.language && it.first != "any" }?.second,
).joinToString(" · ")

/**
 * «Моя волна» as its own tab: the moving colours fill the top of the screen, the bars of the tab's icon dance while
 * the wave plays, and the wave's settings sit right under the button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaveScreen(nav: androidx.navigation.NavController) {
    val app = App.instance
    val view = androidx.compose.ui.platform.LocalView.current
    val wave = app.player.wave
    val active by wave.active.collectAsState()
    val starting by app.player.waveStarting.collectAsState()
    val settings by wave.settings.collectAsState()
    val mix by wave.mixBase.collectAsState()
    val now by app.player.state.collectAsState()
    val account by app.auth.account.collectAsState()
    val playing = active && now.playing
    val scope = rememberCoroutineScope()
    var restart by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(account) { if (app.auth.token != null) runCatching { wave.loadSettings() } }
    // A playing wave picks up new settings by starting over, once the taps stop.
    fun changed() {
        if (!active) return
        restart?.cancel()
        restart = scope.launch { kotlinx.coroutines.delay(900); app.player.playWave() }
    }
    fun update(s: WaveSettings) { scope.launch { runCatching { wave.updateSettings(s) } }; changed() }
    val topInset = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    // The screen reaches up under the status bar (undoing the scaffold's top padding), so the colours fill the top.
    val topPx = with(androidx.compose.ui.platform.LocalDensity.current) { topInset.roundToPx() }
    Column(Modifier.layout { m, c ->
            val p = m.measure(c.copy(minHeight = c.minHeight + topPx, maxHeight = if (c.hasBoundedHeight) c.maxHeight + topPx else c.maxHeight))
            layout(p.width, p.height - topPx) { p.place(0, -topPx) }
        }.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp + LocalBarInset.current)) {
        Box(Modifier.fillMaxWidth().height(470.dp + topInset).clipToBounds()) {
            WaveBlobs(playing, Modifier.fillMaxSize().background(Color(0xFF1A1405)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xFF0E0E0E))))
            IconButton(onClick = { Haptics.tap(view); nav.navigate("settings") }, modifier = Modifier.align(Alignment.TopEnd).padding(top = topInset + 8.dp, end = 4.dp)) {
                Icon(Icons.Filled.Settings, "Настройки", tint = Color.White)
            }
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WaveBars(playing, Modifier.height(64.dp).width(96.dp))
                Spacer(Modifier.height(12.dp))
                Text("Моя волна", fontSize = 42.sp, fontWeight = FontWeight.Black, color = Color.White)
                AnimatedContent(if (active) (now.track?.let { "${it.artistLine} — ${it.fullTitle}" } ?: "") else "", label = "wave-sub",
                    transitionSpec = { (fadeIn(tween(300)) togetherWith fadeOut(tween(150))) }) { s ->
                    Text(s.ifEmpty { label(settings).ifEmpty { "Бесконечный поток под ваш вкус" } }, color = Color.White.copy(alpha = 0.85f),
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 32.dp))
                }
                Spacer(Modifier.height(18.dp))
                val scale by animateFloatAsState(if (playing) 1.06f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow), label = "wave-btn")
                // The button pulses a little on each beat of the track.
                val beat by rememberBeat(if (active) now.track?.id else null, playing)
                val interaction = remember { MutableInteractionSource() }
                Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(78.dp).graphicsLayer { val b = 1f + 0.035f * beat; scaleX = scale * b; scaleY = scale * b }.pressScale(interaction, 0.9f)
                    .shadow(if (playing) 24.dp else 10.dp, CircleShape, spotColor = Accent, ambientColor = Accent).clip(CircleShape).background(Accent)
                    .clickable(interaction, null) { Haptics.play(view); when { active -> app.player.toggle(); account != null -> app.player.playWave(); else -> nav.navigate("login") } },
                    contentAlignment = Alignment.Center) {
                    if (starting) CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(32.dp))
                    else AnimatedContent(playing, transitionSpec = { (scaleIn(initialScale = 0.4f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.4f) + fadeOut()) }, label = "wave-icon") { p ->
                        Icon(if (p) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (p) "Пауза" else "Слушать волну", tint = Color.Black, modifier = Modifier.size(40.dp))
                    }
                }
                }
                AnimatedVisibility(mix, enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                    Text("без цензуры", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
        Column {
            if (account == null) { LoginCard(nav); Spacer(Modifier.height(8.dp)) }
            Column {
                Text("Настроить волну", fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
                Group("Характер", DIVERSITY, settings.diversity) { update(settings.copy(diversity = it)) }
                Group("Настроение", MOOD, settings.mood) { update(settings.copy(mood = it)) }
                Group("Язык", LANGUAGE, settings.language) { update(settings.copy(language = it)) }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1F1F1F)).clickable { Haptics.tap(view); wave.setMixBase(!mix); changed() }
                    .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Без цензуры", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Подмешивать треки, которые Яндекс заблокировал: из базы мода, по артистам из волны", color = Muted, fontSize = 13.sp)
                    }
                    Switch(mix, onCheckedChange = { wave.setMixBase(it); changed() }, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Accent))
                }
            }
        }
    }
}

/** The five bars of the tab's icon, dancing while the wave plays. */
@Composable
private fun WaveBars(playing: Boolean, modifier: Modifier) {
    var t by remember { mutableFloatStateOf(0f) }
    val motion by animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 300f), label = "bars-motion")
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { n -> if (last != 0L) t += (n - last) / 1e9f; last = n }
    }
    val rest = floatArrayOf(0.27f, 0.65f, 1f, 0.57f, 0.22f)
    Canvas(modifier.semantics { invisibleToUser() }) {
        val h = size.height; val bw = h * 0.15f; val gap = h * 0.09f
        val total = bw * 5 + gap * 4
        var x = (size.width - total) / 2
        for (i in 0 until 5) {
            val live = 0.3f + 0.7f * kotlin.math.abs(sin(t * (2.1f + i * 0.37f) + i * 1.3f))
            val k = rest[i] + (live - rest[i]) * motion
            val bh = maxOf(bw, h * k)
            drawRoundRect(Accent, Offset(x, (h - bh) / 2), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(bw / 2))
            x += bw + gap
        }
    }
}

// «Любое» first: it is the default, so the chosen chip shows before the line is scrolled.
private val DIVERSITY = listOf("default" to "Любое", "favorite" to "Любимое", "discover" to "Незнакомое", "popular" to "Популярное")
private val MOOD = listOf("all" to "Любое", "active" to "Бодрое", "fun" to "Весёлое", "calm" to "Спокойное", "sad" to "Грустное")
private val LANGUAGE = listOf("any" to "Любой", "russian" to "Русский", "not-russian" to "Иностранный")

/**
 * One setting as a carousel: the chosen option is a big yellow capsule in the middle, its neighbours peek in at the
 * sides. A swipe (or a tap on a neighbour) moves to an option and chooses it once the row settles.
 */
@Composable
private fun Group(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Spacer(Modifier.height(16.dp))
    Text(title, color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
    Spacer(Modifier.height(6.dp))
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = index) { options.size }
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = rememberCoroutineScope()
    val choose by androidx.compose.runtime.rememberUpdatedState(onSelect)
    val chosen by androidx.compose.runtime.rememberUpdatedState(selected)
    // The settings came from Yandex (or changed elsewhere): the row follows.
    LaunchedEffect(index) { if (!pager.isScrollInProgress && pager.settledPage != index) pager.animateScrollToPage(index) }
    // A tick for every option that passes the middle while the row moves (a swipe or a tap on a neighbour), as on
    // iOS; the option it stops on is chosen.
    LaunchedEffect(pager) {
        androidx.compose.runtime.snapshotFlow { pager.currentPage }.drop(1).collect { Haptics.select(view) }
    }
    LaunchedEffect(pager) {
        androidx.compose.runtime.snapshotFlow { pager.settledPage }.collect { page ->
            val id = options[page].first
            if (id != chosen) choose(id)
        }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val page = 176.dp
        androidx.compose.foundation.pager.HorizontalPager(
            pager, Modifier.fillMaxWidth().height(88.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = (maxWidth - page) / 2),
            pageSize = androidx.compose.foundation.pager.PageSize.Fixed(page), pageSpacing = 10.dp,
            beyondViewportPageCount = 2,
        ) { i ->
            // 1 for the option in the middle, down to 0 one page away.
            val near = { (1f - kotlin.math.abs((pager.currentPage - i) + pager.currentPageOffsetFraction)).coerceIn(0f, 1f) }
            val interaction = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.fillMaxWidth().height(54.dp)
                        .graphicsLayer {
                            val k = near(); val z = 0.84f + 0.16f * k; scaleX = z; scaleY = z
                            // A soft yellow glow under the chosen capsule.
                            shape = CircleShape; clip = true
                            shadowElevation = 20.dp.toPx() * k; spotShadowColor = Accent; ambientShadowColor = Accent
                        }
                        .drawBehind {
                            val k = near()
                            drawRect(androidx.compose.ui.graphics.lerp(Color(0xFF1C1C1C), Accent, k))
                            if (k < 1f) drawRoundRect(Color.White.copy(alpha = 0.06f * (1f - k)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                        }
                        .clip(CircleShape)
                        .clickable(interaction, null) { scope.launch { pager.animateScrollToPage(i) } }
                        .semantics { role = androidx.compose.ui.semantics.Role.RadioButton; this.selected = options[i].first == selected },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(options[i].second, fontSize = 18.sp, maxLines = 1,
                        fontWeight = if (i == pager.currentPage) FontWeight.Bold else FontWeight.Medium,
                        color = androidx.compose.ui.graphics.lerp(Color.White.copy(alpha = 0.45f), Color.Black, near()))
                }
            }
        }
    }
    // Dots: which option of how many.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        options.indices.forEach { i ->
            val on = i == pager.currentPage
            val c by animateColorAsState(if (on) Accent else Color.White.copy(alpha = 0.18f), tween(200), label = "dot")
            Box(Modifier.padding(horizontal = 4.dp).size(7.dp).clip(CircleShape).background(c))
        }
    }
}

/** A choice chip that fills with yellow and pops when chosen. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Accent else Color(0xFF262626), tween(220), label = "chip-bg")
    val fg by animateColorAsState(if (selected) Color.Black else Color.White, tween(220), label = "chip-fg")
    val scale by animateFloatAsState(if (selected) 1.05f else 1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium), label = "chip-scale")
    val interaction = remember { MutableInteractionSource() }
    Text(text, color = fg, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.pressScale(interaction, 0.92f)
            .clip(CircleShape).background(bg).clickable(interaction, null, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}
