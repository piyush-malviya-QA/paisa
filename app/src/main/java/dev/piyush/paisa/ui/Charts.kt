package dev.piyush.paisa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The small charts the home screen draws.
 *
 * Paisa ships no charting library, and adding one for five shapes would cost
 * more than it returns. These are drawn straight onto a Compose Canvas, or built
 * out of boxes when the shape needs real text beside it.
 *
 * Every chart takes its colours from the caller, so light and dark both work.
 * Every chart carries a spoken description, because a Canvas is silent to a
 * screen reader otherwise. Every chart survives empty input.
 */

/** One bar per day. Used for the last thirty days of spending. */
@Composable
fun SparkBars(
    values: List<Double>,
    color: Color,
    track: Color,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 60.dp
) {
    if (values.isEmpty()) return
    val peak = values.maxOrNull() ?: 0.0
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = description }
    ) {
        val slot = size.width / values.size
        val bar = maxOf(2f, slot - slot * 0.3f)
        val radius = CornerRadius(bar / 2)
        values.forEachIndexed { i, v ->
            val x = i * slot + (slot - bar) / 2
            val h =
                if (peak <= 0.0) 0f
                else (v / peak * size.height).toFloat().coerceAtLeast(if (v > 0) 2f else 0f)
            drawRoundRect(
                color = track,
                topLeft = Offset(x, size.height - 2f),
                size = Size(bar, 2f),
                cornerRadius = radius
            )
            if (h > 0f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, size.height - h),
                    size = Size(bar, h),
                    cornerRadius = radius
                )
            }
        }
    }
}

/**
 * This month's running spend drawn over last month's. [span] is the number of
 * days in the current month, so both lines share one horizontal scale and the
 * shorter line simply stops early.
 */
@Composable
fun DualLine(
    current: List<Double>,
    previous: List<Double>,
    span: Int,
    currentColor: Color,
    previousColor: Color,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 108.dp
) {
    if (current.isEmpty() && previous.isEmpty()) return
    val peak = maxOf(current.maxOrNull() ?: 0.0, previous.maxOrNull() ?: 0.0)
    val steps = maxOf(span - 1, 1)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = description }
    ) {
        fun pathOf(values: List<Double>): Path {
            val p = Path()
            values.forEachIndexed { i, v ->
                val x = size.width * (i.toFloat() / steps)
                val y =
                    if (peak <= 0.0) size.height
                    else size.height - (v / peak * size.height).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            return p
        }

        if (previous.size > 1) {
            drawPath(
                pathOf(previous),
                previousColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                )
            )
        }
        if (current.size > 1) {
            drawPath(
                pathOf(current),
                currentColor,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            val lastX = size.width * ((current.size - 1).toFloat() / steps)
            val lastY =
                if (peak <= 0.0) size.height
                else size.height - (current.last() / peak * size.height).toFloat()
            drawCircle(currentColor, radius = 4.dp.toPx(), center = Offset(lastX, lastY))
        }
    }
}

/**
 * One labelled bar per month. Built from boxes rather than a Canvas, because the
 * month name has to sit under each bar as real, selectable, scalable text.
 */
@Composable
fun MonthBars(
    points: List<Pair<String, Double>>,
    color: Color,
    track: Color,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 84.dp
) {
    if (points.isEmpty()) return
    val peak = points.maxOf { it.second }
    Row(
        modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        points.forEach { (label, value) ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.height(height).fillMaxWidth(), Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(
                                if (peak <= 0.0) 0.02f
                                else (value / peak).toFloat().coerceIn(0.02f, 1f)
                            )
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (value > 0.0) color else track)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** The bar behind a payee row, showing its share of the biggest one. */
@Composable
fun RankBar(
    fraction: Float,
    color: Color,
    track: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(track)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(color)
        )
    }
}

/**
 * One bar cut into parts. Used for the top payees against the rest, and for
 * money sent to people against money paid to shops.
 */
@Composable
fun SplitBar(
    segments: List<Pair<Float, Color>>,
    track: Color,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp
) {
    val total = segments.sumOf { it.first.toDouble() }.toFloat()
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(track)
            .semantics { contentDescription = description }
    ) {
        segments.forEach { (weight, color) ->
            if (weight > 0f) {
                Box(
                    Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .background(color)
                )
            }
        }
        val rest = 1f - total
        if (rest > 0f) Spacer(Modifier.weight(rest))
    }
}

/** A short coloured label, used for the change against last month. */
@Composable
fun DeltaPill(text: String, color: Color, container: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/** A small square of colour, so a legend line can name what a chart line is. */
@Composable
fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(10.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
