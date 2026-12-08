package io.github.mag1c3r.ymuc.client.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** How much of the screen bottom the floating glass (mini player and tabs) covers: lists add it as bottom padding. */
val LocalBarInset = compositionLocalOf { 0.dp }

/** What the glass shows through: the screens are drawn into [layer] as well as to the screen. */
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

fun Modifier.backdropSource(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

/**
 * Liquid glass, as on iOS 26: the screen behind is blurred, a little more saturated and bent at the rim like a lens,
 * with the colours split slightly there, under a light rim highlight.
 * Android 13 and later get all of it; Android 12 the blur; older versions a dark translucent fill.
 */
fun Modifier.glass(b: Backdrop, radius: Dp): Modifier = composed {
    val inner = rememberGraphicsLayer()
    var pos by remember { mutableStateOf(Offset.Zero) }
    val cache = remember { EffectCache() }
    onGloballyPositioned { pos = it.positionInRoot() }.drawBehind {
        val r = radius.toPx().coerceAtMost(size.minDimension / 2)
        val path = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
        if (Build.VERSION.SDK_INT >= 31) {
            // A margin round the glass so the lens can show what lies just past its rim.
            val m = 24.dp.toPx()
            inner.renderEffect = cache.get(size, r, m, density)
            inner.record(IntSize((size.width + 2 * m).toInt(), (size.height + 2 * m).toInt())) {
                translate(b.origin.x - pos.x + m, b.origin.y - pos.y + m) { drawLayer(b.layer) }
            }
            clipPath(path) {
                // The page colour first: the screen right under the glass must not show through unbent and sharp.
                drawRect(Color(0xFF0E0E0E))
                translate(-m, -m) { drawLayer(inner) }
                drawRect(Color(0x29FFFFFF))
            }
        } else {
            drawPath(path, Color(0xEB1A1A1A))
        }
        drawPath(
            path,
            Brush.linearGradient(listOf(Color(0x66FFFFFF), Color(0x0FFFFFFF), Color(0x0FFFFFFF), Color(0x33FFFFFF)), Offset.Zero, Offset(size.width, size.height)),
            style = Stroke(1.dp.toPx()),
        )
    }
}

private class EffectCache {
    private var key: List<Float>? = null
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun get(size: Size, radius: Float, margin: Float, density: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (Build.VERSION.SDK_INT < 31) return null
        val k = listOf(size.width, size.height, radius, margin)
        if (k != key) { key = k; effect = build(size, radius, margin, density).asComposeRenderEffect() }
        return effect
    }

    private fun build(size: Size, radius: Float, margin: Float, density: Float): RenderEffect {
        val blur = RenderEffect.createBlurEffect(9 * density, 9 * density, Shader.TileMode.CLAMP)
        val vivid = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.6f) }), blur)
        if (Build.VERSION.SDK_INT < 33) return vivid
        val lens = RuntimeShader(LENS).apply {
            setFloatUniform("size", size.width, size.height)
            setFloatUniform("offset", margin, margin)
            setFloatUniform("radius", radius)
            // The bend never folds the picture over: the shift grows slower than the distance to the rim (2·depth/band
            // under 1), else the rim shows creases, the edges seen on the small round buttons; and gently, so an edge of what
            // lies behind, squeezed at the rim, does not turn into a sharp line.
            val band = minOf(18 * density, size.minDimension / 2)
            setFloatUniform("band", band)
            setFloatUniform("depth", minOf(14 * density, 0.38f * band))
        }
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), vivid)
    }
}

// Signed distance to the rounded rectangle; near the rim the sample point moves outwards, so the rim shows
// what lies just beyond it squeezed in, as a thick glass edge does. Red and blue move a little more and less.
private const val LENS = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float radius;
uniform float band;
uniform float depth;

float sdf(float2 p) {
    float2 c = size * 0.5;
    float2 q = abs(p - c) - (c - radius);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half4 main(float2 coord) {
    float2 p = coord - offset;
    float d = sdf(p);
    if (d > 0.0) return content.eval(coord);
    float t = clamp(1.0 + d / band, 0.0, 1.0);
    float k = t * t;
    float2 n = float2(sdf(p + float2(1.0, 0.0)) - sdf(p - float2(1.0, 0.0)), sdf(p + float2(0.0, 1.0)) - sdf(p - float2(0.0, 1.0)));
    n = n / max(length(n), 0.0001);
    float2 disp = n * k * depth;
    half4 g = content.eval(coord + disp);
    half r = content.eval(coord + disp * 1.12).r;
    half b = content.eval(coord + disp * 0.88).b;
    // The light on the rim only at its very edge: spread over the whole band it made the glass look frosted.
    half3 rgb = half3(r, g.g, b) + half3(k * k * 0.08);
    return half4(rgb, g.a);
}
"""
