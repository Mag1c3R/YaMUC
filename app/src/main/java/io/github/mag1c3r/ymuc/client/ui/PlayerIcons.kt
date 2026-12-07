package io.github.mag1c3r.ymuc.client.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Player icons drawn to match the iOS app's (SF Symbols), where Material has nothing alike. */
object PlayerIcons {
    /** «quote.bubble»: a speech bubble with two quotation marks, for lyrics. */
    val QuoteBubble: ImageVector by lazy {
        ImageVector.Builder("QuoteBubble", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
                moveTo(11f, 17f); lineTo(17f, 17f)
                quadTo(21f, 17f, 21f, 13f); lineTo(21f, 7.5f)
                quadTo(21f, 3.5f, 17f, 3.5f); lineTo(7f, 3.5f)
                quadTo(3f, 3.5f, 3f, 7.5f); lineTo(3f, 13f)
                quadTo(3f, 17f, 7f, 17f); lineTo(7f, 20.6f); close()
            }
            for (x in listOf(0f, 5f)) {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(9.2f + x, 8.1f)
                    quadTo(10.9f + x, 8.1f, 10.9f + x, 9.8f)
                    quadTo(10.9f + x, 9.8f, 10.9f + x, 9.9f)
                    quadTo(10.9f + x, 9.8f, 9.2f + x, 11.5f)
                    quadTo(7.5f + x, 11.5f, 7.5f + x, 9.8f)
                    quadTo(7.5f + x, 8.1f, 9.2f + x, 8.1f); close()
                }
                path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round) {
                    moveTo(10.85f + x, 9.8f)
                    quadTo(10.85f + x, 12.3f, 8.4f + x, 13.3f)
                }
            }
        }.build()
    }

    private fun stroke(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round, pathBuilder = block)
        }.build()

    /** «shuffle»: two crossing arrows. */
    val Shuffle: ImageVector by lazy {
        stroke("Shuffle") {
            // The one that ends low.
            moveTo(2.5f, 7f); lineTo(6f, 7f)
            curveTo(8.8f, 7f, 10f, 9.2f, 11.3f, 12f)
            curveTo(12.6f, 14.8f, 14f, 17f, 16.8f, 17f); lineTo(20.5f, 17f)
            moveTo(18f, 14.5f); lineTo(20.6f, 17f); lineTo(18f, 19.5f)
            // The one that ends high.
            moveTo(2.5f, 17f); lineTo(6f, 17f)
            curveTo(7.6f, 17f, 8.6f, 16.2f, 9.5f, 15f)
            moveTo(13.1f, 9f)
            curveTo(14f, 7.8f, 15.1f, 7f, 16.8f, 7f); lineTo(20.5f, 7f)
            moveTo(18f, 4.5f); lineTo(20.6f, 7f); lineTo(18f, 9.5f)
        }
    }

    private fun loop(b: androidx.compose.ui.graphics.vector.PathBuilder) = with(b) {
        // Top: up from the left, along to the right, an arrowhead pointing right.
        moveTo(3.5f, 12f); lineTo(3.5f, 10f)
        quadTo(3.5f, 6.5f, 7f, 6.5f); lineTo(19.5f, 6.5f)
        moveTo(17f, 4f); lineTo(19.6f, 6.5f); lineTo(17f, 9f)
        // Bottom: down from the right, along to the left, an arrowhead pointing left.
        moveTo(20.5f, 12f); lineTo(20.5f, 14f)
        quadTo(20.5f, 17.5f, 17f, 17.5f); lineTo(4.5f, 17.5f)
        moveTo(7f, 15f); lineTo(4.4f, 17.5f); lineTo(7f, 20f)
    }

    /** «repeat»: a loop of two arrows. */
    val Repeat: ImageVector by lazy { stroke("Repeat") { loop(this) } }

    /** «repeat.1»: the loop with a 1 in it. */
    val RepeatOne: ImageVector by lazy {
        ImageVector.Builder("RepeatOne", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) { loop(this) }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
                moveTo(10.9f, 10.4f); lineTo(12.3f, 9.4f); lineTo(12.3f, 14.6f)
            }
        }.build()
    }

    private fun triangles(name: String, right: Boolean): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            fun x(v: Float) = if (right) v else 24f - v
            // Two filled triangles side by side, their corners softened by a round stroke of the same colour.
            for (o in listOf(0f, 10.6f)) {
                path(fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f, strokeLineJoin = StrokeJoin.Round) {
                    moveTo(x(1.6f + o), 6.2f); lineTo(x(11.6f + o), 12f); lineTo(x(1.6f + o), 17.8f); close()
                }
            }
        }.build()

    /** «forward.fill» and «backward.fill». */
    val Forward: ImageVector by lazy { triangles("Forward", true) }
    val Backward: ImageVector by lazy { triangles("Backward", false) }
}
