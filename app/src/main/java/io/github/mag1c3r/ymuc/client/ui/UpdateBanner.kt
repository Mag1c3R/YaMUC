package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow

data class UpdateOffer(val version: String, val current: String, val notes: String)

/** State of the «new version» banner, fed by the updater. */
object UpdateBus {
    val offer = MutableStateFlow<UpdateOffer?>(null)
    /** null: not downloading; 0..1: download progress. */
    val progress = MutableStateFlow<Float?>(null)
}

/** Slides down from the top at launch when GitHub has a newer YaMUC. */
@Composable
fun UpdateBanner(onUpdate: () -> Unit) {
    val offer by UpdateBus.offer.collectAsState()
    val progress by UpdateBus.progress.collectAsState()
    var shown by remember { mutableStateOf<UpdateOffer?>(null) }
    offer?.let { shown = it }
    AnimatedVisibility(
        visible = offer != null,
        enter = slideInVertically(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) { -it * 2 } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(260)) { -it * 2 } + fadeOut(tween(200)),
    ) {
        val o = shown ?: return@AnimatedVisibility
        // The icon gently bobs to draw the eye.
        val bob by rememberInfiniteTransition(label = "upd").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "bob")
        Column(
            Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth()
                .shadow(18.dp, RoundedCornerShape(20.dp), spotColor = Accent)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2E2810), Color(0xFF181818))))
                .border(1.dp, Accent.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).graphicsLayer { translationY = -4f * bob }.clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.SystemUpdate, null, tint = Color.Black, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Вышла новая версия ${o.version}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                    Text(o.notes.lineSequence().map { it.trim().removePrefix("-").removePrefix("•").trim() }.firstOrNull { it.isNotEmpty() }
                        ?: "Сейчас установлена ${o.current}", color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(10.dp))
            AnimatedContent(progress, contentKey = { it != null }, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "upd-actions") { p ->
                if (p == null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Обновить?", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { UpdateBus.offer.value = null }) { Text("Позже", color = Muted) }
                    Button(onClick = onUpdate, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                        Text("Обновить", fontWeight = FontWeight.Bold)
                    }
                } else Column {
                    val animated by animateFloatAsState(p, tween(250), label = "upd-progress")
                    Text(if (p >= 1f) "Готово — подтвердите установку" else "Скачиваем… ${(p * 100).toInt()}%", color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { animated }, color = Accent, trackColor = Color.White.copy(alpha = 0.12f),
                        drawStopIndicator = {}, gapSize = 0.dp, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                }
            }
        }
    }
}
