package io.github.mag1c3r.ymuc.client.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.WaveSettings
import kotlinx.coroutines.launch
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

/** «Моя волна» on the home screen: tap plays, ⚙ opens the settings. */
@Composable
fun WaveCard() {
    val app = App.instance
    val active by app.player.wave.active.collectAsState()
    val starting by app.player.waveStarting.collectAsState()
    val settings by app.player.wave.settings.collectAsState()
    val mix by app.player.wave.mixBase.collectAsState()
    val now by app.player.state.collectAsState()
    var sheet by remember { mutableStateOf(false) }
    val playing = active && now.playing
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(176.dp)
            .pressScale(interaction, 0.97f)
            .shadow(if (playing) 22.dp else 8.dp, RoundedCornerShape(26.dp), spotColor = Accent)
            .clip(RoundedCornerShape(26.dp)).background(Color(0xFF120F05))
            .clickable(interaction, null) { if (active) app.player.toggle() else app.player.playWave() },
    ) {
        WaveBlobs(playing, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
        Column(Modifier.padding(20.dp).fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Моя волна", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = { sheet = true }) { Icon(Icons.Filled.Tune, "Настроить волну", tint = Color.White) }
            }
            AnimatedContent(if (active) (now.track?.let { "${it.fullTitle} — ${it.artistLine}" } ?: "") else "", label = "wave-sub",
                transitionSpec = { (fadeIn(tween(300)) togetherWith fadeOut(tween(150))) }) { s ->
                Text(s.ifEmpty { label(settings).ifEmpty { "Бесконечный поток под ваш вкус" } }, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(mix, enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                    Text("без цензуры", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.9f)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
                Spacer(Modifier.weight(1f))
                if (playing) EqualizerBars(true, Modifier.size(22.dp).padding(end = 2.dp), color = Color.White)
                Spacer(Modifier.width(10.dp))
                val scale by animateFloatAsState(if (playing) 1.08f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow), label = "wave-btn")
                Box(Modifier.size(56.dp).graphicsLayer { scaleX = scale; scaleY = scale }.shadow(10.dp, CircleShape).clip(CircleShape).background(Color.Black),
                    contentAlignment = Alignment.Center) {
                    if (starting) CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                    else AnimatedContent(playing, transitionSpec = { (scaleIn(initialScale = 0.4f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.4f) + fadeOut()) }, label = "wave-icon") { p ->
                        Icon(if (p) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (p) "Пауза" else "Слушать волну", tint = Accent, modifier = Modifier.size(32.dp))
                    }
                }
            }
        }
    }
    if (sheet) WaveSettingsSheet { sheet = false }
}

private val DIVERSITY = listOf("favorite" to "Любимое", "discover" to "Незнакомое", "popular" to "Популярное", "default" to "Любое")
private val MOOD = listOf("active" to "Бодрое", "fun" to "Весёлое", "calm" to "Спокойное", "sad" to "Грустное", "all" to "Любое")
private val LANGUAGE = listOf("russian" to "Русский", "not-russian" to "Иностранный", "any" to "Любой")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WaveSettingsSheet(onClose: () -> Unit) {
    val app = App.instance
    val wave = app.player.wave
    val settings by wave.settings.collectAsState()
    val mix by wave.mixBase.collectAsState()
    val active by wave.active.collectAsState()
    val scope = rememberCoroutineScope()
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (app.auth.token != null) wave.loadSettings() }
    fun update(s: WaveSettings) {
        changed = true
        scope.launch { runCatching { wave.updateSettings(s) } }
    }
    ModalBottomSheet(onDismissRequest = {
        // New settings take effect at once when the wave is already playing.
        if (changed && active) app.player.playWave()
        onClose()
    }, containerColor = Color(0xFF161616), contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text("Настроить волну", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Яндекс подберёт треки под выбранное", color = Muted, fontSize = 13.sp)
            Group("Характер", DIVERSITY, settings.diversity) { update(settings.copy(diversity = it)) }
            Group("Настроение", MOOD, settings.mood) { update(settings.copy(mood = it)) }
            Group("Язык", LANGUAGE, settings.language) { update(settings.copy(language = it)) }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1F1F1F)).clickable { changed = true; wave.setMixBase(!mix) }
                .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Без цензуры", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Подмешивать треки, которые Яндекс заблокировал: из базы мода, по артистам из волны", color = Muted, fontSize = 13.sp)
                }
                Switch(mix, onCheckedChange = { changed = true; wave.setMixBase(it) }, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Accent))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Spacer(Modifier.height(16.dp))
    Text(title, color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, name) -> Chip(name, id == selected) { onSelect(id) } }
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
