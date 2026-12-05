package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import io.github.mag1c3r.ymuc.client.App
import io.github.mag1c3r.ymuc.client.data.EqualizerSettings
import kotlin.math.roundToInt

private fun hz(f: Int) = if (f >= 1000) "%s кГц".format(if (f % 1000 == 0) (f / 1000).toString() else "%.1f".format(f / 1000f)) else "$f Гц"

/** Toggle, a live curve, presets and five band sliders. Off by default. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerPanel(modifier: Modifier = Modifier) {
    val eq = App.instance.equalizer
    val state by eq.state.collectAsState()
    val available by eq.available.collectAsState()
    val on by animateFloatAsState(if (state.enabled) 1f else 0.35f, tween(300), label = "eq-on")
    Column(modifier) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1F1F1F)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Эквалайзер", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(if (available == false) "Недоступен на этом телефоне" else if (state.enabled) EqualizerSettings.PRESETS.firstOrNull { it.id == state.preset }?.title ?: "Свой" else "Выключен — звук как в оригинале",
                    color = Muted, fontSize = 13.sp)
            }
            Switch(state.enabled, onCheckedChange = eq::setEnabled, enabled = available != false,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Accent))
        }
        Spacer(Modifier.height(14.dp))
        Curve(state.gains, Modifier.fillMaxWidth().height(110.dp).graphicsLayer { alpha = on })
        Spacer(Modifier.height(14.dp))
        Text("Пресеты", color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.graphicsLayer { alpha = on }) {
            EqualizerSettings.PRESETS.forEach { p -> Chip(p.title, state.enabled && p.id == state.preset) { if (!state.enabled) eq.setEnabled(true); eq.choose(p) } }
            Chip("Свой", state.enabled && state.preset == "custom") { if (!state.enabled) eq.setEnabled(true) }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().height(220.dp).graphicsLayer { alpha = on }, horizontalArrangement = Arrangement.SpaceBetween) {
            EqualizerSettings.FREQS.forEachIndexed { i, f ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val g = state.gains[i]
                    Text((if (g > 0) "+" else "") + g.roundToInt() + " дБ", fontSize = 12.sp, color = if (g != 0f) Accent else Muted)
                    Spacer(Modifier.height(6.dp))
                    GainSlider(g, Modifier.weight(1f)) { if (!state.enabled) eq.setEnabled(true); eq.setGain(i, it) }
                    Spacer(Modifier.height(6.dp))
                    Text(hz(f), fontSize = 11.sp, color = Muted)
                }
            }
        }
    }
}

/** The curve through the five bands, smoothly animated between presets. */
@Composable
private fun Curve(gains: List<Float>, modifier: Modifier) {
    val animated = gains.mapIndexed { i, g -> animateFloatAsState(g, spring(dampingRatio = 0.7f, stiffness = 120f), label = "curve$i").value }
    Canvas(modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF181818))) {
        val w = size.width; val h = size.height
        val pts = animated.mapIndexed { i, g -> Offset(w * (0.08f + 0.84f * i / (animated.size - 1)), h / 2 - g / EqualizerSettings.MAX_DB * h * 0.42f) }
        drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, h / 2), Offset(w, h / 2), 1.dp.toPx())
        val path = Path().apply {
            moveTo(0f, pts.first().y); lineTo(pts.first().x, pts.first().y)
            for (i in 1 until pts.size) {
                val a = pts[i - 1]; val b = pts[i]; val mx = (a.x + b.x) / 2
                cubicTo(mx, a.y, mx, b.y, b.x, b.y)
            }
            lineTo(w, pts.last().y)
        }
        val fill = Path().apply { addPath(path); lineTo(w, h); lineTo(0f, h); close() }
        drawPath(fill, Brush.verticalGradient(listOf(Accent.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(path, Accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        pts.forEach { drawCircle(Color.Black, 5.dp.toPx(), it); drawCircle(Accent, 3.5.dp.toPx(), it) }
    }
}

/** A vertical slider for one band: drag or tap; the knob springs to the value. */
@Composable
private fun GainSlider(value: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    val shown by animateFloatAsState(value, spring(dampingRatio = 0.8f, stiffness = 600f), label = "gain")
    Box(modifier.width(44.dp)
        .pointerInput(Unit) {
            fun valueAt(y: Float) = ((0.5f - y / size.height) * 2 * EqualizerSettings.MAX_DB).coerceIn(-EqualizerSettings.MAX_DB, EqualizerSettings.MAX_DB)
            detectTapGestures { onChange(valueAt(it.y).roundToInt().toFloat()) }
        }
        .pointerInput(Unit) {
            fun valueAt(y: Float) = ((0.5f - y / size.height) * 2 * EqualizerSettings.MAX_DB).coerceIn(-EqualizerSettings.MAX_DB, EqualizerSettings.MAX_DB)
            detectVerticalDragGestures { change, _ -> change.consume(); onChange((valueAt(change.position.y) * 2).roundToInt() / 2f) }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width / 2; val h = size.height
            val y = h / 2 - shown / EqualizerSettings.MAX_DB * h / 2
            drawLine(Color.White.copy(alpha = 0.15f), Offset(x, 0f), Offset(x, h), 4.dp.toPx(), StrokeCap.Round)
            drawLine(Accent, Offset(x, h / 2), Offset(x, y), 4.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 10.dp.toPx(), Offset(x, y))
            drawCircle(Accent, 4.dp.toPx(), Offset(x, y))
        }
    }
}


@Composable
fun EqualizerScreen(nav: NavController) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Эквалайзер", nav)
        EqualizerPanel(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).padding(bottom = LocalBarInset.current))
    }
}
