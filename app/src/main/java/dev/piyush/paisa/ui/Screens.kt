package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.piyush.paisa.data.*
import dev.piyush.paisa.parse.Parser
import dev.piyush.paisa.security.AppLock
import java.text.SimpleDateFormat
import java.util.*

internal val fmtDate = SimpleDateFormat("dd MMM yy, HH:mm", Locale.getDefault())
internal val fmtDay = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
internal val fmtTime = SimpleDateFormat("HH:mm", Locale.getDefault())
internal val fmtHeader = SimpleDateFormat("EEEE, dd MMMM", Locale.getDefault())

fun money(v: Double?): String {
    if (v == null) return "--"
    val neg = v < 0
    val s = String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))
    return (if (neg) "-₹" else "₹") + s
}

/** Amount without the currency mark, for rows that already say what they are. */
fun amount(v: Double?): String =
    if (v == null) "--" else String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))

/** [money], but dotted out while [LocalAmountsVisible] is off. */
@Composable
fun maskedMoney(v: Double?): String =
    if (LocalAmountsVisible.current) money(v) else "••••"

/**
 * [maskedMoney] for callers that cannot be composable — a string built inside a
 * `buildList` or `joinToString` lambda, or a chart's spoken description. Read
 * [LocalAmountsVisible] once into [visible] at the top of the composable and pass it down.
 */
fun money(v: Double?, visible: Boolean): String = if (visible) money(v) else "••••"

internal val gutter = 16.dp

// ------------------------------------------------------------------ shared bits

/**
 * The first letters of a name, in a tinted shape. Cheaper than shipping logos, and
 * it borrows no one's trademark.
 *
 * [shape] defaults to a circle for the bank rows that have always used it; the
 * subscription tiles pass a rounded square.
 */
@Composable
fun Monogram(
    name: String,
    tint: Color,
    container: Color,
    size: Dp = 40.dp,
    shape: Shape = CircleShape
) {
    val initials = name.trim().split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "?" }
    Box(
        Modifier.size(size).clip(shape).background(container),
        Alignment.Center
    ) {
        Text(
            initials,
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.35f).sp
        )
    }
}

@Composable
fun StatusPill(s: BalStatus, anchorTs: Long?, onColored: Boolean = false) {
    val m = moneyColors
    val (label, color) = when (s) {
        BalStatus.CONFIRMED -> "Confirmed" to m.positive
        BalStatus.ESTIMATED -> "Estimated" to m.caution
        BalStatus.NEEDS_BALANCE -> "Needs balance" to m.negative
    }
    val fg = if (onColored) MaterialTheme.colorScheme.onPrimaryContainer else color
    val bg = if (onColored) Color.Transparent else color.copy(alpha = 0.13f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(bg)
                .then(
                    if (onColored) Modifier.border(
                        1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(50)
                    ) else Modifier
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                fontSize = 11.sp,
                color = fg,
                fontWeight = FontWeight.Medium
            )
        }
        if (s == BalStatus.ESTIMATED && anchorTs != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                "since ${fmtDay.format(Date(anchorTs))}",
                fontSize = 11.sp,
                color = if (onColored) fg.copy(alpha = 0.75f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SectionTitle(t: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            t.uppercase(),
            Modifier.weight(1f).heading(),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.2.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                Alignment.Center
            ) {
                Icon(
                    icon, null,
                    Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            k, Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            v,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun FieldLabel(t: String) {
    Text(
        t,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

// ------------------------------------------------------------------ accessibility helpers

/** Marks a title as a heading, so TalkBack can jump between sections instead of one long swipe. */
fun Modifier.heading(): Modifier = semantics { heading() }

/**
 * Fades the edges of a scrolling container to signal there's more content past them — a
 * plain `LazyColumn`/`LazyRow` otherwise just stops at the frame with no cue either way.
 *
 * The fade follows [state], so an edge is only dimmed when there is genuinely something
 * beyond it. The earlier version faded unconditionally, which left a chip row that fits on
 * screen looking like its last chip was cut off, and dimmed the top of a list already
 * scrolled to the top. `canScroll*` is snapshot-backed, so the draw re-runs as it changes.
 *
 * Horizontal fades are drawn left/right; this app has no right-to-left layout to support.
 */
fun Modifier.fadingEdges(
    state: ScrollableState,
    horizontal: Boolean = false,
    size: Dp = 24.dp
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = size.toPx()
        val more = state.canScrollForward
        val before = state.canScrollBackward
        if (horizontal) {
            if (before) drawRect(
                brush = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black),
                topLeft = Offset.Zero,
                size = Size(fade, this.size.height),
                blendMode = BlendMode.DstIn
            )
            if (more) drawRect(
                brush = Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent),
                topLeft = Offset(this.size.width - fade, 0f),
                size = Size(fade, this.size.height),
                blendMode = BlendMode.DstIn
            )
        } else {
            if (before) drawRect(
                brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black),
                topLeft = Offset.Zero,
                size = Size(this.size.width, fade),
                blendMode = BlendMode.DstIn
            )
            if (more) drawRect(
                brush = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent),
                topLeft = Offset(0f, this.size.height - fade),
                size = Size(this.size.width, fade),
                blendMode = BlendMode.DstIn
            )
        }
    }

/**
 * A snackbar's [SnackbarVisuals], extended with [isError] so the host can tell a failure
 * from a success without parsing the message text.
 */
data class AccessibleSnackbarVisuals(
    override val message: String,
    val isError: Boolean,
    override val actionLabel: String? = null,
    override val withDismissAction: Boolean = false,
    override val duration: SnackbarDuration = SnackbarDuration.Short
) : SnackbarVisuals

/**
 * Replaces the framework's one-size-fits-all grey pill: success and failure get their own
 * icon and colour, and failures are announced immediately (an assertive live region) rather
 * than waiting for a screen reader to happen to swipe onto them.
 */
@Composable
fun AccessibleSnackbar(data: SnackbarData) {
    val isError = (data.visuals as? AccessibleSnackbarVisuals)?.isError ?: false
    val m = moneyColors
    val bg = if (isError) m.negativeContainer else m.positiveContainer
    val fg = if (isError) m.negative else m.positive
    Surface(
        modifier = Modifier
            .padding(12.dp)
            .semantics {
                liveRegion = if (isError) LiveRegionMode.Assertive else LiveRegionMode.Polite
            },
        shape = MaterialTheme.shapes.medium,
        color = bg,
        shadowElevation = 6.dp
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircleOutline,
                null, Modifier.size(18.dp), tint = fg
            )
            Spacer(Modifier.width(10.dp))
            Text(
                data.visuals.message,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                color = fg
            )
            // An action is only ever an offer to undo something that already
            // happened, so it sits after the message rather than in front of it.
            data.visuals.actionLabel?.let { label ->
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { data.performAction() },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = fg)
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

