package uk.jimtec.tunewright.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import uk.jimtec.tunewright.audio.TunerEngine
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val RANGE_CENTS = 50f
private const val SWEEP_DEGREES = 60f

/** A needle over a ±50 cent arc. Anything further out rests against the end of the arc. */
@Composable
fun TuningGauge(cents: Float, active: Boolean, inTune: Boolean, modifier: Modifier = Modifier) {
    val position by animateFloatAsState(
        targetValue = if (active) cents.coerceIn(-RANGE_CENTS, RANGE_CENTS) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "needle",
    )
    val green = inTuneColor()
    val ticks = MaterialTheme.colorScheme.outline
    val strongTicks = MaterialTheme.colorScheme.onSurface
    val needle = when {
        inTune -> green
        active -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Canvas(modifier) {
        val halfWidth = size.width / 2f
        val radius = min(halfWidth / sin(SWEEP_DEGREES.toRadians()) * 0.96f, size.height * 0.92f)
        val pivot = Offset(halfWidth, size.height - size.height * 0.04f)

        // The zone that counts as in tune.
        val zone = TunerEngine.IN_TUNE_ENTER.toFloat() / RANGE_CENTS * SWEEP_DEGREES
        drawArc(
            color = green,
            startAngle = -90f - zone,
            sweepAngle = 2 * zone,
            useCenter = false,
            topLeft = Offset(pivot.x - radius, pivot.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Butt),
        )
        for (mark in -50..50 step 10) {
            val major = mark % 50 == 0
            val angle = mark / RANGE_CENTS * SWEEP_DEGREES
            val length = if (major) 16.dp.toPx() else 9.dp.toPx()
            tick(pivot, radius - 8.dp.toPx(), angle, length, if (major) strongTicks else ticks, if (major) 3.dp.toPx() else 2.dp.toPx())
        }
        val angle = position / RANGE_CENTS * SWEEP_DEGREES
        tick(pivot, radius - 4.dp.toPx(), angle, radius - 4.dp.toPx(), needle, 4.dp.toPx())
        drawCircle(needle, 7.dp.toPx(), pivot)
    }
}

/** Draws a line inward from [outer] on the given angle, measured from straight up. */
private fun DrawScope.tick(pivot: Offset, outer: Float, angle: Float, length: Float, color: Color, width: Float) {
    val r = angle.toRadians()
    val dx = sin(r)
    val dy = -cos(r)
    val inner = outer - length
    drawLine(
        color,
        Offset(pivot.x + dx * inner, pivot.y + dy * inner),
        Offset(pivot.x + dx * outer, pivot.y + dy * outer),
        width,
        StrokeCap.Round,
    )
}

private fun Float.toRadians(): Float = this * PI.toFloat() / 180f
