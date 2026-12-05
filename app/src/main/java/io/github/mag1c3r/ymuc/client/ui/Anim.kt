package io.github.mag1c3r.ymuc.client.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** When the content of the current screen became ready: rows composed soon after it fly in one by one. */
val LocalAppearStart = compositionLocalOf { 0L }

/**
 * Rows of a freshly loaded list rise and fade in with a small stagger. Rows composed later
 * (scrolling) appear at once, so scrolling stays calm.
 */
fun Modifier.appear(index: Int): Modifier = composed {
    val start = LocalAppearStart.current
    val animate = remember { SystemClock.uptimeMillis() - start < 700 && index < 14 }
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animate) { delay(index * 38L); progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) }
    }
    graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 28.dp.toPx()
    }
}

/** Shrinks a little under the finger and springs back. Pass the same interaction source to clickable. */
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.95f): Modifier = composed {
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) pressed else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Fades the top and bottom edges of scrolling content (lyrics, queue). */
fun Modifier.fadingEdges(top: Float = 0.08f, bottom: Float = 0.12f): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, top to Color.Black, 1f - bottom to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }

/** A sweeping shimmer for placeholders. */
@Composable
fun shimmerBrush(): Brush {
    val x by rememberInfiniteTransition(label = "shimmer").animateFloat(-400f, 1400f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "x")
    return Brush.linearGradient(listOf(Color(0xFF1E1E1E), Color(0xFF2E2E2E), Color(0xFF1E1E1E)), start = Offset(x, 0f), end = Offset(x + 400f, 200f))
}

@Composable
fun SkeletonBlock(width: Dp?, height: Dp, brush: Brush, radius: Dp = 6.dp, modifier: Modifier = Modifier) {
    Box((if (width == null) modifier.fillMaxWidth() else modifier.width(width)).height(height).clip(RoundedCornerShape(radius)).background(brush))
}

/** Placeholder rows while a list loads. */
@Composable
fun SkeletonList(rows: Int = 8) {
    val brush = shimmerBrush()
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        repeat(rows) { i ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                SkeletonBlock(48.dp, 48.dp, brush)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    SkeletonBlock(null, 14.dp, brush, modifier = Modifier.padding(end = (40 + (i * 37) % 90).dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(null, 11.dp, brush, modifier = Modifier.padding(end = (120 + (i * 53) % 80).dp))
                }
            }
        }
    }
}

/** A quick expanding ring, e.g. behind the like button when a track is liked. */
class Burst { val ring = Animatable(1f) }

@Composable
fun rememberBurst() = remember { Burst() }

suspend fun Burst.fire() { ring.snapTo(0f); ring.animateTo(1f, tween(520)) }

fun Modifier.burstRing(b: Burst, color: Color): Modifier = drawWithContent {
    val p = b.ring.value
    if (p < 1f) drawCircle(color.copy(alpha = (1f - p) * 0.7f), radius = size.minDimension * (0.35f + p * 0.55f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx() * (1f - p) + 1f))
    drawContent()
}

/** Launches [block] in the scope of a composition-less helper (for small UI side effects). */
@Composable
fun rememberLauncher(): (suspend () -> Unit) -> Unit {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return remember(scope) { { block -> scope.launch { block() } } }
}
